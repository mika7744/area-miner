package neko.areaminer;

import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;

/** Reached when the player's feet are in any of the given cells. Immutable: Baritone reads it off-thread. */
record CellGoal(LongOpenHashSet cells, BlockPos center) implements Goal {
	@Override
	public boolean isInGoal(int x, int y, int z) {
		return cells.contains(BlockPos.asLong(x, y, z));
	}

	@Override
	public double heuristic(int x, int y, int z) {
		return GoalBlock.calculate(x - center.getX(), y - center.getY(), z - center.getZ());
	}
}
