package blueprint.mod.shop;

import static blueprint.mod.shop.Text.Hint.*;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * Learns the shops of a server by looking and careful trying, and buys there. Blocking code: every step is one action of the hands and then a wait for what comes of it.
 * The common pattern (open, search or choose a kind, turn pages, pick, amount, confirm, receive) is only what it expects; after every step it looks what is really there and goes on from that.
 */
public final class Shopper {
	/** Something is not as expected: nothing more is clicked, the player has to look. */
	public static final class Halt extends RuntimeException { public Halt(String s) { super(s, null, false, false); } }
	public record Wish(String id, String name, int need) {}
	/** One line of the shopping list. can: how many are to be had; highest: the dearest price for one of them. */
	public record Line(String id, String name, int need, int can, double cost, double highest) {}
	/** A listing and how to get back to it. */
	record Lot(Page.Offer o, List<String> way, String find, int page, Page from) { boolean loose() { return !o.lot() && !o.counted(); } }
	private record Pick(Lot lot, int n, double cost) {}
	/** An offer as the last look found it. price: for all count pieces of it. shelf: to be had again and again, stock pieces in all; otherwise it is gone when bought. */
	public record Shown(int count, double price, boolean shelf, int stock) {}
	/** How much of the offers for one thing was looked through. end: the last page was seen. cheapest: the list was surely sorted cheapest first. */
	public record Seen(int pages, boolean end, boolean cheapest) {}
	/** Told of every purchase the moment it is counted. n: what came, 0 when nothing did although it was paid. seen: the price was seen to go, otherwise the worst case counts. */
	public interface Till { void bought(String id, int n, double cost, boolean seen); }
	public Till till = (id, n, cost, seen) -> { };
	private final Map<String, Seen> seen = new HashMap<>(); private final Map<String, String> asking = new HashMap<>(); private int read; /** When the offers were read. */ public long lookedAt;
	/** What is for sale of this for money, without what is gone or too dear for this list. */
	public List<Shown> shown(String id) {
		List<Shown> r = new ArrayList<>(); Boolean e = k.each();
		for (Lot l : found.getOrDefault(id, List.of())) {
			if (l.from == null || dead.contains(key(l)) || dear(l) || l.from.which() == Page.Side.WANTS) continue;
			if (l.loose()) r.add(new Shown(1, l.o.one(e), true, Page.stockOf(l.o.lines())));
			else r.add(new Shown(l.o.count(), l.o.total(e), !l.o.lot() && !several(l), l.o.lot() || several(l) ? l.o.count() : Integer.MAX_VALUE));
		}
		return r;
	}
	/** Null when it was not looked for. */ public Seen looked(String id) { return seen.get(id); }
	/** It was looked for with this list, whether something was found or not. */ public boolean knows(String id) { return seen.containsKey(id) || found.containsKey(id); }
	/** It is clear whether prices are for one or for all of a lot. */ public boolean each() { return k.each() != null; }
	private static final int PAGES = 30, LOOKS = 60;
	/** The auction house sort for the open search was confirmed cheapest first. */
	boolean cheapest;

	final Hands h; final Known k; Purse purse; private final Map<String, String> names;
	public int steps, looks, bought; public final List<String> problems = new ArrayList<>(), told = new ArrayList<>(); public final Map<String, Integer> got = new TreeMap<>();
	/** New spending cap for another buy from the same scan. What the balance and the old purse did until now is no part of the new one's account. */
	public void purse(Purse p) { this.purse = p; last = null; went = countedAt = 0; track(balance(h.look())); }
	/** Clear the report of the last run so one Shopper can be reused for later buys from the same scan. */
	public void freshReport() { got.clear(); problems.clear(); told.clear(); bought = 0; }
	private final Set<String> dead = new HashSet<>(); private Map<String, List<Lot>> found = new LinkedHashMap<>(); /** The dearest price for one that the player saw on the list: a hard bound, also when the shop changed since. */ private final Map<String, Double> bound = new HashMap<>(); public int surprises, changed; /** For the tests: hears the price of every click that pays, as planned. */ public java.util.function.DoubleConsumer planned = x -> {};
	/** For the tests: hears the score of every place on every page, before anything is clicked. */
	public interface Watcher { void page(View v, Map<Integer, Danger.Score> scores, double left); } public Watcher watcher;

	/** The owner's highest price for one piece; NaN: the price on the list + 25 %. */ public double highest = Double.NaN;
	public Shopper(Hands h, Known k, Purse purse) { this.h = h; this.k = k; this.purse = purse; names = h.names(); }
	public static String money(double v) { return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.format(Locale.ROOT, "%,d", (long) v) : String.format(Locale.ROOT, "%,.2f", v); }
	void note(String what, String why) { h.note(what, why); }

	// ---- looking ----
	private Map<String, Integer> bag() { Map<String, Integer> m = new HashMap<>(); for (Stack s : h.bag()) if (s != null) m.merge(s.id(), s.count(), Integer::sum); return m; }
	int plain(String id) { int n = 0; for (Stack s : h.bag()) if (s != null && s.id().equals(id) && s.odd().isEmpty() && !s.renamed() && s.lore().isEmpty()) n += s.count(); return n; }
	/** All stacks of this item in the bag, whatever name, lore or components the server put on them: used to see what a purchase brought. */
	int owned(String id) { int n = 0; for (Stack s : h.bag()) if (s != null && s.id().equals(id)) n += s.count(); return n; }
	private int room() { int n = 0; for (Stack s : h.bag()) if (s == null) n++; return n; }
	Page page(View v) { Page p = new Page(v, k, names); if (watcher != null && v.open() | !v.shown().isEmpty()) { Map<String, Integer> b = bag(); Map<Integer, Danger.Score> m = new LinkedHashMap<>(); for (Slot s : v.shown()) if (!Page.blank(s.item()) && !(s.at() >= View.SHOWN && s.at() < View.CHAT)) m.put(s.at(), Danger.click(p, s, 0, k, purse.left(), b)); watcher.page(v, m, purse.left()); } return p; }
	/** Waits until something came of the last action and then stands still. */
	private View settle(View before, int heard, int most) {
		View last = h.look(); boolean any = false; int closed = h.patience(30); int quiet = 0, lines = heard; Map<String, Integer> bag = bag();
		for (int t = 0; t < most; t++) { h.rest(1); View now = h.look(); quiet = now.same(last) && h.heard() == lines ? quiet + 1 : 0; lines = h.heard(); last = now; boolean news = h.heard() > heard || !bag().equals(bag); boolean first = !any; any |= !now.same(before) || news; if (first && any && t > 0) h.answered(t + 1); /* at once: that was this side, not the server */ if (any && quiet >= (!now.open() && before.open() && !news ? closed : 6)) break; /* the game closes some screens by itself, before the server said anything */ } return last;
	}
	/** Asked again before every action: null, or the reason why nothing more may be done. */ public java.util.function.Supplier<String> gate = () -> null; private void gate() { String w = gate.get(); if (w != null) throw new Halt(w); }
	/** A name as it is looked up in Hands.names(). */ public static String key(String name) { return String.join(" ", Text.words(name)); }
	View act(Runnable r) { gate(); h.aim(); gate(); View v = h.look(); int n = h.heard(); steps++; r.run(); return settle(v, n, h.patience(60)); }
	/** A click that does not pay: only when there is still the same thing on that place. */
	View press(int at, int button) { Slot o = h.look().slot(at); Stack was = o == null ? null : o.item(); return act(() -> { if (!h.once(() -> { Slot x = h.look().slot(at); Stack now = x == null ? null : x.item(); return was == null ? now == null : now != null && Page.sign(now).equals(Page.sign(was)); }, () -> h.click(at, button))) changed++; }); }

