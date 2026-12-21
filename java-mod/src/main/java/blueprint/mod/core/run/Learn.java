package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/**
 * Where there are two ways to do the same harmless thing: which of them gets more verified work done here?
 * The present way is used nearly always and another one now and then. It takes over only after enough runs under the same circumstances with a clear lead, and goes back when it does not hold what it promised.
 * What counts is verified pieces a second. A run that failed counts as nothing done in all its time.
 */
public final class Learn {
	/** Runs of a way before it is judged, and how much a new run counts at least: older ones fade. */
	static final int ENOUGH = 6;
	static final double NEW = .1;
	/** How often another way is tried: while little is known of it, and later or when it looks bad. */
	static final double TRY = 1 / 6.0, SELDOM = 1 / 25.0;
	/** The lead it takes: this much faster, and this many times what chance would explain. */
	static final double LEAD = 1.1, SURE = 3;
	/** So many circumstances are kept, the ones used last. */
	static final int KEEP = 400;

	/** rate: pieces a second. spread: how much the runs differ (squared). fell: how often it took over and did not hold it. */
	public static final class Way { public int runs, fell; public double rate, spread, worked; }
	/** open: the ways there are at the moment. best: the way that took over, null for the present one. bar: what it had to beat; since, lately: its runs from then on. */
	static final class Book { String best; double bar, lately; int since; long used; Map<String, Way> ways = new TreeMap<>(); transient List<String> open; }
	private static final class Saved { int version = 1; long clock; Map<String, Book> choices = new TreeMap<>(); }

	private final Map<String, Book> all = new TreeMap<>();
	private final Set<String> harmless = new HashSet<>();
	private final Random chance;
	private long clock;
	private boolean dirty;
	/** Is told in plain words when a way takes over or goes back. */
	public Consumer<String> news = s -> { };

