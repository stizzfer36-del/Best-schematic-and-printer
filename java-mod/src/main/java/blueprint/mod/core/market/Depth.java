package blueprint.mod.core.market;

import java.util.*;
import java.util.function.IntToDoubleFunction;

/**
 * What any number of pieces up to the need costs, bought from the lots that were seen. Listings cannot be split, so 10 pieces may mean a stack of 64:
 * cost(10) is then the price of that stack. Worked out once for all numbers, exactly.
 */
public final class Depth {
	/** More than this is not planned in one go; the rest is planned again after buying. */
	public static final int MOST = 20_000;
	/** got: pieces that really come (more than asked when the last lot is bigger). marginal: the dearest piece in it. */
	public record Fill(int asked, int got, double cost, double marginal, List<Lot> lots) {
		/** For one of the pieces that come. */
		public double average() { return got == 0 ? 0 : cost / got; }
		/** For one of the pieces that were asked for: what is too much in the last lot counts as lost. */
		public double each() { return asked == 0 ? 0 : cost / asked; }
	}
	private record Part(Lot lot, int times, int count, double price) {}
	private final List<Part> parts = new ArrayList<>();
	private final double[] least;
	private final BitSet[] taken;

	public Depth(Collection<Lot> lots, int need) {
		long all = 0;
		int most = Math.clamp(need, 0, MOST);
		for (Lot l : lots) {
			if (l == null || !l.good()) continue;
			// a shelf is as many single lots as it can give, in bundles of 1, 2, 4... so that every number can be put together
			int left = l.shelf() ? Math.min(l.stock() / l.count(), (most + l.count() - 1) / l.count()) : 1;
			for (int k = 1; left > 0; k *= 2) {
				int n = Math.min(k, left);
				left -= n;
				parts.add(new Part(l, n, n * l.count(), n * l.price()));
				all += (long) n * l.count();
			}
		}
		int size = (int) Math.min(most, all);
		least = new double[size + 1];
		Arrays.fill(least, Double.POSITIVE_INFINITY);
		least[0] = 0;
		taken = new BitSet[parts.size()];
		for (int i = 0; i < parts.size(); i++) {
			Part p = parts.get(i);
			taken[i] = new BitSet(size + 1);
			for (int q = size; q > 0; q--) {
				double c = least[Math.max(0, q - p.count)] + p.price;
				if (c < least[q] - 1e-9) { least[q] = c; taken[i].set(q); }
			}
		}
	}
	/** The most pieces that can be had here, no more than the need. */
	public int reach() { return least.length - 1; }
	/** The least that at least q pieces cost; infinite when there are not so many. */
	public double cost(int q) { return q <= 0 ? 0 : q > reach() ? Double.POSITIVE_INFINITY : least[q]; }
	/** The most pieces that this money buys, no more than most. */
	public int affordable(double money, int most) {
		int q = Math.min(most, reach());
		while (q > 0 && least[q] > money + 1e-9) q--;
		return q;
	}
	/** How many to buy so that worth(q) - cost(q) is largest, within the money. 0 when nothing is worth its price. For the same gain the larger number. */
	public int best(IntToDoubleFunction worth, double money, int most) {
		int best = 0;
		double top = 0;
		for (int q = 1; q <= Math.min(most, reach()) && least[q] <= money + 1e-9; q++) {
			double gain = worth.applyAsDouble(q) - least[q];
			if (gain >= top - 1e-9 && gain >= 0) { best = q; top = Math.max(top, gain); }
		}
		return best;
	}
	/** How many more than q come with the lots that cost least; 0 when there are not so many for sale. */
	public int over(int q) {
		if (q <= 0 || q > reach()) return 0;
		int got = 0, left = q;
		for (int i = parts.size() - 1; i >= 0 && left > 0; i--) if (taken[i].get(left)) { got += parts.get(i).count; left = Math.max(0, left - parts.get(i).count); }
		return got - q;
	}
	/** Which lots make up the least cost for q pieces. Null when there are not so many. */
	public Fill fill(int q) {
		if (q < 0 || q > reach()) return null;
		List<Lot> l = new ArrayList<>();
		int got = 0, left = q;
		double top = 0;
		for (int i = parts.size() - 1; i >= 0 && left > 0; i--) {
			if (!taken[i].get(left)) continue;
			Part p = parts.get(i);
			for (int k = 0; k < p.times; k++) l.add(p.lot);
			got += p.count;
			top = Math.max(top, p.lot.unit());
			left = Math.max(0, left - p.count);
		}
		l.sort(Comparator.comparingDouble(Lot::unit));
		return new Fill(q, got, cost(q), top, List.copyOf(l));
	}
}