	// ---- the player's money ----
	record Sum(double value, double step, String from) {}
	private Sum sum(Collection<String> lines, String from) {
		String want = k.is("balance"); Sum best = null; double top = 2.9; for (String l : lines) { String me = from + " " + Text.shape(l); for (Text.Num n : Text.numbers(l, k.comma())) { if (want != null && want.equals(me)) return new Sum(n.value(), n.step(), me); if (Text.clock(n) || Text.ratio(l)) continue; double q = Page.money(n, null, k) + (Text.has(l, BALANCE) ? 3 : 0) - (Text.has(l, TIME) ? 4 : 0); if (q > top || q == top && best != null && n.value() > best.value) { top = q; best = new Sum(n.value(), n.step(), me); } } } return want != null ? null : best;
	}
	/** What he has, wherever it can be seen right now; null when nowhere. */
	Sum balance(View v) { Sum s = sum(v.board(), "board"); if (s != null) return s; List<String> l = new ArrayList<>(v.text()); for (Slot x : v.shown()) if (!Page.blank(x.item())) for (String y : Page.lines(x.item())) if (Text.has(y, BALANCE) && !Text.has(y, PRICE)) l.add(y); return sum(l, "page"); }
	/** By command, where it can be seen nowhere else. */
	Sum ask() {
		Sum s = balance(h.look()); if (s != null) return s; String want = k.is("balance"), cmd = want != null && want.startsWith("cmd ") ? want.substring(4) : null; if (want != null && cmd == null) return null;
		if (cmd == null) for (String c : new TreeSet<>(h.commands().keySet())) if (Text.has(c, BALANCE) && Danger.command(c, k).safe()) { cmd = c; break; } if (cmd == null) return null;
		shut(); int n = h.heard(); String c = cmd; act(() -> h.command(c)); if (h.look().open()) { shut(); return null; } double top = 0; for (String l : h.heard(n)) for (Text.Num x : Text.numbers(l, k.comma())) { if (Text.comma(List.of(l)) != null && k.comma() == null) k.comma(Text.comma(List.of(l))); double q = Page.money(x, null, k) + 2; if (q > top) { top = q; s = new Sum(x.value(), x.step(), "cmd " + c); } } if (s != null) k.learn("balance", s.from, .6); return s;
	}
	/** For the local command inbox: ask the balance with the same learned sources the shop uses. */
	public Double readBalance() { shut(); balance = told(ask()); return balance; }
	// ---- the account of one run: what was counted is never less than what went ----
	/** Clicked, not seen to be paid and given back to the limit. Goods or money that go later than anybody would wait for are counted then. had: pieces owned without them; open: pieces and cost of each. */
	private static final class Doubt { int had; final List<double[]> open = new ArrayList<>(); }
	private final Map<String, Doubt> doubts = new LinkedHashMap<>(); /** The last balance that was sure, all that it fell since the first, and what was counted at the first. */ private Sum last; private double went, countedAt; /** Counted as gone although nothing came for it yet. */ private double loose; /** Lines taken for the balance that did not move with a purchase: not waited for again. */ private final Set<String> dull = new HashSet<>();
	private void openAccount() { doubts.clear(); last = null; went = countedAt = loose = 0; track(balance(h.look())); }
	/** Every sure balance goes through here, only while nothing is half paid. */
	private void track(Sum s) { if (trusted(s) == null) return; if (last == null || !last.from.equals(s.from)) { went = 0; countedAt = purse.spent(); } else went += Math.max(0, last.value - s.value); last = s; }
	/** Counted, and not yet seen to go: numbers beside the screen often follow some seconds later. */
	private double ahead() { return last == null ? 0 : Math.max(0, purse.spent() - countedAt - went); }
	private double dubious() { return doubts.values().stream().flatMap(d -> d.open.stream()).mapToDouble(x -> x[1]).sum(); }
	/** Gives the money for a click back to the limit, but remembers it. */
	private void giveBack(String id, int n, double worst, double cost) { purse.back(worst); Doubt d = doubts.computeIfAbsent(id, x -> { Doubt y = new Doubt(); y.had = owned(id); return y; }); d.open.add(new double[]{n, cost}); }
	/** What came after all, or went without being counted, is counted now. */
	private void square() {
		double came = 0; for (var i = doubts.entrySet().iterator(); i.hasNext(); ) { var e = i.next(); Doubt d = e.getValue(); int more = owned(e.getKey()) - d.had; if (more <= 0) continue; int left = more; double cost = 0; d.had += more;
			double[] fits = d.open.stream().filter(x -> x[0] == more).findFirst().orElse(null); if (fits != null) { d.open.remove(fits); cost = fits[1]; } else while (left > 0 && !d.open.isEmpty()) { double[] x = d.open.removeFirst(); left -= (int) x[0]; cost += x[1]; } if (d.open.isEmpty()) i.remove();
			double known = Math.min(cost, loose); loose -= known; came += cost - known; note("came late", more + " " + e.getKey() + ", for " + money(cost)); if (cost > known) { purse.take(cost - known); till.bought(e.getKey(), more, cost - known, false); } }
		double open = last == null ? 0 : went - (purse.spent() - countedAt); if (last == null || open <= last.step * 1.01 + 1e-6) return; purse.take(open); loose += open; note("counted", money(open) + " more: the balance fell by that much more than was counted"); till.bought("", 0, open, true);
	}
	/** It went for this and not for something counted before. */
	private boolean paid(Sum was, Sum now, double total) { return was != null && now != null && now.from.equals(was.from) && was.value - now.value - ahead > Math.max(Math.max(was.step, now.step), total * .4); }
	/** Counted and not seen to go when the running purchase began. */ private double ahead;
	private static boolean fell(Sum was, Sum now) { return was != null && now != null && now.from.equals(was.from) && now.value < was.value - Math.max(was.step, now.step) * .5; }
	/** The goods are there or somebody said something, and the balance stands where it was: gives it time. */
	private Sum follow(Sum was, Sum now, int most) {
		if (was == null || fell(was, now) || dull.contains(was.from)) return now; if (was.from.startsWith("cmd ")) { h.rest(20); Sum x = ask(); return x == null ? now : x; }
		for (int t = 0; t < most; t++) { h.rest(1); Sum x = balance(h.look()); if (x == null || !x.from.equals(was.from)) return now; if (fell(was, x)) return x; now = x; } dull.add(was.from); return now;
	}

	void shut() { if (h.look().open()) { View v = h.look(); h.close(); settle(v, h.heard(), 10); } }

	// ---- steps that must not cost anything ----
	/** Clicks only when it is not dangerous, and looks afterwards whether anything was lost all the same. Null when it was not clicked. */
	View click(Page p, Slot s) {
		Danger.Score d = Danger.click(p, s, 0, k, purse.left(), bag()); String sign = Page.sign(s.item()), place = p.place(); if (!d.safe()) { String t = "\"" + Text.clean(s.item().name()) + "\" on \"" + Text.clean(p.v.title()) + "\""; note("not clicked", t + ", danger " + d); if (d.value() <= Danger.HIGH) { String q = "I do not know what " + t + " does. Click it once yourself while I watch"; if (!problems.contains(q)) problems.add(q); } return null; }
		note("click", "\"" + Text.clean(s.item().name()) + "\", danger " + d); return watch(place, sign, () -> press(s.at(), 0));
	}
	private View watch(String place, String sign, java.util.function.Supplier<View> r) {
		Sum was = balance(h.look()); if (last != null) track(was); Map<String, Integer> had = bag(); View v = r.get(); Sum now = balance(v); Map<String, Integer> has = bag(); String lost = null;
		if (last != null && trusted(now) != null && fell(was, now) && was.value - now.value <= ahead() + dubious() + now.step * 1.01) { track(now); square(); }
		else if (was != null && now != null && was.from.equals(now.from) && now.value < was.value - Math.max(was.step, now.step) * .5) { lost = money(was.value - now.value); purse.take(was.value - now.value); } for (var e : had.entrySet()) if (has.getOrDefault(e.getKey(), 0) < e.getValue()) lost = (lost == null ? "" : lost + " and ") + (e.getValue() - has.getOrDefault(e.getKey(), 0)) + " " + e.getKey();
		k.clicked(place, sign, lost != null); if (lost != null) throw new Halt("a step that should have been harmless cost " + lost + ": " + sign); if (v.cursor() != null) throw new Halt("an item hangs on the mouse after " + sign + ": this is a real chest, not a shop"); return v;
	}
	/** Types into what asks for it. Into the chat only right after the server itself asked there, for others read it too. Null when nothing asks. */
	View enter(View v, List<String> news, String text, String why) {
		boolean sign = v.kind().equals(View.SIGN) || v.kind().equals(View.ANVIL), chat = !v.open() && news.stream().anyMatch(l -> Text.has(l, ASK) && (Text.has(l, CHAT) || Text.has(l, AMOUNT) || Text.has(l, YES) || Text.has(l, SEARCH))); Danger.Score d = Danger.type(text, sign || chat, false); if (!sign && !chat || !d.safe()) { note("not typed", text + ", danger " + d); return null; } note("type", text + (chat ? " into the chat" : "") + ", danger " + d + ", " + why); return act(() -> { if (sign) h.type(text); else h.say(text); });
	}
	/** Follows a way. {q} stands for what is looked for. Null when it is not there any more. */
	View go(List<String> way, String q) {
		int before = h.heard(); View v = h.look(); k.here = base.getOrDefault(way, String.join(", ", way)); if (way.contains(Auction.SORT)) cheapest = false; for (String s : way) {
			int now = h.heard(); String rest = s.substring(s.indexOf(' ') + 1).replace("{q}", q);
			if (s.startsWith("cmd ")) { Danger.Score d = Danger.command(rest, k); if (!d.safe()) { note("not used", "/" + rest + ", danger " + d); return null; } shut(); note("command", "/" + rest + ", danger " + d); v = watch("", "/" + rest.split(" ")[0], () -> act(() -> h.command(rest))); }
			else if (s.startsWith("use")) { shut(); boolean[] ok = {false}; v = act(() -> ok[0] = h.use()); if (!ok[0]) return null; }
			else if (s.startsWith("click ")) { Page p = page(v); Slot t = p.find(rest); if (t == null) return null; v = click(p, t); }
			else if (s.startsWith("set ")) { int e = rest.lastIndexOf('='); Field f = null; for (Field x : v.fields()) if (Text.low(x.label()).equals(rest.substring(0, e))) f = x; if (f == null) return null; int at = f.at(); String to = rest.substring(e + 1); if (!f.value().equals(to)) v = act(() -> h.set(at, to)); }
			else if (s.startsWith("type ")) { v = enter(v, h.heard(before), rest, "the way there"); }
			else if (s.equals(Auction.SORT)) v = Auction.sort(this, v); // never fails the way: unsorted, the prices are still read
			before = now;
			if (v == null) return null;
		} return v;
	}

