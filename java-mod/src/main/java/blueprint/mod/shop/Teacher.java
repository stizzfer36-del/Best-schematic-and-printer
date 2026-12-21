package blueprint.mod.shop;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import com.google.gson.*;
import java.util.*;

/**
 * Watches the player buy one thing and learns from it: how to get there, what an offer looks like, which number is the price, how it is confirmed, where the balance stands. Does nothing itself.
 * Besides it writes down every input while it watches, in order, not only the purchase: commands, chat, each click with the screen, slot, item and button, and every screen opened and closed.
 */
public final class Teacher {
	private record Step(String how, View before, Slot slot, int button, String ask) {}
	private final Hands h; private final Known k; private final List<Step> steps = new ArrayList<>(); private Map<String, Integer> bag; private List<String> board; private int heard; private View last; private boolean learned;
	public Teacher(Hands h, Known k) { this.h = h; this.k = k; mark(); }

	// ---- the whole record of what he did ----
	private final JsonArray log = new JsonArray(); private final long start = System.currentTimeMillis();
	private void log(String what, String screen, int slot, String item, String how) {
		if (log.size() >= 2000) return; JsonObject o = new JsonObject(); o.addProperty("ms", System.currentTimeMillis() - start); o.addProperty("do", what); if (screen != null && !screen.isBlank()) o.addProperty("screen", Text.clean(screen)); if (slot >= 0) o.addProperty("slot", slot); if (item != null) o.addProperty("item", item); if (how != null) o.addProperty("how", how); log.add(o);
	}
	/** Every input since it began to watch, oldest first. For the file. */ public JsonArray log() { return log; }
	public void opened(String title, String kind) { log("open", title, -1, null, kind); }
	public void closed(String title) { log("close", title, -1, null, null); }
	/** A command that signs in or sets a password is written down without what follows it. */
	private static final Set<String> SECRET = Set.of("login", "l", "log", "register", "reg", "changepassword", "changepw", "changepass", "cp", "password", "pass", "passwd", "2fa", "auth", "authme", "totp", "unregister", "email", "pin");
	private static String hide(String line) { String t = line.trim(), w = t.split(" ")[0].toLowerCase(Locale.ROOT); return t.contains(" ") && (SECRET.contains(w) || Text.has(w, Text.Hint.PRIVATE)) ? w + " ***" : t; }
	private void mark() { bag = count(); board = h.look().board(); heard = h.heard(); }
	private Map<String, Integer> count() { Map<String, Integer> m = new TreeMap<>(); for (Stack s : h.bag()) if (s != null) m.merge(s.id(), s.count(), Integer::sum); return m; }
	public boolean learned() { return learned; }
	/** Each of these just before it takes effect. */
	public void command(String line) {
  steps.clear();
  String word=line.trim().split(" ")[0];
  if(!line.trim().matches("[\\p{L}0-9_-]{1,40}( [\\p{L}0-9_:.-]{1,60}){0,3}"))return;
  if(!word.matches("(?i)ah|auction|auctionhouse|shop|shops|orders?|market|bazaar|buy|store|shopgui|balance|bal")&&(SECRET.contains(word.toLowerCase(Locale.ROOT))||Text.has(word,Text.Hint.PRIVATE)||!Text.has(word,Text.Hint.OFFER)&&!Text.has(word,Text.Hint.ORDER)&&!Text.has(word,Text.Hint.BUY)))return; // the same words in other languages
  log("command", null, -1, null, "/" + hide(line)); mark(); steps.add(new Step("cmd " + line.trim(), h.look(), null, 0, "")); from = h.heard(); }
	private int from; /** What the shop asked since the last step, and what was pressed to get there. */ private String ask() { String q = String.join(" ", h.heard(from)); from = h.heard(); return (steps.isEmpty() || steps.getLast().slot == null ? "" : Text.clean(steps.getLast().slot.item().name()) + " ") + q; }
	public void click(View v, int at, int button) { click(v, at, button, false); }
	/** shift: with the Shift key down, which moves a whole stack. */
	public void click(View v, int at, int button, boolean shift) {
		Slot s = v.slot(at); Stack t = s == null ? null : s.item(); log("click", v.title(), at, t == null ? "empty" : Text.clean(t.name()) + (t.count() > 1 ? " x" + t.count() : "") + " (" + t.id() + ")", (shift ? "shift+" : "") + (button == 0 ? "left" : button == 1 ? "right" : "middle") + (s != null && s.own() ? ", own bag" : ""));
		if (s != null && !s.own() && s.item() != null) steps.add(new Step("click " + Page.sign(s.item()), v, s, button, ask())); }
	private boolean shopValue(String value){
  if(steps.isEmpty()||value==null)return false;
  if(value.matches("[0-9]{1,8}([.,][0-9]{1,4})?"))return true;
  return value.matches("(?i)[a-z_' -]{1,48}") && h.names().containsKey(value.toLowerCase(Locale.ROOT));
 }
 public void type(String text) { if(!shopValue(text))return; View v = h.look(); log("type", v.title(), -1, null, v.open() ? text : hide(text)); steps.add(new Step("type " + text, h.look(), null, 0, ask())); }
	public void set(String label, String value) { if(Text.has(label,Text.Hint.PRIVATE)||!shopValue(value))return; log("set", h.look().title(), -1, Text.clean(label), Text.has(label, Text.Hint.PRIVATE) ? "***" : value); steps.add(new Step("set " + Text.low(label) + "=" + value, h.look(), null, 0, label)); }
	/** Every tick. */
	public void tick() {
		View v = h.look(); if (!steps.isEmpty()) ordered(v.board(), false); if (v.shown().isEmpty() && v.open()) return; last = v; Map<String, Integer> now = count(); String id = null; int n = 0; boolean less = false; for (var e : now.entrySet()) { int d = e.getValue() - bag.getOrDefault(e.getKey(), 0); if (d > 0) { id = e.getKey(); n = d; } } for (var e : bag.entrySet()) less |= now.getOrDefault(e.getKey(), 0) < e.getValue(); if (id != null && !steps.isEmpty()) { if (!less) learn(id, n, v); steps.clear(); mark(); }
	}
	public void done() { tick(); if (!steps.isEmpty()) ordered(h.heard(from), true); steps.clear(); }
	/** Money went, nothing came, and item, amount and price were filled in: he placed an order. */
	private void ordered(List<String> now, boolean said) {
		if (steps.size() < 3 || !count().equals(bag)) return; List<Double> paid = new ArrayList<>(); if (said) for (String l : now) for (Text.Num x : Text.numbers(l, k.comma())) paid.add(x.value()); else for (String a : board) for (String b : now) if (Text.shape(a).equals(Text.shape(b))) { var x = Text.numbers(a, k.comma()); var y = Text.numbers(b, k.comma()); for (int i = 0; i < Math.min(x.size(), y.size()); i++) if (y.get(i).value() < x.get(i).value()) paid.add(x.get(i).value() - y.get(i).value()); }
		List<String> how = new ArrayList<>(), ask = new ArrayList<>(); for (Step s : steps) { String x = s.how; if (s.slot != null && !said(s)) { Stack t = s.slot.item(); String is = t.bare() ? Page.resolve(t, h.names()) : t.renamed() ? null : t.id(); if (is != null) x = "pick " + is; } how.add(x); ask.add(s.ask); }
		for (double p : paid) { double[] np = new double[2]; List<String> w = Orders.general(how, ask, p, np, h.names()); if (w == null) continue; k.learn("order way", String.join(Orders.THEN, w), .9); Looks.ordered(k, how, steps.stream().map(Step::before).toList(), h.names()); k.dirty = true; learned = true; steps.clear(); mark(); return; }
	}
	/** It stands there with a price: an offer or an order of somebody, not a choice of things. */
	private boolean said(Step s) { for (Page.Offer o : new Page(s.before, k, h.names()).offers) if (o.at() == s.slot.at()) return true; return false; }

