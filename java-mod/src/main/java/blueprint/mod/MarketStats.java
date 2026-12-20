package blueprint.mod;

import com.google.gson.*;
import java.util.*;
import java.util.stream.*;

/** Numbers from the saved pages. Says only what the pages show: a listing that is gone may have been sold, cancelled or taken down. */
public final class MarketStats {
	static final long GAP = 120_000;
	static final class Listing { String item, label, who; double unit; int count; long first, last, gone, ends; boolean fresh; }
	static final class Row { String item, label; double low, median, before, order; int listings, fresh, gone, expired; double hours = Double.NaN; List<Double> units = new ArrayList<>();
		double jump() { return before > 0 && median > 0 ? median / before - 1 : 0; } double margin() { return order > 0 && low > 0 ? order - low : Double.NaN; } }
	final Map<String, Listing> open = new LinkedHashMap<>(); final List<Listing> closed = new ArrayList<>(); final SortedMap<String, Row> rows = new TreeMap<>(); int scans; long until;

	private record Sweep(String base, long start, long[] end, Map<Integer, JsonObject> pages) { boolean whole() { int n = pages.values().iterator().next().has("pages") ? pages.values().iterator().next().get("pages").getAsInt() : 0; return n > 0 && IntStream.rangeClosed(1, n).allMatch(pages::containsKey); } }
	private static String s(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
	private static String item(JsonObject o) { return s(o, "item") + (s(o, "extra").isEmpty() ? "" : " [" + s(o, "extra") + "]"); }
	static double unit(JsonObject o) { double p = o.get("price").getAsDouble(); return o.get("each").getAsBoolean() ? p : p / Math.max(1, o.get("count").getAsInt()); }
	private static double median(List<Double> l) { if (l.isEmpty()) return 0; List<Double> m = l.stream().sorted().toList(); int n = m.size(); return n % 2 == 1 ? m.get(n / 2) : (m.get(n / 2 - 1) + m.get(n / 2)) / 2; }

	static MarketStats of(List<JsonObject> scans, String server) {
		MarketStats r = new MarketStats(); List<Sweep> sweeps = new ArrayList<>(); Map<String, Sweep> now = new HashMap<>();
		for (JsonObject c : scans) {
			if (!s(c, "server").equals(server)) continue; r.scans++; long t = c.get("t").getAsLong(); r.until = Math.max(r.until, t); int page = c.has("page") ? c.get("page").getAsInt() : 1;
			String base = s(c, "kind") + "|" + s(c, "title").replaceAll("\\d+", "#"); Sweep w = now.get(base);
			if (w == null || t - w.end[0] > GAP || w.pages.containsKey(page)) { w = new Sweep(base, t, new long[]{t}, new TreeMap<>()); now.put(base, w); sweeps.add(w); }
			w.end[0] = t; w.pages.put(page, c);
		}
		Map<String, List<Double>> medians = new HashMap<>(); Map<String, Map<String, Double>> best = new HashMap<>(); Set<String> began = new HashSet<>();
		for (Sweep w : sweeps) {
			Set<String> here = new HashSet<>(); Map<String, List<Double>> units = new HashMap<>(); boolean orders = w.base.startsWith("orders"); if (orders) best.put(w.base, new HashMap<>());
			for (JsonObject c : w.pages.values()) { Map<String, Integer> twin = new HashMap<>(); for (JsonElement e : c.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject(); String it = item(o); double u = unit(o); long t = c.get("t").getAsLong(); if (orders) { if (o.has("wanted") && o.get("done").getAsDouble() >= o.get("wanted").getAsDouble()) continue; best.get(w.base).merge(it, o.get("price").getAsDouble(), Math::max); r.rows.computeIfAbsent(it, k -> new Row()).label = s(o, "name"); continue; }
				units.computeIfAbsent(it, k -> new ArrayList<>()).add(u); String id = w.base + "|" + it + "|" + s(o, "who") + "|" + o.get("price") + "|" + o.get("count"); int n = twin.merge(id, 1, Integer::sum); id += "#" + n; here.add(id);
				Listing l = r.open.computeIfAbsent(id, k -> { Listing x = new Listing(); x.first = t; x.fresh = began.contains(w.base); return x; }); l.item = it; l.label = s(o, "name"); l.who = s(o, "who"); l.unit = u; l.count = o.get("count").getAsInt(); l.last = t; if (o.has("left")) l.ends = t + o.get("left").getAsLong() * 1000;
			} }
			// only a look through every page can tell that something is gone, and only then is a later one known to be new
			if (!orders && w.whole()) { for (var i = r.open.entrySet().iterator(); i.hasNext(); ) { var e = i.next(); if (!e.getKey().startsWith(w.base + "|") || here.contains(e.getKey())) continue; Listing l = e.getValue(); l.gone = w.start; r.closed.add(l); i.remove(); } began.add(w.base); }
			units.forEach((k, v) -> medians.computeIfAbsent(k, q -> new ArrayList<>()).add(median(v)));
		}
		for (Listing l : r.open.values()) { Row q = r.rows.computeIfAbsent(l.item, k -> new Row()); q.label = l.label; q.units.add(l.unit); q.listings++; if (l.fresh) q.fresh++; }
		Map<String, List<Double>> times = new HashMap<>();
		for (Listing l : r.closed) { Row q = r.rows.computeIfAbsent(l.item, k -> new Row()); q.label = l.label; if (l.fresh) q.fresh++; if (l.ends > 0 && l.ends <= l.gone) q.expired++; else { q.gone++; if (l.fresh) times.computeIfAbsent(l.item, k -> new ArrayList<>()).add((l.gone - l.first) / 3.6e6); } }
		best.values().forEach(m -> m.forEach((k, v) -> r.rows.get(k).order = Math.max(r.rows.get(k).order, v)));
		r.rows.forEach((k, q) -> { q.item = k; q.median = median(q.units); q.low = q.units.stream().min(Double::compare).orElse(0.0); List<Double> m = medians.getOrDefault(k, List.of()); q.before = m.size() > 1 ? median(m.subList(0, m.size() - 1)) : 0; if (times.containsKey(k)) q.hours = median(times.get(k)); });
		return r;
	}
	/** Quoted, and a leading sign that a spreadsheet would run as a formula is made harmless. */
	static String cell(Object o) { String v = o instanceof Double d ? d.isNaN() ? "" : new java.math.BigDecimal(d).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() : String.valueOf(o); if (!(o instanceof Number) && !v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v; return '"' + v.replace("\"", "\"\"") + '"'; }
	private static String line(Object... o) { return Arrays.stream(o).map(MarketStats::cell).collect(Collectors.joining(",")) + "\r\n"; }
	String csv() {
		StringBuilder b = new StringBuilder(line("item", "name", "listings", "cheapest each", "median each", "usual median", "change %", "best order each", "order minus cheapest", "new", "gone (sold, cancelled or removed)", "expired", "hours until gone, median, at most"));
		rows.values().forEach(q -> b.append(line(q.item, q.label, q.listings, q.low, q.median, q.before, q.jump() * 100, q.order, q.margin(), q.fresh, q.gone, q.expired, q.hours))); return b.toString();
	}
	static String listings(List<JsonObject> scans) {
		StringBuilder b = new StringBuilder(line("time", "server", "kind", "page", "slot", "item", "name", "extra", "count", "price", "each", "who", "done", "wanted"));
		for (JsonObject c : scans) for (JsonElement e : c.getAsJsonArray("items")) { JsonObject o = e.getAsJsonObject(); b.append(line(java.time.Instant.ofEpochMilli(c.get("t").getAsLong()), s(c, "server"), s(c, "kind"), s(c, "page"), o.get("slot").getAsInt(), s(o, "item"), s(o, "name"), s(o, "extra"), o.get("count").getAsInt(), o.get("price").getAsDouble(), unit(o), s(o, "who"), s(o, "done"), s(o, "wanted"))); }
		return b.toString();
	}
}