	// ---- finding the pages with offers ----
	private int wish(String c) { return Text.has(c, OFFER) ? Text.has(c, BUY) ? 6 : 5 : Text.has(c, BUY) ? 4 : Text.has(c, ORDER) || Text.has(c, SELL) ? 0 : Danger.command(c, k).safe() && !Text.has(c, BALANCE) && !Text.has(c, CLAIM) ? 2 : 0; }
	/** Looks for pages where things are sold. Costs nothing. */
	public void learn(Set<String> want) {
		List<String> cmds = new ArrayList<>(h.commands().keySet()); cmds.removeIf(c -> c.contains(":") || wish(c) == 0 || off(List.of("cmd " + c)) != null); cmds.sort(Comparator.comparingInt((String c) -> -wish(c)).thenComparing(String::length).thenComparing(c -> c)); Set<String> seen = new HashSet<>(), missing = new HashSet<>(want); List<String> tried = new ArrayList<>();
		for (String c : cmds) { if (missing.isEmpty() || tried.size() >= 5) break; tried.add("/" + c); View v = go(List.of("cmd " + c), ""); if (v != null) explore(List.of("cmd " + c), v, 0, seen, missing); }
		if (k.ways.isEmpty()) { View v = go(List.of("use"), ""); if (v != null) { if (!v.trades().isEmpty()) k.ways.add(List.of("use")); else explore(List.of("use"), v, 0, seen, missing); } } shut();
		if (k.ways.isEmpty()) problems.add((tried.isEmpty() ? "I found no command that looks like a shop" : "I found nothing for sale with " + String.join(", ", tried)) + ". Open the shop and buy one thing yourself while I watch");
	}
	private void explore(List<String> way, View v, int deep, Set<String> seen, Set<String> missing) {
		if (looks++ > LOOKS || !v.open() && v.shown().isEmpty()) { note("look", "nothing opened: " + looks + " " + v.kind() + " heard " + h.heard(Math.max(0, h.heard() - 8))); return; } Page p = page(v); String me = p.place() + p.offers.stream().limit(3).map(Page.Offer::shown).toList() + p.buttons.stream().limit(6).map(s -> Page.sign(s.item())).toList(); if (!seen.add(me)) return; if (!v.trades().isEmpty()) { k.ways.add(way); return; }
		note("look", "\"" + Text.clean(v.title()) + "\": " + p.offers.size() + " offers, " + p.buttons.size() + " buttons, " + (p.offers.isEmpty() ? "a menu" : p.which() + " " + p.side));
		if (!p.offers.isEmpty() && p.which() != Page.Side.WANTS) { addWay(way); missing.removeAll(p.offers.stream().filter(Page.Offer::fits).map(Page.Offer::id).toList()); if (p.which() == Page.Side.SELLS && p.offers.stream().anyMatch(Page.Offer::lot)) missing.clear(); if (p.which() == Page.Side.SELLS) return; }
		if (deep >= 3 || missing.isEmpty()) return;
		// what can be filled in belongs to the way: a field to search, a choice of kinds
		List<List<String>> before = new ArrayList<>(); before.add(new ArrayList<>()); for (Field f : v.fields()) { String l = Text.low(f.label()); if (f.kind().equals("text") && !Text.has(l, PRIVATE) && !Text.has(l, AMOUNT)) before.forEach(b -> b.add("set " + l + "={q}")); else if (f.kind().equals("choice")) { List<List<String>> more = new ArrayList<>(); for (String c : f.choices()) for (List<String> b : before) { List<String> x = new ArrayList<>(b); x.add("set " + l + "=" + c); more.add(x); } before = more; } }
		boolean form = !v.fields().isEmpty(); Map<Slot, Integer> go = new LinkedHashMap<>(); for (Slot s : p.buttons) { String n = s.item().name(); int q = Text.has(n, SEARCH) ? form ? 8 : 0 : Text.has(n, NEXT) || Text.has(n, PREV) || Text.has(n, BACK) || Text.has(n, CLOSE) || Text.has(n, NO) || Text.has(n, SORT) || Page.arrow(s.item()) ? 0 : Text.has(n, ORDER) ? 0 : Text.has(n, OFFER) || Text.has(n, BUY) ? 6 : Text.has(n, VIEW) ? 5 : Text.has(n, KIND) ? 4 : 2; if (q > 0) go.put(s, q); }
		List<Slot> l = new ArrayList<>(go.keySet()); l.sort(Comparator.comparingInt(s -> -go.get(s))); int was = k.ways.size();
		for (Slot s : l) for (List<String> b : before) {
			if (missing.isEmpty() || looks > LOOKS || form && k.ways.size() > was && go.get(s) < 8 && before.size() == 1) return; if (!Danger.click(p, s, 0, k, purse.left(), bag()).safe()) { click(p, s); break; }
			List<String> to = new ArrayList<>(way); to.addAll(b); to.add("click " + Page.sign(s.item())); View n = go(to, ""); if (n != null) explore(to, n, deep + 1, seen, missing);
		}
	}
	private void addWay(List<String> w) { if (!k.ways.contains(w)) { k.ways.add(w); k.dirty = true; note("learned", "way to offers: " + String.join(", then ", w)); } }

	// ---- reading all offers ----
	/** Every page behind a way, until the last one. True when the end was seen. */
	private boolean browse(List<String> way, String q, int most, Set<String> want) {
		read = 0; boolean end = leaf(way, q, most, want); if (read == 0) return end; Seen now = new Seen(read, end, Auction.is(way) && cheapest);
		for (String id : q.isEmpty() ? want : asking.containsKey(q) ? Set.of(asking.get(q)) : Set.<String>of()) seen.merge(id, now, (a, b) -> new Seen(a.pages + b.pages, a.end && b.end, a.cheapest && b.cheapest)); return end;
	}
	private boolean leaf(List<String> way, String q, int most, Set<String> want) {
		View v = go(way, q); if (v == null) { note("look", "the way is gone: " + String.join(", then ", way)); return true; } Set<String> been = new HashSet<>();
		// Auction house: when the list is surely sorted cheapest first, the first three pages are enough. If the sort could not be confirmed, read further instead of missing the cheap end.
		if (Auction.is(way)) most = cheapest ? Auction.PAGES : Auction.PAGES_UNSORTED;
		for (int n = 0; n < most; n++) {
			Page p = page(v); if (!been.add(v.title() + v.shown() + v.text())) return true; read++; if (p.which() != Page.Side.WANTS) for (Page.Offer o : p.offers) if (want.contains(o.id()) && o.fits()) found.computeIfAbsent(o.id(), x -> new ArrayList<>()).add(new Lot(o, way, q, n, p));
			if (!p.offers.isEmpty() && !p.v.trades().isEmpty()) return true; Slot s = p.next(); if (s == null) return true; String sign = Page.sign(s.item()); View w = click(p, s); if (w == null || w.same(v)) return true; if (!page(w).offers.isEmpty()) k.learn("next", sign, .7); v = w;
		} return false;
	}
	/** A search shows the same side as the page it starts from. */
	/** The list was made without knowing whether prices are for one or for all. */ private boolean doubted;
	private final Map<List<String>, String> base = new HashMap<>();
	private List<String> search(List<String> way) { List<String> l = searching(way); if (l != null) base.put(l, String.join(", ", way)); return l; }
	private List<String> searching(List<String> way) {
		String s = k.is("search"); if (s != null) { if (s.startsWith("cmd ")) return List.of(s + " {q}"); List<String> l = new ArrayList<>(way); l.add(s); l.add("type {q}"); return l; }
		if (way.size() == 1 && way.getFirst().startsWith("cmd ")) { String c = way.getFirst().substring(4); for (String x : h.commands().getOrDefault(c, List.of())) if (Text.has(x, SEARCH)) { k.learn("search", "cmd " + c + " " + x, .6); return List.of("cmd " + c + " " + x + " {q}"); } }
		View v = go(way, ""); if (v == null) return null; Page p = page(v); for (Slot b : p.with(SEARCH)) { if (!Danger.click(p, b, 0, k, purse.left(), bag()).safe()) continue; int n = h.heard(); View w = click(p, b); if (w == null) continue; boolean asked = w.kind().equals(View.SIGN) || w.kind().equals(View.ANVIL) || !w.open() && Text.has(h.heard(n), ASK); if (asked) { k.learn("search", "click " + Page.sign(b.item()), .6); List<String> l = new ArrayList<>(way); l.add("click " + Page.sign(b.item())); l.add("type {q}"); if (w.open()) h.type(""); else h.say("cancel"); settle(w, h.heard(), 15); return l; } } return null;
	}
	/** Looks through everything that is sold here for these things. Costs nothing. */
	public List<Line> list(List<Wish> wishes) {
		doubted = false; bound.clear(); held.clear(); openAccount(); find(wishes); balance = told(ask()); if (k.each() == null && single()) { k.learn("each", "each", .6); note("learned", "the prices do not grow with the amount, so they are for one"); } List<Line> l = new ArrayList<>(); Map<String, Integer> need = new LinkedHashMap<>(); wishes.forEach(w -> need.put(w.id, w.need)); if (!Double.isNaN(highest)) wishes.forEach(w -> bound.put(w.id, highest)); Map<String, List<Pick>> plan = new HashMap<>(); for (Wish w : wishes) plan.put(w.id, pick(w.id, w.need)); List<Pick> all = plan.values().stream().flatMap(List::stream).toList(); Pick probe = k.each() == null && !all.isEmpty() && all.stream().allMatch(p -> cheap(p) > purse.left() + 1e-9) ? probe(need) : null;
		for (Wish w : wishes) { List<Pick> p = plan.get(w.id); double high = p.stream().mapToDouble(x -> x.cost / x.n).max().orElse(0); if (probe != null && probe.lot.o.id().equals(w.id)) high = Math.max(high, probe.cost / probe.n); if (!Double.isNaN(highest)) high = highest; else high *= 1.25; /* prices move a little between looking and buying */ if (high > 0) bound.put(w.id, high); doubted |= k.each() == null && p.stream().anyMatch(x -> x.lot.o.each() == null && x.lot.o.count() > 1); l.add(new Line(w.id, w.name, w.need, p.stream().mapToInt(Pick::n).sum(), p.stream().mapToDouble(Pick::cost).sum(), high)); }
		needTotal = canTotal = fitTotal = 0; costTotal = fitCost = 0; double room = Math.min(purse.left(), balance == null ? Double.MAX_VALUE : Math.max(0, balance));
		for (Wish w : wishes) { needTotal += w.need; for (Pick x : plan.getOrDefault(w.id, List.of())) { canTotal += x.n; costTotal += x.cost; if (x.cost <= room + 1e-9) { fitTotal += x.n; fitCost += x.cost; room -= x.cost; } } }
		planOrders(l); return l;
	}
	/** It does not say whether a price is for one or for all, but the listings do: for one when big and small lots of the same thing cost about the same. Only this way round: taking it for dearer than it is costs nothing. */
	private boolean single() {
		double flat = 0, per = 0, wide = 0; int all = 0; for (List<Lot> l : found.values()) { List<Page.Offer> o = l.stream().map(x -> x.o).filter(x -> x.each() == null && x.count() > 0 && x.stated() > 0).distinct().toList(); if (o.size() < 3) continue; all += o.size(); flat += spread(o, x -> x.stated()); per += spread(o, x -> x.stated() / x.count()); wide += spread(o, x -> x.count()); }
		return all >= 6 && wide / all > .3 && flat * 2.5 < per;
	}
	/** How far apart the values are, in doublings and halvings: the sum of the squares. */
	private static double spread(List<Page.Offer> l, java.util.function.ToDoubleFunction<Page.Offer> f) { double[] v = l.stream().mapToDouble(o -> Math.log(f.applyAsDouble(o))).toArray(); double m = Arrays.stream(v).average().orElse(0); return Arrays.stream(v).map(x -> (x - m) * (x - m)).sum(); }
	/** Where it does not say whether a price is for one or for all, a small lot tells, the cheapest whose worst case fits. */
	private Pick probe(Map<String, Integer> need) { Pick q = null; for (String i : need.keySet()) for (Lot l : found.getOrDefault(i, List.of())) if (!dead.contains(key(l)) && !l.loose() && !dear(l)) { Pick x = new Pick(l, l.o.count(), l.o.total(null)); if (cheap(x) <= purse.left() && (q == null || cheap(x) < cheap(q))) q = x; } return q; }
	private boolean dear(Lot l) { Double b = bound.get(l.o.id()); return b != null && l.o.total(k.each()) / l.o.count() > b * 1.0051 + 1e-9; }
	private void find(List<Wish> wishes) {
		found = new LinkedHashMap<>(); Set<String> want = new LinkedHashSet<>(); wishes.forEach(w -> want.add(w.id)); seen.clear(); asking.clear(); wishes.forEach(w -> asking.put(Text.low(w.name), w.id)); lookedAt = System.currentTimeMillis();
		boolean knew = !k.ways.isEmpty(); auction(); if (!knew) learn(want); look(wishes, want);
		boolean off = k.ways.stream().anyMatch(w -> off(w) != null); if (found.isEmpty() && off && k.ways.stream().allMatch(w -> off(w) != null)) { shut(); throw new Halt(off(k.ways.getFirst())); }
		if (found.isEmpty() && knew && !off) { note("look", "nothing is as remembered, learning again"); k.forgetShop(); auction(); learn(want); look(wishes, want); } shut();
		for (var e : found.entrySet()) if (e.getValue().stream().anyMatch(l -> l.from == null || l.from.which() == Page.Side.SELLS)) e.getValue().removeIf(l -> l.from != null && l.from.which() != Page.Side.SELLS); // what is sure to be for sale counts, not what only looks like it
	}
	private void look(List<Wish> wishes, Set<String> want) {
		for (List<String> way : List.copyOf(k.ways)) {
			if (covered(wishes)) break;
			String off = off(way); if (off != null) { note("not used", off); if (!problems.contains(off)) problems.add(off); continue; }
			if (way.equals(List.of("use"))) { trades(want); continue; } if (way.stream().anyMatch(s -> s.contains("{q}"))) { for (Wish w : wishes) browse(way, Text.low(w.name), Auction.is(way) ? Auction.PAGES : PAGES, want); continue; }
			Map<String, List<Lot>> keep = found; found = new LinkedHashMap<>(); boolean end = browse(way, "", 3, want); List<String> s = end ? null : search(way); if (end) { found.forEach((i, x) -> keep.computeIfAbsent(i, y -> new ArrayList<>()).addAll(x)); found = keep; continue; }
			boolean ok = s != null; if (ok) { found = new LinkedHashMap<>(); for (Wish w : wishes) { browse(s, Text.low(w.name), PAGES, want); if (!found.containsKey(w.id)) note("search", "nothing found for " + w.name); } if (found.isEmpty()) { k.doubt("search"); ok = false; } } if (!ok) { found = new LinkedHashMap<>(); browse(way, "", PAGES, want); }
			found.forEach((i, x) -> keep.computeIfAbsent(i, y -> new ArrayList<>()).addAll(x)); found = keep;
		}
	}
	private boolean covered(List<Wish> wishes) { for (Wish w : wishes) { int n = 0; for (Lot l : found.getOrDefault(w.id(), List.of())) n += l.o.count(); if (n < w.need()) return false; } return !wishes.isEmpty(); }
	/** For a build: "/ah <name>", sorted cheapest first, when the server has an auction house that takes a name. */
	private void auction() {
		List<String> w = Auction.way(h.commands()); if (w == null) return;
		if (k.ways.isEmpty() || !k.ways.getFirst().equals(w)) { boolean had = k.ways.remove(w); k.ways.addFirst(w); k.dirty = true; if (!had) note("learned", "way to offers: " + String.join(", then ", w)); }
	}
	private static String key(Lot l) { return l.o.id() + l.o.count() + " " + l.o.stated() + l.o.lines(); }

