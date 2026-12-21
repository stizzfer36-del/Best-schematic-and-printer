package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;

/**
 * What was done again and again, taken out of a recording as steps relative to each other: "one block further, eight times, three ticks apart, standing two blocks back".
 * Only from results that were seen in the world. Directions are turned so that the first step sideways goes forward: a row to the east and a row to the south are the same pattern.
 */
public final class Patterns {
	private Patterns() {}
	/** Two blocks further apart in time than this are not one action. */
	static final int APART = 60;
	/** A pattern shorter than this says nothing. */
	static final int LEAST = 3;
	/** From one block to the next: forward, up, right. */
	public record Step(int forward, int up, int right) {}
	/**
	 * unit: the steps that repeat. times: how often they came in a row. ticks: median ticks per block. stand: where the feet were, from the block: forward, up, right; null when it is not recorded.
	 * walks: the feet kept the same distance to the work (they moved along); otherwise it was done from one place with the view alone. seen: how many such stretches there were.
	 */
	public record Pattern(Trace.Kind kind, List<Step> unit, int times, double ticks, double[] stand, boolean walks, int seen, List<String> what) {
		public String name() {
			StringBuilder b = new StringBuilder(kind == Trace.Kind.BREAK ? "break" : "place");
			for (Step s : unit) b.append('_').append(s.forward).append('.').append(s.up).append('.').append(s.right);
			return b.toString();
		}
	}

	/** A quarter turn is one of four: 0 = forward is +x, 1 = +z, 2 = -x, 3 = -z. */
	static int quarter(int dx, int dz) { return Math.abs(dx) >= Math.abs(dz) ? dx >= 0 ? 0 : 2 : dz >= 0 ? 1 : 3; }
	static Step turn(int dx, int dy, int dz, int q) {
		return switch (q) {
			case 0 -> new Step(dx, dy, dz);
			case 1 -> new Step(dz, dy, -dx);
			case 2 -> new Step(-dx, dy, -dz);
			default -> new Step(-dz, dy, dx);
		};
	}
	/** Back into the world: {x, y, z}. */
	static int[] back(Step s, int q) {
		return switch (q) {
			case 0 -> new int[]{s.forward, s.up, s.right};
			case 1 -> new int[]{-s.right, s.up, s.forward};
			case 2 -> new int[]{-s.forward, s.up, -s.right};
			default -> new int[]{s.right, s.up, -s.forward};
		};
	}

