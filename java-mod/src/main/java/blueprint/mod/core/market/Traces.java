package blueprint.mod.core.market;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * What the saved market pages tell about buying: how far the open orders were filled between two looks, and which listings went. An order that was filled is a sale for sure; a listing that went counts only in part,
 * for it can have been taken down, and not at all when it may have run out, was put up again at another price, or was bought by the player himself.
 */
public final class Traces {
	/** n pieces went at each for one, some time between from and to. sure: how much of it counts, 0 to 1. order: given to an open order, not bought from a listing. */
	public record Sale(String item, boolean order, double each, int n, double sure, long from, long to) {}
	/** In this stretch a sale of the thing would have been seen. */
	public record Watch(String item, boolean order, long from, long to) {}
	public final List<Sale> sales = new ArrayList<>();
	public final List<Watch> watched = new ArrayList<>();
	/** The longest time that was left on a listing, in hours; NaN when no page says it. */
	public double stands = Double.NaN;
	/** The first and the last look at any page. */
	public long from = Long.MAX_VALUE, to;

	/** A listing that went was sold this likely. */
	static final double GONE = .5;
	/** No auction house takes a listing back sooner than this; over a longer stretch nothing is concluded from what went. */
	static final long SHORTEST = 12 * 3_600_000L;
	/** Pages looked at one after the other belong together. */
	private static final long GAP = 120_000;
	/** Pages about the player's own things, or about the past. */
	private static final Pattern OTHER = Pattern.compile("(?i)\\b(?:your|my|own|expired|sold|history|past)\\b");

	private static final class Stand {
		String key, item, who, base;
		double each;
		int n;
		/** born: it cannot be older than this; 0 when nobody knows. ends: runs out at this time at the earliest; 0 when it is not told. */
		long first, last, gone, born, ends;
	}
	private static final class Sweep {
		final String base;
		final boolean orders;
		final long start;
		long end;
		final SortedMap<Integer, JsonObject> pages = new TreeMap<>();
		Sweep(String base, boolean orders, long start) { this.base = base; this.orders = orders; this.start = this.end = start; }
		boolean whole() {
			JsonObject first = pages.values().iterator().next();
			int n = first.has("pages") ? first.get("pages").getAsInt() : 0;
			if (n <= 0) return false;
			for (int i = 1; i <= n; i++) if (!pages.containsKey(i)) return false;
			return true;
		}
	}
	/** The last look at orders that cannot be told apart. */
	private record Filled(long at, int alike, double done) {}

