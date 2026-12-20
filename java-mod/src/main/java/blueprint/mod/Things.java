package blueprint.mod;

import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/**
 * Splits a blueprint into the things a player sees in it: a platform, a wall, a machine, a loose part. They are built one after the other.
 * Only says what belongs together and what comes first; every rule about a single block stays with the Printer.
 */
final class Things {
	enum Kind { PLATFORM, MACHINE, PART, WALL }
	/** One thing. group: things that stand together or above each other. rows: its blocks by height. */
	static final class Thing {
		final Kind kind; final List<BlockPos> cells; int group, number; final BlockPos low, high; final TreeMap<Integer, List<BlockPos>> rows = new TreeMap<>(); final Set<Thing> needs = new HashSet<>();
		Thing(Kind k, List<BlockPos> c) {
			kind = k; cells = c; int[] a = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, b = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			for (BlockPos p : c) { a[0] = Math.min(a[0], p.getX()); a[1] = Math.min(a[1], p.getY()); a[2] = Math.min(a[2], p.getZ()); b[0] = Math.max(b[0], p.getX()); b[1] = Math.max(b[1], p.getY()); b[2] = Math.max(b[2], p.getZ()); }
			low = new BlockPos(a[0], a[1], a[2]); high = new BlockPos(b[0], b[1], b[2]);
		}
		/** Blocks of air between the two boxes, seen from above. */
		int gap(Thing o) { return Math.max(0, Math.max(low.getX() - o.high.getX(), o.low.getX() - high.getX())) + Math.max(0, Math.max(low.getZ() - o.high.getZ(), o.low.getZ() - high.getZ())); }
		@Override public String toString() { return kind.name().toLowerCase(Locale.ROOT) + " of " + cells.size() + " blocks, " + low.toShortString() + " to " + high.toShortString(); }
	}

	final List<Thing> order = new ArrayList<>(); final Map<BlockPos, Thing> of = new HashMap<>();
	private final Map<BlockPos, BlockState> want; private final Runnable breathe;
	static final int BAND = 4; // a wall is finished this high before it goes on: as far as one reaches from the ground

	Things(Map<BlockPos, BlockState> want, Runnable breathe) {
		this.want = want; this.breathe = breathe;
		List<BlockPos> all = new ArrayList<>(want.keySet()); all.sort(Comparator.naturalOrder()); // the same blueprint always gives the same things
		machines(all); planes(all, Direction.Axis.Y, true); upright(all); planes(all, Direction.Axis.Y, false);
		for (List<BlockPos> c : parts(all, p -> !of.containsKey(p), true)) add(Kind.PART, c);
		for (BlockPos p : all) { lo[0] = Math.min(lo[0], p.getX()); hi[0] = Math.max(hi[0], p.getX()); lo[1] = Math.min(lo[1], p.getZ()); hi[1] = Math.max(hi[1], p.getZ()); }
		legs(); group(); sort();
	}
	private void add(Kind k, List<BlockPos> c) { Thing t = new Thing(k, c); order.add(t); for (BlockPos p : c) of.put(p, t); }

