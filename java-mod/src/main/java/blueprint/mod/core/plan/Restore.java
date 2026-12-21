package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;

/** Decides, block by block, what a repair does: put in what is missing, set what a click can set, take out what is wrong. Somebody's own work is never taken out without being asked. */
public final class Restore {
	/** What the comparison with the blueprint says. TURNED: the right block in the wrong state. EXTRA: something where the blueprint has air. */
	public enum State { RIGHT, MISSING, WRONG, TURNED, EXTRA, UNSEEN }
	public enum Fix { NOTHING, PLACE, SET, REPLACE, CLEAR, LEAVE, UNSEEN }
	/** settable: clicking it, or adding to it, makes it right. byHand: a player can place what belongs here. natural: ground or plants. own: a kind of block the blueprint uses. holds: a chest or the like. risk: why breaking it is a bad idea (water beside it, no tool), or empty. */
	public record Found(State state, boolean settable, boolean byHand, boolean natural, boolean own, boolean holds, boolean breakable, String risk) {}
	public record Do(Fix fix, String why) {}
	private Restore() {}
	/** extras: the player asked for what stands in the blueprint's air to go too. */
	public static Do decide(Found f, boolean extras) {
		switch (f.state) {
			case RIGHT: return new Do(Fix.NOTHING, ""); case UNSEEN: return new Do(Fix.UNSEEN, "not loaded");
			case MISSING: return f.byHand ? new Do(Fix.PLACE, "") : new Do(Fix.LEAVE, "cannot be placed by hand");
			case TURNED: if (f.settable) return new Do(Fix.SET, ""); if (!f.byHand) return new Do(Fix.LEAVE, "cannot be placed by hand"); break;
			case WRONG: if (!f.byHand) return new Do(Fix.LEAVE, "cannot be placed by hand"); if (!f.natural && !f.own) return new Do(Fix.LEAVE, "a block of another kind, looks like somebody's work"); break;
			case EXTRA: if (!extras) return new Do(Fix.LEAVE, "more than the blueprint has, not asked to remove it"); break;
		}
		if (f.holds) return new Do(Fix.LEAVE, "holds something"); if (!f.breakable) return new Do(Fix.LEAVE, "cannot be broken"); if (f.risk != null && !f.risk.isEmpty()) return new Do(Fix.LEAVE, f.risk);
		return new Do(f.state == State.EXTRA ? Fix.CLEAR : Fix.REPLACE, "");
	}
	/** The order to take blocks out: from the top in bands of three, inside a band always the nearest one next. */
	public static List<Cell> out(Collection<Cell> cells, Cell from) {
		if (cells.isEmpty()) return List.of(); int top = Integer.MIN_VALUE; for (Cell c : cells) top = Math.max(top, c.y()); TreeMap<Integer, List<Cell>> bands = new TreeMap<>(); for (Cell c : cells) bands.computeIfAbsent((top - c.y()) / 3, k -> new ArrayList<>()).add(c);
		List<Cell> l = new ArrayList<>(); Cell at = from; for (List<Cell> b : bands.values()) { Collections.sort(b); while (!b.isEmpty()) { int best = 0; if (b.size() <= 1500) for (int i = 1; i < b.size(); i++) if (key(b.get(i), at) < key(b.get(best), at)) best = i; at = b.remove(best); l.add(at); } }
		return l;
	}
	private static double key(Cell c, Cell at) { return c.far(at) - .5 * c.y(); }
	/** One line for the screen. */
	public static String line(Map<Fix, Integer> n) {
		int all = 0; List<String> l = new ArrayList<>(); for (var e : List.of(Map.entry(Fix.PLACE, "missing"), Map.entry(Fix.SET, "to set"), Map.entry(Fix.REPLACE, "to take out and place again"), Map.entry(Fix.CLEAR, "extra blocks to remove"), Map.entry(Fix.LEAVE, "left alone"), Map.entry(Fix.UNSEEN, "not loaded"))) { int k = n.getOrDefault(e.getKey(), 0); all += k; if (k > 0) l.add(k + " " + e.getValue()); }
		return all == 0 ? "nothing to repair" : String.join(", ", l);
	}
}
