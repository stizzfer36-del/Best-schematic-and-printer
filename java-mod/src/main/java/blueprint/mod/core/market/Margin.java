package blueprint.mod.core.market;

import java.util.*;

/**
 * What really is to be earned by buying what is for sale and giving it to open orders: whole lots only, no more than the orders still take, after the fees; pieces that are left over count as lost.
 * It says what the pages showed. Somebody else can be quicker on either side.
 */
public record Margin(int pieces, double cost, double income, List<Lot> lots) {
	public double profit() { return income - cost; }
	/** For one piece. */
	public double each() { return pieces == 0 ? 0 : profit() / pieces; }
	/** The number of pieces with the largest profit, within the money and the room in the bag; no pieces when nothing is to be earned. */
	public static Margin best(Quote quote, List<Past.Bid> orders, Fees fees, double money, int room) {
		List<Past.Bid> l = orders.stream().filter(b -> b.left() > 0 && b.price() > 0).sorted(Comparator.comparingDouble(b -> -b.price())).toList();
		long want = 0;
		for (Past.Bid b : l) want += b.left();
		int most = (int) Math.min(Math.min(want, room), Depth.MOST);
		if (most <= 0 || quote == null || quote.lots.isEmpty()) return new Margin(0, 0, 0, List.of());
		double[] in = new double[most + 1];
		int at = 0, left = l.getFirst().left();
		for (int q = 1; q <= most; q++) {
			while (left == 0) left = l.get(++at).left();
			in[q] = in[q - 1] + l.get(at).price() * (1 - fees.share());
			left--;
		}
		Depth d = quote.depth(most);
		int n = d.best(q -> in[q] - fees.flat(), money, most);
		if (n == 0) return new Margin(0, 0, 0, List.of());
		Depth.Fill f = d.fill(n);
		// a bigger last lot brings more pieces than planned: the orders take them as far as they can
		int all = Math.min(f.got(), most);
		return new Margin(all, f.cost(), in[all] - fees.flat(), f.lots());
	}
}