	/** The cheapest way to at least that many: whole listings once each, things a shop has without end as often as needed. */
	private List<Pick> pick(String id, int need) {
		List<Lot> once = new ArrayList<>(), more = new ArrayList<>(); Boolean e = k.each(); for (Lot l : found.getOrDefault(id, List.of())) if (!dead.contains(key(l)) && !dear(l)) (l.o.lot() || several(l) && !l.loose() ? once : more).add(l); if (need <= 0) return List.of();
		for (int want = need; want > 0; want = want == need ? Math.min(need - 1, reach(once)) : 0) {
			double[] d = new double[want + 1]; Arrays.fill(d, 1e18); d[0] = 0; boolean[][] take = new boolean[once.size()][want + 1]; Lot[] last = new Lot[want + 1]; int[] size = new int[want + 1];
			for (int i = 0; i < once.size(); i++) { Page.Offer o = once.get(i).o; for (int j = want; j > 0; j--) { double c = d[Math.max(0, j - o.count())] + o.total(e); if (c < d[j] - 1e-9) { d[j] = c; take[i][j] = true; } } }
			double[] f = d.clone(); for (int j = 1; j <= want; j++) for (Lot l : more) { int n = l.loose() ? 1 : l.o.count(); double c = f[Math.max(0, j - n)] + (l.loose() ? l.o.one(e) : l.o.total(e)); if (c < f[j] - 1e-9) { f[j] = c; last[j] = l; size[j] = n; } }
			if (f[want] > 1e17) continue; Map<Lot, Integer> m = new LinkedHashMap<>(); int j = want; while (j > 0 && last[j] != null) { m.merge(last[j], size[j], Integer::sum); j = Math.max(0, j - size[j]); } for (int i = once.size() - 1; i >= 0 && j > 0; i--) if (take[i][j]) { m.merge(once.get(i), once.get(i).o.count(), Integer::sum); j = Math.max(0, j - once.get(i).o.count()); }
			List<Pick> r = new ArrayList<>(); m.forEach((l, n) -> r.add(new Pick(l, n, l.loose() ? l.o.one(e) * n : l.o.total(e) * n / l.o.count()))); r.sort(Comparator.comparingDouble(p -> p.cost / p.n)); return r;
		} return List.of();
	}
	/** On the same kind of page there is another one of the same thing, perhaps some pages further: these are listings of players, each there once, and not a shelf that is never empty. */
	private boolean several(Lot l) { return l.from != null && found.getOrDefault(l.o.id(), List.of()).stream().anyMatch(x -> x.from != null && x.way.equals(l.way) && x.from.place().equals(l.from.place()) && !key(x).equals(key(l))); }
	private static int reach(List<Lot> l) { int n = 0; for (Lot x : l) n += x.o.count(); return n; }

