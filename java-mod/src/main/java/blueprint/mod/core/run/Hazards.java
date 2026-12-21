package blueprint.mod.core.run;

import java.util.*;

/** Mobs that were seen, and the way: go on, go round them, or wait out of their sight. In health and ticks. */
public final class Hazards {
	private Hazards() {}
	/** reach: blocks from which it can hurt. notice: blocks from which it comes after the character. pace: blocks per tick. harm: health one hit costs, armour counted. every: ticks between two hits. */
	public record Threat(String what, double x, double y, double z, double reach, double notice, double pace, double harm, double every) {}
	public enum Way { DIRECT, DETOUR, SHELTER, STAY }
	public record Choice(Way way, double cost, String why) {}
	/** What one lost point of health costs: about how long it takes to come back. */
	public static final double HEALTH = 80;
	/** Health that must be left at the end of the way. */
	static final double KEEP = 6;

	/** Health expected to be lost by being at this place for one tick. */
	public static double at(List<Threat> all, double x, double y, double z) {
		double sum = 0;
		for (Threat t : all) {
			double d = Math.hypot(Math.hypot(t.x - x, t.z - z), (t.y - y) * 1.5), hit = t.harm / Math.max(1, t.every);
			if (d <= t.reach) sum += hit;
			else if (d < t.notice) sum += hit * .5 * Math.pow((t.notice - d) / Math.max(.1, t.notice - t.reach), 2); // it may see him and come: more likely the nearer
		}
		return sum;
	}
	/** The same along a way of cells {x, y, z}: each is passed in this many ticks. */
	public static double along(List<Threat> all, List<double[]> way, double ticksPerCell) {
		double sum = 0;
		for (double[] c : way) sum += at(all, c[0], c[1], c[2]) * ticksPerCell;
		return sum;
	}
	private static double cost(double ticks, double lost, double health) {
		if (!Double.isFinite(ticks)) return Double.POSITIVE_INFINITY;
		double left = health - lost;
		double worse = left < KEEP ? 50 * (KEEP - left) : 0; // low health weighs far more than time
		return ticks + (lost + worse) * HEALTH;
	}
	/**
	 * Ticks and expected loss of health for each choice; a choice that does not exist has endless ticks.
	 * shelter: ticks to the hiding place, with the usual wait there and the way afterwards.
	 */
	public static Choice choose(double direct, double directLost, double detour, double detourLost, double shelter, double shelterLost, double health) {
		double a = cost(direct, directLost, health), b = cost(detour, detourLost, health), c = cost(shelter, shelterLost, health);
		String all = String.format(Locale.ROOT, "straight %.0f ticks and %.1f health, round %.0f and %.1f, shelter %.0f and %.1f", direct, directLost, detour, detourLost, shelter, shelterLost);
		if (Double.isInfinite(a) && Double.isInfinite(b) && Double.isInfinite(c)) return new Choice(Way.STAY, a, "no way and no shelter");
		if (a <= b && a <= c) return new Choice(Way.DIRECT, a, all);
		return b <= c ? new Choice(Way.DETOUR, b, all) : new Choice(Way.SHELTER, c, all);
	}
}
