package blueprint.mod.shop;

import static blueprint.mod.shop.Text.Hint.*;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * What a screen probably is, found by general signs: things that repeat and have a number that behaves like money are offers, the rest are buttons. Every conclusion carries how sure it is.
 * The idea of finding the repeated records first and their fields second is that of data record mining on web pages (Liu, Grossman, Zhai 2003); nothing is taken from there but the idea.
 */
final class Page {
	/** How the sides are told apart: somebody sells here, somebody wants to have something here, or it does not say. */
	enum Side { SELLS, WANTS, UNKNOWN }
	/**
	 * One thing with a price. stated: the number that stands there. each: whether that is for one; null when it does not say. count: how many one click is about; counted: that number stands there.
	 * fits: it is what it looks like: not enchanted, damaged, filled or renamed. lot: one of several of the same kind, gone when bought.
	 */
	record Offer(int at, String id, String name, int count, boolean counted, double stated, Boolean each, String key, boolean fits, String why, boolean lot, List<String> lines, double half) {
		double one(Boolean learned) { Boolean e = each != null ? each : learned; return e != null && e ? stated : stated / count; }
		/** As the learner believes. */
		double total(Boolean learned) { Boolean e = each != null ? each : learned; return e != null && e ? stated * count : stated; }
		/** The dearest way to read it. */
		double worst(Boolean learned) { Boolean e = each != null ? each : learned; return e == null ? stated * count : total(e); }
		/** The same listing again, also when the page moved. */
		boolean same(Offer o) { return id.equals(o.id) && count == o.count && stated == o.stated && who().equals(o.who()); }
		private String who() { for (String l : lines) if (Text.has(l, SELLER) || l.matches("^(by|von|par|por|di|door|~)\\b?.*")) return Text.low(l).replaceAll("\\d+\\s?[a-z]+\\s?$", ""); return ""; }
		String shown() { return count + " " + id.replace("minecraft:", "") + " for " + Shopper.money(stated) + (each == null ? " (does not say whether each or for all)" : each ? " each" : ""); }
	}
	final View v; final Known k; final List<Offer> offers = new ArrayList<>(); final List<Slot> buttons = new ArrayList<>(); final List<String> all = new ArrayList<>(); final Boolean comma; final double side; final boolean foreign; final String here; private final Map<String, String> names;

