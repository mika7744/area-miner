package neko.areaminer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** The two corners picked by the player. Either may be null until it is set. */
public final class Selection {
	public BlockPos corner1;
	public BlockPos corner2;

	public boolean isComplete() {
		return corner1 != null && corner2 != null;
	}

	public void clear() {
		corner1 = null;
		corner2 = null;
	}

	public BlockPos min() {
		return BlockPos.min(corner1, corner2);
	}

	public BlockPos max() {
		return BlockPos.max(corner1, corner2);
	}

	public int sizeX() {
		return max().getX() - min().getX() + 1;
	}

	public int sizeY() {
		return max().getY() - min().getY() + 1;
	}

	public int sizeZ() {
		return max().getZ() - min().getZ() + 1;
	}

	public long volume() {
		return (long) sizeX() * sizeY() * sizeZ();
	}

	public AABB box() {
		return AABB.encapsulatingFullBlocks(min(), max());
	}

	public boolean contains(BlockPos p) {
		BlockPos a = min();
		BlockPos b = max();
		return p.getX() >= a.getX() && p.getX() <= b.getX()
				&& p.getY() >= a.getY() && p.getY() <= b.getY()
				&& p.getZ() >= a.getZ() && p.getZ() <= b.getZ();
	}
}
