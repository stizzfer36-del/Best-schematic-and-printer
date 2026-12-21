package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

import java.util.*;

/**
 * Real TNT designs: a water-charge cannon (range against a range derived by hand from Java's formulas) and a basalt
 * blast chamber fed by a design-intent {@link TntSource} (blocks broken and items dropped per hour, with real lava /
 * soul soil / blue ice generators refilling the row).
 */
public final class TntDesignTest {
	public static void main(String[] a) {
		run("waterChargeCannonRangeMatchesTheDerivedRange", TntDesignTest::waterChargeCannonRangeMatchesTheDerivedRange);
		run("basaltBlastChamberPerHour", TntDesignTest::basaltBlastChamberPerHour);
		blueprint.mod.core.Check.done(TntDesignTest.class);
	}

	static Pos p(int x, int y, int z) { return new Pos(x, y, z); }
	static void put(TickWorld w, int x, int y, int z, String s) { w.setSilently(p(x, y, z), BlockState.parse(s)); }

	// ------------------------------------------------------------------------------------------------ cannon

	/**
	 * Charge TNT sits in a 1x1 water pocket (so its explosions break nothing); the projectile TNT rests on the block
	 * east of the pocket, one block higher. All charges explode in the same tick and push the projectile; it then
	 * flies over open air until its fuse ends.
	 *
	 * <p>Expected range, derived independently of the simulator's code: each charge gives an impulse
	 * {@code (1 - d/8) * exposure} along the line from the explosion centre (charge feet + 0.06125) to the
	 * projectile's feet (Explosion knockback, wiki), exposure being the share of Java's sample rays from the
	 * projectile box that reach the centre without crossing a block (computed here by fine stepping). After the push,
	 * each tick the projectile moves by its velocity and the velocity is multiplied by 0.98, so after n ticks it has
	 * gone {@code vx * (1 - 0.98^n) / 0.02} sideways.
	 */
	static void waterChargeCannonRangeMatchesTheDerivedRange() {
		for (int n : new int[]{4, 8, 12}) { // with one charge it touches down on its own block once more and slides, which the plain formula leaves out
			TickWorld w = new TickWorld(20 + n);
			put(w, 0, 0, 0, "minecraft:obsidian");
			put(w, -1, 1, 0, "minecraft:obsidian");
			put(w, 0, 1, -1, "minecraft:obsidian");
			put(w, 0, 1, 1, "minecraft:obsidian");
			put(w, 1, 1, 0, "minecraft:obsidian");			// the projectile rests on this; it is also the pocket's east wall
			put(w, 0, 1, 0, "minecraft:water");
			int chargeFuse = 20, projectileFuse = 60;
			PrimedTnt projectile = PrimedTnt.exact(w, 1.5, 2.0, 0.5, projectileFuse, "test");
			for (int i = 0; i < n; i++) PrimedTnt.exact(w, 0.5, 1.0, 0.5, chargeFuse, "test");
			w.step(chargeFuse);
			double vx = projectile.vx, vy = projectile.vy;
			w.step(projectileFuse - chargeFuse);
			List<Explosions.Result> h = Explosions.history(w);
			for (int i = 0; i < n; i++) same(0, h.get(i).broken().size(), "charges in water break nothing");
			Explosions.Result last = h.get(h.size() - 1);
			double range = last.x() - 1.5;

			// independent derivation
			double cx = 0.5, cy = 1.0 + 0.98 * 0.0625, cz = 0.5;
			double dx = 1.5 - cx, dy = 2.0 - cy, len = Math.sqrt(dx * dx + dy * dy);
			double exposure = exposureByStepping(w, cx, cy, cz, new double[]{1.01, 2.0, 0.01, 1.99, 2.98, 0.99});
			double impact = (1 - len / 8) * exposure;
			double evx = n * impact * dx / len, evy = n * impact * dy / len;
			int flight = projectileFuse - chargeFuse;
			double expected = evx * (1 - Math.pow(0.98, flight)) / 0.02;
			same(evx, vx, 1e-6, "launch speed");
			same(evy, vy, 1e-6);
			same(expected, range, 1e-6 * Math.max(1, expected), "range for " + n + " charges");
			yes(range > 0);
		}
	}