	private void learn(String id, int n, View after) {
		// the numbers beside the screen that fell, and by how much
		List<double[]> fell = new ArrayList<>(); List<String> names = new ArrayList<>(); for (String a : board) for (String b : after.board()) if (Text.shape(a).equals(Text.shape(b))) { var x = Text.numbers(a, k.comma()); var y = Text.numbers(b, k.comma()); for (int i = 0; i < Math.min(x.size(), y.size()); i++) if (y.get(i).value() < x.get(i).value()) { fell.add(new double[]{x.get(i).value() - y.get(i).value(), Math.max(x.get(i).step(), y.get(i).step())}); names.add("board " + Text.shape(a)); } }
		// the offer: the first thing of that kind he clicked
		Set<String> yes = new LinkedHashSet<>(); for (int i = 0; i < steps.size(); i++) {
			Step s = steps.get(i); if (s.slot == null) continue; Stack t = s.slot.item(); String is = t.bare() ? Page.resolve(t, h.names()) : t.id(); if (!id.equals(is)) continue; Text.Num price = null; Boolean each = null; List<String> lines = Page.lines(t); Boolean c = Text.comma(new Page(s.before, k, h.names()).all); if (c != null) k.comma(c);
			for (String l : lines) for (Text.Num x : Text.numbers(l, k.comma())) { for (int f = 0; f < fell.size(); f++) { double d = fell.get(f)[0], e = fell.get(f)[1]; Boolean w = Math.abs(d - x.value()) <= e * 1.01 ? Boolean.FALSE : Math.abs(d - x.value() * n) <= e * 1.01 + x.step() * n * .5 ? Boolean.TRUE : null; if (w == null) continue; if (price == null || Page.money(x, t, k) > Page.money(price, t, k)) { price = x; each = n == 1 ? null : w; k.learn("balance", names.get(f), .9); } } }
			if (price == null) for (String l : lines) for (Text.Num x : Text.numbers(l, k.comma())) if (Page.money(x, t, k) >= 2 && !Page.sells(l)) for (String m : h.heard(heard)) for (Text.Num y : Text.numbers(m, k.comma())) if (y.value() == x.value() || Math.abs(y.value() - x.value() * n) < y.step()) { price = x; each = n == 1 ? null : (Boolean) (y.value() != x.value()); }
			if (price == null) return; k.learn("price", Page.key(price, t, id, h.names()), .9); if (each != null) k.learn("each", each ? "each" : "all", .9); Page p = new Page(s.before, k, h.names());  if (s.button == 1) k.learn("mouse", "right", .9);
			List<String> way = new ArrayList<>(); for (Step b : steps.subList(0, i)) { Page q = new Page(b.before, k, h.names()); if (b.slot != null) { String g = Page.sign(b.slot.item()); k.clicked(q.place(), g, false); if (Auction.sorts(b.slot.item())) { k.learn("sort", g, .7); if (!way.contains(Auction.SORT)) way.add(Auction.SORT); continue; } /* how often he pressed it does not matter, only that it ends cheapest first */ if (!q.offers.isEmpty() && q.place().equals(p.place())) { Slot nx = b.slot; if (Page.arrow(nx.item()) || Text.has(nx.item().name(), Text.Hint.NEXT)) { k.learn("next", g, .7); continue; } } } else if (b.how.startsWith("cmd ")) k.clicked("", "/" + b.how.substring(4).split(" ")[0], false); way.add(Auction.query(b.how, id, h.names())); }
			if (way.isEmpty()) way.add("use"); k.ways.remove(way); k.ways.addFirst(way); k.learn("side " + String.join(", ", way) + " > " + p.place(), "sells", .9); List<Step> rest = steps.subList(i + 1, steps.size()); String how = "none"; for (Step b : rest) { if (b.slot == null) how = how.equals("none") ? b.how.matches("type \\d+") ? "amount" : "typed" : how; else if (b.slot.at() == s.slot.at() && new Page(b.before, k, h.names()).place().equals(p.place())) how = "again"; else { if (how.equals("none")) how = "page"; k.learn("yes", Page.sign(b.slot.item()), .9); } } k.learn("confirm", how, .9); k.learn("bought", "shown by the player", .9);
			// the whole flow as he did it, from the first command to the last click: "/ah {q} > sort cheapest > the offer > Confirm"
			List<String> flow = new ArrayList<>(way); flow.add("click the offer"); for (Step b : rest) flow.add(b.slot == null ? b.how : "click " + Text.clean(b.slot.item().name())); k.learn("flow", String.join(" > ", flow), .9);
			Looks.bought(k, way, p, rest.stream().filter(b -> b.slot != null && b.slot.at() < View.CHAT && !new Page(b.before, k, h.names()).place().equals(p.place())).map(Step::before).toList(), Looks.name(id, h.names())); k.dirty = true; learned = true; return;
		}
	}
}
