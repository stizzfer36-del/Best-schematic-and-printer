package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * Death loot by mob type (Java 1.21 loot tables, simplified to their counts and conditions). Looting follows
 * {@code enchanted_count_increase}: + round(level * U(0,1)) per stack, and rare drops follow
 * {@code random_chance_with_enchanted_bonus}: chance + 0.01 per level. Drops marked killed_by_player (rare drops,
 * spider eyes, blaze rods, wither skulls, equipment) need a player hit within the last 100 ticks.
 */
public final class Loot {
	private Loot() {}

	/** One death: who died, how, and what came out. */
	public static final class Ctx {
		public final Random r; public final int looting; public final boolean player; public final boolean onFire; public final Mob mob;
		public final List<Map.Entry<String, Integer>> out = new ArrayList<>();
		Ctx(Random r, int looting, boolean player, boolean onFire, Mob mob) { this.r = r; this.looting = looting; this.player = player; this.onFire = onFire; this.mob = mob; }

		public void add(String item, int n) { if (n > 0) out.add(Map.entry(item.contains(":") ? item : "minecraft:" + item, n)); }
		int uni(int min, int max) { return min + r.nextInt(max - min + 1); }
		int bonus() { return looting <= 0 ? 0 : Math.round(looting * r.nextFloat()); }
		/** uniform(min..max) + looting bonus (Java: set_count uniform then enchanted_count_increase 0-1). */
		public void count(String item, int min, int max) { add(item, uni(min, max) + bonus()); }
		/** Chance drop: chance + 0.01*looting (rare drops). */
		public void chance(String item, double c, boolean needsPlayer) { if ((!needsPlayer || player) && r.nextDouble() < c + 0.01 * looting) add(item, 1); }
		String cooked(String raw, String cooked) { return onFire ? cooked : raw; }
	}

	@FunctionalInterface public interface Table { void roll(Ctx c); }

	static final Table NONE = c -> {};

	static final Table ZOMBIE = c -> {
		c.count("rotten_flesh", 0, 2);
		if (c.player && c.r.nextDouble() < 0.025 + 0.01 * c.looting) c.add(new String[]{"iron_ingot", "carrot", "potato"}[c.r.nextInt(3)], 1);
	};
	static final Table DROWNED = c -> { c.count("rotten_flesh", 0, 2); c.chance("copper_ingot", 0.11, true); };
	static final Table SKELETON = c -> { c.count("arrow", 0, 2); c.count("bone", 0, 2); equipment(c, "bow"); };
	static final Table STRAY = c -> {
		c.count("arrow", 0, 2); c.count("bone", 0, 2);
		if (c.player) { int n = c.uni(0, 1) + c.bonus(); c.add("tipped_arrow", Math.min(n, 1 + c.looting)); }
		equipment(c, "bow");
	};
	static final Table WITHER_SKELETON = c -> {
		c.count("coal", -1, 1);
		c.count("bone", 0, 2); c.chance("wither_skeleton_skull", 0.025, true); equipment(c, "stone_sword");
	};
	static final Table CREEPER = c -> c.count("gunpowder", 0, 2);
	static final Table SPIDER = c -> {
		c.count("string", 0, 2);
		if (c.player) c.count("spider_eye", -1, 1);
	};
	static final Table ENDERMAN = c -> c.count("ender_pearl", 0, 1);
	static final Table WITCH = c -> {
		int rolls = c.uni(1, 3);
		String[] items = {"glowstone_dust", "sugar", "redstone", "spider_eye", "glass_bottle", "gunpowder", "stick", "stick"};
		for (int i = 0; i < rolls; i++) c.count(items[c.r.nextInt(items.length)], 0, 2);
	};
	static final Table SLIME = c -> { if (c.mob instanceof Mob.Slime s && s.size == 1) c.count("slime_ball", 0, 2); };
	static final Table MAGMA_CUBE = c -> { if (c.mob instanceof Mob.Slime s && s.size > 1) c.count("magma_cream", -2, 1); };
	static final Table BLAZE = c -> { if (c.player) c.count("blaze_rod", 0, 1); };
	static final Table ZOMBIFIED_PIGLIN = c -> {
		c.count("rotten_flesh", 0, 1); c.count("gold_nugget", 0, 1); c.chance("gold_ingot", 0.025, true); equipment(c, "golden_sword");
	};
	static final Table PIGLIN = c -> equipment(c, c.r.nextBoolean() ? "golden_sword" : "crossbow");
	static final Table GUARDIAN = c -> {
		c.count("prismarine_shard", 0, 2);
		int pick = c.r.nextInt(5);
		if (pick < 2) c.count("cod", 0, 1); else if (pick < 4) c.count("prismarine_crystals", 0, 1);
		if (c.player && c.r.nextDouble() < 0.025 + 0.01 * c.looting) c.add("tropical_fish", 1);
	};
	static final Table GHAST = c -> { c.count("ghast_tear", 0, 1); c.count("gunpowder", 0, 2); };
	static final Table IRON_GOLEM = c -> { c.add("iron_ingot", c.uni(3, 5)); c.add("poppy", c.uni(0, 2)); };
	static final Table CAT = c -> c.count("string", 0, 2);
	static final Table CHICKEN = c -> { c.count("feather", 0, 2); c.count(c.cooked("chicken", "cooked_chicken"), 1, 1); };
	static final Table COW = c -> { c.count("leather", 0, 2); c.count(c.cooked("beef", "cooked_beef"), 1, 3); };
	static final Table PIG = c -> c.count(c.cooked("porkchop", "cooked_porkchop"), 1, 3);
	static final Table SHEEP = c -> { c.add("white_wool", 1); c.count(c.cooked("mutton", "cooked_mutton"), 1, 2); };
	static final Table EVOKER = c -> { c.add("totem_of_undying", 1); if (c.player) c.count("emerald", 0, 1); };
	static final Table VINDICATOR = c -> { if (c.player) c.count("emerald", 0, 1); equipment(c, "iron_axe"); };
	static final Table PILLAGER = c -> equipment(c, "crossbow");
	static final Table RAVAGER = c -> c.add("saddle", 1);

	/** Equipment drop: 8.5% + 1% per Looting level, player kill only (Mob.dropCustomDeathLoot). */
	static void equipment(Ctx c, String item) { if (c.player && c.r.nextFloat() < 0.085f + 0.01f * c.looting) c.add(item, 1); }
}
