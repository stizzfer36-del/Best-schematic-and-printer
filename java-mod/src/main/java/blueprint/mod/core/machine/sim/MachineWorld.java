package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Per-world state of the machine module: furnace and crafter block entities, daylight
 * detectors, sheared-entity marks and tool wear. Runs at the end of the tick: furnaces and crafters,
 * daylight detectors, pressure plates and tripwires.
 */
public final class MachineWorld {
	final TreeMap<Pos, Furnace.State> furnaces = new TreeMap<>();
	final TreeMap<Pos, Crafter.State> crafters = new TreeMap<>();
	final TreeSet<Pos> composters = new TreeSet<>(), detectors = new TreeSet<>();
	final Set<Integer> sheared = new HashSet<>();
	final Map<String, Integer> toolDamage = new HashMap<>();
	long dayTimeOffset = 6000; // noon at game time 0
	private boolean scanned;
	private int lastScanSize = -1;

	private MachineWorld() {}

	public static MachineWorld of(TickWorld w) { return w.attachment("machine", MachineWorld::new); }

	/** Time of day used by daylight detectors: game time plus this offset (default 6000 = noon at game time 0). */
	public void setDayTime(TickWorld w, long dayTime) { dayTimeOffset = dayTime - w.gameTime(); }
	public long dayTime(TickWorld w) { return w.gameTime() + dayTimeOffset; }

	static void install(TickWorld w) {
		MachineWorld m = of(w);
		w.addSystem(new WorldSystem() {
			public When phase() { return When.END; }
			public void tick(TickWorld w) { m.end(w); }
		});
	}

	// ------------------------------------------------------------------------------------------------ registry

	static boolean isFurnace(BlockState s) { return S.is(s, "furnace") || S.is(s, "smoker") || S.is(s, "blast_furnace"); }

	void track(Pos p, BlockState s) {
		if (isFurnace(s)) furnaces.computeIfAbsent(p, k -> new Furnace.State(s.shortName()));
		else if (S.is(s, "crafter")) crafters.computeIfAbsent(p, k -> new Crafter.State());
		else if (S.is(s, "composter")) composters.add(p);
		else if (S.is(s, "daylight_detector")) detectors.add(p);
	}

	/** The furnace block entity at {@code p}, created on first use; null if no furnace is there. */
	public Furnace.State furnace(TickWorld w, Pos p) {
		BlockState s = w.get(p);
		if (!isFurnace(s)) return null;
		Furnace.State f = furnaces.get(p);
		if (f == null || !f.type.equals(s.shortName())) { f = new Furnace.State(s.shortName()); furnaces.put(p, f); }
		return f;
	}

	/** The crafter block entity at {@code p}, created on first use; null if no crafter is there. */
	public Crafter.State crafter(TickWorld w, Pos p) {
		if (!S.is(w.get(p), "crafter")) return null;
		return crafters.computeIfAbsent(p, k -> new Crafter.State());
	}

	/** Finds machines placed without updates (blueprints, setSilently): once, then whenever the block count changes, at most every 200 gt. */
	private void scan(TickWorld w) {
		int size = w.blocks().size();
		if (scanned && (size == lastScanSize || w.gameTime() % 200 != 0)) return;
		scanned = true; lastScanSize = size;
		for (var e : w.blocks().entrySet()) track(e.getKey(), e.getValue());
	}

	// ------------------------------------------------------------------------------------------------ tick

	private void end(TickWorld w) {
		scan(w);
		furnaces.entrySet().removeIf(e -> !isFurnace(w.get(e.getKey())));
		crafters.keySet().removeIf(p -> !S.is(w.get(p), "crafter"));
		composters.removeIf(p -> !S.is(w.get(p), "composter"));
		detectors.removeIf(p -> !S.is(w.get(p), "daylight_detector"));
		for (Pos p : new ArrayList<>(furnaces.keySet())) Furnace.serverTick(w, p, furnaces.get(p));
		for (Pos p : new ArrayList<>(crafters.keySet())) Crafter.serverTick(w, p, crafters.get(p));
		if (w.gameTime() % 20 == 0) for (Pos p : new ArrayList<>(detectors)) DaylightDetector.update(w, p);
		Triggers.entities(w);
	}

	// ------------------------------------------------------------------------------------------------ tool wear

	/** Adds wear to the tool in a dispenser slot; returns true if the tool breaks. */
	boolean damageTool(Pos pos, int slot, String id, int amount, int max) {
		String k = pos + "|" + slot + "|" + id;
		int d = toolDamage.merge(k, amount, Integer::sum);
		if (d >= max) { toolDamage.remove(k); return true; }
		return false;
	}
	/** Wear so far of the tool in a dispenser slot. */
	public int toolDamage(Pos pos, int slot, String id) { return toolDamage.getOrDefault(pos + "|" + slot + "|" + S.ns(id), 0); }
}
