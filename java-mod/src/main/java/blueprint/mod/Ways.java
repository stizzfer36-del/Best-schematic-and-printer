package blueprint.mod;

import java.util.*;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.*;
import net.minecraft.world.level.Level;

/** Another way over the same ground: past a drop, or round something that is better kept away from. Never leaves the cells the search for ways found walkable. */
final class Ways {
	private Ways() {}
	/** Cells that count more than this are not used for cutting corners. */
	private static final double BESIDE = 6;
	/**
	 * A way from where the flood began through all of these cells in turn. extra: ticks a cell costs on top of walking over it; endless: it is not used at all.
	 * The answer is a flood of its own with only this way and the cells beside it, so whoever walks it stays on it. Null: there is none, or it would cross itself.
	 */
	static Planner.Flood through(Level l, Planner.Flood f, List<BlockPos> via, ToDoubleFunction<BlockPos> extra, Runnable breathe) {
		List<BlockPos> way = new ArrayList<>();
		Set<BlockPos> used = new HashSet<>(Set.of(f.from));
		BlockPos at = f.from;
		for (BlockPos to : via) {
			if (to.equals(at)) continue;
			List<BlockPos> part = leg(l, f, at, to, used, extra, breathe);
			if (part == null) return null;
			way.addAll(part);
			used.addAll(part);
			at = to;
		}
		Planner.Flood out = new Planner.Flood(f.from);
		out.blocked = f.blocked;
		out.drop = f.drop;
		out.prev.put(f.from, f.from);
		out.cost.put(f.from, 0);
		BlockPos before = f.from;
		int n = 0;
		for (BlockPos c : way) {
			out.prev.put(c, before);
			out.cost.put(c, ++n);
			before = c;
		}
		// room for the body where it goes straight from corner to corner
		List<BlockPos> all = new ArrayList<>(way);
		all.add(0, f.from);
		for (BlockPos c : all) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
			BlockPos q = c.offset(x, 0, z);
			if (out.contains(q) || !f.contains(q) || extra.applyAsDouble(q) > BESIDE) continue;
			out.prev.put(q, c);
			out.cost.put(q, out.cost.get(c) + 1);
		}
		return out;
	}
	private static List<BlockPos> leg(Level l, Planner.Flood f, BlockPos from, BlockPos to, Set<BlockPos> used, ToDoubleFunction<BlockPos> extra, Runnable breathe) {
		if (!f.contains(to) || used.contains(to)) return null;
		record At(BlockPos p, double g, double sum) {}
		Map<BlockPos, Double> best = new HashMap<>(Map.of(from, 0.0));
		Map<BlockPos, BlockPos> prev = new HashMap<>();
		Set<BlockPos> done = new HashSet<>();
		PriorityQueue<At> q = new PriorityQueue<>(Comparator.comparingDouble(At::sum));
		q.add(new At(from, 0, 0));
		while (!q.isEmpty()) {
			At a = q.poll();
			if (!done.add(a.p)) continue;
			if (a.p.equals(to)) {
				LinkedList<BlockPos> way = new LinkedList<>();
				for (BlockPos k = to; !k.equals(from); k = prev.get(k)) way.addFirst(k);
				return way;
			}
			if ((done.size() & 31) == 0) breathe.run();
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockPos n = Planner.step(l, a.p, a.p.relative(d), f.blocked, f.drop);
				if (n == null || !f.contains(n) || done.contains(n) || used.contains(n)) continue;
				double e = extra.applyAsDouble(n);
				if (Double.isInfinite(e)) continue;
				double g = a.g + 4 + e + (n.getY() > a.p.getY() ? 7 : 3 * (a.p.getY() - n.getY()));
				if (g >= best.getOrDefault(n, Double.POSITIVE_INFINITY)) continue;
				best.put(n, g);
				prev.put(n, a.p);
				q.add(new At(n, g, g + 4 * (Math.abs(n.getX() - to.getX()) + Math.abs(n.getZ() - to.getZ()))));
			}
		}
		return null;
	}
	/** The cells of a way as points, with the start in front, only where it turns. */
	static List<double[]> corners(BlockPos from, List<BlockPos> path) {
		List<BlockPos> l = new ArrayList<>(path);
		if (l.isEmpty() || !l.getFirst().equals(from)) l.add(0, from);
		List<double[]> out = new ArrayList<>();
		for (int i = 0; i < l.size(); i++) {
			if (i > 0 && i < l.size() - 1 && l.get(i).subtract(l.get(i - 1)).equals(l.get(i + 1).subtract(l.get(i)))) continue;
			out.add(point(l.get(i)));
		}
		return out;
	}
	static double[] point(BlockPos p) { return new double[]{p.getX() + .5, p.getY(), p.getZ() + .5}; }
}
