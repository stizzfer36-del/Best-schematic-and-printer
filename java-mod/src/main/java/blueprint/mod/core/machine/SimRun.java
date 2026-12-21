package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Lets a build run in the simulator for a while and says what came out. Bounded in ticks and time, meant for a thread of its own. */
public final class SimRun {
	private SimRun() {}
	/** ticks: game ticks to play at most. seconds: real time at most. player: where somebody stands (null: nobody, so no mobs come). grown: plants start at random ages, as in a farm that has run for a while. */
	public record Want(int ticks, double seconds, long seed, double[] player, boolean grown, boolean night, String dimension) {
		public static Want of(int ticks, double seconds) { return new Want(ticks, seconds, 1, null, true, false, "overworld"); }
		public Want at(double x, double y, double z) { return new Want(ticks, seconds, seed, new double[]{x, y, z}, grown, night, dimension); }
		public Want in(String dimension) { return new Want(ticks, seconds, seed, player, grown, night, dimension); }
	}
	/**
	 * ended: "ran", "time" (the time limit came first) or "stopped". got: items that came into the containers that keep them. perHour: the same as a rate, from the later part of the run.
	 * moves: how often each working part switched on (see {@link #on}). judged: false when the run cannot stand for the real build; why then says so.
	 */
	public record Report(String ended, long ticks, Map<String, Integer> got, Map<String, Double> perHour, Map<Pos, Integer> moves, List<String> notes, boolean judged, String why) {
		public double all() { return perHour.values().stream().mapToDouble(d -> d).sum(); }
		public double share() { return ticks / 72000.0; }
	}

	/** Is this part of a machine on? The same question is asked of the real world, tick by tick, so that both counts mean the same. */
	public static boolean on(BlockState s) {
		return switch (s.shortName()) {
			case "piston", "sticky_piston" -> "true".equals(s.get("extended"));
			case "dispenser", "dropper", "crafter" -> "true".equals(s.get("triggered"));
			case "redstone_lamp" -> "true".equals(s.get("lit"));
			case "observer", "detector_rail" -> "true".equals(s.get("powered"));
			default -> false;
		};
	}
	public static boolean part(BlockState s) { return switch (s.shortName()) { case "piston", "sticky_piston", "dispenser", "dropper", "crafter", "redstone_lamp", "observer", "detector_rail" -> true; default -> false; }; }

	public static Report run(Grid g, Want want, BooleanSupplier stop) {
		long began = System.nanoTime(); List<String> notes = new ArrayList<>(); Set<Pos> dupers = Dupers.find(g); List<String> blind = g.blind();
		TickWorld w = world(g, want, notes); Map<Pos, Integer> moves = new TreeMap<>(); Map<Pos, Boolean> was = new HashMap<>();
		List<Pos> parts = g.all(SimRun::part); for (Pos p : parts) { moves.put(p, 0); was.put(p, on(w.get(p))); }
		List<Pos> stores = g.all(Grid::store); Map<String, Integer> first = count(w, stores), half = null; long halfAt = 0; w.updateAll(); String ended = "ran"; long t = 0;
		for (; t < want.ticks; t++) {
			if ((t & 15) == 0) { if (stop != null && stop.getAsBoolean()) { ended = "stopped"; break; } double spent = (System.nanoTime() - began) / 1e9; if (spent > want.seconds) { ended = "time"; break; } if (half == null && t > 0 && (t >= want.ticks / 3 || spent > want.seconds / 3)) { half = count(w, stores); halfAt = t; } }
			w.step(1);
			for (Pos p : parts) { boolean on = on(w.get(p)); if (on && !was.put(p, on)) moves.merge(p, 1, Integer::sum); else if (!on) was.put(p, false); }
		}
		Map<String, Integer> last = count(w, stores), got = less(last, first); Map<String, Double> rate = new TreeMap<>();
		if (t > 0) { Map<String, Integer> late = half == null ? got : less(last, half); long over = half == null ? t : t - halfAt; boolean use = late.values().stream().mapToInt(i -> i).sum() * 2 >= got.values().stream().mapToInt(i -> i).sum() / 2; for (var e : (use ? late : got).entrySet()) rate.put(e.getKey(), e.getValue() * 72000.0 / (use ? over : t)); }
		if (w.spilled) notes.add("water or items ran out of the build at its edge");
		String why = !dupers.isEmpty() ? "it holds a duper: " + Dupers.SAYS : !blind.isEmpty() ? "blocks the simulator cannot play: " + String.join(", ", blind) : !g.unseen.isEmpty() ? "part of it is not loaded" : ended.equals("stopped") ? "the run was stopped" : t < 200 ? "the run was too short" : "";
		return new Report(ended, t, got, rate, moves, List.copyOf(notes), why.isEmpty(), why);
	}

	/** The build as a world, with what was seen in its containers; plants at random ages when asked. */
	static TickWorld world(Grid g, Want want, List<String> notes) {
		TickWorld w = TickWorld.of(g.cells, want.seed); Pos lo = g.low(), hi = g.high(); w.keepInside(lo.add(-9, -4, -9), hi.add(9, 12, 9)); w.keepEvents = 20_000;
		g.contents.forEach((p, l) -> { for (Grid.Stack s : l) w.fill(p, s.slot(), s.id(), s.count()); });
		int closed = 0; for (Pos p : g.all(Grid::holds)) if (!g.contents.containsKey(p) && !Grid.store(g.at(p)) && !g.at(p).shortName().equals("hopper") && !g.at(p).shortName().equals("composter")) closed++; if (closed > 0) notes.add(closed + " machines nobody looked into start empty here");
		for (Grid.Cart c : g.carts) CartModule.spawn(w, c.id(), c.x(), c.y(), c.z());
		MobWorld m = MobWorld.of(w); m.light.recheckInterval = 200; m.minY = lo.y() - 4; m.dimension = want.dimension.equals("the_nether") ? Dimension.NETHER : want.dimension.equals("the_end") ? Dimension.END : Dimension.OVERWORLD;
		m.biome = m.dimension == Dimension.NETHER ? Biome.netherWastes() : m.dimension == Dimension.END ? Biome.theEnd() : Biome.plains();
		m.daylightCycle = !want.night; if (want.player != null) { m.anchor(want.player[0], want.player[1], want.player[2]).targetable = false; g.spawners.forEach(m.spawnerTypes::put); }
		if (want.grown) { Random r = new Random(want.seed); for (var e : g.cells.entrySet()) { String n = e.getValue().shortName(); int most = switch (n) { case "sugar_cane", "cactus" -> 16; case "wheat", "carrots", "potatoes" -> 7; case "beetroots", "nether_wart" -> 3; default -> 0; }; if (most > 0) w.forceGrowthStage(e.getKey(), r.nextInt(most)); } }
		return w;
	}
	private static Map<String, Integer> count(TickWorld w, List<Pos> l) { Map<String, Integer> m = new TreeMap<>(); for (Pos p : l) w.container(p).forEach((k, v) -> m.merge(k, v, Integer::sum)); return m; }
	private static Map<String, Integer> less(Map<String, Integer> a, Map<String, Integer> b) { Map<String, Integer> m = new TreeMap<>(); a.forEach((k, v) -> { int n = v - b.getOrDefault(k, 0); if (n > 0) m.put(k, n); }); return m; }
}
