package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

/** Mobs: falling, lava, cramming, water, walking over open trapdoors, spawning by light and space, spawners. */
public final class MobsTest {
	public static void main(String[] a) {
		run("fall", MobsTest::fall); run("lava", MobsTest::lava); run("cramming", MobsTest::cramming); run("water", MobsTest::water); run("walk", MobsTest::walk); run("spawning", MobsTest::spawning); run("spawner", MobsTest::spawner); run("drops", MobsTest::drops); run("explosion", MobsTest::explosion);
		blueprint.mod.core.Check.done(MobsTest.class);
	}
	static Mob drop(int high, String type, String on) { TickWorld w = new TickWorld(5); fill(w, -2, 0, -2, 2, 0, 2, on); Mob m = MobWorld.of(w).spawn(type, .5, 1 + high, .5, "test"); w.step(120); return m; }
	static void fall() {
		yes(drop(23, "creeper", "stone").dead, "23 blocks kill 20 health"); Mob m = drop(22, "creeper", "stone"); no(m.dead, "22 do not"); same(1f, m.health);
		no(drop(40, "creeper", "slime_block").dead, "slime catches it"); no(drop(40, "chicken", "stone").dead, "chickens never fall hard"); no(drop(60, "creeper", "hay_block").dead, "hay takes four fifths");
	}
	static void lava() { TickWorld w = new TickWorld(5); fill(w, 0, 0, 0, 2, 3, 2, "stone"); for (int y = 1; y < 4; y++) put(w, 1, y, 1, y == 1 ? "lava[level=0]" : "air"); Mob z = MobWorld.of(w).spawn("skeleton", 1.5, 2, 1.5, "test"), b = MobWorld.of(w).spawn("blaze", 1.5, 2, 1.5, "test"); w.step(100); yes(z.dead, "20 health at 4 each half second"); no(b.dead, "a blaze does not mind"); }
	static void cramming() {
		TickWorld w = new TickWorld(5); fill(w, 0, 0, 0, 2, 4, 2, "glass"); for (int y = 1; y < 5; y++) put(w, 1, y, 1, "air"); MobWorld m = MobWorld.of(w);
		for (int i = 0; i < 24; i++) m.spawn("cow", 1.46 + .003 * i, 1, 1.5, "test"); w.step(200); same(24, m.count("cow"), "24 fit"); for (int i = 0; i < 6; i++) m.spawn("cow", 1.5, 1, 1.47 + .01 * i, "test"); w.step(400); same(24, m.count("cow"), "the rest is crushed"); same(6, m.deathCauses.get("cramming"));
	}
	static void water() {
		TickWorld w = new TickWorld(5); fill(w, 0, 0, 0, 9, 0, 2, "stone"); fill(w, 0, 1, 0, 9, 2, 0, "stone"); fill(w, 0, 1, 2, 9, 2, 2, "stone"); put(w, 0, 1, 1, "stone"); w.set(1, 1, 1, "water[level=0]"); w.step(60);
		Mob m = MobWorld.of(w).spawn("zombie", 2.5, 1, 1.5, "test"); w.step(200); yes(m.x > 7.5, "carried to the end of the stream, at " + m.x);
	}
	/** A strolling mob takes an open trapdoor for floor and drops. */
	static void walk() {
		TickWorld w = new TickWorld(6); fill(w, 0, 20, 0, 8, 20, 8, "stone"); for (int i = 3; i <= 5; i++) for (int j = 0; j <= 8; j++) put(w, i, 20, j, "oak_trapdoor[facing=north,half=top,open=true,powered=false,waterlogged=false]"); fill(w, -4, 0, -4, 12, 0, 12, "stone"); MobWorld m = MobWorld.of(w); m.anchor(1, 25, 1).targetable = false;
		for (int i = 0; i < 6; i++) m.spawn("creeper", 1.5, 21, 1.5 + i, "test"); w.step(6000); int low = 0, high = 0; for (Mob b : m.mobs()) if (b.y < 5) low++; else high++; low += m.kills.getOrDefault("creeper", 0);
		yes(low >= 3, low + " of 6 walked onto the trapdoors in five minutes, " + high + " still up");
	}
	/** A dark room 30 blocks under the player fills up; with torches, or right beside the player, nothing comes. */
	static TickWorld room(boolean lit, int away) { TickWorld w = new TickWorld(7); fill(w, 0, 0, 0, 15, 0, 15, "stone"); fill(w, 0, 4, 0, 15, 4, 15, "stone"); for (int i = 0; i < 16; i++) { fill(w, i, 1, 0, i, 3, 0, "stone"); fill(w, i, 1, 15, i, 3, 15, "stone"); fill(w, 0, 1, i, 0, 3, i, "stone"); fill(w, 15, 1, i, 15, 3, i, "stone"); }
		if (lit) for (int x = 2; x < 15; x += 4) for (int z = 2; z < 15; z += 4) put(w, x, 1, z, "torch"); MobWorld m = MobWorld.of(w); m.minY = -1; m.anchor(8, away, 8).targetable = false; m.fixedDayTime = 6000; m.daylightCycle = false; w.step(2000); return w; }
	static void spawning() {
		MobWorld d = MobWorld.of(room(false, 36)); int n = d.mobs().size(); yes(n > 10, "dark room: " + n); yes(n <= 74, "the cap holds: " + n); yes(d.mobs().stream().allMatch(b -> b.y >= 1 && b.y < 4), "inside, not on the sunlit roof"); same(0, MobWorld.of(room(true, 36)).mobs().size(), "torches"); same(0, MobWorld.of(room(false, 16)).mobs().size(), "too near"); same(0, MobWorld.of(room(false, 180)).mobs().size(), "too far");
		TickWorld w = new TickWorld(1); put(w, 0, 0, 0, "stone_slab[type=bottom,waterlogged=false]"); put(w, 2, 0, 0, "stone_slab[type=top,waterlogged=false]"); put(w, 4, 0, 0, "glass"); put(w, 6, 0, 0, "stone"); put(w, 6, 1, 0, "rail[shape=north_south]"); MobType c = MobType.get("creeper");
		no(SpawnRules.place(w, c, p(0, 1, 0)), "lower slab"); yes(SpawnRules.place(w, c, p(2, 1, 0)), "upper slab"); no(SpawnRules.place(w, c, p(4, 1, 0)), "glass"); no(SpawnRules.place(w, c, p(6, 1, 0)), "rail");
	}
	static void spawner() {
		TickWorld w = new TickWorld(8); fill(w, -6, -2, -6, 6, -2, 6, "stone"); fill(w, -6, 3, -6, 6, 3, 6, "stone"); for (int i = -5; i <= 5; i++) { fill(w, i, -1, -5, i, 2, -5, "stone"); fill(w, i, -1, 5, i, 2, 5, "stone"); fill(w, -5, -1, i, -5, 2, i, "stone"); fill(w, 5, -1, i, 5, 2, i, "stone"); } put(w, 0, 0, 0, "spawner"); MobWorld m = MobWorld.of(w); m.spawnMobs = false; m.anchor(0, 6, 0).targetable = false; m.daylightCycle = false; m.fixedDayTime = 18000;
		w.step(900); same(0, m.mobs().size(), "a spawner nobody named does nothing"); m.spawnerTypes.put(p(0, 0, 0), "zombie"); w.step(900); yes(m.count("zombie") > 0, "then it gives zombies"); w.step(6000); yes(m.count("zombie") <= 9, "and stops when they are many: " + m.count("zombie"));
	}
	static void drops() { TickWorld w = new TickWorld(9); fill(w, -1, 0, -1, 1, 0, 1, "stone"); MobWorld m = MobWorld.of(w); for (int i = 0; i < 300; i++) m.spawn("creeper", .5, 1, .5, "test").hurt(w, "fall", 99); same(300, m.kills.get("creeper")); int n = m.drops.getOrDefault("minecraft:gunpowder", 0); yes(n > 240 && n < 360, "one gunpowder each on average: " + n); same(0, m.xp, "no player, no experience"); }
	static void explosion() { TickWorld w = new TickWorld(9); fill(w, -3, 0, -3, 3, 0, 3, "obsidian"); Mob m = MobWorld.of(w).spawn("pig", 1.5, 1, .5, "test"); w.step(1); Explosions.explode(w, .5, 1.1, .5, 4, false, null); yes(m.dead, "close to TNT"); same("explosion", MobWorld.of(w).deathCauses.firstKey()); }
}
