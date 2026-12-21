package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * How long this server takes to answer, in game ticks, learned from its answers: so that a wait is long enough on a slow server and no longer than needed on a quick one.
 * Every wait keeps the number it always had until enough answers were seen, and never grows to more than three times that number.
 */
public final class Latency {
	/** PLACE, BREAK: until the server has confirmed the click at a block. SLOT: until it has worked out a recipe. SCREEN: until a chest, table or furnace opens. SHOP: until something comes of a click in a shop. */
	public enum Kind { PLACE, BREAK, SLOT, SCREEN, SHOP }
	/** So many answers must be known before they count, so many are kept, and so many of the last session: the server may be busier or quieter by now. */
	static final int ENOUGH = 12, KEEP = 64, OLD = 24;
	/** Longer than this was no answer but a pause of the game or a lost line. */
	static final int MOST = 300;
	/** No wait grows to more than this many times its old number. */
	static final int GROW = 3;
	private static final class Seen { final ArrayDeque<Integer> ticks = new ArrayDeque<>(); double kept, back; int high = -1, missed; }
	private static final class SavedKind { List<Integer> ticks = new ArrayList<>(); double kept, back; }
	private static final class Saved { int version = 1; Map<String, SavedKind> kinds = new TreeMap<>(); }
	private final Map<Kind, Seen> all = new EnumMap<>(Kind.class);
	private boolean dirty;

	/** file: null, or one that need not exist yet. */
	public static Latency load(Path file) {
		Latency l = new Latency();
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.kinds == null) return l;
		for (Kind k : Kind.values()) {
			SavedKind old = s.kinds.get(k.name());
			if (old == null) continue;
			List<Integer> t = old.ticks == null ? List.of() : old.ticks;
			for (Integer n : t.subList(Math.max(0, t.size() - OLD), t.size())) if (n != null) l.answered(k, n);
			Seen seen = l.of(k);
			if (old.kept >= 0 && old.back >= 0 && Double.isFinite(old.kept + old.back)) { seen.kept = old.kept; seen.back = old.back; }
		}
		l.dirty = false;
		return l;
	}
	public synchronized void save(Path file) throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		all.forEach((k, v) -> { SavedKind o = new SavedKind(); o.ticks.addAll(v.ticks); o.kept = v.kept; o.back = v.back; s.kinds.put(k.name(), o); });
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}

	/** The server answered after so many ticks. */
	public synchronized void answered(Kind k, long ticks) {
		if (ticks < 0 || ticks > MOST) return;
		Seen s = of(k);
		s.ticks.addLast((int) ticks);
		while (s.ticks.size() > KEEP) s.ticks.removeFirst();
		s.missed = 0;
		int[] l = s.ticks.stream().mapToInt(Integer::intValue).sorted().toArray();
		s.high = l[(int) Math.ceil(l.length * .95) - 1];
		dirty = true;
	}
	/** Nothing came within the wait. Once that may be a click that missed; several times in a row the wait may have been too short. */
	public synchronized void missed(Kind k) { of(k).missed++; }
	/** What became of a block after the answer: it stands (or is gone) as clicked, or the server took it back. Older ones fade. */
	public synchronized void kept(Kind k, boolean ok) {
		Seen s = of(k);
		if (ok) s.kept++; else s.back++;
		if (s.kept + s.back > 200) { s.kept /= 2; s.back /= 2; }
		dirty = true;
	}

	/** The wait to use where it always was "now" ticks: longer where the server needs it, never shorter. */
	public int wait(Kind k, int now) { return wait(k, now, now); }
	/** The same, and shorter down to "least" where the server is known to be quick: for waits after which it only looks and tries again. */
	public synchronized int wait(Kind k, int now, int least) {
		Seen s = of(k);
		int w = now;
		if (s.ticks.size() >= ENOUGH) w = Math.max(Math.min(least, now), room(s.high));
		else for (Kind line : List.of(Kind.PLACE, Kind.BREAK)) { // nothing is answered quicker than a click at a block
			Seen o = of(line);
			if (o.ticks.size() >= ENOUGH) w = Math.max(w, room(o.high));
		}
		if (s.missed > 0) w = Math.max(w, (int) Math.ceil(now * (1 + .5 * (s.missed - 1))));
		return Math.min(w, now * GROW);
	}
	/** Almost all answers came within "high" ticks: half as much again, and a little for the unevenness of ticks. */
	private static int room(int high) { return (int) Math.ceil(high * 1.5) + 3; }

	/** The time within which 19 of 20 answers came, or -1 while too few are known. */
	public synchronized int high(Kind k) { Seen s = of(k); return s.ticks.size() < ENOUGH ? -1 : s.high; }
	/** Of the blocks clicked lately, the share that the server took back, 0 to 1; NaN while too few are known. */
	public synchronized double takenBack(Kind k) { Seen s = of(k); double n = s.kept + s.back; return n < ENOUGH ? Double.NaN : s.back / n; }
	/** For the log. */
	public synchronized String line() {
		StringBuilder b = new StringBuilder();
		for (Kind k : Kind.values()) {
			if (high(k) < 0) continue;
			if (!b.isEmpty()) b.append(", ");
			b.append(k.name().toLowerCase(Locale.ROOT)).append(' ').append(high(k)).append(" ticks");
			if (takenBack(k) >= .005) b.append(" (").append(Math.round(takenBack(k) * 100)).append(" of 100 taken back)");
		}
		return b.isEmpty() ? "not known yet" : b.toString();
	}
	private Seen of(Kind k) { return all.computeIfAbsent(k, x -> new Seen()); }
}
