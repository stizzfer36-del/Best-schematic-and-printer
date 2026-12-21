package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;
import java.util.function.ToDoubleFunction;

/** Several things that are missing, fetched on one trip: which known places to go to, in which order, and what to take at each. */
public final class TripPlan {
	private TripPlan() {}
	/** Places this near to each other are one stop. */
	static final double TOGETHER = 12;
	/** Getting there, looking round and settling, in seconds. */
	static final double STOP = 4;
	/** n: how many are thought to be there. */
	public record Place(String kind, Cell at, int n) {}
	/** take: kind to number. */
	public record Stop(Cell at, Map<String, Integer> take, double walk, double work) {}
	/** seconds: the whole trip with the way home. missing: what no known place gives. */
	public record Trip(List<Stop> stops, double seconds, Map<String, Integer> missing) {}

	private static final class Site {
		final Cell at;
		final Map<String, Integer> has = new TreeMap<>();
		Site(Cell at) { this.at = at; }
	}

	/**
	 * must: what the trip is for. also: what is needed too, but only fetched where that is cheaper than a trip of its own.
	 * speed: blocks per second on foot. perPiece: seconds to get one of a kind once it stands there. seconds: most time for the trip, most: stops at most.
	 */
	public static Trip plan(Map<String, Integer> must, Map<String, Integer> also, List<Place> places, Cell from, Cell home, double speed, ToDoubleFunction<String> perPiece, double seconds, int most) {
		double v = Math.max(.1, speed);
		List<Site> sites = new ArrayList<>();
		for (Place p : places) {
			if (p.n <= 0) continue;
			Site in = null;
			for (Site s : sites) if (s.at.far(p.at) <= TOGETHER && (in == null || s.at.far(p.at) < in.at.far(p.at))) in = s;
			if (in == null) sites.add(in = new Site(p.at));
			in.has.merge(p.kind, p.n, Integer::sum);
		}
		Map<String, Integer> left = new TreeMap<>(must);
		left.values().removeIf(n -> n == null || n <= 0);
		List<Site> chosen = new ArrayList<>();
		// what the trip is for: the stop that brings the most of it for the time it adds, until nothing is missing
		while (!left.isEmpty() && chosen.size() < most) {
			Site best = null;
			double top = 0;
			for (Site s : sites) {
				if (chosen.contains(s)) continue;
				double part = 0, work = 0;
				for (var e : left.entrySet()) {
					int n = Math.min(e.getValue(), s.has.getOrDefault(e.getKey(), 0));
					part += (double) n / Math.max(1, must.get(e.getKey()));
					work += n * Math.max(0, perPiece.applyAsDouble(e.getKey()));
				}
				if (part <= 0) continue;
				double added = length(with(chosen, s, from, home), from, home) - length(chosen, from, home);
				double time = added / v + STOP + work, value = part / Math.max(1, time);
				if (chosen.isEmpty() && time > seconds) continue;
				if (value > top) { top = value; best = s; }
			}
			if (best == null) break;
			List<Site> next = with(chosen, best, from, home);
			if (time(next, must, Map.of(), from, home, v, perPiece) > seconds) break;
			chosen = next;
			for (var e : best.has.entrySet()) left.computeIfPresent(e.getKey(), (k, n) -> n > e.getValue() ? n - e.getValue() : null);
		}
		// a stop that is not needed any more because a later one has enough
		for (Site s : List.copyOf(chosen)) {
			List<Site> without = new ArrayList<>(chosen);
			without.remove(s);
			if (!without.isEmpty() && missing(without, must).equals(missing(chosen, must))) chosen = without;
		}
		Map<String, Integer> extra = new TreeMap<>();
		if (!chosen.isEmpty()) {
			for (var e : also.entrySet()) {
				if (e.getValue() == null || e.getValue() <= 0 || must.containsKey(e.getKey())) continue;
				int here = 0;
				for (Site s : chosen) here += s.has.getOrDefault(e.getKey(), 0);
				if (here > 0) { extra.put(e.getKey(), Math.min(here, e.getValue())); continue; } // lies where it goes anyway
				Site best = null;
				double least = Double.POSITIVE_INFINITY;
				for (Site s : sites) {
					if (!s.has.containsKey(e.getKey()) || chosen.contains(s)) continue;
					double added = length(with(chosen, s, from, home), from, home) - length(chosen, from, home);
					if (added < least) { least = added; best = s; }
				}
				if (best == null || chosen.size() >= most || least + STOP * v >= .6 * 2 * home.far(best.at)) continue; // a trip of its own later costs hardly more
				List<Site> next = with(chosen, best, from, home);
				Map<String, Integer> more = new TreeMap<>(extra);
				more.put(e.getKey(), Math.min(e.getValue(), best.has.get(e.getKey())));
				if (time(next, must, more, from, home, v, perPiece) > seconds) continue;
				chosen = next;
				extra = more;
			}
		}
		// what is taken where, and the times
		List<Stop> stops = new ArrayList<>();
		Map<String, Integer> want = new TreeMap<>(must);
		want.putAll(extra);
		Cell at = from;
		double sum = 0;
		for (Site s : chosen) {
			Map<String, Integer> take = new TreeMap<>();
			double work = 0;
			for (var e : s.has.entrySet()) {
				int n = Math.min(e.getValue(), want.getOrDefault(e.getKey(), 0));
				if (n <= 0) continue;
				take.put(e.getKey(), n);
				want.merge(e.getKey(), -n, Integer::sum);
				work += n * Math.max(0, perPiece.applyAsDouble(e.getKey()));
			}
			double walk = at.far(s.at) / v;
			stops.add(new Stop(s.at, Map.copyOf(take), walk, work));
			sum += walk + work + STOP;
			at = s.at;
		}
		if (!chosen.isEmpty()) sum += at.far(home) / v;
		return new Trip(List.copyOf(stops), sum, missing(chosen, must));
	}
	private static Map<String, Integer> missing(List<Site> l, Map<String, Integer> must) {
		Map<String, Integer> m = new TreeMap<>();
		must.forEach((k, n) -> {
			int has = 0;
			for (Site s : l) has += s.has.getOrDefault(k, 0);
			if (n != null && n > has) m.put(k, n - has);
		});
		return m;
	}
	private static double time(List<Site> l, Map<String, Integer> must, Map<String, Integer> also, Cell from, Cell home, double v, ToDoubleFunction<String> perPiece) {
		double t = length(l, from, home) / v + STOP * l.size();
		Map<String, Integer> all = new TreeMap<>(must);
		all.putAll(also);
		for (var e : all.entrySet()) {
			int has = 0;
			for (Site s : l) has += s.has.getOrDefault(e.getKey(), 0);
			t += Math.min(has, e.getValue()) * Math.max(0, perPiece.applyAsDouble(e.getKey()));
		}
		return t;
	}
	private static double length(List<Site> l, Cell from, Cell home) {
		if (l.isEmpty()) return 0;
		double d = from.far(l.getFirst().at) + l.getLast().at.far(home);
		for (int i = 0; i + 1 < l.size(); i++) d += l.get(i).at.far(l.get(i + 1).at);
		return d;
	}
	/** The stops with one more, put in where it adds the least, then every stretch turned round where that is shorter. */
	private static List<Site> with(List<Site> l, Site s, Cell from, Cell home) {
		List<Site> best = null;
		for (int i = 0; i <= l.size(); i++) {
			List<Site> t = new ArrayList<>(l);
			t.add(i, s);
			if (best == null || length(t, from, home) < length(best, from, home) - 1e-9) best = t;
		}
		for (boolean better = true; better; ) {
			better = false;
			for (int i = 0; i < best.size(); i++) for (int k = i + 1; k < best.size(); k++) {
				List<Site> t = new ArrayList<>(best);
				Collections.reverse(t.subList(i, k + 1));
				if (length(t, from, home) < length(best, from, home) - 1e-6) { best = t; better = true; }
			}
		}
		return best;
	}
}
