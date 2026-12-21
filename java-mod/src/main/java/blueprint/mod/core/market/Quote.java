package blueprint.mod.core.market;

import java.util.*;

/**
 * What was for sale of one thing at the last look, and how good the look was.
 * pages: how many were read. end: the last page was seen. cheapest: the list was surely sorted cheapest first. each: it was clear whether a price is for one piece or for the whole lot.
 */
public final class Quote {
	public final String item;
	public final List<Lot> lots;
	public final long at;
	public final int pages;
	public final boolean end, cheapest, each;
	private transient Depth depth;
	private transient int depthFor = -1;

	public Quote(String item, List<Lot> lots, long at, int pages, boolean end, boolean cheapest, boolean each) {
		this.item = item;
		this.lots = lots.stream().filter(Lot::good).sorted(Comparator.comparingDouble(Lot::unit)).toList();
		this.at = at;
		this.pages = pages;
		this.end = end;
		this.cheapest = cheapest;
		this.each = each;
	}
	/** The costs for every number up to this need or beyond. Kept, for it is asked for again and again while planning. */
	public Depth depth(int need) {
		if (depth == null || depthFor < need) { depth = new Depth(lots, need); depthFor = need; }
		return depth;
	}
	public double lowest() { return lots.isEmpty() ? Double.NaN : lots.getFirst().unit(); }
	public int count() { long n = 0; for (Lot l : lots) n += l.shelf() ? l.stock() : l.count(); return (int) Math.min(n, Integer.MAX_VALUE); }
}
