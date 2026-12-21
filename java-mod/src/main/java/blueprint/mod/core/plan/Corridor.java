package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;
import java.util.function.Predicate;

/**
 * Rooms that the finished building leaves no way into: where to leave a gap of one block by two in the wall until the work inside is done.
 * Looks one wall deep, at the level people can walk to from home. A room with an opening or a door of its own needs none and is not named.
 */
public final class Corridor {
	/** The finished building. */
	public interface Finished {
		/** Nobody can walk through this cell. Doors count as open. */
		boolean solid(Cell c);
		/** Something to stand on, when the cell above it is free. */
		boolean floor(Cell c);
		/** A plain block of the blueprint that is not there yet and can be put in last, from outside. */
		boolean closes(Cell c);
	}
	/** cells: the gap. room: where one can stand behind it, inner rooms included. from, to: the steps before and behind the gap. */
	public record Gate(List<Cell> cells, Set<Cell> room, Cell from, Cell to) {}
	/** gates: every gap planned. waits: for each block of a gap the work that has to be done first; a gap without work behind it is not in there. */
	public record Plan(List<Gate> gates, Map<Cell, List<Cell>> waits) {}
	private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
	private record Way(Cell from, Cell wall, Cell to) {}

	private Corridor() {}
	private static boolean stands(Finished f, Cell c) { return !f.solid(c) && !f.solid(c.plus(0, 1, 0)) && f.floor(c.plus(0, -1, 0)); }

	/** inside: the blocks that count as work in a room (machines, loose parts), as far as they are still missing. low, high: how far to look. most: cells looked at in all. */
	public static Plan plan(Cell home, Finished f, Predicate<Cell> inside, Cell low, Cell high, int most, Runnable breathe) {
		Map<Cell, Integer> open = new LinkedHashMap<>(); Map<Cell, Gate> of = new HashMap<>(); List<Gate> gates = new ArrayList<>(); ArrayDeque<Way> ways = new ArrayDeque<>();
		flood(home, null, f, open, ways, of, low, high, most, breathe); int outside = open.size();
		while (!ways.isEmpty()) { // the nearest gap first, because the flood goes outwards
			Way w = ways.poll(); if (open.containsKey(w.to)) continue; if (open.size() >= most) break;
			List<Cell> gap = new ArrayList<>(); for (int i = 0; i < 2; i++) if (f.solid(w.wall.plus(0, i, 0))) gap.add(w.wall.plus(0, i, 0));
			Gate g = new Gate(List.copyOf(gap), new LinkedHashSet<>(), w.from, w.to); gates.add(g); flood(w.to, g, f, open, ways, of, low, high, most, breathe);
		}
		Map<Cell, List<Cell>> waits = new LinkedHashMap<>(); if (gates.isEmpty()) return new Plan(List.of(), waits);
		for (int i = gates.size() - 1; i >= 0; i--) { Gate g = gates.get(i), outer = of.get(g.from); if (outer != null) outer.room.addAll(g.room); } // an inner room is reached through the outer one
		Set<Cell> free = new HashSet<>(); for (Cell c : open.keySet()) { if (outside-- <= 0) break; free.add(c); }
		for (Gate g : gates) { List<Cell> work = work(g, inside, free, breathe); if (!work.isEmpty()) for (Cell c : g.cells) waits.put(c, work); }
		return new Plan(List.copyOf(gates), waits);
	}
	private static void flood(Cell from, Gate g, Finished f, Map<Cell, Integer> open, ArrayDeque<Way> ways, Map<Cell, Gate> of, Cell low, Cell high, int most, Runnable breathe) {
		ArrayDeque<Cell> q = new ArrayDeque<>(List.of(from)); open.putIfAbsent(from, 0); if (g != null) { g.room.add(from); of.put(from, g); }
		for (int n = 0; !q.isEmpty() && open.size() < most; n++) {
			if ((n & 31) == 0) breathe.run(); Cell c = q.poll();
			for (int[] d : SIDES) {
				Cell s = c.plus(d[0], 0, d[1]); if (s.x() < low.x() || s.x() > high.x() || s.z() < low.z() || s.z() > high.z()) continue; Cell to = null;
				if (!f.solid(s) && !f.solid(s.plus(0, 1, 0))) { for (int k = 0; k <= 2 && to == null; k++) { Cell e = s.plus(0, -k, 0); if (k > 0 && f.solid(e)) break; if (f.floor(e.plus(0, -1, 0))) to = e; } }
				else if (stands(f, s.plus(0, 1, 0)) && !f.solid(c.plus(0, 2, 0))) to = s.plus(0, 1, 0);
				if (to == null) { gap(c, s, d, f, ways); continue; }
				if (to.y() > c.y()) gap(c, s, d, f, ways); // over a low wall one gets in, but only while it is low
				if (open.putIfAbsent(to, open.get(c) + 1) == null) { q.add(to); if (g != null) { g.room.add(to); of.put(to, g); } }
			}
		}
	}
	/** Both blocks of the wall there can wait, there is a floor below them and room to stand behind them. */
	private static void gap(Cell c, Cell wall, int[] d, Finished f, ArrayDeque<Way> ways) {
		boolean any = false; for (int i = 0; i < 2; i++) { Cell w = wall.plus(0, i, 0); if (!f.solid(w)) continue; any = true; if (!f.closes(w)) return; }
		Cell to = wall.plus(d[0], 0, d[1]); if (any && f.floor(wall.plus(0, -1, 0)) && stands(f, to)) ways.add(new Way(c, wall, to));
	}
	/** The missing blocks a player in the room can work on and a player outside cannot. */
	private static List<Cell> work(Gate g, Predicate<Cell> inside, Set<Cell> free, Runnable breathe) {
		Set<Cell> l = new LinkedHashSet<>(); int n = 0;
		for (Cell r : g.room) { if ((++n & 31) == 0) breathe.run(); for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = -1; y <= 2; y++) { Cell p = r.plus(x, y, z); if (!l.contains(p) && !over(g, p) && inside.test(p) && !near(p, free)) l.add(p); } }
		return List.copyOf(l);
	}
	/** In the gap or on top of it: that has to wait for the gap itself. */
	private static boolean over(Gate g, Cell p) { for (Cell c : g.cells) if (c.x() == p.x() && c.z() == p.z()) return true; return false; }
	/** Part of the outer side: also done from there. */
	private static boolean near(Cell p, Set<Cell> free) { for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = -3; y <= 1; y++) if (free.contains(p.plus(x, y, z))) return true; return false; }
}
