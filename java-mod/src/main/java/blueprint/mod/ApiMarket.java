package blueprint.mod;

import blueprint.mod.api.*;
import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.core.market.*;
import blueprint.mod.core.run.Allowance;
import blueprint.mod.shop.Shopper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.item.*;

/**
 * Prices, money and trades for plugins. Everything goes through Shop and MarketActions with their own gates; on top of that stands the limit the player set for the build.
 * Shop.remote does not book what it spends on that limit, so it is counted here (Allowance), with the whole cap until the balance after the purchase was seen.
 */
final class ApiMarket implements MarketApi, TradeApi {
	private final ApiContext c;
	/** Told when a job was started for the plugin, so that it ends with it. */
	private final Runnable started;
	ApiMarket(ApiContext c, Runnable started) { this.c = c; this.started = started; }

	// ---- prices: the pages are read in the background, they can be many ----
	private static volatile Map<String, PriceView> prices = Map.of();
	private static volatile Map<String, MarketStats.Row> rows = Map.of();
	private static String pricesFor = "";
	private static int pricesAt = -1;
	private static CompletableFuture<?> reading;
	private static String place() { var p = BlueprintMod.permission.here(); return p == null ? "" : p.id(); }
	private static void refresh() {
		String here = place();
		if (reading != null && !reading.isDone() || here.equals(pricesFor) && pricesAt == Market.pages) return;
		if (!here.equals(pricesFor)) { prices = Map.of(); rows = Map.of(); }
		pricesFor = here;
		pricesAt = Market.pages;
		reading = CompletableFuture.runAsync(() -> {
			try {
				Map<String, PriceView> m = new TreeMap<>();
				var all = MarketStats.of(Market.load(), here).rows;
				all.forEach((k, r) -> m.put(k, new PriceView(k, r.low, r.median, r.before, r.order, r.listings, r.gone, r.expired, r.hours)));
				rows = all;
				prices = Collections.unmodifiableMap(m);
			} catch (IOException | RuntimeException e) { BlueprintMod.LOG.warn("prices for plugins", e); }
		});
	}
	@Override public Map<String, PriceView> prices() { c.check(); refresh(); return prices; }
	@Override public PriceView price(String item) { return prices().get(key(item)); }
	private static String key(String item) { String k = item == null ? "" : item.trim(); return k.contains(" ") ? k : ApiKit.id(ApiKit.item(k)); } // "minecraft:diamond_pickaxe [efficiency 5]" is a key of its own
	@Override public ResaleView resale(String item) {
		c.check();
		refresh();
		var q = rows.get(key(item));
		if (q == null) return null;
		Resale r = Exposed.resales(c.mc).apply(q);
		return new ResaleView(r.item(), r.answer().name().toLowerCase(Locale.ROOT), r.why(), r.way() == null ? "" : r.way().name().toLowerCase(Locale.ROOT), r.pieces(), r.cost(), r.income(), r.chance(), r.expected());
	}
	@Override public double mostInto(String item) { c.check(); return Exposed.goods(c.mc).most(ApiKit.id(ApiKit.item(item))); }
	@Override public boolean pricesReady() { c.check(); refresh(); return reading == null || reading.isDone(); }

