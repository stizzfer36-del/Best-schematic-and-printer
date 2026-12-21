package blueprint.mod.core.market;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.*;

/**
 * The orders that are out in one world: paid in advance, filled by others some time later. An order is written down before the click that pays for it, so that one that was cut off by a crash or a stop still counts as made and is not made again.
 * Used by the job thread and by the game thread.
 */
public final class OrderBook {
	public enum State {
		/** Clicked, but nobody saw that it stands: counts as standing, and the player is told to look. */ SENT,
		/** It stands in the book of the server. */ STANDS,
		/** All of it came. */ DONE,
		/** Taken back. */ GONE
	}
	/** Names stay, they are in the file. build: what it is for, "" for nothing special. paid: for all of it. until: from then on it is late and does not count as on its way any more. looks, lookedAt: how often it was tried to fetch it, and when last. */
	public static final class Order {
		public String item = "", build = "";
		public State state = State.SENT;
		public int n, got, looks;
		public double each, paid;
		public long at, until, lookedAt, doneAt;
		/** The server said that it is filled. */
		public boolean ready;
		public int left() { return Math.max(0, n - got); }
		public boolean open() { return (state == State.SENT || state == State.STANDS) && left() > 0; }
		public boolean late(long now) { return now > until; }
	}
	/** What became of the orders for one thing. hours: the middle time until all of it was there, NaN when that never was. */
	public record Record(int filled, int failed, double hours) {}
	private static final class Saved { List<Order> orders = new ArrayList<>(); }

	/** An order without a date of its own is late after this. */
	public static final long PATIENT = 3 * 24 * 3_600_000L;
	/** The clicks on an order take seconds; one that is unsure for longer is worth a word. */
	static final long UNSURE = 10 * 60_000L;
	private static final int KEPT = 400;

	private final Path file;
	private final List<Order> all = new ArrayList<>();
	private OrderBook(Path file) { this.file = file; }

