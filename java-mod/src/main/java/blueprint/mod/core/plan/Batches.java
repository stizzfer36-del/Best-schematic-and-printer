package blueprint.mod.core.plan;

import java.util.List;

/** Which of the blocks that may go in now comes first, so that one material and one stop do as much as they can. It only chooses among what the order of work allows anyway. */
public final class Batches {
	/** A block that may be placed. item: a number for its material. depth: how far in from the way out. far: steps to it. */
	public record Spot(int x, int y, int z, int item, int depth, int far) {}
	/** Seconds: one step, one more block from the same stop, a number key, and something out of the backpack. */
	static final double STEP = .23, BLOCK = .25, SWITCH = .3, FETCH = 1.5, BETTER = 1.15;
	private Batches() {}
	/**
	 * order: what may go in now, in the order of work; the first one is what is taken otherwise. inHand: its material number, or -1. inBar: bit n is set when material n is in the hotbar.
	 * Another one is only taken when it is no more than one step nearer to the way out, no more than four steps further off, and clearly better. Otherwise 0.
	 */
	public static int pick(List<Spot> order, int inHand, long inBar) {
		if (order.size() < 2) return 0; Spot first = order.getFirst(); if (first.item == inHand && first.far <= 4) return 0; int best = 0; double top = worth(order, first, inHand, inBar) * BETTER;
		for (int i = 1; i < order.size(); i++) { Spot s = order.get(i); if (s.depth < first.depth - 1 || s.far > first.far + 4 || s.item == first.item && s.far >= first.far) continue; double v = worth(order, s, inHand, inBar); if (v > top) { top = v; best = i; } }
		return best;
	}
	/** Blocks of the same material close together, for the time it takes to get there with it in hand. */
	private static double worth(List<Spot> all, Spot s, int inHand, long inBar) {
		int n = 0; for (Spot o : all) if (o.item == s.item && sq(o.x - s.x) + sq(o.y - s.y) + sq(o.z - s.z) <= 16) n++; n = Math.min(n, 12);
		return n / (s.far * STEP + (s.item == inHand ? 0 : bit(inBar, s.item) ? SWITCH : FETCH) + n * BLOCK);
	}
	private static int sq(int d) { return d * d; }
	public static boolean bit(long set, int i) { return i >= 0 && i < 64 && (set >> i & 1) != 0; }
	/** What a spot to stand on is worth: blocks in reach for the ticks they take. steps: to get there. changes: other materials it takes, all in the hotbar. fetches: those that have to come out of the backpack. */
	public static double stance(int near, int steps, int changes, int fetches) { return (near + 1) / (steps * 4.0 + 40 + 2.5 * near + 3 * changes + 30 * fetches); }
	/** How long to put off this material at a stop, in the degrees of turning it is worth: first what is in hand, then the hotbar, there last what the next stops need most, then the backpack. */
	public static double later(boolean inHand, boolean inBar, boolean next) { return inHand ? 0 : !inBar ? 600 : next ? 460 : 400; }
}
