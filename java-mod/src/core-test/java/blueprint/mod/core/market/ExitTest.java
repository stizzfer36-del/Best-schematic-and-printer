package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Exit.*;
import java.util.*;

public final class ExitTest {
	static Past past(double low, double usual, double hours, Past.Bid... b) { return new Past("x", low, low, usual, 5, 3, hours, List.of(b), true, 0); }
	public static void main(String[] a) {
		// 36
		Offer o = Exit.best(Exit.routes("x", 200, 64, 5.0, false, null, Fees.NONE, true, 0)); same(Route.SHOP, o.route(), "only the shop is known"); same(200, o.n(), "all at once"); near(1000, o.net(), 1e-9, "");
		o = Exit.best(Exit.routes("x", 200, 64, 5.0, false, past(20, 20, 3), Fees.ASSUMED, true, 0)); same(Route.AUCTION, o.route(), "four times the price, and they go fast"); same(64, o.n(), "one stack"); near(19.6, o.unit(), 1e-9, "just below the cheapest"); near(19.6 * 64 * .95, o.net(), 1e-6, "after the fee");
		same(Route.SHOP, Exit.best(Exit.routes("x", 200, 64, 5.0, false, past(20, 20, 3), Fees.ASSUMED, false, 0)).route(), "no more listings"); same(Route.SHOP, Exit.best(Exit.routes("x", 200, 64, 5.0, false, past(8, 8, 90), Fees.ASSUMED, true, 0)).route(), "a little more some day is not better");
		o = Exit.best(Exit.routes("x", 200, 64, null, false, past(20, 20, 3), Fees.ASSUMED, true, 0)); that(o.route() == Route.SHOP && o.measure() && o.n() == 64, "one stack finds out what the shop pays"); same(Route.AUCTION, Exit.best(Exit.routes("x", 200, 64, null, true, past(20, 20, 3), Fees.ASSUMED, true, 0)).route(), "the shop does not take it"); same(null, Exit.best(Exit.routes("x", 200, 64, null, true, null, Fees.ASSUMED, true, 0)), "no way out");
		var l = Exit.routes("x", 100, 64, 5.0, false, past(20, 20, 3, new Past.Bid(30, 60), new Past.Bid(25, 10)), Fees.NONE, true, 0); same(Route.ORDER, l.getFirst().route(), "the orders pay best"); near(60 * 30 + 10 * 25, l.getFirst().net(), 1e-9, "as many as they still take"); same(70, l.getFirst().n(), ""); that(!l.getFirst().can() && Exit.best(l).route() == Route.AUCTION, "but it cannot deliver them");
		same(0, Exit.routes("x", 0, 64, 5.0, false, null, Fees.NONE, true, 0).size(), "nothing to sell"); near(12, Exit.ask(past(1, 20, 3), 0), 1e-9, "a silly offer does not pull the price down with it"); near(19, Exit.ask(past(1, 20, 3), 2 * Past.RECENT), 1e-9, "old pages: the usual price"); near(0, Exit.ask(new Past("x", 5, 5, 0, 1, 0, Double.NaN, List.of(), false, 0), 0), 0, "one listing says nothing");
		// problem 6
		near(95, new Fees(.05, 0, true).net(100), 1e-9, ""); near(100, new Fees(.05, 0, true).gross(95), 1e-9, ""); throwing(IllegalArgumentException.class, () -> new Fees(1, 0, true), "a fee of everything");
		Quote q = new Quote("x", List.of(new Lot(64, 640), new Lot(64, 1280)), 0, 3, true, true, true); Margin m = Margin.best(q, List.of(new Past.Bid(15, 40), new Past.Bid(12, 100)), Fees.NONE, 1e9, 1000);
		same(64, m.pieces(), "the second stack costs 20 each"); near(40 * 15 + 24 * 12 - 640, m.profit(), 1e-9, "first the better order"); m = Margin.best(q, List.of(new Past.Bid(15, 40)), Fees.NONE, 1e9, 1000); same(0, m.pieces(), "40 pieces need a whole stack: 600 for 640"); same(0, Margin.best(q, List.of(new Past.Bid(10.4, 64)), new Fees(.05, 0, false), 1e9, 1000).pieces(), "4 % before the fee is a loss after it"); same(0, Margin.best(q, List.of(new Past.Bid(15, 64)), Fees.NONE, 600, 1000).pieces(), "not enough money"); same(0, Margin.best(q, List.of(), Fees.NONE, 600, 1000).pieces(), "no orders"); same(0, Margin.best(null, List.of(new Past.Bid(1, 1)), Fees.NONE, 600, 1000).pieces(), "nothing for sale");
		// 35
		Map<String, Integer> have = new TreeMap<>(Map.of("a", 100, "b", 64, "c", 10, "d", 5)); var s = Surplus.of(have, Map.of("a", 1), List.of(Map.of("b", 20), Map.of("b", 24)), id -> id.equals("d") ? 5 : 0); same(Map.of("b", 20, "c", 10), s, "a is built with, two later jobs need 44 b, d is held"); same(Map.of("a", 99, "b", 64, "c", 10), Surplus.spare(have, Map.of("a", 1), id -> id.equals("d") ? 9 : 0), "free for crafting"); same(Map.of(), Surplus.of(have, Map.of("a", 1), List.of(Map.of("b", 64, "c", 11)), id -> 99), "nothing to sell");
		// 38
		var u = Upgrade.choose("p", 4000, 17, 11, 3000, Double.POSITIVE_INFINITY, 0, 10_000); that(u != null && u.coins() == 3000, "1200 s saved for 300 s worth of money: " + u); same(null, Upgrade.choose("p", 500, 17, 11, 3000, 400, 0, 10_000), "150 s saved are not worth it"); same(null, Upgrade.choose("p", 4000, 11, 11, 1, 1, 0, 10_000), "no faster"); u = Upgrade.choose("p", 4000, 17, 11, 3000, 100, 0, 10_000); near(0, u.coins(), 0, "made in 100 s"); u = Upgrade.choose("p", 4000, 17, 11, 3000, 600, 0, 100); near(0, u.coins(), 0, "no money: made"); same(null, Upgrade.choose("p", 4000, 17, 11, Double.NaN, Double.POSITIVE_INFINITY, 0, 100), "not to be had"); same(null, Upgrade.choose("p", 4000, 17, 11, 3000, Double.POSITIVE_INFINITY, 1, 10_000), "3000 s of work for 1200 s");
		done(ExitTest.class);
	}
}
