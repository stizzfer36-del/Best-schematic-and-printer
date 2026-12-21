package blueprint.mod.core.plan;

import blueprint.mod.core.plan.Cookbook.*;
import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * Plans everything that is to be crafted and smelted in one go: which way to make each part, out of which of the permitted ingredients, how many sets, in which order.
 * Parts that several recipes share are made once, for all of them. What one craft makes too much of is used by the next.
 */
public final class Kitchen {
	private Kitchen() {}

	/** One recipe with the ingredients chosen: grid has the item of each cell, null for an empty one. */
	public record Step(Recipe recipe, List<String> grid, int sets) {
		public String out() { return recipe.out(); }
		public int makes() { return sets * recipe.yield(); }
		/** All that this step uses up. */
		public Map<String, Integer> uses() {
			Map<String, Integer> m = new LinkedHashMap<>();
			for (String s : grid) if (s != null) m.merge(s, sets, Integer::sum);
			return m;
		}
		@Override public String toString() { return makes() + " " + out() + " from " + uses(); }
	}

	/**
	 * steps: in an order that works. raw: what must be got first, over and above the free stock. left: made or held and not used up.
	 * back: empty buckets and bottles that come back; not counted on for anything in this plan.
	 */
	public record Plan(List<Step> steps, Map<String, Integer> raw, Map<String, Integer> left, Map<String, Integer> back) {
		public boolean at(At where) { return steps.stream().anyMatch(s -> s.recipe().at() == where); }
		public int smelted() { return steps.stream().filter(s -> s.recipe().at() == At.FURNACE).mapToInt(Step::sets).sum(); }
		/** Everything is there already or can be made from what is there. */
		public boolean ready() { return raw.isEmpty(); }
	}

	/** What it costs to have one more of each item, in seconds, when nothing is in stock: got directly or made, whichever is less. */
	public static Map<String, Double> costs(Collection<String> from, Cookbook book, ToDoubleFunction<String> effort, Runnable breathe) {
		Map<String, Double> cost = new LinkedHashMap<>();
		ArrayDeque<String> open = new ArrayDeque<>(from);
		while (!open.isEmpty() && cost.size() < 4000) {
			String i = open.poll();
			if (cost.containsKey(i)) continue;
			cost.put(i, effort.applyAsDouble(i));
			breathe.run();
			for (Recipe r : book.ways(i)) for (List<String> p : r.parts().keySet()) open.addAll(p);
		}
		// recipes lead back to themselves (block and ingot): whatever got cheaper by a hundredth or more is looked at again wherever it is used
		record Way(String out, Recipe r, Map<List<String>, Integer> parts) {}
		Map<String, List<Way>> usedIn = new HashMap<>();
		ArrayDeque<Way> again = new ArrayDeque<>();
		Set<Way> waiting = Collections.newSetFromMap(new IdentityHashMap<>());
		for (String i : cost.keySet()) for (Recipe r : book.ways(i)) {
			Way w = new Way(i, r, r.parts());
			for (List<String> p : w.parts().keySet()) for (String o : p) usedIn.computeIfAbsent(o, x -> new ArrayList<>()).add(w);
			if (waiting.add(w)) again.add(w);
		}
		for (int n = 0; !again.isEmpty() && n < 400_000; n++) {
			if ((n & 1023) == 0) breathe.run();
			Way w = again.poll();
			waiting.remove(w);
			double c = book.seconds(w.r());
			for (var p : w.parts().entrySet()) {
				double least = Double.POSITIVE_INFINITY;
				for (String o : p.getKey()) least = Math.min(least, cost.getOrDefault(o, Double.POSITIVE_INFINITY));
				c += least * p.getValue();
			}
			c /= w.r().yield();
			if (!(c < cost.get(w.out()) * .99 || Double.isInfinite(cost.get(w.out())) && Double.isFinite(c))) continue;
			cost.put(w.out(), c);
			for (Way u : usedIn.getOrDefault(w.out(), List.of())) if (waiting.add(u)) again.add(u);
		}
		return cost;
	}

