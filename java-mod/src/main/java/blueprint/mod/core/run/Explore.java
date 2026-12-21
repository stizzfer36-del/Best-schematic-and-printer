package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;

/** Walking over ground nobody has checked: where a foot may be set, how far is far enough, and the way back. */
public final class Explore {
	private Explore() {}

	/**
	 * What is known about one place to step on. floorSeen: the block under it was really seen. drop: blocks it goes down beside it, the deepest of the four sides; unseen: sides of which nothing is known.
	 * water, powder, bush, cactus: at the place or right beside it. spikesBelow: pointed dripstone where a slip would end, or as the floor. spikesAbove: dripstone hanging over it. burns: fire, magma, campfire, lava near.
	 */
	public record Ground(boolean floorSeen, int drop, int unseen, boolean water, boolean powder, boolean bush, boolean cactus, boolean spikesBelow, boolean spikesAbove, boolean burns) {}
	/** Falls deeper than this are kept away from while nothing is known about what is down there. */
	static final int DROP = 3;
	/** Why nobody should step there, or null. */
	public static String no(Ground g) {
		if (!g.floorSeen) return "floor not seen";
		if (g.burns) return "burns";
		if (g.powder) return "powder snow";
		if (g.spikesBelow) return "dripstone";
		if (g.water) return "water";
		if (g.bush) return "berry bush";
		if (g.cactus) return "cactus";
		if (g.drop > DROP) return "drop of " + g.drop;
		if (g.spikesAbove) return "dripstone overhead";
		return null;
	}
	/** Ticks more that such a place counts when ways are compared: possible, but not liked. */
	public static double dislike(Ground g) {
		return (g.unseen > 0 ? 3 * g.unseen : 0) + (g.drop > 1 ? 2 * g.drop : 0);
	}

	/** blocks: how far from home. why: what sets the limit. */
	public record Limit(double blocks, String why) {}
	/**
	 * How far away it may go now. pace: blocks per second. daylight: seconds until the mobs come out, 0 at night. food: hunger points in the bag. sheltered: it can shut itself in for the night (blocks in the bag).
	 * Always so that the way back still fits in.
	 */
	public static Limit limit(double health, int hunger, double food, double daylight, boolean sheltered, double pace, double most) {
		if (health <= 8) return new Limit(0, "health is low");
		// sprinting costs the game's .1 per block and 4 make one point: 40 blocks a point, there and back; 7 are kept, below 7 nobody sprints
		double fed = (hunger - 7 + food) * 40 / 2;
		if (fed <= 0) return new Limit(0, "hungry and no food");
		double l = most;
		String why = "far enough";
		if (fed < l) { l = fed; why = "food for the way back"; }
		double day = daylight * pace / 2;
		if (!sheltered && day < l) { l = day; why = "home before dark"; }
		if (sheltered && daylight <= 0 && l > 48) { l = 48; why = "night"; }
		if (health < 14) { double h = most * (health - 8) / 6; if (h < l) { l = h; why = "health"; } }
		return new Limit(Math.max(0, l), why);
	}

	/** The way it came, as places a short walk apart. */
	public static final class Trail {
		static final int APART = 6, MOST = 4000;
		private final List<Cell> l = new ArrayList<>();
		public Trail(Cell home) { l.add(home); }
		public Cell home() { return l.getFirst(); }
		public int size() { return l.size(); }
		public List<Cell> all() { return List.copyOf(l); }
		/** Called with every place it stood on. Coming back to an old place cuts the loop off. */
		public void at(Cell c) {
			for (int i = 0; i < l.size() - 1; i++) if (l.get(i).equals(c)) { l.subList(i + 1, l.size()).clear(); return; }
			if (l.getLast().far(c) < APART) return;
			l.add(c);
			if (l.size() > MOST) for (int i = MOST / 2; i > 0; i -= 2) l.remove(i); // every second one of the old half
		}
		/** The next place on the way home: the earliest one a short walk away, so that bends are cut; one step back along the trail when none is. Never one that lies further on than where it stands, or it would go to and fro at a gap. Null when it is home. */
		public Cell back(Cell from, double hop) {
			if (l.getFirst().equals(from)) return null;
			int here = l.size();
			for (int i = l.size() - 1; i > 0; i--) if (l.get(i).far(from) < 1.5) here = i;
			for (int i = 0; i < here; i++) if (l.get(i).far(from) <= hop) return l.get(i);
			if (here < l.size()) return l.get(here - 1);
			Cell best = null;
			for (Cell c : l) if (!c.equals(from) && (best == null || c.far(from) < best.far(from))) best = c;
			return best;
		}
		/** This one could not be reached: it is not tried again. Home itself always stays. */
		public void lost(Cell c) { for (int i = l.size() - 1; i > 0; i--) if (l.get(i).equals(c)) l.remove(i); }
		/** Blocks of the whole way back. */
		public double length(Cell from) {
			double d = l.getLast().far(from);
			for (int i = 0; i + 1 < l.size(); i++) d += l.get(i).far(l.get(i + 1));
			return d;
		}
	}
}
