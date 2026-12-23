package neko.areaminer;

import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.utils.input.Input;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Fights or avoids hostile mobs. Only ever targets {@link Enemy} mobs that are an actual threat. */
final class Combat {
	private static final double MELEE_RANGE = 7;
	private static final double CREEPER_RANGE = 8;
	private static final double RANGED_RANGE = 16;
	private static final int IGNORE_TICKS = 200;

	private final Miner miner;
	private final Nav nav;
	/** Entity id to the game time until which it is ignored or considered unreachable. */
	private final Int2LongOpenHashMap ignored = new Int2LongOpenHashMap();
	private final Int2LongOpenHashMap unreachable = new Int2LongOpenHashMap();
	private int engagedId = -1;
	private int engagedTicks;
	private int retreatTicks;
	private int coverAttempts;
	private BlockPos chaseTarget;
	private boolean wentForGround;

	Combat(Miner miner, Nav nav) {
		this.miner = miner;
		this.nav = nav;
	}

	void reset() {
		ignored.clear();
		unreachable.clear();
		disengage();
	}

	private void disengage() {
		engagedId = -1;
		engagedTicks = 0;
		retreatTicks = 0;
		coverAttempts = 0;
		chaseTarget = null;
		wentForGround = false;
	}

	List<Mob> threats(Minecraft mc) {
		LocalPlayer player = mc.player;
		long now = mc.level.getGameTime();
		List<Mob> result = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof Mob mob && entity instanceof Enemy && mob.isAlive()
					&& (ignored.get(mob.getId()) <= now || player.distanceTo(mob) < 4 || hasHit(player, mob)) && isThreat(player, mob)) {
				result.add(mob);
			}
		}
		result.sort(Comparator.comparingDouble(player::distanceToSqr));
		return result;
	}

	private static boolean isThreat(LocalPlayer player, Mob mob) {
		double range = mob instanceof Creeper ? CREEPER_RANGE : isRanged(mob) || isBoss(mob) ? RANGED_RANGE : MELEE_RANGE;
		if (player.distanceTo(mob) > range || !player.hasLineOfSight(mob)) {
			return false;
		}
		// Endermen, zombified piglins, piglins and daylight spiders are peaceful until provoked.
		boolean mayBePeaceful = mob instanceof NeutralMob || mob instanceof Spider || mob instanceof Piglin || mob.hasCustomName();
		return !mayBePeaceful || mob.isAggressive() || hasHit(player, mob);
	}

	private static boolean hasHit(LocalPlayer player, Mob mob) {
		DamageSource lastHit = player.getLastDamageSource();
		return lastHit != null && lastHit.getEntity() == mob;
	}

	private static boolean isRanged(Mob mob) {
		if (mob instanceof Drowned) {
			return mob.isHolding(Items.TRIDENT);
		}
		return mob instanceof RangedAttackMob || mob instanceof Blaze || mob instanceof Ghast
				|| mob instanceof Shulker || mob instanceof Guardian || mob instanceof Breeze;
	}

	private static boolean isBoss(Mob mob) {
		return mob instanceof Warden || mob instanceof WitherBoss;
	}

	/** Returns true while combat needs the player; mining must wait. */
	boolean tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		List<Mob> threats = threats(mc);
		if (threats.isEmpty()) {
			if (retreatTicks > 0 && nav.isMoving(player.position())) {
				return true; // out of sight is not out of danger: finish the retreat
			}
			if (engagedId != -1) {
				nav.cancel();
				disengage();
			}
			return false;
		}
		Mob target = threats.getFirst();
		for (Mob mob : threats) {
			if (mob instanceof Creeper && player.distanceTo(mob) < 5) {
				target = mob;
				break;
			}
		}
		if (engagedId == -1) {
			nav.cancel();
		}
		if (engagedId != target.getId()) {
			engagedId = target.getId();
			engagedTicks = 0;
			chaseTarget = null;
		}
		engagedTicks++;
		String name = target.getType().getDescription().getString();

		boolean boss = isBoss(target);
		boolean weak = player.getHealth() <= Math.max(8, player.getMaxHealth() * 0.4F);
		if (boss || weak && retreatTicks < 400) {
			retreatTicks++;
			miner.setAction("Retreating from " + name);
			if (retreat(mc, threats)) {
				if (boss && retreatTicks > 200) {
					miner.stop("A " + name + " is nearby. This is not a fight you can win.");
				}
				return true;
			}
		}
		miner.setAction("Fighting " + name);
		if (target instanceof Creeper creeper) {
			fightCreeper(mc, creeper, threats);
			return true;
		}
		double distance = player.distanceTo(target);
		if (distance > 3 && !nav.isMoving(player.position()) && !wentForGround
				&& !Safety.isSafeSpot(mc.level, nav.feet())) {
			// Knockback next to a hole kills: take the fight to solid ground first.
			wentForGround = true;
			LongOpenHashSet spots = Safety.safeSpotsAround(mc.level, nav.feet(), 6);
			if (!spots.isEmpty()) {
				nav.goTo(new CellGoal(spots, nav.feet()), false, false);
				return true;
			}
		}
		if (canHit(player, target)) {
			nav.cancel();
			// Hit and run: stay out of their reach while the attack recharges.
			boolean ready = player.getAttackStrengthScale(0.5F) >= 1;
			if (ready || isRanged(target) || distance > 2.7 || !stepAway(mc, threats)) {
				strike(mc, target);
			}
			return true;
		}
		if (isRanged(target)) {
			approachOrCover(mc, target);
		} else if (engagedTicks > 100) {
			ignored.put(target.getId(), mc.level.getGameTime() + IGNORE_TICKS);
		} else if (!nav.isMoving(player.position())) {
			hold(mc, target);
			miner.lookAt(target.getEyePosition());
		}
		return true;
	}

	private static boolean canHit(LocalPlayer player, Entity target) {
		return player.isWithinEntityInteractionRange(target, 0) && player.hasLineOfSight(target);
	}

	private void hold(Minecraft mc, Mob target) {
		// A sword sweep would also hit pets, villagers, animals or players standing next to the target.
		boolean bystander = !mc.level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(1.5, 0.5, 1.5),
				e -> e != mc.player && !(e instanceof Enemy)).isEmpty();
		int weapon = Inv.bestWeapon(mc.player, !bystander);
		if (weapon == Inv.NONE || !Inv.hold(mc, weapon)) {
			Inv.holdNothing(mc.player);
		}
	}

	private void strike(Minecraft mc, Mob target) {
		LocalPlayer player = mc.player;
		hold(mc, target);
		miner.lookAt(target.getBoundingBox().getCenter());
		if (player.getAttackStrengthScale(0.5F) >= 1) {
			mc.gameMode.attack(player, target);
			player.swing(InteractionHand.MAIN_HAND);
		}
	}

	private void fightCreeper(Minecraft mc, Creeper creeper, List<Mob> threats) {
		LocalPlayer player = mc.player;
		boolean lit = creeper.getSwellDir() > 0 || creeper.isIgnited();
		hold(mc, creeper);
		boolean ready = player.getAttackStrengthScale(0.5F) >= 1;
		if (canHit(player, creeper) && ready && creeper.getSwelling(1) < 0.5F) {
			nav.cancel();
			strike(mc, creeper);
			return;
		}
		if (lit || player.distanceTo(creeper) < (ready ? 2.5 : 6)) {
			nav.cancel();
			if (stepAway(mc, threats)) {
				return;
			}
			if (canHit(player, creeper)) {
				strike(mc, creeper); // cornered
				return;
			}
		}
		miner.lookAt(creeper.getEyePosition());
		if (engagedTicks > 200) {
			ignored.put(creeper.getId(), mc.level.getGameTime() + IGNORE_TICKS / 4);
			engagedTicks = 0;
		}
	}

	private static double clearance(Vec3 point, List<Mob> dangers) {
		return dangers.stream().mapToDouble(m -> m.position().distanceToSqr(point)).min().orElse(0);
	}

	/** Runs in the walkable direction that gains the most distance. False if every direction is unsafe. */
	private boolean stepAway(Minecraft mc, List<Mob> dangers) {
		LocalPlayer player = mc.player;
		Level level = mc.level;
		BlockPos feet = nav.feet();
		Vec3 best = null;
		double bestDistance = clearance(player.position(), dangers);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) {
					continue;
				}
				boolean clear = true;
				for (int step = 1; step <= 3 && clear; step++) {
					clear = isWalkable(level, feet.offset(dx * step, 0, dz * step))
							&& (dx == 0 || dz == 0 || isWalkable(level, feet.offset(dx * step, 0, dz * (step - 1)))
							&& isWalkable(level, feet.offset(dx * (step - 1), 0, dz * step)));
				}
				Vec3 goal = Vec3.atBottomCenterOf(feet.offset(dx * 3, 0, dz * 3));
				if (clear && clearance(goal, dangers) > bestDistance) {
					bestDistance = clearance(goal, dangers);
					best = goal;
				}
			}
		}
		if (best == null) {
			return false;
		}
		miner.lookAt(new Vec3(best.x, player.getEyeY(), best.z));
		nav.hold(Input.MOVE_FORWARD, Input.SPRINT);
		return true;
	}

	private static boolean isWalkable(Level level, BlockPos cell) {
		return !Safety.isSolid(level, cell) && !Safety.isSolid(level, cell.above()) && level.getFluidState(cell).isEmpty()
				&& Safety.isSolid(level, cell.below()) && Safety.hasSafeLanding(level, cell);
	}

	private boolean retreat(Minecraft mc, List<Mob> threats) {
		LocalPlayer player = mc.player;
		Mob nearest = threats.getFirst();
		if (nav.isMoving(player.position())) {
			return true;
		}
		if (canHit(player, nearest) && player.getAttackStrengthScale(0.5F) >= 1 && !(nearest instanceof Creeper)) {
			strike(mc, nearest); // buys distance through knockback
		}
		if (retreatTicks % 10 == 1) {
			BlockPos[] from = threats.stream().map(Entity::blockPosition).toArray(BlockPos[]::new);
			nav.goTo(new GoalRunAway(20, from), false, false);
			return true;
		}
		return stepAway(mc, threats);
	}

	private void approachOrCover(Minecraft mc, Mob target) {
		LocalPlayer player = mc.player;
		long now = mc.level.getGameTime();
		if (unreachable.get(target.getId()) <= now) {
			boolean moving = nav.isMoving(player.position());
			if (chaseTarget == null || moving && chaseTarget.distSqr(target.blockPosition()) > 9) {
				chaseTarget = target.blockPosition();
				nav.goTo(new GoalNear(chaseTarget, 2), false, false);
				return;
			}
			if (moving && engagedTicks < 200) {
				return;
			}
			if (nav.arrived() && engagedTicks < 200) {
				chaseTarget = null; // it moved on; follow
				return;
			}
			nav.cancel();
			unreachable.put(target.getId(), now + 600);
		}
		miner.setAction("Taking cover from " + target.getType().getDescription().getString());
		if (coverAttempts++ < 40 && player.onGround()) {
			Direction toMob = Direction.getApproximateNearest(target.getX() - player.getX(), 0, target.getZ() - player.getZ());
			BlockPos front = nav.feet().relative(toMob);
			for (BlockPos cell : new BlockPos[]{front, front.above()}) {
				if (!Safety.isSolid(mc.level, cell)) {
					miner.placeAt(mc, cell);
					return;
				}
			}
		}
		if (coverAttempts > 40) {
			// Neither reachable nor blockable: get out of its sight, then carry on.
			if (!nav.isMoving(player.position())) {
				if (coverAttempts > 45) {
					ignored.put(target.getId(), now + IGNORE_TICKS);
					coverAttempts = 0;
				} else {
					nav.goTo(new GoalRunAway(20, target.blockPosition()), false, false);
				}
			}
		}
	}
}
