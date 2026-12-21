package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class DepthTest {
	/** The honest way: every set of lots. */
	private static double slow(List<Lot> l, int q) {
		double best = Double.POSITIVE_INFINITY;
		for (int m = 0; m < 1 << l.size(); m++) { int n = 0; double c = 0; for (int i = 0; i < l.size(); i++) if ((m >> i & 1) != 0) { n += l.get(i).count(); c += l.get(i).price(); } if (n >= q) best = Math.min(best, c); }
		return best;
	}
	public static void main(String[] a) {
		// a stack cannot be split
		Depth d = new Depth(List.of(new Lot(64, 640), new Lot(1, 30), new Lot(1, 40), new Lot(16, 200)), 100);
		near(30, d.cost(1), 1e-9, "one piece");
		near(70, d.cost(2), 1e-9, "two single ones");
		near(200, d.cost(3), 1e-9, "for three the 16 are cheaper than anything else");
		near(640, d.cost(20), 1e-9, "20 pieces mean the whole stack");
		same(82, d.reach(), "that is all there is");
		that(Double.isInfinite(d.cost(83)), "more is not to be had");
		var f = d.fill(20);
		same(64, f.got(), "more comes than was asked for"); near(10, f.average(), 1e-9, "average of what comes"); near(32, f.each(), 1e-9, "for each piece that was needed"); near(10, f.marginal(), 1e-9, "dearest piece");
		var g = d.fill(80); near(840, g.cost(), 1e-9, "64 + 16 are just 80");
		same(null, d.fill(83), "no such number");
		same(2, d.affordable(199, 100), "money for two"); same(16, d.affordable(200, 100), "money for 16"); same(1, d.affordable(199, 1), "no more than wanted");
		// a shelf sells again and again
		Depth s = new Depth(List.of(new Lot(8, 80, true, 30), new Lot(10, 95)), 40);
		near(80, s.cost(8), 1e-9, "one from the shelf"); near(95, s.cost(9), 1e-9, "one listing"); same(34, s.reach(), "three times 8 of the 30, and the listing");
		near(175, s.cost(18), 1e-9, "both"); same(4, s.fill(34).lots().size(), "all of them");
		// what is worth it: 12 for each piece, no more than there is money
		Depth w = new Depth(List.of(new Lot(10, 100), new Lot(10, 110), new Lot(10, 130)), 30);
		same(20, w.best(q -> 12.0 * q, 1e9, 30), "the third lot is dearer than its worth"); same(10, w.best(q -> 12.0 * q, 150, 30), "no more money"); same(0, w.best(q -> 5.0 * q, 1e9, 30), "nothing is worth it");
		// a way that is saved only when all is bought
		same(30, w.best(q -> q == 30 ? 400 : 0, 1e9, 30), "all or nothing");
		same(0, new Depth(List.of(), 5).reach(), "nothing for sale"); same(0, new Depth(List.of(new Lot(0, 5), new Lot(5, Double.NaN), new Lot(3, 0)), 5).reach(), "nonsense is left out");
		Random r = new Random(3);
		for (int t = 0; t < 200; t++) {
			List<Lot> l = new ArrayList<>(); int all = 0; for (int i = 0; i < 1 + r.nextInt(8); i++) { int n = 1 + r.nextInt(12); all += n; l.add(new Lot(n, 1 + r.nextInt(100))); }
			Depth x = new Depth(l, all + 5); same(all, x.reach(), "reach");
			for (int q = 1; q <= all; q++) { near(slow(l, q), x.cost(q), 1e-6, "least cost of " + q + " from " + l); var y = x.fill(q); that(y.got() >= q, "enough comes"); near(x.cost(q), y.lots().stream().mapToDouble(Lot::price).sum(), 1e-6, "the lots make up the cost"); }
		}
		Quote q = new Quote("x", List.of(new Lot(64, 640), new Lot(64, 128)), 0, 1, true, true, true);
		near(2, q.lowest(), 1e-9, "cheapest first"); same(128, q.count(), "all pieces"); near(128, q.depth(10).cost(10), 1e-9, ""); near(768, q.depth(100).cost(100), 1e-9, "a larger need is worked out again"); near(128, q.depth(10).cost(10), 1e-9, "and serves the smaller");

		long now = 1_000_000_000L;
		Quote sorted = new Quote("x", List.of(new Lot(1, 10)), now, 3, false, true, true), few = new Quote("x", List.of(new Lot(1, 10)), now, 3, false, false, true), whole = new Quote("x", List.of(new Lot(1, 10)), now, 7, true, false, true), odd = new Quote("x", List.of(new Lot(1, 10)), now, 3, false, true, false), old = new Quote("x", List.of(new Lot(1, 10)), now - 31 * 60_000, 3, false, true, true);
		double c = Confidence.of(sorted, null, now).score();
		that(c > .9, "sorted and fresh: " + c); near(1, Confidence.of(whole, null, now).score(), 1e-9, "every page seen"); that(Confidence.of(few, null, now).score() < .5, "three pages in no order"); near(c * .6, Confidence.of(odd, null, now).score(), 1e-9, "for one or for all"); near(c / 4, Confidence.of(old, null, now).score(), 1e-9, "two half-lives");
		Past p = new Past("x", 10, 10, 100, 5, 0, Double.NaN, List.of(), true, now); that(Confidence.of(sorted, p, now).score() < c, "a tenth of the usual price is odd"); same(0.0, Confidence.of(new Quote("x", List.of(), now, 3, true, true, true), null, now).score(), "nothing for sale");
		that(Confidence.of(old, null, now).say().contains("old"), "says why");
		done(DepthTest.class);
	}
}
