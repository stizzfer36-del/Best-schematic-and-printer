package blueprint.mod.core.plan;

import java.util.*;

/** When it is safe under the open sky, and what to do when: exposed work by day, crafting and smelting when it is dark or stormy. Times are ticks of the day, 0 is sunrise. */
public final class Daylight {
	private Daylight() {}
	public enum Sky { CLEAR, RAIN, STORM }
	static final int DAY = 24000;

	/** The weather from how much the game darkens the sky (0 to 11): by day rain takes away 3 and a thunderstorm 5. Near dusk and dawn it cannot be told. */
	public static Sky sky(long time, int darkened) {
		int t = Math.floorMod(time, DAY);
		if (t < 1000 || t > 11000 || darkened < 2) return Sky.CLEAR;
		return darkened >= 4 ? Sky.STORM : Sky.RAIN;
	}
	/** Monsters appear outside from this tick of the day on, and until the other one. */
	static int dusk(Sky s) { return s == Sky.CLEAR ? 13188 : 12969; }
	static int dawn(Sky s) { return s == Sky.CLEAR ? 22812 : 23031; }

	/** Seconds until monsters can appear under the open sky; 0 when they already can. */
	public static double light(long time, Sky sky) {
		if (sky == Sky.STORM) return 0;
		int t = Math.floorMod(time, DAY);
		if (t >= dusk(sky) && t < dawn(sky)) return 0;
		return Math.floorMod(dusk(sky) - t, DAY) / 20.0;
	}
	/** Seconds until it is light again; 0 when it is. */
	public static double untilDay(long time, Sky sky) {
		int t = Math.floorMod(time, DAY);
		return t >= dusk(sky) && t < dawn(sky) ? (dawn(sky) - t) / 20.0 : 0;
	}
	/** May work of this length, the way back included, be started outside now? */
	public static boolean go(long time, Sky sky, double seconds) { return light(time, sky) >= seconds * 1.1 + 10; }

	/** after: ids that must be done before it. */
	public record Work(String id, boolean exposed, double seconds, Set<String> after) {
		public Work(String id, boolean exposed, double seconds) { this(id, exposed, seconds, Set.of()); }
	}
	/** The same work in a better order: outside while there is light for it, inside when there is not. Nothing is dropped, and what must come first does. */
	public static List<Work> arrange(List<Work> all, long time, Sky sky) {
		List<Work> todo = new ArrayList<>(all), order = new ArrayList<>();
		Set<String> ids = new HashSet<>(), done = new HashSet<>();
		for (Work w : all) ids.add(w.id());
		double now = time;
		while (!todo.isEmpty()) {
			Work best = null;
			double top = Double.NEGATIVE_INFINITY;
			for (Work w : todo) {
				if (!done.containsAll(w.after().stream().filter(ids::contains).toList())) continue;
				boolean fits = go((long) now, sky, w.seconds());
				double v = w.exposed() ? fits ? 2 : 0 : 1; // sheltered work can wait for the dark
				if (v > top) {
					top = v;
					best = w;
				}
			}
			if (best == null) best = todo.getFirst(); // they wait for each other: as they came
			todo.remove(best);
			order.add(best);
			done.add(best.id());
			now += best.seconds() * 20;
		}
		return order;
	}
}
