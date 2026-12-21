package blueprint.mod.core.market;

import blueprint.mod.core.plan.Cookbook;
import java.util.*;
import java.util.function.IntToDoubleFunction;

/**
 * How to get what is missing: buy it, buy a part of it, buy what it is made from, make it or gather it, whichever costs least when money and time are counted together.
 * Time is worth what the work was measured to earn. Things that can be got with plain tools are only ever bought by that measured income; for the choice between two ways to spend money a modest value of time is assumed until there is one.
 */
public final class Acquire {
	/** Coins a second is taken to be worth while the income is not known yet. Never a reason to buy what can be gathered. */
	public static final double ASSUMED = 10;
	private static final int DEEP = 6, POINTS = 16;

	/** Everything the decision looks at. Fields that are left alone mean "nothing known". */
	public static final class Scene {
		/** Still missing, by item. */
		public Map<String, Integer> missing = Map.of();
		/** Free for crafting: not needed for anything else. */
		public Map<String, Integer> stock = Map.of();
		public Map<String, Quote> quotes = Map.of();
		public Map<String, Past> past = Map.of();
		public Making making = Making.NONE;
		public Times times = new Times(null);
		/** Coins a second, measured over all the time worked; 0 when not known. */
		public double rate;
		/** What may be spent now. */
		public double budget;
		/** cannot: tried to get it by hand and could not. blocked: must not be bought (paid for once and it never came). uncraftable: crafting it went wrong. urgent: the next step waits for it. */
		public Set<String> cannot = Set.of(), blocked = Set.of(), uncraftable = Set.of(), urgent = Set.of();
		public long now;
		/** What pieces are worth that are left over. */
		public Net net = Net.NONE;
	}
	/** One purchase worth making. forItem: what it is for, the same as item unless it is an ingredient. saves: seconds. */
	public record Buy(String item, int n, double cost, double saves, double trust, boolean urgent, String forItem, String why) {
		/** Seconds saved for a coin, by a price that can be believed. */
		public double score() { return saves * trust / Math.max(1e-9, cost); }
	}
	/** What getting something without buying the thing itself takes. use: from the stock. */
	public static final class Bill {
		public double coins, seconds;
		public int deals;
		public final Map<String, Integer> buy = new TreeMap<>(), gather = new TreeMap<>(), use = new TreeMap<>();
		/** Made or handed back without being asked for. */
		final Map<String, Integer> over = new TreeMap<>();
		private final Map<String, Integer> stock;
		private Bill(Map<String, Integer> stock) { this.stock = new HashMap<>(stock); }
		private Bill copy() {
			Bill b = new Bill(stock);
			b.coins = coins; b.seconds = seconds; b.deals = deals;
			b.buy.putAll(buy); b.gather.putAll(gather); b.use.putAll(use); b.over.putAll(over);
			return b;
		}
		/** Everything for it is there. */
		public boolean atHand() { return buy.isEmpty() && gather.isEmpty(); }
	}
	/** money: ingredients may be bought. guess: also things nobody has shown it can gather, by the rough table. */
	private record Rule(double rate, boolean money, boolean guess, boolean gather) {}

	private final Scene s;
	/** Something would be bought if there were more money: the least that is missing for it. NaN: nothing. */
	private double lacks = Double.NaN;
	private final List<Buy> buys = new ArrayList<>();

	public Acquire(Scene scene) {
		s = scene;
		s.quotes = fair();
		s.missing.forEach((id, n) -> { if (n != null && n > 0) look(id, n); });
		together();
		buys.sort(Comparator.comparing((Buy b) -> !b.urgent).thenComparingDouble(b -> -b.score()).thenComparingDouble(Buy::cost).thenComparing(Buy::item).thenComparing(Buy::forItem));
	}
	/** Without the offers far above the usual price for things it gets by itself: one good sale makes an hour look dear, and then any price would seem right for a block of stone. When it could not get them they count again. */
	private Map<String, Quote> fair() {
		Map<String, Quote> l = new HashMap<>(s.quotes);
		l.replaceAll((id, q) -> {
			Past p = s.past.get(id);
			if (q == null || p == null || q.lots.stream().noneMatch(x -> p.times(x.unit()) > Confidence.SPIKE) || !byHand(id)) return q;
			return new Quote(q.item, q.lots.stream().filter(x -> p.times(x.unit()) <= Confidence.SPIKE).toList(), q.at, q.pages, q.end, q.cheapest, q.each);
		});
		return l;
	}
	/** What to buy now, the most useful first: what the next step waits for, then by the time it saves for each coin. All of it fits the budget, each for itself. */
	public List<Buy> buys() { return buys; }
	/** How much more money the cheapest useful purchase needs that does not fit now; NaN when money is not what is missing. */
	public double lacks() { return lacks; }