	/**
	 * goal: how many there should be in the end. have: all there is now. free: what of it may be used up as an ingredient (what others hold is left out).
	 * What the goal itself asks for is never used up for something else. effort: seconds to get one directly; infinite when it cannot be got.
	 */
	public static Plan plan(Map<String, Integer> goal, Map<String, Integer> have, Map<String, Integer> free, Cookbook book, ToDoubleFunction<String> effort) {
		return plan(goal, have, free, book, effort, () -> {});
	}
	public static Plan plan(Map<String, Integer> goal, Map<String, Integer> have, Map<String, Integer> free, Cookbook book, ToDoubleFunction<String> effort, Runnable breathe) {
		return new Work(goal, have, free, book, effort, breathe).plan();
	}
	public static Plan plan(Map<String, Integer> goal, Map<String, Integer> have, Cookbook book, ToDoubleFunction<String> effort) { return plan(goal, have, have, book, effort); }

	private static final class Work {
		final Map<String, Integer> goal, have;
		final Cookbook book;
		final ToDoubleFunction<String> effort;
		final Map<String, Double> cost;
		final Runnable breathe;
		/** What may still be used: stock, and what earlier steps made too much of. */
		final Map<String, Integer> pool = new HashMap<>();
		final Map<String, Integer> raw = new LinkedHashMap<>();
		/** recipe and grid -> sets, in the order they were first finished. */
		final Map<Map.Entry<Recipe, List<String>>, Integer> steps = new LinkedHashMap<>();
		/** made thing -> what it is made of, in this plan. Never has a circle. */
		final Map<String, Set<String>> madeOf = new HashMap<>();
		/** The same the other way round. */
		final Map<String, Set<String>> usedFor = new HashMap<>();
		/** Seconds to get one directly, asked only once. */
		final Map<String, Double> direct = new HashMap<>();
		private final Map<Recipe, Map<List<String>, Integer>> parts = new IdentityHashMap<>();
		/** thing -> the cheapest ingredients of its cheapest recipe; empty when it is got directly. */
		final Map<String, List<String>> lead = new HashMap<>();

