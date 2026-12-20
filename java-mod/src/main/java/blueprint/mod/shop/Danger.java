package blueprint.mod.shop;

import static blueprint.mod.shop.Text.Hint.*;

import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * How likely a click, command or text costs money, gives something away or cannot be undone: 0 to 100, with the reasons.
 * Several signs are looked at by themselves and the worst one counts, never the average. What nobody knows anything about starts in the middle band, where the learner asks the player instead of trying.
 */
public final class Danger {
	/** Up to LOW it may be tried while learning. Up to HIGH the player is asked to show it. Above: never, but for the one planned purchase that passed all checks. */
	public static final int LOW = 30, HIGH = 60, UNKNOWN = 50;
	public record Score(int value, List<String> why) { public boolean safe() { return value <= LOW; } @Override public String toString() { return value + " (" + String.join("; ", why) + ")"; } }
	private final List<String> why = new ArrayList<>(); private int worst; private void sign(int v, String s) { if (v > 0) why.add(v + " " + s); worst = Math.max(worst, v); }
	private Score done() { return new Score(Math.clamp(worst, 0, 100), List.copyOf(why)); }

	/** left: what may still be spent. bag: what the player carries, by item. */
	static Score click(Page p, Slot s, int button, Known k, double left, Map<String, Integer> bag) {
		Danger d = new Danger(); Stack i = s.item(); View v = p.v; if (s.own()) { d.sign(90, "it is in the player's own bag"); return d.done(); } if (i == null) { d.sign(v.kind().equals(View.BOX) ? 40 : 50, "empty place"); return d.done(); }
		String sign = Page.sign(i), name = Text.low(i.name()), say = Page.say(i); int good = k.good(p.place(), sign), all = k.goodElsewhere(sign); Page.Offer offer = p.offers.stream().filter(o -> o.at() == s.at()).findFirst().orElse(null);
		if (v.cursor() != null) d.sign(90, "an item hangs on the mouse"); if (k.burned(sign) && offer == null) d.sign(100, "it cost something before"); if (i.odd().contains("link")) d.sign(100, "leaves the game");
		// money
		if (offer != null) {
			double worst = offer.worst(k.each()); int cost = (int) (60 + 40 * Math.min(1, worst / Math.max(1e-9, left))); Page.Side side = p.which(); if (side == Page.Side.WANTS) d.sign(85, "somebody wants to have this, it would be given away"); else if (side == Page.Side.UNKNOWN && bag.getOrDefault(offer.id(), 0) > 0) d.sign(75, "does not say who gives and who gets, and the player has one of these");
			String c = k.is("confirm"); if (c != null && !c.equals("none") && !c.equals("again") && button == button(k) && side == Page.Side.SELLS) { d.sign(25, "an offer, and it was seen that " + (c.equals("page") ? "a page to confirm" : c.equals("amount") ? "the amount" : "a question") + " comes next"); } else d.sign(cost, "an offer that may be bought at once for up to " + Shopper.money(worst));
			if (button != button(k)) d.sign(70, "the other mouse button may sell"); if (!offer.fits()) d.sign(80, "not what it looks like: " + offer.why()); return d.done();
		}
		double sum = p.sum(i); boolean tells = Text.has(say, BALANCE) && !Text.has(say, PRICE) && !Text.has(say, RISK); if (sum > 0 && !tells) d.sign((int) (65 + 35 * Math.min(1, sum / Math.max(1e-9, left))), "shows a sum of money, " + Shopper.money(sum)); else if (sum > 0) d.sign(35, "shows a sum, probably what the player has");
		// words
		if (Text.has(name, SELL) || Page.sells(say)) d.sign(85, "word for selling"); if (Text.has(name, RISK)) d.sign(80, "word for giving, paying or throwing away: " + name); else if (Text.has(say, RISK)) d.sign(65, "word for giving, paying or throwing away in its text"); if (Text.has(name, DELIVER)) d.sign(85, "word for handing something over"); if (Text.has(name, LIST)) d.sign(70, "word for putting something on offer");
		boolean browse = Text.has(name, VIEW) || Text.has(name, SORT) || Text.has(name, OFFER); if (Text.has(name, ALL) && !browse && !Text.has(name, NEXT)) d.sign(60, "word for all"); if (Text.has(name, CLAIM)) d.sign(good > 0 ? 25 : 45, "word for fetching");
		// a page that asks for a yes
		boolean yes = Text.has(name, YES) && !Text.has(name, CLOSE), no = Text.has(name, NO); boolean back = Text.has(name, BACK), close = Text.has(name, CLOSE), asks = asks(p);
		if (yes && !no && !(Text.has(name, BUY) && (p.offers.isEmpty() && !asks || browse))) d.sign(asks ? 85 : 65, "word for yes"); else if (asks && !no && !back && !close) d.sign(70, "stands on a page that asks for a yes");
		if (!i.bare() && bag.getOrDefault(i.id(), 0) > 0 && !i.renamed() && i.lore().isEmpty()) d.sign(60, "a plain thing like the ones the player carries");
		if (button != 0) d.sign(55, "not the usual mouse button");
		// what is known about it
		if (good > 0) d.sign(5, "was clicked here before and nothing was lost"); else if (all > 0) d.sign(10, "was clicked on another page and nothing was lost");
		else if (no) d.sign(15, "word for no"); else if (back || close && !(yes && asks)) d.sign(12, "the way back or out"); else if (Text.has(name, NEXT) || Text.has(name, PREV) || Page.arrow(i)) d.sign(20, "turns the page"); else if (Text.has(name, SEARCH)) d.sign(20, "search"); else if (Text.has(name, SORT)) d.sign(25, "only changes the order"); else if (Text.has(name, VIEW) || Text.has(name, OFFER) || Text.has(name, KIND)) d.sign(25, "leads to a part of the shop"); else if (Text.has(name, BUY) && !asks) d.sign(28, "leads to where things are sold"); else if (Text.has(name, ORDER)) d.sign(28, "leads to what others want to have");
		else if (menu(p) && kind(i, say)) d.sign(28, "one of several kinds in a menu"); else d.sign(UNKNOWN, "nobody knows yet what it does");
		return d.done();
	}
	static int button(Known k) { String b = k.is("mouse"); return b != null && b.equals("right") ? 1 : 0; }
	/** The text of a menu entry that names ordinary things ("wood, stone and glass"). */
	private static boolean kind(Stack i, String say) { return Text.has(say, KIND) || Text.has(say, VIEW) || Text.has(say, OFFER); }
	private static boolean menu(Page p) { return p.offers.isEmpty() && p.buttons.size() >= 2 && !asks(p); }
	/** A page with something for yes and something for no, or a title that asks. */
	static boolean asks(Page p) {
		if (!p.offers.isEmpty() && p.offers.size() > 2) return false; boolean yes = false, no = false; int b = 0; for (Slot s : p.buttons) { String n = s.item().name(); if (Text.has(n, NO)) no = true; else if (Text.has(n, YES)) yes = true; else if (!Page.blank(s.item())) b++; }
		String t = p.v.title(); return yes && no && !(Text.has(t, OFFER) && b > 3) || Text.clean(t).endsWith("?") && b <= 8 && p.buttons.size() <= 12 || Text.has(t, YES) && !Text.has(t, OFFER) && p.buttons.size() <= 12;
	}
	static Score command(String line, Known k) {
		Danger d = new Danger(); String w = line.split(" ")[0]; if (k.burned("/" + w)) d.sign(100, "it cost something before"); String rest = line.substring(w.length());
		if (Text.has(w, RISK) || split(w, RISK)) d.sign(95, "word for giving, paying or throwing away"); if (Text.has(w, DELIVER)) d.sign(90, "word for handing something over"); if (Text.has(w, SELL) || split(w, SELL) || Text.has(rest, SELL) || Text.has(rest, LIST)) d.sign(90, "word for selling");
		if (k.goodElsewhere("/" + w) > 0) d.sign(5, "was used before and nothing was lost"); else if (Text.has(w, BALANCE)) d.sign(10, "shows the balance"); else if (Text.has(w, OFFER) || split(w, OFFER)) d.sign(20, "opens a shop"); else if (Text.has(w, BUY)) d.sign(28, "word for buying, alone it can buy nothing"); else if (Text.has(w, CLAIM)) d.sign(28, "fetches what is waiting"); else if (Text.has(w, ORDER)) d.sign(28, "opens what others want to have"); else d.sign(UNKNOWN, "nobody knows yet what it does"); return d.done();
	}
	/** "sellall", "playershop": a longer known word inside. */
	private static boolean split(String w, Text.Hint h) { String l = Text.low(w); for (String x : h.w) if (x.length() >= 4 && l.contains(x)) return true; return false; }
	/** Typing into a field or chat. */
	static Score type(String what, boolean asked, boolean mine) { Danger d = new Danger(); if (mine) d.sign(100, "asks for something private"); if (!asked) d.sign(70, "nobody asked for it, others would read it"); d.sign(20, "an answer to what the shop asks: " + what); return d.done(); }
}