	/** file may be null or not there yet: then it is empty. */
	public static OrderBook load(Path file) {
		OrderBook b = new OrderBook(file);
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.orders == null) return b;
		for (Order o : s.orders) {
			if (o == null || o.item == null || o.item.isEmpty() || o.n <= 0) continue;
			if (o.build == null) o.build = "";
			if (o.state == null) o.state = State.SENT;
			if (o.until <= 0) o.until = o.at + PATIENT;
			b.all.add(o);
		}
		return b;
	}
	public synchronized void save(Path to) throws IOException {
		if (to == null) return;
		for (int i = 0; i < all.size() && all.size() > KEPT; ) if (all.get(i).open()) i++; else all.remove(i);
		Saved s = new Saved();
		s.orders = all;
		Disk.write(to, Disk.GSON.toJson(s));
	}
	/** At once: money goes next. */
	private void keep() throws IOException { save(file); }

	// ---- the life of one ----
	/** Written down before it is paid. When this throws, nothing may be clicked. */
	public synchronized Order send(String build, String item, int n, double each, double paid, long now, long until) throws IOException {
		Order o = new Order();
		o.build = build == null ? "" : build;
		o.item = item;
		o.n = n;
		o.each = each;
		o.paid = paid;
		o.at = now;
		o.until = until > now ? until : now + PATIENT;
		all.add(o);
		try { keep(); } catch (IOException e) { all.remove(o); throw e; }
		return o;
	}
	/** It was seen to stand. */
	public synchronized void stands(Order o) throws IOException { if (o != null && o.state == State.SENT) { o.state = State.STANDS; keep(); } }
	/** It surely never was made: nothing was clicked, or nothing was paid. */
	public synchronized void drop(Order o) throws IOException { if (o != null && all.remove(o)) keep(); }
	/** The balance told later how one ended that nobody saw end. at: when it was clicked. made: it was paid, so it stands, also when it was taken for refused. True when that changed what is out: it was put back in, or taken out. */
	public synchronized boolean settle(String build, String item, int n, double each, long at, boolean made) throws IOException {
		Order o = null;
		for (Order x : all) if (x.build.equals(build) && x.item.equals(item) && x.n == n && x.each == each && Math.abs(x.at - at) < 10_000) o = x;
		if (o == null) {
			if (!made) return false;
			o = send(build, item, n, each, n * each, at, 0);
			o.state = State.STANDS;
		} else if (o.state != State.SENT || o.got > 0) return false;
		else if (made) { stands(o); return false; }
		else all.remove(o);
		keep();
		return true;
	}
	/** From a file of an older version: this many are on their way, more is not known. */
	public synchronized void adopt(String build, String item, int n, long now) throws IOException {
		int more = n - open(build).getOrDefault(item, 0);
		if (more > 0) send(build, item, more, 0, 0, now, now + PATIENT).state = State.STANDS;
		keep();
	}

	// ---- what is out ----
	/** All that is still to come for this build, by item: also what is late, for it can be fetched if it comes after all. */
	public synchronized Map<String, Integer> open(String build) { return sum(build, Long.MIN_VALUE); }
	/** What can be counted on for this build. */
	public synchronized Map<String, Integer> coming(String build, long now) { return sum(build, now); }
	private Map<String, Integer> sum(String build, long now) {
		Map<String, Integer> m = new TreeMap<>();
		for (Order o : all) if (o.open() && o.build.equals(build) && !o.late(now)) m.merge(o.item, o.left(), Integer::sum);
		return m;
	}
	/** Null when so many more may be ordered. missing: how many the build still lacks, without what is on its way. A second order for the same thing only as far as that. */
	public synchronized String twice(String build, String item, int more, int missing, long now) {
		int way = coming(build, now).getOrDefault(item, 0);
		return way == 0 || (long) way + more <= missing ? null : way + " of it are ordered and on their way already, " + Math.max(0, missing - way) + " more are needed";
	}
	/** Money that is in orders which did not come yet and are still counted on. */
	public synchronized double tied(String build, long now) {
		double v = 0;
		for (Order o : all) if (o.open() && o.build.equals(build) && !o.late(now)) v += o.paid * o.left() / o.n;
		return v;
	}
	/** Nothing but orders is left to wait for: none of them is waited for longer than this. */
	public synchronized void hurry(String build, long until) { for (Order o : all) if (o.open() && o.build.equals(build)) o.until = Math.min(o.until, until); }

	// ---- fetching ----
	/** Something could have come since the last look. gap: at least so long between two looks; late ones are looked for more and more rarely. */
	public synchronized boolean due(String build, long now, long gap) {
		for (Order o : all) if (o.open() && o.build.equals(build) && (o.ready || now - Math.max(o.at, o.lookedAt) >= (o.late(now) ? gap * Math.clamp(o.looks, 1, 50) : gap))) return true;
		return false;
	}
	/** It was tried to fetch what this build waits for; came: what was in it. */
	public synchronized void fetched(String build, Map<String, Integer> came, long now) throws IOException {
		for (Order o : all) if (o.open() && o.build.equals(build)) { o.looks++; o.lookedAt = now; o.ready = false; }
		// the server does not say which order it was: the oldest of this build first, then those of others
		for (var e : came.entrySet()) {
			int n = e.getValue();
			for (boolean mine : new boolean[]{true, false}) for (Order o : all) {
				if (n <= 0 || !o.open() || !o.item.equals(e.getKey()) || o.build.equals(build) != mine) continue;
				int k = Math.min(n, o.left());
				o.got += k;
				n -= k;
				o.state = State.STANDS;
				if (o.left() == 0) { o.state = State.DONE; o.doneAt = now; }
			}
		}
		keep();
	}

	// ---- taken back ----
	/** The player took them back himself, or gave them up. How many orders that were. */
	public synchronized int forget(String build, String item, long now) throws IOException {
		int n = 0;
		for (Order o : all) if (o.open() && (build == null || o.build.equals(build)) && (item == null || o.item.equals(item))) { over(o, now); n++; }
		if (n > 0) keep();
		return n;
	}
	private static void over(Order o, long now) { o.state = State.GONE; o.doneAt = now; }
	private static final Pattern MINE = Pattern.compile("\\byour\\b.*\\b(?:order|request)s?\\b"), OVER = Pattern.compile("\\b(?:cancell?ed|refunded|expired|taken back)\\b"), FULL = Pattern.compile("\\b(?:filled|fulfilled|completed?|delivered|ready)\\b"), NOT = Pattern.compile("^\\s*<|\\b(?:not|cannot|can't|if|partially|partly)\\b|\\?"), NUMBER = Pattern.compile("(?<![\\d.,$])\\d[\\d,]*(?![\\d.,]*\\d|[kmbt])");
	/** A line of the server about an own order: it is over, or it can be fetched. Null when it says nothing of that, or it is not clear which one it means. name: how a thing is called on the screen. */
	public synchronized Order told(String line, UnaryOperator<String> name, long now) throws IOException {
		String s = line.toLowerCase(Locale.ROOT);
		if (!MINE.matcher(s).find() || NOT.matcher(s).find()) return null;
		boolean over = OVER.matcher(s).find(), full = FULL.matcher(s).find();
		if (over == full) return null;
		List<Order> l = new ArrayList<>();
		for (Order o : all) {
			if (!o.open()) continue;
			String called = name.apply(o.item).toLowerCase(Locale.ROOT);
			if (!called.isBlank() && Pattern.compile("(?<![\\p{L}0-9_])" + Pattern.quote(called) + "s?(?![\\p{L}0-9_])").matcher(s).find()) l.add(o);
		}
		if (l.isEmpty()) return null;
		int longest = l.stream().mapToInt(o -> name.apply(o.item).length()).max().orElse(0); // "iron ingot" is not "iron"
		l.removeIf(o -> name.apply(o.item).length() < longest);
		if (l.size() > 1) {
			Set<Integer> said = new HashSet<>();
			Matcher m = NUMBER.matcher(s);
			while (m.find()) try { said.add(Integer.parseInt(m.group().replace(",", ""))); } catch (NumberFormatException e) { /* no amount */ }
			l.removeIf(o -> !said.contains(o.n));
		}
		if (l.size() != 1) return null;
		Order o = l.getFirst();
		if (over) over(o, now); else o.ready = true;
		keep();
		return o;
	}

	// ---- what the player should know, and what was learned ----
	/** Orders he should look after: it is not sure that they stand, or they did not come in time and should be fetched by hand or taken back. */
	public synchronized List<Order> flagged(String build, long now) { return all.stream().filter(o -> o.open() && (build == null || o.build.equals(build)) && (o.late(now) || o.state == State.SENT && now - o.at > UNSURE)).toList(); }
	/** The same in words. called: its name. */
	public static String say(Order o, String called, long now) {
		long h = Math.max(0, now - o.at) / 3_600_000;
		String since = h < 1 ? "less than an hour ago" : h < 48 ? h + " hours ago" : h / 24 + " days ago";
		return o.n + " " + called + " ordered " + since + ", " + o.got + " came: " + (o.state == State.SENT ? "I did not see whether this order stands, look into your orders" : "it is late and not waited for any more, take it back or fetch it when it is filled");
	}
	public synchronized List<Order> standing() { return all.stream().filter(Order::open).toList(); }
	/** How orders for this went here so far. */
	public synchronized Record record(String item, long now) {
		List<Double> h = new ArrayList<>();
		int failed = 0;
		for (Order o : all) {
			if (!o.item.equals(item)) continue;
			if (o.state == State.DONE && o.doneAt > o.at) h.add((o.doneAt - o.at) / 3_600_000.0);
			else if (o.state == State.GONE || o.open() && o.late(now)) failed++;
		}
		Collections.sort(h);
		return new Record(h.size(), failed, h.isEmpty() ? Double.NaN : h.get(h.size() / 2));
	}
}
