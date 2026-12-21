package blueprint.mod.shop;

import blueprint.mod.core.market.Signature;
import com.google.gson.*;
import java.util.*;

/** What was learned about the shops of one server, part by part, each with how sure it is and when it was last seen to be true. Goes into a file that a person can read. */
public final class Known {
	public static final double ENOUGH = .5;
	static final class Part { String is; double sure; long last; Part(String is, double sure, long last) { this.is = is; this.sure = sure; this.last = last; } }
	final Map<String, Part> parts = new LinkedHashMap<>();
	/** What came of clicking a button: "page > button" -> how often nothing was lost, how often something was. */
	final Map<String, int[]> clicks = new TreeMap<>();
	/** Ways to pages with offers: each a list of steps, "cmd ah", "click arrow|next page", "set category=blocks". */
	final List<List<String>> ways = new ArrayList<>();
	/** What the screens looked like when they were learned, and which of them do not fit any more. Stays when the ways are forgotten: what is off has to be shown again. */
	Signature.Book signs = new Signature.Book();
	/** Set when something changed, so that it gets saved. */
	boolean dirty; /** The way that was gone to what is open now. */ String here = ""; private Boolean comma; java.util.function.LongSupplier clock = System::currentTimeMillis;

	public boolean dirty() { return dirty; } public void saved() { dirty = false; }
	public String is(String part) { Part p = parts.get(part); return p != null && p.sure >= ENOUGH ? p.is : null; }
	double sure(String part) { Part p = parts.get(part); return p == null ? 0 : p.sure; }
	/** Something was seen that says so. Seen again it gets surer; the opposite replaces it when the old one is not surer. */
	void learn(String part, String is, double sure) {
		Part p = parts.get(part); dirty = true; if (p == null || !p.is.equals(is) && p.sure <= sure + .2) parts.put(part, new Part(is, sure, clock.getAsLong())); else if (p.is.equals(is)) { p.sure = Math.max(sure, 1 - (1 - p.sure) * .6); p.last = clock.getAsLong(); } else p.sure -= .2;
	}
	/** It did not work out as remembered. */
	void doubt(String part) { Part p = parts.get(part); if (p == null) return; dirty = true; p.sure *= .4; if (p.sure < ENOUGH) parts.remove(part); }
	void forget(String part) { dirty |= parts.remove(part) != null; }
	/** The shop is another one: all about its pages goes, only what was seen to cost something stays. */
	void forgetShop() { parts.entrySet().removeIf(p -> !p.getKey().equals("balance") && !p.getKey().equals("claim") && !(p.getKey().startsWith("side ") && p.getValue().is.equals("wants"))); ways.clear(); clicks.values().removeIf(c -> c[1] == 0); dirty = true; }
	/** "own": things for sale carry just the names of the game. "more": the shop writes more into them. */
	String names() { String s = is("names"); return s == null ? null : s.startsWith("the game") ? "own" : "more"; }
	void names(String v) { if (!v.equals(names())) learn("names", v.equals("own") ? "the game's own" : "with more words", .8); }
	Boolean comma() { String s = is("numbers"); return s == null ? comma : (Boolean) s.startsWith("comma"); }
	void comma(boolean c) { if (comma == null || comma != c) { comma = c; learn("numbers", c ? "comma for decimals" : "point for decimals", .8); } }
	/** Which side a page is on. Two tabs can look alike, so it belongs to the way there; for another way to a page that looks the same only the bad news holds: nothing is for sale just because it looks like it. */
	String side(String way, String place) { String l = is("side " + way + " > " + place); if (l != null) return l; for (String p : parts.keySet()) if (p.startsWith("side ") && p.endsWith(" > " + place) && is(p) != null) if (is(p).equals("wants")) return "wants"; return null; }
	/** How a price is written where several things were for sale: a page with one thing only is then understood too. */
	boolean seen(String key) { return is("offer " + key) != null; }
	void see(String key) { if (!seen(key) && !key.isBlank()) learn("offer " + key, "a price", .7); }
	Boolean each() { String s = is("each"); return s == null ? null : (Boolean) s.equals("each"); }

	private static String key(String page, String button) { return page + " > " + button; }
	void clicked(String page, String button, boolean lost) { clicks.computeIfAbsent(key(page, button), x -> new int[2])[lost ? 1 : 0]++; dirty = true; }
	int good(String page, String button) { int[] c = clicks.get(key(page, button)); return c == null ? 0 : c[0]; }
	/** The same button on any page. */
	int goodElsewhere(String button) { int n = 0; for (var e : clicks.entrySet()) if (e.getKey().endsWith(" > " + button)) n += e.getValue()[0]; return n; }
	boolean burned(String button) { for (var e : clicks.entrySet()) if (e.getKey().endsWith(" > " + button) && e.getValue()[1] > 0) return true; return false; }

	public JsonObject json() {
		JsonObject o = new JsonObject(), ps = new JsonObject(), cs = new JsonObject(); parts.forEach((n, p) -> { JsonObject q = new JsonObject(); q.addProperty("is", p.is); q.addProperty("sure", Math.round(p.sure * 100) / 100.0); q.addProperty("last", java.time.Instant.ofEpochMilli(p.last).toString()); ps.add(n, q); }); o.add("learned", ps);
		JsonArray w = new JsonArray(); for (List<String> l : ways) { JsonArray a = new JsonArray(); l.forEach(a::add); w.add(a); } o.add("ways to offers", w); clicks.forEach((n, c) -> { JsonObject q = new JsonObject(); q.addProperty("nothing lost", c[0]); q.addProperty("cost something", c[1]); cs.add(n, q); }); o.add("clicked", cs); if (!signs.empty()) o.add("screens", signs.json()); return o;
	}
	public static Known of(JsonObject o) {
		Known k = new Known(); for (var e : o.getAsJsonObject("learned").entrySet()) { JsonObject q = e.getValue().getAsJsonObject(); k.parts.put(e.getKey(), new Part(q.get("is").getAsString(), q.get("sure").getAsDouble(), java.time.Instant.parse(q.get("last").getAsString()).toEpochMilli())); }
		for (JsonElement a : o.getAsJsonArray("ways to offers")) { List<String> l = new ArrayList<>(); a.getAsJsonArray().forEach(x -> l.add(x.getAsString())); k.ways.add(l); } for (var e : o.getAsJsonObject("clicked").entrySet()) { JsonObject q = e.getValue().getAsJsonObject(); k.clicks.put(e.getKey(), new int[]{q.get("nothing lost").getAsInt(), q.get("cost something").getAsInt()}); } if (o.get("screens") instanceof JsonObject s) k.signs = Signature.Book.of(s); return k;
	}
	/** For the player, one line each. */
	public List<String> told() { List<String> l = new ArrayList<>(); for (List<String> w : ways) l.add("way to offers: " + String.join(", then ", w)); parts.forEach((n, p) -> l.add(n + ": " + p.is + " (" + Math.round(p.sure * 100) + "% sure)"));
		for (Signature.Event e : signs.history()) l.add((e.verdict() == Signature.Verdict.CHANGED ? "! changed" : "looked a little different") + (e.times() > 1 ? ", " + e.times() + " times" : "") + ": " + e.action() + ", " + e.screen() + ": " + e.why() + (e.verdict() == Signature.Verdict.CHANGED && signs.stale(e.action()) != null ? ". Off until you show it again" : "")); return l; }
}
