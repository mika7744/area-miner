package neko.areaminer;

import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.input.Input;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Clears the selection. Every tick runs the first of these that has something to do:
 * hazards, combat, eating, stopping safely, mining.
 */
public final class Miner {
	public enum State { IDLE, RUNNING, PAUSED, STOPPING }

	private enum Kind { BREAK, FILL, PICKUP, EXPLORE }

	/** One unit of work. {@code stage}: 0 not walked yet, 1 walked without digging, 2 walked with digging. */
	private static final class Job {
		final Kind kind;
		final BlockPos pos;
		final ItemEntity item;
		int stage;
		int arrivals;
		int ticks;
		boolean walking;

		Job(Kind kind, BlockPos pos, ItemEntity item) {
			this.kind = kind;
			this.pos = pos;
			this.item = item;
		}
	}

	private static final String NO_SCAFFOLD = "not enough scaffold blocks to reach it";
	/** Walking through more blocks than this in one go would be noticeable. */
	static final long COUNT_LIMIT = 2_000_000;
	private static final int GIVE_UP_AFTER = 24;
	private static final int[] SCAN_RADII = {6, 24, Integer.MAX_VALUE};
	private static final int LAYER_BUDGET = 60_000;

	public final Selection selection = new Selection();
	private final Nav nav = new Nav();
	private final Combat combat = new Combat(this, nav);
	private final Scaffold scaffold = new Scaffold(this, nav);

	private State state = State.IDLE;
	private String action = "Idle";
	private Level level;
	private Job job;
	private boolean breaking;
	private boolean eating;
	private int rescueTicks;
	private boolean waterPlaced;
	private int slotBeforeRescue = Inv.NONE;
	private float pitchBeforeRescue;
	private int cooldown;
	private int cursorY;
	private int highestFeet;
	private int sweeps;
	private boolean foundWork;
	private int mined;
	private int failures;
	private int flowingWait;
	private int healWait;
	private int hazardTicks;
	private double layerDone;
	/** Work postponed in this layer, with the reason. Retried once before it is skipped for good. */
	private final Map<BlockPos, String> deferred = new HashMap<>();
	private boolean progressSinceDefer;
	private boolean needsScaffold;
	private final Map<BlockPos, String> skipped = new HashMap<>();
	private final Set<Integer> ignoredItems = new HashSet<>();
	private final Long2IntOpenHashMap breaks = new Long2IntOpenHashMap();
	/** Cells seen empty, so that columns outside render distance are not visited forever. */
	private final LongOpenHashSet seenEmpty = new LongOpenHashSet();
	private final ArrayDeque<BlockPos> safeTrail = new ArrayDeque<>();
	/** Whether to mine blocks that look like a player build; null until the player has answered. */
	private Boolean mineBuilds;
	private String stopReason;
	private boolean finished;
	private int stopTicks;
	private String lastMessage = "";

	// ---- Controls ----

	public State state() {
		return state;
	}

	public String action() {
		return action;
	}

	public String lastMessage() {
		return lastMessage;
	}

	public int mined() {
		return mined;
	}

	public int skippedCount() {
		return skipped.size();
	}

	public boolean isBreaking() {
		return breaking;
	}

	public boolean isEating() {
		return eating;
	}

	/** Skipped blocks and why, for the highlights. Stays until the next start or until the selection is cleared. */
	public Map<BlockPos, String> skipped() {
		return skipped;
	}

	void setAction(String text) {
		action = text;
	}

	/** 0 to 1, by volume. */
	public double progress() {
		if (state == State.IDLE || !selection.isComplete()) {
			return 0;
		}
		int height = selection.sizeY();
		double layers = selection.max().getY() - cursorY + layerDone;
		return Math.clamp(sweeps > 0 ? 1 : layers / height, 0, 1);
	}

	/** Starts, or resumes when paused. */
	public void start(Minecraft mc) {
		if (!selection.isComplete() || mc.player == null) {
			tell(mc, "Set both corners first.", ChatFormatting.YELLOW);
			return;
		}
		if (mc.player.isSpectator()) {
			tell(mc, "Spectators cannot mine.", ChatFormatting.YELLOW);
			return;
		}
		Config.get().refreshTags();
		if (state != State.PAUSED) {
			mineBuilds = Config.get().askBeforeBuilds ? null : Boolean.TRUE;
		}
		if (mineBuilds == null) {
			Map<String, Integer> found = findBuilds(mc.level);
			if (!found.isEmpty()) {
				ask(mc, found);
				return;
			}
		}
		begin(mc);
	}

