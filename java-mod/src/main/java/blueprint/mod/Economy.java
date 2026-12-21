package blueprint.mod;

import blueprint.mod.core.market.*;
import java.util.*;

/** What the autonomous workflow does next about its material: buy, craft, sell, get a better tool or gather. The numbers behind it are worked out in core.market. */
public final class Economy {
	/** Never spent. */
	public static final double RESERVE = 5_000.0;
	public enum Kind { SELL, UPGRADE, BUY, HARVEST, CRAFT, LIST }
	/** why: for the log. parts: what a CRAFT or HARVEST uses from the chests. */
	public record Task(Kind kind, String id, int amount, double cost, double unit, String why, Map<String, Integer> parts) {
		public Task(Kind kind, String id, int amount, double cost, double unit, String why) { this(kind, id, amount, cost, unit, why, Map.of()); }
	}
	/** Everything a plan looks at. What is left alone means "nothing known". */
	public static final class Scene {
		public final Acquire.Scene get = new Acquire.Scene();
		public double balance;
		/** The most the player still lets it spend here, besides the reserve. */
		public double cap = Double.POSITIVE_INFINITY;
		/** Needed for nothing at all: may be sold. sellUnit: what /sell paid for one. */
		public Map<String, Integer> surplus = Map.of();
		public Map<String, Double> sellUnit = Map.of();
		/** sellFailed: /sell does not take it. unlisted: must not be put up in the auction house (it went wrong, or enough of it stands there). */
		public Set<String> sellFailed = Set.of(), unlisted = Set.of();
		/** May put up listings here. */
		public boolean listing;
		public Fees fees = Fees.ASSUMED;
		/** What later builds need beyond what is owned, and what others are known to buy: what is left over from a craft or a stack is worth something then. */
		public Map<String, Integer> later = Map.of();
		public Demand demand = Demand.UNKNOWN;
		/** Pieces that lie on one another at most. */
		public java.util.function.ToIntFunction<String> stack = id -> 64;
		/** The next better pickaxe, or null when there is none or it was tried. */
		public Pick pick;
	}
	/** now, then: ticks for one block of rock with what there is and with the new tool. offer: the price of the plain tool, NaN when none is for sale. */
	public record Pick(String id, int now, int then, double offer) {}

	private Economy() {}

	/** Things the character gets by itself with plain tools, or makes from those. */
	static boolean gathered(String id) { return Times.gathered(id); }
	/** Income has to be measured over at least this long before it may argue for buying something that can be gathered. */
	static final double MIN_ACTIVE_SECONDS = 600;
	/** What the work really earns: everything sold, divided by all the time worked for it, not by the seconds at the sell screen. 0 until there is enough to go by. */
	static double perHour(double earned, double activeSeconds) { return earned > 0 && activeSeconds >= MIN_ACTIVE_SECONDS ? earned * 3600 / activeSeconds : 0; }

	/** Things the optimizer refuses to sell: tools, armour, food, buckets and basic crafting stock. */
	static boolean sellable(String id) {
		return !id.matches(".*(pickaxe|axe|shovel|hoe|sword|helmet|chestplate|leggings|boots|totem|bucket|bread|carrot|potato|beef|porkchop|mutton|chicken|cod|salmon|apple|cooked|_planks|_log|stick|crafting_table).*");
	}

