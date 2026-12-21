package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import java.util.Map;

/**
 * Looking for prices, buying and selling. Each of these starts work of its own and comes back at once; call them from tick(), one at a time, while no errand runs. busy() is true until it is over, then answer() and offers() say what came of it.
 * Money: never more than the limit the player set for this build, never below the reserve that stays in the account, and only where the shop is switched on. A purchase counts against the limit as one from the shop menu does, and keeps to the highest price for one piece that the player set.
 */
public interface TradeApi extends MarketReads {
	boolean busy();
	Result askBalance();
	/** Looks for prices for these. Costs nothing. */
	Result quote(Map<String, Integer> items);
	/** Buys as many of these as cap allows. */
	Result buy(Map<String, Integer> items, double cap);
	/** Puts up a purchase order, paid in advance. Only where the player allows orders. */
	Result order(String item, int amount, double priceEach);
	/** Offers one ordinary stack of this in the auction house. Only what nobody needs. price: for the whole stack. */
	Result list(String item, double price);
	/** The same for something out of surplus(), at a price just below what stands there, worked out from the pages that were seen. item: "" for what brings most. count: the stack that is put up. */
	Result sellSurplus(String item);
}
