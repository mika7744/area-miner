package neko.areaminer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Decides which blocks must not be mined, and which look like somebody built them. */
final class Protection {
	private static final List<TagKey<Block>> BUILD_TAGS = List.of(BlockTags.PLANKS, BlockTags.WOOL, BlockTags.WOOL_CARPETS,
			BlockTags.STONE_BRICKS, BlockTags.STAIRS, BlockTags.SLABS, BlockTags.WALLS, BlockTags.FENCES,
			BlockTags.FENCE_GATES, BlockTags.DOORS, BlockTags.TRAPDOORS, BlockTags.BUTTONS, BlockTags.PRESSURE_PLATES,
			BlockTags.IMPERMEABLE, BlockTags.BANNERS, BlockTags.CANDLES, BlockTags.FLOWER_POTS, BlockTags.RAILS,
			BlockTags.LANTERNS, BlockTags.BARS, BlockTags.CONCRETE_POWDER, BlockTags.CAMPFIRES);
	private static final Set<Block> BUILD_BLOCKS = Set.of(Blocks.BRICKS, Blocks.NETHER_BRICKS, Blocks.QUARTZ_BLOCK,
			Blocks.SMOOTH_STONE, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_DIORITE, Blocks.POLISHED_GRANITE,
			Blocks.POLISHED_DEEPSLATE, Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.BOOKSHELF, Blocks.LADDER,
			Blocks.TORCH, Blocks.WALL_TORCH, Blocks.SOUL_TORCH, Blocks.SOUL_WALL_TORCH, Blocks.REDSTONE_WIRE,
			Blocks.REPEATER, Blocks.COMPARATOR, Blocks.PISTON, Blocks.STICKY_PISTON, Blocks.OBSERVER,
			Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WALL_TORCH, Blocks.REDSTONE_LAMP, Blocks.LEVER, Blocks.BEACON,
			Blocks.GLASS_PANE, Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK, Blocks.DIAMOND_BLOCK, Blocks.EMERALD_BLOCK,
			Blocks.NETHERITE_BLOCK, Blocks.HAY_BLOCK, Blocks.FARMLAND, Blocks.TNT);

	private Protection() {
	}

	/** Why the block must stay, or null if it may be mined. */
	static String reasonToKeep(Level level, BlockPos pos, BlockState state) {
		Block block = state.getBlock();
		if (state.getDestroySpeed(level, pos) < 0 || block instanceof GameMasterBlock) {
			return "unbreakable";
		}
		Set<Block> list = Config.get().protectedSet();
		if (list.contains(block)) {
			return "protected block";
		}
		if ((block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) && list.contains(Blocks.NETHER_PORTAL)) {
			for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
				if (level.getBlockState(p).is(Blocks.NETHER_PORTAL)) {
					return "portal frame";
				}
			}
		}
		// Containers added by other mods cannot be listed in advance.
		if (state.hasBlockEntity() && !BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")
				&& level.getBlockEntity(pos) instanceof Container) {
			return "container";
		}
		return null;
	}

	/** True if a block that has to stay (an anvil, a sign, ...) would fall or pop off without this one. */
	static boolean carriesKept(Level level, BlockPos pos, Predicate<BlockPos> kept) {
		for (Direction side : Direction.values()) {
			BlockPos n = pos.relative(side);
			BlockState state = level.getBlockState(n);
			boolean attached;
			if (side == Direction.UP) {
				attached = state.getBlock() instanceof FallingBlock || state.getCollisionShape(level, n).isEmpty();
			} else if (side == Direction.DOWN) {
				attached = state.is(BlockTags.CEILING_HANGING_SIGNS);
			} else {
				attached = state.getCollisionShape(level, n).isEmpty() && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
						&& state.getValue(BlockStateProperties.HORIZONTAL_FACING) == side;
			}
			if (attached && !state.isAir() && (kept.test(n) || reasonToKeep(level, n, state) != null)) {
				return true;
			}
		}
		return false;
	}

	static boolean looksBuilt(BlockState state) {
		if (BUILD_BLOCKS.contains(state.getBlock())) {
			return true;
		}
		for (TagKey<Block> tag : BUILD_TAGS) {
			if (state.is(tag)) {
				return true;
			}
		}
		String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return path.endsWith("_concrete") || path.endsWith("_glazed_terracotta") || path.endsWith("_glass_pane");
	}

	/** Blocks Baritone may never dig through on its way. */
	static List<Block> neverDigThrough() {
		Set<Block> result = new HashSet<>(Config.get().protectedSet());
		result.add(Blocks.OBSIDIAN);
		result.add(Blocks.CRYING_OBSIDIAN);
		for (Block block : BuiltInRegistries.BLOCK) {
			if (looksBuilt(block.defaultBlockState())) {
				result.add(block);
			}
		}
		return List.copyOf(result);
	}
}