	// ---- buying ----
	/** Buys what is on the list, never over the limit. Returns what is still missing. */
	public Map<String, Integer> buy(List<Wish> wishes) {
		openAccount(); try { return buying(wishes); } catch (Halt e) { track(balance(h.look())); square(); throw e; }
	}
	/** What came since the last count, also what came late. */
	private void recount(Map<String, Integer> need, Map<String, Integer> own) { own.replaceAll((id, was) -> { int now = owned(id); if (now > was) { need.computeIfPresent(id, (i, n) -> n - (now - was)); got.merge(id, now - was, Integer::sum); } return now; }); }
	private Map<String, Integer> buying(List<Wish> wishes) {
		if (!Double.isNaN(highest)) wishes.forEach(w -> bound.put(w.id, highest)); // set or changed since the list was made
		Map<String, Integer> own = new HashMap<>(); wishes.forEach(w -> own.put(w.id, owned(w.id)));
		Map<String, Integer> need = new LinkedHashMap<>(); wishes.forEach(w -> need.put(w.id, w.need)); int again = 0, bad = 0; boolean failed = false; reread = 0; held.clear(); before = after = null;
		Sum b = ask(); balance = told(b); /* where it is not known yet, the first purchase learns it and checks it */ before = b == null ? null : b.value; final double spent0 = purse.spent(); if (b != null) note("balance", "before buying: " + money(b.value) + ", the limit leaves " + money(purse.left()));
		while (true) {
			track(balance(h.look())); square(); recount(need, own);
			need.values().removeIf(n -> n <= 0); if (need.isEmpty()) break; List<Pick> all = new ArrayList<>(); need.forEach((i, n) -> all.addAll(pick(i, n))); all.removeIf(p -> p.lot.from != null && p.lot.from.which() == Page.Side.WANTS);
			if (k.each() == null && !all.isEmpty() && all.stream().allMatch(p -> cheap(p) > purse.left() + 1e-9)) { // it does not say whether for one or for all: a small one tells
				Pick q = probe(need);
				if (q != null) all.add(q); else { Pick c = Collections.min(all, Comparator.comparingDouble(this::cheap)); String t = c.lot.o.each() == null && c.lot.o.total(null) <= purse.left() ? c.lot.o.shown() + ". If that is for one, it costs " + money(cheap(c)) + ", over the limit. Buy one yourself while I watch, or set a higher limit" : "the cheapest is " + c.lot.o.shown() + ", over the limit of " + money(purse.left()); if (!problems.contains(t)) problems.add(t); }
			}
			all.removeIf(p -> cheap(p) > purse.left() + 1e-9);
			double cash = before == null ? Double.MAX_VALUE : before - (purse.spent() - spent0); if (all.stream().anyMatch(p -> cheap(p) > cash + 1e-9)) { String t = "some offers cost more than the " + money(Math.max(0, cash)) + " you have"; if (!problems.contains(t)) problems.add(t); } all.removeIf(p -> cheap(p) > cash + 1e-9);
			if (all.isEmpty()) { if (again++ > 2 || !failed) break; failed = false; find(wishes.stream().filter(w -> need.containsKey(w.id)).map(w -> new Wish(w.id, w.name, need.get(w.id))).toList()); continue; }
			if (all.stream().anyMatch(x -> !unclear(x.lot))) all.removeIf(x -> unclear(x.lot)); else { problems.add("\"" + Text.clean(all.getFirst().lot.from.v.title()) + "\" does not say who gives and who gets, and you carry the same things. Buy one there yourself while I watch"); break; }
			boolean first = k.is("bought") == null; Pick p = first ? Collections.min(all, Comparator.comparingDouble(this::cheap)) : all.getFirst(); String id = p.lot.o.id(); int had = owned(id), n = p.lot.loose() ? first ? 1 : Math.min(p.n, Page.stockOf(p.lot.o.lines())) : p.lot.o.count(); boolean empty = p.lot.loose() && n == Page.stockOf(p.lot.o.lines()); /* no ask has all: as many as this one has, then the next */ if (!p.lot.way.equals(List.of("use")) || p.lot.o.count() > 0) { String why = p.lot.way.equals(List.of("use")) ? trade(p.lot) : deal(p.lot, n); int gain = owned(id) - had; recount(need, own); if (gain > 0) { bought++; bad = 0; if (p.lot.from == null) found.get(id).remove(p.lot); else if (empty) dead.add(key(p.lot)); else if (p.lot.o.lot() || p.lot.from != null && several(p.lot) && !p.lot.loose()) dead.add(key(p.lot)); } else if (gain == 0 && why == null) why = "nothing came"; if (why != null) { note("not bought", p.lot.o.shown() + ": " + why); told.add(p.lot.o.shown() + ": " + why); dead.add(key(p.lot)); failed = true; if (moved(why) && reread++ < 3) { note("look", "the listing changed or is gone: reading the offers again"); Map<String, Integer> left = new HashMap<>(need); find(wishes.stream().filter(x -> left.getOrDefault(x.id, 0) > 0).map(x -> new Wish(x.id, x.name, left.get(x.id))).toList()); bad = 0; continue; } if (++bad >= 5) { problems.add("five offers in a row did not work out, the last because " + why); break; } } }
		}
		if (doubted && Boolean.TRUE.equals(k.each()) && !need.isEmpty()) problems.add("only the first purchase showed that the prices are for one piece, not for all: look for prices once more"); if (!doubts.isEmpty()) { note("wait", "something was clicked and never answered: looking once more whether it was bought"); Sum s = last; for (int t = 0; t < 100 && doubts.entrySet().stream().allMatch(e -> owned(e.getKey()) <= e.getValue().had) && !fell(s, balance(h.look())); t++) h.rest(1); track(balance(h.look())); square(); recount(need, own); need.values().removeIf(n -> n <= 0); } placeOrders(need); shut(); for (var e : need.entrySet()) if (found.getOrDefault(e.getKey(), List.of()).stream().anyMatch(l -> !dead.contains(key(l)) && dear(l))) problems.add("what is left of " + names(e.getKey()) + " costs more than " + money(bound.getOrDefault(e.getKey(), 0.0)) + " for one, the highest price " + (Double.isNaN(highest) ? "(the list + 25 %; set your own in the menu)" : "you set")); if (!need.isEmpty() && problems.isEmpty() && held.isEmpty()) problems.add("there is no more of " + String.join(", ", need.keySet().stream().map(this::names).toList()) + " that I could buy"); if (before != null) { Sum a = trusted(ask()); track(a); square(); after = told(a); if (a != null) note("balance", "after buying: " + money(a.value) + ", " + money(before - a.value) + " went"); } return need;
	}
	private int reread;
	/** Price totals for the last list: needed and available items, the list's cost, and what the balance + limit cover. */ public int needTotal, canTotal, fitTotal; public double costTotal, fitCost; /** Balance seen at the last list or buy; null when nowhere seen. */ public Double balance;
	/** What he had before buying and after, where it was seen; null when not. step: how exactly the balance was told: 10,000 for "1.25M". */ public Double before, after; public double step; /** That line was learned to be the balance, it is no guess. */ public boolean sure;
	private Double told(Sum s) { if (s == null) return null; step = s.step; sure = trusted(s) != null; return s.value; }
	/** Kept empty now; the auction house is no longer held from paying. */ public final List<String> held = new ArrayList<>();
	private void hold(String why) {
		if (!held.isEmpty()) return; held.add("Not bought in the auction house: " + why + ". The cheapest there:"); note("held", why);
		for (var e : found.entrySet()) { List<Lot> l = new ArrayList<>(e.getValue()); l.removeIf(x -> !Auction.is(x.way) || !x.o.fits()); l.sort(Comparator.comparingDouble(x -> x.o.one(k.each()))); for (Lot x : l.subList(0, Math.min(5, l.size()))) held.add("  " + names(e.getKey()) + ": " + x.o.count() + " for " + money(x.o.stated()) + (Boolean.TRUE.equals(x.o.each()) ? " each" : "") + ", " + money(x.o.one(k.each())) + " for one" + Auction.seller(x.o.lines())); }
	}
	/** A balance it is sure of: the line that was learned to be it. */ private Sum trusted(Sum s) { return s != null && s.from.equals(k.is("balance")) ? s : null; }
	/** A price for one piece that was seen for sale here, the lowest, and its step; else the owner's highest price; null when neither. Never more than the bound. */
	double[] seen(String id) { double lo = Double.MAX_VALUE, st = 1; for (Lot l : found.getOrDefault(id, List.of())) { double one = l.o.total(k.each()) / Math.max(1, l.o.count()); if (one < lo) lo = one; if (l.o.stated() != Math.rint(l.o.stated()) || one != Math.rint(one)) st = .01; } Double b = bound.get(id); if (lo == Double.MAX_VALUE) { if (Double.isNaN(highest)) return null; lo = highest; } if (b != null) lo = Math.min(lo, b); return new double[]{Math.ceil(lo / st - 1e-9) * st, st}; }
	/** The listing is not as it was when the list was made: gone, dearer, or another price. Worth reading the offers again. */
	private static boolean moved(String why) { return why.startsWith("not there any more") || why.startsWith("it changed") || why.startsWith("dearer now") || why.startsWith("another price") || why.startsWith("it is gone") || why.startsWith("the button asks for") || why.startsWith("the shop says"); }
	/** Nothing on the list is sure to be for sale: better be shown one purchase first. */
	public boolean doubtful() { List<Lot> l = new ArrayList<>(); found.values().forEach(l::addAll); return !l.isEmpty() && l.stream().allMatch(x -> x.from != null && x.from.which() == Page.Side.UNKNOWN); }
	/** It could as well be given away there, and the player has some. */
	private boolean unclear(Lot l) { return l.from != null && l.from.which() == Page.Side.UNKNOWN && bag().getOrDefault(l.o.id(), 0) > 0; }
	private double cheap(Pick p) { return p.lot.loose() ? p.lot.o.one(k.each()) : p.lot.o.worst(k.each()); }

	private static boolean near(double a, double b, double step) { return Math.abs(a - b) <= Math.max(step, Math.abs(b) * .0051) + 1e-9; }
	/** The same offer on the page that is open now, or after going back to it. */
	private Page at(Lot l) {
		View v = h.look(); if (v.open() || !v.shown().isEmpty()) { Page p = page(v); if (same(p, l) != null && (l.from == null || p.place().equals(l.from.place()))) return p; /* the page that asks how many shows the thing too */ } v = go(l.way, l.find); for (int n = 0; v != null && n <= l.page + 1; n++) { Page p = page(v); if (same(p, l) != null) return p; Slot s = p.next(); if (s == null) return null; View w = click(p, s); if (w == null || w.same(v)) return null; v = w; } return null;
	}
	private static Page.Offer same(Page p, Lot l) { for (Page.Offer o : p.offers) if (o.same(l.o) && o.fits()) return o; return null; }

