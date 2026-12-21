package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;

/** Which chests to open, and in which order, to fill what is missing with the least walking and opening. */
public final class ChestRoute {
	private ChestRoute() {}
	/** holds null: never opened. */
	public record Chest(Cell at, Map<String, Integer> holds) {}
	public record Stop(Cell at, Map<String, Integer> take) {}
	/** unknown: chests never opened, the nearest first, worth a look when missing is not empty. missing: what the known chests cannot give. */
	public record Route(List<Stop> stops, List<Cell> unknown, Map<String, Integer> missing, double seconds) {}
	/** Blocks a second on foot, and seconds to open a chest and move some stacks. */
	static final double PACE = 3.2, OPEN = 2.5;
	private static final int MOST = 12;

	/** end null: it does not matter where the trip ends. */
	public static Route plan(Cell from, Cell end, Collection<Chest> chests, Map<String, Integer> lack) {
		Map<String, Integer> miss = new LinkedHashMap<>();
		lack.forEach((i, n) -> { if (n > 0) miss.put(i, n); });
		List<Chest> known = new ArrayList<>();
		List<Cell> unknown = new ArrayList<>();
		for (Chest c : chests) {
			if (c.holds() == null) unknown.add(c.at());
			else if (miss.keySet().stream().anyMatch(i -> c.holds().getOrDefault(i, 0) > 0)) known.add(c);
		}
		unknown.sort(Comparator.comparingDouble((Cell c) -> walk(from, c)).thenComparing(c -> c));
		Map<String, Integer> can = new LinkedHashMap<>();
		miss.forEach((i, n) -> { int all = known.stream().mapToInt(c -> c.holds().getOrDefault(i, 0)).sum(); if (all > 0) can.put(i, Math.min(n, all)); });
		List<Chest> way = known.size() <= MOST ? best(from, end, known, can) : best(from, end, few(from, known, can), can);
		List<Stop> stops = new ArrayList<>();
		Cell at = from;
		double seconds = 0;
		for (Chest c : way) {
			Map<String, Integer> take = new LinkedHashMap<>();
			for (String i : List.copyOf(miss.keySet())) {
				int n = Math.min(miss.get(i), c.holds().getOrDefault(i, 0));
				if (n <= 0) continue;
				take.put(i, n);
				if (n == miss.get(i)) miss.remove(i); else miss.merge(i, -n, Integer::sum);
			}
			seconds += walk(at, c.at()) + OPEN;
			at = c.at();
			if (!take.isEmpty()) stops.add(new Stop(c.at(), take));
		}
		if (end != null && !stops.isEmpty()) seconds += walk(at, end);
		return new Route(stops, unknown, miss, seconds);
	}
	static double walk(Cell a, Cell b) { return (Math.hypot(a.x() - b.x(), a.z() - b.z()) + 1.5 * Math.abs(a.y() - b.y())) / PACE; }

	/** With many chests: those that give the most of what is still missing for the way there, until everything is covered. */
	private static List<Chest> few(Cell from, List<Chest> known, Map<String, Integer> can) {
		Map<String, Integer> left = new HashMap<>(can);
		List<Chest> rest = new ArrayList<>(known), out = new ArrayList<>();
		while (!left.isEmpty() && out.size() < MOST) {
			Chest best = null;
			double top = 0;
			for (Chest c : rest) {
				double gain = 0;
				for (var e : left.entrySet()) gain += Math.min(e.getValue(), c.holds().getOrDefault(e.getKey(), 0)) / (double) can.get(e.getKey());
				gain /= OPEN + walk(from, c.at());
				if (gain > top) {
					top = gain;
					best = c;
				}
			}
			if (best == null) break;
			Chest take = best;
			rest.remove(take);
			out.add(take);
			left.replaceAll((i, n) -> n - take.holds().getOrDefault(i, 0));
			left.values().removeIf(n -> n <= 0);
		}
		return out;
	}
	/** Exact: the cheapest round over a set of chests that together hold all that can be had. */
	private static List<Chest> best(Cell from, Cell end, List<Chest> k, Map<String, Integer> can) {
		int n = k.size();
		if (n == 0 || can.isEmpty()) return List.of();
		Map<String, Integer> want = new HashMap<>();
		can.forEach((i, m) -> want.put(i, Math.min(m, k.stream().mapToInt(c -> c.holds().getOrDefault(i, 0)).sum())));
		double[][] cost = new double[1 << n][n];
		int[][] before = new int[1 << n][n];
		for (double[] c : cost) Arrays.fill(c, Double.POSITIVE_INFINITY);
		for (int i = 0; i < n; i++) cost[1 << i][i] = walk(from, k.get(i).at()) + OPEN;
		double top = Double.POSITIVE_INFINITY;
		int bestSet = 0, bestLast = -1;
		for (int set = 1; set < 1 << n; set++) {
			for (int last = 0; last < n; last++) {
				double c = cost[set][last];
				if (!(c < top)) continue; // also when it cannot be reached
				for (int next = 0; next < n; next++) {
					if ((set >> next & 1) != 0) continue;
					double v = c + walk(k.get(last).at(), k.get(next).at()) + OPEN;
					int with = set | 1 << next;
					if (v < cost[with][next]) {
						cost[with][next] = v;
						before[with][next] = last;
					}
				}
				double whole = c + (end == null ? 0 : walk(k.get(last).at(), end));
				if (whole < top && covers(k, set, want)) {
					top = whole;
					bestSet = set;
					bestLast = last;
				}
			}
		}
		LinkedList<Chest> way = new LinkedList<>();
		for (int set = bestSet, last = bestLast; set != 0; ) {
			way.addFirst(k.get(last));
			int was = before[set][last];
			set &= ~(1 << last);
			last = was;
		}
		return way;
	}
	private static boolean covers(List<Chest> k, int set, Map<String, Integer> want) {
		for (var e : want.entrySet()) {
			int n = 0;
			for (int i = 0; i < k.size() && n < e.getValue(); i++) if ((set >> i & 1) != 0) n += k.get(i).holds().getOrDefault(e.getKey(), 0);
			if (n < e.getValue()) return false;
		}
		return true;
	}
}