	/** It gets this by itself: with plain tools, by a recipe from such things, or because it did so before. Not when it tried and failed. */
	public boolean byHand(String id) { return hands.computeIfAbsent(id, k -> !s.cannot.contains(k) && (Times.gathered(k, s.making) || s.times.measured(k))); }
	private final Map<String, Boolean> hands = new HashMap<>();

	private double rate() { return s.rate > 0 ? s.rate : ASSUMED; }

	private void look(String id, int need) {
		Quote q = s.blocked.contains(id) ? null : s.quotes.get(id);
		int n = Math.min(need, Depth.MOST), get = 0;
		boolean mine = byHand(id);
		Rule rule = mine ? new Rule(s.rate, s.rate > 0, false, true) : new Rule(rate(), true, false, true);
		Curve other = s.cannot.contains(id) ? null : curve(id, n, rule);
		if (q != null && !q.lots.isEmpty()) {
			Depth d = q.depth(n);
			Past p = s.past.get(id);
			String why;
			if (other != null) { // the other way sets the price that is worth paying, piece by piece
				double fix = mine ? s.times.buy(1) * s.rate : 0;
				// the rest of the last stack, when it is more than all that is needed
				boolean rest = s.net != Net.NONE && rule.rate > 0 && s.net.counts(id);
				IntToDoubleFunction worth = k -> { double w = other.at(n) - other.at(n - k) - fix; return rest ? w + d.cost(k) - Net.cost(d.cost(k), s.net.worth(id, k + d.over(k) - n)) : w; };
				get = d.best(worth, s.budget, n);
				int rich = d.best(worth, Double.MAX_VALUE, n);
				if (rich > get) lack(d.cost(Math.max(1, get + 1)));
				why = mine ? "the time saved is worth more" : "cheaper than making it";
			} else if (!s.cannot.contains(id) && s.times.known(id) && p != null && d.reach() > 0 && p.times(d.fill(1).lots().getFirst().unit()) > Confidence.SPIKE) {
				why = "";  // far above its usual price, and there is another way to try first
			} else {
				get = d.affordable(s.budget, n);
				if (get < Math.min(n, d.reach())) lack(d.cost(get + 1));
				why = "cannot be gathered with plain tools";
			}
			if (get > 0) {
				Depth.Fill f = d.fill(get);
				Confidence c = Confidence.of(q, p, s.now);
				buys.add(new Buy(id, get, f.cost(), saved(id, n, get), c.score(), s.urgent.contains(id), id,
					String.format(Locale.ROOT, "%s; %d of %d, %.2f each, the last %.2f, %s", why, get, need, f.each(), f.marginal(), c.say())));
			}
		}
		int rest = n - get;
		if (rest > 0 && other != null) parts(id, rest, rule);
	}
	private void lack(double cost) { double more = cost - s.budget; if (more > 0 && !(more >= lacks)) lacks = more; }

