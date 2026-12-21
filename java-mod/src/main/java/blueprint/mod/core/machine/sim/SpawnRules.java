package blueprint.mod.core.machine.sim;

/** The two questions of a spawn: is the place right (SpawnPlacements types), and does this mob come out here (its light and other conditions). */
public final class SpawnRules {
	private SpawnRules() {}

	/** On ground: a floor mobs may spawn on and two cells without block, fluid, rail or power source. In water: water in it and above. */
	public static boolean place(TickWorld w, MobType t, Pos p) {
		return switch (t.placement) {
			case NO_RESTRICTIONS -> true;
			case IN_WATER -> w.fluidState(p).isWater() && !w.isConductor(p.up());
			case IN_LAVA -> w.fluidState(p).isLava();
			case ON_GROUND -> MobBlocks.validSpawnOn(w, w.get(p.down()), t) && MobBlocks.validEmpty(w, w.get(p), t) && MobBlocks.validEmpty(w, w.get(p.up()), t);
		};
	}
	/** Level.noCollision for its box, and nothing alive needed. */
	public static boolean room(TickWorld w, Mob b) {
		double[] c = b.box();
		for (int x = (int) Math.floor(c[0]); x <= (int) Math.floor(c[3] - 1e-7); x++) for (int y = (int) Math.floor(c[1]) - 1; y <= (int) Math.floor(c[4] - 1e-7); y++) for (int z = (int) Math.floor(c[2]); z <= (int) Math.floor(c[5] - 1e-7); z++) {
			BlockState s = w.get(new Pos(x, y, z)); double[] h = s.isAir() ? null : w.behavior(s).collisionY(s);
			if (h != null && y + h[1] > c[1] + 1e-7 && y + h[0] < c[4] - 1e-7) return false;
		}
		return b.type.placement == MobType.Placement.IN_WATER || w.fluidState(b.blockPos()).isEmpty();
	}
	/** Monster.isDarkEnoughToSpawn: sky light must lose against a draw of 0-31, block light must not pass the dimension's limit, and the light after dusk must not pass 0-7. */
	static boolean dark(TickWorld w, MobWorld m, Pos p) {
		if (m.light.sky(p) > w.random().nextInt(32)) return false;
		if (m.light.block(p) > m.dimension.monsterBlockLightLimit) return false;
		int limit = m.dimension.lightTestMin + w.random().nextInt(m.dimension.lightTestMax - m.dimension.lightTestMin + 1);
		return (m.thundering ? m.rawBrightness(p, 10) : m.rawBrightness(p)) <= limit;
	}
	static boolean may(TickWorld w, MobWorld m, MobType t, Pos p, boolean spawner) {
		if (t.category == MobCategory.MONSTER && m.difficulty == Difficulty.PEACEFUL) return false;
		String on = w.get(p.down()).shortName();
		return switch (t.rule) {
			case MONSTER, GHAST, PIGLIN, PATROL -> (t.rule != MobType.Rule.GHAST || w.random().nextInt(20) == 0) && (t.rule != MobType.Rule.PIGLIN || !on.equals("nether_wart_block")) && dark(w, m, p);
			case HUSK, STRAY -> dark(w, m, p) && (spawner || m.canSeeSky(p));
			case ZOMBIFIED_PIGLIN -> !on.equals("nether_wart_block");
			case MAGMA_CUBE, ANY_LIGHT_MONSTER, ALWAYS -> true;
			case ANIMAL -> on.equals("grass_block") && m.rawBrightness(p) > 8;
			case ARMADILLO -> (on.equals("grass_block") || on.endsWith("terracotta") || on.equals("red_sand") || on.equals("coarse_dirt")) && m.rawBrightness(p) > 8;
			case DROWNED -> w.fluidState(p.down()).isWater() && dark(w, m, p) && (spawner || (m.biome.river ? w.random().nextInt(15) == 0 : w.random().nextInt(40) == 0 && p.y() < m.seaLevel - 5));
			case GUARDIAN -> (w.random().nextInt(20) == 0 || !m.canSeeSky(p)) && w.fluidState(p).isWater() && w.fluidState(p.down()).isWater();
			case SLIME -> spawner || m.biome.swamp && p.y() > 50 && p.y() < 70 && w.random().nextFloat() < .5f && w.random().nextFloat() < m.moonBrightness() && m.rawBrightness(p) <= w.random().nextInt(8)
					|| w.random().nextInt(10) == 0 && p.y() < 40 && m.slimeChunk(Math.floorDiv(p.x(), 16), Math.floorDiv(p.z(), 16));
			case NEVER -> spawner;
		};
	}
}
