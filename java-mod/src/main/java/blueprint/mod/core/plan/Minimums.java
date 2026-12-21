package blueprint.mod.core.plan;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * When to get something again so that it does not run out: from how fast it went lately, how long it takes to get, and how much should always be there. Kept per world.
 * An item that could not be got is left alone for a while, longer each time.
 */
public final class Minimums {
	/** Hours after which what was used counts for a third. */
	static final double FADE = 5;
	/** So many hours of use are got at once, and so much earlier than the time it takes is it asked for. */
	static final double COVER = 2, SAFE = 1.5;
	/** Seconds to get something nobody ever measured, and the longest that is believed. */
	static final double LEAD = 600, LONGEST = 4 * 3600;
	/** Milliseconds: after something came, after the first failure, after the player took the job off the queue, and at most. */
	static final long SOON = 5 * 60_000L, FAILED = 10 * 60_000L, TAKEN_OFF = 3600_000L, MOST = 4 * 3600_000L;

	/** least: should always be there. most: never more than this is got. */
	public record Want(int least, int most) {}
	/** there: all that is owned. held: the part of it that others need. coming: on its way for the stock. */
	public record Stock(int there, int held, int coming) {
		int free() { return Math.max(0, there - held) + coming; }
	}
	/** upTo: how many free ones there should be afterwards. hours: until none is left, as it goes now. */
	public record Get(String item, int have, int upTo, boolean urgent, double hours) {
		public int missing() { return upTo - have; }
	}
	/** Seconds from asking for it until it is there. Not a number, or 0: not known. */
	public interface Lead { double seconds(String item); }

	private static final class Line {
		double used, hours;
		int fails, had;
		long again;
		boolean asked;
		/** Only of this session: nobody knows what happened while the game was closed. */
		transient int last = -1;
		transient long at;
	}
	private static final class Saved { int version = 1; Map<String, Line> items = new TreeMap<>(); }
	private final Map<String, Line> all = new TreeMap<>();

	/** file: null or not there begins anew. */
	public static Minimums load(Path file) {
		Minimums m = new Minimums();
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s != null && s.items != null) s.items.forEach((k, v) -> {
			if (v == null) return;
			if (!(v.used >= 0) || !(v.hours >= 0) || Double.isInfinite(v.used) || Double.isInfinite(v.hours)) v.used = v.hours = 0;
			v.fails = Math.max(0, v.fails);
			m.all.put(k, v);
		});
		return m;
	}
	public synchronized void save(Path file) throws IOException {
		Saved s = new Saved();
		s.items.putAll(all);
		Disk.write(file, Disk.GSON.toJson(s));
	}

	private Line line(String item) { return all.computeIfAbsent(item, k -> new Line()); }
	/** So many are owned now. What is gone since the last look was used; what came in between hides a part of that, so look often. */
	public synchronized void saw(String item, int there, long now) {
		Line l = line(item);
		if (l.last >= 0 && now > l.at) {
			double h = (now - l.at) / 3_600_000.0, f = Math.exp(-h / FADE);
			l.used = l.used * f + Math.max(0, l.last - there);
			l.hours = l.hours * f + h;
		}
		if (l.last >= 0 && now <= l.at) return;
		l.last = there;
		l.at = now;
	}
	/** How many are used in an hour. The first hour counts as a whole one: a single craft is no habit. */
	public synchronized double perHour(String item) {
		Line l = all.get(item);
		return l == null ? 0 : l.used / Math.max(1, l.hours);
	}
	/** Below this it is time to get more: what should always be there, and what is used until it comes. */
	int point(String item, Want w, Lead lead) {
		double s = lead.seconds(item);
		if (!(s > 0)) s = LEAD;
		double until = perHour(item) * Math.min(s, LONGEST) / 3600 * SAFE;
		return (int) Math.min(w.most, w.least + Math.ceil(until));
	}
	/** What to get now, the most pressing first. */
	public synchronized List<Get> due(Map<String, Want> wants, Map<String, Stock> stock, Lead lead, long now) {
		List<Get> out = new ArrayList<>();
		wants.forEach((item, w) -> {
			Line l = line(item);
			Stock s = stock.getOrDefault(item, new Stock(0, 0, 0));
			if (l.asked || now < l.again && l.again - now <= MOST) return;
			if (s.held > s.there) return; // the work that needs it is short of it itself and gets its own first
			int have = s.free(), point = point(item, w, lead);
			if (have >= point) return;
			double rate = perHour(item);
			int upTo = (int) Math.min(Math.max(point, w.most), point + Math.max(w.least, Math.ceil(rate * COVER))); // more than one at a time, or it would go for every single piece
			out.add(new Get(item, have, upTo, have < w.least, rate > 0 ? have / rate : Double.POSITIVE_INFINITY));
		});
		out.sort(Comparator.comparing((Get g) -> !g.urgent).thenComparingDouble(Get::hours).thenComparingDouble(g -> (double) g.have / g.upTo));
		return out;
	}
	/** A job for it is in the queue. there: owned at this moment. */
	public synchronized void asked(String item, int there) {
		Line l = line(item);
		l.asked = true;
		l.had = there;
	}
	public synchronized Set<String> asked() {
		Set<String> s = new TreeSet<>();
		all.forEach((k, l) -> { if (l.asked) s.add(k); });
		return s;
	}
	/** The job is over. Returns whether it brought any. */
	public synchronized boolean over(String item, int there, long now) {
		Line l = line(item);
		boolean came = there > l.had;
		l.asked = false;
		l.fails = came ? 0 : l.fails + 1;
		l.again = now + (came ? SOON : Math.min(MOST, FAILED << Math.min(5, l.fails - 1)));
		return came;
	}
	/** The job is not in the queue any more, and it did not end: the player does not want it now. */
	public synchronized void takenOff(long now) {
		for (Line l : all.values()) {
			if (!l.asked) continue;
			l.asked = false;
			l.again = now + TAKEN_OFF;
		}
	}
}