	/** What has to be bought so that the rest can be made. As many as the money allows. */
	private void parts(String id, int n, Rule rule) {
		Bill b = bill(id, n, rule);
		if (b == null || b.buy.isEmpty()) return;
		int m = n;
		while (b != null && b.coins > s.budget + 1e-9 && m > 1) { m /= 2; b = bill(id, m, rule); }
		if (b == null || b.buy.isEmpty()) return;
		if (b.coins > s.budget + 1e-9) { lack(b.coins); return; }
		double left = rule.rate > 0 ? worth(b, id, 0) : 0;
		String over = left >= .01 ? String.format(Locale.ROOT, ", what is left over is worth %.2f", left) : "";
		for (var e : b.buy.entrySet()) {
			Quote q = s.quotes.get(e.getKey());
			Depth.Fill f = q == null ? null : q.depth(e.getValue()).fill(e.getValue());
			if (f == null) continue;
			Confidence c = Confidence.of(q, s.past.get(e.getKey()), s.now);
			buys.add(new Buy(e.getKey(), e.getValue(), f.cost(), saved(e.getKey(), e.getValue(), e.getValue()), c.score(), s.urgent.contains(id), id,
				String.format(Locale.ROOT, "for %d %s: making is cheaper than buying; %.2f each, %s%s", m, Times.bare(id), f.each(), c.say(), over)));
		}
	}
	/** The same ingredient for several things is bought in one go, as long as the money is enough. */
	private void together() {
		for (int i = 0; i < buys.size(); i++) {
			Buy a = buys.get(i);
			for (int k = buys.size() - 1; k > i; k--) {
				Buy b = buys.get(k);
				if (a.item.equals(a.forItem) || b.item.equals(b.forItem) || !a.item.equals(b.item)) continue;
				double cost = s.quotes.get(a.item).depth(a.n + b.n).cost(a.n + b.n);
				if (cost > s.budget + 1e-9) continue;
				a = new Buy(a.item, a.n + b.n, cost, a.saves + b.saves, Math.min(a.trust, b.trust), a.urgent || b.urgent, a.forItem, a.why + ", also for " + Times.bare(b.forItem));
				buys.set(i, a);
				buys.remove(k);
			}
		}
	}
	/** Seconds saved when k of n need not be got by hand any more; by the rough table where nothing better is known. */
	private double saved(String id, int n, int k) { return Math.max(0, hand(id, n) - hand(id, n - k) - s.times.buy(1)); }
	/** Seconds to get n without any money. */
	public double hand(String id, int n) {
		if (n <= 0) return 0;
		if (!s.times.known(id)) {
			Bill b = s.cannot.contains(id) ? null : bill(id, n, new Rule(0, false, true, true));
			if (b != null) return b.seconds;
		}
		return s.times.gather(id, n);
	}

	/**
	 * What to look up prices for. What would not be bought at any price is left out: looking takes time too. Also the ingredients that cannot be got by hand, for they may be cheaper than the finished thing; at most extra of these, the ones that are needed most.
	 */
	public static Map<String, Integer> asks(Scene s, int extra) {
		Map<String, Integer> l = new LinkedHashMap<>(), parts = new TreeMap<>();
		Scene plain = new Scene(); // only the questions what is made of what and what it can do by itself
		plain.making = s.making;
		plain.times = s.times;
		plain.cannot = s.cannot;
		Acquire a = new Acquire(plain);
		s.missing.forEach((id, n) -> {
			if (n == null || n <= 0) return;
			if (!s.blocked.contains(id) && (s.rate > 0 || !a.byHand(id))) l.put(id, n);
			if (!a.byHand(id) && !s.cannot.contains(id) && !s.uncraftable.contains(id)) a.leaves(id, n, parts, new ArrayDeque<>());
		});
		parts.replaceAll((id, n) -> n - s.stock.getOrDefault(id, 0));
		parts.entrySet().stream().filter(e -> e.getValue() > 0 && !s.blocked.contains(e.getKey()) && !s.missing.containsKey(e.getKey()))
			.sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(Math.max(0, extra)).forEach(e -> l.put(e.getKey(), e.getValue()));
		return l;
	}
	/** Everything these things are made from, and what that is made from. */
	public static Set<String> uses(Collection<String> ids, Making making) {
		Set<String> all = new HashSet<>();
		Deque<String> todo = new ArrayDeque<>(ids);
		while (!todo.isEmpty()) for (Making.Way w : making.ways(todo.poll())) for (String in : w.in().keySet()) if (all.add(in)) todo.add(in);
		return all;
	}
	/** Two steps down: what a thing is made of, and what that is made of. */
	private void leaves(String id, int n, Map<String, Integer> to, Deque<String> path) {
		if (path.size() >= 2 || path.contains(id)) return;
		path.push(id);
		for (Making.Way w : s.making.ways(id)) {
			int sets = (int) Math.min(Depth.MOST, (n + (long) w.yield() - 1) / w.yield());
			for (var e : w.in().entrySet()) if (!byHand(e.getKey())) { int k = (int) Math.min(Depth.MOST, (long) sets * e.getValue()); to.merge(e.getKey(), k, (x, y) -> Math.min(Depth.MOST, x + y)); leaves(e.getKey(), k, to, path); }
		}
		path.pop();
	}

