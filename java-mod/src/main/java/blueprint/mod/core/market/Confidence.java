package blueprint.mod.core.market;

import java.util.Locale;

/** How far a quote can be believed, 0 to 1: how old it is, how much of the list was seen, whether the cheapest really came first, whether it was clear what the price is for, and whether it fits what the thing cost before. */
public record Confidence(double fresh, double cover, double order, double each, double usual) {
	/** After this time half of the trust is gone. */
	static final double HALF = 15 * 60_000.0;
	/** A price this many times above the usual one is a bad moment to buy; the same below looks like a trap or a misread. */
	public static final double SPIKE = 4;

	public double score() { return fresh * cover * order * each * usual; }

	public static Confidence of(Quote q, Past past, long now) {
		if (q == null || q.lots.isEmpty()) return new Confidence(0, 0, 0, 0, 0);
		double age = Math.max(0, now - q.at - 60_000.0);
		double fresh = Math.pow(.5, age / HALF);
		// sorted by price the first pages hold the cheap end; unsorted, a cheaper one can stand on every page that was not read
		double cover = q.end ? 1 : q.cheapest ? .95 : Math.min(.8, q.pages / (q.pages + 5.0));
		double order = q.end || q.cheapest ? 1 : .7;
		double times = past == null ? 1 : past.times(q.lowest());
		double usual = times < 1 / SPIKE ? .6 : times > SPIKE ? .7 : 1;
		return new Confidence(fresh, Math.max(.1, cover), order, q.each ? 1 : .6, usual);
	}
	public String say() {
		double s = score();
		String t = s >= .75 ? "good" : s >= .4 ? "fair" : "poor", low = "";
		double least = Math.min(Math.min(fresh, cover), Math.min(Math.min(order, each), usual));
		if (least < .9) low = least == fresh ? ", old" : least == cover ? ", few pages seen" : least == order ? ", order of the list not sure" : least == each ? ", not sure whether each or for all" : ", unlike the usual price";
		return String.format(Locale.ROOT, "%s quote (%.0f%%%s)", t, s * 100, low);
	}
}
