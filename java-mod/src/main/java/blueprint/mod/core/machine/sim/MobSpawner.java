package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * Where mobs come from: natural spawning in the chunks that hold the build (NaturalSpawner.spawnCategoryForChunk) and spawner blocks
 * (BaseSpawner). Both need a player ({@link MobWorld#anchor}). The land around the build is not there, so it takes no part of the mob
 * cap: rates are those of a farm whose surroundings are lit or cleared.
 */
final class MobSpawner implements WorldSystem {
	private final Map<Pos, Integer> delays = new TreeMap<>(); private int blocks = -1; private final List<Pos> spawners = new ArrayList<>();
	static void install(TickWorld w) {
		MobWorld m = MobWorld.of(w); MobSpawner s = new MobSpawner();
		w.addSystem(s);
		w.addSystem(new WorldSystem() { public When phase() { return When.ENTITIES_START; } public void tick(TickWorld v) { m.rebuildIndex(); } });
		w.addSystem(new WorldSystem() { public When phase() { return When.END; } public void tick(TickWorld v) { s.blocks(v, m); for (Player p : m.players) fight(v, m, p); } });
	}
	@Override public When phase() { return When.CHUNK; }

	@Override public void tick(TickWorld w) {
		MobWorld m = MobWorld.of(w);
		if (m.players.isEmpty() || !m.spawnMobs) return;
		Map<MobCategory, Integer> n = new EnumMap<>(MobCategory.class);
		for (Entity e : w.entities()) if (e instanceof Mob q && q.isAlive() && q.type.despawns) n.merge(q.type.category, 1, Integer::sum);
		for (MobCategory c : m.categories) {
			if (c.cap <= 0 || c.friendly && w.gameTime() % 400 != 0 || c == MobCategory.MONSTER && (!m.spawnMonsters || m.difficulty == Difficulty.PEACEFUL)) continue;
			if (n.getOrDefault(c, 0) >= c.cap * m.capChunksPerPlayer / 289) continue;
			for (long k : m.light.chunks()) { int cx = (int) (k >> 32), cz = (int) k; if (m.isEntityTickingChunk(cx, cz) && m.playerCloseForSpawning(cx, cz)) chunk(w, m, c, cx, cz); }
		}
	}

	private static void chunk(TickWorld w, MobWorld m, MobCategory c, int cx, int cz) {
		Random r = w.random(); int x = cx * 16 + r.nextInt(16), z = cz * 16 + r.nextInt(16), top = m.light.surface(x, z), y = m.minY + r.nextInt(Math.max(1, top - m.minY + 1));
		if (y < m.minY + 1) return;
		BlockState at = w.get(new Pos(x, y, z)); if (w.isConductor(new Pos(x, y, z)) && !at.isAir()) return;
		int made = 0;
		for (int pack = 0; pack < 3; pack++) {
			int px = x, pz = z; Biome.Entry what = null; int many = (int) Math.ceil(r.nextFloat() * 4);
			for (int i = 0; i < many; i++) {
				px += r.nextInt(6) - r.nextInt(6); pz += r.nextInt(6) - r.nextInt(6); double fx = px + .5, fz = pz + .5;
				Player near = m.nearestPlayer(fx, y, fz); if (near == null) continue; double d = near.distSq(fx, y, fz);
				if (d <= 576 || !m.isEntityTicking(fx, fz)) continue;
				if (what == null) { what = pick(m, c, px, y, pz, r); if (what == null) break; many = what.min() + r.nextInt(1 + what.max() - what.min()); }
				if (!MobType.exists(what.type())) continue;
				MobType t = MobType.get(what.type());
				if (d > c.despawnDistance * c.despawnDistance || !SpawnRules.place(w, t, new Pos(px, y, pz)) || !SpawnRules.may(w, m, t, new Pos(px, y, pz), false)) continue;
				Mob b = t.create(w, fx, y, fz); if (!SpawnRules.room(w, b)) continue;
				m.spawn(b, "natural"); if (++made >= t.maxCluster) return;
			}
		}
	}
	private static Biome.Entry pick(MobWorld m, MobCategory c, int x, int y, int z, Random r) {
		Structure s = m.structureAt(x, y, z, c); List<Biome.Entry> l = s != null ? s.spawns() : m.biome.list(c); int sum = 0; for (Biome.Entry e : l) sum += e.weight();
		if (sum <= 0) return null; int k = r.nextInt(sum); for (Biome.Entry e : l) if ((k -= e.weight()) < 0) return e; return null;
	}

	/** Spawner blocks: with a player within 16, every 200-799 ticks up to 4 tries within 4 blocks, none while 6 of them are near. A spawner whose mob is not known does nothing. */
	private void blocks(TickWorld w, MobWorld m) {
		if (m.players.isEmpty()) return;
		if (w.blocks().size() != blocks && w.gameTime() % 20 == 1) { blocks = w.blocks().size(); spawners.clear(); for (var e : w.blocks().entrySet()) if (S.is(e.getValue(), "spawner")) spawners.add(e.getKey()); Collections.sort(spawners); }
		Random r = w.random();
		for (Pos p : spawners) {
			String id = m.spawnerTypes.get(p); if (id == null || !MobType.exists(id) || !S.is(w.get(p), "spawner") || !m.anyPlayerWithin(p.x() + .5, p.y() + .5, p.z() + .5, 16)) continue;
			int left = delays.merge(p, -1, Integer::sum); if (left > 0) continue;
			MobType t = MobType.get(id); boolean any = false;
			for (int i = 0; i < 4; i++) {
				double x = p.x() + (r.nextDouble() - r.nextDouble()) * 4 + .5, z = p.z() + (r.nextDouble() - r.nextDouble()) * 4 + .5; int y = p.y() + r.nextInt(3) - 1;
				Mob b = t.create(w, x, y, z); if (!SpawnRules.room(w, b) || !SpawnRules.may(w, m, t, b.blockPos(), true)) continue;
				double[] box = {p.x() - 4, p.y() - 4, p.z() - 4, p.x() + 5, p.y() + 5, p.z() + 5}; if (m.mobsIn(box).stream().filter(q -> q.type == t).count() >= 6) { any = true; break; }
				m.spawn(b, "spawner"); any = true;
			}
			if (any) delays.put(p, 200 + r.nextInt(600));
		}
	}
	/** A player who hits what comes into reach, with the sweep on those beside it. */
	private static void fight(TickWorld w, MobWorld m, Player p) {
		if (!p.attacking || --p.attackCooldown > 0) return;
		Mob best = null; double far = p.reach * p.reach;
		for (Mob q : m.mobsNear(p.x, p.eyeY(), p.z, p.reach + 2, p.reach + 3, p.reach + 2)) { double[] b = q.box(); double dx = Math.max(0, Math.max(b[0] - p.x, p.x - b[3])), dy = Math.max(0, Math.max(b[1] - p.eyeY(), p.eyeY() - b[4])), dz = Math.max(0, Math.max(b[2] - p.z, p.z - b[5])), d = dx * dx + dy * dy + dz * dz; if (d < far && !Explosions.blocked(w, p.x, p.eyeY(), p.z, q.x, q.y + q.height() / 2, q.z)) { far = d; best = q; } }
		if (best == null) return;
		p.attackCooldown = p.attackInterval; best.looting(p.looting);
		for (Mob q : m.mobsNear(best.x, best.y, best.z, 1.3, .6, 1.3)) if (q != best) { q.looting(p.looting); q.hurt(w, "player", p.sweepDamage); }
		best.hurt(w, "player", p.attackDamage);
	}
}
