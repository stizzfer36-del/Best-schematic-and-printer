package blueprint.mod.core.run;

import java.util.List;

/** The shortest walk past a few places, and where it begins. The walk ends at the last one, wherever that is. */
public final class Round {
	private Round() {}
	/** A step up or down counts like this many on the flat. */
	static final double STEP = 2;
	public static double apart(double[] a, double[] b) { return Math.hypot(a[0] - b[0], a[2] - b[2]) + STEP * Math.abs(a[1] - b[1]); }
	/** Which of them to go to first. from: the way from here to each. All orders are tried up to seven places, more are taken by the nearest. */
	public static int first(List<double[]> at, double[] from) {
		int n = Math.min(7, at.size());
		if (n <= 1) return 0;
		double[][] d = new double[n][n];
		for (int i = 0; i < n; i++) for (int k = 0; k < n; k++) d[i][k] = apart(at.get(i), at.get(k));
		// the shortest rest of the walk from each place, by the set of places that are done (Held and Karp)
		double[][] left = new double[1 << n][n];
		int all = (1 << n) - 1;
		for (int set = all - 1; set > 0; set--) for (int i = 0; i < n; i++) {
			if ((set & 1 << i) == 0) continue;
			double best = Double.POSITIVE_INFINITY;
			for (int k = 0; k < n; k++) if ((set & 1 << k) == 0) best = Math.min(best, d[i][k] + left[set | 1 << k][k]);
			left[set][i] = best;
		}
		int first = 0;
		for (int i = 1; i < n; i++) if (from[i] + left[1 << i][i] < from[first] + left[1 << first][first] - 1e-9) first = i;
		return first;
	}
}
