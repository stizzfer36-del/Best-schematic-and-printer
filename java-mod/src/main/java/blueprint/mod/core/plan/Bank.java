package blueprint.mod.core.plan;

import java.util.*;

/** A big load for the furnaces: over how many it is shared, what goes into each and when to come back. One more furnace is only set up when the time it saves is worth its stone and the work with it. */
public final class Bank {
	private Bank() {}
	/** Up to here one furnace does it: nobody sets up a second one for two pieces. */
	public static final int FEW = 2;
	/** Never more side by side than this, and never more in one than a stack. */
	public static final int MOST = 8, LOAD = 64;
	/** Seconds: one piece, to open and fill one, to empty one, to craft one, to set one down, what one more has to save at least, a piece of cobblestone when nobody knows, and fuel that burns for nothing while it could smelt one piece. */
	static final double PIECE = 10, FILL = 2, EMPTY = .8, CRAFT = .6, SET = 1.2, GAIN = 1.5, STONE = 3, WASTE = 3; // the hand times as measured in the game on 2026-12-22
	static final int STONES = 8;
	/** So much cobblestone is kept for shutting holes and for bridges. What is more than that has no other use: a furnace of it costs nothing that would have to be got again. */
	static final int KEEP = 8;
	/** One load. fuel null: got when its turn comes. */
	public record Fill(String kind, int pieces, Fuel.Load fuel) {}
	/** standing: its place in the list of those that stand; -1: set one up. fills: one after the other, a kind each. */
	public record Oven(int standing, List<Fill> fills) {}
	/** ovens: in the order they are filled. back: seconds from now until the first load of every one is done. seconds: until everything is out. */
	public record Plan(List<Oven> ovens, double back, double seconds) {}

	private static final class Row {
		final double start;
		double end;
		final List<String> kinds = new ArrayList<>();
		final List<Integer> pieces = new ArrayList<>();
		Row(double start) { this.start = end = start; }
		boolean fits(String kind, int n) { return !kinds.isEmpty() && kinds.getLast().equals(kind) && pieces.getLast() + n <= LOAD; }
		double with(String kind, int n) { return end + n * PIECE + (kinds.isEmpty() || fits(kind, n) ? 0 : EMPTY + FILL); }
		void add(String kind, int n) {
			end = with(kind, n);
			if (fits(kind, n)) pieces.set(pieces.size() - 1, pieces.getLast() + n);
			else {
				kinds.add(kind);
				pieces.add(n);
			}
		}
	}

