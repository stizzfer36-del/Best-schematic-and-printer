package blueprint.mod.core.market;

import java.util.*;

/**
 * Several things are missing and the money does not reach for all: which purchases end the whole thing soonest.
 * The character has one pair of hands, so what it gets by itself is done one after another; furnaces and crops then go on alone. A purchase is worth the time by which the end of everything comes nearer, not the time it saves on its own thing.
 * What can only be bought comes first, for without it nothing is ever finished; as long as that is not paid, nothing is spent on saving time.
 */
public final class Capital {
	/**
	 * cost: for all of it, NaN when no price is known. hands: seconds of the character's own work to get it without money. alone: seconds it then takes by itself.
	 * behind: seconds of other work that can only begin when it is there. must: it can only be bought. urgent: the next step waits for it. trust: 0 to 1, how far price and times may be believed.
	 */
	public record Want(String id, double cost, double hands, double alone, double behind, boolean must, boolean urgent, double trust) {
		public Want {
			if (id == null) throw new IllegalArgumentException("a purchase needs a name");
			hands = some(hands);
			alone = some(alone);
			behind = some(behind);
			trust = Double.isNaN(trust) ? .5 : Math.clamp(trust, 0, 1);
		}
		private static double some(double d) { return Double.isFinite(d) && d > 0 ? d : 0; }
		public static Want must(String id, double cost, double behind) { return new Want(id, cost, 0, 0, behind, true, false, 1); }
		boolean priced() { return cost >= 0 && Double.isFinite(cost); }
		/** What waits for it after the hands are done. */
		double tail() { return alone + behind; }
	}
	/** buys: all of them fit together, the first one first. later: what the money does not reach for or what is not worth it now, in the order in which it should be bought. saves: seconds by which everything ends sooner. */
	public record Plan(List<Want> buys, List<Want> later, double cost, double saves) {}
	private Capital() {}

	/** What may be spent: never the reserve, never more than the limit. 0 when the balance is not known. */
	public static double room(double cash, double reserve, double limit) {
		double r = Math.min(cash - Math.max(0, reserve), limit);
		return r > 0 && Double.isFinite(cash) ? r : 0;
	}
	/**
	 * room: what may be spent, see room(). rate: coins that a second of the time is worth; a purchase that only saves time must save more than that. 0: not known, then every one given here counts as worth it.
	 * other: seconds that go by anyway (a field is growing): ending sooner than that saves nothing.
	 */
	public static Plan plan(Collection<Want> wants, double room, double rate, double other) {
		double left = room > 0 ? room : 0;
		List<Want> must = new ArrayList<>(), may = new ArrayList<>(), dark = new ArrayList<>(), buys = new ArrayList<>(), later = new ArrayList<>();
		for (Want w : wants) (!w.priced() ? dark : w.must ? must : may).add(w);
		// what waits longest behind each coin first; a part of the goods lets that part of the work begin
		must.sort(Comparator.comparing((Want w) -> !w.urgent).thenComparingDouble(w -> -(w.hands + w.tail()) * w.trust / Math.max(1e-9, w.cost)).thenComparingDouble(Want::cost));
		for (Want w : must) {
			if (w.cost <= left + 1e-9) { buys.add(w); left -= w.cost; } else later.add(w);
		}
		boolean owed = !later.isEmpty() || dark.stream().anyMatch(Want::must);
		List<Want> best = owed ? List.of() : saving(may, left, rate, other);
		double saves = end(may, Set.of(), other) - end(may, set(best), other);
		buys.addAll(best.stream().sorted(Comparator.comparing((Want w) -> !w.urgent)).toList());
		List<Want> rest = new ArrayList<>(may);
		rest.removeAll(best);
		rest.sort(Comparator.comparing((Want w) -> !w.urgent).thenComparingDouble(w -> -(w.hands + w.alone) * w.trust / Math.max(1e-9, w.cost)));
		later.addAll(rest);
		later.addAll(dark);
		return new Plan(List.copyOf(buys), List.copyOf(later), buys.stream().mapToDouble(Want::cost).sum(), saves);
	}
	/** The names in the order in which to buy. As they were given when the money reaches for all of them or no price is known. */
	public static List<String> order(Collection<Want> wants, double room) {
		List<String> given = wants.stream().map(Want::id).toList();
		if (wants.stream().allMatch(Want::priced) && wants.stream().mapToDouble(Want::cost).sum() <= room + 1e-9 || wants.stream().noneMatch(Want::priced)) return given;
		Plan p = plan(wants, room, 0, 0);
		List<String> out = new ArrayList<>();
		for (Want w : p.buys) out.add(w.id);
		for (Want w : p.later) out.add(w.id);
		return out;
	}

