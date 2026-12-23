package neko.areaminer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Read-only questions about the world: is it safe to break, stand, fall or place here? */
public final class Safety {
	/** Deepest drop allowed right now. Kept up to date by {@link #updateMaxFall}. */
	static volatile int maxFall = 3;
	static final double EYE_HEIGHT = 1.62;

	private static final Direction[] UP_AND_SIDES =
			{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
	static final Set<Block> HARMFUL_FLOOR = Set.of(
			Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE,
			Blocks.POWDER_SNOW, Blocks.POINTED_DRIPSTONE, Blocks.SWEET_BERRY_BUSH, Blocks.FIRE,
			Blocks.SOUL_FIRE, Blocks.WITHER_ROSE);

	private Safety() {
	}

	/** The No Fall Damage option. Hosted worlds skip the damage; for other servers see LocalPlayerMixin. */
	public static boolean ignoresFalls(Player player) {
		return Config.get().noFallDamage && (player == Minecraft.getInstance().player || TridentTweaks.isHosting()
				&& player.getUUID().equals(Minecraft.getInstance().getGameProfile().id()));
	}

	/** Damage a fall from this height would deal to the player now, after enchantments and effects. */
	static float fallDamage(LocalPlayer player, double height) {
		if (player.hasEffect(MobEffects.SLOW_FALLING) || player.getAbilities().invulnerable || ignoresFalls(player)) {
			return 0;
		}
		double damage = Math.floor((height + 1.0E-6 - player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE))
				* player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER));
		if (damage <= 0) {
			return 0;
		}
		MobEffectInstance resistance = player.getEffect(MobEffects.RESISTANCE);
		if (resistance != null) {
			damage *= Math.max(0, 1 - 0.2 * (resistance.getAmplifier() + 1));
		}
		// Plain armour points do not help against falls; Protection and Feather Falling do.
		int points = 0;
		for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack armor = player.getItemBySlot(slot);
			points += Inv.level(player, armor, Enchantments.PROTECTION) + 3 * Inv.level(player, armor, Enchantments.FEATHER_FALLING);
		}
		return (float) (damage * (1 - Math.min(points, 20) / 25.0));
	}

	/**
	 * The deepest drop within the setting that is acceptable. Up to three blocks that means no damage at all.
	 * Only a higher setting accepts damage, and never so much that less than five hearts remain.
	 */
	static void updateMaxFall(LocalPlayer player) {
		int setting = Config.get().maxFallHeight;
		int allowed = 1;
		for (int height = 2; height <= setting; height++) {
			float damage = fallDamage(player, height);
			if (damage > 0 && (setting <= 3 || player.getHealth() - damage < 10)) {
				break;
			}
			allowed = height;
		}
		maxFall = allowed;
	}

	static boolean isSolid(Level level, BlockPos pos) {
		return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	static boolean isLiquid(BlockState state) {
		return state.getBlock() instanceof LiquidBlock;
	}

	static boolean isLava(Level level, BlockPos pos) {
		return level.getFluidState(pos).is(FluidTags.LAVA);
	}

	/** Falling from the given cell (which is or becomes empty) ends on harmless ground after a harmless drop. */
	static boolean hasSafeLanding(Level level, BlockPos cell) {
		for (int depth = 1; depth <= maxFall; depth++) {
			BlockPos below = cell.below(depth);
			BlockState state = level.getBlockState(below);
			if (HARMFUL_FLOOR.contains(state.getBlock()) || !state.getFluidState().isEmpty()) {
				return false;
			}
			if (isSolid(level, below)) {
				// Gravel over a hole is no floor: it drops as soon as a neighbour changes.
				return !(state.getBlock() instanceof FallingBlock) || !FallingBlock.isFree(level.getBlockState(below.below()));
			}
		}
		return false;
	}

	/** Blocks currently carrying the player. */
	static List<BlockPos> support(LocalPlayer player) {
		AABB box = player.getBoundingBox();
		int y = (int) Math.floor(box.minY - 0.01);
		List<BlockPos> result = new ArrayList<>(4);
		for (BlockPos p : BlockPos.betweenClosed((int) Math.floor(box.minX), y, (int) Math.floor(box.minZ),
				(int) Math.floor(box.maxX), y, (int) Math.floor(box.maxZ))) {
			if (isSolid(player.level(), p)) {
				result.add(p.immutable());
			}
		}
		return result;
	}

	/** True if breaking the block would drop the player somewhere deadly. */
	static boolean dropsPlayer(LocalPlayer player, BlockPos target) {
		Level level = player.level();
		List<BlockPos> support = support(player);
		for (BlockPos s : support) {
			boolean floatingGravel = level.getBlockState(s).getBlock() instanceof FallingBlock
					&& FallingBlock.isFree(level.getBlockState(s.below()));
			if (!s.equals(target) && !floatingGravel) {
				return false;
			}
		}
		return !support.isEmpty() && support.stream().anyMatch(s -> !hasSafeLanding(level, s));
	}

	/** A liquid that would run into the target's space once it is broken, or null. */
	static BlockPos liquidBehind(Level level, BlockPos target) {
		BlockPos cell = target;
		do {
			for (Direction side : UP_AND_SIDES) {
				// Includes waterlogged blocks and water plants, which leak just the same.
				if (!level.getFluidState(cell.relative(side)).isEmpty()) {
					return cell.relative(side);
				}
			}
			cell = cell.above();
			// Gravel and sand on top come down too and uncover their own neighbours.
		} while (level.getBlockState(cell).getBlock() instanceof FallingBlock);
		return null;
	}

	/** True if breaking the target would bring gravel or sand down on somebody standing at the given feet cell. */
	static boolean dropsOnto(Level level, BlockPos feet, BlockPos target) {
		for (int up = 2; up < 24; up++) {
			BlockPos p = feet.above(up);
			BlockState state = level.getBlockState(p);
			if (p.equals(target)) {
				return level.getBlockState(p.above()).getBlock() instanceof FallingBlock;
			}
			if (state.getBlock() instanceof FallingBlock) {
				// Hanging gravel comes down as soon as one of its neighbours changes.
				boolean hanging = FallingBlock.isFree(level.getBlockState(p.below()));
				for (BlockPos g = p; hanging && level.getBlockState(g).getBlock() instanceof FallingBlock; g = g.above()) {
					if (g.distManhattan(target) == 1) {
						return true;
					}
				}
				return false;
			}
			if (!state.isAir()) {
				return false;
			}
		}
		return false;
	}

	/** The point on the block that is visible from the eye and within reach, or null. */
	static BlockHitResult visibleHit(LocalPlayer player, Vec3 eye, BlockPos pos, double reach) {
		Level level = player.level();
		VoxelShape shape = level.getBlockState(pos).getShape(level, pos);
		if (shape.isEmpty()) {
			return null;
		}
		AABB box = shape.bounds().move(pos);
		Vec3 center = box.getCenter();
		BlockHitResult hit = clip(player, eye, center, pos, null, reach);
		for (Direction side : Direction.values()) {
			if (hit != null) {
				break;
			}
			Vec3 face = faceCenter(box, side);
			if (eye.subtract(face).dot(side.getUnitVec3()) > 0) {
				hit = clip(player, eye, face, pos, null, reach);
			}
		}
		return hit;
	}

	/** Where to click so that a held block lands in the (empty or liquid) cell, or null. */
	static BlockHitResult placementHit(LocalPlayer player, Vec3 eye, BlockPos cell, double reach, boolean needsSight) {
		Level level = player.level();
		for (Direction side : Direction.values()) {
			BlockPos against = cell.relative(side);
			BlockState state = level.getBlockState(against);
			Direction face = side.getOpposite();
			if (!state.isFaceSturdy(level, against, face) || state.hasBlockEntity() || state.getMenuProvider(level, against) != null) {
				continue;
			}
			Vec3 point = faceCenter(new AABB(against), face);
			if (eye.distanceTo(point) > reach) {
				continue;
			}
			if (!needsSight) {
				return new BlockHitResult(point, face, against, false);
			}
			BlockHitResult hit = eye.subtract(point).dot(face.getUnitVec3()) > 0
					? clip(player, eye, point, against, face, reach) : null;
			if (hit != null) {
				return hit;
			}
		}
		return null;
	}

	private static Vec3 faceCenter(AABB box, Direction side) {
		return box.getCenter().add(side.getStepX() * box.getXsize() / 2, side.getStepY() * box.getYsize() / 2,
				side.getStepZ() * box.getZsize() / 2);
	}

	private static BlockHitResult clip(LocalPlayer player, Vec3 eye, Vec3 point, BlockPos expected, Direction face, double reach) {
		Vec3 end = point.add(point.subtract(eye).normalize().scale(0.05));
		BlockHitResult hit = player.level().clip(
				new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		boolean ok = hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(expected)
				&& (face == null || hit.getDirection() == face) && hit.getLocation().distanceTo(eye) <= reach;
		return ok ? hit : null;
	}

	/** Cells around the target whose eye position satisfies the test and that have room for the player. */
	static LongOpenHashSet standCells(Level level, BlockPos target, Predicate<BlockPos> allowed) {
		LongOpenHashSet cells = new LongOpenHashSet();
		for (BlockPos p : BlockPos.betweenClosed(target.offset(-4, -3, -4), target.offset(4, 3, 4))) {
			if (!isSolid(level, p) && !isSolid(level, p.above())
					&& level.getFluidState(p).isEmpty() && allowed.test(p)) {
				cells.add(p.asLong());
			}
		}
		return cells;
	}

	static Vec3 eyeAt(BlockPos feet) {
		return Vec3.atBottomCenterOf(feet).add(0, EYE_HEIGHT, 0);
	}

	/** Solid harmless floor, headroom, no lava or falling blocks around, and no deep drop within two blocks. */
	static boolean isSafeSpot(Level level, BlockPos feet) {
		if (isSolid(level, feet) || isSolid(level, feet.above()) || !level.getFluidState(feet).isEmpty()
				|| !hasSafeLanding(level, feet) || !isSolid(level, feet.below())) {
			return false;
		}
		for (BlockPos p : BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, 3, 2))) {
			if (isLava(level, p)) {
				return false;
			}
		}
		for (int up = 2; up < 12; up++) {
			BlockState state = level.getBlockState(feet.above(up));
			if (state.getBlock() instanceof FallingBlock) {
				return false;
			}
			if (!state.isAir()) {
				break;
			}
		}
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				BlockPos column = feet.offset(dx, 0, dz);
				if (!isSolid(level, column) && !hasSafeLanding(level, column)) {
					return false;
				}
			}
		}
		return true;
	}

	static LongOpenHashSet safeSpotsAround(Level level, BlockPos feet, int radius) {
		LongOpenHashSet cells = new LongOpenHashSet();
		for (BlockPos p : BlockPos.betweenClosed(feet.offset(-radius, -4, -radius), feet.offset(radius, 4, radius))) {
			if (isSafeSpot(level, p)) {
				cells.add(p.asLong());
			}
		}
		return cells;
	}
}