	// ---- making and gathering ----
	/** Prices of getting 0 to n pieces another way than buying them, from some points in between. */
	private record Curve(int n, int[] at, double[] cost) {
		double at(int m) {
			if (m <= 0) return 0;
			int i = Arrays.binarySearch(at, m);
			if (i >= 0) return cost[i];
			i = -i - 1;
			double part = (m - at[i - 1]) / (double) (at[i] - at[i - 1]);
			return cost[i - 1] + part * (cost[i] - cost[i - 1]);
		}
	}
	private Curve curve(String id, int n, Rule rule) {
		int k = Math.min(n, POINTS);
		int[] at = new int[k + 1];
		double[] c = new double[k + 1];
		for (int i = k; i > 0; i--) { // the largest first: its prices serve the others too
			at[i] = (int) ((long) n * i / k);
			Bill b = bill(id, at[i], rule);
			if (b == null) return null;
			c[i] = net(b, rule.rate, id, n - at[i]);
		}
		for (int i = k - 1; i > 0; i--) c[i] = Math.min(c[i], c[i + 1]); // fewer never cost more: the rest is thrown away
		return new Curve(n, at, c);
	}
	/** The cheapest way to n pieces without buying the thing itself. Null when there is none that is sure enough. */
	private Bill bill(String id, int n, Rule rule) {
		Bill start = new Bill(s.stock);
		Bill b = without(id, n, start, rule, new ArrayDeque<>());
		if (b != null && !b.gather.isEmpty()) {
			int all = 0;
			for (int x : b.gather.values()) all += x;
			b.seconds += s.times.ways(all);
		}
		if (b != null) b.seconds += b.deals == 0 ? 0 : s.times.buy(b.deals);
		return b;
	}
	/** What is needed to make as many as the stock allows, at most n; null when not even one. */
	public Map.Entry<Integer, Map<String, Integer>> atHand(String id, int n) {
		if (s.cannot.contains(id) || s.uncraftable.contains(id)) return null;
		Rule rule = new Rule(0, false, false, false);
		int lo = 0, hi = Math.min(n, Depth.MOST);
		Bill best = null;
		while (lo < hi) {
			int m = (lo + hi + 1) / 2;
			Bill b = bill(id, m, rule);
			if (b != null && b.atHand()) { lo = m; best = b; } else hi = m - 1;
		}
		return best == null ? null : Map.entry(lo, best.use);
	}
	/** The way it would go now without buying the thing itself; null when nothing is known. For the order of the work, for what to fetch from the chests and for the pickaxe. */
	public Bill plan(String id, int n) { return n <= 0 ? null : bill(id, Math.min(n, Depth.MOST), new Rule(rate(), false, true, true)); }

	private double price(Bill b, Rule r) { return b == null ? Double.POSITIVE_INFINITY : r.rate > 0 ? net(b, r.rate, "", 0) : b.coins + b.seconds * 1e-6; }
	/** Money and time, less the worth of what is left over. of, still: so many of this thing are needed anyway and are not left over. */
	private double net(Bill b, double rate, String of, int still) {
		double all = b.coins + b.seconds * rate;
		return rate > 0 ? Net.cost(all, worth(b, of, still)) : all;
	}
	private double worth(Bill b, String of, int still) {
		if (s.net == Net.NONE) return 0;
		double w = 0;
		for (var e : b.over.entrySet()) w += s.net.worth(e.getKey(), e.getValue() - (e.getKey().equals(of) ? still : 0));
		for (var e : b.buy.entrySet()) if (s.net.counts(e.getKey())) w += s.net.worth(e.getKey(), s.quotes.get(e.getKey()).depth(e.getValue()).over(e.getValue()));
		return w;
	}

