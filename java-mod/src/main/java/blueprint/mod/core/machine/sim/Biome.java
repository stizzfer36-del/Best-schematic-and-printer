package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * A biome as far as spawning needs it: weighted spawn lists per category (Java's MobSpawnSettings, vanilla 1.21
 * values), whether it is a swamp (slime moon rule) or river (drowned chance). The simulator uses one biome for the
 * whole world; {@link #custom} builds others.
 */
public final class Biome {
	public record Entry(String type, int weight, int min, int max) {}

	public final String name;
	public final Map<MobCategory, List<Entry>> spawns = new EnumMap<>(MobCategory.class);
	public boolean swamp, river;

	public Biome(String name) { this.name = name; }

	public Biome add(MobCategory c, String type, int weight, int min, int max) {
		spawns.computeIfAbsent(c, k -> new ArrayList<>()).add(new Entry(type, weight, min, max));
		return this;
	}
	public List<Entry> list(MobCategory c) { return spawns.getOrDefault(c, List.of()); }

	public static Biome custom(String name) { return new Biome(name); }

	private static Biome monstersStandard(Biome b, int zombieWeight, int zombieVillager, int skeleton) {
		return b.add(MobCategory.MONSTER, "spider", 100, 4, 4)
				.add(MobCategory.MONSTER, "zombie", zombieWeight, 4, 4)
				.add(MobCategory.MONSTER, "zombie_villager", zombieVillager, 1, 1)
				.add(MobCategory.MONSTER, "skeleton", skeleton, 4, 4)
				.add(MobCategory.MONSTER, "creeper", 100, 4, 4)
				.add(MobCategory.MONSTER, "slime", 100, 4, 4)
				.add(MobCategory.MONSTER, "enderman", 10, 1, 4)
				.add(MobCategory.MONSTER, "witch", 5, 1, 1);
	}

	/** Plains: standard monsters; sheep, pig, chicken, cow, horse, donkey. */
	public static Biome plains() {
		Biome b = monstersStandard(new Biome("plains"), 95, 5, 100);
		return b.add(MobCategory.CREATURE, "sheep", 12, 4, 4).add(MobCategory.CREATURE, "pig", 10, 4, 4)
				.add(MobCategory.CREATURE, "chicken", 10, 4, 4).add(MobCategory.CREATURE, "cow", 8, 4, 4);
	}

	public static Biome desert() {
		Biome b = new Biome("desert");
		b.add(MobCategory.MONSTER, "spider", 100, 4, 4).add(MobCategory.MONSTER, "zombie", 19, 4, 4)
				.add(MobCategory.MONSTER, "zombie_villager", 1, 1, 1).add(MobCategory.MONSTER, "skeleton", 100, 4, 4)
				.add(MobCategory.MONSTER, "creeper", 100, 4, 4).add(MobCategory.MONSTER, "slime", 100, 4, 4)
				.add(MobCategory.MONSTER, "enderman", 10, 1, 4).add(MobCategory.MONSTER, "witch", 5, 1, 1)
				.add(MobCategory.MONSTER, "husk", 80, 4, 4);
		return b;
	}

	public static Biome snowyPlains() {
		Biome b = new Biome("snowy_plains");
		b.add(MobCategory.MONSTER, "spider", 100, 4, 4).add(MobCategory.MONSTER, "zombie", 95, 4, 4)
				.add(MobCategory.MONSTER, "zombie_villager", 5, 1, 1).add(MobCategory.MONSTER, "skeleton", 20, 4, 4)
				.add(MobCategory.MONSTER, "creeper", 100, 4, 4).add(MobCategory.MONSTER, "slime", 100, 4, 4)
				.add(MobCategory.MONSTER, "enderman", 10, 1, 4).add(MobCategory.MONSTER, "witch", 5, 1, 1)
				.add(MobCategory.MONSTER, "stray", 80, 4, 4);
		return b;
	}

	public static Biome swampBiome() {
		Biome b = monstersStandard(new Biome("swamp"), 95, 5, 100);
		b.add(MobCategory.MONSTER, "slime", 1, 1, 1);
		b.swamp = true;
		return b;
	}

	public static Biome savanna() {
		Biome b = monstersStandard(new Biome("savanna"), 95, 5, 100);
		return b.add(MobCategory.CREATURE, "armadillo", 10, 2, 3).add(MobCategory.CREATURE, "sheep", 12, 4, 4)
				.add(MobCategory.CREATURE, "pig", 10, 4, 4).add(MobCategory.CREATURE, "chicken", 10, 4, 4).add(MobCategory.CREATURE, "cow", 8, 4, 4);
	}

	public static Biome ocean() {
		Biome b = monstersStandard(new Biome("ocean"), 95, 5, 100);
		b.add(MobCategory.MONSTER, "drowned", 5, 1, 1);
		return b;
	}

	public static Biome netherWastes() {
		return new Biome("nether_wastes").add(MobCategory.MONSTER, "ghast", 50, 4, 4).add(MobCategory.MONSTER, "zombified_piglin", 100, 4, 4)
				.add(MobCategory.MONSTER, "magma_cube", 2, 4, 4).add(MobCategory.MONSTER, "enderman", 1, 4, 4)
				.add(MobCategory.MONSTER, "piglin", 15, 4, 4);
	}

	public static Biome theEnd() { return new Biome("the_end").add(MobCategory.MONSTER, "enderman", 10, 4, 4); }

	/** No natural spawns at all (mushroom fields, deep dark). */
	public static Biome none() { return new Biome("none"); }
}
