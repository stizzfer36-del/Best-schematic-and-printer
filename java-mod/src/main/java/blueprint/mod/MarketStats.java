package blueprint.mod;

import blueprint.mod.core.market.*;
import com.google.gson.*;
import java.util.*;
import java.util.stream.*;

/** Numbers from the saved pages. Says only what the pages show: a listing that is gone may have been sold, cancelled or taken down. */
public final class MarketStats {
	static final long GAP = 120_000;
	static final class Listing { String item, label, who; double unit; int count; long first, last, gone, ends; boolean fresh; /** Worn, filled or dyed: not the plain thing. */ boolean odd; }
	static final class Row { String item, label; double low, median, before, order; int listings, fresh, gone, expired; double hours = Double.NaN; List<Double> units = new ArrayList<>(); final List<Lot> lots = new ArrayList<>(); final List<Listing> stand = new ArrayList<>(); List<Past.Bid> bids = List.of(); boolean whole; long seen;
		double jump() { return before > 0 && median > 0 ? median / before - 1 : 0; } double margin() { return order > 0 && low > 0 ? order - low : Double.NaN; }
		/** What buying here and giving it to the open orders would leave for each piece, after fees, with whole lots and only as many as the orders still take. NaN when one side is missing, 0 when nothing is to be earned. */
		double net(Fees f) { return lots.isEmpty() || bids.isEmpty() ? Double.NaN : Margin.best(new Quote(item, lots, seen, 1, whole, true, true), bids, f, Double.MAX_VALUE, 2304).each(); }
		private final List<Past.Bid> odd = new ArrayList<>();
		/** Only the plain ones, and none that this player put up. */
		Quote quote(String me) { return new Quote(item, stand.stream().filter(l -> !l.odd && (me.isEmpty() || !me.equalsIgnoreCase(l.who))).map(l -> new Lot(l.count, l.unit * l.count)).toList(), seen, 1, whole, true, true); }
		/** The same as past(), without orders for worn, filled or dyed ones. */
		Past plain() { List<Past.Bid> l = new ArrayList<>(bids); odd.forEach(l::remove); return past(l); }
		Past past() { return past(bids); }
		private Past past(List<Past.Bid> bids) { return new Past(item, low, median, before, listings, gone, hours, bids, whole, seen, stand.stream().filter(l -> l.last >= seen - Past.RECENT && (l.ends == 0 || l.ends > seen)).map(l -> new Lot(l.count, l.unit * l.count)).toList()); } }
	final Map<String, Listing> open = new LinkedHashMap<>(); final List<Listing> closed = new ArrayList<>(); final SortedMap<String, Row> rows = new TreeMap<>(); int scans; long until;