	private void begin(Minecraft mc) {
		Safety.updateMaxFall(mc.player);
		nav.begin();
		combat.reset();
		if (state != State.PAUSED) {
			level = mc.level;
			cursorY = selection.max().getY();
			highestFeet = cursorY;
			sweeps = 0;
			foundWork = false;
			mined = 0;
			skipped.clear();
			breaks.clear();
			seenEmpty.clear();
			safeTrail.clear();
			startLayer();
		}
		job = null;
		finished = false;
		failures = 0;
		healWait = 0;
		ignoredItems.clear();
		state = State.RUNNING;
		action = "Starting";
		tell(mc, "Mining started.", ChatFormatting.GREEN);
	}

	private Map<String, Integer> findBuilds(Level world) {
		Map<String, Integer> found = new TreeMap<>();
		BlockPos min = selection.min();
		BlockPos max = selection.max();
		if (selection.volume() > COUNT_LIMIT) { // too large to walk through at once: look around the player
			BlockPos here = Minecraft.getInstance().player.blockPosition();
			min = BlockPos.max(min, here.offset(-32, -32, -32));
			max = BlockPos.min(max, here.offset(32, 32, 32));
		}
		for (BlockPos p : BlockPos.betweenClosed(min, max)) {
			BlockState s = world.getBlockState(p);
			if (Protection.looksBuilt(s) && Protection.reasonToKeep(world, p, s) == null) {
				found.merge(s.getBlock().getName().getString(), 1, Integer::sum);
			}
		}
		return found;
	}

	private void ask(Minecraft mc, Map<String, Integer> found) {
		mc.setScreen(new AskScreen(found, answer -> {
			mineBuilds = answer;
			begin(mc);
		}));
	}

	public void pause(String reason) {
		if (state == State.RUNNING || state == State.STOPPING) {
			release();
			state = State.PAUSED;
			action = "Paused";
			tell(Minecraft.getInstance(), reason, ChatFormatting.YELLOW);
		}
	}

	/** Stops at once and hands control back. */
	public void stop(String reason) {
		if (state != State.IDLE) {
			release();
			state = State.IDLE;
			action = "Idle";
			tell(Minecraft.getInstance(), reason, ChatFormatting.GOLD);
		}
	}

	/** Walks to a safe spot first if needed, then stops. */
	private void stopSafely(String reason) {
		halt();
		job = null;
		stopReason = reason;
		stopTicks = 0;
		state = State.STOPPING;
	}

	public void clearSelection() {
		stop("Stopped: selection cleared.");
		selection.clear();
		skipped.clear();
	}

	/** Ends any walking. */
	private void halt() {
		nav.cancel();
		scaffold.cancel();
	}