	/**
	 * raw: what is to be smelted, by kind. ways: for each furnace that stands and is free, the seconds to walk to it; the first one is where the work is. carried: furnaces in the bag.
	 * stone: cobblestone that may be used. each: seconds to get one more of it, infinite when it cannot be got. fuel: what may be burned.
	 * Null: nothing to do, no place, or not enough fuel for even one load.
	 */
	public static Plan plan(Map<String, Integer> raw, List<Double> ways, int carried, int stone, double each, Map<String, Integer> fuel) {
		Map<String, Integer> burn = new TreeMap<>(fuel);
		burn.keySet().removeAll(raw.keySet());
		List<Map.Entry<String, Integer>> kinds = new ArrayList<>(new TreeMap<>(raw).entrySet());
		kinds.removeIf(e -> e.getValue() <= 0);
		kinds.sort((a, b) -> b.getValue() - a.getValue());
		int all = kinds.stream().mapToInt(Map.Entry::getValue).sum();
		if (all == 0) return null;
		List<Integer> stand = new ArrayList<>();
		for (int i = 0; i < ways.size(); i++) if (Double.isFinite(ways.get(i))) stand.add(i);
		stand.sort(Comparator.comparingDouble(ways::get));
		// fuel that is there in plenty may burn for nothing sooner than somebody waits for it
		double plenty = burn.entrySet().stream().mapToDouble(e -> Math.max(0, Fuel.burns(e.getKey())) * e.getValue()).sum() >= 3.0 * all ? .4 : WASTE;
		Plan best = null;
		double top = Double.POSITIVE_INFINITY, now = 0, worth = 0;
		List<Double> starts = new ArrayList<>();
		for (int k = 1; k <= Math.min(MOST, all); k++) {
			if (k <= stand.size()) now += ways.get(stand.get(k - 1));
			else {
				int nth = k - stand.size(); // this many are new
				now += SET;
				if (nth > carried) {
					int lack = Math.min(STONES, Math.max(0, (nth - carried) * STONES - stone));
					if (lack > 0 && !Double.isFinite(each)) break;
					now += CRAFT + (lack > 0 ? lack * each : 0);
					int kept = Math.clamp((nth - carried) * STONES + KEEP - stone, 0, STONES);
					worth += Math.max(0, kept - lack) * (Double.isFinite(each) ? each : STONE); // what is used of the stock has to be got again some day
				}
			}
			now += FILL;
			starts.add(now);
			for (int step : steps(all, burn)) {
				List<Row> rows = new ArrayList<>();
				for (double s : starts) rows.add(new Row(s));
				share(kinds, rows, step);
				if (rows.stream().anyMatch(r -> r.kinds.isEmpty())) continue; // so many are not needed
				double[] waste = {0};
				List<Oven> ovens = light(rows, stand, burn, waste);
				if (ovens == null) continue;
				double back = 0, end = 0;
				for (Row r : rows) {
					back = Math.max(back, r.start + r.pieces.getFirst() * PIECE);
					end = Math.max(end, r.end);
				}
				end += k * EMPTY;
				double score = end + now / 2 + worth + waste[0] * plenty + k * GAIN; // now: work of the hands, other things could be done in that time
				if (score >= top - 1e-9) continue;
				top = score;
				best = new Plan(ovens, back, end);
			}
		}
		return best;
	}
	/** Shared out by the piece, or by what one piece of the fuel burns for, so that no heat is lost. */
	private static Set<Integer> steps(int all, Map<String, Integer> fuel) {
		Set<Integer> steps = new LinkedHashSet<>(List.of(1));
		Fuel.Load l = Fuel.choose(Math.min(all, LOAD), fuel, null);
		double b = l == null ? 1 : Fuel.burns(l.item());
		if (b != Math.rint(b)) b *= 2; // two planks are three pieces
		if (b > 1 && b <= LOAD / 2) steps.add((int) b);
		return steps;
	}
	/** Always to the furnace that is done with it soonest. */
	private static void share(List<Map.Entry<String, Integer>> kinds, List<Row> rows, int step) {
		for (var e : kinds) for (int left = e.getValue(); left > 0; ) {
			int n = Math.min(step, left);
			Row to = rows.getFirst();
			for (Row r : rows) if (r.with(e.getKey(), n) < to.with(e.getKey(), n) - 1e-9) to = r;
			to.add(e.getKey(), n);
			left -= n;
		}
	}
	/** Fuel for the first load of each. waste: pieces more that it could smelt. Null: there is not enough. */
	private static List<Oven> light(List<Row> rows, List<Integer> stand, Map<String, Integer> fuel, double[] waste) {
		Map<String, Integer> left = new TreeMap<>(fuel);
		List<Oven> ovens = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			Row r = rows.get(i);
			List<Fill> fills = new ArrayList<>();
			for (int f = 0; f < r.kinds.size(); f++) {
				Fuel.Load l = null;
				int n = r.pieces.get(f);
				if (f == 0) {
					l = Fuel.choose(n, left, r.kinds.get(f));
					if (l == null) return null;
					left.merge(l.item(), -l.pieces(), Integer::sum);
					waste[0] += Fuel.burns(l.item()) * l.pieces() - n;
				}
				fills.add(new Fill(r.kinds.get(f), n, l));
			}
			ovens.add(new Oven(i < stand.size() ? stand.get(i) : -1, List.copyOf(fills)));
		}
		return ovens;
	}
}
