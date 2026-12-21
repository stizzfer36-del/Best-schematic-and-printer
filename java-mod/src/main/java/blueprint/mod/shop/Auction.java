package blueprint.mod.shop;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * The auction house: "/ah <name>" for what the build misses, the sort button pressed until the cheapest come first, then the usual reading and buying of the Shopper.
 * Only a way like any other ("cmd ah {q}", then "sort cheapest"): the offers go into the same list and the same buyer. Paying there has its own gate in the Shopper.
 */
public final class Auction {
	private Auction() { }
	/** Commands that open an auction house, in the order they are tried. */
	static final List<String> CMDS = List.of("ah", "auctionhouse", "auction", "auctions");
	/** The step of a way that sorts the open page cheapest first. */
	static final String SORT = "sort cheapest";
	/** Pages read per search when the list is surely sorted cheapest first: the first three pages hold the cheapest offers. */
	static final int PAGES = 3;
	/** Pages read per search when the sort could not be confirmed cheapest first (or the button does nothing): read further. */
	static final int PAGES_UNSORTED = 10;
	private static final String[] LOW = {"lowest price", "lowest", "cheapest", "low to high", "low high", "price ascending", "ascending", "price up", "niedrigster", "niedrigste", "günstigste", "günstigster", "aufsteigend", "croissant", "moins cher", "plus bas", "más bajo", "mas bajo", "más barato", "ascendente", "più basso", "crescente", "laagste", "goedkoopste", "najtańsze", "najniższa", "rosnąco", "en ucuz", "en düşük"},
		HIGH = {"highest", "most expensive", "high to low", "high low", "descending", "price down", "höchster", "höchste", "teuerste", "absteigend", "décroissant", "plus cher", "más alto", "mas alto", "más caro", "descendente", "più alto", "decrescente", "hoogste", "duurste", "najdroższe", "najwyższa", "malejąco", "en pahalı", "en yüksek"},
		OTHER = {"newest", "oldest", "recent", "recently", "latest", "ending", "ending soon", "ends soon", "time left", "alphabetical", "a z", "z a", "amount", "quantity", "neueste", "älteste", "récent", "récents", "reciente", "recientes", "recente", "nieuwste", "najnowsze"},
		CURRENT = {"current", "currently", "selected", "active", "sorted by", "sorting by", "sorting", "aktuell", "ausgewählt", "actuel", "sélectionné", "actual", "seleccionado", "attuale", "selezionato", "huidig", "geselecteerd", "obecnie", "wybrane"},
		SORTS = {"sort", "sorting", "sorted", "sortieren", "sortierung", "trier", "tri", "ordenar", "ordina", "ordinare", "sorteren", "sorteer", "sortuj", "sırala", "order by"},
		CLICK = {"click", "klick", "klicke", "clic", "clique", "cliquez", "haz clic", "fai clic", "klik", "kliknij"};
	/** Whole words, so that "ascending" is not found in "descending". */
	private static boolean has(String line, String[] l) { String s = " " + String.join(" ", Text.words(line)) + " "; for (String w : l) if (s.contains(" " + String.join(" ", Text.words(w)) + " ")) return true; return false; }
	private static boolean cheap(String line) { return has(line, LOW) && !has(line, HIGH); }
	private static boolean order(String line) { return has(line, LOW) || has(line, HIGH) || has(line, OTHER); }

	/** The way to search the auction house of this server, when it has a command that takes a name. Null when not. */
	static List<String> way(Map<String, List<String>> commands) { for (String c : CMDS) { List<String> a = commands.get(c); if (a != null && a.stream().anyMatch(x -> x.startsWith("<"))) return List.of("cmd " + c + " {q}", SORT); } return null; }
	/** A way into the auction house, learned or shown. */
	static boolean is(List<String> way) { if (way.contains(SORT)) return true; if (way.isEmpty() || !way.getFirst().startsWith("cmd ")) return false; return CMDS.contains(way.getFirst().substring(4).trim().split(" ")[0].toLowerCase(Locale.ROOT)); }
	/** A button that changes the order. */
	static boolean sorts(Stack s) { return s != null && (has(s.name(), SORTS) || s.lore().stream().filter(Auction::order).count() >= 2); }

	/** "cmd ah oak planks" after he bought oak planks: "cmd ah {q}", so that the next search is for whatever is missing then. */
	static String query(String how, String id, Map<String, String> names) {
		if (!how.startsWith("cmd ")) return how; String line = how.substring(4).trim(); int sp = line.indexOf(' '); if (sp < 0 || !CMDS.contains(line.substring(0, sp).toLowerCase(Locale.ROOT))) return how; String rest = Shopper.key(line.substring(sp + 1));
		for (var e : names.entrySet()) if (e.getValue().equals(id) && !e.getKey().isEmpty() && (rest.equals(e.getKey()) || rest.equals(e.getKey() + "s"))) return "cmd " + line.substring(0, sp) + " {q}"; return how;
	}

