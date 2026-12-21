package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;
import java.util.function.Predicate;

/** The beds that were planted, how far they had grown when last seen, and when it is worth going back. Growing only counts while the field is loaded. */
public final class Crops {
	/** Seconds between two chances of a block to grow, on average: 3 of the 4096 blocks of a section every tick. */
	static final double CHANCE = 4096 / 3.0 / 20;
	/** kind: the block. grown: loaded seconds since it was last seen. */
	private static final class Bed { String kind; int age, max; double grown; }
	private final Map<Cell, Bed> beds = new TreeMap<>();
	/** Measured seconds a stage, over all that was watched. */
	private double watched, stages;

	/** Seconds for one stage. soil: the game's points for the bed: 1, and 3 for its own wet farmland, 3/4 for each wet one around it (dry: 1 and 1/4). rows: the same crop stands beside it in both directions or across a corner. */
	public static double stage(double soil, boolean crowded) {
		double f = crowded ? soil / 2 : soil;
		return CHANCE * ((int) (25 / Math.max(1, f)) + 1);
	}
	static final double WET_FIELD = stage(10, true);
	/** Starts as on a wet field planted all over; the more was watched, the more the measurement counts. */
	public double perStage() { return (watched + WET_FIELD * 20) / (stages + 20); }

	/** A look at a bed. */
	public void saw(Cell at, String kind, int age, int max) {
		Bed b = beds.get(at);
		if (b != null && b.kind.equals(kind) && age >= b.age && b.age < b.max && age < max) { // ripe ones may have been ripe for long: they say nothing about the pace
			watched += b.grown;
			stages += age - b.age;
		}
		if (b == null) beds.put(at, b = new Bed());
		b.kind = kind;
		b.age = age;
		b.max = max;
		b.grown = 0;
	}
	public void gone(Cell at) { beds.remove(at); }
	public int size() { return beds.size(); }
	public Set<Cell> beds() { return Collections.unmodifiableSet(beds.keySet()); }
	/** Time went by. */
	public void pass(double seconds, Predicate<Cell> loaded) { beds.forEach((c, b) -> { if (loaded.test(c)) b.grown += seconds; }); }
	private double rest(Bed b) { return Math.max(0, (b.max - b.age) * perStage() - b.grown); }
	/** Beds that should be ripe by now. A bed seen ripe surely is. */
	public int ripe() { return (int) beds.values().stream().filter(b -> rest(b) <= 0).count(); }
	/** Loaded seconds until this share of the beds (0 to 1) should be ripe; infinite without beds. */
	public double until(double share) {
		if (beds.isEmpty()) return Double.POSITIVE_INFINITY;
		double[] r = beds.values().stream().mapToDouble(this::rest).sorted().toArray();
		return r[Math.clamp((int) Math.ceil(share * r.length) - 1, 0, r.length - 1)];
	}
	/** Go now? Yes when most of it is ripe and the harvest is worth the way there and back. */
	public boolean due(double share, double waySeconds, double secondsPerBed) {
		int n = ripe();
		return n > 0 && until(share) <= 0 && n * secondsPerBed >= waySeconds / 4;
	}
	/** Other work that fits in before the harvest, in the order given: each is started only when it ends before the crops are ready, or not much later. */
	public static List<Daylight.Work> meanwhile(List<Daylight.Work> work, double seconds) {
		List<Daylight.Work> l = new ArrayList<>();
		for (Daylight.Work w : work) if (w.seconds() <= seconds * 1.1) {
			l.add(w);
			seconds -= w.seconds();
		}
		return l;
	}
}