	Page(View v, Known k, Map<String, String> names) {
		this.v = v; this.k = k; here = k.here; this.names = names; List<Slot> spots = new ArrayList<>(); Map<Stack, Slot> chat = new HashMap<>(); for (Slot s : v.shown()) if (!blank(s.item())) { if (s.at() >= View.CHAT) { Slot o = chat.put(s.item(), s); if (o != null) spots.remove(o); } spots.add(s); } /* of the same link in chat only the newest */ all.add(v.title()); all.addAll(v.text()); for (Slot s : spots) all.addAll(lines(s.item())); Boolean c = Text.comma(all); comma = c != null ? c : k.comma(); if (c != null) k.comma(c);
		String bare = place(); // the page without its offers: nothing is in them yet
		// the number on each spot that is most like a price
		record Find(Slot s, String id, Text.Num n, double score, String line, boolean trade) {} List<Find> finds = new ArrayList<>(); Map<String, Integer> keys = new HashMap<>();
		for (Slot s : spots) {
			if (s.at() >= View.SHOWN && s.at() < View.CHAT) continue; Stack i = s.item(); String id = i.bare() ? resolve(i, names) : i.id(); Text.Num best = null; double top = 0; String at = "", had = "";
			List<String> ls = lines(i); boolean two = ls.stream().anyMatch(l -> sells(l) && !Text.numbers(l, comma).isEmpty()) && ls.stream().anyMatch(l -> !sells(l) && Text.has(l, BUY) && !Text.numbers(l, comma).isEmpty());
			for (String l : ls) { if (two && sells(l)) continue; for (Text.Num n : Text.numbers(l, comma)) { double q = money(n, i, k); if (q > top || q == top && best != null && Text.has(l, EACH) && !Text.has(at, EACH)) { top = q; best = n; at = l; } } }
			if (best != null && top >= 2) { Find f = new Find(s, id, best, top, at, two); finds.add(f); keys.merge(key(best, i, id, names), 1, Integer::sum); }
		}
		int own = 0, with = 0, just = 0; for (Find f : finds) if (f.id != null && !f.s.item().bare() && keys.get(key(f.n, f.s.item(), f.id, names)) >= 2) { with++; if (bare(f.s.item().name(), comma).equals(bare(f.s.item().label(), comma))) just++; if (Text.low(f.s.item().name()).contains(Text.low(f.s.item().label()))) own++; } foreign = with >= 4 && own * 10 < with * 5;
		// where things carry just their own names, one with more words in it was named by a player: "Totally Glass"
		if (with >= 4 && just * 10 >= with * 7) k.names("own"); else if (with >= 8 && just * 10 < with * 5) k.names("more"); Map<String, Integer> more = new HashMap<>(); for (Find f : finds) if (f.id != null && !f.s.item().bare()) more.merge(bare(f.s.item().name(), comma).replace(bare(f.s.item().label(), comma), "#"), 1, Integer::sum); // words that stand with other things too are the shop's
		int marked = 0; for (Find f : finds) if (f.id != null && f.s.item().odd().contains(Stack.NAMED)) marked++; boolean named = marked * 2 > finds.size() || marked > 0 && with < 4 && !"own".equals(k.names());
		// lines that stand on no other thing: the seller's name is on most of them, "Soulbound" on one
		Map<String, Integer> heads = new HashMap<>(); for (Find f : finds) for (String l : new HashSet<>(f.s.item().lore().stream().map(Page::head).toList())) heads.merge(l, 1, Integer::sum); Map<Find, Integer> notes = new HashMap<>(); int noted = 0; if (with >= 4) for (Find f : finds) { int n = 0; for (String l : f.s.item().lore()) if (!head(l).isEmpty() && heads.get(head(l)) == 1) n++; notes.put(f, n); if (n > 0) noted++; }
		boolean plain = with >= 4 ? just * 10 >= with * 7 : "own".equals(k.names());
		Map<String, Map<String, Integer>> called = new HashMap<>(); if (foreign) for (Find f : finds) if (f.id != null) called.computeIfAbsent(f.id, x -> new HashMap<>()).merge(bare(f.s.item().name(), comma), 1, Integer::sum);
		Map<String, Integer> often = new HashMap<>(); for (Find f : finds) if (f.id != null) often.merge(f.id, 1, Integer::sum); Set<Integer> priced = new HashSet<>();
		for (Find f : finds) {
			Stack i = f.s.item(); String key = key(f.n, i, f.id, names); boolean known = key.equals(k.is("price")) || k.seen(bare + " " + key) && f.score >= 2; if (f.id == null || !known && keys.get(key) < 2 && !(f.score >= 5 && !i.bare() && !i.renamed() && spots.size() <= 12)) continue;
			if (!i.bare() && i.lore().isEmpty() && !i.renamed()) continue; List<String> ls = lines(i); int n = i.count(); boolean counted = n > 1; String line = f.n.line();
			if (!counted) for (String l : ls) { int t = Text.times(l); if (t > 1) { n = t; counted = true; break; } }
			if (!counted) for (Text.Num x : Text.numbers(line, comma)) if (x.from() != f.n.from() && x.value() == Math.rint(x.value()) && x.value() >= 1 && x.value() <= 2304 && !Text.ratio(line) && !Text.clock(x) && x.sign().isEmpty()) { n = (int) x.value(); counted = true; } // "16 for 64 coins"
			if (!counted) for (String l : ls) if (!l.equals(line) && !Text.ratio(l) && Text.has(l, AMOUNT) && !Text.has(l, SELLER) && !stock(l)) for (Text.Num x : Text.numbers(l, comma)) if (x.value() >= 1 && x.value() <= 2304 && x.value() == Math.rint(x.value()) && x.sign().isEmpty()) { n = (int) x.value(); counted = true; }
			Boolean each = each(line) ? Boolean.TRUE : Text.has(line, TOTAL) || counted && i.count() == 1 && line.contains(" ") && Text.numbers(line, comma).size() > 1 ? Boolean.FALSE : null; if (n == 1) each = each == null ? Boolean.TRUE : each;
			double half = f.n.step(), stated = f.n.value();
			if (each == null || each) for (String l : ls) for (Text.Num x : Text.numbers(l, comma)) if ((x.from() != f.n.from() || !l.equals(line)) && n > 1 && money(x, i, k) >= 2 && !sells(l)) { if (Math.abs(x.value() - f.n.value() * n) <= Math.max(x.step(), f.n.step() * n)) { each = false; stated = x.value(); half = x.step(); } else if (each == null && Math.abs(x.value() * n - f.n.value()) <= Math.max(f.n.step(), x.step() * n)) each = false; }
			String why = i.clean() ? "" : String.join(", ", i.odd()); if (why.isEmpty() && i.odd().contains(Stack.NAMED) && !named) why = Stack.NAMED + ", unlike the others"; if (why.isEmpty() && !i.bare() && notes.getOrDefault(f, 0) > 0 && noted * 10 <= with * 3) why = "has a note that the others do not have"; if (why.isEmpty() && !i.bare()) { String b = bare(i.name(), comma), w = bare(i.label(), comma); if (foreign) { var m = called.get(f.id); int max = Collections.max(m.values()); if (m.getOrDefault(b, 0) < max) why = "has another name than the others of its kind"; } else if (!b.contains(w) || !b.equals(w) && (plain || more.getOrDefault(b.replace(w, "#"), 0) < 2)) why = "renamed"; }
			boolean lot = (often.get(f.id) > 1 || Text.has(ls, SELLER)) && !(!counted && Boolean.TRUE.equals(each) && stockOf(ls) < Integer.MAX_VALUE); /* a price for one and a stock: any amount up to the stock, not one piece as a listing */ offers.add(new Offer(f.s.at(), f.id, i.name(), n, counted, stated, each, key, why.isEmpty(), why, lot, ls, half)); priced.add(f.s.at());
		}
		if (offers.stream().noneMatch(Offer::fits) && k.is("price") == null && offers.size() < 2) { offers.clear(); priced.clear(); }
		for (Slot s : spots) if (!priced.contains(s.at()) && !(s.at() >= View.SHOWN && s.at() < View.CHAT)) buttons.add(s);
		side = side(); if (which() == Side.SELLS) { Map<String, Integer> n = new HashMap<>(); for (Offer o : offers) if (o.fits) n.merge(o.key, 1, Integer::sum); n.forEach((x, y) -> { if (y >= 2) k.see(bare + " " + x); }); }
	}
	/** What kind of line it is: "Seller: Bob" and "Seller: Ann" are the same. */
	/** What kind of line it is: before the colon, or else the first word: "Listed by Zed" is the same kind of line as "Listed by Mara", even when Zed sells only once. */
	private static String head(String l) { String s = Text.low(l); int c = s.indexOf(':'); if (c > 0) return Text.shape(s.substring(0, c)); List<String> w = Text.words(s); return w.size() > 1 ? Text.shape(w.getFirst()) + " …" : Text.shape(s); }
	static boolean blank(Stack s) { return s == null || Text.clean(s.name()).isEmpty() && s.lore().stream().allMatch(l -> Text.clean(l).isEmpty()); }
	static List<String> lines(Stack s) { List<String> l = new ArrayList<>(); l.add(Text.low(s.name())); for (String x : s.lore()) { String y = Text.low(x); if (!y.isEmpty()) l.add(y); } return l; }
	/** What is left of a name without numbers, money and signs: what the thing is called. */
	static String bare(String s, Boolean comma) { String l = Text.low(s); List<Text.Num> n = Text.numbers(l, comma); for (int i = n.size() - 1; i >= 0; i--) l = l.substring(0, n.get(i).from()) + " # " + l.substring(n.get(i).to()); int cut = l.indexOf('#'); StringBuilder b = new StringBuilder(); for (String w : Text.words(cut > 0 ? l.substring(0, cut) : l)) if (!PRICE.w.contains(w) && !MONEY.w.contains(w) && !EACH.w.contains(w) && !w.equals("x")) b.append(b.isEmpty() ? "" : " ").append(w); return b.toString(); }
	static boolean each(String l) { return Text.has(l, EACH) || l.contains("c/u") || l.matches(".*/\\s?(stk|st|pc|ea|item|1)\\b.*"); }
	/** The line is about giving something for money. "sold by" and "for sale" are not. */
	static boolean sells(String l) { return Text.has(l, SELL) && !Text.has(l, BUY) && !Text.has(l, SELLER); }
	/** How many there are left of a thing a shop has many of, when it says so; else none. */
	static int stockOf(List<String> lines) { for (String l : lines) if (stock(Text.low(l))) for (Text.Num x : Text.numbers(l, null)) if (x.value() >= 1 && x.value() == Math.rint(x.value()) && x.sign().isEmpty()) return (int) x.value(); return Integer.MAX_VALUE; }
	private static boolean stock(String l) { return l.matches(".*\\b(stock|left|available|vorrat|bestand|voorraad|nog|noch|encore|quedan)\\b.*"); }
	/** The thing a line of text is about, by the game's own names; the longest name wins, so that a pane is not taken for glass. */
	static String resolve(Stack i, Map<String, String> names) {
		for (String l : lines(i)) { String s = " " + String.join(" ", Text.words(l)) + " ", best = null; int len = 0; for (var e : names.entrySet()) { String n = " " + e.getKey() + " "; if (n.length() > len && (s.contains(n) || s.contains(n.substring(0, n.length() - 1) + "s "))) { best = e.getValue(); len = n.length(); } } if (best != null) return best; } return null;
	}
	/** How much a number is like a sum of money: 2 and more is worth a thought, 5 is plain. */
	static double money(Text.Num n, Stack i, Known k) {
		String l = n.line(), a = n.after(), b = n.before(); if (n.value() <= 0 || Text.clock(n)) return 0; if (i != null && key(n, i, null, Map.of()).equals(k.is("price"))) return 9; boolean near = !a.isEmpty() && l.substring(n.to()).matches("^[^\\p{L}]{0,2}\\p{L}.*");
		double s = 0; if (!n.sign().isEmpty()) s += Character.getType(n.sign().charAt(0)) == Character.CURRENCY_SYMBOL ? 5 : 3; if (near && MONEY.w.contains(a)) s += 4; if (PRICE.w.contains(b)) s += 3; else if (Text.has(l, PRICE)) s += 2; if (Text.has(l, EACH)) s += 1; if (n.fraction()) s += 1; if (n.letter()) s += 1;
		if (n.sign().isEmpty() && !(near && MONEY.w.contains(a))) { if (Text.has(l, TIME) || Text.ratio(l)) return 0; if (AMOUNT.w.contains(b)) s -= 3; if (i != null && n.value() == i.count() && i.count() > 1) s -= 3; if (l.matches(".*(?<![\\p{L}])[x×]\\s?" + (long) n.value() + "\\b.*")) s -= 4; } else if (Text.has(l, TIME) && n.sign().isEmpty()) s -= 2;
		return s;
	}
	/** What names the number, without the name of the thing: "Glass ($3 each)" and "Stone ($2 each)" have the same. */
	static String key(Text.Num n, Stack i, String id, Map<String, String> names) { String s = n.key(), b = n.before(); if (b.isEmpty() || !s.startsWith(b + " ")) return s; boolean its = b.equals("x") || !PRICE.w.contains(b) && !MONEY.w.contains(b) && (i.bare() || Text.words(i.label()).contains(b) || n.line().equals(Text.low(i.name()))); return its ? s.substring(b.length()) : s; }
	boolean costs(Slot s) { for (String l : lines(s.item())) for (Text.Num n : Text.numbers(l, comma)) if (money(n, s.item(), k) >= 2) return true; return false; }
	/** The dearest sum on it, 0 when none. */
	double sum(Stack s) { double d = 0; for (String l : lines(s)) for (Text.Num n : Text.numbers(l, comma)) if (money(n, s, k) >= 2) d = Math.max(d, n.value()); return d; }