	private static String text(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
	private static double each(JsonObject o) {
		double p = o.get("price").getAsDouble();
		return o.has("each") && o.get("each").getAsBoolean() ? p : p / Math.max(1, o.get("count").getAsInt());
	}
	private Map<JsonObject, String> keys = Map.of();
	/** Worn, enchanted, filled and custom things are other things and stay out, as everywhere in the decisions. The key of a plain one is its id. */
	private boolean plain(JsonObject o) { return o.has("price") && o.has("count") && !text(o, "item").isEmpty() && text(o, "item").equals(keys.get(o)); }

	/** scans: the saved pages, the oldest first. me: the player's name. book: his own purchases are no demand of others. */
	public static Traces of(List<JsonObject> scans, String server, String me, List<Ledger.Entry> book) {
		Traces r = new Traces();
		r.keys = Variant.keys(scans, server);
		List<Sweep> sweeps = new ArrayList<>();
		Map<String, Sweep> now = new HashMap<>();
		for (JsonObject c : scans) {
			if (!text(c, "server").equals(server) || !c.has("t") || !c.has("items")) continue;
			long t = c.get("t").getAsLong();
			r.from = Math.min(r.from, t);
			r.to = Math.max(r.to, t);
			String title = text(c, "title");
			if (OTHER.matcher(title).find()) continue;
			int page = c.has("page") ? c.get("page").getAsInt() : 1;
			String base = text(c, "kind") + "|" + title.replaceAll("\\d+", "#");
			Sweep w = now.get(base);
			if (w == null || t - w.end > GAP || w.pages.containsKey(page)) {
				w = new Sweep(base, text(c, "kind").equals("orders"), t);
				now.put(base, w);
				sweeps.add(w);
			}
			w.end = t;
			w.pages.put(page, c);
		}
		r.orders(sweeps, me);
		r.auctions(sweeps, me, book);
		r.keys = Map.of(); // the pages are not kept
		return r;
	}

	private void orders(List<Sweep> sweeps, String me) {
		Map<String, Filled> before = new HashMap<>();
		for (Sweep w : sweeps) if (w.orders) {
			Map<String, Filled> here = new HashMap<>();
			Map<String, JsonObject> one = new HashMap<>();
			w.pages.forEach((page, c) -> {
				for (JsonElement e : c.getAsJsonArray("items")) {
					JsonObject o = e.getAsJsonObject();
					if (!plain(o) || !o.has("wanted") || !o.has("done")) continue;
					String who = text(o, "who");
					if (!who.isEmpty() && who.equalsIgnoreCase(me)) continue;
					// without a name only the same place on the same page can be the same order
					String key = text(o, "item") + "|" + (who.isEmpty() ? w.base + " " + page + "/" + text(o, "slot") : who) + "|" + o.get("price") + "|" + o.get("wanted");
					double done = Math.min(o.get("done").getAsDouble(), o.get("wanted").getAsDouble());
					here.merge(key, new Filled(c.get("t").getAsLong(), 1, done), (a, b) -> new Filled(Math.min(a.at, b.at), a.alike + b.alike, a.done + b.done));
					one.put(key, o);
				}
			});
			here.forEach((key, f) -> {
				Filled was = before.put(key, f);
				if (was == null || was.alike != f.alike || f.done < was.done || f.at <= was.at) return;
				JsonObject o = one.get(key);
				String item = text(o, "item");
				watched.add(new Watch(item, true, was.at, f.at));
				int n = (int) Math.min(Integer.MAX_VALUE, f.done - was.done);
				if (n > 0) sales.add(new Sale(item, true, o.get("price").getAsDouble(), n, 1, was.at, f.at));
			});
		}
	}

	private void auctions(List<Sweep> sweeps, String me, List<Ledger.Entry> book) {
		Map<String, Map<String, Stand>> open = new HashMap<>();
		Map<String, List<Stand>> all = new HashMap<>();
		Map<String, Long> looked = new HashMap<>();
		Map<Ledger.Entry, Integer> bought = new IdentityHashMap<>();
		List<Ledger.Entry> buys = book.stream().filter(e -> e.kind() == Ledger.Kind.BUY && e.n() > 0 && e.item() != null).toList();
		buys.forEach(e -> bought.put(e, e.n()));
		Set<Stand> counted = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Sweep w : sweeps) if (!w.orders) {
			Map<String, Stand> list = open.computeIfAbsent(w.base, k -> new LinkedHashMap<>());
			Long prev = looked.get(w.base);
			Set<String> here = new HashSet<>();
			for (JsonObject c : w.pages.values()) {
				Map<String, Integer> twin = new HashMap<>();
				for (JsonElement e : c.getAsJsonArray("items")) {
					JsonObject o = e.getAsJsonObject();
					if (!plain(o) || !(each(o) > 0)) continue;
					long t = c.get("t").getAsLong();
					String key = text(o, "item") + "|" + text(o, "who") + "|" + o.get("price") + "|" + o.get("count");
					key += "#" + twin.merge(key, 1, Integer::sum);
					here.add(key);
					Stand s = list.get(key);
					if (s == null) {
						s = new Stand();
						s.key = key;
						s.item = text(o, "item");
						s.who = text(o, "who");
						s.base = w.base;
						s.each = each(o);
						s.n = o.get("count").getAsInt();
						s.first = t;
						s.born = prev == null ? 0 : prev;
						list.put(key, s);
						all.computeIfAbsent(key, k -> new ArrayList<>()).add(s);
					}
					s.last = t;
					if (o.has("left")) {
						long left = o.get("left").getAsLong();
						// "2d" can be a little more than one day
						long step = left % 86_400 == 0 ? 86_400 : left % 3_600 == 0 ? 3_600 : left % 60 == 0 ? 60 : 1;
						s.ends = t + (left - step) * 1000;
						if (left > 0) stands = Double.isNaN(stands) ? left / 3600.0 : Math.max(stands, left / 3600.0);
					}
				}
			}
			// only a look through every page shows what is gone
			if (!w.whole()) continue;
			Map<String, List<Double>> prices = new HashMap<>();
			Map<String, Long> since = new HashMap<>();
			Set<String> again = new HashSet<>(), unclear = new HashSet<>(), sold = new HashSet<>();
			for (Stand s : list.values()) {
				prices.computeIfAbsent(s.item, k -> new ArrayList<>()).add(s.each);
				if (s.first < w.start) since.merge(s.item, prev == null ? s.first : Math.max(s.first, prev), Math::min);
				else if (!s.who.isEmpty()) again.add(s.item + "|" + s.who + "|" + s.n);
			}
			for (var i = list.values().iterator(); i.hasNext(); ) {
				Stand s = i.next();
				if (here.contains(s.key)) continue;
				i.remove();
				s.gone = w.start;
				if (!s.who.isEmpty() && s.who.equalsIgnoreCase(me)) continue; // his own sales stand in the book
				if (!s.who.isEmpty() && again.contains(s.item + "|" + s.who + "|" + s.n)) continue;
				boolean stood = s.ends > 0 ? s.ends > s.gone : s.born > 0 && s.gone - s.born < SHORTEST;
				if (!stood || s.gone - s.last > SHORTEST) { unclear.add(s.item); continue; }
				if (elsewhere(all.get(s.key), s, counted) || own(buys, bought, s)) continue;
				counted.add(s);
				sold.add(s.item);
				List<Double> p = prices.get(s.item);
				Collections.sort(p);
				double usual = p.get(p.size() / 2), dear = Math.min(1, usual / s.each); // the dearer, the likelier it was only taken down
				sales.add(new Sale(s.item, false, s.each, s.n, GONE * dear * dear, s.last, s.gone));
			}
			// where things went and nobody can say how, the stretch does not say that nothing was sold either
			since.forEach((item, at) -> { if (w.start > at && w.start - at <= SHORTEST && (sold.contains(item) || !unclear.contains(item))) watched.add(new Watch(item, false, at, w.start)); });
			looked.put(w.base, w.start); // what is new next time can have come right after its page was read
		}
	}
	/** The same listing on another list: it still stands there, or it was counted there already. */
	private static boolean elsewhere(List<Stand> same, Stand s, Set<Stand> counted) {
		for (Stand o : same) {
			if (o.base.equals(s.base)) continue;
			if (o.first < s.gone && o.last >= s.gone) return true;
			if (counted.contains(o) && o.first < s.gone && o.gone > s.first) return true;
		}
		return false;
	}
	private static boolean own(List<Ledger.Entry> buys, Map<Ledger.Entry, Integer> left, Stand s) {
		for (Ledger.Entry e : buys) {
			if (!e.item().equals(s.item) || e.at() < s.last || e.at() > s.gone || left.get(e) < s.n) continue;
			left.merge(e, -s.n, Integer::sum);
			return true;
		}
		return false;
	}
}
