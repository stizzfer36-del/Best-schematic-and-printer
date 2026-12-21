package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/**
 * Follows the way of the items: hoppers, droppers, crafters, furnaces, water and carts, from where they start to the chest they should reach, and names the
 * first place where it breaks: full, locked by redstone, facing wrong, missing. What cannot be seen from outside is said to be unseen, never taken for empty.
 */
public final class Line {
	private Line() {}
	public enum Fault { NONE, FULL, LOCKED, FACING, MISSING, NO_POWER, NOT_LOADED, UNKNOWN }
	/** by: how the items came into this place. */
	public record Step(Pos at, String block, String by) {}
	public record Result(Fault fault, Pos at, String says, List<Step> way, List<String> unseen) { public boolean ok() { return fault == Fault.NONE; } }

	private static final int MOST = 4096;

	/** to: the container the items should end in; null: any chest or barrel. design: the blueprint, to say what is missing (may be null). */
	public static Result trace(Grid now, Grid design, Pos from, Pos to) {
		if (now.unseen.contains(from)) return new Result(Fault.NOT_LOADED, from, "the start at " + Grid.say(from) + " is not loaded", List.of(), List.of());
		TickWorld w = TickWorld.of(now.cells, 1); Map<Pos, Pos> back = new HashMap<>(); Map<Pos, String> by = new HashMap<>(); ArrayDeque<Pos> q = new ArrayDeque<>(List.of(from)); back.put(from, null); by.put(from, "start"); Pos end = null, last = from;
		while (!q.isEmpty() && back.size() < MOST) {
			Pos p = q.poll(); last = p;
			if (to != null ? same(w, p, to) : !p.equals(from) && Grid.store(now.at(p))) { end = p; break; }
			for (var n : next(w, now, p).entrySet()) if (!back.containsKey(n.getKey())) { back.put(n.getKey(), p); by.put(n.getKey(), n.getValue()); q.add(n.getKey()); }
		}
		List<Step> way = way(now, back, by, end != null ? end : best(back.keySet(), to, last)); List<String> unseen = new ArrayList<>();
		// First what stops the items on the way that exists, then why the way ends.
		for (int i = 0; i < way.size(); i++) {
			Pos p = way.get(i).at; BlockState s = now.at(p); String n = s.shortName(), here = Verify.name(n) + " at " + Grid.say(p);
			if (now.unseen.contains(p)) return new Result(Fault.NOT_LOADED, p, here + " is not loaded", way, unseen);
			if (n.equals("hopper") && "false".equals(s.get("enabled")) && !(design != null && "false".equals(design.at(p).get("enabled")))) return new Result(Fault.LOCKED, p, here + " is locked: redstone power reaches it", way, unseen);
			if (n.equals("powered_rail") && !"true".equals(s.get("powered")) && i + 1 < way.size() && way.get(i + 1).block.endsWith("rail") && !(design != null && "false".equals(design.at(p).get("powered")))) return new Result(Fault.NO_POWER, p, here + " has no power, a cart stops there", way, unseen);
			if (i > 0 && Grid.holds(s)) { Boolean full = full(now, w, p); if (full == null) unseen.add(here); else if (full) return new Result(Fault.FULL, p, here + " is full", way, unseen); }
			if (n.equals("composter") && "8".equals(s.get("level")) && i > 0 && way.get(i - 1).at.equals(p.up()) && !now.at(p.down()).shortName().equals("hopper")) return new Result(Fault.FULL, p, here + " is full and nothing takes the bone meal", way, unseen);
		}
		if (end != null) return new Result(Fault.NONE, null, "the way is open: " + way.size() + " places" + (unseen.isEmpty() ? "" : ", " + unseen.size() + " of them not looked into"), way, unseen);
		Pos p = way.getLast().at; BlockState s = now.at(p); String here = Verify.name(s.isAir() ? "the open space" : s.shortName()) + " at " + Grid.say(p);
		if (design != null) { Pos lost = lost(now, design, p); if (lost != null) return new Result(Fault.MISSING, lost, Verify.name(design.at(lost).shortName()) + " is missing at " + Grid.say(lost) + ", the items stop at " + here, way, unseen); }
		Dir f = out(s);
		if (f != null) {
			Pos t = p.offset(f); Pos side = beside(now, back.keySet(), p, to);
			if (now.unseen.contains(t)) return new Result(Fault.NOT_LOADED, t, "what is behind " + here + " is not loaded", way, unseen);
			if (design != null && design.at(p).name().equals(s.name()) && out(design.at(p)) != null && out(design.at(p)) != f) return new Result(Fault.FACING, p, here + " faces " + f.id() + ", in the design it faces " + out(design.at(p)).id(), way, unseen);
			if (side != null) return new Result(Fault.FACING, p, here + " faces " + f.id() + ", where nothing takes the items; the next " + Verify.name(now.at(side).shortName()) + " is at " + Grid.say(side), way, unseen);
			return new Result(Fault.MISSING, t, here + " faces " + f.id() + ", and nothing there takes the items", way, unseen);
		}
		if (w.fluidState(p).isWater()) return new Result(Fault.MISSING, p, "the water ends at " + Grid.say(p) + " and nothing takes the items there", way, unseen);
		if (s.shortName().endsWith("rail")) return new Result(Fault.MISSING, p, "no hopper under the rails takes the items out of the cart", way, unseen);
		if (Grid.holds(s)) return new Result(Fault.MISSING, p.down(), "no hopper under " + here + " takes the items out", way, unseen);
		if (way.size() > 1 && !w.behavior(s).blocksMotion(s)) return new Result(Fault.MISSING, p, "the items lie on the ground at " + Grid.say(p) + " and nothing takes them there", way, unseen);
		return new Result(Fault.UNKNOWN, p, "the way is lost at " + here, way, unseen);
	}