		Work(Map<String, Integer> goal, Map<String, Integer> have, Map<String, Integer> free, Cookbook book, ToDoubleFunction<String> effort, Runnable breathe) {
			this.goal = goal;
			this.have = have;
			this.book = book;
			this.effort = effort;
			this.breathe = breathe;
			cost = costs(goal.keySet(), book, effort, breathe);
			free.forEach((i, n) -> {
				int all = have.getOrDefault(i, 0), spare = Math.min(n, all - goal.getOrDefault(i, 0));
				if (spare > 0) pool.put(i, spare);
			});
		}
		Plan plan() {
			for (var g : goal.entrySet()) {
				int lack = g.getValue() - have.getOrDefault(g.getKey(), 0);
				if (lack > 0) need(g.getKey(), lack);
			}
			List<Step> order = sorted();
			Map<String, Integer> back = new TreeMap<>(), left = new TreeMap<>();
			for (Step s : order) s.uses().forEach((i, n) -> {
				String b = Cookbook.BACK.get(i);
				if (b != null) back.merge(b, n, Integer::sum);
			});
			pool.forEach((i, n) -> { if (n > 0) left.put(i, n); });
			return new Plan(order, raw, left, back);
		}
		int pool(String i) { return pool.getOrDefault(i, 0); }
		double unit(String i) { return cost.getOrDefault(i, Double.POSITIVE_INFINITY); }
		Map<List<String>, Integer> parts(Recipe r) { return parts.computeIfAbsent(r, Recipe::parts); }
		double direct(String i) { return direct.computeIfAbsent(i, effort::applyAsDouble); }
		List<String> lead(String i) {
			List<String> was = lead.get(i);
			if (was != null) return was;
			double least = direct(i);
			List<String> l = List.of();
			for (Recipe r : book.ways(i)) {
				double c = book.seconds(r);
				List<String> in = new ArrayList<>();
				for (var p : parts(r).entrySet()) {
					String best = p.getKey().getFirst();
					for (String o : p.getKey()) if (unit(o) < unit(best)) best = o;
					in.add(best);
					c += unit(best) * p.getValue();
				}
				if (c / r.yield() >= least) continue;
				least = c / r.yield();
				l = in;
			}
			lead.put(i, l);
			return l;
		}
		/**
		 * Prices of ingredients while one thing is being made. What is made of that thing is no ingredient for it, and neither is it cheap for being made of it:
		 * a block of the very ingots that are wanted is no way to ingots.
		 */
		final class For {
			/** The thing itself and all that it goes into in this plan. */
			final Set<String> whole = new HashSet<>();
			private final Map<String, Boolean> leads = new HashMap<>();
			private final Map<String, Double> known = new HashMap<>();
			For(String of) {
				ArrayDeque<String> open = new ArrayDeque<>(List.of(of));
				while (!open.isEmpty()) {
					String i = open.poll();
					if (whole.add(i)) open.addAll(usedFor.getOrDefault(i, Set.of()));
				}
			}
			/** Does the usual price of i rest on the thing itself? */
			boolean leads(String i) {
				Boolean was = leads.get(i);
				if (was != null) return was;
				ArrayDeque<String> open = new ArrayDeque<>(List.of(i));
				Set<String> seen = new HashSet<>();
				while (!open.isEmpty()) {
					String x = open.poll();
					if (whole.contains(x) || leads.getOrDefault(x, false)) {
						leads.put(i, true);
						return true;
					}
					if (!leads.containsKey(x) && seen.add(x)) open.addAll(lead(x));
				}
				for (String x : seen) leads.put(x, false);
				return false;
			}
			/** Seconds for one, nothing in stock. Ways round the thing itself are followed only some recipes deep. */
			double unit(String i) { return unit(i, 4); }
			private double unit(String i, int deep) {
				if (whole.contains(i)) return Double.POSITIVE_INFINITY;
				if (!leads(i)) return Work.this.unit(i);
				Double was = known.get(i);
				if (was != null) return was;
				double least = direct(i);
				if (deep == 0) return least;
				known.put(i, least);
				for (Recipe r : book.ways(i)) {
					double c = book.seconds(r);
					for (var p : parts(r).entrySet()) {
						double one = Double.POSITIVE_INFINITY;
						for (String o : p.getKey()) if (Work.this.unit(o) < one) one = Math.min(one, unit(o, deep - 1)); // here it never costs less than usual
						c += one * p.getValue();
						if (c >= least * r.yield()) break;
					}
					least = Math.min(least, c / r.yield());
				}
				known.put(i, least);
				return least;
			}
			/** Seconds for so many sets, with their ingredients. */
			double price(Recipe r, int sets) {
				double c = book.seconds(r) * sets;
				for (var p : parts(r).entrySet()) c += price(p.getKey(), p.getValue(), sets, 1);
				return c;
			}
			/** Seconds for n of it, the stock used first: its own, and that of what it is made of (the birch log in the bag comes before the oak outside). */
			double price(String i, int n, int deep) {
				if (whole.contains(i)) return Double.POSITIVE_INFINITY;
				int lack = n - pool(i);
				if (lack <= 0) return 0;
				double least = lack * unit(i);
				if (deep > 0) for (Recipe r : book.ways(i)) {
					int sets = (lack + r.yield() - 1) / r.yield();
					double c = book.seconds(r) * sets;
					for (var p : parts(r).entrySet()) {
						c += price(p.getKey(), p.getValue(), sets, deep - 1);
						if (c >= least) break;
					}
					least = Math.min(least, c);
				}
				return least;
			}
			/** Seconds for one ingredient of so many sets, each set of one kind: all of the best kind, or what there is of every kind and only the rest of the best. */
			double price(List<String> any, int each, int sets, int deep) {
				double one = Double.POSITIVE_INFINITY;
				int there = 0, kinds = 0;
				for (String o : any) {
					one = Math.min(one, price(o, sets * each, deep));
					if (one == 0) return 0;
					int n = whole.contains(o) ? 0 : stock(o, deep) / each;
					there += n;
					if (n > 0) kinds++;
				}
				if (kinds < 2) return one;
				double c = 0, more = Double.POSITIVE_INFINITY;
				for (String o : any) {
					if (whole.contains(o)) continue;
					c += price(o, stock(o, deep) / each * each, deep);
					more = Math.min(more, unit(o));
				}
				if (there >= sets) return Math.min(one, c * sets / there);
				return Math.min(one, c + more * each * (sets - there));
			}
		}
		/** Sets for which all ingredients are in stock as they are, each of one kind. */
		int there(Recipe r, For prices) {
			int sets = 1 << 16;
			for (var p : parts(r).entrySet()) {
				int k = 0;
				for (String o : p.getKey()) if (!prices.whole.contains(o)) k = Math.max(k, pool(o) / p.getValue());
				sets = Math.min(sets, k);
			}
			return sets;
		}
		/** How many of it the stock gives: as it is, and with deep made in one step from what is there. */
		int stock(String i, int deep) {
			int n = pool(i);
			if (deep <= 0) return n;
			int most = 0;
			for (Recipe r : book.ways(i)) {
				int sets = 1 << 16;
				for (var p : parts(r).entrySet()) {
					int k = 0;
					for (String o : p.getKey()) if (!o.equals(i)) k = Math.max(k, pool(o) / p.getValue());
					sets = Math.min(sets, k);
				}
				most = Math.max(most, sets * r.yield());
			}
			return n + most;
		}
		/** Is "part" used, directly or further down, to make "whole"? */
		boolean within(String whole, String part) {
			ArrayDeque<String> open = new ArrayDeque<>(List.of(whole));
			Set<String> seen = new HashSet<>();
			while (!open.isEmpty()) {
				String i = open.poll();
				if (i.equals(part)) return true;
				if (seen.add(i)) open.addAll(madeOf.getOrDefault(i, Set.of()));
			}
			return false;
		}
		/** The permitted ingredients that do not lead back to the thing itself. */
		List<String> open(List<String> part, String out) { return part.stream().filter(o -> !within(o, out)).toList(); }

