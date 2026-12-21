package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class CartTransferTest {
	public static void main(String[] a) {
		run("detectorRailPowersWhileACartIsOnIt", CartTransferTest::detectorRailPowersWhileACartIsOnIt);
		run("detectorRailComparatorReadsAChestCartsFill", CartTransferTest::detectorRailComparatorReadsAChestCartsFill);
		run("poweredActivatorRailLocksAHopperCart", CartTransferTest::poweredActivatorRailLocksAHopperCart);
		run("poweredActivatorRailEjectsARider", CartTransferTest::poweredActivatorRailEjectsARider);
		run("movingCartPicksUpAMob", CartTransferTest::movingCartPicksUpAMob);
		run("hopperCartCollectsItemsThroughTheBlockAboveTheTrack", CartTransferTest::hopperCartCollectsItemsThroughTheBlockAboveTheTrack);
		run("hopperCartPullsFromAChestAboveOneItemPerTick", CartTransferTest::hopperCartPullsFromAChestAboveOneItemPerTick);
		run("hopperUnderTheRailEmptiesAHopperCartAtTwoAndAHalfPerSecond", CartTransferTest::hopperUnderTheRailEmptiesAHopperCartAtTwoAndAHalfPerSecond);
		run("chestCartFilledAndEmptiedByHoppers", CartTransferTest::chestCartFilledAndEmptiedByHoppers);
		run("tntCartOnPoweredActivatorRailExplodesAfterEightyTicks", CartTransferTest::tntCartOnPoweredActivatorRailExplodesAfterEightyTicks);
		run("tntCartExplosionPowerGrowsWithSpeed", CartTransferTest::tntCartExplosionPowerGrowsWithSpeed);
		run("tntCartPrimedByAnExplosionOrFire", CartTransferTest::tntCartPrimedByAnExplosionOrFire);
		run("tntCartExplodesAfterAFallOfThreeBlocks", CartTransferTest::tntCartExplodesAfterAFallOfThreeBlocks);
		run("furnaceCartPushesItselfAtFourBlocksPerSecond", CartTransferTest::furnaceCartPushesItselfAtFourBlocksPerSecond);
		blueprint.mod.core.Check.done(CartTransferTest.class);
	}

	static void detectorRailPowersWhileACartIsOnIt() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 20, "minecraft:rail");
		put(w, 5, 1, 0, "minecraft:detector_rail[shape=east_west,powered=false]");
		put(w, 5, 1, 1, "minecraft:redstone_wire[north=side,south=none,east=none,west=none,power=0]");
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		boolean seenOn = false; int dustMax = 0;
		for (int i = 0; i < 25; i++) { w.step(1); if (powered(w, 5, 1, 0)) seenOn = true; dustMax = Math.max(dustMax, w.power(p(5, 1, 1))); }
		yes(seenOn, "detector rail switched on as the cart rolled over it");
		same(15, dustMax, "it gives a signal of 15");
		yes(w.isConductor(p(5, 0, 0)));
		w.step(40);
		no(powered(w, 5, 1, 0), "off again (re-checked every 20 gt) once the cart has gone");
		same(0, w.power(p(5, 1, 1)));
	}

	static void detectorRailComparatorReadsAChestCartsFill() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 6, "minecraft:rail");
		put(w, 3, 1, 0, "minecraft:detector_rail[shape=east_west,powered=false]");
		put(w, 3, 1, 1, "minecraft:comparator[facing=north,mode=compare,powered=false]");
		ChestMinecart c = new ChestMinecart(w, 3.5, 1.0625, 0.5);
		c.inventory.add("minecraft:cobblestone", 64 * 27 / 2);
		w.step(30);
		yes(powered(w, 3, 1, 0));
		same(c.inventory.signal(), w.comparatorOutput(p(3, 1, 1)), "comparator shows the cart's fill level");
		same(8, c.inventory.signal(), "half full chest cart = 8");
	}

	static void poweredActivatorRailLocksAHopperCart() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:activator_rail");
		put(w, 2, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		yes(powered(w, 2, 1, 0));
		HopperMinecart c = new HopperMinecart(w, 2.5, 1.0625, 0.5);
		w.step(2);
		no(c.enabled, "locked on the powered activator rail");
		w.spawnItem("minecraft:sugar_cane", 1, 2.5, 1.2, 0.5, 0, 0, 0);
		w.step(10);
		same(0, c.inventory.total(), "a locked hopper cart picks nothing up");
		w.set(p(2, 0, 0), "minecraft:stone");
		w.step(2);
		no(powered(w, 2, 1, 0));
		yes(c.enabled, "unlocked on the unpowered activator rail");
		same(1, c.inventory.total(), "and then picks the item up");
	}

	static void poweredActivatorRailEjectsARider() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:activator_rail");
		put(w, 2, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		RideableMinecart c = new RideableMinecart(w, 2.5, 1.0625, 0.5);
		Probe rider = w.addEntity(new Probe(w, 2.5, 1.0625, 0.5));
		yes(CartSystem.of(w).ride(rider, c));
		w.step(2);
		yes((c.passenger) == null);
		yes((CartModule.vehicleOf(w, rider)) == null);
	}

	static void movingCartPicksUpAMob() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 20, "minecraft:rail");
		RideableMinecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		Probe mob = w.addEntity(new Probe(w, 5.5, 1.0625, 0.5));
		c.vx = 0.4;
		w.step(30);
		same(mob, c.passenger);
		same(c.x, mob.x, 1e-9);
	}

	static void hopperCartCollectsItemsThroughTheBlockAboveTheTrack() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 8, "minecraft:rail");
		fill(w, 0, 2, -1, 8, 2, 1, "minecraft:grass_block");
		HopperMinecart c = new HopperMinecart(w, 4.5, 1.0625, 0.5);
		for (int i = 0; i < 10; i++) w.spawnItem("minecraft:sugar_cane", 1, 4.5, 3.0, 0.5, 0, 0, 0);
		w.spawnItem("minecraft:sugar_cane", 1, 4.5, 3.0, 1.5, 0, 0, 0);   // on the next row: out of reach
		w.spawnItem("minecraft:sugar_cane", 1, 4.5, 4.2, 0.5, 0, 0, 0);   // too high: lands, then collected
		w.step(1);
		same(1, c.inventory.total(), "one item entity per tick");
		w.step(30);
		same(11, c.inventory.total(), "all items lying on the block above the cart, one per tick");
		same(1, w.items().stream().filter(e -> !e.removed).count(), "the item over the next row stays");
	}

	static void hopperCartPullsFromAChestAboveOneItemPerTick() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:rail");
		put(w, 2, 2, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		w.insert(p(2, 2, 0), "minecraft:iron_ingot", 30);
		HopperMinecart c = new HopperMinecart(w, 2.5, 1.0625, 0.5);
		w.step(1);
		int after1 = c.inventory.total();
		w.step(19);
		same(20, c.inventory.total(), "20 items/s: one per game tick, no cooldown (first tick: " + after1 + ")");
	}

	static void hopperUnderTheRailEmptiesAHopperCartAtTwoAndAHalfPerSecond() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:rail");
		put(w, 2, 0, 0, "minecraft:hopper[enabled=true,facing=down]");
		put(w, 2, -1, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		HopperMinecart c = new HopperMinecart(w, 2.5, 1.0625, 0.5);
		c.enabled = false;
		c.inventory.add("minecraft:sugar_cane", 64);
		w.step(201);
		int moved = 64 - c.inventory.total();
		same(25, moved, 1, "8 gt per item = 2.5 items/s for 10 s");
		int inChest = w.container(p(2, -1, 0)).getOrDefault("minecraft:sugar_cane", 0);
		yes(inChest >= moved - 1, "the hopper passes them on to the chest below: " + inChest);
	}

	static void chestCartFilledAndEmptiedByHoppers() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:rail");
		put(w, 2, 2, 0, "minecraft:hopper[enabled=true,facing=down]");
		w.insert(p(2, 2, 0), "minecraft:cobblestone", 64);
		put(w, 2, 0, 0, "minecraft:hopper[enabled=true,facing=down]");
		ChestMinecart c = new ChestMinecart(w, 2.5, 1.0625, 0.5);
		w.step(400);
		int fromAbove = 64 - w.container(p(2, 2, 0)).getOrDefault("minecraft:cobblestone", 0);
		int below = w.container(p(2, 0, 0)).getOrDefault("minecraft:cobblestone", 0);
		same(50, fromAbove, 1, "hopper above pushes 2.5 items/s into the chest cart (400 gt)");
		yes(below >= 48 && below <= fromAbove, "hopper below pulls them back out at the same rate: " + below);
		same(fromAbove - below, c.inventory.total());
	}

	static void tntCartOnPoweredActivatorRailExplodesAfterEightyTicks() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 4, "minecraft:activator_rail");
		put(w, 2, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		TntMinecart c = new TntMinecart(w, 2.5, 1.0625, 0.5);
		w.step(1);
		yes(c.isPrimed());
		long start = w.gameTime();
		w.stepUntil(() -> c.removed, 200);
		same(81, w.gameTime() - start, 1);
		var blasts = CartSystem.of(w).explosions;
		same(1, blasts.size());
		same(4.0f, blasts.get(0).power(), 1e-6, "standing still: power exactly 4");
	}

	static void tntCartExplosionPowerGrowsWithSpeed() {
		TickWorld w = new TickWorld(7);
		float max = 0;
		for (int i = 0; i < 200; i++) {
			TntMinecart c = new TntMinecart(w, 0.5, 10, 0.5);
			float p = c.explode(w, 0.4 * 0.4);
			yes(p >= 4 && p <= 4 + 1.5 * 0.4 + 1e-6, "power " + p);
			max = Math.max(max, p);
		}
		yes(max > 4.5, "speed bonus up to 1.5 x 0.4 = 0.6");
		TntMinecart fast = new TntMinecart(w, 0.5, 10, 0.5);
		yes(fast.explode(w, 100) <= 4 + 1.5 * 5 + 1e-6, "speed term capped at 5");
	}

	static void tntCartPrimedByAnExplosionOrFire() {
		TickWorld w = new TickWorld(3);
		lineX(w, 0, 4, "minecraft:rail");
		TntMinecart c = new TntMinecart(w, 2.5, 1.0625, 0.5);
		c.hurt(w, "explosion", 10);
		yes(c.isPrimed() && c.fuse < 40, "short random fuse: " + c.fuse);
		w.step(45);
		yes(c.removed);
		TntMinecart d = new TntMinecart(w, 1.5, 1.0625, 0.5);
		d.hurt(w, "player", 10);
		yes(d.removed && !d.isPrimed(), "broken by hand at rest: drops as an item instead");
	}

	static void tntCartExplodesAfterAFallOfThreeBlocks() {
		TickWorld w = new TickWorld(3);
		fill(w, -2, 0, -2, 2, 0, 2, "minecraft:stone");
		TntMinecart c = new TntMinecart(w, 0.5, 6, 0.5);
		w.step(40);
		yes(c.removed);
		same(1, CartSystem.of(w).explosions.size());
	}

	static void furnaceCartPushesItselfAtFourBlocksPerSecond() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 100, "minecraft:rail");
		FurnaceMinecart c = new FurnaceMinecart(w, 0.5, 1.0625, 0.5);
		c.addFuel(3600, 1, 0);
		w.step(40);
		double x0 = c.x;
		w.step(20);
		same(0.2, (c.x - x0) / 20, 1e-6);
	}

	/** A stand-in mob for riding tests. */
	static final class Probe extends Entity {
		Probe(TickWorld w, double x, double y, double z) { super(w, x, y, z); }
		@Override public String type() { return "minecraft:zombie"; }
		@Override public double width() { return 0.6; }
		@Override public double height() { return 1.95; }
		@Override public void tick(TickWorld w) {}
	}
}