	/** By making or gathering. */
	private Bill without(String id, int n, Bill from, Rule rule, Deque<String> path) {
		Bill best = null;
		if (!s.cannot.contains(id) && rule.gather && (Times.gathered(id) || s.times.measured(id) || rule.guess && s.times.known(id))) {
			best = from.copy();
			best.gather.merge(id, n, Integer::sum);
			best.seconds += s.times.work(id, n);
		}
		if (path.size() >= DEEP || path.contains(id) || s.cannot.contains(id) || s.uncraftable.contains(id)) return best;
		path.push(id);
		try {
			for (Making.Way w : s.making.ways(id)) {
				if (w.in().isEmpty()) continue;
				int sets = (n + w.yield() - 1) / w.yield();
				Bill b = from.copy();
				for (var e : new TreeMap<>(w.in()).entrySet()) if (b != null) b = any(e.getKey(), sets * e.getValue(), b, rule, path);
				if (b != null && w.how() == Making.How.SMELT) b = fuel(sets, b, rule);
				if (b == null) continue;
				b.seconds += w.how() == Making.How.SMELT ? Times.SMELT * sets : Times.CRAFT * sets;
				b.stock.merge(id, sets * w.yield() - n, Integer::sum);
				if (sets * w.yield() > n) b.over.merge(id, sets * w.yield() - n, Integer::sum);
				for (var e : w.in().entrySet()) { String back = Cookbook.BACK.get(e.getKey()); if (back != null) b.over.merge(back, sets * e.getValue(), Integer::sum); }
				if (price(b, rule) < price(best, rule) - 1e-9) best = b;
			}
		} finally { path.pop(); }
		return best;
	}
	/** An ingredient: what is there, and the rest the cheapest way. */
	private Bill any(String id, int n, Bill from, Rule rule, Deque<String> path) {
		Bill b = from.copy();
		int have = Math.min(n, b.stock.getOrDefault(id, 0));
		if (have > 0) { b.stock.merge(id, -have, Integer::sum); int fresh = Math.min(have, s.stock.getOrDefault(id, 0) - b.use.getOrDefault(id, 0)); if (fresh > 0) b.use.merge(id, fresh, Integer::sum); if (have > Math.max(0, fresh)) b.over.computeIfPresent(id, (k, o) -> Math.max(0, o - have + Math.max(0, fresh))); }
		int rest = n - have;
		if (rest <= 0) return b;
		Bill best = without(id, rest, b, rule, path);
		Quote q = s.quotes.get(id);
		// by hand it costs only time: bought when the income is known, and by that
		boolean may = rule.money && q != null && !s.blocked.contains(id) && (s.rate > 0 || !byHand(id));
		if (may) {
			int had = b.buy.getOrDefault(id, 0);
			Depth d = q.depth(Math.min(Depth.MOST, had + rest));
			double c = d.cost(had + rest) - d.cost(had);
			if (Double.isFinite(c)) {
				Bill x = b.copy();
				x.buy.merge(id, rest, Integer::sum);
				x.coins += c;
				if (had == 0) x.deals++;
				if (price(x, rule) < price(best, rule) - 1e-9) best = x;
			}
		}
		return best;
	}
	private static final List<String> FUEL = List.of("minecraft:coal", "minecraft:charcoal");
	/** One piece of coal smelts eight. */
	private Bill fuel(int n, Bill from, Rule rule) {
		Bill b = from.copy();
		int need = (n + 7) / 8;
		for (String f : FUEL) {
			int have = Math.min(need, b.stock.getOrDefault(f, 0));
			if (have <= 0) continue;
			b.stock.merge(f, -have, Integer::sum);
			b.use.merge(f, have, Integer::sum);
			need -= have;
		}
		if (need <= 0) return b;
		if (!rule.gather) return null;
		// wood burns as well: fuel is always to be had
		b.seconds += s.times.work(FUEL.getFirst(), need);
		b.gather.merge(FUEL.getFirst(), need, Integer::sum);
		Quote q = s.quotes.get(FUEL.getFirst());
		if (rule.money && q != null && !s.blocked.contains(FUEL.getFirst())) {
			// on top of the coal that is bought already; the first piece of it is a purchase of its own
			int had = b.buy.getOrDefault(FUEL.getFirst(), 0);
			Depth d = q.depth(Math.min(Depth.MOST, had + need));
			double c = d.cost(had + need) - d.cost(had), deal = had == 0 ? s.times.buy(1) : 0;
			double way = b.gather.size() == 1 && b.gather.get(FUEL.getFirst()) == need ? s.times.ways(need) : 0; // going out for nothing but coal
			if (Double.isFinite(c) && c + deal * rule.rate < (s.times.work(FUEL.getFirst(), need) + way) * rule.rate) {
				b = b.copy();
				b.gather.merge(FUEL.getFirst(), -need, Integer::sum);
				b.gather.remove(FUEL.getFirst(), 0);
				b.seconds -= s.times.work(FUEL.getFirst(), need);
				b.buy.merge(FUEL.getFirst(), need, Integer::sum);
				if (had == 0) b.deals++;
				b.coins += c;
			}
		}
		return b;
	}
}