	/** Java's getSeenPercent sample points, each checked by stepping 1/10000 of the way at a time through full blocks. */
	static double exposureByStepping(TickWorld w, double cx, double cy, double cz, double[] b) {
		double d = 1.0 / ((b[3] - b[0]) * 2.0 + 1.0), e = 1.0 / ((b[4] - b[1]) * 2.0 + 1.0), f = 1.0 / ((b[5] - b[2]) * 2.0 + 1.0);
		double g = (1.0 - Math.floor(1.0 / d) * d) / 2.0, h = (1.0 - Math.floor(1.0 / f) * f) / 2.0;
		int clear = 0, total = 0;
		for (double k = 0; k <= 1; k += d) for (double l = 0; l <= 1; l += e) for (double m = 0; m <= 1; m += f) {
			double px = b[0] + k * (b[3] - b[0]) + g, py = b[1] + l * (b[4] - b[1]), pz = b[2] + m * (b[5] - b[2]) + h;
			boolean hit = false;
			for (int s = 1; s <= 10000 && !hit; s++) {
				double t = s / 10000.0;
				Pos at = new Pos((int) Math.floor(px + (cx - px) * t), (int) Math.floor(py + (cy - py) * t), (int) Math.floor(pz + (cz - pz) * t));
				BlockState bs = w.get(at);
				if (!bs.isAir() && !bs.isFluid()) hit = true;
			}
			if (!hit) clear++;
			total++;
		}
		return (double) clear / total;
	}

	// ------------------------------------------------------------------------------------------------ blast chamber

	/**
	 * A row of 8 basalt generators (lava source north, soul soil below, blue ice south, as in basalt farms; lava and
	 * ice covered by obsidian) refills by real fluid mixing. A design-intent TNT source drops one primed TNT on the
	 * row every 80 gt with a 40 gt fuse. One simulated hour (72,000 gt): blocks broken, basalt items dropped, and
	 * generator parts lost.
	 */
	static void basaltBlastChamberPerHour() {
		TickWorld w = new TickWorld(31);
		int len = 8;
		for (int x = -1; x <= len; x++) {
			for (int z = -2; z <= 2; z++) put(w, x, 0, z, "minecraft:obsidian");
			put(w, x, 1, -2, "minecraft:obsidian");
			put(w, x, 2, -1, "minecraft:obsidian");
			put(w, x, 2, 1, "minecraft:obsidian");
			put(w, x, 1, 2, "minecraft:obsidian");
		}
		for (int z = -1; z <= 1; z++) { put(w, -1, 1, z, "minecraft:obsidian"); put(w, len, 1, z, "minecraft:obsidian"); }
		for (int x = 0; x < len; x++) {
			put(w, x, 0, 0, "minecraft:soul_soil");
			put(w, x, 1, 1, "minecraft:blue_ice");
		}
		for (int x = 0; x < len; x++) w.set(x, 1, -1, "minecraft:lava");
		w.step(100);
		int generated = 0;
		for (int x = 0; x < len; x++) if (w.get(p(x, 1, 0)).shortName().equals("basalt")) generated++;
		same(len, generated, "the generators fill the row with basalt");
		w.clearEvents();
		Explosions.history(w).clear();

		TntSource src = TntModule.addSource(w, new TntSource(p(len / 2 - 1, 3, 0), 80, 0)).exact(true).fuse(40);
		int hour = 72000;
		w.step(hour);
		List<Explosions.Result> h = Explosions.history(w);
		Map<String, Integer> broken = new TreeMap<>();
		int itemsDropped = 0, itemsKilled = 0;
		for (Explosions.Result r : h) {
			r.brokenByType().forEach((k, v) -> broken.merge(k, v, Integer::sum));
			itemsDropped += r.itemsDropped();
			itemsKilled += r.itemEntitiesDestroyed();
		}
		int created = w.events(SimEvent.Type.BLOCK_CREATED).size();
		int soulLeft = 0, iceLeft = 0;
		for (int x = 0; x < len; x++) {
			if (w.get(p(x, 0, 0)).shortName().equals("soul_soil")) soulLeft++;
			if (w.get(p(x, 1, 1)).shortName().equals("blue_ice")) iceLeft++;
		}
		int basaltBroken = broken.getOrDefault("minecraft:basalt", 0);
		same(899, h.size(), "spawns at 0? no: at 80, 160 .. 72000; each explodes 39 gt later");
		yes(basaltBroken > 0);
		same(basaltBroken, broken.values().stream().mapToInt(i -> i).sum() - broken.getOrDefault("minecraft:soul_soil", 0)
				- broken.getOrDefault("minecraft:blue_ice", 0), "only basalt and generator parts can be hit");
		yes(itemsDropped >= basaltBroken, "every basalt block broken by TNT drops");
	}
}
