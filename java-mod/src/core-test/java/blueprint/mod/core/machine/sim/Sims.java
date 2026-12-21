package blueprint.mod.core.machine.sim;

import blueprint.mod.core.Check;

/** Small helpers for building test worlds, and the comparisons the simulator's tests use. */
final class Sims {
	private Sims() {}
	static Pos p(int x, int y, int z) { return new Pos(x, y, z); }
	/** Places a block with no updates (as if loaded from a blueprint). */
	static void put(TickWorld w, int x, int y, int z, String state) { w.setSilently(p(x, y, z), BlockState.parse(state)); }
	static void fill(TickWorld w, int x0, int y0, int z0, int x1, int y1, int z1, String state) {
		BlockState s = BlockState.parse(state);
		for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) w.setSilently(p(x, y, z), s);
	}
	static int firstIndex(TickWorld w, SimEvent.Type t, java.util.function.Predicate<SimEvent> f) { var ev = w.events(); for (int i = 0; i < ev.size(); i++) if (ev.get(i).type() == t && f.test(ev.get(i))) return i; return -1; }
	static String name(TickWorld w, int x, int y, int z) { return w.get(p(x, y, z)).shortName(); }
	static String shape(TickWorld w, int x, int y, int z) { return w.get(p(x, y, z)).get("shape"); }
	static boolean powered(TickWorld w, int x, int y, int z) { return "true".equals(w.get(p(x, y, z)).get("powered")); }
	/** A straight east-west line of rails at y=1 on stone (silent). */
	static void lineX(TickWorld w, int x0, int x1, String block) { fill(w, x0 - 2, 0, -2, x1 + 2, 0, 2, "minecraft:stone"); for (int x = x0; x <= x1; x++) put(w, x, 1, 0, block + "[shape=east_west]"); }

	static void yes(boolean ok) { Check.that(ok, "not so"); }
	static void yes(boolean ok, String what) { Check.that(ok, what); }
	static void no(boolean ok) { Check.that(!ok, "should not be so"); }
	static void no(boolean ok, String what) { Check.that(!ok, what); }
	static void same(Object want, Object got) { same(want, got, "value"); }
	static void same(Object want, Object got, String what) { if (want instanceof Number a && got instanceof Number b) Check.near(a.doubleValue(), b.doubleValue(), 0, what); else Check.same(want, got, what); }
	static void same(double want, double got, double off) { Check.near(want, got, off, "value"); }
	static void same(double want, double got, double off, String what) { Check.near(want, got, off, what); }
	/** Runs one test and names it when it fails. */
	static void run(String name, Runnable r) { try { r.run(); } catch (AssertionError | RuntimeException e) { throw new AssertionError(name + ": " + e.getMessage(), e); } }
}
