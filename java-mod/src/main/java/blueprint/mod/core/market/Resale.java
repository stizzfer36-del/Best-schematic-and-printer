package blueprint.mod.core.market;

import java.util.*;
import java.util.regex.*;

/**
 * Whether buying a thing here to sell it again would really leave something: the same kind of thing, whole lots, no more than somebody takes, after the fees, and with the chance that nobody buys it.
 * It only says so, it buys nothing. chance: how sure the money comes, NaN when nobody knows. expected: what is left on average, with the pieces that stay behind at what the server's shop pays for them.
 */
public record Resale(String item, Answer answer, String why, Exit.Route way, int pieces, double cost, double income, double chance, double expected) {
	/** UNKNOWN is never a recommendation. */
	public enum Answer { WORTH, NOT, UNKNOWN }
	/** An open order may be filled by somebody else first. */
	static final double ORDER = .9;
	/** Below this chance to sell within a day the goods most likely stay. */
	static final double SURE = .5;
	/** The least that has to be left, as a share of the money put in: prices move while he shops. */
	static final double LEAST = .05;
	/** Somebody who pays so many times the usual price wants something that the page does not show plainly. */
	static final double ODD = 3;
	private static final double HOURS = 24;

	public double profit() { return income - cost; }
	/** In short lines for the screen, no longer than most letters each where the words allow it. */
	public List<String> lines(int most) {
		List<String> l = new ArrayList<>();
		StringBuilder b = new StringBuilder("Buy to sell again: " + switch (answer) { case WORTH -> "yes"; case NOT -> "no"; case UNKNOWN -> "not known"; } + ".");
		for (String w : why.split(" ")) {
			if (b.length() + 1 + w.length() > most) { l.add(b.toString()); b.setLength(0); }
			if (!b.isEmpty()) b.append(' ');
			b.append(w);
		}
		l.add(b.toString());
		return l;
	}
	private static Resale no(String item, String why) { return new Resale(item, Answer.NOT, why, null, 0, 0, 0, Double.NaN, 0); }
	private static Resale open(String item, String why) { return new Resale(item, Answer.UNKNOWN, why, null, 0, 0, 0, Double.NaN, Double.NaN); }

	private static final Pattern KIND = Pattern.compile("(?<!!)(?:minecraft:)?\\b(damage|container|bundle_contents|charged_projectiles|trim|dyed_color|banner_patterns|base_color|pot_decorations|written_book_content|writable_book_content|profile|fireworks|firework_explosion|map_id|instrument|block_state|block_entity_data|entity_data|bucket_entity_data|suspicious_stew_effects|bees)\\s*=");
	/** What makes a thing another one than the plain one, out of its saved components: worn, filled, dyed... "" for a plain one. Names and lines that a market puts on it do not count, and enchantments and potions are in the name of the thing already. */
	public static String variant(String components) {
		if (components == null || components.isEmpty()) return "";
		Set<String> s = new TreeSet<>();
		Matcher m = KIND.matcher(components);
		while (m.find()) s.add(m.group(1));
		return String.join(" ", s);
	}

	/**
	 * from: what is for sale. to: what the pages say about selling the same. money: the most that may go into it, NaN when the balance is not known. room: pieces the bag still takes. stack: how many lie on one another.
	 * shop: what the server's own shop surely pays for one, 0 when not known.
	 */
	public static Resale of(Quote from, Past to, Fees fees, Demand demand, double money, int room, int stack, double shop, long now) {
		String item = from == null ? to == null ? "" : to.item() : from.item;
		if (from == null || from.lots.isEmpty()) return open(item, "none was seen for sale");
		if (to == null) return open(item, "nothing is known about selling it");
		if (!from.item.equals(to.item())) return no(item, "what is wanted is " + to.item() + ", not the same thing");
		if (!from.each) return open(item, "it is not clear whether the price is for one or for all");
		if (now - from.at > Past.RECENT || !to.recent(now)) return open(item, "the pages are older than an hour");
		if (Double.isNaN(money)) return open(item, "the balance is not known");
		if (room <= 0) return no(item, "no room in the bag");
		int most = (int) Math.min(Math.min(room, from.count()), Depth.MOST);
		if (from.depth(most).affordable(money, most) == 0) return no(item, "no lot is within the money that may go into it");
		double back = Math.max(0, shop);
		Resale order = orders(from, to, fees, money, most, back), list = listing(from, to, fees, demand, money, most, Math.max(1, stack), back, now);
		if (order.answer == Answer.WORTH && list.answer == Answer.WORTH) return order.expected >= list.expected ? order : list;
		for (Resale r : List.of(order, list)) if (r.answer == Answer.WORTH) return r;
		if (order.answer == Answer.UNKNOWN) return order;
		if (list.answer == Answer.UNKNOWN) return to.orders().isEmpty() ? list : new Resale(item, Answer.UNKNOWN, order.why + "; " + list.why, list.way, list.pieces, list.cost, list.income, list.chance, list.expected);
		return to.orders().isEmpty() ? list : new Resale(item, Answer.NOT, order.why + "; " + list.why, list.way, list.pieces, list.cost, list.income, list.chance, list.expected);
	}