	/** Above 0: others sell here. Below 0: others want to have something, and a click would give it away. */
	private double side() {
		double s = 0; String t = Text.low(v.title()); if (Text.has(t, ORDER)) s -= 4; if (sells(t)) s -= 3; if (Text.has(t, SHOP) || Text.has(here, SHOP)) s += 2; else if (Text.has(t, OFFER) || Text.has(here, OFFER)) s += 1; if (offers.isEmpty()) return s;
		double n = offers.size(), seller = 0, order = 0, sell = 0, buy = 0, part = 0; for (Offer o : offers) { String l = String.join(" | ", o.lines); boolean two = o.lines.stream().anyMatch(Page::sells) && Text.has(l, BUY); if (Text.has(l, SELLER)) seller++; if (Text.has(l, ORDER)) order++; if (o.lines.stream().anyMatch(Page::sells) && !two) sell++; if (Text.has(l, BUY)) buy++; if (o.lines.stream().anyMatch(x -> Text.ratio(x) && !stock(x))) part++; }
		return s + (seller / n > .5 ? 3 : 0) + (buy / n > .5 ? 2.5 : 0) - (order / n > .5 ? 5 : 0) - (sell / n > .5 ? 5 : 0) - (part / n > .5 ? 3 : 0);
	}
	Side which() { String l = k.side(here, place()); if (l != null) return l.equals("sells") ? Side.SELLS : Side.WANTS; return side <= -2 ? Side.WANTS : side >= 2 ? Side.SELLS : Side.UNKNOWN; }
	/** A name for this kind of page: what does not change from page to page or purchase to purchase. */
	String place() { return v.kind() + " " + v.size() * (v.kind().equals(View.BOX) ? 1 : 0) + " " + Text.shape(v.title()).replaceAll("[^\\p{L}# ]", "").trim() + (offers.isEmpty() ? "" : " / " + offers.getFirst().key); }

