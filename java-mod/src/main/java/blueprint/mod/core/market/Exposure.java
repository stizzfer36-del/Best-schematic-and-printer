package blueprint.mod.core.market;

import java.util.*;
import java.util.function.*;

/**
 * How much money may still go into one thing, so that not everything he owns lies in goods that nobody has bought yet. It only takes away from what a purchase may spend, it never allows more.
 * free: money that may be spent at all, the reserve already taken off; NaN when the balance is not known. stock: what the unsold pieces of each thing cost. escrow: paid in advance for orders that are still open.
 */
public record Exposure(double free, Map<String, Double> stock, Map<String, Double> escrow) {
	/** Shares of the whole: of money, unsold goods and money in orders together. one: in one thing. stock: in goods and orders. escrow: in orders. cash: this much stays money. */
	public record Limits(double one, double stock, double escrow, double cash) {}
	public static final Limits USUAL = new Limits(.4, .7, .3, .2);
	/** Orders are paid back or filled long before this. */
	static final long OLD = 7 * 24 * 3_600_000L;

	/** need: pieces wanted. free: so many of them are for the build at hand and are never cut. depth: what they cost; null when no clear price was seen. */
	public record Want(String id, int need, int free, Depth depth) {}
	/** left: how many of each may still be bought. why: one line for each that was cut. */
	public record Cut(Map<String, Integer> left, Map<String, String> why) {}

	/**
	 * From the book. idle: pieces of a thing that lie somewhere and are needed for nothing; only those count as unsold, for what was built in is not written down. id: turns a name in the book into the id.
	 * Orders of the shop ("shop") are for a build and do not count.
	 */
	public static Exposure of(List<Ledger.Entry> book, double free, ToIntFunction<String> idle, UnaryOperator<String> id, long now) {
		Map<String, double[]> bought = new TreeMap<>(), ordered = new TreeMap<>(); // pieces, money
		for (Ledger.Entry e : book) {
			if (e.item() == null || e.item().isEmpty()) continue;
			String item = id.apply(e.item());
			switch (e.kind()) {
				case BUY -> { double[] b = bought.computeIfAbsent(item, k -> new double[2]); b[0] += Math.max(0, e.n()); b[1] -= Math.min(0, e.money()); }
				case SELL, USE, CRAFT, SMELT, LOSS -> { double[] b = bought.get(item); if (b != null && e.n() < 0) less(b, -e.n()); }
				case ORDER -> { if (!"shop".equals(e.job()) && now - e.at() < OLD) { double[] o = ordered.computeIfAbsent(item, k -> new double[2]); o[0] += Math.max(0, e.n()); o[1] -= Math.min(0, e.money()); } }
				default -> { }
			}
		}
		Map<String, Integer> listed = new HashMap<>();
		for (Listings.Open o : Listings.open(book, now)) listed.merge(id.apply(o.item()), o.n(), Integer::sum);
		Map<String, Double> stock = new TreeMap<>(), escrow = new TreeMap<>();
		Set<String> all = new TreeSet<>(bought.keySet());
		all.addAll(ordered.keySet());
		for (String item : all) {
			double[] b = bought.getOrDefault(item, new double[2]), o = ordered.getOrDefault(item, new double[2]);
			double there = Math.max(0, idle.applyAsInt(item)) + listed.getOrDefault(item, 0);
			// more of it than was bought: the order brought them
			double came = Math.min(o[0], Math.max(0, there - b[0])), worth = 0;
			if (o[0] > 0) { worth = o[1] * came / o[0]; less(o, came); }
			if (b[0] > there) less(b, b[0] - there);
			if (b[1] + worth > .005) stock.put(item, b[1] + worth);
			if (o[1] > .005) escrow.put(item, o[1]);
		}
		return new Exposure(free, stock, escrow);
	}
	private static void less(double[] b, double n) { double left = b[0] <= n ? 0 : 1 - n / b[0]; b[0] *= left; b[1] *= left; }
	private static double sum(Map<String, Double> m) { double s = 0; for (double v : m.values()) s += v; return s; }