	/** One purchase from the first click to the goods in the bag. Null when all came as expected, else what went wrong. */
	private String deal(Lot l, int n) {
		trip = new Looks.Trip(k, Looks.action(l.way), Looks.BUY); changedTo = trip.off(); astray = null; String why = changedTo != null ? changedTo : buyOne(l, n);
		if (why == null) { trip.worked(); strays = 0; } else if (astray != null && ++strays >= 3) unlike(Looks.CONFIRM, List.of(Looks.page(astray, names(l.o.id())))); // one listing may lead elsewhere, three in a row are the way itself
		if (changedTo != null) { shut(); throw new Halt(changedTo); } return why;
	}
	/** What the running purchase passes; why it was stopped because a screen is not as it was learned; the last page that did not belong to a purchase, and how many purchases ended on one since the last that worked. */
	private Looks.Trip trip; private String changedTo; private View astray; private int strays;
	/** Before a click that pays: is the screen still what was learned? True when not: then nothing on it is clicked. */
	private boolean unlike(String screen, List<blueprint.mod.core.market.Signature.Shape> now) { String s = trip.see(screen, now); if (s == null) return false; changedTo = s; note("not clicked", s); return true; }
	/** Null, or why this way is not used until it is shown again. */
	private String off(List<String> way) { return Looks.off(k, Looks.action(way), Looks.BUY); }
	private String buyOne(Lot l, int n) {
		Page p = at(l); if (p == null) return "not there any more"; Page.Offer o = same(p, l); String id = o.id(), place = p.place(), name = Text.low(names(id)); boolean loose = l.loose(); Boolean each = k.each(); double one = o.one(each), total = loose ? one * n : o.total(each), worst = loose ? one * n : o.worst(each); n = loose ? n : o.count();
		// everything that must be right before the first click
		if (!o.fits()) return "not what it looks like"; if (p.which() == Page.Side.WANTS) return "somebody wants to have it"; if (p.which() == Page.Side.UNKNOWN && bag().getOrDefault(id, 0) > 0) return "the page does not say who gives and who gets, and you carry some of it yourself"; if (worst > purse.left() + 1e-9) return "over the limit"; if (room() * 64 < n) throw new Halt("no room in the bag for " + n + " " + names(id));
		Sum was = ask(); track(was); square(); if (worst > purse.left() + 1e-9) return "over the limit"; ahead = ahead(); board = h.look().board(); Sum mine = trusted(was); if (mine != null && worst > mine.value + mine.step * .5 + 1e-9) return "more than the " + money(mine.value) + " you have"; if (!h.look().same(p.v)) { p = at(l); if (p == null) return "not there any more"; o = same(p, l); } int had = owned(id), heard = h.heard(); Map<String, Integer> bag = bag(); Danger.Score d = Danger.click(p, p.v.slot(o.at()), Danger.button(k), k, purse.left(), bag);
		if (unlike(Looks.offers(l.way), List.of(Looks.list(p, name)))) return changedTo;
		note("buy", o.shown() + (loose ? ", " + n + " of them" : "") + ", at most " + money(worst) + " of " + money(purse.left()) + " left, danger " + d); purse.take(worst); int at = o.at(); Page.Offer plan = o; boolean[] did = {false}; View start = p.v; View v = act(() -> did[0] = h.once(() -> { Page q = new Page(h.look(), k, names); Page.Offer x = same(q, l); return x != null && x.at() == at && x.fits() && q.place().equals(place) && h.look().cursor() == null; }, () -> h.click(at, Danger.button(k)))); if (!did[0]) { changed++; purse.back(worst); return "it changed just before the click"; } String how = "none", pressed = null, bad = null; boolean amount = !loose, sure = false; int clicks = 1, from = heard; Set<String> no = new HashSet<>(); Map<String, Integer> presses = new HashMap<>(); double shown = -1;
		for (int step = 0; step < 16; step++) {
			if (owned(id) > had) break; if (bag().entrySet().stream().anyMatch(e -> !e.getKey().equals(id) && !doubts.containsKey(e.getKey()) && e.getValue() > bag.getOrDefault(e.getKey(), 0))) { bad = "something else came than what was bought"; break; } if (v.cursor() != null) { bad = "an item hangs on the mouse: this is a real chest, not a shop"; break; } List<String> news = h.heard(from); from = h.heard(); Sum now = balance(v); if (paid(was, now, total)) break;
			// an answer that has to be typed
			if (v.kind().equals(View.SIGN) || v.kind().equals(View.ANVIL) || !v.open() && Text.has(news, ASK)) {
				String q = String.join(" ", news); if (unlike(Looks.QUESTION, Looks.questions(news, name))) { bad = changedTo; break; } if (amount || Text.has(q, YES) && !Text.has(q, AMOUNT)) { String no2 = check(news, null, o, n, total, one); if (no2 != null) { bad = no2; enter(v, news, "no", "the question says something else"); break; } String word = answer(q); if (word == null) { bad = "I do not know what to answer to: " + q; break; } how = "typed"; sure = true; v = enter(v, news, word, "the planned purchase"); if (v == null) { bad = "nothing asks for an answer any more"; break; } }
				else { how = "amount"; amount = true; v = enter(v, news, "" + n, "the amount"); if (v == null) { bad = "nothing asks for the amount any more"; break; } } continue;
			}
			if (!v.open() && v.shown().stream().noneMatch(s -> s.at() >= View.CHAT)) { if (!sure && clicks == 1 && Text.has(news, FAIL)) bad = "the shop says: " + String.join(" / ", news); break; }
			p = page(v); Page.Offer still = same(p, l); Slot spot = v.slot(at), old = start.slot(at); boolean here = v.kind().equals(start.kind()) && v.size() == start.size() && Text.shape(v.title()).equals(Text.shape(start.title())) && spot != null && !Page.blank(spot.item()) && spot.item().id().equals(old.item().id()) && spot.item().count() == old.item().count() && !spot.item().bare();
			if (here || p.place().equals(place) || !v.open()) { // back on, or still on, the list
				if (Text.has(news, FAIL)) { bad = "the shop says: " + String.join(" / ", news); break; } if (sure || pressed != null && still == null && !here) break; if (still == null && !here) { bad = "it is gone"; break; } Slot s = v.slot(at), b = start.slot(at); boolean other = s != null && b != null && !Page.lines(s.item()).equals(Page.lines(b.item()));
				if (pressed != null) { no.add(pressed); pressed = null; if (no.size() > 3) { bad = "no button on the next page buys it"; break; } int back = still != null ? still.at() : at; int m = n; v = act(() -> { if (!h.once(() -> { Slot x = h.look().slot(back); return x != null && x.item() != null && Page.lines(x.item()).equals(Page.lines(spotLines(start, at))); }, () -> h.click(back, Danger.button(k)))) this.changed++; }); continue; }
				if (clicks == 1 && other || "again".equals(k.is("confirm")) && clicks == 1) { String no2 = check(Page.lines(s.item()), null, o, n, total, one); if (no2 != null) { bad = no2; break; } how = "again"; clicks++; sure = true; note("click", "once more to confirm"); v = act(() -> did[0] = h.once(() -> { Slot x = h.look().slot(at); return x != null && x.item() != null && x.item().id().equals(s.item().id()) && x.item().count() == s.item().count() && x.item().odd().equals(s.item().odd()) && Page.lines(x.item()).equals(Page.lines(s.item())); }, () -> h.click(at, Danger.button(k)))); if (!did[0]) { this.changed++; bad = "it changed just before the click"; sure = false; break; } continue; }
				bad = news.isEmpty() ? "the click did nothing" : "the shop says: " + String.join(" / ", news); break;
			}
			if (v.open() && ours(p, o, id, n, total, one) && unlike(Looks.CONFIRM, List.of(Looks.page(v, name)))) { bad = changedTo; break; }
			// fill in the amount, leave alone what is private, switch off what costs extra
			boolean changed = false; for (Field f : v.fields()) { String t = f.label(), to = f.value(); if (Text.has(t, PRIVATE)) { if (!f.value().isEmpty() && f.kind().equals("text")) { bad = "the form has something private in it"; } continue; } if (f.kind().equals("switch")) { if (Text.has(t, PRICE) || Text.has(t, RISK) || t.contains("%") || !Text.numbers(t, k.comma()).isEmpty()) to = "false"; } else if ((f.kind().equals("text") || f.kind().equals("slider")) && (Text.has(t, AMOUNT) || f.kind().equals("slider") || v.fields().size() == 1)) { if (f.kind().equals("slider") && n > f.high()) { purse.back(worst); n = (int) f.high(); total = worst = one * n; purse.take(worst); } to = "" + n; amount = true; how = "amount"; } if (!same(to, f.value())) { int a = f.at(); String x = to; note("fill in", Text.clean(t) + ": " + x); v = act(() -> h.set(a, x)); changed = true; } } if (bad != null) break; if (changed) p = page(v);
			// buttons that count up
			if (loose) { Integer c = counted(p, id); Map<Integer, Slot> plus = new TreeMap<>(Comparator.reverseOrder()); for (Slot s : p.buttons) { var m = java.util.regex.Pattern.compile("^\\+\\s?(\\d+)$").matcher(Text.low(s.item().name())); if (m.matches()) plus.put(Integer.parseInt(m.group(1)), s); } if (c != null && !plus.isEmpty()) { amount = true; how = "amount"; int top = Math.min(n, 64); if (n > 64) { purse.back(worst); n = 64; total = worst = one * n; purse.take(worst); } Slot go = null; if (c < top) for (var e : plus.entrySet()) if (e.getKey() <= top - c) { go = e.getValue(); break; } if (go != null) { int a = go.at(); step--; if (steps > 5000) break; v = press(a, 0); continue; } if (c != top) { bad = "the amount stays at " + c; break; } } }
			if (!ours(p, o, id, n, total, one)) { note("leave", "\"" + Text.clean(v.title()) + "\" does not show what is bought nor its price: not a page of this purchase"); astray = v; shut(); bad = "it led to a page that is not part of the purchase: \"" + Text.clean(v.title()) + "\""; break; }
			Slot yes = yes(p, o, total, no); if (yes == null) { if (p.buttons.isEmpty() && p.offers.isEmpty()) { k.learn("side " + k.here + " > " + place, "wants", .9); bad = "it leads to an empty box to put things in: this page is where others want to have something"; } else bad = "I do not understand the page \"" + Text.clean(v.title()) + "\""; break; }
			String no2 = check(seen(p, id), yes.item(), o, n, total, one); if (no2 != null) { bad = no2; break; } if (!how.equals("amount")) how = "page"; boolean last = Text.has(yes.item().name(), YES) || k.is("yes") != null; pressed = Page.sign(yes.item()); if (presses.merge(pressed, 1, Integer::sum) > 2) { bad = "pressed \"" + Text.clean(yes.item().name()) + "\" twice and nothing came of it"; break; } int a = yes.at(); Danger.Score e = Danger.click(p, yes, 0, k, purse.left() + worst, bag); note("confirm", "\"" + Text.clean(yes.item().name()) + "\" on \"" + Text.clean(v.title()) + "\": " + n + " " + id + " for " + money(total) + ", danger " + e + ", the planned purchase"); View w = v; int m = n; double t = total; v = act(() -> did[0] = h.once(() -> { Page q = new Page(h.look(), k, names); Slot x = q.v.slot(a); return x != null && x.item() != null && Page.sign(x.item()).equals(Page.sign(yes.item())) && check(seen(q, id), x.item(), plan, m, t, one) == null; }, () -> h.click(a, 0))); if (!did[0]) { this.changed++; pressed = null; note("not clicked", "the page changed at the last moment, looking again"); continue; } sure = last && !leads(v, total); if (w.same(v) && plain(id) == had && Text.has(h.heard(from), FAIL)) { bad = "the shop says: " + String.join(" / ", h.heard(from)); break; }
		}
		if (did[0] && bad == null) planned.accept(total); return end(l, o, place, id, n, had, heard, was, worst, total, one, how, pressed, sure, bad, bag);
	}
	/** A page on the way to paying shows the thing bought, or its name, or its price, or the amount. Anything else belongs to something else, a profile, a journey, another question. */
	private boolean ours(Page p, Page.Offer o, String id, int n, double total, double one) {
		if (p.v.shown().stream().anyMatch(s -> !Page.blank(s.item()) && s.item().id().equals(id) && s.at() < View.CHAT)) return true; String name = key(names(id)); List<String> all = new ArrayList<>(p.v.text()); all.add(p.v.title()); for (Slot s : p.v.shown()) if (!Page.blank(s.item())) all.addAll(Page.lines(s.item())); for (Field f : p.v.fields()) all.add(f.label());
		for (String l : all) { if (key(l).contains(name)) return true; for (Text.Num x : Text.numbers(l, k.comma())) if (near(x.value(), total, 0) || near(x.value(), one, 0) || near(x.value(), o.stated(), 0)) return true; } return !p.v.fields().isEmpty() && p.v.fields().stream().anyMatch(f -> Text.has(f.label(), AMOUNT));
	}
	private static Stack spotLines(View v, int at) { return v.slot(at).item(); }
	/** After a yes there is one more page that asks: not bought yet. */
	private boolean leads(View v, double total) { return v.open() && Danger.asks(new Page(v, k, names)) && v.shown().stream().anyMatch(s -> !Page.blank(s.item()) && Text.has(s.item().name(), NO)); }
	private static boolean same(String a, String b) { try { return Double.parseDouble(a) == Double.parseDouble(b); } catch (NumberFormatException e) { return a.equals(b); } }
	String names(String id) { for (var e : names.entrySet()) if (e.getValue().equals(id)) return e.getKey(); return id; }