	private record Sweep(String base, long start, long[] end, Map<Integer, JsonObject> pages) { boolean whole() { int n = pages.values().iterator().next().has("pages") ? pages.values().iterator().next().get("pages").getAsInt() : 0; return n > 0 && IntStream.rangeClosed(1, n).allMatch(pages::containsKey); } }
	private static String s(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
	private static String item(JsonObject o) { return s(o, "item") + (s(o, "extra").isEmpty() ? "" : " [" + s(o, "extra") + "]"); }
	/** The key of every offer on this server's pages: a custom, worn or enchanted one is a thing of its own. Offers from before variants were written down keep the key they had. */
	private static Map<JsonObject, String> keys(List<JsonObject> scans, String server) {
		Map<JsonObject, Variant.Row> rows = new IdentityHashMap<>(); Map<JsonObject, String> kinds = new IdentityHashMap<>(); Map<String, Variant.House> houses = new HashMap<>();
		for (JsonObject c : scans) {
			if (!s(c, "server").equals(server)) continue;
			List<JsonObject> page = new ArrayList<>(); List<List<String>> lore = new ArrayList<>();
			for (JsonElement e : c.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject(); List<String> l = new ArrayList<>();
				if (o.has("lore")) o.getAsJsonArray("lore").forEach(x -> l.add(x.getAsString()));
				page.add(o); lore.add(l);
			}
			boolean[] notes = Variant.notes(lore); Variant.House h = houses.computeIfAbsent(s(c, "kind"), k -> new Variant.House());
			for (int i = 0; i < page.size(); i++) {
				JsonObject o = page.get(i); boolean told = o.has("variant") && o.has("own");
				Variant.Row r = new Variant.Row(s(o, "item"), told ? s(o, "variant") : item(o), told ? s(o, "own") : null, s(o, "name"), o.has("data") ? s(o, "data") : null, notes[i]);
				h.see(r); rows.put(o, r); kinds.put(o, s(c, "kind"));
			}
		}
		Map<JsonObject, String> m = new IdentityHashMap<>(); rows.forEach((o, r) -> m.put(o, houses.get(kinds.get(o)).key(r))); return m;
	}
	static double unit(JsonObject o) { double p = o.get("price").getAsDouble(); return o.get("each").getAsBoolean() ? p : p / Math.max(1, o.get("count").getAsInt()); }
	private static double median(List<Double> l) { if (l.isEmpty()) return 0; List<Double> m = l.stream().sorted().toList(); int n = m.size(); return n % 2 == 1 ? m.get(n / 2) : (m.get(n / 2 - 1) + m.get(n / 2)) / 2; }

	static MarketStats of(List<JsonObject> scans, String server) {
		MarketStats r = new MarketStats(); List<Sweep> sweeps = new ArrayList<>(); Map<String, Sweep> now = new HashMap<>(); Map<JsonObject, String> keys = keys(scans, server);
		for (JsonObject c : scans) {
			if (!s(c, "server").equals(server)) continue; r.scans++; long t = c.get("t").getAsLong(); r.until = Math.max(r.until, t); int page = c.has("page") ? c.get("page").getAsInt() : 1;
			String base = s(c, "kind") + "|" + s(c, "title").replaceAll("\\d+", "#"); Sweep w = now.get(base);
			if (w == null || t - w.end[0] > GAP || w.pages.containsKey(page)) { w = new Sweep(base, t, new long[]{t}, new TreeMap<>()); now.put(base, w); sweeps.add(w); }
			w.end[0] = t; w.pages.put(page, c);
		}
		Map<String, List<Double>> medians = new HashMap<>(); Map<String, Map<String, Double>> best = new HashMap<>(); Map<String, Map<String, List<Past.Bid>>> asks = new HashMap<>(); Set<String> began = new HashSet<>(), whole = new HashSet<>();
		for (Sweep w : sweeps) {
			Set<String> here = new HashSet<>(); Map<String, List<Double>> units = new HashMap<>(); boolean orders = w.base.startsWith("orders"); if (orders) { best.put(w.base, new HashMap<>()); asks.put(w.base, new HashMap<>()); }
			for (JsonObject c : w.pages.values()) { Map<String, Integer> twin = new HashMap<>(); for (JsonElement e : c.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject(); String it = keys.get(o); double u = unit(o); long t = c.get("t").getAsLong(); if (orders) { if (o.has("wanted") && o.get("done").getAsDouble() >= o.get("wanted").getAsDouble()) continue; best.get(w.base).merge(it, o.get("price").getAsDouble(), Math::max); double more = o.has("wanted") ? o.get("wanted").getAsDouble() - o.get("done").getAsDouble() : o.get("count").getAsDouble(); Past.Bid bid = new Past.Bid(o.get("price").getAsDouble(), (int) Math.min(Integer.MAX_VALUE, more)); asks.get(w.base).computeIfAbsent(it, k -> new ArrayList<>()).add(bid); Row q = r.rows.computeIfAbsent(it, k -> new Row()); if (!Resale.variant(s(o, "components")).isEmpty()) q.odd.add(bid); q.label = s(o, "name"); q.seen = Math.max(q.seen, t); continue; }
				units.computeIfAbsent(it, k -> new ArrayList<>()).add(u); String id = w.base + "|" + it + "|" + s(o, "who") + "|" + o.get("price") + "|" + o.get("count"); int n = twin.merge(id, 1, Integer::sum); id += "#" + n; here.add(id);
				Listing l = r.open.computeIfAbsent(id, k -> { Listing x = new Listing(); x.first = t; x.fresh = began.contains(w.base); return x; }); l.item = it; l.label = s(o, "name"); l.who = s(o, "who"); l.unit = u; l.count = o.get("count").getAsInt(); l.odd = !Resale.variant(s(o, "components")).isEmpty(); l.last = t; if (o.has("left")) l.ends = t + o.get("left").getAsLong() * 1000;
			} }
			// only a look through every page can tell that something is gone, and only then is a later one known to be new
			if (!orders && w.whole()) { for (var i = r.open.entrySet().iterator(); i.hasNext(); ) { var e = i.next(); if (!e.getKey().startsWith(w.base + "|") || here.contains(e.getKey())) continue; Listing l = e.getValue(); l.gone = w.start; r.closed.add(l); i.remove(); } began.add(w.base); whole.add(w.base); }
			units.forEach((k, v) -> medians.computeIfAbsent(k, q -> new ArrayList<>()).add(median(v)));
		}
		for (var e : r.open.entrySet()) { Listing l = e.getValue(); Row q = r.rows.computeIfAbsent(l.item, k -> new Row()); q.label = l.label; q.units.add(l.unit); q.lots.add(new Lot(l.count, l.unit * l.count)); q.stand.add(l); q.seen = Math.max(q.seen, l.last); q.whole |= whole.contains(e.getKey().substring(0, Math.max(0, e.getKey().indexOf("|" + l.item + "|")))); q.listings++; if (l.fresh) q.fresh++; }
		Map<String, List<Double>> times = new HashMap<>();
		for (Listing l : r.closed) { Row q = r.rows.computeIfAbsent(l.item, k -> new Row()); q.label = l.label; if (l.fresh) q.fresh++; if (l.ends > 0 && l.ends <= l.gone) q.expired++; else { q.gone++; if (l.fresh) times.computeIfAbsent(l.item, k -> new ArrayList<>()).add((l.gone - l.first) / 3.6e6); } }
		asks.values().forEach(m -> m.forEach((k, v) -> { Row q = r.rows.get(k); List<Past.Bid> l = new ArrayList<>(q.bids); l.addAll(v); l.sort(Comparator.comparingDouble(x -> -x.price())); q.bids = l; }));
		best.values().forEach(m -> m.forEach((k, v) -> r.rows.get(k).order = Math.max(r.rows.get(k).order, v)));
		r.rows.forEach((k, q) -> { q.item = k; q.median = median(q.units); q.low = q.units.stream().min(Double::compare).orElse(0.0); List<Double> m = medians.getOrDefault(k, List.of()); q.before = m.size() > 1 ? median(m.subList(0, m.size() - 1)) : 0; if (times.containsKey(k)) q.hours = median(times.get(k)); });
		return r;
	}
	/** What the pages say about each plain thing, for the decisions. Worn, enchanted, filled and custom ones are other things and stay out. */
	Map<String, Past> past() { Map<String, Past> m = new HashMap<>(); rows.forEach((k, q) -> { if (Variant.kind(k) == Variant.Kind.PLAIN) m.put(k, q.past()); }); return m; }
	/** Quoted, and a leading sign that a spreadsheet would run as a formula is made harmless. */
	static String cell(Object o) { String v = o instanceof Double d ? d.isNaN() ? "" : new java.math.BigDecimal(d).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() : String.valueOf(o); if (!(o instanceof Number) && !v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v; return '"' + v.replace("\"", "\"\"") + '"'; }
	private static String line(Object... o) { return Arrays.stream(o).map(MarketStats::cell).collect(Collectors.joining(",")) + "\r\n"; }
	String csv(java.util.function.Function<Row, Resale> resale) {
		StringBuilder b = new StringBuilder(line("item", "name", "listings", "cheapest each", "median each", "usual median", "change %", "best order each", "order minus cheapest", "new", "gone (sold, cancelled or removed)", "expired", "hours until gone, median, at most", "profit each after fees", "buy to sell again", "why"));
		rows.values().forEach(q -> { Resale x = resale.apply(q); b.append(line(q.item, q.label, q.listings, q.low, q.median, q.before, q.jump() * 100, q.order, q.margin(), q.fresh, q.gone, q.expired, q.hours, q.net(Fees.ASSUMED), x.answer() == Resale.Answer.UNKNOWN ? "not known" : x.answer() == Resale.Answer.WORTH ? "yes" : "no", x.why())); }); return b.toString();
	}
	static String listings(List<JsonObject> scans) {
		StringBuilder b = new StringBuilder(line("time", "server", "kind", "page", "slot", "item", "name", "extra", "count", "price", "each", "who", "done", "wanted"));
		for (JsonObject c : scans) for (JsonElement e : c.getAsJsonArray("items")) { JsonObject o = e.getAsJsonObject(); b.append(line(java.time.Instant.ofEpochMilli(c.get("t").getAsLong()), s(c, "server"), s(c, "kind"), s(c, "page"), o.get("slot").getAsInt(), s(o, "item"), s(o, "name"), s(o, "extra"), o.get("count").getAsInt(), o.get("price").getAsDouble(), unit(o), s(o, "who"), s(o, "done"), s(o, "wanted"))); }
		return b.toString();
	}
}
