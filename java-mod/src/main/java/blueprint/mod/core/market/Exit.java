package blueprint.mod.core.market;

import java.util.*;

/** Ways to turn something into money, compared by what is really left and how surely it comes. */
public final class Exit {
	/** SHOP: the server's own /sell. AUCTION: a listing of its own. ORDER: giving it to somebody who asked for it. */
	public enum Route { SHOP, AUCTION, ORDER }
	/** n pieces at unit each give net after fees. chance: how likely the money comes soon. can: the character knows how to do it. measure: the price is not known, one stack finds it out. */
	public record Offer(Route route, String item, int n, double unit, double net, double chance, boolean can, boolean measure, String why) {
		public double worth() { return net * chance; }
	}
	/** One listing is one stack. */
	public static final int STACK = 64;
	private Exit() {}

	/**
	 * Every way to sell n of this, the best first. shop: what /sell really paid for one, null when never tried. shopClosed: /sell did not take it. listing: the character may put up another listing here.
	 * stack: how many of it lie on one another at most.
	 */
	public static List<Offer> routes(String item, int n, int stack, Double shop, boolean shopClosed, Past past, Fees fees, boolean listing, long now) { return routes(item, n, stack, shop, shopClosed, past, Demand.UNKNOWN, fees, listing, now); }
	/** demand: what others were seen to buy; where it knows nothing, a listing goes just below the cheapest that stands there. */
	public static List<Offer> routes(String item, int n, int stack, Double shop, boolean shopClosed, Past past, Demand demand, Fees fees, boolean listing, long now) {
		List<Offer> l = new ArrayList<>();
		if (n <= 0) return l;
		if (!shopClosed && shop != null && shop > 0) l.add(new Offer(Route.SHOP, item, n, shop, shop * n, 1, true, false, "/sell paid this before"));
		if (past != null) {
			int one = Math.min(n, Math.max(1, stack));
			Listing.Ask ask = past.recent(now) ? Listing.best(past, demand, fees, one, Listing.SOON, shopClosed || shop == null ? 0 : shop) : null;
			double unit = ask(past, now);
			if (ask != null) l.add(new Offer(Route.AUCTION, item, one, ask.each(), ask.net(), ask.chance(), listing, false, ask.why()));
			else if (unit > 0) {
				double chance = chance(past);
				double net = Math.max(0, fees.net(unit * one));
				l.add(new Offer(Route.AUCTION, item, one, unit, net, chance, listing, false, String.format(Locale.ROOT, "just below the %d listings there, %s", past.listings(), Double.isNaN(past.hours()) ? "how fast they go is not known" : String.format(Locale.ROOT, "half are gone within %.1f h", past.hours()))));
			}
			int left = n;
			double sum = 0;
			for (Past.Bid b : past.orders()) { int k = Math.min(left, b.left()); if (k <= 0 || b.price() <= 0) continue; sum += k * b.price(); left -= k; }
			if (sum > 0 && past.recent(now)) l.add(new Offer(Route.ORDER, item, n - left, sum / (n - left), Math.max(0, fees.net(sum)), .9, false, false, "open orders; delivering them is up to the player"));
		}
		if (!shopClosed && (shop == null || shop <= 0)) l.add(new Offer(Route.SHOP, item, Math.min(n, Math.max(1, stack)), 0, 0, 1, true, true, "one stack shows what /sell pays"));
		l.sort(Comparator.comparing((Offer o) -> o.measure).thenComparing(o -> -perPiece(o)).thenComparing(Offer::route));
		return l;
	}
	/** A listing holds one stack and the shop takes all, so ways are compared by the piece. */
	private static double perPiece(Offer o) { return o.worth() / o.n; }
	/** The best one the character can carry out itself; null when there is none. A listing has to be clearly better than the sure money of the shop. */
	public static Offer best(List<Offer> routes) {
		Offer shop = null, list = null, ask = null;
		for (Offer o : routes) if (o.can) switch (o.route) { case SHOP -> { if (o.measure) ask = o; else shop = o; } case AUCTION -> list = o; default -> { } }
		if (shop != null) return list != null && list.net > 0 && perPiece(list) > 1.5 * perPiece(shop) ? list : shop;
		return ask != null ? ask : list != null && list.net > 0 ? list : null;
	}
	/** The price to ask for one piece: a little below the cheapest that stands there now, but never far below what it usually costs, or somebody buys it only to sell it again. 0 when too little is known. */
	public static double ask(Past past, long now) {
		double t = past.typical();
		if (t <= 0) return 0;
		if (!past.recent(now) || past.low() <= 0) return t * .95;
		return Math.max(past.low() * .98, t * .6);
	}
	/** How likely a fair listing is sold within some hours, from how earlier ones went. A listing that went can also have been taken down, so never sure. */
	public static double chance(Past past) {
		if (!Double.isNaN(past.hours())) return past.hours() <= 6 ? .8 : past.hours() <= 24 ? .6 : .3;
		return past.gone() > 0 ? .5 : .3;
	}
}
