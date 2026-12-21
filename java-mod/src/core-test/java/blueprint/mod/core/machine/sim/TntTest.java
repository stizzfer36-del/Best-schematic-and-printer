package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

import java.util.List;

/** Unit tests of the TNT block, primed TNT, explosions, currents, piston pushing and design-intent sources. */
public final class TntTest {
	public static void main(String[] a) {
		run("redstonePrimesTntAndItExplodesAfter80Ticks", TntTest::redstonePrimesTntAndItExplodesAfter80Ticks);
		run("tntDoesNotPassPowerToTntNextToIt", TntTest::tntDoesNotPassPowerToTntNextToIt);
		run("flintAndSteelIgnites", TntTest::flintAndSteelIgnites);
		run("primedTntFallsWithGravityAndDrag", TntTest::primedTntFallsWithGravityAndDrag);
		run("groundFrictionIsPointSevenTimesDrag", TntTest::groundFrictionIsPointSevenTimesDrag);
		run("tntRidesAWaterStream", TntTest::tntRidesAWaterStream);
		run("explosionBreaksStoneButNotObsidian", TntTest::explosionBreaksStoneButNotObsidian);
		run("blastResistanceThresholds", TntTest::blastResistanceThresholds);
		run("tntInWaterBreaksNothing", TntTest::tntInWaterBreaksNothing);
		run("waterloggedBlocksSurvive", TntTest::waterloggedBlocksSurvive);
		run("chainReactionPrimesTntWithShortFuse", TntTest::chainReactionPrimesTntWithShortFuse);
		run("creeperStyleExplosionsDecayDrops", TntTest::creeperStyleExplosionsDecayDrops);
		run("knockbackDirectionAndMagnitude", TntTest::knockbackDirectionAndMagnitude);
		run("damageAtDistanceAndBehindCover", TntTest::damageAtDistanceAndBehindCover);
		run("explosionsDestroyNearbyItemsButNotNetherStars", TntTest::explosionsDestroyNearbyItemsButNotNetherStars);
		run("pistonPushesPrimedTnt", TntTest::pistonPushesPrimedTnt);
		run("movingSlimeLaunchesTnt", TntTest::movingSlimeLaunchesTnt);
		run("tntSourceSpawnsOnTheDesignClockAndIsLabelled", TntTest::tntSourceSpawnsOnTheDesignClockAndIsLabelled);
		blueprint.mod.core.Check.done(TntTest.class);
	}

