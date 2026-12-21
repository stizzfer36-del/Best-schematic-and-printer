package blueprint.mod.core.plan;

import blueprint.mod.core.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;

/** Where the crafting tables and furnaces stand that this mod set up or used, remembered for one world, and whether walking to one is quicker than setting up another. */
public final class Stations {
	/** kind: "table" or "furnace". own: set up by this mod. */
	public record Place(String kind, Cell at, boolean own, long seen) {}
	/** at null: set one up here. */
	public record Choice(Cell at, double seconds) {}
	private static final class Saved { int version = 1; List<Place> places = new ArrayList<>(); }
	/** Blocks a second on foot, with the turns a real way has. */
	static final double PACE = 3.2;
	private final Path file;
	private final Map<Cell, Place> all = new LinkedHashMap<>();
	/** file null: only kept in memory. */
	public Stations(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s != null && s.places != null) for (Place p : s.places) if (p != null && p.at() != null && p.kind() != null) all.put(p.at(), p);
	}
	public synchronized void saw(String kind, Cell at, boolean own, long now) {
		Place was = all.get(at);
		boolean mine = own || was != null && was.kind().equals(kind) && was.own();
		all.put(at, new Place(kind, at, mine, now));
		if (was == null || !was.kind().equals(kind) || was.own() != mine) save();
	}
	public synchronized void gone(Cell at) { if (all.remove(at) != null) save(); }
	public synchronized List<Place> of(String kind) { return all.values().stream().filter(p -> p.kind().equals(kind)).toList(); }
	private void save() {
		if (file == null) return;
		Saved s = new Saved();
		s.places.addAll(all.values());
		try { Disk.write(file, Disk.GSON.toJson(s)); } catch (IOException e) { /* the next one that is found tries again */ }
	}

	/**
	 * The quickest place to work. usable: still standing and may be used. carried: one is in the bag. make: seconds to make one (infinite when it cannot be made). most: blocks a walk may be long.
	 * The walk counts both ways, because the work goes on here afterwards. Null: neither a place nor a way to make one.
	 */
	public static Choice choose(Cell here, Collection<Place> places, Predicate<Place> usable, boolean carried, double make, int most) {
		double set = (carried ? 0 : make) + 2;
		Choice best = Double.isFinite(set) ? new Choice(null, set) : null;
		for (Place p : places) {
			int steps = here.steps(p.at());
			double s = 2 * Math.max(0, steps - 4) / PACE;
			if (steps > most || best != null && s >= best.seconds() || !usable.test(p)) continue;
			best = new Choice(p.at(), s);
		}
		return best;
	}
}
