package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * How far a slide or a jump really carries, compared with what the movement model said: a small factor for each kind of motion on each kind of ground.
 * Every sample is measured against the model's own word, never against the corrected one, so a correction cannot build on itself.
 * It says nothing before several samples agree, stays small, follows only the last samples, and is dropped when the ways it corrected end further off than the model alone would have.
 */
public final class Corrections {
	/** Samples kept for each kind, samples needed before anything changes, corrected samples that are looked at to judge the correction. */
	static final int KEPT = 25, NEED = 8, JUDGED = 8;
	/** Shorter ways than this, in blocks, say nothing about a factor. */
	public static final double SHORT = .1;
	/** off: real length over the model's length, less 1. used: the correction that was in force at the time. */
	static final class Sample { double off, used; Sample() {} Sample(double off, double used) { this.off = off; this.used = used; } }
	static final class Known { List<Sample> last = new ArrayList<>(); int dropped, misses; }
	private static final class Saved { int version = 1; Map<String, Known> moves = new TreeMap<>(); }
	private final Path file;
	private final Map<String, Known> all = new TreeMap<>();
	private boolean dirty;

	/** file: null keeps it in memory only. */
	public Corrections(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.moves == null) return;
		s.moves.forEach((k, v) -> {
			if (k == null || v == null) return;
			if (v.last == null) v.last = new ArrayList<>();
			v.last.removeIf(x -> x == null || !Double.isFinite(x.off) || !Double.isFinite(x.used));
			all.put(k, v);
		});
	}
	/** The kind of ground, the same name when it is learned and when it is used. height: how far the feet are above a whole block, 0 to 1. */
	public static String ground(boolean water, boolean sneaking, double friction, double speedFactor, double height) {
		if (water) return "water edge";
		if (sneaking) return "sneaking";
		if (friction > .9) return "ice";
		if (friction > .61) return "slime";
		if (speedFactor < 1) return "soul sand";
		return height > .01 && height < .99 ? "step" : "normal";
	}
	private static String key(String kind, String ground) { return kind + "|" + ground; }
	/** The most a factor may change, and the most blocks it may add or take. Jumps less: a landing has an edge. */
	private static double most(String kind) { return kind.equals("stop") ? .3 : .1; }
	private static double blocks(String kind) { return kind.equals("stop") ? .4 : .2; }

	/** What to multiply the model's length with. 1 while nothing is sure. */
	public synchronized double factor(String kind, String ground, double length) {
		Known k = all.get(key(kind, ground));
		if (k == null || !(length >= SHORT) || Double.isInfinite(length)) return 1;
		double most = Math.min(most(kind), blocks(kind) / length);
		return 1 + Math.clamp(learned(k), -most, most);
	}
	/** The middle of the last samples, or 0 when they are too few or do not agree on the direction. */
	private static double learned(Known k) {
		int n = k.last.size();
		if (n < Math.min(KEPT, NEED * (1 + k.dropped))) return 0;
		double[] d = k.last.stream().mapToDouble(s -> s.off).sorted().toArray();
		double mid = n % 2 == 1 ? d[n / 2] : (d[n / 2 - 1] + d[n / 2]) / 2;
		long same = Arrays.stream(d).filter(x -> x * mid > 0).count();
		return Math.abs(mid) < .01 || same < .75 * n ? 0 : mid;
	}
	/** One slide or jump that ended by itself. model, real: blocks along the way. used: the factor that was in force when it was decided. */
	public synchronized void add(String kind, String ground, double model, double real, double used) {
		if (!(model >= SHORT) || Double.isInfinite(model) || !Double.isFinite(real) || !Double.isFinite(used)) return;
		Known k = all.computeIfAbsent(key(kind, ground), q -> new Known());
		k.last.add(new Sample(Math.clamp(real / model - 1, -1, 1), used - 1));
		while (k.last.size() > KEPT) k.last.removeFirst();
		k.misses = 0;
		dirty = true;
		if (worse(k)) drop(k);
	}
	/** A jump that did not come down where it should at all. Two in a row with a correction in force: that correction goes. */
	public synchronized void miss(String kind, String ground, double used) {
		Known k = all.get(key(kind, ground));
		if (k == null || used == 1) return;
		dirty = true;
		if (++k.misses >= 2) drop(k);
	}
	/** Of the last corrected samples: is what is left after the correction more than what the model alone was off? */
	private static boolean worse(Known k) {
		double with = 0, without = 0;
		int n = 0;
		for (int i = k.last.size() - 1; i >= 0 && n < JUDGED; i--) {
			Sample s = k.last.get(i);
			if (s.used == 0) continue;
			n++;
			with += Math.min(.5, Math.abs(s.off - s.used)); // one wild sample does not decide
			without += Math.min(.5, Math.abs(s.off));
		}
		return n >= JUDGED && with > without * 1.05;
	}
	/** Begins anew, and asks for more samples than before. */
	private static void drop(Known k) { k.last.clear(); k.misses = 0; k.dropped = Math.min(k.dropped + 1, 2); }

	/** Kind and ground, samples, factor: for a report. */
	public synchronized String table() {
		StringBuilder b = new StringBuilder();
		all.forEach((n, k) -> b.append(n).append('\t').append(k.last.size()).append('\t').append(String.format(Locale.ROOT, "%.3f", 1 + learned(k))).append('\n'));
		return b.toString();
	}
	public synchronized void save() throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		s.moves.putAll(all);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
}