	/** Seconds until everything is there. Work with the most waiting behind it is done first, which is the best order there is for one pair of hands. */
	static double end(Collection<Want> wants, Set<Want> bought, double other) {
		List<Want> l = new ArrayList<>(wants);
		l.sort(Comparator.comparingDouble(w -> -after(w, bought)));
		double at = 0, end = Math.max(0, other);
		for (Want w : l) {
			if (!bought.contains(w)) at += w.hands;
			end = Math.max(end, at + after(w, bought));
		}
		return end;
	}
	/** What is bought needs no furnace any more, but what is made of it still has to be done. */
	private static double after(Want w, Set<Want> bought) { return bought.contains(w) ? w.behind : w.tail(); }
	private static Set<Want> set(Collection<Want> l) {
		Set<Want> s = Collections.newSetFromMap(new IdentityHashMap<>());
		s.addAll(l);
		return s;
	}

	private static List<Want> saving(List<Want> may, double room, double rate, double other) {
		List<Want> slow = fill(may, List.of(), room, rate, other);
		// a small bargain must not take the money that one large saving needs
		double top = 0;
		Want one = null;
		for (Want w : may) {
			double s = gain(may, List.of(), List.of(w), other);
			if (w.cost <= room + 1e-9 && s * w.trust * rate + 1e-9 >= (rate > 0 ? w.cost : 0) && s > top) { top = s; one = w; }
		}
		if (one == null) return slow;
		List<Want> big = fill(may, List.of(one), room - one.cost, rate, other);
		return gain(may, List.of(), big, other) > gain(may, List.of(), slow, other) + 1e-9 ? big : slow;
	}
	/** Again and again what brings the end nearest for a coin. Where two ways are equally long one purchase alone saves nothing: then the longest ways are shortened together. */
	private static List<Want> fill(List<Want> may, List<Want> first, double room, double rate, double other) {
		List<Want> in = new ArrayList<>(first);
		double left = room;
		while (true) {
			Set<Want> have = set(in);
			List<Want> open = new ArrayList<>(may);
			open.removeIf(have::contains);
			List<List<Want>> steps = new ArrayList<>();
			for (Want w : open) steps.add(List.of(w));
			open.sort(Comparator.comparingDouble(w -> -w.tail()));
			for (int k = 2; k <= open.size(); k++) steps.add(open.subList(0, k));
			List<Want> next = null;
			double top = 0;
			for (List<Want> step : steps) {
				double cost = 0, sure = 1;
				for (Want w : step) { cost += w.cost; sure = Math.min(sure, w.trust); }
				if (cost > left + 1e-9) continue;
				double s = gain(may, in, step, other) * sure;
				if (s <= 1e-6 || rate > 0 && s * rate < cost) continue;
				double each = s / Math.max(1e-9, cost);
				if (each > top + 1e-12) { top = each; next = step; }
			}
			if (next == null) return in;
			for (Want w : List.copyOf(next)) { in.add(w); left -= w.cost; }
		}
	}
	private static double gain(List<Want> all, List<Want> in, List<Want> more, double other) {
		Set<Want> a = set(in), b = set(in);
		b.addAll(more);
		return end(all, a, other) - end(all, b, other);
	}
}
