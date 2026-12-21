package blueprint.mod.core.market;

/** What a sale in /sell brought, told by the balance before and after it. */
public final class Takings {
	private Takings() {}
	/** A sum has to be this many steps of the balance, or it can as well be the rounding. */
	static final double STEPS = 4;

	/**
	 * before, after: the balance, below 0 or NaN when it was not seen. other: what is known to have come in meanwhile from somewhere else. step: how exactly the balance is told, 10,000 for "1.25M".
	 * 0: it brought nothing. NaN: not known, for the balance is told too roughly to see it.
	 */
	public static double seen(double before, double after, double other, double step) {
		if (!(before >= 0) || !(after >= 0)) return Double.NaN;
		double more = after - before - other;
		if (step <= 1) return Math.max(0, more);
		return more > step * STEPS ? more : Double.NaN;
	}
}
