package neko.areaminer;

import baritone.api.utils.input.Input;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import neko.areaminer.mixin.ClientLevelAccessor;
import neko.areaminer.mixin.PredictionAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Crosses gaps by placing blocks underfoot: straight, diagonally and upwards.
 * Plans a short route first, then walks it and only steps on blocks the server has confirmed.
 */
final class Scaffold {
	/** Feet cells to walk through, and how many blocks have to be placed on the way. */
	record Route(List<BlockPos> steps, int blocks) {
	}

	enum Result { RUNNING, DONE, FAILED, OUT_OF_BLOCKS }

	private static final int MAX_NODES = 12_000;
	private static final int STEP_TIMEOUT = 100;
	private static final double PLACE_COST = 5;

	private final Miner miner;
	private final Nav nav;
	private List<BlockPos> steps;
	private int index;
	private int stepTicks;
	private int previousSlot = Inv.NONE;

	Scaffold(Miner miner, Nav nav) {
		this.miner = miner;
		this.nav = nav;
	}

	boolean isActive() {
		return steps != null;
	}

	void start(Route route) {
		steps = route.steps;
		index = 1;
		stepTicks = 0;
	}

	/** Ends the walk and puts the previously held tool back into the hand. */
	void cancel() {
		steps = null;
		LocalPlayer player = Minecraft.getInstance().player;
		if (previousSlot != Inv.NONE && player != null) {
			player.getInventory().setSelectedSlot(previousSlot);
		}
		previousSlot = Inv.NONE;
	}

	// ---- Planning ----

