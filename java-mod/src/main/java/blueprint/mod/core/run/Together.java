package blueprint.mod.core.run;

import java.util.*;

/** Doing two things at once: may a block be broken while the feet are still walking? Only when it stays in reach and in view until it is gone, or when the walk ends where it can be reached. */
public final class Together {
	private Together() {}

	/**
	 * Where the body will be: one position {x, y, z} per tick from now on, along the coming corners of the way. The last corner is where it stays.
	 * speed: blocks per tick, as it walks now.
	 */
	public static List<double[]> ahead(double[] from, List<double[]> corners, double speed, int ticks) {
		List<double[]> out = new ArrayList<>(ticks + 1);
		double x = from[0], y = from[1], z = from[2];
		int at = 0;
		out.add(new double[]{x, y, z});
		for (int n = 0; n < ticks; n++) {
			double left = Math.max(0, speed);
			while (at < corners.size() && left > 0) {
				double[] c = corners.get(at);
				double dx = c[0] - x, dz = c[2] - z, d = Math.hypot(dx, dz);
				if (d <= left) {
					x = c[0];
					y = c[1];
					z = c[2];
					left -= d;
					at++;
					continue;
				}
				x += dx / d * left;
				z += dz / d * left;
				y += (c[1] - y) * Math.min(1, left / d);
				left = 0;
			}
			out.add(new double[]{x, y, z});
		}
		return out;
	}
	/** Tick at which such a walk is over, or -1 when it still goes on at the end of the list. */
	public static int over(List<double[]> ahead) {
		int n = ahead.size() - 1;
		while (n > 0 && same(ahead.get(n), ahead.get(n - 1))) n--;
		return n == ahead.size() - 1 && n > 0 ? -1 : n;
	}
	private static boolean same(double[] a, double[] b) { return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]) < 1e-9; }

	/**
	 * The tick at which the breaking may begin, or -1 when it must wait until the feet stand still.
	 * can: per tick from now, is the block in reach and in view? aim: ticks until the crosshair is on it. work: ticks to break it.
	 * stays: the walk ends at a place from which it can be broken, so whatever is not finished on the way is finished there.
	 * A gap in between would throw away the work done so far, so it only counts from the last gap on.
	 */
	public static int begin(boolean[] can, int aim, int work, boolean stays) {
		int from = Math.max(0, aim);
		if (from >= can.length) return stays && can.length > 0 && can[can.length - 1] ? from : -1;
		int end = Math.min(can.length, from + Math.max(1, work));
		int start = from;
		// in reach now and long enough
		boolean whole = from + work <= can.length;
		for (int i = from; i < end && whole; i++) whole = can[i];
		if (whole) return from;
		if (!stays) return later(can, from, work);
		// the walk ends in reach: from the last gap on it stays in reach for good
		for (int i = from; i < can.length; i++) if (!can[i]) start = i + 1;
		return start < can.length ? start : -1;
	}
	/** The first later stretch that is long enough. */
	private static int later(boolean[] can, int from, int work) {
		int run = 0;
		for (int i = from; i < can.length; i++) {
			run = can[i] ? run + 1 : 0;
			if (run >= Math.max(1, work)) return i - run + 1;
		}
		return -1;
	}
}