	/** Counts what came and what it cost, fetches it when it lies elsewhere, and learns from it. */
	private String end(Lot l, Page.Offer o, String place, String id, int n, int had, int heard, Sum was, double worst, double total, double one, String how, String yes, boolean sure, String bad, Map<String, Integer> bag) {
		if (trusted(was) == null) { Sum f = fell(total, worst); if (f != null) was = f; }
		// a click that nobody answered: a slow server may still sell it
		boolean refused = bad != null && bad.startsWith("the shop says"), silent = bad != null && h.heard() == heard && (bad.equals("the click did nothing") || bad.equals("it is gone") || bad.startsWith("pressed ") || bad.startsWith("no button "));
		if (silent) for (int t = 0; t < 100 && owned(id) == had && h.heard() == heard && !fell(was, balance(h.look())); t++) h.rest(1);
		if (trusted(was) == null) { Sum f = fell(total, worst); if (f != null) was = f; }
		double maybe = o.each() != null || k.each() != null ? total : worst; Sum now = was == null ? null : was.from.startsWith("cmd ") ? null : balance(h.look()); boolean paid = paid(was, now, total);
		if (bad != null && !paid && owned(id) == had) { if (was != null && now == null) { now = ask(); paid = paid(was, now, total); } if (!paid) { if (was != null && now != null && tells(was, now, total) || !sure || refused) giveBack(id, n, worst, maybe); track(now); if (bad.contains("real chest") || bad.contains("something else came")) throw new Halt(bad); return bad; } }
		if (owned(id) == had) { for (int t = 0; t < 100 && owned(id) == had; t++) h.rest(1); if (owned(id) == had) { if (was != null) { if (now != null) { Sum x = balance(h.look()); if (x != null) now = x; } else now = ask(); paid = paid(was, now, total); if (now != null && !paid && tells(was, now, total)) { giveBack(id, n, worst, maybe); track(now); return "nothing was paid and nothing came"; } } fetch(id, n, had, h.heard(heard)); } }
		for (int t = 0, most = h.patience(10); t < most && owned(id) < had + n; t++) h.rest(1); int gain = owned(id) - had; if (was != null && (now == null || now.value == was.value)) now = ask(); if (was != null && now == null && was.from.startsWith("page")) { View v = go(l.way, l.find); if (v != null) now = balance(v); } if (gain > 0 && was == null && !board.isEmpty() && !dull.contains("")) { for (int t = 0; t < 120 && was == null; t++) { h.rest(1); was = fell(total, worst); } if (was == null) dull.add(""); else now = balance(h.look()); } if (gain > 0) now = follow(was, now, 120); List<String> news = h.heard(heard);
		// what it really cost: what the balance fell, but never less than the price of what came, for something may have been sold in the same moment, or the number beside the screen may be an old one
		double fair = gain > 0 && gain < n ? total * gain / n : total, cost = worst; boolean seen = false;
		if (fell(was, now)) { double gone = was.value - now.value, step = Math.max(was.step, now.step), mine = Math.max(gone - ahead, Math.min(gone, fair)); seen = true; if (Math.abs(mine - total) <= step * 1.01 + 1e-6) cost = total; else if (mine >= fair || said(news, mine)) cost = mine; else { cost = fair; seen = false; } }
		else { if (gain > 0 && was != null && now != null && tells(was, now, total)) k.forget("balance"); /* a line that did not move is not the balance */ for (String s : news) for (Text.Num x : Text.numbers(s, k.comma())) if (!seen && near(x.value(), total, x.step()) && !(worst != total && Page.each(Text.low(s)))) { cost = total; seen = true; } else if (!seen && worst != total && near(x.value(), worst, x.step())) { cost = worst; seen = true; } }
		purse.back(worst); purse.take(cost); track(now); note("bought", gain + " " + id + " for " + money(cost) + (seen ? "" : " (not seen anywhere, the worst case counts)") + ", " + money(purse.left()) + " left"); till.bought(id, Math.max(0, gain), cost, seen); Doubt late = doubts.get(id); if (late != null) late.had += Math.min(n, Math.max(0, gain)); boolean mixed = !doubts.isEmpty(); if (mixed && cost > total) loose += cost - total; square(); if (gain <= 0) throw new Halt("paid for " + n + " " + names(id) + ", but nothing came. Look in your mail or claim page");
		if (gain != n && o.counted()) problems.add("expected " + n + " " + id + ", got " + gain); if (!mixed && cost > worst + Math.max(1, worst * .006)) { surprises++; throw new Halt("it cost " + money(cost) + " instead of " + money(worst)); }
		k.learn("bought", "yes", .9); k.learn("price", o.key(), .9); k.learn("side " + k.here + " > " + place, "sells", .9); k.learn("confirm", how, .9); if (yes != null) k.learn("yes", yes, .9); if (was != null) k.learn("balance", was.from, .9); if (o.each() == null && n > 1 && worst != total && (seen || fell(was, now))) k.learn("each", near(cost, worst, 0) || cost > (total + worst) / 2 ? "each" : "all", .9); else if (o.each() == null && n > 1 && !l.loose() && seen && near(cost, o.stated(), 0)) k.learn("each", "all", .9);
		k.clicked(place, "an offer", false); return null;
	}
	/** The lines beside the screen before the purchase. A number in them that fell by just what was paid is the balance, whatever is written beside it. */
	private List<String> board = List.of(); private Sum fell(double total, double worst) { for (String a : board) for (String b : h.look().board()) if (Text.shape(a).equals(Text.shape(b))) { var x = Text.numbers(a, k.comma()); var y = Text.numbers(b, k.comma()); for (int i = 0; i < Math.min(x.size(), y.size()); i++) { double d = x.get(i).value() - y.get(i).value(), e = Math.max(x.get(i).step(), y.get(i).step()); if (d > 1.5 * e && (near(d, total, e) || near(d, worst, e))) { String from = "board " + Text.shape(a); k.learn("balance", from, .9); note("learned", "the balance is \"" + Text.clean(b) + "\""); return new Sum(x.get(i).value(), x.get(i).step(), from); } } } return null; }
	/** A balance like "1.2M" says nothing about a price of 500. */
	private static boolean tells(Sum was, Sum now, double total) { return total > Math.max(was.step, now.step); }
	/** The shop named this sum: it took less than it said before. */
	private boolean said(List<String> news, double v) { for (String s : news) for (Text.Num x : Text.numbers(s, k.comma())) if (near(x.value(), v, 0)) return true; return false; }

	/** Things with the right name that a page to confirm shows, and its text. */
	private List<String> seen(Page p, String id) { List<String> l = new ArrayList<>(p.v.text()); l.add(p.v.title()); for (Slot s : p.v.shown()) if (s.item().id().equals(id) && !Page.blank(s.item())) l.addAll(Page.lines(s.item())); l.removeIf(x -> Text.has(x, BALANCE) && !Text.has(x, PRICE)); return l; }
	/** Item, amount and price once more, on whatever asks for the yes. Null when nothing speaks against it. */
	private String check(List<String> lines, Stack yes, Page.Offer o, int n, double total, double one) {
		View v = h.look(); for (Slot s : v.shown()) if (s.item().id().equals(o.id()) && yes != null && !s.item().equals(yes)) { if (!s.item().clean()) return "the next page shows something else: " + s.item().shown(); if (s.item().count() > 1 && s.item().count() != n && s.item().count() != o.count()) return "the next page shows " + s.item().count() + " instead of " + n; }
		List<Double> sums = new ArrayList<>(); boolean right = false; for (String s : lines) for (Text.Num x : Text.numbers(s, k.comma())) { if (Page.money(x, null, k) < 2 || x.value() == n && x.sign().isEmpty() && n > 1 && !MONEY.w.contains(x.after())) continue; sums.add(x.value()); right |= near(x.value(), total, x.step()) || near(x.value(), one, x.step()) || near(x.value(), o.stated(), x.step()); if (x.value() > Math.max(total, o.stated()) * 1.0051 + x.step() && x.value() > o.worst(k.each()) * 1.0051 + x.step()) return "dearer now: " + money(x.value()) + " instead of " + money(total); }
		if (o.each() == null && n > 1) for (String s : lines) { var x = Text.numbers(s, k.comma()); if (x.stream().anyMatch(a -> a.value() == n && a.sign().isEmpty()) && x.stream().anyMatch(a -> a.value() != n && near(a.value(), o.stated(), a.step())) && !Page.each(s)) k.learn("each", "all", .6); }
		if (!sums.isEmpty() && !right) return "another price on the next page: " + sums; if (yes != null) for (String s : Page.lines(yes)) for (Text.Num x : Text.numbers(s, k.comma())) if (Page.money(x, null, k) >= 2 && x.value() > total * 1.0051 + x.step() && x.value() > o.worst(k.each()) * 1.0051) return "the button asks for " + money(x.value()) + " instead of " + money(total); return null;
	}
	private Integer counted(Page p, String id) { for (Slot s : p.v.shown()) if (s.item().id().equals(id) && Page.sign(s.item()).startsWith(id.replace("minecraft:", ""))) { for (String l : Page.lines(s.item())) if (Text.has(l, AMOUNT)) for (Text.Num x : Text.numbers(l, k.comma())) return (int) x.value(); return s.item().count(); } return null; }
	/** The button that says yes to this purchase and to nothing more. */
	private Slot yes(Page p, Page.Offer o, double total, Set<String> no) {
		Slot best = null; double top = -1; int open = 0; String known = k.is("yes"); for (Slot s : p.v.shown()) {
			Stack i = s.item(); if (Page.blank(i) || s.at() >= View.SHOWN && s.at() < View.CHAT || i.id().equals(o.id()) && !i.renamed() || no.contains(Page.sign(i)) || i.odd().contains("link")) continue; String n = i.name(), all = Page.say(i); double sum = p.sum(i), q = 0; if (Text.has(n, NO) && !Text.has(n, YES) || Text.has(n, BACK) || Text.has(n, SELL) || Text.has(n, LIST) || sum > Math.max(total, o.stated()) * 1.0051 + 1e-9 && sum > o.worst(k.each()) * 1.0051 || Text.low(n).matches("^[+-]\\s?\\d+$")) continue;
			if (Text.words(n).stream().anyMatch(x -> RISK.w.contains(x) && !YES.w.contains(x)) && !Page.sign(i).equals(known)) continue; if (Text.has(n, YES)) q += 4; if (Text.has(n, CLOSE) && !Text.has(n, YES)) q -= 4; if (i.id().matches(".*(lime|green|emerald).*")) q += 2; if (i.id().matches(".*(red_|barrier|orange).*")) q -= 2; if (sum > 0 && near(sum, total, 0)) q += 2; if (Page.sign(i).equals(known)) q += 6; if (Text.has(n, NEXT) || Text.has(n, PREV) || Text.has(n, SEARCH) || Text.has(n, SORT)) q -= 5; open++; if (q > top) { top = q; best = s; } }
		return best == null || top < 1 && open > 3 ? null : best;
	}
	/** The word that a chat line wants to read for yes. */
	private static String answer(String q) { List<String> w = Text.words(q); for (int i = 0; i < w.size(); i++) if (ASK.w.contains(w.get(i))) for (int j = i + 1; j < Math.min(w.size(), i + 4); j++) if (YES.w.contains(w.get(j))) return w.get(j); for (String x : w) if (YES.w.contains(x) && !BUY.w.contains(x)) return x; return null; }