	/** Giving it to those who asked for it. */
	private static Resale orders(Quote from, Past to, Fees fees, double money, int most, double back) {
		double top = 0;
		for (Past.Bid b : to.orders()) if (b.left() > 0) top = Math.max(top, b.price());
		if (top <= 0) return no(from.item, "nobody has asked for it");
		if (top <= from.lowest()) return no(from.item, "the best order pays no more than the cheapest one costs");
		if (to.typical() > 0 && top > ODD * to.typical()) return open(from.item, String.format(Locale.ROOT, "an order pays %.1f times the usual price: look at it yourself, it may want something special", top / to.typical()));
		Margin m = Margin.best(from, to.orders(), fees, money, most);
		if (m.pieces() == 0) return no(from.item, String.format(Locale.ROOT, "the best order pays %s more for one, but whole lots, the fee and what the orders still take leave nothing", n(top - from.lowest())));
		double expected = ORDER * m.income() + (1 - ORDER) * back * m.pieces() - m.cost();
		boolean worth = expected >= LEAST * m.cost();
		String why = String.format(Locale.ROOT, "%d for %s, the open orders pay %s after the fee%s", m.pieces(), n(m.cost()), n(m.income()), fees.known() ? "" : " as assumed");
		return new Resale(from.item, worth ? Answer.WORTH : Answer.NOT, why + (worth ? ". Somebody can be quicker; delivering is up to the player" : ": too little for the risk that somebody is quicker"), Exit.Route.ORDER, m.pieces(), m.cost(), m.income(), ORDER, expected);
	}

	/** Putting it up again. The price is that of the cheapest one that then still stands there, and never above the usual one. */
	private static Resale listing(Quote from, Past to, Fees fees, Demand demand, double money, int most, int stack, double back, long now) {
		double usual = to.typical();
		if (usual <= 0) return open(from.item, "the usual price is not known");
		Resale best = null, blind = null;
		double cost = 0;
		int n = 0;
		for (int i = 0; i < from.lots.size(); i++) {
			Lot l = from.lots.get(i);
			if (l.shelf()) break; // a shop that never runs out sets the price: nobody pays more than there
			cost += l.price();
			n += l.count();
			if (cost > money || n > most) break;
			double next = i + 1 < from.lots.size() ? from.lots.get(i + 1).unit() : Double.POSITIVE_INFINITY;
			double unit = Math.min(next * .98, usual * .95);
			double income = n * unit * (1 - fees.share()) - fees.flat() * ((n + stack - 1) / stack);
			if (income - cost < LEAST * cost) continue;
			double chance = demand.chance(from.item, unit, n, HOURS);
			if (Double.isNaN(chance)) { if (blind == null) blind = new Resale(from.item, Answer.UNKNOWN, String.format(Locale.ROOT, "%d for %s would bring %s, but how surely it sells is not known", n, n(cost), n(income)), Exit.Route.AUCTION, n, cost, income, Double.NaN, Double.NaN); continue; }
			double expected = chance * income + (1 - chance) * back * n - cost;
			boolean worth = chance >= SURE && expected >= LEAST * cost;
			Resale r = new Resale(from.item, worth ? Answer.WORTH : Answer.NOT, String.format(Locale.ROOT, "%d for %s, at %s each they bring %s after the fee%s, sold within a day with %.0f %%", n, n(cost), n(unit), n(income), fees.known() ? "" : " as assumed", chance * 100) + (worth ? "" : ": the risk to keep them is too high"), Exit.Route.AUCTION, n, cost, income, chance, expected);
			if (best == null || worth && best.answer != Answer.WORTH || worth == (best.answer == Answer.WORTH) && expected > best.expected) best = r;
		}
		if (best != null && best.answer == Answer.WORTH) return best;
		if (blind != null) return blind;
		return best != null ? best : no(from.item, "at the price it can be put up for again nothing is left after the fee");
	}
	private static String n(double v) { return v >= 100 ? String.format(Locale.ROOT, "%,.0f", v) : String.format(Locale.ROOT, "%.2f", v); }
}