	/** What to do, the most useful first; the workflow does the first and asks again. Empty only when nothing is missing. */
	public static List<Task> plan(Scene s) {
		List<Task> out = new ArrayList<>();
		Map<String, Integer> left = new LinkedHashMap<>();
		s.get.missing.forEach((k, v) -> { if (v != null && v > 0) left.put(k, v); });
		if (left.isEmpty()) return out;
		s.get.missing = left;
		s.get.budget = Capital.room(s.balance, RESERVE, s.cap);
		s.get.net = net(s);
		Acquire get = new Acquire(s.get);

		for (Acquire.Buy b : first(s, get)) out.add(new Task(Kind.BUY, b.item(), b.n(), b.cost(), b.cost() / b.n(), b.why()));
		if (!out.isEmpty()) return out;

		Comparator<Task> next = Comparator.comparing((Task t) -> !s.get.urgent.contains(t.id));
		// everything for it lies there: no way to go and nothing to pay
		List<Task> work = new ArrayList<>();
		for (var e : left.entrySet()) {
			var m = get.atHand(e.getKey(), e.getValue());
			if (m != null && m.getKey() > 0) work.add(new Task(Kind.CRAFT, e.getKey(), m.getKey(), 0, 0, "everything for it is in stock", m.getValue()));
		}
		work.sort(next.thenComparing(Task::id));
		if (!work.isEmpty()) return work;

		// something is worth buying and the money is not enough; where the player's limit is in the way, more money would not help
		if (!Double.isNaN(get.lacks()) && s.balance - RESERVE < s.cap) {
			Task t = sell(s, get, left);
			if (t != null) { out.add(t); return out; }
		}

		Upgrade.Choice up = upgrade(s, get, left);
		if (up != null) { out.add(new Task(Kind.UPGRADE, s.pick.id, 1, up.coins(), up.coins(), up.why())); return out; }

		Map<String, Double> times = new HashMap<>();
		for (var e : left.entrySet()) {
			Acquire.Bill b = get.plan(e.getKey(), e.getValue());
			times.put(e.getKey(), b == null ? s.get.times.gather(e.getKey(), e.getValue()) : b.seconds);
			out.add(new Task(Kind.HARVEST, e.getKey(), e.getValue(), 0, 0, "harvest/craft yourself", b == null ? Map.of() : b.use));
		}
		out.sort(next.thenComparingDouble(t -> times.get(t.id)).thenComparing(Task::id));
		return out;
	}

	private static Net net(Scene s) {
		if (s.later.isEmpty() && s.sellUnit.isEmpty() && s.get.past.isEmpty()) return Net.NONE;
		Net n = new Net();
		n.later = s.later; n.shop = s.sellUnit; n.shut = s.sellFailed; n.unlisted = s.unlisted; n.listing = s.listing; n.fees = s.fees; n.stack = s.stack; n.demand = s.demand; n.sellable = Economy::sellable;
		n.past = s.get.past; n.quotes = s.get.quotes; n.times = s.get.times; n.rate = s.get.rate; n.now = s.get.now;
		return n;
	}
	/** What to buy now. When the money does not reach for all of it, what can only be got for money goes before what merely saves time, and that waits until the rest of the first is paid. */
	private static List<Acquire.Buy> first(Scene s, Acquire get) {
		double all = 0;
		boolean saver = false;
		Map<Capital.Want, Acquire.Buy> wants = new LinkedHashMap<>();
		Map<String, Integer> got = new HashMap<>();
		for (Acquire.Buy b : get.buys()) {
			boolean must = !get.byHand(b.item());
			saver |= !must;
			all += b.cost();
			got.merge(b.forItem(), b.n(), Integer::sum);
			wants.put(new Capital.Want(b.item() + " for " + b.forItem(), b.cost(), b.saves(), 0, 0, must, b.urgent(), b.trust()), b);
		}
		List<Capital.Want> l = new ArrayList<>(wants.keySet());
		// what has to be bought too but is out of reach now; where the player's limit is in the way, saving up for it would not help
		if (saver && s.balance - RESERVE < s.cap) for (var e : s.get.missing.entrySet()) {
			String id = e.getKey();
			Quote q = s.get.blocked.contains(id) || get.plan(id, e.getValue()) != null ? null : s.get.quotes.get(id);
			if (q == null || q.lots.isEmpty()) continue;
			int had = got.getOrDefault(id, 0); // or its parts are bought now: then it is on its way
			Depth d = q.depth(Math.min(e.getValue(), Depth.MOST));
			int want = Math.min(e.getValue(), d.reach());
			if (want > had) { double more = d.cost(want) - d.cost(had); l.add(Capital.Want.must(id, more, 0)); all += more; }
		}
		if (all <= s.get.budget + 1e-9) return get.buys();
		return Capital.plan(l, s.get.budget, s.get.rate, 0).buys().stream().map(wants::get).filter(Objects::nonNull).toList();
	}