	static boolean machine(BlockState s) {
		Block b = s.getBlock();
		return b instanceof DiodeBlock || b instanceof RedstoneWireBlock || b instanceof net.minecraft.world.level.block.piston.PistonBaseBlock || b instanceof ObserverBlock || b instanceof DispenserBlock || b instanceof HopperBlock || b instanceof TntBlock || b instanceof NoteBlock
			|| b instanceof BaseRailBlock || b instanceof SlimeBlock || b instanceof HoneyBlock || b instanceof LeverBlock || b instanceof BaseTorchBlock && s.isSignalSource() || b instanceof TripWireBlock || b instanceof TripWireHookBlock || b instanceof CrafterBlock || b instanceof TargetBlock || s.is(Blocks.REDSTONE_BLOCK);
	}
	/** Redstone that touches, also over a corner, with the blocks it lies on and those it encloses. */
	private void machines(List<BlockPos> all) {
		for (List<BlockPos> c : joined(parts(all, p -> machine(want.get(p)), true))) {
			if (c.size() < 3) continue; Set<BlockPos> in = new LinkedHashSet<>(c);
			for (BlockPos p : c) { Block b = want.get(p).getBlock(); BlockPos u = p.below(); if ((b instanceof DiodeBlock || b instanceof RedstoneWireBlock || b instanceof BaseRailBlock) && want.containsKey(u) && !of.containsKey(u)) in.add(u); }
			for (BlockPos p : c) for (Direction d : Direction.values()) { BlockPos q = p.relative(d); if (!want.containsKey(q) || in.contains(q) || of.containsKey(q)) continue; int n = 0; for (Direction e : Direction.values()) if (in.contains(q.relative(e))) n++; if (n >= 3) in.add(q); }
			for (BlockPos p : List.copyOf(in)) { BlockPos u = held(p); if (u != null && want.containsKey(u) && !of.containsKey(u)) in.add(u); }
			add(Kind.MACHINE, new ArrayList<>(in));
		}
	}
	/** Each piece of redstone with what it works on; pieces that share a block, or pass power through one, are one machine. */
	private List<List<BlockPos>> joined(List<List<BlockPos>> found) {
		Map<BlockPos, Integer> at = new HashMap<>(); for (int i = 0; i < found.size(); i++) for (BlockPos p : found.get(i)) at.put(p, i);
		int[] g = new int[found.size()]; for (int i = 0; i < g.length; i++) g[i] = i; List<Set<BlockPos>> with = new ArrayList<>();
		for (int i = 0; i < g.length; i++) {
			Set<BlockPos> more = new LinkedHashSet<>(); for (BlockPos p : found.get(i)) { breathe.run(); worksOn(p, more); } with.add(more);
			for (BlockPos q : more) { Integer o = at.putIfAbsent(q, i); if (o != null) join(g, i, o); }
		}
		for (int i = 0; i < g.length; i++) for (BlockPos p : found.get(i)) { BlockPos u = carrier(p); if (u == null || !want.containsKey(u)) continue; for (Direction d : Direction.values()) { BlockPos q = u.relative(d); Integer o = at.get(q); if (o != null && listens(want.get(q))) join(g, i, o); } }
		Map<Integer, Set<BlockPos>> all = new LinkedHashMap<>(); for (int i = 0; i < g.length; i++) { Set<BlockPos> s = all.computeIfAbsent(root(g, i), k -> new LinkedHashSet<>()); s.addAll(found.get(i)); s.addAll(with.get(i)); }
		List<List<BlockPos>> r = new ArrayList<>(); for (Set<BlockPos> s : all.values()) r.add(new ArrayList<>(s)); return r;
	}
	private static void join(int[] g, int i, int j) { int a = root(g, i), b = root(g, j); if (a != b) g[Math.max(a, b)] = Math.min(a, b); }
	/** The full block that takes the power of p: under a wire, behind a torch or lever, in front of a repeater or comparator. */
	private BlockPos carrier(BlockPos p) {
		BlockState s = want.get(p); Block b = s.getBlock(); if (b instanceof RedstoneWireBlock) return p.below(); if (b instanceof DiodeBlock) return p.relative(s.getValue(DiodeBlock.FACING).getOpposite());
		if (b instanceof BaseTorchBlock && s.isSignalSource()) return p.above(); return b instanceof LeverBlock ? held(p) : null;
	}
	/** The block a torch, lever, grindstone or wall fan is fixed to. */
	private BlockPos held(BlockPos p) {
		BlockState s = want.get(p); Block b = s.getBlock(); if (b instanceof RedstoneWallTorchBlock) return p.relative(s.getValue(RedstoneWallTorchBlock.FACING).getOpposite()); if (b instanceof BaseTorchBlock) return p.below();
		if (b instanceof BaseCoralWallFanBlock) return p.relative(s.getValue(BaseCoralWallFanBlock.FACING).getOpposite());
		if (b instanceof FaceAttachedHorizontalDirectionalBlock) return switch (s.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)) { case FLOOR -> p.below(); case CEILING -> p.above(); case WALL -> p.relative(s.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).getOpposite()); };
		return null;
	}
	/** Does power make it do something? */
	private static boolean listens(BlockState s) { Block b = s.getBlock(); return b instanceof net.minecraft.world.level.block.piston.PistonBaseBlock || b instanceof DispenserBlock || b instanceof HopperBlock || b instanceof CrafterBlock || b instanceof NoteBlock || b instanceof TntBlock || b instanceof BaseTorchBlock || b instanceof DiodeBlock || b instanceof PoweredRailBlock || b instanceof ObserverBlock; }
	/** What belongs to this part of a machine: boxes and lamps beside it, what a piston moves, what an observer looks at and drives, what a torch hangs on, what slime carries. */
	private void worksOn(BlockPos p, Set<BlockPos> more) {
		BlockState s = want.get(p); Block b = s.getBlock(); take(held(p), more);
		for (Direction d : Direction.values()) { BlockPos q = p.relative(d); BlockState w = want.get(q); if (w == null) continue; Block v = w.getBlock();
			if (v instanceof RedstoneLampBlock || v instanceof AbstractFurnaceBlock || v instanceof ChestBlock || v instanceof BarrelBlock || v instanceof AbstractCauldronBlock || b instanceof net.minecraft.world.level.block.piston.PistonBaseBlock && v instanceof CarpetBlock || (b instanceof SlimeBlock || b instanceof HoneyBlock) && !(v instanceof LeavesBlock) && w.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, q).isEmpty() == false && d.getAxis().isHorizontal() || v instanceof BaseCoralWallFanBlock) take(q, more); }
		if (b instanceof ObserverBlock) for (Direction d : new Direction[]{s.getValue(ObserverBlock.FACING), s.getValue(ObserverBlock.FACING).getOpposite()}) take(p.relative(d), more);
		if (b instanceof net.minecraft.world.level.block.piston.PistonBaseBlock) {
			Direction f = s.getValue(DirectionalBlock.FACING); BlockPos q = p.relative(f); if (!want.containsKey(q) && s.is(Blocks.STICKY_PISTON)) q = q.relative(f); take(q, more);
			// a generator: what the fluid runs into sits in front of the piston, with the basin round it
			Set<BlockPos> pool = new LinkedHashSet<>(); if (fluid(q)) pool.add(q); for (Direction d : Direction.values()) if (fluid(q.relative(d))) pool.add(q.relative(d));
			if (!pool.isEmpty()) { for (Direction d : Direction.values()) take(q.relative(d), more); for (BlockPos l : pool) { take(l, more); for (Direction d : Direction.values()) take(l.relative(d), more); } }
		}
	}
	private boolean fluid(BlockPos p) { BlockState s = want.get(p); return s != null && s.getBlock() instanceof LiquidBlock; }
	private void take(BlockPos p, Set<BlockPos> more) { if (p != null && want.containsKey(p)) more.add(p); }
	/** Level areas. wide: only those at least three blocks wide somewhere; a ring of walls has none. */
	private void planes(List<BlockPos> all, Direction.Axis axis, boolean wide) {
		Set<BlockPos> flat = squares(all, axis);
		for (List<BlockPos> c : sheets(flat, axis)) {
			if (c.size() < 4) continue;
			if (wide) { Set<BlockPos> in = new HashSet<>(c); boolean ok = false; for (BlockPos p : c) { ok = true; for (int i = 0; i < 9 && ok; i++) ok = in.contains(p.offset(i % 3, 0, i / 3)); if (ok) break; } if (!ok) continue; }
			add(axis == Direction.Axis.Y ? Kind.PLATFORM : Kind.WALL, c);
		}
	}
	/** Upright sheets, the largest first, so that a corner belongs to the longer wall. Cut into bands that can be reached. */
	private void upright(List<BlockPos> all) {
		List<List<BlockPos>> found = new ArrayList<>();
		for (Direction.Axis a : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) found.addAll(sheets(squares(all, a), a));
		found.sort(Comparator.comparingInt((List<BlockPos> c) -> -c.size()));
		for (List<BlockPos> c : found) {
			c.removeIf(of::containsKey); if (c.size() < 4) continue; breathe.run();
			for (List<BlockPos> piece : parts(c, p -> !of.containsKey(p), false)) {
				if (piece.size() < 4) continue; int low = piece.stream().mapToInt(BlockPos::getY).min().orElseThrow(); TreeMap<Integer, List<BlockPos>> bands = new TreeMap<>();
				for (BlockPos p : piece) bands.computeIfAbsent((p.getY() - low) / BAND, k -> new ArrayList<>()).add(p); for (List<BlockPos> b : bands.values()) add(Kind.WALL, b);
			}
		}
	}
	/** Free cells that are part of a 2 by 2 square in the plane across this axis. */
	private Set<BlockPos> squares(List<BlockPos> all, Direction.Axis axis) {
		Direction u = axis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST, v = axis == Direction.Axis.Y ? Direction.SOUTH : Direction.UP; Set<BlockPos> r = new LinkedHashSet<>();
		for (BlockPos p : all) { BlockPos a = p.relative(u), b = p.relative(v), c = a.relative(v); if (free(p) && free(a) && free(b) && free(c)) { r.add(p); r.add(a); r.add(b); r.add(c); } }
		return r;
	}
	private boolean free(BlockPos p) { return want.containsKey(p) && !of.containsKey(p); }
	private List<List<BlockPos>> sheets(Set<BlockPos> cells, Direction.Axis axis) {
		List<Direction> d = new ArrayList<>(); for (Direction e : Direction.values()) if (e.getAxis() != axis) d.add(e); return flow(cells, cells::contains, p -> d.stream().map(p::relative).toList());
	}
	private List<List<BlockPos>> parts(Collection<BlockPos> all, java.util.function.Predicate<BlockPos> in, boolean corners) {
		Set<BlockPos> set = new HashSet<>(all);
		return flow(all, p -> set.contains(p) && in.test(p), p -> { List<BlockPos> n = new ArrayList<>(); if (!corners) for (Direction d : Direction.values()) n.add(p.relative(d)); else for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) n.add(q.immutable()); return n; });
	}
	private List<List<BlockPos>> flow(Collection<BlockPos> all, java.util.function.Predicate<BlockPos> in, java.util.function.Function<BlockPos, List<BlockPos>> near) {
		List<List<BlockPos>> r = new ArrayList<>(); Set<BlockPos> seen = new HashSet<>(); int n = 0;
		for (BlockPos s : all) { if (!in.test(s) || !seen.add(s)) continue; List<BlockPos> c = new ArrayList<>(List.of(s)); for (int i = 0; i < c.size(); i++) { if (++n % 500 == 0) breathe.run(); for (BlockPos q : near.apply(c.get(i))) if (in.test(q) && seen.add(q)) c.add(q); } r.add(c); }
		return r;
	}

	/** Small loose parts that carry nothing but one machine are its legs and belong to it. */
	private void legs() {
		Map<Thing, Set<Thing>> over = new HashMap<>(); for (Thing t : order) for (BlockPos p : t.cells) { Thing u = of.get(p.below()); if (u != null && u != t) over.computeIfAbsent(u, k -> new HashSet<>()).add(t); }
		for (Thing t : List.copyOf(order)) { Set<Thing> s = over.get(t); if (t.kind != Kind.PART || t.cells.size() > 24 || s == null || s.size() != 1) continue; Thing m = of.get(s.iterator().next().cells.getFirst()); if (m.kind != Kind.MACHINE) continue;
			List<BlockPos> c = new ArrayList<>(m.cells); c.addAll(t.cells); order.remove(m); order.remove(t); add(Kind.MACHINE, c); }
	}

	/** Things that overlap seen from above, or touch, belong to one group: the lower ones have to be finished before the upper ones shut them off. */
	private void group() {
		int[] g = new int[order.size()]; for (int i = 0; i < g.length; i++) g[i] = i;
		for (int i = 0; i < g.length; i++) { breathe.run(); for (int j = 0; j < i; j++) if (order.get(i).gap(order.get(j)) <= 1) { int a = root(g, i), b = root(g, j); if (a != b) g[Math.max(a, b)] = Math.min(a, b); } }
		for (int i = 0; i < g.length; i++) order.get(i).group = root(g, i);
	}
	private static int root(int[] g, int i) { while (g[i] != i) i = g[i] = g[g[i]]; return i; }
	/** How far inside the blueprint: the walls of an inner room come before the outer ones. */
	private int inner(Thing t) { return Math.min(Math.min(t.low.getX() - lo[0], hi[0] - t.high.getX()), Math.min(t.low.getZ() - lo[1], hi[1] - t.high.getZ())); }
	private final int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE};
	/** What carries comes before what stands on it; low before high; what is inside before the walls; then the nearest to the last one. One group is finished before the next. */
	private void sort() {
		for (Thing t : order) for (BlockPos p : t.cells) {
			BlockState w = want.get(p); boolean hangs = w.getBlock() instanceof SugarCaneBlock; Thing u = of.get(p.below()); if (u != null && u != t && !hangs) t.needs.add(u);
		}
		// A few loose blocks that hang in the air and touch nothing (often the corner marks of whoever saved the blueprint) need a tower of their own: last.
		int floor = order.stream().mapToInt(t -> t.low.getY()).min().orElse(0); Map<Integer, Integer> size = new HashMap<>(), foot = new HashMap<>(); for (Thing t : order) { size.merge(t.group, t.cells.size(), Integer::sum); foot.merge(t.group, t.low.getY(), Math::min); }
		int most = size.values().stream().mapToInt(i -> i).max().orElse(0); List<Thing> left = new ArrayList<>(order); order.clear(); Set<Thing> done = new HashSet<>(); Thing last = null;
		while (!left.isEmpty()) {
			breathe.run(); Thing best = null; long top = Long.MAX_VALUE;
			for (Thing t : left) {
				boolean free = done.containsAll(t.needs), same = last != null && t.group == last.group;
				long v = (size.get(t.group) <= 4 && most > 4 && foot.get(t.group) > floor + 1 ? 1L << 61 : 0) + (last == null || same ? 0 : 1L << 60) + (free ? 0 : 1L << 59) + ((long) (t.low.getY() + 2048) << 40) + ((t.kind == Kind.WALL ? 1L : 0) << 38) + (t.kind == Kind.WALL ? (long) (1023 - Math.min(1023, inner(t))) << 24 : 0) + (last == null ? 0 : 4L * t.gap(last) + Math.abs(t.low.getX() - last.low.getX()) + Math.abs(t.low.getZ() - last.low.getZ()));
				if (v < top) { top = v; best = t; }
			}
			left.remove(best); done.add(best); best.number = order.size(); order.add(best); last = best;
		}
	}
	/** Blocks by height inside each thing, in building order. shift: plants that hang on what is above them count one lower. */
	List<Map.Entry<Integer, List<BlockPos>>> lines(java.util.function.ToIntFunction<BlockPos> height) {
		List<Map.Entry<Integer, List<BlockPos>>> r = new ArrayList<>();
		for (Thing t : order) { t.rows.clear(); for (BlockPos p : t.cells) t.rows.computeIfAbsent(height.applyAsInt(p), k -> new ArrayList<>()).add(p); r.addAll(t.rows.entrySet()); }
		return r;
	}
}
