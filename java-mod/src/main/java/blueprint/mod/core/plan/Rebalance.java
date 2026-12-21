package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;
import java.util.function.ToIntFunction;

/** Which things to carry to another marked chest, because the trips for them are shorter from there. Takes the last trips as a sample of the coming ones and counts the walk of the moving itself against what it saves. */
public final class Rebalance {
	private Rebalance() {}
	/** slots: how many this chest has in all. */
	public record Chest(Cell at, Map<String, Integer> holds, int slots) {}
	public record Move(Cell from, Cell to, Map<String, Integer> items) {}
	/** In the order to do them. saves, costs: seconds. */
	public record Plan(List<Move> moves, double saves, double costs) {}
	private static final Plan NOTHING = new Plan(List.of(), 0, 0);
	/** Fetched fewer times than this says nothing. */
	public static final int OFTEN = 3;
	/** So much of what was fetched is taken to come again: a finished build does not need its blocks a second time. */
	private static final double AGAIN = .5;
	/** Seconds to shift one stack out and in again. */
	private static final double STACK = .8;
	private static final int MOVES = 6, KINDS = 10, TARGETS = 6, CHESTS = 24;

	/** One plan at work: the chests as they are after the moves chosen so far. */
	private static final class Desk {
		final Map<Cell, Map<String, Integer>> holds = new LinkedHashMap<>();
		final Map<Cell, Integer> room = new HashMap<>();
		final List<Fetches.Trip> trips = new ArrayList<>();
		final List<Cell> work = new ArrayList<>();
		final List<Double> weight = new ArrayList<>();
		double[] seconds;
	}