		void need(String item, int n) {
			int use = Math.min(n, pool(item));
			if (use > 0) pool.merge(item, -use, Integer::sum);
			n -= use;
			if (n <= 0) return;
			breathe.run();
			Recipe best = null;
			double least = direct(item) * n;
			For prices = new For(item);
			for (Recipe r : book.ways(item)) {
				int sets = (n + r.yield() - 1) / r.yield();
				double c = prices.price(r, sets);
				if (c < least) {
					least = c;
					best = r;
				}
			}
			// what stock there is may do for a part of it by another way: five blocks opened, the rest smelted
			int few = 0;
			for (Recipe r : book.ways(item)) {
				int k = Math.min(there(r, prices), n / r.yield());
				if (k == 0 || k * r.yield() >= n) continue;
				double c = prices.price(r, k) * n / (k * r.yield());
				if (c < least) {
					least = c;
					best = r;
					few = k;
				}
			}
			if (few > 0) {
				int more = n - few * best.yield();
				while (few > 0) few -= some(best, few, prices);
				need(item, more);
				return;
			}
			if (best == null) {
				raw.merge(item, n, Integer::sum);
				return;
			}
			int sets = (n + best.yield() - 1) / best.yield(), made = sets * best.yield();
			while (sets > 0) sets -= some(best, sets, prices);
			if (made > n) pool.merge(item, made - n, Integer::sum);
		}
		/** Some of the sets, all with the same choice of ingredients: what is in stock first, so 5 sets may be of oak and 3 of birch. */
		int some(Recipe r, int sets, For prices) {
			Map<List<String>, String> pick = new LinkedHashMap<>();
			int k = sets;
			for (var p : parts(r).entrySet()) {
				String o = choose(open(p.getKey(), r.out()), p.getValue(), sets, prices);
				pick.put(p.getKey(), o);
				int full = pool(o) / p.getValue();
				if (full == 0) full = stock(o, 1) / p.getValue(); // the other sets may be made of another kind
				if (full > 0) k = Math.min(k, full);
			}
			List<String> grid = new ArrayList<>();
			for (List<String> c : r.cells()) grid.add(c.isEmpty() ? null : pick.get(c));
			Map<String, Integer> uses = new Step(r, grid, k).uses();
			madeOf.computeIfAbsent(r.out(), x -> new LinkedHashSet<>()).addAll(uses.keySet());
			for (String u : uses.keySet()) usedFor.computeIfAbsent(u, x -> new HashSet<>()).add(r.out());
			uses.forEach(this::need);
			steps.merge(Map.entry(r, Collections.unmodifiableList(grid)), k, Integer::sum);
			return k;
		}
		String choose(List<String> open, int each, int sets, For prices) {
			String best = null;
			double top = 0;
			for (String o : open) { // enough for all: what is least trouble to replace, and rather a small rest than a full stack
				if (pool(o) < each * sets) continue;
				double v = unitOr(o) * each * sets + pool(o) * .05;
				if (best == null || v < top) {
					top = v;
					best = o;
				}
			}
			if (best != null) return best;
			for (String o : open) if (pool(o) >= each && (best == null || pool(o) > pool(best))) best = o; // enough for some sets
			if (best != null) return best;
			for (String o : open) { // for one set: a kind of which the stock gives only some sets is taken for those
				int some = Math.min(sets, stock(o, 1) / each);
				if (some == 0) some = sets;
				double v = prices.price(o, each * some, 1) / some;
				if (best == null || v < top || v == top && pool(o) > pool(best)) {
					top = v;
					best = o;
				}
			}
			return best;
		}
		double unitOr(String o) { double u = unit(o); return Double.isFinite(u) ? u : 1e6; }