	// ---- money ----
	private static Allowance allowance = new Allowance(null);
	private static Path allowanceIn;
	private static Allowance.Ticket open;
	/** The purchase under way: only its own shopper can say what it cost. */
	private static Shopper before, ours;
	private static Allowance allowance() {
		if (Mind.here != null && !Mind.here.equals(allowanceIn)) { allowanceIn = Mind.here; allowance = new Allowance(Mind.here.resolve("plugin-money.json")); open = null; }
		return allowance;
	}
	private static String build() { return BlueprintMod.placement == null ? "" : Workflow.key(BlueprintMod.placement); }
	/** Once a tick: a purchase that is over gives back what it did not cost. */
	static void settle() {
		if (open == null) return;
		if (ours == null && BlueprintMod.shop.shopper() != before) ours = BlueprintMod.shop.shopper(); // the first one after the start is this purchase's
		if (BlueprintMod.printer.on()) return;
		double cost = ours == null || ours.before == null || ours.after == null ? Double.NaN : ours.before - ours.after;
		try { allowance().settle(open, cost); } catch (IOException e) { BlueprintMod.LOG.warn("plugin money: {}", e.getMessage()); }
		open = null;
		before = ours = null;
	}
	/** A build would not know of this part when it buys by itself. */
	static boolean usedLimit() { return allowance().used(build()) > 0; }
	@Override public String closed() {
		c.check();
		String no = BlueprintMod.shop.why();
		return no != null ? no : BlueprintMod.placement == null ? "no blueprint is loaded, and the limit belongs to a blueprint" : BlueprintMod.shop.limit() <= 0 ? "the player has set no limit for this build" : null;
	}
	@Override public double balance() {
		c.check();
		double known = Mind.ledger.balance();
		Shopper s = BlueprintMod.shop.shopper();
		if (s != null && s.after != null) return s.after;
		return s != null && s.balance != null ? s.balance : known;
	}
	@Override public double limitLeft() { c.check(); return BlueprintMod.placement == null ? 0 : allowance().left(build(), BlueprintMod.shop.limit(), BlueprintMod.shop.spent()); }
	@Override public List<OfferView> offers() { c.check(); return BlueprintMod.shop.list().stream().map(l -> new OfferView(l.id(), l.need(), l.can(), l.cost(), l.highest())).toList(); }
	@Override public List<String> answer() { c.check(); return MarketActions.busy() || BlueprintMod.shop.answer.isEmpty() ? List.of(MarketActions.status()) : List.copyOf(BlueprintMod.shop.answer); }
	@Override public List<ReceiptView> receipts(long sinceMillis, int most) {
		c.check();
		ApiKit.in(most, 1, 4096, "most");
		var kinds = EnumSet.of(Ledger.Kind.BUY, Ledger.Kind.SELL, Ledger.Kind.LIST, Ledger.Kind.ORDER, Ledger.Kind.CANCEL, Ledger.Kind.FEE);
		var l = Mind.ledger.since(sinceMillis).stream().filter(e -> kinds.contains(e.kind())).toList();
		return l.subList(Math.max(0, l.size() - most), l.size()).stream().map(e -> new ReceiptView(e.at(), e.kind().name().toLowerCase(Locale.ROOT), e.item(), e.n(), e.money(), e.job(), e.note())).toList();
	}
	// ---- what may go, and what listings brought ----
	/** Null: a large blueprint is still being counted. */
	private Map<String, Integer> spare() {
		c.player();
		var need = ApiBlueprint.need(c.mc);
		var later = Tasks.eachBuild(c.mc);
		if (need == null || later == null) return null;
		Map<String, Integer> plain = new LinkedHashMap<>();
		for (ItemStack s : c.player().getInventory().getNonEquipmentItems()) if (!s.isEmpty() && ApiKit.plain(s)) plain.merge(ApiKit.id(s.getItem()), s.getCount(), Integer::sum);
		Map<String, Integer> m = Surplus.of(plain, need, later.values(), id -> Mind.reserve.byOthers(null, id)); // a queued build that holds its own already counts twice: rather too little than too much is sold
		m.keySet().removeIf(id -> !Economy.sellable(id));
		return m;
	}
	@Override public Map<String, Integer> surplus() { var m = spare(); return m == null ? Map.of() : Collections.unmodifiableMap(m); }
	@Override public boolean surplusReady() { return spare() != null; }
	private static List<Exit.Offer> exits(String id, int n) {
		Double shop = null;
		boolean shut = false;
		for (Ledger.Entry e : Mind.ledger.all()) if (id.equals(e.item())) { // the latest word on /sell counts
			if (e.kind() == Ledger.Kind.SELL && "/sell".equals(e.note()) && e.n() != 0) { shop = e.money() / Math.abs(e.n()); shut = false; }
			else if (e.kind() == Ledger.Kind.LOSS && e.note() != null && e.note().contains("/sell")) shut = true;
		}
		return Exit.routes(id, n, Math.max(1, new ItemStack(ApiKit.item(id)).getMaxStackSize()), shop, shut, Market.past(place()).get(id), Fees.ASSUMED, true, System.currentTimeMillis());
	}
	@Override public List<SaleView> ways(String item, int count) {
		c.check();
		return exits(ApiKit.id(ApiKit.item(item)), ApiKit.in(count, 1, 100_000, "count")).stream().map(o -> {
			boolean here = o.route() == Exit.Route.AUCTION;
			return new SaleView(o.route().name().toLowerCase(Locale.ROOT), o.n(), o.unit(), o.net(), o.chance(), here && closed0() == null, o.route() == Exit.Route.SHOP ? o.why() + "; only the built-in ocean workflow carries it out" : o.why());
		}).toList();
	}
	private static String closed0() { return BlueprintMod.shop.why(); }
	@Override public List<ListingView> listings(long sinceMillis) {
		c.check();
		return Mind.ledger.since(sinceMillis).stream().filter(e -> e.kind() == Ledger.Kind.LIST).map(e -> new ListingView(e.at(), e.item(), Math.abs(e.n()), Proceeds.asked(e))).toList();
	}
	@Override public ProceedsView proceeds(long sinceMillis) {
		c.check();
		var t = Proceeds.since(Mind.ledger.all(), sinceMillis);
		return t == null ? null : new ProceedsView(t.before(), t.now(), t.booked(), t.asked(), t.came());
	}
	@Override public List<String> learned() { c.check(); return List.copyOf(BlueprintMod.shop.learned()); }