	private static final int ALL = 1 << 29;
	/** The surplus that brings most for the way that is open to it. */
	private static Task sell(Scene s, Acquire get, Map<String, Integer> missing) {
		Exit.Offer best = null;
		// what the missing things would be made of is not left over, even when the rest for them is not there yet
		Map<String, Integer> parts = new HashMap<>();
		for (var e : missing.entrySet()) {
			Acquire.Bill b = get.plan(e.getKey(), e.getValue());
			if (b != null) b.use.forEach((id, n) -> parts.merge(id, n, (x, y) -> Math.min(ALL, x + y)));
			else for (String id : Acquire.uses(List.of(e.getKey()), s.get.making)) parts.put(id, ALL); // how the rest is to be had is not known: all of it is kept
		}
		for (var e : s.surplus.entrySet()) {
			String id = e.getKey();
			int n = e.getValue() == null ? 0 : e.getValue() - parts.getOrDefault(id, 0);
			if (n <= 0 || missing.containsKey(id) || !sellable(id)) continue;
			Exit.Offer o = Exit.best(Exit.routes(id, n, s.stack.applyAsInt(id), s.sellUnit.get(id), s.sellFailed.contains(id), s.get.past.get(id), s.demand, s.fees, s.listing && !s.unlisted.contains(id), s.get.now));
			if (o == null) continue;
			// known prices first, the largest sum first; then what has to be tried, the largest stock first
			if (best == null || best.measure() && !o.measure() || best.measure() == o.measure() && (o.measure() ? n > s.surplus.get(best.item()) : o.worth() > best.worth())) best = o;
		}
		if (best == null) return null;
		return best.route() == Exit.Route.AUCTION ? new Task(Kind.LIST, best.item(), best.n(), best.unit() * best.n(), best.unit(), "list surplus: " + best.why())
			: new Task(Kind.SELL, best.item(), best.n(), best.net(), best.unit(), best.measure() ? "sell a stack of surplus to learn its price" : "sell surplus to fund materials");
	}

	private static Upgrade.Choice upgrade(Scene s, Acquire get, Map<String, Integer> left) {
		if (s.pick == null) return null;
		double blocks = 0;
		for (var e : left.entrySet()) {
			Acquire.Bill b = get.plan(e.getKey(), e.getValue());
			if (b != null) for (var g : b.gather.entrySet()) blocks += Times.rock(g.getKey()) * g.getValue();
		}
		Acquire.Bill make = get.plan(s.pick.id, 1);
		return Upgrade.choose(s.pick.id, blocks, s.pick.now, s.pick.then, s.pick.offer, make == null ? Double.POSITIVE_INFINITY : make.seconds, s.get.rate, s.get.budget);
	}

	/** The same with one lot for each thing and nothing else known. */
	public static List<Task> plan(Map<String, Integer> deficits,
			Map<String, Double> buyUnit, Map<String, Double> buyCost, Map<String, Integer> buyCan,
			Map<String, Integer> surplus, Map<String, Double> sellUnit, Set<String> sellFailed,
			double rawBalance, double perHour, Set<String> cannotGather, boolean hasDiamondPickaxe, Set<String> urgent) {
		Scene s = new Scene();
		s.get.missing = deficits;
		Map<String, Quote> quotes = new HashMap<>();
		buyCost.forEach((id, cost) -> { Integer can = buyCan.get(id); if (cost != null && can != null && buyUnit.get(id) != null) quotes.put(id, new Quote(id, List.of(new Lot(can, cost)), 0, 1, true, true, true)); });
		s.get.quotes = quotes;
		s.get.rate = Math.max(0, perHour) / 3600;
		s.get.cannot = cannotGather == null ? Set.of() : cannotGather;
		s.get.urgent = urgent == null ? Set.of() : urgent;
		s.balance = rawBalance;
		s.surplus = surplus;
		s.sellUnit = sellUnit;
		s.sellFailed = sellFailed;
		if (!hasDiamondPickaxe) s.pick = new Pick("minecraft:diamond_pickaxe", 17, 11, Double.NaN);
		return plan(s);
	}
}