		/** What a step needs is made before it. */
		List<Step> sorted() {
			List<Step> todo = new ArrayList<>(), done = new ArrayList<>();
			steps.forEach((k, n) -> todo.add(new Step(k.getKey(), k.getValue(), n)));
			while (!todo.isEmpty()) {
				Step next = null;
				for (Step s : todo) {
					Set<String> uses = s.uses().keySet();
					if (todo.stream().noneMatch(o -> uses.contains(o.out()))) {
						next = s;
						break;
					}
				}
				if (next == null) throw new IllegalStateException("circle in the plan: " + todo);
				todo.remove(next);
				done.add(next);
			}
			return done;
		}
	}

	/** Of several items that do equally well, the one that is there or least trouble to get. Null when there is none. */
	public static String pick(Collection<String> options, int n, Map<String, Integer> free, Cookbook book, ToDoubleFunction<String> effort) {
		String best = null;
		double top = Double.POSITIVE_INFINITY;
		Map<String, Double> cost = null;
		for (String o : options) if (free.getOrDefault(o, 0) >= n && (best == null || free.get(o) < free.get(best))) best = o;
		if (best != null) return best;
		cost = costs(options, book, effort, () -> {});
		for (String o : options) {
			double c = (n - free.getOrDefault(o, 0)) * cost.getOrDefault(o, Double.POSITIVE_INFINITY);
			if (best == null || c < top) {
				top = c;
				best = o;
			}
		}
		return best;
	}

	// ---- doing it ----
	/** GET: this many more of a raw thing. START: load the furnace and go on. TAKE: empty it. */
	public enum Do { GET, START, TAKE, CRAFT }
	/** step: null for GET. */
	public record Act(Do what, String item, int n, Step step) {}

	/** The plan as a list of things to do. The furnace is loaded as early as possible and works while the rest is gathered and crafted; crafts at the same place follow each other. */
	public static List<Act> acts(Plan p) {
		List<Act> acts = new ArrayList<>();
		Map<String, Integer> raw = new LinkedHashMap<>(p.raw());
		List<Step> todo = new ArrayList<>(p.steps());
		Step cooking = null;
		At last = null;
		while (!todo.isEmpty() || cooking != null || !raw.isEmpty()) {
			Step next = null;
			int top = Integer.MIN_VALUE;
			for (Step s : todo) {
				boolean ready = true;
				for (String u : s.uses().keySet()) {
					if (cooking != null && u.equals(cooking.out())) ready = false;
					for (Step o : todo) if (o.out().equals(u)) ready = false;
				}
				boolean oven = s.recipe().at() == At.FURNACE;
				if (!ready || oven && cooking != null) continue;
				int v = oven ? 100 : s.recipe().at() == last ? 1 : 0;
				if (v > top) {
					top = v;
					next = s;
				}
			}
			if (next == null) {
				if (!raw.isEmpty()) { // nothing to craft while it cooks: gather for later
					String i = raw.keySet().iterator().next();
					acts.add(new Act(Do.GET, i, raw.remove(i), null));
					continue;
				}
				acts.add(new Act(Do.TAKE, cooking.out(), cooking.makes(), cooking));
				cooking = null;
				last = At.FURNACE;
				continue;
			}
			for (String u : next.uses().keySet()) {
				Integer n = raw.remove(u);
				if (n != null) acts.add(new Act(Do.GET, u, n, null));
			}
			todo.remove(next);
			if (next.recipe().at() == At.FURNACE) {
				acts.add(new Act(Do.START, next.out(), next.makes(), next));
				cooking = next;
			} else {
				acts.add(new Act(Do.CRAFT, next.out(), next.makes(), next));
				last = next.recipe().at();
			}
		}
		return acts;
	}

	/** How many sets go into the grid at once: the stacks of the ingredients set a limit, and what comes out must find room in the bag. room: how many more of the result fit now. */
	public static int batch(Step s, int left, Cookbook book, int room) {
		int n = Math.min(left, room / s.recipe().yield());
		for (String i : s.grid()) if (i != null) n = Math.min(n, book.stack(i));
		return Math.max(0, n);
	}
	/** How many of an item still fit: the gaps in the stacks there are, and the empty slots. */
	public static int room(String item, List<Integer> stacksOfIt, int emptySlots, Cookbook book) {
		int max = book.stack(item), n = emptySlots * max;
		for (int c : stacksOfIt) n += Math.max(0, max - c);
		return n;
	}
}
