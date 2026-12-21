package blueprint.mod.core.machine.sim;

/**
 * A player standing still at an AFK spot: the anchor that loads chunks, lets mobs spawn (24-128 blocks), keeps mobs
 * from despawning (within 32) and wanders them (within 32, via the no-action timer). Optionally it attacks mobs that
 * come into reach, like a player holding the attack key with a sword (for XP and player-kill drops).
 */
public final class Player {
	public double x, y, z;
	public double eyeHeight = 1.62;
	/** Mobs may target the player (zombies path to it, creepers swell near it). */
	public boolean targetable = true;
	/** Attack settings: damage per hit, ticks between hits, reach (Java 1.20.5+ entity interaction range 3). */
	public boolean attacking;
	public float attackDamage = 8.0f;
	public int attackInterval = 13;
	public double reach = 3.0;
	public int looting;
	/** Sweep attack: mobs within 1 block of the target take 1 damage (Sweeping Edge raises this). */
	public float sweepDamage = 1.0f;
	/** Wears a carved pumpkin (endermen ignore its gaze). */
	public boolean pumpkin = true;
	/** Bad Omen level (0 = none); turned into Raid Omen when standing in a village. */
	public int badOmen;
	int attackCooldown;

	public Player(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }

	public double distSq(double px, double py, double pz) { double dx = x - px, dy = y - py, dz = z - pz; return dx * dx + dy * dy + dz * dz; }
	public double eyeY() { return y + eyeHeight; }

	/** Turns on attacking with a weapon: damage per hit, ticks between hits, Looting level. */
	public Player attack(float damage, int intervalTicks, int lootingLevel) {
		attacking = true; attackDamage = damage; attackInterval = Math.max(1, intervalTicks); looting = lootingLevel; return this;
	}

	@Override public String toString() { return String.format("player@%.1f,%.1f,%.1f", x, y, z); }
}