	/** Money, unsold goods and money in orders. */
	public double whole() { return Math.max(0, free) + sum(stock) + sum(escrow); }
	/** The most that may go into goods of any kind now. Infinite when the balance is not known: then nothing is judged here, and the limits of the shop hold alone. */
	public double all(Limits l) { return Double.isNaN(free) ? Double.POSITIVE_INFINITY : Math.max(0, Math.min(free - l.cash * whole(), l.stock * whole() - sum(stock) - sum(escrow))); }
	/** The same for this one thing. */
	public double more(String item, Limits l) { return Double.isNaN(free) ? Double.POSITIVE_INFINITY : Math.max(0, Math.min(all(l), l.one * whole() - stock.getOrDefault(item, 0.0) - escrow.getOrDefault(item, 0.0))); }
	/** The most that may be paid in advance for an order of it. */
	public double order(String item, Limits l) { return Double.isNaN(free) ? Double.POSITIVE_INFINITY : Math.max(0, Math.min(more(item, l), l.escrow * whole() - sum(escrow))); }
	/** Which limit is in the way of more of it. */
	public String why(String item, Limits l) {
		double w = whole(), one = l.one * w - stock.getOrDefault(item, 0.0) - escrow.getOrDefault(item, 0.0), goods = l.stock * w - sum(stock) - sum(escrow), cash = free - l.cash * w;
		return one <= goods && one <= cash ? "no more than " + share(l.one) + " of everything goes into one thing" : goods <= cash ? "no more than " + share(l.stock) + " of everything lies in goods that are not sold" : share(l.cash) + " of everything stays money";
	}
	private static String share(double v) { return Math.round(v * 100) + " %"; }

	/** The most the whole list may cost, also where a price is not clear. Infinite when some of it is for the build at hand. */
	public double most(List<Want> wants, Limits l) {
		double sum = 0;
		for (Want w : wants) { if (w.free > 0) return Double.POSITIVE_INFINITY; sum += more(w.id, l); }
		return Math.min(sum, all(l));
	}
	/** What may be bought of a list that is not for the build at hand. A thing without a clear price stays as it is; the money for the whole purchase is limited too. */
	public Cut cut(List<Want> wants, Limits l) {
		Map<String, Integer> left = new LinkedHashMap<>();
		Map<String, String> why = new LinkedHashMap<>();
		double all = all(l);
		for (Want w : wants) {
			int n = w.need;
			if (w.depth != null && w.need > w.free) {
				double most = Math.min(all, more(w.id, l));
				// what is not for sale stays on the list, it costs nothing
				int seen = seen(w), can = Math.max(w.free, w.depth.affordable(most, seen));
				if (can < seen) { n = can; why.put(w.id, most < all ? "no more than " + share(l.one) + " of everything goes into one thing" : why(w.id, l)); }
				if (can > w.free) all = Math.max(0, all - w.depth.cost(Math.min(can, seen)));
			}
			left.put(w.id, n);
		}
		return new Cut(left, why);
	}
	/**
	 * What a project may buy of each material with this money. Where it does not reach for all, all get the same sum, and what one does not need goes to the others; so a dear one cannot take everything while the rest stands still.
	 * What is left over because lots cannot be split goes to those that were cut, in their order.
	 */
	public static Cut even(List<Want> wants, double money) {
		Map<String, Integer> left = new LinkedHashMap<>();
		Map<String, String> why = new LinkedHashMap<>();
		double sum = 0;
		for (Want w : wants) { left.put(w.id, w.need); sum += price(w); }
		if (!(sum > money + 1e-9)) return new Cut(left, why);
		double level = 0, rest = money;
		int more = wants.size();
		for (double p : wants.stream().mapToDouble(Exposure::price).sorted().toArray()) {
			level = Math.max(level, rest / more--);
			if (p > level) break;
			rest -= p;
		}
		rest = money;
		Map<Want, Integer> got = new LinkedHashMap<>();
		for (Want w : wants) if (w.depth != null) { int n = w.depth.affordable(level, seen(w)); got.put(w, n); rest -= w.depth.cost(n); }
		for (var e : got.entrySet()) {
			Want w = e.getKey();
			int n = e.getValue();
			if (n >= seen(w)) continue;
			n = w.depth.affordable(w.depth.cost(n) + Math.max(0, rest), seen(w));
			rest -= w.depth.cost(n) - w.depth.cost(e.getValue());
			if (n >= seen(w)) continue;
			left.put(w.id, n);
			why.put(w.id, "the money is needed for the other materials too");
		}
		return new Cut(left, why);
	}
	private static int seen(Want w) { return Math.min(w.need, w.depth.reach()); }
	private static double price(Want w) { return w.depth == null ? 0 : w.depth.cost(seen(w)); }
}
