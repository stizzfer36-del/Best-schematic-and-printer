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

	/** Null when the shop may be used here, otherwise why not. */
	String closed();
	/** Null when this item was never on a page. The first call after new pages may still give the old answer; pricesReady says when. */
	PriceView price(String item);
	Map<String, PriceView> prices();
	boolean pricesReady();
	/** The last balance that was seen, NaN for none. */
	double balance();
	/** What the plugins may still spend for this build: the player's limit less what is spent and what is under way. */
	double limitLeft();
	/** The last price look or purchase. */
	List<OfferView> offers();
	List<String> answer();
	List<ReceiptView> receipts(long sinceMillis, int most);
	/** How the shop of this server works, as far as the player showed it or it was found out. */
	List<String> learned();
}
