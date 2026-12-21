package blueprint.mod.shop;

import blueprint.mod.core.market.Signature;
import blueprint.mod.core.market.Signature.*;
import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/** Turns what is on the screen into its bare look, and compares that with what was learned (core Signature) before anything is paid. */
public final class Looks {
	private Looks() { }
	static final String CONFIRM = "confirm", QUESTION = "question";
	/** What the player is asked to do when it does not fit any more. */
	public static final String BUY = "buy one cheap thing", ORDER = "place a small order";
	/** In this order: "Cancel purchase" is a no. */
	private static final Text.Hint[] KINDS = {Text.Hint.NO, Text.Hint.YES, Text.Hint.SELL, Text.Hint.RISK, Text.Hint.NEXT, Text.Hint.PREV, Text.Hint.BACK, Text.Hint.CLOSE, Text.Hint.SEARCH, Text.Hint.MINE, Text.Hint.CLAIM};
	/** A page that suddenly speaks of one of these in its title is another page. */
	private static final Text.Hint[] ABOUT = {Text.Hint.SELL, Text.Hint.ORDER, Text.Hint.RISK};

	/** All ways that begin with the same command belong together: the same plugin draws their screens. */
	static String action(List<String> way) { String s = way.isEmpty() ? "" : way.getFirst(); return s.startsWith("cmd ") ? "/" + s.substring(4).trim().split(" ")[0].toLowerCase(Locale.ROOT) : s; }
	static String offers(List<String> way) { return "offers by " + String.join(", then ", way); }
	static String name(String id, Map<String, String> names) { for (var e : names.entrySet()) if (e.getValue().equals(id)) return e.getKey(); return ""; }

	/** name: of the thing it is about, which may stand in the title. */
	private static String title(String t, String name) {
		String s = " " + String.join(" ", Text.words(t)) + " ", n = Shopper.key(name); if (n.isEmpty()) return s;
		return s.replace(" " + n + " ", " ").replace(" " + n + "s ", " ");
	}
	private static Set<String> about(String title) { Set<String> l = new TreeSet<>(); for (Text.Hint h : ABOUT) if (Text.has(title, h)) l.add(h.name().toLowerCase(Locale.ROOT)); return l; }
	private static String kind(Stack i) {
		if (!i.bare() && !i.renamed()) return null; // a thing, no button
		if (Auction.sorts(i)) return "sort"; for (Text.Hint h : KINDS) if (Text.has(i.name(), h)) return h.name().toLowerCase(Locale.ROOT); return Page.arrow(i) ? "arrow" : null;
	}
	/** offers: the places that hold offers; what those say changes all the time. On a list a yes or no is written on offers too and says nothing about the page. */
	private static Shape shape(View v, Set<Integer> offers, boolean list, String name) {
		boolean box = v.kind().equals(View.BOX); List<Control> l = new ArrayList<>(); String t = title(v.title(), name);
		for (Slot s : v.shown()) {
			if (s.at() >= View.SHOWN || offers.contains(s.at()) || Page.blank(s.item())) continue; String k = kind(s.item());
			if (k != null && !(list && (k.equals("yes") || k.equals("no")))) l.add(new Control(box ? s.at() : -1, k));
		}
		return new Shape(v.kind(), t, box ? v.size() : 0, about(t), l);
	}
	static Shape list(Page p, String name) { Set<Integer> at = new HashSet<>(); p.offers.forEach(o -> at.add(o.at())); return shape(p.v, at, true, name); }
	static Shape page(View v, String name) { return shape(v, Set.of(), false, name); }
	/** Only the lines that ask for something: whatever else is said in chat has nothing to do with it. */
	static List<Shape> questions(List<String> news, String name) { List<Shape> l = new ArrayList<>(); for (String s : news) if (Text.has(s, Text.Hint.ASK)) { String t = title(s, name); l.add(new Shape(Signature.CHAT, t, 0, Set.of(), List.of())); } return l; }

	/** Null when the action may be used; else what to tell the player. */
	static String off(Known k, String action, String ask) {
		String why = k.signs.stale(action); return why == null ? null : (action.equals("use") ? "The screens of the trader" : "The screens of " + action) + " are not as I learned them (" + why + "). I stopped before paying and leave them alone. Show me once more: switch on \"Watch me buy\" in the menu and " + ask + " yourself";
	}
	/** One purchase, order or listing. What it passes on its way becomes what is known only when it worked. */
	public static final class Trip {
		private final Known k; private final String action, ask; private final Map<String, List<Shape>> passed = new LinkedHashMap<>();
		public Trip(Known k, String action, String ask) { this.k = k; this.action = action; this.ask = ask; }
		public String off() { return Looks.off(k, action, ask); }
		/** Before a click that pays. Null: go on. Else the screen has changed, nothing may be clicked on it, and this is what to tell the player. */
		String see(String screen, List<Shape> now) {
			if (now.isEmpty()) return off(); Match m = k.signs.check(action, screen, now, k.clock.getAsLong()); if (m != null && m.verdict() != Verdict.SAME) k.dirty = true; if (m != null && m.verdict() == Verdict.CHANGED) return off();
			passed.computeIfAbsent(screen, x -> new ArrayList<>()).add(m == null ? now.getLast() : m.now()); return null;
		}
		public String see(String screen, View v, String name) { return see(screen, v.open() ? List.of(page(v, name)) : List.of()); }
		public void worked() { passed.forEach((s, l) -> l.forEach(x -> k.dirty |= k.signs.worked(action, s, x))); passed.clear(); }
	}

	// ---- being shown ----
	/** The player bought one: the list he clicked on, and the pages he said yes on. */
	static void bought(Known k, List<String> way, Page list, List<View> pages, String name) {
		Map<String, List<Shape>> m = new LinkedHashMap<>(); m.put(offers(way), List.of(list(list, name))); List<Shape> l = pages.stream().filter(View::open).map(v -> page(v, name)).toList(); if (!l.isEmpty()) m.put(CONFIRM, l); k.signs.shown(action(way), m, false); k.dirty = true;
	}
	/** The player placed an order: what was open before each step. */
	static void ordered(Known k, List<String> how, List<View> before, Map<String, String> names) {
		String name = ""; for (String x : how) { String v = x.startsWith("type ") ? x.substring(5) : x.startsWith("set ") ? x.substring(x.lastIndexOf('=') + 1) : ""; if (names.containsKey(Shopper.key(v))) name = v; else if (x.startsWith("pick ")) name = name(x.substring(5), names); }
		Map<String, List<Shape>> m = new LinkedHashMap<>(); for (int i = 1; i < how.size(); i++) if (before.get(i).open()) m.put(step(i), step(new Page(before.get(i), k, names), i == how.size() - 1, name)); k.signs.shown(action(how), m, true); k.dirty = true;
	}
	static String step(int i) { return "step " + i; }
	/** Only the last step of an order pays. */
	static List<Shape> step(Page p, boolean last, String name) { return !p.v.open() ? List.of() : List.of(last ? page(p.v, name) : list(p, name)); }
}
