package blueprint.mod.core.run;

/** Several things go wrong at once: which one first. One fixed order, so that two of them never pull at the same keys. */
public final class Urgency {
	private Urgency() {}
	/** The most urgent first. */
	public enum Danger {
		AIR, LAVA, FIRE, FALL, LOW_HEALTH, ATTACKER, HUNGER, DARK, NONE;
		/** Is this one dealt with before that one? */
		public boolean before(Danger o) { return ordinal() < o.ordinal(); }
	}
	/** What is known now. air: ticks of breath left, full is 300. falling: blocks fallen so far. food: 0 to 20. */
	public record State(boolean underWater, int air, boolean inLava, boolean lavaBeside, boolean burning, double falling, double health, double maxHealth, boolean attacker, int food, boolean darkOutside) {}
	/** With this little breath it goes up, and stays up until it has this much again. */
	static final int AIR_LOW = 120, AIR_FINE = 260;
	/** Further than this a fall hurts. */
	static final double FALL = 3.5;
	static final double HEALTH_LOW = 7;
	static final int FOOD_LOW = 6;

	/** The most urgent of all that is wrong. was: what it is dealing with now; it is not left half done. */
	public static Danger first(State s, Danger was) {
		if (s.underWater && s.air < (was == Danger.AIR ? AIR_FINE : AIR_LOW)) return Danger.AIR;
		if (s.inLava || s.lavaBeside) return Danger.LAVA;
		if (s.burning) return Danger.FIRE;
		if (s.falling > FALL) return Danger.FALL;
		if (s.health <= (was == Danger.LOW_HEALTH ? HEALTH_LOW + 3 : HEALTH_LOW) && s.health < s.maxHealth) return Danger.LOW_HEALTH;
		if (s.attacker) return Danger.ATTACKER;
		if (s.food <= FOOD_LOW) return Danger.HUNGER;
		return s.darkOutside ? Danger.DARK : Danger.NONE;
	}

	/** Remembers what is being dealt with. */
	public static final class Order {
		private Danger now = Danger.NONE;
		private int changes;
		public Danger now() { return now; }
		public int changes() { return changes; }
		/** True when something else comes first from now on: then every key is let go before the new action presses its own. */
		public boolean change(State s) {
			Danger d = first(s, now);
			if (d == now) return false;
			now = d;
			changes++;
			return true;
		}
	}
}
