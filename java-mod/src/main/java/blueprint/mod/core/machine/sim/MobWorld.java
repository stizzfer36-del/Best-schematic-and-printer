package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Per-world mob state (attachment {@code "mob.world"}): game rules and settings (difficulty, simulation distance,
 * biome, dimension, time of day, world height, seed for slime chunks), the AFK players that anchor chunk loading,
 * spawning and despawning, structure spawn boxes, spawner mob types, the light engine and run statistics (kills,
 * XP, drops).
 *
 * <p>With no player set nothing spawns or despawns and every chunk counts as loaded, so worlds built by other tests
 * are not affected.
 */
public final class MobWorld {
	public static final String KEY = "mob.world";

	public static MobWorld of(TickWorld w) { return w.attachment(KEY, () -> new MobWorld(w)); }

	final TickWorld w;
	final Random random;
	public final LightEngine light;

	// ------------------------------------------------------------------------------------------------ settings
	public Difficulty difficulty = Difficulty.NORMAL;
	public Dimension dimension = Dimension.OVERWORLD;
	public Biome biome = Biome.plains();
	/** Simulation distance in chunks: entities tick and mobs spawn only in chunks within this (Chebyshev) radius of a player. */
	public int simulationDistance = 10;
	/** World build limits (overworld -64..319). Pack-spawn heights are drawn from minY up to the column's top block + 1. */
	public int minY = -64, maxY = 319;
	public int seaLevel = 63;
	public long worldSeed = 0;
	/** Time of day = (gameTime + dayTimeOffset) mod 24000 while the daylight cycle runs; else fixedDayTime. */
	public boolean daylightCycle = true;
	public long dayTimeOffset = 0, fixedDayTime = 18000;
	public boolean raining, thundering;
	/** Game rules. */
	public boolean spawnMobs = true, spawnMonsters = true, mobGriefing = true;
	public int maxEntityCramming = 24;
	/** Chunks counted for the mob cap per player (Java: 17x17 = 289 around each player), so the cap is cap*289/289. */
	public int capChunksPerPlayer = 289;
	/** Where an entity that walks into a nether portal goes; null = it leaves the simulation (event only). */
	public double[] portalLink;
	/** Natural spawning categories that run (all by default). */
	public final EnumSet<MobCategory> categories = EnumSet.of(MobCategory.MONSTER, MobCategory.CREATURE, MobCategory.AMBIENT,
			MobCategory.AXOLOTLS, MobCategory.UNDERGROUND_WATER_CREATURE, MobCategory.WATER_CREATURE, MobCategory.WATER_AMBIENT);

	public final List<Player> players = new ArrayList<>();
	public final List<Structure> structures = new ArrayList<>();
	/** Mob type per spawner block (default zombie). */
	public final Map<Pos, String> spawnerTypes = new HashMap<>();

	// ------------------------------------------------------------------------------------------------ statistics
	public final TreeMap<String, Integer> kills = new TreeMap<>(), spawned = new TreeMap<>(), despawned = new TreeMap<>();
	public final TreeMap<String, Integer> deathCauses = new TreeMap<>(), drops = new TreeMap<>();
	public int xp;
	public int playerKills;

	// per-tick index of living mobs by block column cell, for pushing and cramming
	final HashMap<Long, List<Mob>> index = new HashMap<>();

	MobWorld(TickWorld w) { this.w = w; this.random = w.random(); this.light = new LightEngine(w, this); }

	// ------------------------------------------------------------------------------------------------ players

	/** Puts the single AFK player at feet position (x, y, z), replacing any other player. */
	public Player anchor(double x, double y, double z) { players.clear(); Player p = new Player(x, y, z); players.add(p); return p; }
	public Player addPlayer(double x, double y, double z) { Player p = new Player(x, y, z); players.add(p); return p; }
	public Player anchor() { return players.isEmpty() ? null : players.get(0); }

	public Player nearestPlayer(double x, double y, double z) {
		Player best = null; double bd = Double.MAX_VALUE;
		for (Player p : players) { double d = p.distSq(x, y, z); if (d < bd) { bd = d; best = p; } }
		return best;
	}