	/** A server with one of these gives out land: its /claim takes a piece of it, and is only used when the server's own message or an earlier purchase named it. */
	private static final Set<String> LAND = Set.of("abandonclaim", "abandonallclaims", "unclaim", "trust", "untrust", "claimslist", "claimlist", "claimblocks", "buyclaimblocks", "subdivideclaims", "claimtool");
	/** Goods that were paid for but lie somewhere else: a claim page, the mail. */
	private void fetch(String id, int n, int had, List<String> news) {
		Set<String> cmds = new LinkedHashSet<>(); if (k.is("claim") != null) cmds.add(k.is("claim")); Map<String, List<String>> all = h.commands(); for (String s : news) { var m = java.util.regex.Pattern.compile("/([\\p{L}_-]+)").matcher(s); while (m.find()) if (all.containsKey(m.group(1)) && !Danger.command(m.group(1), k).why().toString().matches(".*(9\\d|100) .*")) cmds.add(m.group(1)); } for (String c : all.keySet()) if (Text.has(c, CLAIM) && !(c.startsWith("claim") && all.keySet().stream().anyMatch(LAND::contains)) && Danger.command(c, k).safe()) cmds.add(c);
		for (String c : cmds) { note("fetch", "/" + c + ", for " + n + " " + id + " that were paid for"); shut(); View v = act(() -> h.command(c)); if (take(v, id, n, had)) { k.learn("claim", c, .9); k.clicked("", "/" + c, false); return; } }
		for (List<String> way : List.copyOf(k.ways)) { if (Auction.is(way) || way.stream().anyMatch(x -> x.contains("{q}")) || off(way) != null) continue; View v = go(way.subList(0, 1), ""); if (v == null) continue; Page p = page(v); for (Slot s : p.with(CLAIM)) if (Danger.click(p, s, 0, k, purse.left(), bag()).value() <= 45) { View w = press(s.at(), 0); if (take(w, id, n, had)) return; } }
		String way = k.is("order way"); if (way != null && off(List.of(way.split(Orders.THEN))) == null) { View v = go(List.of(way.split(Orders.THEN)[0]), ""); if (v != null) { Page p = page(v); for (Slot s : p.buttons) if ((Text.has(s.item().name(), MINE) || Text.has(s.item().name(), CLAIM)) && Danger.click(p, s, 0, k, purse.left(), bag()).value() <= 45 && take(press(s.at(), 0), id, n, had)) return; } }
	}
	private boolean take(View v, String id, int n, int had) {
		for (int i = 0; i < 40 && owned(id) < had + n && v.open(); i++) { Slot t = null; for (Slot s : v.shown()) if (s.item().id().equals(id) && s.item().clean() && s.at() < View.SHOWN && Page.lines(s.item()).stream().noneMatch(x -> Text.has(x, NO) || Text.has(x, RISK))) { t = s; break; } if (t == null) break; int at = t.at(), was = owned(id); note("take", t.item().shown() + ", it was paid for"); v = press(at, 0); if (v.cursor() != null) { Slot free = null; for (Slot s : v.slots()) if (s.own() && s.item() == null) { free = s; break; } if (free == null) throw new Halt("no room for what hangs on the mouse"); int f = free.at(); v = press(f, 0); } if (owned(id) == was) break; } return owned(id) > had;
	}

	// ---- somebody who trades things for things ----
	private void trades(Set<String> want) {
		View v = go(List.of("use"), ""); if (v == null) return; for (Trade t : v.trades()) if (!t.out() && t.second() == null && want.contains(t.gives().id()) && t.gives().odd().isEmpty() && !want.contains(t.first().id()) && (pay(v) == null || pay(v).equals(t.first().id()))) for (int i = 0; i < Math.min(t.left(), 40); i++) found.computeIfAbsent(t.gives().id(), x -> new ArrayList<>()).add(new Lot(new Page.Offer(t.at(), t.gives().id(), t.gives().name(), t.gives().count(), true, t.first().count(), false, "trade", true, "", true, List.of(t.first().id()), 1), List.of("use"), "", 0, null));
	}
	/** What serves as money here: the thing most trades ask for. */
	private static String pay(View v) { Map<String, Integer> m = new HashMap<>(); for (Trade t : v.trades()) m.merge(t.first().id(), 1, Integer::sum); return m.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null); }
	private String trade(Lot l) {
		View v = h.look(); if (v.trades().isEmpty()) v = go(List.of("use"), ""); if (v == null) return "nobody is there"; Trade t = null; for (Trade x : v.trades()) if (x.at() == l.o.at()) t = x; if (t == null || t.out() || !t.gives().id().equals(l.o.id()) || t.first().count() != l.o.stated() || t.gives().count() != l.o.count()) return "the trade is closed or changed"; double cost = t.first().count(); String with = t.first().id(); int have = plain(with), had = plain(l.o.id()); if (cost > purse.left()) return "over the limit"; if (have < cost) return "not enough " + with; if (room() == 0) throw new Halt("no room in the bag");
		note("buy", l.o.count() + " " + l.o.id() + " for " + (int) cost + " " + with + ", at most " + money(purse.left()) + " left"); purse.take(cost); act(() -> h.trade(l.o.at())); for (int i = 0; i < 60 && (plain(with) == have || plain(l.o.id()) == had); i++) h.rest(1); int gain = plain(l.o.id()) - had, gone = Math.max(have - plain(with), gain > 0 ? (int) cost : 0); purse.back(cost); purse.take(gone); if (gain <= 0) { if (gone > 0) throw new Halt("paid " + gone + " " + with + " and got nothing"); return "nothing came"; } k.learn("bought", "yes", .9); k.learn("confirm", "none", .9); return null;
	}
	public Known known() { return k; }

	// ---- orders, for what nobody sells ----
	/** Own switch of the player. */ public boolean ordering; /** What it would order, shown with the list; and what it did order. */ /** Told at once, so that it is written down even if everything ends in the next moment. */ public java.util.function.Consumer<Orders.Order> ordered = o -> {}; /** Told before the click that pays, and when it turned out that nothing was ordered after all. */ public java.util.function.Consumer<Orders.Order> sending = o -> {}, dropped = o -> {}; public final List<Orders.Order> orders = new ArrayList<>(), placed = new ArrayList<>();
	private void planOrders(List<Line> l) { orders.clear(); if (!ordering) return; Map<String, Integer> need = new LinkedHashMap<>(); double cost = 0; for (Line x : l) { cost += x.cost; if (x.can < x.need) need.put(x.id, x.need - x.can); } orders.addAll(new Orders(this).plan(need, purse.left() - cost)); }
	private void placeOrders(Map<String, Integer> need) { if (!ordering) return; for (Orders.Order o : List.copyOf(orders)) { int n = Math.min(o.n(), need.getOrDefault(o.id(), 0)); if (n <= 0) continue; Orders.Order q = new Orders.Order(o.id(), o.name(), n, o.price(), Math.round(o.price() * n * 100) / 100.0); if (order(q)) { if (need.merge(o.id(), -n, Integer::sum) <= 0) need.remove(o.id()); } orders.remove(o); } }
	/** Places this one along the way the player showed. True when it stands, or when nobody can tell: then it counts as made, too. */
	public boolean order(Orders.Order o) { Orders w = new Orders(this); if (w.place(o)) ordered.accept(o); else if (!w.unsure) { dropped.accept(o); return false; } placed.add(o); return true; }
	/** Fetches what earlier orders brought. What came, by item. */
	public Map<String, Integer> collect(Map<String, Integer> open) { Map<String, Integer> r = new TreeMap<>(); for (var e : open.entrySet()) { if (room() == 0) break; int had = plain(e.getKey()); fetch(e.getKey(), e.getValue(), had, List.of()); if (plain(e.getKey()) > had) r.put(e.getKey(), plain(e.getKey()) - had); } shut(); return r; }
}
