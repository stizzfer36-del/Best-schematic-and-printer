package blueprint.mod.core.plan;

import blueprint.mod.core.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** The last trips to the marked chests: where the work was and what was brought from them. Says which things are used often, and where. */
public final class Fetches {
	/** work: a Cell as text. at: milliseconds. */
	public static final class Trip {
		public String work = "";
		public Map<String, Integer> got = new TreeMap<>();
		public long at;
		public Trip() {}
		public Trip(Cell work, Map<String, Integer> got, long at) { this.work = work.toString(); this.got.putAll(got); this.at = at; }
	}
	private static final class Saved { int version = 1; List<Trip> trips = new ArrayList<>(); }
	private static final int MOST = 64, KINDS = 12;
	private static final double DAY = 86_400_000, HALF = 7 * DAY, OLD = 30 * DAY;
	private final Deque<Trip> trips = new ArrayDeque<>();
	private boolean changed;

	/** file null or not there: an empty book. */
	public static Fetches load(Path file) {
		Fetches f = new Fetches();
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.trips == null) return f;
		for (Trip t : s.trips) {
			if (t == null || t.work == null || t.got == null) continue;
			try { Cell.of(t.work); } catch (RuntimeException e) { continue; } // not a place
			t.got.values().removeIf(n -> n == null || n <= 0);
			if (!t.got.isEmpty()) f.trips.addLast(t);
		}
		return f;
	}
	public synchronized void save(Path file) throws IOException {
		if (!changed || file == null) return;
		Saved s = new Saved();
		s.trips.addAll(trips);
		Disk.write(file, Disk.GSON.toJson(s));
		changed = false;
	}
	/** got: how many more of each there are than before the trip; what became less does not count. */
	public synchronized void add(Cell work, Map<String, Integer> got, long now) {
		Map<String, Integer> most = new LinkedHashMap<>();
		got.entrySet().stream().filter(e -> e.getValue() > 0).sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(KINDS).forEach(e -> most.put(e.getKey(), e.getValue()));
		if (most.isEmpty()) return;
		trips.addLast(new Trip(work, most, now));
		while (trips.size() > MOST) trips.removeFirst();
		changed = true;
	}
	/** The trips that still say something, the oldest first. */
	public synchronized List<Trip> recent(long now) { return trips.stream().filter(t -> now - t.at < OLD).toList(); }
	/** 1 for a trip just now, half of that for one a week ago. */
	static double weight(Trip t, long now) { return Math.pow(.5, Math.max(0, now - t.at) / HALF); }
}
