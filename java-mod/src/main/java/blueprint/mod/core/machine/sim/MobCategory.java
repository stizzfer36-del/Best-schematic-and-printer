package blueprint.mod.core.machine.sim;

/**
 * Java's MobCategory: cap per 289 chunks, whether it is a "persistent" (friendly) category that spawns only every
 * 400 gt, and the despawn distances (mechanics mob_spawning, mob_despawn).
 */
public enum MobCategory {
	MONSTER(70, false, 128, 32),
	CREATURE(10, true, 128, 32),
	AMBIENT(15, true, 128, 32),
	AXOLOTLS(5, false, 128, 32),
	UNDERGROUND_WATER_CREATURE(5, false, 128, 32),
	WATER_CREATURE(5, false, 128, 32),
	WATER_AMBIENT(20, false, 64, 32),
	MISC(-1, true, 128, 32);

	public final int cap;
	/** Java's isFriendly/isPersistent flag: spawns only on ticks where gameTime % 400 == 0. */
	public final boolean friendly;
	public final int despawnDistance, noDespawnDistance;

	MobCategory(int cap, boolean friendly, int despawn, int noDespawn) {
		this.cap = cap; this.friendly = friendly; this.despawnDistance = despawn; this.noDespawnDistance = noDespawn;
	}
}