	/**
	 * here: where the character stands and wants to be again. not: never moved, somebody counts on them. stack: how many of it one slot takes. bag: free slots to carry in.
	 * margin: a move must save so many times what it costs. pause: called often, may throw to stop it.
	 */
	public static Plan plan(Cell here, Collection<Chest> chests, List<Fetches.Trip> trips, Set<String> not, ToIntFunction<String> stack, int bag, double margin, long now, Runnable pause) {
		if (bag < 1 || chests.size() < 2 || trips.size() < OFTEN) return NOTHING;
		Desk d = new Desk();
		Map<String, Integer> times = new HashMap<>(), largest = new HashMap<>();
		Map<String, Double> worth = new HashMap<>(), pieces = new HashMap<>();
		for (Fetches.Trip t : trips) {
			double w = Fetches.weight(t, now) * AGAIN;
			d.trips.add(t);
			d.work.add(Cell.of(t.work));
			d.weight.add(w);
			t.got.forEach((i, n) -> {
				times.merge(i, 1, Integer::sum);
				largest.merge(i, n, Math::max);
				worth.merge(i, w, Double::sum);
				pieces.merge(i, n * w, Double::sum);
			});
		}
		List<String> often = times.keySet().stream().filter(i -> times.get(i) >= OFTEN && !not.contains(i))
			.sorted(Comparator.comparingDouble((String i) -> -worth.get(i)).thenComparing(i -> i)).limit(KINDS).toList();
		if (often.isEmpty()) return NOTHING;
		Map<Cell, Double> far = new HashMap<>();
		for (Chest c : chests) {
			double sum = 0;
			for (int k = 0; k < d.work.size(); k++) sum += d.weight.get(k) * ChestRoute.walk(d.work.get(k), c.at());
			far.put(c.at(), sum);
		}
		List<Chest> near = chests.stream().sorted(Comparator.comparingDouble((Chest c) -> far.get(c.at())).thenComparing(Chest::at)).limit(CHESTS).toList();
		for (Chest c : near) {
			d.holds.put(c.at(), new HashMap<>(c.holds()));
			int used = 1; // stacks that are not full take more room than is counted here
			for (var e : c.holds().entrySet()) used += slots(e.getValue(), stack.applyAsInt(e.getKey()));
			d.room.put(c.at(), Math.max(0, c.slots() - used));
		}
		d.seconds = new double[d.trips.size()];
		for (int k = 0; k < d.seconds.length; k++) d.seconds[k] = seconds(d, d.holds, k);

		List<Move> moves = new ArrayList<>();
		Set<String> moved = new HashSet<>();
		double saves = 0, costs = 0;
		while (moves.size() < MOVES) {
			Move best = null;
			double top = 0, gain = 0;
			for (Cell from : d.holds.keySet()) {
				if (often.stream().noneMatch(i -> !moved.contains(i) && d.holds.get(from).getOrDefault(i, 0) > 0)) continue;
				int tried = 0;
				for (Cell to : d.holds.keySet()) {
					if (to.equals(from)) continue;
					// all that is fetched often together, for a trip only gets shorter when nothing of it is left behind; then without what does not matter
					Map<String, Integer> items = new LinkedHashMap<>();
					int room = d.room.get(to);
					for (String i : often) {
						int max = Math.max(1, stack.applyAsInt(i)), has = d.holds.get(from).getOrDefault(i, 0);
						if (moved.contains(i) || has <= 0 || room <= 0) continue;
						int use = slots(Math.max(largest.get(i), (int) Math.ceil(pieces.get(i))), max) * max, n = Math.min(Math.min(has, use), room * max);
						items.put(i, n);
						room -= slots(n, max);
					}
					if (items.isEmpty()) continue;
					if (++tried > TARGETS) break;
					double all = gain(d, from, to, items, pause);
					if (all <= 0) continue;
					for (String i : List.copyOf(items.keySet()).reversed()) {
						if (items.size() == 1) break;
						int n = items.remove(i);
						double without = gain(d, from, to, items, pause);
						if (all - without > margin * STACK * slots(n, stack.applyAsInt(i))) items.put(i, n); else all = without;
					}
					Move m = new Move(from, to, items);
					List<Move> with = new ArrayList<>(moves);
					with.add(m);
					double cost = tour(here, with, stack, bag) - costs;
					if (all > margin * cost && all - cost > top) {
						top = all - cost;
						gain = all;
						best = m;
					}
				}
			}
			if (best == null) break;
			moves.add(best);
			moved.addAll(best.items().keySet());
			saves += gain;
			costs = tour(here, moves, stack, bag);
			d.holds.putAll(after(d, best.from(), best.to(), best.items()));
			for (var e : best.items().entrySet()) d.room.merge(best.to(), -slots(e.getValue(), stack.applyAsInt(e.getKey())), Integer::sum); // what leaves a chest is not counted as room there: the order may be another one
			for (int k = 0; k < d.seconds.length; k++) d.seconds[k] = seconds(d, d.holds, k);
		}
		return moves.isEmpty() ? NOTHING : new Plan(order(here, moves), saves, costs);
	}
	private static int slots(int n, int max) { return (n + Math.max(1, max) - 1) / Math.max(1, max); }
	/** How long this trip would be with the chests like that. */
	private static double seconds(Desk d, Map<Cell, Map<String, Integer>> holds, int k) {
		List<ChestRoute.Chest> l = new ArrayList<>();
		holds.forEach((c, m) -> l.add(new ChestRoute.Chest(c, m)));
		return ChestRoute.plan(d.work.get(k), d.work.get(k), l, d.trips.get(k).got).seconds();
	}
	/** The two chests of a move, as they are after it. */
	private static Map<Cell, Map<String, Integer>> after(Desk d, Cell from, Cell to, Map<String, Integer> items) {
		Map<String, Integer> less = new HashMap<>(d.holds.get(from)), more = new HashMap<>(d.holds.get(to));
		items.forEach((i, n) -> {
			less.computeIfPresent(i, (x, was) -> was > n ? was - n : null);
			more.merge(i, n, Integer::sum);
		});
		return Map.of(from, less, to, more);
	}
	private static double gain(Desk d, Cell from, Cell to, Map<String, Integer> items, Runnable pause) {
		Map<Cell, Map<String, Integer>> holds = new LinkedHashMap<>(d.holds);
		holds.putAll(after(d, from, to, items));
		double sum = 0;
		for (int k = 0; k < d.seconds.length; k++) {
			if (Collections.disjoint(d.trips.get(k).got.keySet(), items.keySet())) continue;
			sum += d.weight.get(k) * (d.seconds[k] - seconds(d, holds, k));
		}
		pause.run();
		return sum;
	}
	/** Always on to the chest that is nearest. */
	private static List<Move> order(Cell here, List<Move> moves) {
		List<Move> left = new ArrayList<>(moves), out = new ArrayList<>();
		Cell at = here;
		while (!left.isEmpty()) {
			Cell now = at;
			Move next = left.stream().min(Comparator.comparingDouble(m -> ChestRoute.walk(now, m.from()))).get();
			left.remove(next);
			out.add(next);
			at = next.to();
		}
		return out;
	}
	/** Seconds for all of it, back to where it began. */
	private static double tour(Cell here, List<Move> moves, ToIntFunction<String> stack, int bag) {
		double sum = 0;
		Cell at = here;
		for (Move m : order(here, moves)) {
			int stacks = 0;
			for (var e : m.items().entrySet()) stacks += slots(e.getValue(), stack.applyAsInt(e.getKey()));
			int rounds = slots(stacks, bag);
			sum += ChestRoute.walk(at, m.from()) + (2 * rounds - 1) * ChestRoute.walk(m.from(), m.to()) + 2 * rounds * ChestRoute.OPEN + STACK * stacks;
			at = m.to();
		}
		return sum + ChestRoute.walk(at, here);
	}
}
