package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;

/**
 * Which place to stand is the quickest, not which is the nearest: the way there, the turns and the breaking, shared by all blocks that are reached from it.
 * All times are game ticks.
 */
public final class Stance {
	private Stance() {}
	/** Ticks until the body stands still and the crosshair is steady after a walk. */
	static final double STOP = 6;
	/** What one step up, one block down and one corner cost more than walking on. The same estimates as Routes. */
	static final double UP = 7, DOWN = 3, CORNER = 2.4;

	/** walk: ticks to get there (0: it stands there already). yaw, pitch, work: per block that is reached from there, where the camera has to look and how long it takes to break. on: ticks from there to what is left over afterwards. */
	public record Spot(double walk, double[] yaw, double[] pitch, double[] work, double on) {
		public int reaches() { return work.length; }
	}

	/** Degrees between two views. */
	public static double angle(double yaw, double pitch, double yaw2, double pitch2) {
		double y = ((yaw2 - yaw) % 360 + 540) % 360 - 180;
		return Math.hypot(y, pitch2 - pitch);
	}
	/** Ticks for a way of this length. perTick: blocks per tick. */
	public static double walk(double blocks, int ups, int downs, int corners, double perTick) {
		if (blocks <= 0 && ups + downs == 0) return 0;
		return blocks / Math.max(.02, perTick) + ups * UP + downs * DOWN + corners * CORNER + STOP;
	}
	/** Ticks from now until all its blocks are gone: always the next one with the least turning. The first turn happens while the feet are still on the way. */
	public static double all(Spot s, double yaw, double pitch, double degreesPerTick) {
		int n = s.reaches();
		if (n == 0) return Double.POSITIVE_INFINITY;
		double rate = Math.max(1, degreesPerTick), sum = 0;
		BitSet left = new BitSet(n);
		left.set(0, n);
		boolean first = true;
		while (!left.isEmpty()) {
			int next = -1;
			double least = Double.POSITIVE_INFINITY;
			for (int i = left.nextSetBit(0); i >= 0; i = left.nextSetBit(i + 1)) {
				double a = angle(yaw, pitch, s.yaw[i], s.pitch[i]);
				if (a < least) { least = a; next = i; }
			}
			if (next < 0) return Double.POSITIVE_INFINITY; // a view that is no number
			double turn = least / rate;
			sum += first ? Math.max(s.walk, turn) : turn;
			sum += Math.max(0, s.work[next]);
			yaw = s.yaw[next];
			pitch = s.pitch[next];
			left.clear(next);
			first = false;
		}
		return sum;
	}
	/** The number to compare: ticks per block, the way there and the way on shared by all blocks of the spot. */
	public static double perBlock(Spot s, double yaw, double pitch, double degreesPerTick) {
		return s.reaches() == 0 ? Double.POSITIVE_INFINITY : (all(s, yaw, pitch, degreesPerTick) + Math.max(0, s.on)) / s.reaches();
	}
	/** Numbers of the good ones, the best first: all that are at most "bound" percent slower than the best. The caller takes one of them by chance. */
	public static List<Integer> good(double[] perBlock, int bound) {
		List<Integer> l = new ArrayList<>();
		for (int i = 0; i < perBlock.length; i++) if (Double.isFinite(perBlock[i])) l.add(i);
		l.sort(Comparator.comparingDouble(i -> perBlock[i]));
		if (l.isEmpty()) return l;
		double most = perBlock[l.getFirst()] * (1 + Math.max(0, bound) / 100.0) + 1e-9;
		l.removeIf(i -> perBlock[i] > most);
		return l;
	}

	/**
	 * The blocks to break now, without those that carry the next place to stand or the way to it. They come later, when the character has moved on.
	 * When nothing else is left there is no next place worth keeping: then all of them.
	 */
	public static List<Cell> spare(List<Cell> order, Set<Cell> floorOfNext) {
		List<Cell> now = new ArrayList<>(order);
		now.removeIf(floorOfNext::contains);
		return now.isEmpty() ? List.copyOf(order) : now;
	}
}