	/** What the sort button says is sorted now: true lowest price first, false something else, null when it does not say. */
	static Boolean mode(Stack b) {
		List<String> lore = new ArrayList<>(); for (String l : b.lore()) { String c = Text.clean(l); if (!c.isEmpty()) lore.add(c); }
		for (String l : lore) if (has(l, CURRENT) && order(l)) return cheap(l); // "Sorted by: Lowest Price"
		// a list of the orders, the chosen one with its own sign in front: "» Lowest Price" among "• Highest Price"
		List<String> opt = lore.stream().filter(Auction::order).toList(); if (opt.size() >= 2) { Map<Character, Integer> n = new HashMap<>(); for (String l : opt) n.merge(l.charAt(0), 1, Integer::sum); String one = null; int marks = 0; for (String l : opt) { char c = l.charAt(0); if (!Character.isLetterOrDigit(c) && n.get(c) == 1) { one = l; marks++; } } if (marks == 1 && n.size() >= 2) return cheap(one); }
		String name = Text.clean(b.name()); if (!has(name, CLICK) && order(name)) return cheap(name); return null;
	}
	/** The prices on the page go up from the first offer to the last: per listing or per piece. */
	static boolean ascending(Page p, Known k) {
		List<Page.Offer> l = p.offers.stream().filter(Page.Offer::fits).sorted(Comparator.comparingInt(Page.Offer::at)).toList(); if (l.size() < 6) return false; boolean a = true, b = true;
		for (int i = 1; i < l.size(); i++) { a &= l.get(i).stated() >= l.get(i - 1).stated() * .999; b &= l.get(i).one(k.each()) >= l.get(i - 1).one(k.each()) * .999; } return (a && l.getLast().stated() > l.getFirst().stated()) || (b && l.getLast().one(k.each()) > l.getFirst().one(k.each()));
	}
	/** The sort button: by its name, by a list of orders in its text, or the one that worked here before. */
	static Slot button(Page p, Known k) {
		String known = k.is("sort"); Slot best = null; int top = 0;
		for (Slot s : p.buttons) { Stack i = s.item(); String n = i.name(); int q = 0; if (Page.sign(i).equals(known)) q += 5; if (has(n, SORTS)) q += 3; if (i.lore().stream().filter(Auction::order).count() >= 2) q += 2; else if (has(n, LOW) || has(n, HIGH)) q += 1;
			if (Text.has(n, Text.Hint.NEXT) || Text.has(n, Text.Hint.PREV) || Text.has(n, Text.Hint.BACK) || Text.has(n, Text.Hint.CLOSE) || Text.has(n, Text.Hint.SEARCH) || Text.has(n, Text.Hint.RISK) || Text.has(n, Text.Hint.SELL)) q = 0; if (q > top) { top = q; best = s; } }
		return top >= 2 ? best : null;
	}
	/** Presses the sort button until its text, or else the prices themselves, say lowest first. Never fails the way: without a sort button the offers are read as they come. */
	static View sort(Shopper s, View v) {
		Set<String> states = new HashSet<>();
		for (int n = 0; n < 8 && v != null && v.open(); n++) {
			Page p = s.page(v); boolean up = ascending(p, s.k);
			if (up && button(p, s.k) == null) { s.cheapest = true; s.note("sort", "cheapest first: the prices on the page go up"); return v; }
			Slot b = button(p, s.k); if (b == null) { s.note("sort", n == 0 ? "no sort button on \"" + Text.clean(v.title()) + "\", reading the prices as they come" : "the sort button is gone"); return v; }
			Boolean m = mode(b.item()); String state = Page.say(b.item());
			if (Boolean.TRUE.equals(m) || m == null && up && p.offers.size() >= 6) { s.cheapest = true; s.k.learn("sort", Page.sign(b.item()), .7); s.note("sort", "cheapest first: \"" + Text.clean(b.item().name()) + "\"" + (m == null ? ", seen by the prices going up" : "")); return v; }
			if (!states.add(state) && m == null) { s.note("sort", "the sort button went round once and never said lowest price first; reading the prices as they come"); return v; }
			View w = s.click(p, b); if (w == null) return v; v = w;
		}
		s.note("sort", "could not tell whether it sorts by lowest price; reading the prices as they come"); return v;
	}
	/** The seller, when the offer says. */
	static String seller(List<String> lines) { for (String l : lines) if (Text.has(l, Text.Hint.SELLER) || l.matches("^(by|von|par|por|di|door|~)\\b.*")) { String c = Text.clean(l); int i = c.indexOf(':'); return ", seller " + (i >= 0 ? c.substring(i + 1).trim() : c); } return ""; }
}
