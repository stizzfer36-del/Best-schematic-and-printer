package blueprint.mod.core.plan;

import java.util.*;

/** How much food a trip needs. One "point" is one unit of hunger or saturation; the game takes one away for every 4 exhaustion. */
public final class Rations {
	private Rations() {}
	/** Points a second. Sprinting costs 0.1 exhaustion a metre at 5.6 m/s, breaking a block 0.005, plain walking nothing. */
	public enum Work {
		CRAFT(0), BUILD(.03), MINE(.02), GATHER(.06), TRAVEL(.14);
		public final double rate;
		Work(double rate) { this.rate = rate; }
	}
	/** Healing one health point costs 6 exhaustion. */
	public static final double HEAL = 1.5;
	/** Below seven the game does not let the character sprint. */
	public static final int SPRINT = 7;

	/** points: hunger; saturation: what one piece restores of it. */
	public record Food(String id, int points, double saturation, int have) {
		public double worth() { return points + saturation; }
	}
	/** missing: points nobody has food for. */
	public record Pack(Map<String, Integer> take, double missing) {
		public int pieces() { return take.values().stream().mapToInt(i -> i).sum(); }
		public boolean enough() { return missing <= 0; }
	}

	/** What a trip uses up; travel is the part of it spent running there and back. */
	public static double need(Work work, double seconds, double travelSeconds, double healthToHeal) {
		double at = Math.max(0, seconds - travelSeconds);
		return at * work.rate + Math.min(seconds, travelSeconds) * Work.TRAVEL.rate + Math.max(0, healthToHeal) * HEAL;
	}
	/** What the body has left before it can no longer sprint. */
	public static double body(int level, double saturation) { return Math.max(0, level - SPRINT) + Math.max(0, saturation); }
	public static double carried(List<Food> foods) { return foods.stream().mapToDouble(f -> f.worth() * f.have()).sum(); }

	/** The pieces to take along for this many points: the most filling first, so that they take few slots, and no more than needed. */
	public static Pack pack(double points, List<Food> foods) {
		Map<String, Integer> take = new LinkedHashMap<>();
		List<Food> l = new ArrayList<>(foods);
		l.sort(Comparator.comparingDouble(Food::worth).reversed().thenComparing(Food::id));
		for (Food f : l) {
			if (points <= 1e-9) break;
			if (f.worth() <= 0 || f.have() <= 0) continue;
			int n = Math.min(f.have(), (int) Math.ceil(points / f.worth() - 1e-9));
			take.merge(f.id(), n, Integer::sum);
			points -= n * f.worth();
		}
		return new Pack(take, Math.max(0, points <= 1e-9 ? 0 : points));
	}
	/** Seconds of this work until the character could no longer sprint. */
	public static double lasts(Work work, int level, double saturation, double carriedPoints) {
		return work.rate <= 0 ? Double.POSITIVE_INFINITY : (body(level, saturation) + Math.max(0, carriedPoints)) / work.rate;
	}
}
