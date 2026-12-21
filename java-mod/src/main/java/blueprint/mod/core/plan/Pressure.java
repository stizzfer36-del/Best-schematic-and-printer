package blueprint.mod.core.plan;

import java.util.*;
import java.util.function.ToIntFunction;

/** How soon the bag is full with what the present work brings, so that it is emptied where that costs least and not when the first drop is left lying. */
public final class Pressure {
	private Pressure() {}
	/** One stack in the bag and the most it can hold. */
	public record Stack(String item, int count, int most) {}
	/** Further than this nothing is foretold. */
	private static final double FAR = 1e6;

	/** Pieces that still fit on stacks that are there, per item. */
	static Map<String, Integer> room(Collection<Stack> bag) {
		Map<String, Integer> m = new HashMap<>();
		for (Stack s : bag) m.merge(s.item(), Math.max(0, s.most() - s.count()), Integer::sum);
		return m;
	}
	/** New slots that these gains take. Less than one piece expected counts as that part of a slot: a rare drop asks for a little room, not for a whole slot each. */
	static double slots(Map<String, Integer> room, Map<String, Double> gains, ToIntFunction<String> most) {
		double n = 0;
		for (var g : gains.entrySet()) {
			double over = g.getValue() - room.getOrDefault(g.getKey(), 0);
			if (over > 1e-9) n += over < 1 ? over : Math.ceil(over / Math.max(1, most.applyAsInt(g.getKey())) - 1e-9);
		}
		return n;
	}
	/** Does all of this go into the bag? most: the size of a full stack of an item. */
	public static boolean fits(Collection<Stack> bag, int empty, Map<String, Double> gains, ToIntFunction<String> most) { return slots(room(bag), gains, most) <= empty + 1e-9; }
	/**
	 * How much more work the bag has room for, in the unit of each (blocks or seconds); infinite when it never gets full. each: pieces per unit.
	 * tools: how much work the tools in the bag are good for. When it goes on longer than that, one slot is kept for the new one.
	 */
	public static double lasts(Collection<Stack> bag, int empty, Map<String, Double> each, ToIntFunction<String> most, double tools) {
		Map<String, Integer> room = room(bag);
		if (goes(FAR, room, empty, each, most, tools)) return Double.POSITIVE_INFINITY;
		double lo = 0, hi = FAR;
		for (int i = 0; i < 50 && hi - lo > .01; i++) {
			double mid = (lo + hi) / 2;
			if (goes(mid, room, empty, each, most, tools)) lo = mid;
			else hi = mid;
		}
		return lo;
	}
	private static boolean goes(double n, Map<String, Integer> room, int empty, Map<String, Double> each, ToIntFunction<String> most, double tools) {
		Map<String, Double> gains = new HashMap<>();
		each.forEach((i, r) -> gains.put(i, r * n));
		double need = slots(room, gains, most);
		return need <= Math.max(0, empty - (n > tools ? 1 : 0)) + 1e-9;
	}

	/** What the work brings per unit, from looks at the bag. Only what comes in counts, not what is used, thrown out or put away. Older looks fade. */
	public static final class Flow {
		private final double least, half;
		private final Map<String, Double> got = new HashMap<>();
		private double seen, at;
		private Map<String, Integer> last;
		/** least: units that must have been seen before anything is said. half: after so many units a look counts half. */
		public Flow(double least, double half) {
			this.least = least;
			this.half = half;
		}
		/** bag: all that is in it now. done: units of work so far; when it falls, other work has begun. */
		public void look(Map<String, Integer> bag, double done) {
			if (last != null && done < at) forget();
			if (last != null) {
				double d = done - at, fade = Math.pow(.5, d / half);
				got.replaceAll((i, n) -> n * fade);
				got.values().removeIf(n -> n < .05);
				seen = seen * fade + d;
				for (var e : bag.entrySet()) {
					int more = e.getValue() - last.getOrDefault(e.getKey(), 0);
					if (more > 0) got.merge(e.getKey(), (double) more, Double::sum);
				}
			}
			last = Map.copyOf(bag);
			at = done;
		}
		/** The bag was changed by something else than the work (a chest, thrown out): the next look only sets the mark. */
		public void skip() { last = null; }
		public void forget() {
			last = null;
			got.clear();
			seen = 0;
		}
		/** Pieces per unit, or null while too little was seen. */
		public Map<String, Double> each() {
			if (seen < least) return null;
			Map<String, Double> m = new TreeMap<>();
			got.forEach((i, n) -> m.put(i, n / seen));
			return m;
		}
	}
}
