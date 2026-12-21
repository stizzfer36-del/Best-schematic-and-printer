package blueprint.mod.core.market;

import java.util.List;

/**
 * What the market pages saved over time say about one thing; prices are for one piece, 0 when unknown.
 * low, median: of the listings that stand there. usual: the middle price of the looks before. hours: middle time until a new listing was gone, NaN when never seen. gone: listings that went (sold or taken down).
 * orders: the open orders, the best paid first. whole: every page was seen at least once. at: when it was last seen. lots: the listings of the last look, empty when they were not kept.
 */
public record Past(String item, double low, double median, double usual, int listings, int gone, double hours, List<Bid> orders, boolean whole, long at, List<Lot> lots) {
	/** Somebody wants left more pieces and pays this for one. */
	public record Bid(double price, int left) {}
	public static final long RECENT = 60 * 60_000L;
	public Past { orders = List.copyOf(orders); lots = List.copyOf(lots); }
	public Past(String item, double low, double median, double usual, int listings, int gone, double hours, List<Bid> orders, boolean whole, long at) { this(item, low, median, usual, listings, gone, hours, orders, whole, at, List.of()); }
	/** The price this thing usually has: from the looks before, or else the middle of what stands there now, when that is more than a listing or two. 0 when there is nothing to go by. */
	public double typical() { return usual > 0 ? usual : listings >= 3 ? median : 0; }
	/** How many times the usual price this is; 1 when nothing is known. */
	public double times(double unit) { double t = typical(); return t > 0 && unit > 0 ? unit / t : 1; }
	public boolean recent(long now) { return now - at <= RECENT; }
}
