package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class SeenListingTest {
	/** So many pieces are bought in an hour at up to this price, nothing above it. */
	static Demand buys(double top, double perHour, double stands) {
		return new Demand() {
			@Override public double perHour(String id) { return perHour; }
			@Override public double chance(String id, double each, int amount, double hours) { return each > top ? 0 : Math.min(.95, perHour * hours / amount); }
			@Override public double stands() { return stands; }
		};
	}
	static Past past(double usual, Lot... lots) {
		double low = Arrays.stream(lots).mapToDouble(Lot::unit).min().orElse(0);
		return new Past("x", low, usual, usual, lots.length, 0, Double.NaN, List.of(), true, 0, List.of(lots));
	}
	public static void main(String[] a) {
		Past p = past(10, new Lot(64, 384), new Lot(64, 640), new Lot(64, 640));
		same(null, Listing.best(p, Demand.UNKNOWN, Fees.NONE, 64, 6, 0), "nothing known");
		same(null, Listing.best(null, buys(10, 100, Double.NaN), Fees.NONE, 64, 6, 0), "never seen");
		same(null, Listing.best(new Past("x", 5, 5, 0, 1, 0, Double.NaN, List.of(), false, 0), buys(10, 100, Double.NaN), Fees.NONE, 64, 6, 0), "one listing says nothing");
		var ask = Listing.best(p, buys(10, 1000, Double.NaN), Fees.NONE, 64, 6, 0);
		near(10, ask.each(), .01, "many buyers: the one silly offer is bought first, then the others and his");
		same(192, ask.ahead(), "");
		ask = Listing.best(p, buys(10, 25, Double.NaN), Fees.NONE, 64, 6, 0);
		near(9.8, ask.each(), 1e-9, "enough for two stacks: just below the crowd");
		same(64, ask.ahead(), "only the silly one before it");
		ask = Listing.best(past(10, new Lot(64, 512), new Lot(640, 6000)), buys(10, 11, Double.NaN), Fees.NONE, 64, 6, 0);
		near(8 * .98, ask.each(), 1e-9, "few buyers: only the cheapest goes");
		// the time a listing stands
		near(.95, Listing.best(past(10), buys(10, 64, Double.NaN), Fees.NONE, 64, 6, 0).chance(), 1e-9, "");
		near(.5, Listing.best(past(10), buys(10, 64, .5), Fees.NONE, 64, 6, 0).chance(), 1e-9, "it runs out after half an hour");
		// fees
		ask = Listing.best(past(10), buys(10, 640, Double.NaN), new Fees(.1, 5, true), 64, 6, 0);
		near(640 * .9 - 5, ask.net(), 1e-6, "what is left");
		same(null, Listing.best(past(10), buys(10, 640, Double.NaN), new Fees(.1, 5000, true), 64, 6, 0), "the fee eats all of it");
		// only the lowest price was kept: nobody knows how many stand above it
		ask = Listing.best(new Past("x", 9, 10, 10, 5, 0, Double.NaN, List.of(), true, 0), buys(10, 640, Double.NaN), Fees.NONE, 64, 6, 0);
		that(ask.each() < 9, "below it: " + ask.each());
		// in the choice between the ways
		var way = Exit.best(Exit.routes("x", 200, 64, 3.0, false, p, buys(10, 1000, Double.NaN), Fees.NONE, true, 0));
		same(Exit.Route.AUCTION, way.route(), "");
		near(10, way.unit(), .01, "");
		same(Exit.Route.SHOP, Exit.best(Exit.routes("x", 200, 64, 3.0, false, p, buys(10, .5, Double.NaN), Fees.NONE, true, 0)).route(), "nobody buys: the shop's sure money");
		near(6, Exit.best(Exit.routes("x", 200, 64, null, true, p, Demand.UNKNOWN, Fees.NONE, true, 0)).unit(), 1e-9, "nothing known: as before");
		done(SeenListingTest.class);
	}
}
