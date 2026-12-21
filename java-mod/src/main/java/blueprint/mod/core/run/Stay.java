package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * When the player stays where they stand and when they take a step, taken from their recordings: from one block to the next, was the next one within reach already, and did the feet move all the same?
 * Out of that comes one number for breaking and one for placing: up to this distance they stay. Only where the recording says where the feet were.
 */
public final class Stay {
	/** Quarters of a block, up to five blocks from the eye: further off there was nothing to decide. */
	static final int BANDS = 20;
	static final double EYE = 1.62, STEP = .7;
	/** More ticks between two blocks than this, and something else happened in between. */
	static final int APART = 100;
	/** Decisions needed, and how many of them of each sort. */
	static final int LEAST = 30, EACH = 6;
	/** Recordings kept, the newest by name. */
	static final int RUNS = 20;

	static final class Run { int[] breakStayed = new int[BANDS], breakMoved = new int[BANDS], placeStayed = new int[BANDS], placeMoved = new int[BANDS]; }
	private static final class Saved { int version = 1; TreeMap<String, Run> runs = new TreeMap<>(); }
	private final Path file;
	private final TreeMap<String, Run> runs = new TreeMap<>();
	private boolean dirty;
	/** file: null keeps it in memory only. */
	public Stay(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s != null && s.runs != null) s.runs.forEach((k, r) -> { if (r != null && whole(r.breakStayed) && whole(r.breakMoved) && whole(r.placeStayed) && whole(r.placeMoved)) runs.put(k, r); });
	}
	private static boolean whole(int[] a) { return a != null && a.length == BANDS; }
	public synchronized void save() throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		s.runs.putAll(runs);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}

	/** One recording. The same one again takes the place of what it said before. Returns how many decisions were in it. */
	public synchronized int learn(String name, Trace t) {
		Run r = new Run();
		int n = 0;
		Trace.Mark last = null;
		for (Trace.Mark m : t.marks) {
			if (m.kind() != Trace.Kind.BREAK && m.kind() != Trace.Kind.PLACE) continue;
			Trace.Mark p = last;
			last = m;
			if (p == null || p.kind() != m.kind() || p.part() != m.part() || m.tick() - p.tick() > APART || p.at().equals(m.at()) || p.feet() == null || m.feet() == null) continue;
			double[] a = p.feet(), b = m.feet();
			double far = far(a, m);
			if (!(far < BANDS / 4.0)) continue; // out of reach: a step was needed
			boolean moved = Math.hypot(a[0] - b[0], a[2] - b[2]) > STEP || Math.abs(a[1] - b[1]) > .9;
			int[] to = m.kind() == Trace.Kind.BREAK ? moved ? r.breakMoved : r.breakStayed : moved ? r.placeMoved : r.placeStayed;
			to[(int) (far * 4)]++;
			n++;
		}
		if (n == 0) return 0;
		runs.put(name, r);
		while (runs.size() > RUNS) runs.pollFirstEntry();
		dirty = true;
		return n;
	}
	/** From the eye of someone standing there to the middle of the block. */
	private static double far(double[] feet, Trace.Mark m) {
		double x = feet[0] - m.at().x() - .5, y = feet[1] + EYE - m.at().y() - .5, z = feet[2] - m.at().z() - .5;
		return Math.sqrt(x * x + y * y + z * z);
	}
	private int[] sum(Trace.Kind k, boolean moved) {
		int[] n = new int[BANDS];
		for (Run r : runs.values()) {
			int[] a = k == Trace.Kind.BREAK ? moved ? r.breakMoved : r.breakStayed : moved ? r.placeMoved : r.placeStayed;
			for (int i = 0; i < BANDS; i++) n[i] += a[i];
		}
		return n;
	}
	/**
	 * Up to this distance from the eye they stay, further off they step closer although they could reach it. NaN: not enough seen, or the distance does not explain it (someone who always stays has no such line).
	 * It is the line that gets the fewest decisions wrong, and it has to be clearly better than no line at all.
	 */
	public synchronized double reach(Trace.Kind k) {
		int[] stayed = sum(k, false), moved = sum(k, true);
		int s = Arrays.stream(stayed).sum(), m = Arrays.stream(moved).sum();
		if (s + m < LEAST || s < EACH || m < EACH) return Double.NaN;
		int wrong = s, least = Integer.MAX_VALUE, at = 0; // the line at 0: everybody who stayed is on the wrong side
		for (int i = 0; i < BANDS; i++) {
			wrong += moved[i] - stayed[i];
			if (wrong < least) { least = wrong; at = i + 1; }
		}
		if (at >= BANDS || least > .7 * Math.min(s, m)) return Double.NaN;
		return at / 4.0;
	}
	/** One line for the comparison with the bot, or "" when nothing was seen. */
	public synchronized String told(Trace.Kind k) {
		int s = Arrays.stream(sum(k, false)).sum(), m = Arrays.stream(sum(k, true)).sum();
		if (s + m == 0) return "";
		double r = reach(k);
		String what = k == Trace.Kind.BREAK ? "breaking" : "placing";
		return String.format(Locale.ROOT, "%s: you stayed on the spot for %d of %d blocks that were in reach", what, s, s + m) + (Double.isNaN(r) ? "" : String.format(Locale.ROOT, ", mostly up to %.1f blocks from the eye", r));
	}
}
