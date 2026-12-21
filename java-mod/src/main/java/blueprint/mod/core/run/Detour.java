package blueprint.mod.core.run;

import java.util.*;

/** Things lying about that can be taken along on a way that is walked anyway. Positions are {x, y, z}. */
public final class Detour {
	private Detour() {}
	/** The body takes up what is this near to its middle, sideways. */
	public static final double TAKES = 1.2;
	/** drop: which one. after: it comes behind this corner of the way (0: before the first). extra: blocks more than without it. */
	public record Via(int drop, int after, double extra) {}

	static double flat(double[] a, double[] b) { return Math.hypot(a[0] - b[0], a[2] - b[2]); }
	/** Distance from a point to a straight piece of the way. */
	static double off(double[] p, double[] a, double[] b) {
		double dx = b[0] - a[0], dz = b[2] - a[2], l = dx * dx + dz * dz;
		double k = l < 1e-9 ? 0 : Math.clamp(((p[0] - a[0]) * dx + (p[2] - a[2]) * dz) / l, 0, 1);
		return Math.hypot(p[0] - a[0] - k * dx, p[2] - a[2] - k * dz);
	}
	/** Picked up without any detour: the way goes right past them at the same height. */
	public static Set<Integer> along(List<double[]> way, List<double[]> drops) {
		Set<Integer> s = new LinkedHashSet<>();
		for (int i = 0; i < drops.size(); i++) for (int k = 0; k + 1 < way.size(); k++) {
			double[] d = drops.get(i), a = way.get(k), b = way.get(k + 1);
			if (d[1] < Math.min(a[1], b[1]) - 1 || d[1] > Math.max(a[1], b[1]) + 1.8) continue;
			if (off(d, a, b) <= TAKES) { s.add(i); break; }
		}
		return s;
	}
	/**
	 * Which of the others are worth a bend in the way, and where. way: from the feet to the end, corner by corner.
	 * The cheapest bend first. One before the end is never longer than going there and back from the end, and it saves the stop. most: blocks of detour for all together; what does not fit in is fetched later.
	 */
	public static List<Via> bends(List<double[]> way, List<double[]> drops, double most) {
		List<double[]> now = new ArrayList<>(way);
		List<Integer> after = new ArrayList<>(); // for every point of the bent way: the corner of the old way it follows
		for (int i = 0; i < way.size(); i++) after.add(i);
		Set<Integer> left = new LinkedHashSet<>();
		Set<Integer> free = along(way, drops);
		for (int i = 0; i < drops.size(); i++) if (!free.contains(i)) left.add(i);
		List<Via> out = new ArrayList<>();
		Map<Integer, double[]> placed = new HashMap<>();
		double spent = 0;
		while (!left.isEmpty() && now.size() > 1) {
			int best = -1, at = -1;
			double least = Double.POSITIVE_INFINITY;
			for (int i : left) for (int k = 0; k + 1 < now.size(); k++) {
				double[] d = drops.get(i);
				double extra = flat(now.get(k), d) + flat(d, now.get(k + 1)) - flat(now.get(k), now.get(k + 1));
				if (extra < least) { least = extra; best = i; at = k; }
			}
			if (best < 0 || spent + least > most) break;
			left.remove(best);
			spent += least;
			now.add(at + 1, drops.get(best));
			after.add(at + 1, after.get(at));
			placed.put(best, new double[]{after.get(at + 1), least});
			// along the new way something else may lie for free
			Set<Integer> more = along(now, drops);
			left.removeAll(more);
		}
		for (double[] p : now) for (var e : placed.entrySet()) if (p == drops.get(e.getKey())) out.add(new Via(e.getKey(), (int) e.getValue()[0], e.getValue()[1]));
		return out;
	}
}