	/** Cheapest way on foot to one of the cells, bridging where needed. Null if there is none nearby. */
	static Route plan(Level level, BlockPos start, LongSet goals, BlockPos center) {
		record Node(long pos, double total) {
		}
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.total, b.total));
		Long2DoubleOpenHashMap cost = new Long2DoubleOpenHashMap();
		Long2LongOpenHashMap parent = new Long2LongOpenHashMap();
		LongOpenHashSet closed = new LongOpenHashSet();
		cost.defaultReturnValue(Double.MAX_VALUE);
		cost.put(start.asLong(), 0);
		open.add(new Node(start.asLong(), 0));
		while (!open.isEmpty() && closed.size() < MAX_NODES) {
			long current = open.poll().pos;
			if (!closed.add(current)) {
				continue;
			}
			if (goals.contains(current)) {
				return route(level, start, current, parent);
			}
			BlockPos from = BlockPos.of(current);
			for (int dx = -1; dx <= 1; dx++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx == 0 && dz == 0) {
						continue;
					}
					for (int dy = 1; dy >= -Safety.maxFall; dy--) {
						if (dy != 0 && dx != 0 && dz != 0) {
							continue;
						}
						BlockPos to = from.offset(dx, dy, dz);
						double step = stepCost(level, from, to);
						double total = cost.get(current) + step;
						if (step < Double.MAX_VALUE && total < cost.get(to.asLong())) {
							cost.put(to.asLong(), total);
							parent.put(to.asLong(), current);
							open.add(new Node(to.asLong(), total + Math.max(0, Math.sqrt(to.distSqr(center)) - 5)));
						}
					}
				}
			}
		}
		return null;
	}

	private static Route route(Level level, BlockPos start, long goal, Long2LongOpenHashMap parent) {
		List<BlockPos> steps = new ArrayList<>();
		for (long p = goal; p != start.asLong(); p = parent.get(p)) {
			steps.add(BlockPos.of(p));
		}
		steps.add(start);
		Collections.reverse(steps);
		int blocks = 0;
		for (int i = 1; i < steps.size(); i++) {
			blocks += missing(level, steps.get(i - 1), steps.get(i));
		}
		return new Route(steps, blocks);
	}

	private static double stepCost(Level level, BlockPos from, BlockPos to) {
		if (!isOpen(level, to)) {
			return Double.MAX_VALUE;
		}
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		int dz = to.getZ() - from.getZ();
		boolean diagonal = dx != 0 && dz != 0;
		if (diagonal && (!isOpen(level, from.offset(dx, 0, 0)) || !isOpen(level, from.offset(0, 0, dz)))) {
			return Double.MAX_VALUE;
		}
		if (dy > 0 && Safety.isSolid(level, from.above(2))) {
			return Double.MAX_VALUE;
		}
		for (int y = 0; y > dy; y--) {
			if (!isOpen(level, from.offset(dx, y, dz))) {
				return Double.MAX_VALUE;
			}
		}
		BlockPos floor = to.below();
		boolean solid = Safety.isSolid(level, floor);
		if (solid ? !isGoodFloor(level, floor) : dy < 0 || !level.getBlockState(floor).canBeReplaced()) {
			return Double.MAX_VALUE;
		}
		return (diagonal ? 1.41 : 1) + (dy > 0 ? 1 : -0.5 * dy) + PLACE_COST * missing(level, from, to);
	}

	private static boolean isOpen(Level level, BlockPos feet) {
		return !Safety.isSolid(level, feet) && !Safety.isSolid(level, feet.above())
				&& level.getFluidState(feet).isEmpty() && level.getFluidState(feet.above()).isEmpty();
	}

	private static boolean isGoodFloor(Level level, BlockPos floor) {
		BlockState state = level.getBlockState(floor);
		return !Safety.HARMFUL_FLOOR.contains(state.getBlock())
				&& !(state.getBlock() instanceof FallingBlock && FallingBlock.isFree(level.getBlockState(floor.below())));
	}

	/** Blocks to place before stepping: the floor, plus a helper if the floor would have nothing to stick to. */
	private static int missing(Level level, BlockPos from, BlockPos to) {
		if (Safety.isSolid(level, to.below())) {
			return 0;
		}
		boolean attached = to.getY() == from.getY() && (to.getX() == from.getX() || to.getZ() == from.getZ())
				|| hasFace(level, to.below());
		return attached ? 1 : 2;
	}

	private static boolean hasFace(Level level, BlockPos cell) {
		for (Direction side : Direction.values()) {
			BlockPos n = cell.relative(side);
			if (level.getBlockState(n).isFaceSturdy(level, n, side.getOpposite())) {
				return true;
			}
		}
		return false;
	}

	/** The next block to place for this step, or null if the way is complete. */
	private static BlockPos nextBlock(Level level, BlockPos from, BlockPos to) {
		BlockPos floor = to.below();
		if (Safety.isSolid(level, floor)) {
			return null;
		}
		if (hasFace(level, floor)) {
			return floor;
		}
		if (to.getY() > from.getY()) {
			return floor.below();
		}
		return new BlockPos(to.getX(), floor.getY(), from.getZ());
	}

	// ---- Walking ----

	Result tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (index >= steps.size()) {
			cancel();
			return Result.DONE;
		}
		BlockPos from = steps.get(index - 1);
		BlockPos to = steps.get(index);
		if (stepTicks++ > STEP_TIMEOUT || player.getY() < Math.min(from.getY(), to.getY()) - 0.6) {
			cancel();
			return Result.FAILED;
		}
		Vec3 goal = Vec3.atBottomCenterOf(to);
		double off = Math.max(Math.abs(player.getX() - goal.x), Math.abs(player.getZ() - goal.z));
		if (off < 0.3 && player.onGround() && Math.abs(player.getY() - to.getY()) < 0.6) {
			index++;
			stepTicks = 0;
			return Result.RUNNING;
		}
		BlockPos block = nextBlock(mc.level, from, to);
		if (block != null) {
			return place(mc, from, block);
		}
		if (isUnconfirmed(mc, to.below()) || isUnconfirmed(mc, from.below())) {
			nav.hold(Input.SNEAK);
			return Result.RUNNING;
		}
		miner.setAction("Walking to the next block");
		miner.lookAt(new Vec3(goal.x, player.getEyeY(), goal.z));
		nav.hold(Input.MOVE_FORWARD);
		if (to.getY() > player.getY() + 0.6 && off < 1.4) {
			nav.hold(Input.JUMP);
		}
		return Result.RUNNING;
	}

	private Result place(Minecraft mc, BlockPos from, BlockPos block) {
		LocalPlayer player = mc.player;
		miner.setAction("Bridging");
		int slot = Inv.throwaway(player);
		if (slot == Inv.NONE) {
			nav.hold(Input.SNEAK);
			cancel();
			return Result.OUT_OF_BLOCKS;
		}
		if (previousSlot == Inv.NONE) {
			previousSlot = player.getInventory().getSelectedSlot();
		}
		if (!Inv.hold(mc, slot)) {
			nav.hold(Input.SNEAK);
			return Result.RUNNING;
		}
		if (player.getBoundingBox().intersects(new AABB(block))) {
			steer(player, Vec3.atBottomCenterOf(from)); // step back to make room
			nav.hold(Input.SNEAK);
			return Result.RUNNING;
		}
		BlockHitResult hit = player.onGround() ? Safety.placementHit(player, player.getEyePosition(), block,
				player.blockInteractionRange() - 0.1, true) : null;
		if (hit != null) {
			miner.lookAt(hit.getLocation());
			nav.hold(Input.SNEAK);
			mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
			player.swing(InteractionHand.MAIN_HAND);
			return Result.RUNNING;
		}
		// Lean over the edge until the side of the block we stand on comes into view.
		Vec3 target = Vec3.atBottomCenterOf(block);
		double edge = Math.max(Math.abs(player.getX() - target.x), Math.abs(player.getZ() - target.z)) - 0.5;
		steer(player, target);
		if (edge < 0.3) {
			nav.hold(Input.SNEAK);
		}
		return Result.RUNNING;
	}

	private void steer(LocalPlayer player, Vec3 target) {
		miner.lookAt(new Vec3(target.x, player.getEyeY(), target.z));
		nav.hold(Input.MOVE_FORWARD);
	}

	/** True while our own placement there is only predicted and not yet acknowledged by the server. */
	private static boolean isUnconfirmed(Minecraft mc, BlockPos pos) {
		return ((PredictionAccessor) ((ClientLevelAccessor) mc.level).areaMiner$predictions()).areaMiner$pending().containsKey(pos.asLong());
	}
}
