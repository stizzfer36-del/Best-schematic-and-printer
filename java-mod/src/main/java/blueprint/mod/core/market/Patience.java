package blueprint.mod.core.market;

import blueprint.mod.core.run.Score;
import java.util.*;

/**
 * Buy it now, or order it for less and do other work until it comes. An order is paid in advance and nothing here can take it back, so it has to be much cheaper or very sure:
 * when it does not come in time, the thing is bought all the same and the money of the order lies there. As long as nobody knows how fast such orders are filled, it is bought at once.
 */
public final class Patience {
	/** Everything it looks at. now: price of buying all of it now. each: what the order would offer for one. hours: other work there is until it is needed. free: money that may be spent. others: what the other purchases of this plan cost. rate: coins a second. trade: seconds for one visit to the shop. */
	public record Ask(String item, int n, double now, double each, double hours, double chance, double free, double others, double rate, double trade) {}
	public record Choice(boolean order, String why) {}
	/** Less other work than this is no reason to order. */
	static final double LEAST = .25;
	private Patience() {}

	public static Choice choose(Ask a) {
		double all = a.each * a.n;
		if (a.n <= 0 || !(a.each > 0) || !Double.isFinite(a.now)) return new Choice(false, "no price for an order");
		if (Double.isNaN(a.chance)) return new Choice(false, "nobody knows how fast orders for it are filled");
		if (!(a.hours >= LEAST)) return new Choice(false, "it is needed soon");
		// the money is tied up until it comes: if it does not, there must be enough to buy it after all
		if (!(all + a.now + a.others <= a.free)) return new Choice(false, "the money is not enough to wait with some of it tied up");
		// both bring the same thing; an order that fails brings nothing in time
		var now = new Score.Option("buy now", a.now, a.now, a.trade, 1, 0);
		var later = new Score.Option("order", a.now, all, 2 * a.trade, a.chance, 0); // placing it and fetching it
		List<Score.Rated> l = Score.rank(List.of(now, later), Math.max(0, a.rate) * 3600);
		return new Choice(l.getFirst().option() == later, l.getFirst().why() + "; " + l.getLast().why());
	}

	/** What to offer for one so that the order is served first and still saves something; NaN when there is no such price. bid: the best that others offer, 0 when none is known. lowest: the cheapest one for sale. */
	public static double offer(double bid, double lowest) {
		if (!(lowest > 0)) return Double.NaN;
		double p = Math.max(bid > 0 ? bid * 1.01 : 0, lowest * .85), step = p >= 20 ? 1 : .01;
		p = Math.round(Math.ceil(p / step - 1e-9) * step * 100) / 100.0;
		return p <= lowest * .97 ? p : Double.NaN;
	}

	/**
	 * How likely all n come within these hours; NaN when nothing is known. What orders for it did here before counts first, then how many change hands here at all.
	 * Of those only a part goes to an order, the smaller the further its price lies below the cheapest listing: who sells gets more there, but has to wait for it.
	 */
	public static double chance(OrderBook.Record past, double perHour, int n, double each, double lowest, double hours) {
		if (n <= 0 || !(hours > 0)) return 0;
		double times; // how many times over it would come in that time
		if (past != null && past.filled() > 0 && past.hours() > 0) times = Math.log(2) * hours / past.hours();
		else if (perHour >= 0) times = perHour * hours / n * .5 * Math.clamp(2 * each / lowest - 1, 0, 1);
		else return Double.NaN;
		double c = 1 - Math.exp(-times);
		return past == null ? c : c * (past.filled() + 1) / (past.filled() + past.failed() + 1);
	}

	/** Hours of other work that surely lies ahead without this thing: what is got by hand anyway. */
	public static double meanwhile(Acquire.Scene s, String item) {
		double sec = 0;
		for (var e : s.missing.entrySet()) {
			String id = e.getKey();
			if (id.equals(item) || e.getValue() == null || e.getValue() <= 0 || s.cannot.contains(id)) continue;
			Quote q = s.quotes.get(id);
			if (Times.gathered(id, s.making) && (q == null || q.lots.isEmpty() || !(s.rate > 0))) sec += s.times.gather(id, e.getValue());
		}
		return sec / 3600;
	}
}
