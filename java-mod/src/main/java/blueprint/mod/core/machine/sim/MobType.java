package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * A mob type: Java's EntityType size, attributes (health, movement speed, follow range, armor), category, spawn
 * placement and spawn rule (SpawnPlacements), XP for a player kill, loot, and flags (fire immune, undead, floats in
 * water, immune to fall damage, burns in daylight). {@link #create} makes the right {@link Mob}.
 */
public final class MobType {
	public enum Placement { ON_GROUND, IN_WATER, IN_LAVA, NO_RESTRICTIONS }
	/** Which SpawnPlacements predicate applies (see {@link SpawnRules}). */
	public enum Rule { MONSTER, ANY_LIGHT_MONSTER, ANIMAL, ARMADILLO, SLIME, MAGMA_CUBE, GHAST, ZOMBIFIED_PIGLIN, PIGLIN, HUSK, STRAY, DROWNED, GUARDIAN, PATROL, ALWAYS, NEVER }
	@FunctionalInterface public interface Factory { Mob make(TickWorld w, MobType t, double x, double y, double z); }

	public final String id;
	public MobCategory category = MobCategory.MONSTER;
	public double width = 0.6, height = 1.95;
	public float maxHealth = 20, armor = 0;
	public double speed = 0.25, followRange = 16;
	public boolean fireImmune, undead, floats = true, fallImmune, breathesUnderwater, burnsInDay, hostile = true, despawns = true;
	public Placement placement = Placement.ON_GROUND;
	public Rule rule = Rule.MONSTER;
	public int xp = 5, maxCluster = 4;
	public Loot.Table loot = Loot.NONE;
	Factory factory = (w, t, x, y, z) -> new Mob(w, t, x, y, z);

	private MobType(String id) { this.id = id; }

	public Mob create(TickWorld w, double x, double y, double z) { return factory.make(w, this, x, y, z); }
	public double eyeHeight() { return height * 0.85; }

	private static final Map<String, MobType> REG = new LinkedHashMap<>();
	public static MobType get(String id) {
		String k = id.startsWith("minecraft:") ? id.substring(10) : id;
		MobType t = REG.get(k);
		if (t == null) throw new IllegalArgumentException("unknown mob type " + id);
		return t;
	}
	public static boolean exists(String id) { return REG.containsKey(id.startsWith("minecraft:") ? id.substring(10) : id); }
	public static Collection<MobType> all() { return Collections.unmodifiableCollection(REG.values()); }

	private static MobType def(String id) { MobType t = new MobType(id); REG.put(id, t); return t; }
	private MobType size(double w, double h) { width = w; height = h; return this; }
	private MobType hp(float h) { maxHealth = h; return this; }
	private MobType spd(double s) { speed = s; return this; }
	private MobType range(double r) { followRange = r; return this; }
	private MobType loot(Loot.Table l) { loot = l; return this; }
	private MobType rule(Rule r) { rule = r; return this; }
	private MobType make(Factory f) { factory = f; return this; }
	private MobType xp(int x) { xp = x; return this; }
	private MobType undeadSun() { undead = true; burnsInDay = true; breathesUnderwater = true; return this; }
	private MobType passive() { hostile = false; category = MobCategory.CREATURE; rule = Rule.ANIMAL; despawns = false; return this; }

	static {
		// ---- overworld monsters
		def("zombie").size(0.6, 1.95).hp(20).spd(0.23).range(35).undeadSun().loot(Loot.ZOMBIE).floats = false;
		get("zombie").armor = 2;
		def("zombie_villager").size(0.6, 1.95).hp(20).spd(0.23).range(35).undeadSun().loot(Loot.ZOMBIE).floats = false;
		get("zombie_villager").armor = 2;
		def("husk").size(0.6, 1.95).hp(20).spd(0.23).range(35).loot(Loot.ZOMBIE).rule(Rule.HUSK).floats = false;
		get("husk").undead = true; get("husk").breathesUnderwater = true; get("husk").armor = 2;
		def("drowned").size(0.6, 1.95).hp(20).spd(0.23).range(35).undeadSun().loot(Loot.DROWNED).rule(Rule.DROWNED).placement = Placement.IN_WATER;
		get("drowned").floats = false; get("drowned").armor = 2;
		def("skeleton").size(0.6, 1.99).hp(20).spd(0.25).undeadSun().loot(Loot.SKELETON);
		def("stray").size(0.6, 1.99).hp(20).spd(0.25).undeadSun().loot(Loot.STRAY).rule(Rule.STRAY);
		def("bogged").size(0.6, 1.99).hp(16).spd(0.25).undeadSun().loot(Loot.SKELETON);
		def("wither_skeleton").size(0.7, 2.4).hp(20).spd(0.25).loot(Loot.WITHER_SKELETON).fireImmune = true;
		get("wither_skeleton").undead = true; get("wither_skeleton").breathesUnderwater = true;
		def("creeper").size(0.6, 1.7).hp(20).spd(0.25).loot(Loot.CREEPER).make(Mob.Creeper::new);
		def("spider").size(1.4, 0.9).hp(16).spd(0.3).loot(Loot.SPIDER);
		def("cave_spider").size(0.7, 0.5).hp(12).spd(0.3).loot(Loot.SPIDER);
		def("enderman").size(0.6, 2.9).hp(40).spd(0.3).range(64).loot(Loot.ENDERMAN).floats = false;
		def("endermite").size(0.4, 0.3).hp(8).spd(0.25).xp(3);
		def("witch").size(0.6, 1.95).hp(26).spd(0.25).loot(Loot.WITCH);
		def("slime").size(0.52, 0.52).hp(1).spd(0.3).loot(Loot.SLIME).rule(Rule.SLIME).make((w, t, x, y, z) -> new Mob.Slime(w, t, x, y, z, -1));
		def("silverfish").size(0.4, 0.3).hp(8).spd(0.25);
		def("phantom").size(0.9, 0.5).hp(20).spd(0.25).undeadSun().rule(Rule.NEVER).fallImmune = true;
		def("pillager").size(0.6, 1.95).hp(24).spd(0.35).range(32).loot(Loot.PILLAGER).rule(Rule.PATROL);
		def("vindicator").size(0.6, 1.95).hp(24).spd(0.35).range(12).loot(Loot.VINDICATOR).rule(Rule.NEVER);
		def("evoker").size(0.6, 1.95).hp(24).spd(0.5).range(12).loot(Loot.EVOKER).xp(10).rule(Rule.NEVER);
		def("ravager").size(1.95, 2.2).hp(100).spd(0.3).range(32).loot(Loot.RAVAGER).xp(20).rule(Rule.NEVER);
		def("guardian").size(0.85, 0.85).hp(30).spd(0.5).xp(10).loot(Loot.GUARDIAN).rule(Rule.GUARDIAN).placement = Placement.IN_WATER;
		get("guardian").breathesUnderwater = true; get("guardian").floats = false;
		// ---- nether
		def("zombified_piglin").size(0.6, 1.95).hp(20).spd(0.23).range(35).loot(Loot.ZOMBIFIED_PIGLIN).rule(Rule.ZOMBIFIED_PIGLIN).hostile = false;
		get("zombified_piglin").fireImmune = true; get("zombified_piglin").undead = true; get("zombified_piglin").breathesUnderwater = true;
		get("zombified_piglin").floats = false; get("zombified_piglin").armor = 2;
		def("piglin").size(0.6, 1.95).hp(16).spd(0.35).loot(Loot.PIGLIN).rule(Rule.PIGLIN).hostile = false;
		def("blaze").size(0.6, 1.8).hp(20).spd(0.23).range(48).xp(10).loot(Loot.BLAZE).rule(Rule.ANY_LIGHT_MONSTER).fireImmune = true;
		get("blaze").fallImmune = true;
		def("ghast").size(4.0, 4.0).hp(10).spd(0.7).range(100).loot(Loot.GHAST).rule(Rule.GHAST).fireImmune = true;
		get("ghast").fallImmune = true; get("ghast").maxCluster = 1;
		def("magma_cube").size(0.52, 0.52).hp(1).spd(0.2).loot(Loot.MAGMA_CUBE).rule(Rule.MAGMA_CUBE).make((w, t, x, y, z) -> new Mob.Slime(w, t, x, y, z, -1)).fireImmune = true;
		get("magma_cube").fallImmune = true;
		// ---- utility and passive
		def("iron_golem").size(1.4, 2.7).hp(100).spd(0.25).xp(0).loot(Loot.IRON_GOLEM).rule(Rule.NEVER).hostile = false;
		get("iron_golem").category = MobCategory.MISC; get("iron_golem").fallImmune = true; get("iron_golem").despawns = false;
		def("villager").size(0.6, 1.95).hp(20).spd(0.5).xp(0).rule(Rule.NEVER).hostile = false;
		get("villager").category = MobCategory.MISC; get("villager").despawns = false;
		def("cat").size(0.6, 0.7).hp(10).spd(0.3).loot(Loot.CAT).passive().rule(Rule.NEVER).fallImmune = true;
		get("cat").xp = 2;
		def("ocelot").size(0.6, 0.7).hp(10).spd(0.3).passive().fallImmune = true;
		def("chicken").size(0.4, 0.7).hp(4).spd(0.25).loot(Loot.CHICKEN).passive().fallImmune = true;
		def("cow").size(0.9, 1.4).hp(10).spd(0.2).loot(Loot.COW).passive();
		def("pig").size(0.9, 0.9).hp(10).spd(0.25).loot(Loot.PIG).passive();
		def("sheep").size(0.9, 1.3).hp(8).spd(0.23).loot(Loot.SHEEP).passive();
		def("armadillo").size(0.7, 0.65).hp(12).spd(0.14).passive().rule(Rule.ARMADILLO);
		for (MobType t : REG.values()) if (!t.hostile && t.category == MobCategory.CREATURE && t.xp == 5) t.xp = 1;
	}
}
