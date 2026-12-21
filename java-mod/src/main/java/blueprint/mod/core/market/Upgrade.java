package blueprint.mod.core.market;

import java.util.Locale;

/** A better tool costs money or time once and saves some on every block that is still to be broken. */
public final class Upgrade {
	/** coins: what to pay for it, 0 when it is made. saves: seconds on the rest of the work, its own cost already taken off. */
	public record Choice(String tool, double coins, double saves, String why) {}
	private Upgrade() {}
	/**
	 * blocks: rock still to break. now, then: ticks for one block with the best tool at hand and with the new one. price: of the tool for sale, NaN when none. make: seconds to make it, everything for it included; infinite when it cannot be made.
	 * Null when it does not pay: it has to save at least half as much again as it costs, for both sides are estimates.
	 */
	public static Choice choose(String tool, double blocks, int now, int then, double price, double make, double rate, double budget) {
		double gain = blocks * (now - then) / 20.0;
		if (!(gain > 0)) return null;
		double coin = rate > 0 ? rate : Acquire.ASSUMED;
		double buy = price > 0 && price <= budget + 1e-9 ? price / coin : Double.POSITIVE_INFINITY;
		double cost = Math.min(buy, make);
		if (!(cost * 1.5 < gain)) return null;
		boolean bought = buy <= make;
		return new Choice(tool, bought ? price : 0, gain - cost, String.format(Locale.ROOT, "saves %.0f s on %.0f blocks, costs %s", gain, blocks, bought ? String.format(Locale.ROOT, "%.0f coins", price) : String.format(Locale.ROOT, "%.0f s to make", make)));
	}
}