	static Pos p(int x, int y, int z) { return new Pos(x, y, z); }
	static void put(TickWorld w, int x, int y, int z, String s) { w.setSilently(p(x, y, z), BlockState.parse(s)); }
	static void fill(TickWorld w, int x0, int y0, int z0, int x1, int y1, int z1, String s) {
		for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) put(w, x, y, z, s);
	}
	static List<SimEvent> explosions(TickWorld w) { return w.events(SimEvent.Type.EXPLOSION); }

	/** A 0.6 x 1.8 test mob that records damage and does not move by itself. */
	static final class Dummy extends Entity {
		float taken; int hits;
		Dummy(TickWorld w, double x, double y, double z) { super(w, x, y, z); }
		@Override public String type() { return "test:dummy"; }
		@Override public double width() { return 0.6; }
		@Override public double height() { return 1.8; }
		@Override public void tick(TickWorld w) {}
		@Override public boolean hurt(TickWorld w, String source, float amount) { taken += amount; hits++; return true; }
	}

	// ------------------------------------------------------------------------------------------------ priming and fuse

	static void redstonePrimesTntAndItExplodesAfter80Ticks() {
		TickWorld w = new TickWorld(1);
		fill(w, -3, 0, -3, 3, 0, 3, "minecraft:obsidian");
		w.set(0, 1, 0, "minecraft:tnt");
		same("tnt", w.get(p(0, 1, 0)).shortName(), "unpowered TNT stays a block");
		w.set(1, 1, 0, "minecraft:redstone_block");
		long primedAt = w.gameTime();
		yes(w.get(p(0, 1, 0)).isAir(), "powered TNT is removed and primed");
		PrimedTnt t = (PrimedTnt) w.entities().get(0);
		same(0.2, t.vy, 1e-6, "primed TNT hops 0.2 up");
		same(0.02, Math.hypot(t.vx, t.vz), 1e-9, "and 0.02 sideways");
		same(80, t.fuse);
		w.stepUntil(() -> !explosions(w).isEmpty(), 200);
		same(primedAt + 80, explosions(w).get(0).tick(), "explodes on the 80th tick");
	}

	static void tntDoesNotPassPowerToTntNextToIt() {
		TickWorld w = new TickWorld(2);
		fill(w, -3, 0, -3, 3, 0, 3, "minecraft:obsidian");
		w.set(0, 1, 0, "minecraft:tnt");
		w.set(2, 1, 0, "minecraft:tnt");
		w.set(1, 1, 0, "minecraft:redstone_block");   // powers both neighbours directly
		yes(w.get(p(0, 1, 0)).isAir() && w.get(p(2, 1, 0)).isAir());
		w.set(4, 1, 0, "minecraft:tnt");
		w.set(5, 1, 0, "minecraft:tnt");
		w.set(3, 1, 0, "minecraft:lever[face=floor,facing=east,powered=true]");
		yes(w.get(p(4, 1, 0)).isAir(), "a powered lever primes the TNT beside it");
		same("tnt", w.get(p(5, 1, 0)).shortName(), "TNT does not conduct the signal to the next TNT");
	}

	static void flintAndSteelIgnites() {
		TickWorld w = new TickWorld(3);
		put(w, 0, 0, 0, "minecraft:stone");
		put(w, 0, 1, 0, "minecraft:tnt");
		PrimedTnt t = TntModule.ignite(w, p(0, 1, 0));
		yes((t) != null);
		same("fire", t.cause);
		yes(w.get(p(0, 1, 0)).isAir());
	}

	// ------------------------------------------------------------------------------------------------ motion

	static void primedTntFallsWithGravityAndDrag() {
		TickWorld w = new TickWorld(4);
		put(w, 0, 0, 0, "minecraft:stone");
		PrimedTnt t = PrimedTnt.exact(w, 0.5, 30, 0.5, 500, "test");
		double y = 30, vy = 0;
		for (int i = 0; i < 20; i++) { vy -= 0.04; y += vy; vy *= 0.98; }
		w.step(20);
		same(y, t.y, 1e-9, "y after 20 ticks of free fall");
		same(vy, t.vy, 1e-9);
		w.step(200);
		same(1.0, t.y, 1e-9, "lands on the block");
		yes(t.onGround);
	}

	static void groundFrictionIsPointSevenTimesDrag() {
		TickWorld w = new TickWorld(5);
		fill(w, -2, 0, -2, 30, 0, 2, "minecraft:stone");
		PrimedTnt t = PrimedTnt.exact(w, 0.5, 1, 0.5, 500, "test");
		w.step(2);
		t.vx = 0.5;
		w.step(1);
		same(0.5 * 0.98 * 0.7, t.vx, 1e-9);
		w.step(1);
		same(0.5 * 0.98 * 0.7 * 0.98 * 0.7, t.vx, 1e-9);
		double slide = t.x - 0.5;
		same(0.5 + 0.5 * 0.686, slide, 1e-9);
	}

	static void tntRidesAWaterStream() {
		TickWorld w = new TickWorld(6);
		fill(w, -1, 0, -1, 12, 0, 1, "minecraft:stone");
		fill(w, -1, 1, -1, 12, 1, -1, "minecraft:stone");
		fill(w, -1, 1, 1, 12, 1, 1, "minecraft:stone");
		put(w, -1, 1, 0, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:water");
		w.step(200);								 // the stream flows 7 blocks east
		yes(w.fluidState(p(5, 1, 0)).isWater());
		PrimedTnt t = PrimedTnt.exact(w, 1.5, 1, 0.5, 1000, "test");
		w.step(100);
		yes(t.x > 3.0, "carried east by the current, x=" + t.x);
		same(0.5, t.z, 1e-6, "not pushed sideways");
	}

	// ------------------------------------------------------------------------------------------------ blocks

	static void explosionBreaksStoneButNotObsidian() {
		for (String block : new String[]{"minecraft:stone", "minecraft:obsidian"}) {
			TickWorld w = new TickWorld(7);
			fill(w, -3, -3, -3, 3, 3, 3, block);
			put(w, 0, 0, 0, "minecraft:air");
			Explosions.Result r = Explosions.explode(w, 0.5, 0.5, 0.5, 4f, false, null, Explosions.Interaction.DESTROY);
			if (block.endsWith("stone")) {
				yes(r.broken().size() >= 6, "stone around the centre breaks: " + r.broken().size());
				yes(w.get(p(1, 0, 0)).isAir() && w.get(p(0, -1, 0)).isAir());
				same(r.broken().size(), r.itemsDropped(), "TNT-type explosions drop every block");
				same(r.broken().size(), (int) w.items().stream().filter(i -> i.item.equals("minecraft:cobblestone")).count());
			} else {
				same(0, r.broken().size(), "obsidian (1200) never breaks");
			}
		}
	}

	static void blastResistanceThresholds() {
		// centre at x=0.5; a block in cell 6 starts 5.5 away: a power-4 ray (at most 5.2) reaches it with at most
		// 5.2 - 19*0.225 = 0.93 left, less than stone's (6+0.3)*0.3 = 1.89 per step but more than glass's 0.18.
		int stoneNear = 0, stoneFar = 0, glassFar = 0, obsidianNear = 0;
		for (int seed = 0; seed < 20; seed++) {
			TickWorld w = new TickWorld(seed);
			put(w, 2, 0, 0, "minecraft:stone");
			put(w, 0, 0, 3, "minecraft:obsidian");
			put(w, 6, 0, 1, "minecraft:stone");
			put(w, 1, 0, 6, "minecraft:glass");
			Explosions.explode(w, 0.5, 0.5, 0.5, 4f, false, null, Explosions.Interaction.DESTROY);
			if (w.get(p(2, 0, 0)).isAir()) stoneNear++;
			if (w.get(p(0, 0, 3)).isAir()) obsidianNear++;
			if (w.get(p(6, 0, 1)).isAir()) stoneFar++;
			if (w.get(p(1, 0, 6)).isAir()) glassFar++;
		}
		yes(stoneNear >= 19, "stone (6) 1.5 blocks away breaks: " + stoneNear + "/20");
		same(0, obsidianNear, "obsidian (1200) never");
		same(0, stoneFar, "stone 5.5 blocks away never breaks");
		yes(glassFar > 0, "glass (0.3) at the same distance does: " + glassFar + "/20");
		same(6.0f, Explosions.resistance(new TickWorld(0), BlockState.parse("minecraft:stone")));
		same(1200f, Explosions.resistance(new TickWorld(0), BlockState.parse("minecraft:obsidian")));
		same(4.2f, Explosions.resistance(new TickWorld(0), BlockState.parse("minecraft:basalt")), 1e-6);
	}

	static void tntInWaterBreaksNothing() {
		TickWorld w = new TickWorld(8);
		fill(w, -2, 0, -2, 2, 3, 2, "minecraft:stone");
		put(w, 0, 1, 0, "minecraft:water");
		put(w, 0, 2, 0, "minecraft:water");
		PrimedTnt.exact(w, 0.5, 1, 0.5, 5, "test");
		w.step(10);
		same(1, explosions(w).size());
		same(0, Explosions.history(w).get(0).broken().size(), "an explosion centred in water breaks no block");
		same("stone", w.get(p(1, 1, 0)).shortName());
	}

	static void waterloggedBlocksSurvive() {
		TickWorld w = new TickWorld(9);
		put(w, 1, 0, 0, "minecraft:oak_slab[type=bottom,waterlogged=true]");
		put(w, -1, 0, 0, "minecraft:oak_slab[type=bottom,waterlogged=false]");
		Explosions.explode(w, 0.5, 0.5, 0.5, 4f, false, null, Explosions.Interaction.DESTROY);
		same("oak_slab", w.get(p(1, 0, 0)).shortName(), "waterlogged: water's 100 resistance protects it");
		yes(w.get(p(-1, 0, 0)).isAir());
	}

	static void chainReactionPrimesTntWithShortFuse() {
		int min = 99, max = 0;
		for (int seed = 0; seed < 40; seed++) {
			TickWorld w = new TickWorld(seed);
			put(w, 2, 0, 0, "minecraft:tnt");
			Explosions.Result r = Explosions.explode(w, 0.5, 0.5, 0.5, 4f, false, null, Explosions.Interaction.DESTROY);
			same(1, r.tntPrimed());
			same(0, r.itemsDropped(), "exploded TNT drops nothing");
			PrimedTnt t = (PrimedTnt) w.entities().get(0);
			same("explosion", t.cause);
			min = Math.min(min, t.fuse); max = Math.max(max, t.fuse);
		}
		yes(min >= 10 && max <= 29 && max - min >= 10, "fuse 10-29, seen " + min + "-" + max);
	}

	static void creeperStyleExplosionsDecayDrops() {
		int dropped = 0, broken = 0;
		for (int seed = 0; seed < 10; seed++) {
			TickWorld w = new TickWorld(seed);
			fill(w, -3, -3, -3, 3, 3, 3, "minecraft:dirt");
			put(w, 0, 0, 0, "minecraft:air");
			Explosions.Result r = Explosions.explode(w, 0.5, 0.5, 0.5, 3f, false, null, Explosions.Interaction.DESTROY_WITH_DECAY);
			dropped += r.itemsDropped(); broken += r.broken().size();
		}
		double share = dropped / (double) broken;
		same(1 / 3.0, share, 0.08, "power-3 mob explosions drop about 1 in 3 blocks: " + dropped + "/" + broken);
	}

	// ------------------------------------------------------------------------------------------------ entities

	static void knockbackDirectionAndMagnitude() {
		TickWorld w = new TickWorld(10);
		PrimedTnt target = PrimedTnt.exact(w, 3.5, 10, 0.5, 100, "test");
		double cy = 10 + 0.98 * 0.0625;
		Explosions.explode(w, 0.5, cy, 0.5, 4f, false, null);
		double dx = 3, dy = 10 - cy, len = Math.sqrt(dx * dx + dy * dy);
		double impact = 1 - len / 8;						// exposure 1: nothing in between
		same(impact * dx / len, target.vx, 1e-9);
		same(impact * dy / len, target.vy, 1e-9, "primed TNT is pushed along the line to its feet");
		same(0, target.vz, 1e-12);

		Dummy mob = w.addEntity(new Dummy(w, 0.5, 10, 4.5));
		Explosions.explode(w, 0.5, 10, 0.5, 4f, false, null);
		double eye = 1.8 * 0.85, l2 = Math.sqrt(16 + eye * eye), i2 = 1 - Math.sqrt(16) / 8;
		same(i2 * 4 / l2, mob.vz, 1e-9, "a mob is pushed along the line to its eyes, scaled by feet distance");
		same(i2 * eye / l2, mob.vy, 1e-9);
	}

	static void damageAtDistanceAndBehindCover() {
		TickWorld w = new TickWorld(11);
		Dummy open = w.addEntity(new Dummy(w, 4.5, 0, 0.5));
		Dummy covered = w.addEntity(new Dummy(w, -3.5, 0, 0.5));
		fill(w, -2, -1, -2, -2, 3, 3, "minecraft:obsidian");
		Dummy far = w.addEntity(new Dummy(w, 9.5, 0, 0.5));
		Explosions.explode(w, 0.5, 0, 0.5, 4f, false, null);
		double i = 1 - 4.0 / 8;
		same((i * i + i) / 2 * 7 * 8 + 1, open.taken, 1e-4, "damage 4 blocks away in the open");
		same(22.0, open.taken, 1e-4);
		same(1.0, covered.taken, 1e-6, "behind a full wall exposure is 0: only the +1");
		same(0, covered.vx, 1e-12, "and no knockback");
		same(0, far.hits, "beyond 2 x power no damage");
		float half = Explosions.seenPercent(w, 0.5, 0, 0.5, open.box());
		same(1f, half);
	}

	static void explosionsDestroyNearbyItemsButNotNetherStars() {
		TickWorld w = new TickWorld(12);
		put(w, 0, -1, 0, "minecraft:obsidian");
		ItemEntity cobble = w.spawnItem("minecraft:cobblestone", 1, 1.5, 0, 0.5, 0, 0, 0);
		ItemEntity star = w.spawnItem("minecraft:nether_star", 1, -0.5, 0, 0.5, 0, 0, 0);
		ItemEntity distant = w.spawnItem("minecraft:cobblestone", 1, 7.9, 0, 0.5, 0, 0, 0);
		Explosions.Result r = Explosions.explode(w, 0.5, 0.06, 0.5, 4f, false, null, Explosions.Interaction.DESTROY);
		yes(cobble.removed, "an item 1 block away takes far more than its 5 health");
		no(star.removed);
		yes(star.vx < 0, "the nether star is knocked back");
		no(distant.removed, "an item 7.4 blocks away takes 3.3 damage and survives with 1 health");
		same(1, r.itemEntitiesDestroyed());
	}

	// ------------------------------------------------------------------------------------------------ pistons

	static void pistonPushesPrimedTnt() {
		TickWorld w = new TickWorld(13);
		fill(w, -1, 0, -1, 6, 0, 1, "minecraft:stone");
		put(w, 0, 1, 0, "minecraft:piston[facing=east,extended=false]");
		PrimedTnt t = PrimedTnt.exact(w, 1.5, 1, 0.5, 300, "test");
		w.step(2);
		w.set(-1, 1, 0, "minecraft:redstone_block");
		w.step(3);
		same("piston_head", w.get(p(1, 1, 0)).shortName());
		yes(t.x - 0.49 >= 2.0 - 1e-6, "the head pushed the TNT out of its cell: x=" + t.x);
	}

	static void movingSlimeLaunchesTnt() {
		TickWorld w = new TickWorld(14);
		put(w, 0, 0, 0, "minecraft:sticky_piston[facing=up,extended=false]");
		put(w, 0, 1, 0, "minecraft:slime_block");
		PrimedTnt t = PrimedTnt.exact(w, 0.5, 2, 0.5, 300, "test");
		put(w, 1, 0, 0, "minecraft:stone");
		w.step(1);
		w.set(0, -1, 0, "minecraft:redstone_block");
		w.step(1);
		yes(t.vy > 0.5, "the slime block moving up sets the TNT's vertical speed to 1: vy=" + t.vy);
	}

	// ------------------------------------------------------------------------------------------------ sources

	static void tntSourceSpawnsOnTheDesignClockAndIsLabelled() {
		TickWorld w = new TickWorld(15);
		fill(w, -4, 0, -4, 4, 0, 4, "minecraft:obsidian");
		TntSource s = TntModule.addSource(w, new TntSource(p(0, 1, 0), 40, 0));
		w.step(400);
		same(10, s.spawned, "one primed TNT every 40 gt");
		List<SimEvent> spawns = w.events(SimEvent.Type.ENTITY_SPAWNED);
		same(10, spawns.size());
		for (SimEvent e : spawns) yes(e.detail().contains("duplication not simulated or judged"));
		same(40, spawns.get(0).tick());
		same(119, explosions(w).get(0).tick(), "TNT that appears during a tick moves that tick, so it explodes 79 ticks later");
		same(8, explosions(w).size(), "spawns at 40..400 explode at 119, 159 .. 399");
		same(1800.0, s.perHour());
	}
}
