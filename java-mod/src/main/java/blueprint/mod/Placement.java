package blueprint.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** A blueprint put somewhere: move, rotate, mirror, layers, regions, checks and materials. */
public final class Placement {
	public enum Layers { ALL, UP_TO, ONLY }
	public enum Diff { CORRECT, MISSING, WRONG, STATE, EXTRA, UNVERIFIED }
	public final Blueprint bp; public final java.nio.file.Path file;
	public BlockPos origin; public Rotation rotation = Rotation.NONE; public Mirror mirror = Mirror.NONE; public Layers layers = Layers.ALL; public int layer;
	public final Set<Integer> hidden = new HashSet<>();
	public final Map<BlockPos, BlockState> world = new HashMap<>(), visible = new HashMap<>(); public final Set<BlockPos> air = new HashSet<>();
	public int minY, maxY, version;
	/** Optional area (two points, height ignored): everything outside is neither shown nor built. */
	public BlockPos partA, partB;

	public Placement(Blueprint bp, java.nio.file.Path file, BlockPos origin) { this.bp = bp; this.file = file; this.origin = origin; update(); }

	/** Turning keeps the lowest corner at the origin, so a turned blueprint does not jump away. */
	public void update() {
		Map<BlockPos, Blueprint.Cell> t = new HashMap<>(); int x = Integer.MAX_VALUE, z = x;
		for (var e : bp.cells.entrySet()) { BlockPos p = turn(e.getKey()); x = Math.min(x, p.getX()); z = Math.min(z, p.getZ()); t.put(p, e.getValue()); }
		for (BlockPos a : bp.air) { BlockPos p = turn(a); x = Math.min(x, p.getX()); z = Math.min(z, p.getZ()); }
		BlockPos o = origin.offset(-x, 0, -z); world.clear(); visible.clear(); air.clear(); minY = Integer.MAX_VALUE; maxY = Integer.MIN_VALUE;
		for (var e : t.entrySet()) {
			BlockPos p = e.getKey().offset(o).immutable(); BlockState s = e.getValue().state().mirror(mirror).rotate(rotation); if (s.is(Blocks.BUBBLE_COLUMN)) s = Blocks.WATER.defaultBlockState(); // water over soul sand or magma: the game makes the bubbles
			world.put(p, s); minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
			if (hidden.contains(e.getValue().region()) || !inLayer(p.getY()) || !inPart(p)) continue;
			visible.put(p, s);
		}
		for (BlockPos a : bp.air) { BlockPos p = turn(a).offset(o).immutable(); if (inLayer(p.getY()) && inPart(p)) air.add(p); }
		version++;
	}
	private BlockPos turn(BlockPos p) { return StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO); }
	private boolean inLayer(int y) { int r = y - origin.getY(); return layers == Layers.ALL || (layers == Layers.UP_TO ? r <= layer : r == layer); }

	private boolean inPart(BlockPos p) {
		return partA == null || partB == null || p.getX() >= Math.min(partA.getX(), partB.getX()) && p.getX() <= Math.max(partA.getX(), partB.getX()) && p.getZ() >= Math.min(partA.getZ(), partB.getZ()) && p.getZ() <= Math.max(partA.getZ(), partB.getZ());
	}
	/** What the Printer leaves out on purpose, with the reason, or null. These cells are never counted as built. */
	public static String leftOut(BlockState s) {
		if (s.getBlock() instanceof net.minecraft.world.level.block.piston.PistonHeadBlock || s.getBlock() instanceof net.minecraft.world.level.block.piston.MovingPistonBlock) return "comes out by itself when its piston gets power";
		if (s.getBlock() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock && s.getValue(BlockStateProperties.EXTENDED)) return "placed pulled in: it pushes out by itself when it gets power";
		return null;
	}
	/** The same cell as the Printer can build it, or null when nothing goes there. */
	static BlockState buildable(BlockState s) { return leftOut(s) == null ? s : s.getBlock() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock ? s.setValue(BlockStateProperties.EXTENDED, false) : null; }
	/** Sugar cane and cactus count growth ticks in "age". It cannot be seen or set by hand, so it is not a mistake. */
	static boolean done(BlockState now, BlockState want) { return now.equals(want) || now.is(Blocks.BUBBLE_COLUMN) && want.is(Blocks.WATER) && want.getFluidState().isSource() || now.getBlock() == want.getBlock() && (now.getBlock() instanceof SugarCaneBlock || now.getBlock() instanceof CactusBlock) || want.is(Blocks.DIRT) && (now.is(Blocks.GRASS_BLOCK) || now.is(Blocks.PODZOL) || now.is(Blocks.MYCELIUM)) || Steps.grown(now, want); }

	/** Unloaded is its own answer, never air. */
	public static Diff diff(Level l, BlockPos p, BlockState want) {
		if (!l.hasChunkAt(p)) return Diff.UNVERIFIED;
		return diff(l.getBlockState(p), want);
	}
	static Diff diff(BlockState s, BlockState want) {
		return done(s, want) ? Diff.CORRECT : Steps.fills(s, want) ? Diff.STATE : s.isAir() || (s.canBeReplaced() && s.getBlock() != want.getBlock()) ? Diff.MISSING : s.getBlock() == want.getBlock() ? Diff.STATE : Diff.WRONG;
	}
	public EnumMap<Diff, List<BlockPos>> verify(Level l) {
		EnumMap<Diff, List<BlockPos>> m = new EnumMap<>(Diff.class); for (Diff d : Diff.values()) m.put(d, new ArrayList<>());
		visible.forEach((p, s) -> m.get(diff(l, p, s)).add(p));
		for (BlockPos p : air) if (!l.hasChunkAt(p)) m.get(Diff.UNVERIFIED).add(p); else if (!l.getBlockState(p).isAir()) m.get(Diff.EXTRA).add(p);
		return m;
	}

	/** The half that appears by itself when the other half is placed. */
	public static boolean secondHalf(BlockState s) {
		return s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER || s.hasProperty(BlockStateProperties.BED_PART) && s.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD;
	}
	static final List<IntegerProperty> COUNTED = List.of(BlockStateProperties.CANDLES, BlockStateProperties.PICKLES, BlockStateProperties.LAYERS, BlockStateProperties.FLOWER_AMOUNT, BlockStateProperties.SEGMENT_AMOUNT, BlockStateProperties.EGGS);
	public static int count(BlockState s) {
		if (s.hasProperty(BlockStateProperties.SLAB_TYPE) && s.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) return 2;
		for (IntegerProperty p : COUNTED) if (s.hasProperty(p)) return s.getValue(p);
		if (s.getBlock() instanceof MultifaceBlock) { int n = 0; for (var d : net.minecraft.core.Direction.values()) if (MultifaceBlock.hasFace(s, d)) n++; return Math.max(n, 1); }
		return 1;
	}
	/** Items still to be clicked on here: a lichen with one of its two sides, or half of a double slab, needs one more. */
	public static int lacking(BlockState now, BlockState want) { return Steps.fills(now, want) ? 0 : now.getBlock() != want.getBlock() ? count(want) : Steps.canGrow(now, want) ? count(want) - count(now) : 0; }
	public Map<Item, Integer> materials(Level l) {
        return materials(l, l::getBlockState);
    }

    Map<Item, Integer> materials(Level l, java.util.function.Function<BlockPos, BlockState> current) {
		Map<Item, Integer> m = new LinkedHashMap<>();
		visible.forEach((p, s) -> { if (secondHalf(s) || buildable(s) == null || (l.hasChunkAt(p) ? diff(current.apply(p), s) : Diff.UNVERIFIED) == Diff.CORRECT || (l.hasChunkAt(p) ? diff(current.apply(p), s) : Diff.UNVERIFIED) == Diff.STATE && lacking(current.apply(p), s) == 0) return; Item i = Steps.till(current.apply(p), s) ? Items.AIR : Steps.item(s); if (i != Items.AIR) m.merge(i, Math.max(1, lacking(current.apply(p), s)), Integer::sum); });
		int wet = 0; for (var e : visible.entrySet()) if (Steps.wet(e.getValue()) && !Steps.wet(current.apply(e.getKey()))) wet++;
		for (var e : visible.entrySet()) if (Steps.source(e.getValue()) && !Steps.source(current.apply(e.getKey()))) if (e.getValue().is(Blocks.WATER)) wet++; else m.merge(Steps.bucket(e.getValue()), 1, Integer::sum);
		if (visible.values().stream().anyMatch(s -> s.is(Blocks.FARMLAND))) m.merge(Items.IRON_HOE, 1, Integer::sum); if (visible.values().stream().anyMatch(s -> s.is(Blocks.DIRT_PATH))) m.merge(Items.IRON_SHOVEL, 1, Integer::sum); // any hoe or shovel will do
		for (var e : visible.entrySet()) if (Steps.filled(e.getValue()) && !Placement.done(current.apply(e.getKey()), e.getValue())) if (e.getValue().is(Blocks.WATER_CAULDRON)) wet++; else m.merge(Steps.fillBucket(e.getValue()), 1, Integer::sum); // the full bucket for each cauldron
		if (wet > 0) m.merge(Items.WATER_BUCKET, wet, Integer::sum); // fills, not buckets: the same buckets go back and forth to a pool
		return m;
	}
}