	public Learn(Random chance) { this.chance = chance; }
	/** file: null, or not there yet: nothing is known. */
	public static Learn load(Path file) {
		Learn l = new Learn(new Random());
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.choices == null) return l;
		l.clock = s.clock;
		s.choices.forEach((k, b) -> {
			if (k == null || b == null) return;
			if (b.ways == null) b.ways = new TreeMap<>();
			b.ways.values().removeIf(w -> w == null || w.runs < 0 || !Double.isFinite(w.rate) || !Double.isFinite(w.spread) || !Double.isFinite(w.worked));
			l.all.put(k, b);
		});
		return l;
	}
	public synchronized void save(Path file) throws IOException {
		if (!dirty) return;
		if (all.size() > KEEP) {
			List<Map.Entry<String, Book>> old = new ArrayList<>(all.entrySet());
			old.sort(Comparator.comparingLong(e -> e.getValue().used));
			for (var e : old.subList(0, all.size() - KEEP)) all.remove(e.getKey());
		}
		Saved s = new Saved();
		s.clock = clock;
		s.choices.putAll(all);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
	/** Only for these another way is ever tried: whatever comes of it, nothing is lost but a little time. */
	public synchronized Learn harmless(String... choices) { harmless.addAll(List.of(choices)); return this; }

	private Book book(String choice, String about) {
		Book b = all.computeIfAbsent(choice + "|" + about, k -> new Book());
		b.used = ++clock;
		return b;
	}
	private static String standing(Book b, List<String> ways) {
		b.open = ways;
		if (b.best != null && !ways.contains(b.best)) b.best = null; // that way is not to be had any more
		return b.best == null ? ways.getFirst() : b.best;
	}
	/** The way in use, without trying anything. */
	public synchronized String now(String choice, String about, List<String> ways) { return harmless.contains(choice) ? standing(book(choice, about), ways) : ways.getFirst(); }
	/** The way to take this time. The first of the ways is the present one. */
	public synchronized String pick(String choice, String about, List<String> ways) {
		if (!harmless.contains(choice)) return ways.getFirst();
		Book b = book(choice, about);
		String best = standing(b, ways), other = null;
		Way now = b.ways.get(best);
		if (now == null || now.runs < ENOUGH) return best; // first it has to be known what there is to beat
		for (String w : ways) if (!w.equals(best) && (other == null || runs(b, w) < runs(b, other))) other = w;
		if (other == null) return best;
		Way o = b.ways.get(other);
		boolean open = o == null || o.runs < need(o) && !(o.runs >= 3 && (o.worked < .5 || o.rate < .6 * now.rate));
		return chance.nextDouble() < (open ? TRY : SELDOM) ? other : best;
	}
	private static int runs(Book b, String way) { Way w = b.ways.get(way); return w == null ? 0 : w.runs; }
	private static int need(Way w) { return ENOUGH * (1 + Math.min(4, w.fell)); }

	/** What came of it. pieces: only what was verified. seconds: all the time it took. */
	public synchronized void result(String choice, String about, String way, boolean ok, double pieces, double seconds) {
		if (way == null || !(seconds > 0) || !(pieces >= 0) || Double.isInfinite(seconds) || Double.isInfinite(pieces)) return;
		Book b = book(choice, about);
		Way w = b.ways.computeIfAbsent(way, k -> new Way());
		double rate = ok ? pieces / seconds : 0, part = Math.max(NEW, 1.0 / ++w.runs), d = rate - w.rate;
		w.rate += part * d;
		w.spread = (1 - part) * (w.spread + part * d * d);
		w.worked += part * ((ok ? 1 : 0) - w.worked);
		dirty = true;
		if (way.equals(b.best)) {
			b.lately += Math.max(.25, 1.0 / ++b.since) * (rate - b.lately);
			if (b.since >= 4 && b.lately < .95 * b.bar && b.bar - b.lately > 1.5 * Math.sqrt(noise(w))) { // it does worse than what it replaced
				news.accept(String.format(Locale.ROOT, "%s, %s: back from \"%s\", %.2f a second and not the %.2f of before", choice, about, way, b.lately, b.bar));
				Way anew = new Way();
				anew.fell = w.fell + 1;
				b.ways.put(way, anew);
				b.best = null;
				return;
			}
		}
		if (b.open != null) promote(b, choice, about, b.open);
	}
	/** Does another of these ways have a clear lead over the one in use? Then it takes over. */
	private void promote(Book b, String choice, String about, List<String> ways) {
		String best = standing(b, ways);
		Way now = b.ways.get(best);
		if (now == null) return;
		for (String s : ways) {
			Way w = b.ways.get(s);
			if (s.equals(best) || w == null || !leads(w, now)) continue;
			news.accept(String.format(Locale.ROOT, "%s, %s: \"%s\" instead of \"%s\", %.2f a second instead of %.2f after %d and %d runs", choice, about, s, best, w.rate, now.rate, w.runs, now.runs));
			b.best = s.equals(ways.getFirst()) ? null : s;
			b.bar = now.rate;
			b.lately = 0;
			b.since = 0;
			return;
		}
	}
	private static boolean leads(Way a, Way b) {
		if (a.runs < need(a) || b.runs < ENOUGH || a.rate <= LEAD * b.rate || a.worked < b.worked - .05) return false;
		return a.rate - b.rate > SURE * Math.sqrt(noise(a) + noise(b));
	}
	/** How far the mean may be off, squared. Faded runs count as about 19. */
	private static double noise(Way w) { return w.spread / (Math.min(w.runs, 2 / NEW - 1) - 1); }

	/** One piece of work with several choices in it. At most one of them is tried differently, so that what comes of it can only be due to that one. */
	public Round round(String about) { return new Round(about); }
	public final class Round {
		private final String about;
		private final Map<String, String> taken = new LinkedHashMap<>();
		private String tried;
		private Round(String about) { this.about = about; }
		/** The same answer for the whole piece of work. */
		public synchronized String pick(String choice, List<String> ways) {
			String had = taken.get(choice);
			if (had != null) return had;
			String now = now(choice, about, ways), w = tried == null ? Learn.this.pick(choice, about, ways) : now;
			if (!w.equals(now)) tried = choice;
			taken.put(choice, w);
			return w;
		}
		/** What is tried in it, or null. */
		public synchronized String trying() { return tried == null ? null : tried + ": " + taken.get(tried); }
		public synchronized void end(boolean ok, double pieces, double seconds) {
			for (var e : taken.entrySet()) if (tried == null || tried.equals(e.getKey())) result(e.getKey(), about, e.getValue(), ok, pieces, seconds);
			taken.clear();
			tried = null;
		}
	}
	/** Sizes that may be compared with each other. */
	public static String size(double n) { return n <= 4 ? "few" : n <= 16 ? "some" : n <= 64 ? "many" : n <= 256 ? "lots" : "huge"; }
}
