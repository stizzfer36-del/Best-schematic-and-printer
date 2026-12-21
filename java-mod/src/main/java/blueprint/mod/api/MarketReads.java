package blueprint.mod.api;

import java.util.List;
import java.util.Map;

/** What is known about prices and money. Prices come from the pages the player or the shop opened, never from a search of its own. */
public interface MarketReads {
	/** Per piece. medianBefore: over the earlier looks. bestOrder: what the best buyer offered, 0 for none. gone: left the list before their time. hours: until gone, NaN when not known. */
	record PriceView(String item, double lowest, double median, double medianBefore, double bestOrder, int listings, int gone, int expired, double hours) {
		/** Before fees; NaN without both sides. */
		public double spread() { return bestOrder > 0 && lowest > 0 ? bestOrder - lowest : Double.NaN; }
	}
	/** can: how many the limit and the offers allow. cost: for those. */
	record OfferView(String item, int need, int can, double cost, double highestEach) {}
	/** kind: buy, sell, list, order... money: negative went out. */
	record ReceiptView(long at, String kind, String item, int count, double money, String job, String note) {}

	/** way: shop (the server's /sell), auction (a listing of one stack) or order (somebody asked for it). each: the price of one, 0 when it has to be tried. net: for count pieces after fees. chance: how likely the money comes soon. can: a plugin can start it (TradeApi.sellSurplus). */
	record SaleView(String way, int count, double each, double net, double chance, boolean can, String why) {}
	/** price: for the whole stack, 0 when it is not known. */
	record ListingView(long at, String item, int count, double price) {}
	/** otherwise: what came and went in between for other reasons, as far as it is in the books. asked: the prices of all listings since then. came: what they brought, never more than asked. */
	record ProceedsView(double before, double now, double otherwise, double asked, double came) {}
	/** Would buying it here to sell it again leave something? answer: worth, not or unknown, which is never a recommendation. way: order or auction. income: after fees. chance: how sure the money comes, NaN when not known. expected: what is left on average. */
	record ResaleView(String item, String answer, String why, String way, int pieces, double cost, double income, double chance, double expected) {}

	/**
	 * What selling one thing earned over whole cycles: getting it or its parts, the way, crafting, selling, fees. Only sold pieces count. way: gather, make, buy or "". spent: money that went into them. hours: work, NaN perHour when none is known; waited: hours a listing stood there.
	 * unsold: got and not sold. lasting: perHour if others buy no more than they were seen to. whole: the time of all of it is known, otherwise perHour is too good.
	 */
	record IncomeView(String item, String way, int sold, int sales, double money, double spent, double hours, double waited, int unsold, double perHour, double lasting, boolean whole) {}

	/** Null when the shop may be used here, otherwise why not. */
	String closed();
	/** Null when this item was never on a page. The first call after new pages may still give the old answer; pricesReady says when. */
	PriceView price(String item);
	Map<String, PriceView> prices();
	boolean pricesReady();
	/** From the pages that were seen, the money there is and what already lies unsold. It only tells, it buys nothing. Null when this item was never on a page. */
	ResaleView resale(String item);
	/** The most that may still go into this thing when it is not for the loaded blueprint, so that not all money lies in unsold goods. It comes on top of the limits, never in their place. Infinite while the balance is not known. */
	double mostInto(String item);
	/** The last balance that was seen, NaN for none. */
	double balance();
	/** What the plugins may still spend for this build: the player's limit less what is spent and what is under way. */
	double limitLeft();
	/** The last price look or purchase. */
	List<OfferView> offers();
	List<String> answer();
	List<ReceiptView> receipts(long sinceMillis, int most);
	/** What the bag holds that nothing needs and that may be sold: not the loaded blueprint, no queued build, nobody's reserve, no tools, food or basic stock. Empty while surplusReady() is false. */
	Map<String, Integer> surplus();
	/** False while a large blueprint is still being counted. */
	boolean surplusReady();
	/** The ways to turn so many of it into money, the best first. */
	List<SaleView> ways(String item, int count);
	/** The stacks this mod put up in the auction house since then, oldest first. Whether one was sold only shows in the balance: proceeds(). */
	List<ListingView> listings(long sinceMillis);
	/** Compares the balance before the first listing since then with the latest one. Null when nothing was listed, or the balance was not read both before and after: TradeApi.askBalance. */
	ProceedsView proceeds(long sinceMillis);
	/** What each kind of work earned by the sales since then, the best in an hour first. Empty when nothing was sold. */
	List<IncomeView> income(long sinceMillis);
	/** How the shop of this server works, as far as the player showed it or it was found out. */
	List<String> learned();
}
