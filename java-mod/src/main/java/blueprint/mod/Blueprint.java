package blueprint.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Edition-neutral contents of one file: non-air cells, explicit air, and what could not be carried over. */
public final class Blueprint {
	public record Cell(BlockState state, int region) {}
	public final String name, format;
	public final LinkedHashMap<BlockPos, Cell> cells = new LinkedHashMap<>();
	public final Set<BlockPos> air = new HashSet<>();
	public final List<String> regions = new ArrayList<>(), warnings = new ArrayList<>();
	Blueprint(String name, String format) { this.name = name; this.format = format; }

	int region(String n) { regions.add(n); return regions.size() - 1; }
	void put(int x, int y, int z, BlockState s, int region) {
		BlockPos p = new BlockPos(x, y, z);
		if (s.isAir()) { if (!cells.containsKey(p)) air.add(p); } else if (!s.is(net.minecraft.world.level.block.Blocks.STRUCTURE_VOID)) { cells.put(p, new Cell(s, region)); air.remove(p); }
	}
	/** Shift so the lowest corner is 0,0,0. */
	Blueprint normalised() {
		int x = Integer.MAX_VALUE, y = x, z = x;
		for (Set<BlockPos> set : List.of(cells.keySet(), air)) for (BlockPos p : set) { x = Math.min(x, p.getX()); y = Math.min(y, p.getY()); z = Math.min(z, p.getZ()); }
		if (cells.isEmpty()) throw new IllegalArgumentException("the file has no blocks");
		if (x == 0 && y == 0 && z == 0) return this;
		Blueprint b = new Blueprint(name, format); b.regions.addAll(regions); b.warnings.addAll(warnings);
		final int dx = -x, dy = -y, dz = -z;
		cells.forEach((p, c) -> b.cells.put(p.offset(dx, dy, dz).immutable(), c)); air.forEach(p -> b.air.add(p.offset(dx, dy, dz).immutable()));
		return b;
	}
}
