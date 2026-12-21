package blueprint.mod.core.market;

import java.util.*;
import java.util.function.*;

/**
 * What a way to get something really costs: its price and time, less what the pieces are worth that are left over (a craft that gives sixteen when one is needed, the rest of a stack, the empty bucket).
 * A leftover that a later build needs is worth what getting it then would cost; of the rest only what a sale would bring, after fees and by how likely it is. What nobody needs and nobody is known to buy is worth nothing.
 */
public final class Net {
	/** Nothing is worth anything: every way costs its full price. */
	public static final Net NONE = new Net();
	/** What is left over never pays for more than this share of a way: the money for it goes out first, and the sale may fail. So nothing ever looks free or is made only for its leftovers. */
	static final double MOST = .9;
	/** A listing should be gone within this time to count, in hours. */
	static final double SOON = 24;

	// all of this is set before the first question: answers are kept
	/** What later builds need beyond what is owned. */
	public Map<String, Integer> later = Map.of();
	/** shop: what /sell paid for one. shut: /sell does not take it. unlisted: must not be put up. */
	public Map<String, Double> shop = Map.of();
	public Set<String> shut = Set.of(), unlisted = Set.of();
	public Map<String, Past> past = Map.of();
	public Map<String, Quote> quotes = Map.of();
	public Fees fees = Fees.ASSUMED;
	/** May put up listings here. */
	public boolean listing;
	public Predicate<String> sellable = id -> true;
	public ToIntFunction<String> stack = id -> 64;
	public Demand demand = Demand.UNKNOWN;
	/** With a rate (coins a second) also a thing without any price is worth the time to gather it, when that is known. */
	public Times times;
	public double rate;
	public long now;

	/** For one piece: need: when it is needed later. ask and chance: of a listing. */
	private record Each(double need, double shop, double ask, double chance) {}
	private final Map<String, Each> known = new HashMap<>();

	private Each each(String id) {
		return known.computeIfAbsent(id, k -> {
			Past p = past.get(k);
			double sell = 0, ask = 0, chance = 0;
			if (sellable.test(k)) {
				Double paid = shop.get(k);
				if (paid != null && paid > 0 && !shut.contains(k)) sell = paid;
				if (listing && p != null && !unlisted.contains(k)) {
					ask = Exit.ask(p, now);
					double seen = ask > 0 ? demand.chance(k, ask, Math.max(1, stack.applyAsInt(k)), SOON) : 0;
					chance = Double.isNaN(seen) ? Exit.chance(p) : Math.clamp(seen, 0, 1);
				}
			}
			double need = Double.POSITIVE_INFINITY;
			Quote q = quotes.get(k);
			if (q != null && q.lowest() > 0) need = q.lowest();
			if (p != null && p.typical() > 0) need = Math.min(need, p.typical());
			if (times != null && rate > 0 && (Times.gathered(k) || times.measured(k))) need = Math.min(need, times.work(k, 1) * rate);
			return new Each(Double.isInfinite(need) ? 0 : need, sell, ask, chance);
		});
	}
	/** What so many left over are worth. One listing holds one stack, more is not counted on. */
	public double worth(String id, int n) {
		if (n <= 0) return 0;
		Each e = each(id);
		int keep = Math.min(n, Math.max(0, later.getOrDefault(id, 0))), rest = n - keep;
		double sold = sold(e, id, rest);
		return keep == 0 ? sold : Math.max(keep * e.need + sold, sold(e, id, n));
	}
	private double sold(Each e, String id, int n) {
		if (n <= 0) return 0;
		double list = e.ask <= 0 || e.chance <= 0 ? 0 : Math.max(0, fees.net(e.ask * Math.min(n, Math.max(1, stack.applyAsInt(id))))) * e.chance;
		return Math.max(e.shop * n, list);
	}
	/** Some worth is known of it at all. */
	boolean counts(String id) { Each e = each(id); return e.shop > 0 || e.ask > 0 && e.chance > 0 || e.need > 0 && later.getOrDefault(id, 0) > 0; }
	/** Everything that is left over together. */
	public double worth(Map<String, Integer> left) { double sum = 0; for (var e : left.entrySet()) sum += worth(e.getKey(), e.getValue()); return sum; }
	/** The cost less the worth of what is left over. */
	public static double cost(double gross, double worth) { return gross - Math.min(Math.max(0, worth), MOST * Math.max(0, gross)); }
}