	// ---- buttons ----
	/** The same button again, on whatever page: its kind and its words without numbers. */
	static String sign(Stack s) { return (s.bare() ? s.id() : s.id().replace("minecraft:", "")) + "|" + Text.shape(s.name()) + (s.id().equals(View.LINK) ? "" : ""); }
	static String say(Stack s) { return String.join(" ", lines(s)); }
	static boolean arrow(Stack s) { String n = Text.low(s.name()); return s.id().endsWith(":arrow") || n.matches("[<>«»←→‹›⟵⟶▶◀➡⬅ -]+"); }
	/** The button that turns to the next page: by its words, its sign, or its place: the arrow furthest right. */
	Slot next() {
		String l = k.is("next"); if (l != null) for (Slot s : buttons) if (sign(s.item()).equals(l)) return s;
		for (Slot s : buttons) if (Text.has(s.item().name(), NEXT) && !Text.has(s.item().name(), PREV) && !costs(s)) return s; for (Slot s : buttons) if (Text.low(s.item().name()).matches("[>»→›⟶▶➡ -]+")) return s;
		if (l != null) return null; Slot best = null; for (Slot s : buttons) if (s.item().id().endsWith(":arrow") && !costs(s) && !Text.has(s.item().name(), PREV) && !Text.has(s.item().name(), BACK) && !Text.has(s.item().name(), CLOSE) && (best == null || s.at() > best.at())) best = s; return best != null && best.at() % 9 >= 4 ? best : null;
	}
	Slot find(String sign) { for (Slot s : v.shown()) if (!blank(s.item()) && sign(s.item()).equals(sign)) return s; return null; }
	List<Slot> with(Text.Hint h) { return buttons.stream().filter(s -> Text.has(s.item().name(), h)).toList(); }
	Field field(Text.Hint h) { for (Field f : v.fields()) if (Text.has(f.label(), h)) return f; return null; }
}