	private static boolean same(TickWorld w, Pos p, Pos to) { return p.equals(to) || to.equals(w.otherHalf(p)); }
	/** Where a block sends items by itself, or null. */
	private static Dir out(BlockState s) {
		return switch (s.shortName()) { case "hopper", "dropper" -> { String f = s.get("facing"); yield f == null ? Dir.DOWN : Dir.byId(f); } case "crafter" -> { String o = s.get("orientation"); yield o == null ? null : Dir.byId(o.substring(0, o.indexOf('_'))); } default -> null; };
	}
	/** The places the items can go to from here in one move. */
	private static Map<Pos, String> next(TickWorld w, Grid g, Pos p) {
		Map<Pos, String> m = new LinkedHashMap<>(); BlockState s = g.at(p); String n = s.shortName(); Dir f = out(s); Pos below = p.down();
		if (f != null) {
			Pos t = p.offset(f); BlockState o = g.at(t);
			if (Grid.holds(o) || o.shortName().equals("chest")) { if (!o.shortName().equals("composter") || f == Dir.DOWN) m.put(t, "pushed by the " + n); }
			else if (!n.equals("hopper") && !w.behavior(o).blocksMotion(o)) m.put(t, "thrown out by the " + n);
			else if (n.equals("hopper") && o.shortName().endsWith("rail")) m.put(t, "into a cart");
		}
		if (Grid.holds(s)) {
			if (g.at(below).shortName().equals("hopper") && !m.containsKey(below)) m.put(below, "pulled by the hopper");
			Pos h = w.otherHalf(p); if (h != null) m.put(h, "the other half of the chest");
			if (g.at(below).shortName().endsWith("rail")) m.put(below, "pulled by a hopper cart");
			return m;
		}
		if (n.endsWith("rail")) { rails(g, p, m); if (g.at(below).shortName().equals("hopper")) m.put(below, "out of the cart"); return m; }
		// Loose items: they fall, lie on hoppers, drift with water, or a cart under the floor takes them.
		if (g.at(below).shortName().equals("hopper")) { m.put(below, "picked up by the hopper"); return m; }
		FluidState fs = w.fluidState(p); BlockState b = g.at(below);
		if (g.at(below.down()).shortName().endsWith("rail") && !b.isAir()) m.put(below.down(), "picked up by a hopper cart through the floor");
		if (b.shortName().endsWith("rail")) m.put(below, "falls to the rail");
		if (!w.behavior(b).blocksMotion(b) && p.y() > g.low().y()) { m.put(below, "falls"); if (!fs.isWater()) return m; }
		if (fs.isWater()) {
			double[] v = FluidPush.flow(w, p, fs); Dir d = Math.abs(v[0]) > Math.abs(v[2]) ? v[0] > 0 ? Dir.EAST : Dir.WEST : v[2] > 0 ? Dir.SOUTH : Dir.NORTH;
			if (Math.abs(v[0]) + Math.abs(v[2]) > .1) { Pos t = p.offset(d); if (!w.behavior(g.at(t)).blocksMotion(g.at(t))) m.put(t, "drifts with the water"); }
		}
		return m;
	}
	/** Rails that connect to this one, on the same height or one up or down. */
	private static void rails(Grid g, Pos p, Map<Pos, String> m) {
		String shape = g.at(p).get("shape"); if (shape == null) return;
		for (Dir d : Dir.HORIZONTAL) { if (!shape.contains(d.id()) && !(shape.startsWith("ascending_") && shape.endsWith(d.opposite().id()))) continue; for (int y = -1; y <= 1; y++) { Pos q = p.offset(d).add(0, y, 0); if (g.at(q).shortName().endsWith("rail")) m.put(q, "rides on"); } }
	}
	/** Null: nobody looked inside. */
	private static Boolean full(Grid g, TickWorld w, Pos p) {
		if (!g.contents.containsKey(p)) return null; Pos h = w.otherHalf(p); if (h != null && !g.contents.containsKey(h)) return null;
		for (Pos q : h == null ? List.of(p) : List.of(p, h)) { int used = 0; for (Grid.Stack s : g.contents.get(q)) if (s.count() >= SimContainer.maxStack(s.id())) used++; if (used < Grid.slots(g.at(q))) return false; }
		return true;
	}
	/** The place closest to the goal that was reached; without a goal the last one. */
	private static Pos best(Set<Pos> l, Pos to, Pos last) { if (to == null) return last; Pos b = last; for (Pos p : l) if (p.manhattan(to) < b.manhattan(to) || p.manhattan(to) == b.manhattan(to) && p.compareTo(b) < 0) b = p; return b; }
	private static List<Step> way(Grid g, Map<Pos, Pos> back, Map<Pos, String> by, Pos end) { LinkedList<Step> l = new LinkedList<>(); for (Pos p = end; p != null; p = back.get(p)) l.addFirst(new Step(p, g.at(p).shortName(), by.get(p))); return new ArrayList<>(l); }
	/** A part of the item way the design has right after this place and the world has not. */
	private static Pos lost(Grid now, Grid design, Pos p) {
		BlockState s = design.at(p); Dir f = out(s); List<Pos> l = new ArrayList<>(); if (f != null) l.add(p.offset(f)); l.add(p.down()); for (Dir d : Dir.HORIZONTAL) l.add(p.offset(d));
		for (Pos q : l) { BlockState a = design.at(q); if (!now.unseen.contains(q) && (Grid.holds(a) || a.shortName().equals("chest") || a.shortName().endsWith("rail")) && !now.at(q).name().equals(a.name())) return q; } return null;
	}
	private static Pos beside(Grid g, Set<Pos> seen, Pos p, Pos to) { Pos b = null; for (Dir d : Dir.values()) { Pos q = p.offset(d); if (d == Dir.UP || seen.contains(q) || !Grid.holds(g.at(q))) continue; if (b == null || to != null && q.manhattan(to) < b.manhattan(to)) b = q; } return b; }
}