	/** All patterns of a run, the ones that covered the most blocks first. */
	public static List<Pattern> of(Trace t) {
		Map<String, Pattern> all = new LinkedHashMap<>();
		Map<String, Integer> covered = new HashMap<>();
		for (Trace.Kind kind : List.of(Trace.Kind.BREAK, Trace.Kind.PLACE)) {
			List<Trace.Mark> run = new ArrayList<>();
			for (Trace.Mark m : t.marks) {
				if (m.kind() != kind) continue;
				if (!run.isEmpty()) {
					Trace.Mark p = run.getLast();
					if (p.part() != m.part() || m.tick() - p.tick() > APART || p.at().far(m.at()) > 6) { cut(run, all, covered); run.clear(); }
					else if (p.at().equals(m.at())) continue;
				}
				run.add(m);
			}
			cut(run, all, covered);
		}
		List<Pattern> l = new ArrayList<>(all.values());
		l.sort(Comparator.comparingInt((Pattern p) -> -covered.get(p.name())).thenComparing(Pattern::name));
		return l;
	}
	/** Finds the stretches in one run where the same few steps repeat: from every place the unit that covers the most, then on behind it. */
	private static void cut(List<Trace.Mark> run, Map<String, Pattern> all, Map<String, Integer> covered) {
		int n = run.size() - 1; // steps
		if (n + 1 < LEAST) return;
		int[][] d = new int[n][];
		for (int i = 0; i < n; i++) {
			Cell a = run.get(i).at(), b = run.get(i + 1).at();
			d[i] = new int[]{b.x() - a.x(), b.y() - a.y(), b.z() - a.z()};
		}
		for (int i = 0; i < n; ) {
			int best = 0, unit = 0;
			for (int u = 1; u <= 8 && i + u <= n; u++) {
				int k = i + u;
				while (k < n && Arrays.equals(d[k], d[k - u])) k++;
				int whole = (k - i) / u * u;
				if (whole / u < 2 || whole + 1 < LEAST) continue;
				if (whole > best) { best = whole; unit = u; } // the shorter unit wins a tie: it came first
			}
			if (best == 0) { i++; continue; }
			note(run.subList(i, i + best + 1), d, i, unit, best / unit, all, covered);
			i += best;
		}
	}
	private static void note(List<Trace.Mark> part, int[][] d, int from, int unit, int times, Map<String, Pattern> all, Map<String, Integer> covered) {
		int q = 0;
		for (int i = from; i < from + unit; i++) if (d[i][0] != 0 || d[i][2] != 0) { q = quarter(d[i][0], d[i][2]); break; }
		List<Step> steps = new ArrayList<>();
		for (int i = from; i < from + unit; i++) steps.add(turn(d[i][0], d[i][1], d[i][2], q));
		List<Double> gaps = new ArrayList<>();
		for (int i = 1; i < part.size(); i++) gaps.add((double) (part.get(i).tick() - part.get(i - 1).tick()));
		Collections.sort(gaps);
		double ticks = gaps.get(gaps.size() / 2);
		// where the feet were, seen from the block: middle of all, and how much it changed on the way
		double[] stand = null;
		boolean walks = false, known = true;
		for (Trace.Mark m : part) known &= m.feet() != null;
		if (known) {
			stand = new double[3];
			for (Trace.Mark m : part) {
				double[] r = seen(m, q);
				for (int i = 0; i < 3; i++) stand[i] += r[i] / part.size();
			}
			double[] a = part.getFirst().feet(), b = part.getLast().feet();
			Cell x = part.getFirst().at(), y = part.getLast().at();
			walks = Math.hypot(a[0] - b[0], a[2] - b[2]) > .5 * Math.hypot(x.x() - y.x(), x.z() - y.z()) && x.far(y) > 1;
		}
		Set<String> what = new TreeSet<>();
		for (Trace.Mark m : part) if (!m.what().isEmpty()) what.add(m.what());
		Pattern p = new Pattern(part.getFirst().kind(), List.copyOf(steps), times, ticks, stand, walks, 1, List.copyOf(what));
		covered.merge(p.name(), part.size(), Integer::sum);
		all.merge(p.name(), p, (o, now) -> {
			Set<String> w = new TreeSet<>(o.what);
			w.addAll(now.what);
			Pattern big = now.times > o.times ? now : o;
			double s = o.seen;
			return new Pattern(o.kind, o.unit, big.times, (o.ticks * s + now.ticks) / (s + 1), big.stand, big.walks, o.seen + 1, List.copyOf(w));
		});
	}
	private static double[] seen(Trace.Mark m, int q) {
		double dx = m.feet()[0] - m.at().x() - .5, dy = m.feet()[1] - m.at().y(), dz = m.feet()[2] - m.at().z() - .5;
		return switch (q) {
			case 0 -> new double[]{dx, dy, dz};
			case 1 -> new double[]{dz, dy, -dx};
			case 2 -> new double[]{-dx, dy, -dz};
			default -> new double[]{-dz, dy, dx};
		};
	}

	/** The same steps from another block, in another direction ({1,0} = towards +x, {0,1} = +z...), as cells in the order they were done. */
	public static List<Cell> apply(Pattern p, Cell first, int dirX, int dirZ, int times) {
		int q = quarter(dirX, dirZ);
		List<Cell> l = new ArrayList<>(List.of(first));
		Cell c = first;
		for (int n = 0; n < times; n++) for (Step s : p.unit) {
			int[] d = back(s, q);
			c = c.plus(d[0], d[1], d[2]);
			if (!l.contains(c)) l.add(c);
		}
		return l;
	}
	/** Where to stand for this block, as the player did, or null when the recording does not say. */
	public static Cell stand(Pattern p, Cell block, int dirX, int dirZ) {
		if (p.stand == null) return null;
		int[] d = back(new Step((int) Math.round(p.stand[0]), (int) Math.round(p.stand[1]), (int) Math.round(p.stand[2])), quarter(dirX, dirZ));
		return block.plus(d[0], d[1], d[2]);
	}
}
