package blueprint.mod;

import blueprint.mod.core.market.*;
import blueprint.mod.shop.Shopper;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;

/**
 * The game side of core.market.Exposure and Resale: how much a purchase that is not for the running build may take of each thing, and whether something is worth buying to sell again (that is only told, nothing is bought for it).
 * It can only lower what a purchase may spend. As long as the balance or the needs of the build are not known nothing is lowered.
 */
final class Exposed {
	private static final Exposure.Limits LIMITS = Exposure.USUAL;
	/** Null for a purchase of a project, which only shares its money out. */
	private final Exposure book;
	/** Pieces the running build still lacks. */
	private final Map<String, Integer> free;
	/** The needs of the build and of the queue are counted. */
	private final boolean known;
	private Exposed(Exposure book, Map<String, Integer> free, boolean known) { this.book = book; this.free = free; this.known = known; }

	/** A project buys what it needs with its own money. */
	static Exposed project() { return new Exposed(null, Map.of(), true); }
	/** Anything else. On the game's thread. */
	static Exposed goods(Minecraft mc) {
		Map<String, Integer> need = ApiBlueprint.need(mc), have = Projects.all(mc);
		var later = Tasks.eachBuild(mc);
		boolean known = need != null && later != null;
		Exposure x = Exposure.of(Mind.ledger.all(), known ? money() : Double.NaN, id -> {
			int n = known ? have.getOrDefault(id, 0) - need.getOrDefault(id, 0) - Mind.reserve.byOthers(null, id) : 0;
			if (n > 0) for (var l : later.values()) n -= l.getOrDefault(id, 0);
			return n;
		}, Exposed::id, System.currentTimeMillis());
		Map<String, Integer> lacks = new HashMap<>();
		if (known) need.forEach((id, n) -> { int more = n - have.getOrDefault(id, 0); if (more > 0) lacks.put(id, more); });
		return new Exposed(x, lacks, known);
	}
	/** What may be spent, by the last balance and what was paid since; NaN when it never did. */
	private static double money() { return Mind.ledger.money() - Economy.RESERVE; }
	/** An order stands in the book under the name on the screen. */
	private static String id(String name) {
		return name.contains(":") ? name : names.computeIfAbsent(name, n -> {
			for (Item i : BuiltInRegistries.ITEM) if (BlueprintAccounting.name(i).equalsIgnoreCase(n)) return BlueprintAccounting.id(i);
			return n;
		});
	}
	private static final Map<String, String> names = new HashMap<>();

	/** The part of the list that is bought, with the prices that were just seen. say: gets a line for each thing that was cut. In a job; the balance was just read. */
	List<Shopper.Wish> cut(List<Shopper.Wish> wishes, Function<String, Quote> seen, double cap, List<String> say) {
		List<Exposure.Want> wants = wants(wishes, seen);
		Exposure.Cut c = book == null ? Exposure.even(wants, Double.isNaN(money()) ? cap : Math.min(cap, money())) : now().cut(wants, LIMITS);
		List<Shopper.Wish> l = new ArrayList<>();
		for (Shopper.Wish w : wishes) {
			int n = c.left().getOrDefault(w.id(), w.need());
			if (n > 0) l.add(new Shopper.Wish(w.id(), w.name(), Math.min(n, w.need())));
			if (c.why().containsKey(w.id())) say.add("! " + w.name() + ": only " + n + " of " + w.need() + ", " + c.why().get(w.id()));
		}
		return l;
	}
	/** The cap of the whole purchase, never more than this. */
	double cap(List<Shopper.Wish> wishes, double cap) { return book == null ? cap : Math.min(cap, now().most(wants(wishes, id -> null), LIMITS)); }
	/** With the balance as it was read last. */
	private Exposure now() { return !known ? book : new Exposure(money(), book.stock(), book.escrow()); }
	private List<Exposure.Want> wants(List<Shopper.Wish> wishes, Function<String, Quote> seen) {
		List<Exposure.Want> l = new ArrayList<>();
		for (Shopper.Wish w : wishes) {
			Quote q = seen.apply(w.id());
			l.add(new Exposure.Want(w.id(), w.need(), Math.min(w.need(), free.getOrDefault(w.id(), 0)), q == null || !q.each || q.lots.isEmpty() ? null : q.depth(w.need())));
		}
		return l;
	}
	/** The most that may go into this thing; infinite when that is not known. */
	double most(String id) { return book.more(id, LIMITS); }
	/** Why an order that costs this much in advance is too large, or null. */
	String order(String id, int n, double cost) {
		if (free.getOrDefault(id, 0) >= n || cost <= book.order(id, LIMITS)) return null;
		return "not more than " + Shopper.money(book.order(id, LIMITS)) + " may go into an order of this now: too much would lie in one thing or in goods that are not sold";
	}

	/** For the rows of the market report: each one judged with the money and the goods of now. */
	static Function<MarketStats.Row, Resale> resales(Minecraft mc) {
		Exposed x = goods(mc);
		Map<String, Double> shop = new HashMap<>();
		for (Ledger.Entry e : Mind.ledger.all()) if (e.item() != null) { // the latest word on /sell counts
			if (e.kind() == Ledger.Kind.SELL && "/sell".equals(e.note()) && e.n() != 0) shop.put(e.item(), e.money() / Math.abs(e.n()));
			else if (e.kind() == Ledger.Kind.LOSS && e.note() != null && e.note().contains("/sell")) shop.remove(e.item());
		}
		String me = mc.player == null ? "" : mc.player.getName().getString();
		double money = x.book.free();
		long at = System.currentTimeMillis();
		return q -> {
			var key = net.minecraft.resources.Identifier.tryParse(q.item.replaceAll(" \\[.*", ""));
			int stack = key == null ? 1 : Math.max(1, new ItemStack(BuiltInRegistries.ITEM.getValue(key)).getMaxStackSize());
			double may = Double.isNaN(money) ? money : Math.min(Math.max(0, money), x.most(q.item));
			return Resale.of(q.quote(me), q.plain(), Fees.ASSUMED, Mind.demand, may, 36 * stack, stack, shop.getOrDefault(q.item, 0.0), at);
		};
	}
}