	private void release() {
		breaking = false;
		scaffold.cancel();
		eating = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			mc.gameMode.stopDestroyBlock();
			if (mc.player.isUsingItem()) {
				mc.gameMode.releaseUsingItem(mc.player);
			}
		}
		nav.end();
	}

	private void tell(Minecraft mc, String text, ChatFormatting color) {
		lastMessage = text;
		if (mc.player != null) {
			mc.player.displayClientMessage(Component.literal("[Area Miner] ").withStyle(ChatFormatting.AQUA)
					.append(Component.literal(text).withStyle(color)), false);
			mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.5F, 1);
		}
	}

	// ---- Tick ----

	void tick(Minecraft mc) {
		if (level != null && mc.level != level) {
			if (state != State.IDLE) {
				stop("Stopped: you left the world.");
			}
			selection.clear();
			level = null;
		}
		if (state == State.IDLE || state == State.PAUSED || mc.player == null || mc.isPaused()) {
			rescueWhileIdle(mc);
			return;
		}
		LocalPlayer player = mc.player;
		if (!player.isAlive()) {
			stop("Stopped: you died.");
			return;
		}
		if (!Freecam.ownsKeys() && Freecam.isMoveKeyDown(mc.options)) {
			pause("Paused: you took control. Press Start to resume.");
			return;
		}
		nav.releaseKeys();
		breaking = false;
		Safety.updateMaxFall(player);
		boolean busy = hazards(mc) || combat.tick(mc) || eat(mc);
		if (state == State.RUNNING && !busy) {
			mine(mc);
		} else if (state == State.STOPPING && !busy) {
			walkToSafetyAndStop(mc);
		} else if (busy) {
			scaffold.cancel();
			job = null; // combat and hazards move the player, so plan again afterwards
		}
		if (!breaking) {
			mc.gameMode.stopDestroyBlock();
		}
	}

	void lookAt(Vec3 point) {
		LocalPlayer player = Minecraft.getInstance().player;
		Vec3 d = point.subtract(player.getEyePosition());
		player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
		player.setXRot((float) Math.toDegrees(-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
	}

	// ---- Hazards ----

	private boolean hazards(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (breakFall(mc)) {
			return true;
		}
		BlockPos feet = player.blockPosition();
		if (player.onGround() && Safety.isSafeSpot(level, feet) && !feet.equals(safeTrail.peekLast())) {
			safeTrail.addLast(feet);
			if (safeTrail.size() > 40) {
				safeTrail.removeFirst();
			}
		}
		// Buried by gravel or sand: dig free.
		AABB body = player.getBoundingBox().deflate(0.05);
		for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
				BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
			BlockState s = level.getBlockState(p);
			if (s.getBlock() instanceof FallingBlock && s.getDestroySpeed(level, p) >= 0) {
				nav.cancel();
				action = "Digging free";
				int tool = Inv.bestTool(player, s);
				if (tool != Inv.NONE) {
					Inv.hold(mc, tool);
				}
				breakBlock(mc, new BlockHitResult(Vec3.atCenterOf(p), Direction.UP, p.immutable(), false));
				return true;
			}
		}
		boolean drowning = player.isUnderWater() && player.getAirSupply() < player.getMaxAirSupply() / 2;
		if (player.isInLava() || drowning) {
			if (hazardTicks++ == 0) {
				nav.cancel();
			}
			action = player.isInLava() ? "Escaping lava" : "Swimming up for air";
			BlockPos exit = nearestSafe(player);
			if (exit != null) {
				Vec3 to = Vec3.atBottomCenterOf(exit);
				lookAt(new Vec3(to.x, player.getEyeY(), to.z));
				nav.hold(Input.MOVE_FORWARD);
			}
			nav.hold(Input.JUMP);
			return true;
		}
		hazardTicks = 0;
		return false;
	}

	/** The No Fall Damage option on servers that decide about damage themselves. */
	private void rescueWhileIdle(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null || mc.isPaused() || !player.isAlive() || player.isPassenger() || !Config.get().noFallDamage) {
			slotBeforeRescue = Inv.NONE;
			waterPlaced = false;
			return;
		}
		int slot = player.getInventory().getSelectedSlot();
		float pitch = player.getXRot();
		if (breakFall(mc)) {
			if (slotBeforeRescue == Inv.NONE) {
				slotBeforeRescue = slot;
				pitchBeforeRescue = pitch;
			}
		} else if (slotBeforeRescue != Inv.NONE) {
			player.getInventory().setSelectedSlot(slotBeforeRescue);
			player.setXRot(pitchBeforeRescue);
			slotBeforeRescue = Inv.NONE;
		}
	}

	/** Tries to survive a fall that would hurt: water bucket first, then a block to land on early. */
	private boolean breakFall(Minecraft mc) {
		LocalPlayer player = mc.player;
		Level level = mc.level;
		if (waterPlaced) {
			// Take the water back once it has done its job.
			int empty = Inv.find(player, Items.BUCKET);
			if (player.isInWater() && empty != Inv.NONE && Inv.hold(mc, empty)) {
				player.setXRot(90);
				mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
			}
			waterPlaced = (player.isInWater() || !player.onGround()) && rescueTicks++ < 20;
			return waterPlaced;
		}
		rescueTicks = 0;
		if (player.onGround() || player.isInWater() || player.getDeltaMovement().y > -0.4 || player.getAbilities().flying
				|| player.isFallFlying()) {
			return false;
		}
		Vec3 eye = player.getEyePosition();
		BlockHitResult ground = level.clip(new ClipContext(eye, eye.add(0, -64, 0), ClipContext.Block.COLLIDER,
				ClipContext.Fluid.ANY, player));
		double left = player.getY() - ground.getLocation().y;
		boolean miss = ground.getType() == HitResult.Type.MISS;
		if (!miss && (level.getFluidState(ground.getBlockPos()).is(FluidTags.WATER)
				|| Safety.fallDamage(player, player.fallDistance + left) <= 0)) {
			return false;
		}
		if (state == State.RUNNING || state == State.STOPPING) {
			halt();
			job = null;
			action = "Breaking the fall";
		}
		player.setXRot(90);
		int bucket = Inv.find(player, Items.WATER_BUCKET);
		boolean waterWorks = bucket != Inv.NONE && !miss
				&& !level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, player.blockPosition());
		if (waterWorks) {
			if (Inv.hold(mc, bucket) && ground.getLocation().distanceTo(eye) <= player.blockInteractionRange()) {
				mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
				waterPlaced = true;
			}
			return true;
		}
		int block = Inv.throwaway(player);
		BlockPos cell = BlockPos.containing(player.getX(), player.getY() + player.getDeltaMovement().y - 1, player.getZ());
		if (block != Inv.NONE && Safety.fallDamage(player, player.fallDistance + 1.5) < player.getHealth()
				&& level.getBlockState(cell).canBeReplaced()) {
			placeAt(mc, cell);
			cooldown = 0;
		}
		return true;
	}

	private BlockPos nearestSafe(LocalPlayer player) {
		return safeTrail.stream().filter(p -> Safety.isSafeSpot(level, p))
				.min(Comparator.comparingDouble(p -> p.distToCenterSqr(player.position()))).orElse(null);
	}

	// ---- Eating ----

	private boolean eat(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (eating) {
			if (player.isUsingItem()) {
				return true;
			}
			eating = false;
		}
		if (player.getAbilities().instabuild) {
			return false;
		}
		float health = player.getHealth();
		int food = player.getFoodData().getFoodLevel();
		boolean critical = health <= Math.max(8, player.getMaxHealth() * 0.4F);
		boolean hurt = health <= player.getMaxHealth() - 6;
		if (food <= 14 || hurt && food < 20 || critical) {
			int slot = Inv.bestFood(player, critical);
			if (slot != Inv.NONE) {
				if (!player.onGround() && !player.isInWater()) {
					return false;
				}
				nav.cancel();
				action = "Eating";
				if (Inv.hold(mc, slot)) {
					mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
					eating = player.isUsingItem();
				}
				return true;
			}
		}
		if (critical && state == State.RUNNING) {
			// Natural regeneration needs 18 or more food points.
			if (food >= 18 && healWait++ < 1200) {
				nav.cancel();
				action = "Recovering health";
				return true;
			}
			stopSafely("Stopped: health is low and there is nothing left to eat.");
			return false;
		}
		if (food <= 6 && state == State.RUNNING) {
			stopSafely("Stopped: you are hungry and there is nothing left to eat.");
			return false;
		}
		healWait = 0;
		return false;
	}

	// ---- Stopping ----

	private void walkToSafetyAndStop(Minecraft mc) {
		LocalPlayer player = mc.player;
		action = "Going to a safe spot";
		if (stopTicks++ == 0 && !Safety.isSafeSpot(level, nav.feet())) {
			LongOpenHashSet cells = Safety.safeSpotsAround(level, nav.feet(), 10);
			safeTrail.stream().filter(p -> Safety.isSafeSpot(level, p)).forEach(p -> cells.add(p.asLong()));
			if (!cells.isEmpty() && travel(mc, cells, nav.feet(), false) == Travel.STARTED) {
				return;
			}
		}
		if (scaffold.isActive() && stopTicks < 600) {
			scaffold.tick(mc);
			return;
		}
		if (nav.isMoving(player.position()) && stopTicks < 600 || !player.onGround() && stopTicks < 600) {
			return;
		}
		boolean safe = Safety.isSafeSpot(level, nav.feet());
		stop(stopReason + (safe ? "" : " Careful: no safer spot was in reach."));
	}

	// ---- Mining ----

	private void startLayer() {
		deferred.clear();
		progressSinceDefer = false;
		needsScaffold = false;
		flowingWait = 0;
		layerDone = 0;
	}

	private void mine(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		highestFeet = Math.max(highestFeet, nav.feet().getY());
		if (job != null && job.walking) {
			if (scaffold.isActive()) {
				switch (scaffold.tick(mc)) {
					case RUNNING -> {
						return;
					}
					case DONE -> {
						job.arrivals++;
						job.walking = false;
					}
					case OUT_OF_BLOCKS -> {
						stopSafely("Stopped: out of scaffold blocks in the middle of a gap. " + summary());
						return;
					}
					case FAILED -> job.walking = false;
				}
				if (job.kind == Kind.PICKUP && job.arrivals == 0) {
					giveUp("out of reach");
				}
				return;
			}
			if (nav.isMoving(player.position())) {
				if (job.kind == Kind.PICKUP && !job.item.isAlive()) {
					nav.cancel();
					job = null;
				}
				return;
			}
			job.walking = false;
			if (nav.arrived()) {
				job.arrivals++;
			} else if (job.stage >= 2 || job.kind == Kind.PICKUP || job.arrivals > 3) {
				giveUp("no safe way to reach it");
				return;
			}
			nav.cancel();
		}
		if (!player.onGround() && !player.isInWater() && !player.getAbilities().flying) {
			return;
		}
		if (failures >= GIVE_UP_AFTER) {
			stopSafely("Stopped: there is no safe way forward. " + summary());
			return;
		}
		if (job == null) {
			chooseJob(mc);
		}
		if (job != null) {
			switch (job.kind) {
				case BREAK -> workOnBreak(mc);
				case FILL -> workOnFill(mc);
				case PICKUP -> workOnPickup();
				case EXPLORE -> workOnExplore();
			}
		}
	}

	/** Skips the block for now without counting it as a failure: other work will probably make it possible. */
	private void postpone(String reason) {
		deferred.put(job.pos, reason);
		job = null;
	}

	private void giveUp(String reason) {
		halt();
		if (job.kind == Kind.PICKUP) {
			ignoredItems.add(job.item.getId());
		} else {
			deferred.put(job.pos, reason);
			failures++;
		}
		job = null;
	}

	private void madeProgress() {
		failures = 0;
		progressSinceDefer = true;
	}

	private double reach(LocalPlayer player) {
		return player.blockInteractionRange() - 0.1;
	}

	private void workOnBreak(Minecraft mc) {
		LocalPlayer player = mc.player;
		BlockState s = level.getBlockState(job.pos);
		if (s.isAir() || Safety.isLiquid(s)) {
			job = null;
			return;
		}
		BlockPos liquid = Safety.liquidBehind(level, job.pos);
		if (liquid != null) {
			if (!Safety.isLiquid(level.getBlockState(liquid))) {
				postpone("a waterlogged block behind it would leak");
			} else if (deferred.containsKey(liquid) || skipped.containsKey(liquid)) {
				postpone("liquid behind it could not be sealed");
			} else {
				job = new Job(Kind.FILL, liquid, null);
			}
			return;
		}
		int tool = Inv.bestTool(player, s);
		if (tool == Inv.NONE) {
			if (Inv.hasToolKindFor(player, s)) {
				giveUp("needs a better tool");
			} else {
				stopSafely("Stopped: no suitable tool left for " + s.getBlock().getName().getString() + ". " + summary());
			}
			return;
		}
		if (Config.get().collectBlocks && Inv.isFull(player) && !player.getAbilities().instabuild) {
			stopSafely("Stopped: the inventory is full. " + summary());
			return;
		}
		boolean unsafe = Safety.dropsPlayer(player, job.pos) || Safety.dropsOnto(level, player.blockPosition(), job.pos);
		BlockHitResult hit = unsafe ? null
				: Safety.visibleHit(player, player.getEyePosition(), job.pos, reach(player));
		if (hit == null) {
			walkToWorkplace(mc);
			return;
		}
		if (!Inv.hold(mc, tool)) {
			return;
		}
		action = "Mining " + s.getBlock().getName().getString();
		lookAt(hit.getLocation());
		float perTick = s.getDestroyProgress(player, level, job.pos);
		if (job.ticks++ > (perTick > 0 ? 3 / perTick : 0) + 100) {
			giveUp("could not be broken");
			return;
		}
		breakBlock(mc, hit);
		if (level.getBlockState(job.pos) != s) {
			mined++;
			madeProgress();
			if (!(s.getBlock() instanceof FallingBlock) && breaks.addTo(job.pos.asLong(), 1) >= 3) {
				skipped.put(job.pos, "the server does not allow breaking it");
			}
			job = null;
		}
	}

	private void breakBlock(Minecraft mc, BlockHitResult hit) {
		breaking = true;
		if (mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection())) {
			mc.level.addBreakingBlockEffect(hit.getBlockPos(), hit.getDirection());
			mc.player.swing(InteractionHand.MAIN_HAND);
		}
	}

	private void workOnFill(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (!Safety.isLiquid(level.getBlockState(job.pos))) {
			job = null;
			return;
		}
		action = "Sealing " + level.getBlockState(job.pos).getBlock().getName().getString();
		if (Inv.throwaway(player) == Inv.NONE) {
			giveUp("no throwaway blocks left to seal liquid"); // collecting cobblestone may solve this later
			return;
		}
		if (job.ticks++ > 20) {
			giveUp("liquid could not be sealed");
			return;
		}
		if (placeAt(mc, job.pos)) {
			if (!Safety.isLiquid(level.getBlockState(job.pos))) {
				madeProgress();
				job = null;
			}
		} else {
			walkToWorkplace(mc);
		}
	}

	/** Places a throwaway block. False if the cell cannot be reached from here. */
	boolean placeAt(Minecraft mc, BlockPos cell) {
		LocalPlayer player = mc.player;
		int slot = Inv.throwaway(player);
		if (slot == Inv.NONE || player.getBoundingBox().intersects(new AABB(cell))) {
			return false;
		}
		Vec3 eye = player.getEyePosition();
		BlockHitResult hit = Safety.placementHit(player, eye, cell, reach(player), true);
		if (hit == null) {
			hit = Safety.placementHit(player, eye, cell, reach(player), false);
		}
		if (hit == null || !Inv.hold(mc, slot)) {
			return false;
		}
		lookAt(hit.getLocation());
		mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
		player.swing(InteractionHand.MAIN_HAND);
		cooldown = 4;
		return true;
	}

	/** Walks to where the job can be done: first without touching anything, then by digging if that fails. */
	private void walkToWorkplace(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (job.arrivals > 3) {
			giveUp("no safe place to work from");
			return;
		}
		BlockPos target = job.pos;
		double reach = reach(player) - 0.4; // the player rarely stands exactly in the middle of a cell
		boolean fill = job.kind == Kind.FILL;
		LongOpenHashSet cells = Safety.standCells(level, target, feet -> {
			boolean onTop = feet.getX() == target.getX() && feet.getZ() == target.getZ();
			if (onTop && (fill || feet.getY() <= target.getY() || !Safety.hasSafeLanding(level, target))) {
				return false;
			}
			if (!fill && Safety.dropsOnto(level, feet, target)) {
				return false;
			}
			return fill ? Safety.placementHit(player, Safety.eyeAt(feet), target, reach, false) != null
					: Safety.visibleHit(player, Safety.eyeAt(feet), target, reach) != null;
		});
		boolean dig = false;
		if (job.stage == 0) {
			job.stage = 1;
			if (cells.isEmpty()) {
				return; // digging follows next tick
			}
		} else if (job.stage == 1 && !cells.contains(nav.feet().asLong())) {
			dig = true;
			job.stage = 2;
			for (Direction side : Direction.Plane.HORIZONTAL) {
				for (int dy = -1; dy <= 1; dy++) {
					cells.add(target.relative(side).above(dy).asLong());
				}
			}
		}
		if (cells.isEmpty()) {
			giveUp("no safe place to work from");
			return;
		}
		if (cells.contains(nav.feet().asLong())) {
			// Right cell but off-centre: step to the middle.
			job.arrivals++;
			cells.remove(nav.feet().asLong());
			if (cells.isEmpty()) {
				giveUp("no safe place to work from");
				return;
			}
		}
		action = "Walking to the next block";
		switch (travel(mc, cells, target, dig)) {
			case STARTED -> job.walking = true;
			case NEEDS_BLOCKS -> {
				needsScaffold = true;
				giveUp(NO_SCAFFOLD);
			}
			case NO_WAY -> {
				if (job.stage >= 2) {
					giveUp("no safe way to reach it");
				}
			}
		}
	}

	private enum Travel { STARTED, NEEDS_BLOCKS, NO_WAY }

	/**
	 * Goes to one of the cells. Short trips are planned here, bridging gaps with the scaffold;
	 * open paths, long trips and digging are left to Baritone.
	 */
	private Travel travel(Minecraft mc, LongOpenHashSet cells, BlockPos center, boolean dig) {
		if (dig) {
			nav.goTo(new CellGoal(cells, center), true, true);
			return Travel.STARTED;
		}
		Scaffold.Route route = Scaffold.plan(level, standingCell(mc.player), cells, center);
		if (route != null && route.blocks() > 0) {
			if (finished) {
				return Travel.NO_WAY; // do not litter the area that was just cleared
			}
			if (route.blocks() > Inv.countThrowaway(mc.player)) {
				return Travel.NEEDS_BLOCKS;
			}
			scaffold.start(route);
			return Travel.STARTED;
		}
		if (route == null && nav.feet().distSqr(center) < 20 * 20) {
			return Travel.NO_WAY;
		}
		nav.goTo(new CellGoal(cells, center), false, false);
		return Travel.STARTED;
	}

	/** The player's feet cell, or the one above the block that carries it while standing on an edge. */
	private BlockPos standingCell(LocalPlayer player) {
		BlockPos feet = nav.feet();
		if (Safety.isSolid(level, feet.below())) {
			return feet;
		}
		return Safety.support(player).stream().min(Comparator.comparingDouble(p -> p.distToCenterSqr(player.position())))
				.map(BlockPos::above).orElse(feet);
	}

	private void workOnPickup() {
		if (!job.item.isAlive() || job.arrivals > 1) {
			if (job.item.isAlive()) {
				ignoredItems.add(job.item.getId());
			}
			job = null;
			return;
		}
		action = "Collecting drops";
		nav.goTo(new GoalNear(job.item.blockPosition(), 1), false, false);
		job.walking = true;
	}

	private void workOnExplore() {
		if (job.arrivals > 0 || level.hasChunkAt(job.pos)) {
			job = null;
			return;
		}
		action = "Walking to an unloaded part of the area";
		job.stage++;
		nav.goTo(new GoalXZ(job.pos.getX(), job.pos.getZ()), job.stage >= 2, true);
		job.walking = true;
	}

	// ---- Choosing work ----

	private static final class Scan {
		final List<BlockPos> blocks = new ArrayList<>();
		final List<BlockPos> sources = new ArrayList<>();
		final List<BlockPos> flowing = new ArrayList<>();
		BlockPos unloaded;
		boolean undecidedBuild;
	}

	private Scan scanLayer(int y, BlockPos around, int radius) {
		BlockPos min = selection.min();
		BlockPos max = selection.max();
		int x0 = radius == Integer.MAX_VALUE ? min.getX() : Math.max(min.getX(), around.getX() - radius);
		int x1 = radius == Integer.MAX_VALUE ? max.getX() : Math.min(max.getX(), around.getX() + radius);
		int z0 = radius == Integer.MAX_VALUE ? min.getZ() : Math.max(min.getZ(), around.getZ() - radius);
		int z1 = radius == Integer.MAX_VALUE ? max.getZ() : Math.min(max.getZ(), around.getZ() + radius);
		Scan scan = new Scan();
		double nearestUnloaded = Double.MAX_VALUE;
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		for (int x = x0; x <= x1; x++) {
			for (int z = z0; z <= z1; z++) {
				p.set(x, y, z);
				if (!level.hasChunk(x >> 4, z >> 4)) {
					double d = p.distSqr(around);
					if (d < nearestUnloaded && !seenEmpty.contains(p.asLong()) && !skipped.containsKey(p) && !deferred.containsKey(p)) {
						nearestUnloaded = d;
						scan.unloaded = p.immutable();
					}
					continue;
				}
				BlockState s = level.getBlockState(p);
				if (s.isAir()) {
					seenEmpty.add(p.asLong());
				} else if (!skipped.containsKey(p) && !deferred.containsKey(p)) {
					if (Safety.isLiquid(s)) {
						(s.getFluidState().isSource() ? scan.sources : scan.flowing).add(p.immutable());
					} else {
						String keep = Protection.reasonToKeep(level, p, s);
						if (keep == null && mineBuilds != Boolean.TRUE && Protection.looksBuilt(s)) {
							if (mineBuilds == null) {
								scan.undecidedBuild = true;
								continue;
							}
							keep = "looks like a player build";
						}
						if (keep == null && Protection.carriesKept(level, p, skipped::containsKey)) {
							keep = "holds up a protected block";
						}
						if (keep != null) {
							skipped.put(p.immutable(), keep);
						} else {
							scan.blocks.add(p.immutable());
						}
					}
				}
			}
		}
		return scan;
	}

	private void chooseJob(Minecraft mc) {
		LocalPlayer player = mc.player;
		BlockPos feet = nav.feet();
		int budget = LAYER_BUDGET;
		while (budget > 0) {
			Scan scan = null;
			for (int radius : SCAN_RADII) {
				scan = scanLayer(cursorY, feet, radius);
				if (!scan.blocks.isEmpty() || !scan.sources.isEmpty()) {
					break;
				}
			}
			if (scan.undecidedBuild) {
				// Part of the area was out of sight when mining started.
				pause("Paused: this looks like a player build. Mine it?");
				ask(mc, findBuilds(level));
				return;
			}
			if (pickFrom(scan, player)) {
				foundWork = true;
				return;
			}
			budget -= selection.sizeX() * selection.sizeZ();
			if (!finishLayer()) {
				return;
			}
		}
	}

	private boolean pickFrom(Scan scan, LocalPlayer player) {
		Vec3 eye = player.getEyePosition();
		Comparator<BlockPos> nearest = Comparator.comparingDouble(p -> p.distToCenterSqr(eye));
		scan.blocks.sort(nearest);
		scan.sources.sort(nearest);
		scan.flowing.sort(nearest);
		int cells = selection.sizeX() * selection.sizeZ();
		layerDone = 1 - Math.min(1, (double) (scan.blocks.size() + scan.sources.size()) / cells);

		List<BlockPos> order = safeOrder(scan.blocks);
		List<BlockPos> support = Safety.support(player);
		for (BlockPos p : order) {
			if (p.distToCenterSqr(eye) > 36) {
				break;
			}
			if (!support.contains(p) && !Safety.dropsOnto(level, player.blockPosition(), p) && Safety.visibleHit(player, eye, p, reach(player)) != null) {
				job = new Job(Kind.BREAK, p, null);
				return true;
			}
		}
		if (!Inv.isFull(player) && pickUp(player, 8)) {
			return true;
		}
		BlockPos block = order.isEmpty() ? null : order.getFirst();
		BlockPos source = scan.sources.stream().filter(this::hasSolidNeighbour).findFirst().orElse(null);
		if (source != null && (block == null || nearest.compare(source, block) < 0)) {
			job = new Job(Kind.FILL, source, null);
		} else if (block != null) {
			job = new Job(Kind.BREAK, block, null);
		} else if (!scan.flowing.isEmpty()) {
			// Flowing liquid dries up by itself once its source is gone; only fill what stays.
			if (flowingWait++ < 100) {
				action = "Waiting for liquid to drain";
				cooldown = 1;
			} else {
				BlockPos p = scan.flowing.stream().filter(this::hasSolidNeighbour).findFirst().orElse(scan.flowing.getFirst());
				job = new Job(Kind.FILL, p, null);
			}
		} else if (scan.unloaded != null) {
			job = new Job(Kind.EXPLORE, scan.unloaded, null);
		} else {
			return false;
		}
		return true;
	}

	private boolean hasSolidNeighbour(BlockPos p) {
		for (Direction side : Direction.values()) {
			BlockPos n = p.relative(side);
			if (level.getBlockState(n).isFaceSturdy(level, n, side.getOpposite())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Blocks over a deep drop come last and are peeled from the far end back towards solid ground,
	 * so the player never cuts off the ledge it stands on.
	 */
	private List<BlockPos> safeOrder(List<BlockPos> blocks) {
		Set<BlockPos> hollow = new HashSet<>();
		List<BlockPos> result = new ArrayList<>();
		for (BlockPos p : blocks) {
			if (Safety.hasSafeLanding(level, p)) {
				result.add(p);
			} else {
				hollow.add(p);
			}
		}
		if (!result.isEmpty() || hollow.isEmpty()) {
			return result;
		}
		Map<BlockPos, Integer> distance = new HashMap<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		for (BlockPos p : hollow) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos n = p.relative(side);
				if (!hollow.contains(n) && Safety.hasSafeLanding(level, n)) {
					distance.put(p, 1);
					queue.add(p);
					break;
				}
			}
		}
		while (!queue.isEmpty()) {
			BlockPos p = queue.poll();
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos n = p.relative(side);
				if (hollow.contains(n) && !distance.containsKey(n)) {
					distance.put(n, distance.get(p) + 1);
					queue.add(n);
				}
			}
		}
		for (BlockPos p : blocks) {
			int own = distance.getOrDefault(p, Integer.MAX_VALUE);
			boolean carriesOthers = false;
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos n = p.relative(side);
				carriesOthers |= own != Integer.MAX_VALUE && hollow.contains(n) && distance.getOrDefault(n, 0) > own;
			}
			if (!carriesOthers) {
				result.add(p);
			}
		}
		return result;
	}

	private boolean pickUp(LocalPlayer player, double range) {
		if (!Config.get().collectBlocks) {
			return false;
		}
		AABB area = selection.box().inflate(3).intersect(player.getBoundingBox().inflate(range));
		if (!selection.box().inflate(3).intersects(player.getBoundingBox().inflate(range))) {
			return false;
		}
		ItemEntity item = level.getEntitiesOfClass(ItemEntity.class, area,
						e -> e.isAlive() && e.onGround() && !ignoredItems.contains(e.getId()) && !Safety.isLava(level, e.blockPosition()))
				.stream().min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
		if (item == null) {
			return false;
		}
		job = new Job(Kind.PICKUP, item.blockPosition(), item);
		return true;
	}

	/** Called when nothing is left to do in the current layer. False when mining is over or work was found. */
	private boolean finishLayer() {
		LocalPlayer player = Minecraft.getInstance().player;
		if (!deferred.isEmpty()) {
			if (progressSinceDefer) {
				deferred.clear();
				progressSinceDefer = false;
				return true;
			}
			if (needsScaffold && deferred.containsValue(NO_SCAFFOLD)) {
				stopSafely("Stopped before the edge: not enough scaffold blocks to cross the gap. " + summary());
				return false;
			}
			skipped.putAll(deferred);
		}
		if (!Inv.isFull(player) && pickUp(player, 48)) {
			return false;
		}
		// Falling gravel and bridge blocks can refill layers that were already done.
		int top = Math.min(selection.max().getY(), Math.max(cursorY, highestFeet + 2));
		int here = cursorY;
		highestFeet = nav.feet().getY();
		startLayer();
		for (int y = top; y > here; y--) {
			Scan scan = scanLayer(y, nav.feet(), Integer.MAX_VALUE);
			if (!scan.blocks.isEmpty() || !scan.sources.isEmpty()) {
				cursorY = y;
				return true;
			}
		}
		if (here > selection.min().getY()) {
			cursorY = here - 1;
			return true;
		}
		if (foundWork && sweeps < 3) {
			sweeps++;
			foundWork = false;
			cursorY = selection.max().getY();
			return true;
		}
		finished = true;
		stopSafely((skipped.isEmpty() ? "Done! " : "Finished, but not everything could be cleared. ") + summary());
		return false;
	}

	private String summary() {
		StringBuilder text = new StringBuilder("Mined " + mined + " blocks.");
		Map<String, Integer> reasons = new TreeMap<>();
		skipped.values().forEach(r -> reasons.merge(r, 1, Integer::sum));
		deferred.values().forEach(r -> reasons.merge(r, 1, Integer::sum));
		reasons.forEach((reason, count) -> text.append(" Skipped ").append(count).append(": ").append(reason).append('.'));
		return text.toString();
	}
}
