package blueprint.mod.core.machine.sim;

import java.util.List;

/**
 * A structure's spawn override (Java's StructureSpawnOverride): inside the box, natural spawns of the category come
 * only from this list. Factories give the vanilla lists for swamp huts (witches), ocean monuments (guardians), nether
 * fortresses and pillager outposts. Mobs spawned here are persistent like Java's structure mobs only where Java makes
 * them so (the override itself does not; persistence is a separate flag).
 */
public record Structure(String name, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, MobCategory category, List<Biome.Entry> spawns) {
	public boolean contains(int x, int y, int z) { return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ; }

	/** Swamp hut: the hut's 7x7x9 box (mechanic witch_huts); only witches. */
	public static Structure witchHut(int x0, int y0, int z0) {
		return new Structure("swamp_hut", x0, y0, z0, x0 + 6, y0 + 8, z0 + 6, MobCategory.MONSTER, List.of(new Biome.Entry("witch", 1, 1, 1)));
	}

	/** Ocean monument (58x23x58 from its lower corner): only guardians, groups 2-4. */
	public static Structure oceanMonument(int x0, int y0, int z0) {
		return new Structure("ocean_monument", x0, y0, z0, x0 + 57, y0 + 22, z0 + 57, MobCategory.MONSTER, List.of(new Biome.Entry("guardian", 1, 2, 4)));
	}

	/** Nether fortress piece box: blazes 10, zombified piglins 5, wither skeletons 8, skeletons 2, magma cubes 3. */
	public static Structure fortress(int x0, int y0, int z0, int x1, int y1, int z1) {
		return new Structure("fortress", x0, y0, z0, x1, y1, z1, MobCategory.MONSTER, List.of(
				new Biome.Entry("blaze", 10, 2, 3), new Biome.Entry("zombified_piglin", 5, 4, 4), new Biome.Entry("wither_skeleton", 8, 5, 5),
				new Biome.Entry("skeleton", 2, 5, 5), new Biome.Entry("magma_cube", 3, 4, 4)));
	}

	/** Pillager outpost: only pillagers. */
	public static Structure outpost(int x0, int y0, int z0, int x1, int y1, int z1) {
		return new Structure("pillager_outpost", x0, y0, z0, x1, y1, z1, MobCategory.MONSTER, List.of(new Biome.Entry("pillager", 1, 1, 1)));
	}
}
