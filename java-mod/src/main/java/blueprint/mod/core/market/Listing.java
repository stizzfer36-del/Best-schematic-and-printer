package blueprint.mod.core.market;

import java.util.*;

/**
 * What to ask for a listing, so that most money really comes in: after the fees, by how likely somebody buys it before the time is over or the listing runs out, with all that stands there cheaper being bought first.
 * Knows nothing by itself: without demand that was seen there is no answer, and the caller keeps to the lowest price seen.
 */
public final class Listing {
	/** each: for one piece. net: what comes in when it is sold. chance: that it is. ahead: pieces of others that are cheaper. worth: what it brings on average, the goods that are left counted too. */
	public record Ask(double each, int n, double net, double chance, int ahead, double worth, String why) {}
	/** Money that is wanted soon, in hours. */
	public static final double SOON = 6;
	/** Goods that nobody bought are still there: worth this part of what they usually bring. */
	static final double LATER = .5;
	/** Never far below or above what it usually costs, whatever the numbers say: too cheap, and somebody buys it only to sell it again. */
	static final double LOW = .6, HIGH = 1.25;
	private Listing() {}

	/** The best price for n pieces in one listing. shop: what the server's own shop pays for one, 0 when not known. Null: not enough is known. */
	public static Ask best(Past past, Demand demand, Fees fees, int n, double hours, double shop) {
		if (past == null || demand == null || n <= 0 || !(hours > 0)) return null;
		double usual = past.typical();
		if (!(usual > 0)) return null;
		double stands = demand.stands(), time = stands > 0 ? Math.min(hours, stands) : hours;
		double left = Math.max(shop, LATER * Math.max(0, fees.net(usual * n)) / n);
		SortedSet<Double> prices = new TreeSet<>();
		for (int k = 0; k <= (HIGH - LOW) * 20 + .5; k++) prices.add(usual * Math.round(100 * LOW + 5 * k) / 100);
		for (Lot l : past.lots()) if (l.good()) prices.add(l.unit() * .98);
		if (past.low() > 0) prices.add(past.low() * .98);
		Ask best = null;
		for (double each : prices) {
			if (each < usual * LOW - 1e-9 || each > usual * HIGH + 1e-9) continue;
			int ahead = ahead(past, each);
			if (ahead < 0) continue;
			double chance = demand.chance(past.item(), each, (int) Math.min(Integer.MAX_VALUE, (long) n + ahead), time);
			if (Double.isNaN(chance)) continue;
			double net = fees.net(each * n);
			// a fixed sum for putting it up is gone either way
			double worth = chance * (net + fees.flat()) + (1 - chance) * left * n - fees.flat();
			if (net <= 0 || best != null && worth <= best.worth) continue;
			best = new Ask(each, n, net, chance, ahead, worth, String.format(Locale.ROOT, "%.0f%% likely sold within %.0f h with %d cheaper ones there", chance * 100, time, ahead));
		}
		return best;
	}
	/** Pieces that are sold before one at this price; -1: not known, for only the lowest price was seen. */
	private static int ahead(Past past, double each) {
		if (past.lots().isEmpty()) return past.listings() == 0 || past.low() <= 0 || each < past.low() ? 0 : -1;
		long n = 0;
		for (Lot l : past.lots()) if (l.good() && l.unit() <= each) n += l.shelf() ? l.stock() : l.count();
		return (int) Math.min(Integer.MAX_VALUE, n);
	}
}
