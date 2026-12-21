package blueprint.mod.core.plan;

import java.util.*;

/** A tool gets old: use on, join two worn ones in the crafting grid, or make a new one. What carries enchantments or a name is never joined (the grid takes them off) and never used up. */
public final class Upkeep {
	private Upkeep() {}
	/** Uses at the end that are not touched: a tool with no more than this left counts as worn. */
	public static int worn(int most) { return Math.max(8, most / 20); }
	/** at: where it lies. left: uses until it breaks. dear: it has something that joining would destroy. */
	public record Tool(int at, String id, int left, int most, boolean dear) { public int uses() { return Math.max(0, left - worn(most)); } }
	/** Uses left on what the grid makes of two: both together and a twentieth on top, as the game does it. */
	static int joined(int a, int b, int most) { return Math.min(most, a + b + most * 5 / 100); }
	/** gain: uses that can be had after it and could not before. */
	public record Pair(Tool a, Tool b, int left, int gain) {}
	/** The two of one kind that gain the most, one of them worn at least, and nothing wasted over a full tool. Null when there are none. */
	public static Pair pair(List<Tool> have) {
		Pair best = null;
		for (int i = 0; i < have.size(); i++) for (int k = i + 1; k < have.size(); k++) {
			Tool a = have.get(i), b = have.get(k);
			if (a.dear() || b.dear() || !a.id().equals(b.id()) || a.uses() > 0 && b.uses() > 0 || a.left() + b.left() > a.most()) continue;
			int left = joined(a.left(), b.left(), a.most()), gain = Math.max(0, left - worn(a.most())) - a.uses() - b.uses();
			if (gain > 0 && (best == null || gain > best.gain())) best = new Pair(a, b, left, gain);
		}
		return best;
	}
	public enum Do { USE, JOIN, MAKE, NOTHING }
	/** pair: only for JOIN. */
	public record Choice(Do what, Pair pair, String why) {}
	/**
	 * have: the tools in the bag that do for the work. wanted: uses it should be good for. join: seconds joining takes.
	 * uses, seconds: what a new one is good for and what it takes to have it, material included; infinite when it cannot be had. tight: the bag is nearly full, and joining frees a slot.
	 */
	public static Choice choose(List<Tool> have, int wanted, double join, int uses, double seconds, boolean tight) {
		int sum = 0;
		for (Tool t : have) sum += t.uses();
		if (sum >= wanted) return new Choice(Do.USE, null, sum + " uses left");
		Pair p = pair(have);
		boolean can = uses > worn(uses) && Double.isFinite(seconds);
		if (p != null) {
			double a = join / p.gain(), b = can ? seconds / (uses - worn(uses)) : Double.POSITIVE_INFINITY;
			if (tight || a <= b) return new Choice(Do.JOIN, p, p.gain() + " more uses out of two worn ones" + (can ? "" : ", no new one to be had"));
		}
		if (can) return new Choice(Do.MAKE, null, "a new one, about " + Math.round(seconds) + " s");
		return new Choice(Do.NOTHING, null, "nothing to join and no new one to be had");
	}
	/** Ticks a block may take longer with a plain tool before a dear one is used that is close to being worn out: its last uses are for what needs it. 0 while it is good. */
	public static double spare(int left, int most, boolean dear) {
		if (!dear || most <= 0) return 0;
		double good = Math.max(0, left - worn(most)) / (most * .15);
		return good >= 1 ? 0 : 12 * (1 - good);
	}
}