	// ---- inside an errand ----
	/** The purse of the build itself, as when something runs out while building. */
	@Override public Result buyForBuild(String item) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(item);
		String no = closed();
		if (no != null) return ApiKit.no(no);
		if (!BlueprintMod.shop.restock()) return ApiKit.no("buying while building is switched off");
		if (limitLeft() <= 0) return ApiKit.no("the limit for this build is used up");
		if (allowance().used(build()) > 0) return ApiKit.no("part of the limit is counted against earlier plugin purchases: use trade().buy between errands");
		int before = j.count(it);
		Item was = j.shortOf;
		int by = j.shortBy;
		boolean cared = j.caring, shopping = j.shopping;
		try {
			j.shortOf = it;
			j.shortBy = 1;
			BlueprintMod.shop.fetch(j);
		} finally { j.shortOf = was; j.shortBy = by; j.caring = cared; j.shopping = shopping; }
		int got = j.count(it) - before;
		return got > 0 ? ApiKit.ok(got, "") : ApiKit.no("nothing came; see answer()");
	}

	// ---- between errands ----
	@Override public boolean busy() { c.check(); return BlueprintMod.printer.on() || MarketActions.busy() || Tasks.running; }
	private String notNow() { String no = c.stopped(); return no != null ? no : busy() ? "something else is running" : BlueprintMod.shop.why(); }
	private Result begun(boolean ok) {
		if (ok) started.run();
		return ok ? ApiKit.ok(0, "started") : ApiKit.no(String.join(" / ", BlueprintMod.shop.answer));
	}
	private static List<Shopper.Wish> wishes(Map<String, Integer> items) {
		if (items == null || items.isEmpty()) throw new IllegalArgumentException("name at least one item");
		ApiKit.in(items.size(), 1, 54, "the number of items");
		List<Shopper.Wish> l = new ArrayList<>();
		items.forEach((id, n) -> { Item it = ApiKit.item(id); l.add(new Shopper.Wish(ApiKit.id(it), BlueprintAccounting.name(it), ApiKit.in(n == null ? 0 : n, 1, 100_000, "an amount"))); });
		return l;
	}
	/** The most that may be spent now, or why nothing may. */
	private Result room(double cap) {
		if (!(cap > 0) || Double.isInfinite(cap)) return ApiKit.no("the cap must be above 0");
		String no = closed();
		if (no != null) return ApiKit.no(no);
		double left = limitLeft(), have = balance();
		if (Double.isNaN(have)) return ApiKit.no("the balance is not known: askBalance first");
		if (left <= 0) return ApiKit.no("the limit for this build is used up");
		if (have - Economy.RESERVE <= 0) return ApiKit.no("the balance is down to the reserve");
		return null;
	}
	private boolean reserve(double cap) {
		try { open = allowance().take(build(), cap); return true; }
		catch (IOException e) { BlueprintMod.LOG.warn("plugin money: nothing is bought, the limit cannot be written: {}", e.getMessage()); return false; }
	}
	@Override public Result askBalance() { String no = notNow(); return no != null ? ApiKit.no(no) : begun(BlueprintMod.shop.remoteBalance()); }
	@Override public Result quote(Map<String, Integer> items) {
		String no = notNow();
		List<Shopper.Wish> w = wishes(items);
		return no != null ? ApiKit.no(no) : begun(BlueprintMod.shop.remote(w, false, Math.max(1, limitLeft())));
	}
	@Override public Result buy(Map<String, Integer> items, double cap) {
		String no = notNow();
		List<Shopper.Wish> w = wishes(items);
		if (no != null) return ApiKit.no(no);
		if (!Double.isNaN(BlueprintMod.shop.highest())) return ApiKit.no("the player has set a highest price for one piece, and Shop.remote does not keep to it");
		Result stop = room(cap);
		if (stop != null) return stop;
		double most = Math.min(cap, Math.min(limitLeft(), balance() - Economy.RESERVE));
		if (!reserve(most)) return ApiKit.no("the file with the limit cannot be written");
		before = BlueprintMod.shop.shopper();
		ours = null;
		Result r = begun(BlueprintMod.shop.remote(w, true, most));
		if (!r.ok()) { // nothing was started, so nothing was spent
			try { allowance().settle(open, 0); } catch (IOException e) { BlueprintMod.LOG.warn("plugin money: {}", e.getMessage()); }
			open = null;
			before = null;
		}
		return r;
	}
	@Override public Result order(String item, int amount, double priceEach) {
		String no = notNow();
		Item it = ApiKit.item(item);
		ApiKit.in(amount, 1, 100_000, "amount");
		if (no != null) return ApiKit.no(no);
		if (!BlueprintMod.shop.orders()) return ApiKit.no("the player has not allowed orders here");
		if (!priced(priceEach)) return ApiKit.no("the price must be above 0, with at most two decimals");
		if (priceEach > BlueprintMod.shop.highest()) return ApiKit.no("above the player's highest price for one piece, " + Shopper.money(BlueprintMod.shop.highest()));
		double all = amount * priceEach;
		Result stop = room(all);
		if (stop != null) return stop;
		if (all > Math.min(limitLeft(), balance() - Economy.RESERVE)) return ApiKit.no("it costs " + Shopper.money(all) + " in advance, more than is left");
		String much = Exposed.goods(c.mc).order(ApiKit.id(it), amount, all);
		if (much != null) return ApiKit.no(much);
		if (!reserve(all)) return ApiKit.no("the file with the limit cannot be written");
		open = null; // paid in advance: it stays counted, whether it is filled or not
		MarketActions.order(BlueprintAccounting.name(it), amount, priceEach);
		started.run();
		return ApiKit.ok(amount, "started");
	}
	@Override public Result list(String item, double price) {
		String no = notNow();
		Item it = ApiKit.item(item);
		if (no != null) return ApiKit.no(no);
		if (!priced(price)) return ApiKit.no("the price must be above 0, with at most two decimals");
		int stack = 0;
		for (ItemStack s : c.player().getInventory().getNonEquipmentItems()) if (stack == 0 && s.is(it) && ApiKit.plain(s)) stack = s.getCount();
		if (stack == 0) return ApiKit.no("no ordinary stack of it in the bag");
		// MarketActions takes the first ordinary stack of the auction screen, which may be a full one
		int biggest = 0;
		for (ItemStack s : c.player().getInventory().getNonEquipmentItems()) if (s.is(it) && ApiKit.plain(s)) biggest = Math.max(biggest, s.getCount());
		if (Mind.reserve.free(null, ApiKit.id(it), BlueprintAccounting.count(c.mc, it)) < biggest) return ApiKit.no("it is needed: only what is spare may be sold");
		MarketActions.ahList(ApiKit.id(it), price);
		started.run();
		return ApiKit.ok(stack, "started");
	}
	@Override public Result sellSurplus(String item) {
		String no = notNow(), only = item == null || item.isBlank() ? "" : ApiKit.id(ApiKit.item(item));
		if (no != null) return ApiKit.no(no);
		var spare = spare();
		if (spare == null) return ApiKit.no("the blueprint is still being counted: ask again");
		if (!only.isEmpty()) spare.keySet().retainAll(Set.of(only));
		if (spare.isEmpty()) return ApiKit.no(only.isEmpty() ? "nothing in the bag is to spare" : "none of it is to spare, or it is never sold");
		Exit.Offer best = null;
		int stack = 0;
		boolean priced = false;
		for (var e : spare.entrySet()) {
			int n = 0;
			for (ItemStack s : c.player().getInventory().getNonEquipmentItems()) if (!s.isEmpty() && s.getCount() <= e.getValue() && ApiKit.id(s.getItem()).equals(e.getKey()) && ApiKit.plain(s)) n = Math.max(n, s.getCount());
			for (Exit.Offer o : exits(e.getKey(), Math.max(1, n))) {
				if (o.route() != Exit.Route.AUCTION || !(o.net() > 0)) continue;
				priced = true;
				if (n > 0 && (best == null || o.worth() > best.worth())) { best = o; stack = n; }
			}
		}
		if (best == null) return ApiKit.no(priced ? "every stack of it is larger than what is to spare: split one first" : "no price was seen for it: open its page in the auction house once, then ask again");
		double price = Math.floor(best.unit() * stack * 100) / 100;
		if (price >= 100) price = Math.floor(price);
		if (!priced(price)) return ApiKit.no("it is worth too little to be listed");
		MarketActions.ahList(best.item(), price, stack);
		started.run();
		return ApiKit.ok(stack, best.item() + " for " + Shopper.money(price));
	}
	private static boolean priced(double v) { return v > 0 && v < Long.MAX_VALUE && Double.parseDouble(Sell.plain(v)) == v; }
}