	public boolean anyPlayerWithin(double x, double y, double z, double r) {
		for (Player p : players) if (p.distSq(x, y, z) < r * r) return true;
		return false;
	}

	// ------------------------------------------------------------------------------------------------ chunks

	/** Entity-ticking chunk: within simulationDistance chunks (square) of a player's chunk; everything if no player. */
	public boolean isEntityTicking(double x, double z) {
		if (players.isEmpty()) return true;
		int cx = Math.floorDiv((int) Math.floor(x), 16), cz = Math.floorDiv((int) Math.floor(z), 16);
		return isEntityTickingChunk(cx, cz);
	}

	public boolean isEntityTickingChunk(int cx, int cz) {
		if (players.isEmpty()) return true;
		for (Player p : players) {
			int pcx = Math.floorDiv((int) Math.floor(p.x), 16), pcz = Math.floorDiv((int) Math.floor(p.z), 16);
			if (Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz)) <= simulationDistance) return true;
		}
		return false;
	}

	/** ChunkMap.anyPlayerCloseEnoughForSpawning: a player within 128 blocks (horizontal) of the chunk centre. */
	public boolean playerCloseForSpawning(int cx, int cz) {
		double mx = cx * 16 + 8, mz = cz * 16 + 8;
		for (Player p : players) { double dx = p.x - mx, dz = p.z - mz; if (dx * dx + dz * dz < 128 * 128) return true; }
		return false;
	}

	// ------------------------------------------------------------------------------------------------ time and light

	public long dayTime() { return daylightCycle ? w.gameTime() + dayTimeOffset : fixedDayTime; }
	public int moonPhase() { return (int) (Math.floorMod(dayTime() / 24000L, 8L)); }
	private static final float[] MOON = {1.0F, 0.75F, 0.5F, 0.25F, 0.0F, 0.25F, 0.5F, 0.75F};
	public float moonBrightness() { return MOON[moonPhase()]; }

	/** DimensionType.timeOfDay. */
	public float timeOfDay() {
		double d = frac(dayTime() / 24000.0 - 0.25);
		double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
		return (float) (d * 2.0 + e) / 3.0F;
	}
	private static double frac(double v) { return v - Math.floor(v); }

	/** Level.updateSkyBrightness: 0 at noon, 11 at midnight (more with rain/thunder). */
	public int skyDarken() {
		if (!dimension.hasSkyLight) return 0;
		double rain = raining ? 1 : 0, thunder = thundering ? 1 : 0;
		double d = 1.0 - rain * 5.0 / 16.0, e = 1.0 - thunder * 5.0 / 16.0;
		double f = 0.5 + 2.0 * Math.max(-0.25, Math.min(0.25, Math.cos(timeOfDay() * (Math.PI * 2))));
		return (int) ((1.0 - f * d * e) * 11.0);
	}
	public boolean isDay() { return skyDarken() < 4; }

	/** Level.getMaxLocalRawBrightness: max(sky - skyDarken, block). */
	public int rawBrightness(Pos p) { return Math.max(light.sky(p) - skyDarken(), light.block(p)); }
	public int rawBrightness(Pos p, int darken) { return Math.max(light.sky(p) - darken, light.block(p)); }

	/** Level.canSeeSky: sky light 15 (or above all blocks). */
	public boolean canSeeSky(Pos p) { return dimension.hasSkyLight && light.sky(p) >= 15; }

	// ------------------------------------------------------------------------------------------------ world facts

	/** Java's WorldgenRandom.seedSlimeChunk(x, z, seed, 987234911L).nextInt(10) == 0. */
	public boolean slimeChunk(int cx, int cz) {
		long s = worldSeed + (long) (cx * cx * 4987142) + (long) (cx * 5947611) + (long) (cz * cz) * 4392871L + (long) (cz * 389711) ^ 987234911L;
		return new Random(s).nextInt(10) == 0;
	}

	public Structure structureAt(int x, int y, int z, MobCategory c) {
		for (Structure s : structures) if (s.category() == c && s.contains(x, y, z)) return s;
		return null;
	}

	/** All mobs (living or dying) in the world. */
	public List<Mob> mobs() {
		List<Mob> l = new ArrayList<>();
		for (Entity e : w.entities()) if (e instanceof Mob m && !m.removed) l.add(m);
		return l;
	}

	public int count(String type) { int n = 0; for (Mob m : mobs()) if (m.isAlive() && m.type.id.equals(type)) n++; return n; }

	public <M extends Mob> M spawn(M m, String reason) {
		m.spawnReason = reason;
		w.addEntity(m);
		spawned.merge(m.type.id, 1, Integer::sum);
		w.event(SimEvent.Type.ENTITY_SPAWNED, m.blockPos(), m.type.id + " (" + reason + ")");
		return m;
	}

	/** Spawns a mob of a type id at feet position (x, y, z) with a reason ("command", "natural", "spawner"...). */
	public Mob spawn(String type, double x, double y, double z, String reason) { return spawn(MobType.get(type).create(w, x, y, z), reason); }

	// ------------------------------------------------------------------------------------------------ index

	static long cellKey(int x, int y, int z) { return ((long) x & 0x1FFFFF) | (((long) y & 0xFFFFF) << 21) | (((long) z & 0x1FFFFF) << 41); }

	void rebuildIndex() {
		index.clear();
		for (Entity e : w.entities()) {
			if (!(e instanceof Mob m) || m.removed || m.dead) continue;
			index.computeIfAbsent(cellKey((int) Math.floor(m.x), (int) Math.floor(m.y), (int) Math.floor(m.z)), k -> new ArrayList<>(2)).add(m);
		}
	}

	/** Living mobs whose box intersects {@code box} (from the index built at the start of the entity phase). */
	List<Mob> mobsIn(double[] box) {
		List<Mob> out = new ArrayList<>();
		int x0 = (int) Math.floor(box[0] - 2), x1 = (int) Math.floor(box[3] + 2);
		int y0 = (int) Math.floor(box[1] - 3), y1 = (int) Math.floor(box[4] + 1);
		int z0 = (int) Math.floor(box[2] - 2), z1 = (int) Math.floor(box[5] + 2);
		for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
			List<Mob> l = index.get(cellKey(x, y, z));
			if (l == null) continue;
			for (Mob m : l) if (!m.dead && !m.removed && intersects(m.box(), box)) out.add(m);
		}
		return out;
	}

	static boolean intersects(double[] a, double[] b) {
		return a[0] < b[3] && a[3] > b[0] && a[1] < b[4] && a[4] > b[1] && a[2] < b[5] && a[5] > b[2];
	}

	/** Living mobs within a box, from the live entity list (for AI queries). */
	public List<Mob> mobsNear(double x, double y, double z, double rx, double ry, double rz) {
		List<Mob> out = new ArrayList<>();
		for (Entity e : w.entities()) if (e instanceof Mob m && m.isAlive() && Math.abs(m.x - x) <= rx && Math.abs(m.y - y) <= ry && Math.abs(m.z - z) <= rz) out.add(m);
		return out;
	}

	/** Mob.checkDespawn: gone at once beyond 128 blocks from every player, by chance (1 in 800 a tick) beyond 32 once nobody was near for 30 s. */
	boolean despawn(Mob b) {
		Player p = nearestPlayer(b.x, b.y, b.z);
		if (p == null) return false;
		double d = p.distSq(b.x, b.y, b.z); int far = b.type.category.despawnDistance;
		b.near(d < 1024);
		if (!b.type.despawns || !(d > far * far || b.idle > 600 && d > 1024 && random.nextInt(800) == 0)) return false;
		b.removed = true; despawned.merge(b.type.id, 1, Integer::sum); w.event(SimEvent.Type.ENTITY_DESPAWNED, b.blockPos(), b.type.id);
		return true;
	}

	void countDrop(String item, int n) { drops.merge(item, n, Integer::sum); }

	public String summary() {
		return "kills=" + kills + " causes=" + deathCauses + " xp=" + xp + " drops=" + drops + " spawned=" + spawned + " despawned=" + despawned;
	}
}
