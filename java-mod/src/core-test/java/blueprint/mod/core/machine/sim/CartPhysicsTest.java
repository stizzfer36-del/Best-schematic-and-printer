package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class CartPhysicsTest {
	public static void main(String[] a) {
		run("topSpeedOnPoweredLineIsPointFourPerTick", CartPhysicsTest::topSpeedOnPoweredLineIsPointFourPerTick);
		run("plainCartCoastsAboutTenBlocksFromTopSpeed", CartPhysicsTest::plainCartCoastsAboutTenBlocksFromTopSpeed);
		run("emptyHopperCartCoastsEightyBlocks", CartPhysicsTest::emptyHopperCartCoastsEightyBlocks);
		run("fullHopperCartStopsSooner", CartPhysicsTest::fullHopperCartStopsSooner);
		run("unpoweredPoweredRailStopsACart", CartPhysicsTest::unpoweredPoweredRailStopsACart);
		run("poweredRailKicksAStoppedCartAwayFromASolidBlock", CartPhysicsTest::poweredRailKicksAStoppedCartAwayFromASolidBlock);
		run("cartBouncesBackOffAnOpaqueEndBlockOnAPoweredLine", CartPhysicsTest::cartBouncesBackOffAnOpaqueEndBlockOnAPoweredLine);
		run("cartGoesDownASlopeAndPicksUpSpeed", CartPhysicsTest::cartGoesDownASlopeAndPicksUpSpeed);
		run("cartFollowsACurve", CartPhysicsTest::cartFollowsACurve);
		run("cartLeavesTheTrackAtAnOpenEnd", CartPhysicsTest::cartLeavesTheTrackAtAnOpenEnd);
		run("movingCartPassesItsSpeedToACartItHits", CartPhysicsTest::movingCartPassesItsSpeedToACartItHits);
		blueprint.mod.core.Check.done(CartPhysicsTest.class);
	}

	static void topSpeedOnPoweredLineIsPointFourPerTick() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 200, "minecraft:powered_rail");
		for (int x = 0; x <= 200; x += 16) put(w, x, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		yes(powered(w, 100, 1, 0));
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.1;
		w.step(60);
		double x0 = c.x;
		w.step(20);
		same(0.4, (c.x - x0) / 20, 1e-9, "8 m/s = 0.4 blocks per game tick");
		same(1.0625, c.y, 1e-9, "carts ride 1/16 above the rail block");
		yes(c.horizontalSpeed() > 0.4, "the velocity itself keeps growing past the per-tick move clamp");
	}

	static void plainCartCoastsAboutTenBlocksFromTopSpeed() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 60, "minecraft:rail");
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		w.step(400);
		double d = c.x - 0.5;
		same(10.0, d, 0.5, "0.4 / (1 - 0.96) = 10 blocks");
		yes(c.horizontalSpeed() < 1e-3);
	}

	static void emptyHopperCartCoastsEightyBlocks() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 120, "minecraft:rail");
		HopperMinecart c = new HopperMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		w.step(3000);
		same(80.0, c.x - 0.5, 1.0, "0.4 / (1 - 0.995) = 80 blocks (wiki: an empty hopper cart rolls ~85 blocks from a starter)");
	}

	static void fullHopperCartStopsSooner() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 120, "minecraft:rail");
		HopperMinecart c = new HopperMinecart(w, 0.5, 1.0625, 0.5);
		c.enabled = false;
		for (int i = 0; i < 5; i++) c.inventory.add("minecraft:sugar_cane", 64);
		c.vx = 0.4;
		w.step(3000);
		same(20.0, c.x - 0.5, 1.0, "0.4 / (1 - 0.98) = 20 blocks when full");
	}

	static void unpoweredPoweredRailStopsACart() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 30, "minecraft:rail");
		put(w, 10, 1, 0, "minecraft:powered_rail[shape=east_west,powered=false]");
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		w.step(100);
		yes(c.x < 12, "stopped within about a block of the brake: x=" + c.x);
		same(0, c.horizontalSpeed(), 1e-9);
	}

	static void poweredRailKicksAStoppedCartAwayFromASolidBlock() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 20, "minecraft:powered_rail");
		put(w, -1, 1, 0, "minecraft:stone");
		put(w, 0, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		w.step(40);
		yes(c.x > 5, "launched east, away from the stone: x=" + c.x);
	}

	static void cartBouncesBackOffAnOpaqueEndBlockOnAPoweredLine() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 9, "minecraft:powered_rail");
		put(w, 10, 1, 0, "minecraft:stone");
		put(w, -1, 1, 0, "minecraft:stone");
		put(w, 4, 0, 0, "minecraft:redstone_block");
		w.updateAll();
		Minecart c = new RideableMinecart(w, 1.5, 1.0625, 0.5);
		c.vx = 0.3;
		double maxX = 0, minXAfter = 99;
		boolean turned = false;
		for (int i = 0; i < 200; i++) { w.step(1); maxX = Math.max(maxX, c.x); if (c.vx < 0) turned = true; if (turned) minXAfter = Math.min(minXAfter, c.x); }
		yes(maxX <= 9.51 + 1e-9, "stopped by the stone at x=10 (box half width 0.49): " + maxX);
		yes(turned && minXAfter < 2, "ping-pongs back west");
	}

	static void cartGoesDownASlopeAndPicksUpSpeed() {
		TickWorld w = new TickWorld(1);
		fill(w, -2, 0, -2, 20, 0, 2, "minecraft:stone");
		// staircase down to the east: rails at (0,4)...(3,1)
		for (int i = 0; i < 4; i++) { fill(w, i, 1, 0, i, 4 - i, 0, "minecraft:stone"); }
		for (int i = 0; i < 4; i++) put(w, i, 5 - i, 0, "minecraft:rail[shape=ascending_west]");
		for (int x = 4; x <= 20; x++) put(w, x, 1, 0, "minecraft:rail[shape=east_west]");
		Minecart c = new RideableMinecart(w, 0.5, 5.5, 0.5);
		w.step(200);
		yes(c.x > 7, "rolled down the slope and along the flat: x=" + c.x);
		same(1.0625, c.y, 1e-6);
	}

	static void cartFollowsACurve() {
		TickWorld w = new TickWorld(1);
		fill(w, -2, 0, -2, 20, 0, 20, "minecraft:stone");
		for (int x = 0; x < 5; x++) put(w, x, 1, 0, "minecraft:rail[shape=east_west]");
		put(w, 5, 1, 0, "minecraft:rail[shape=south_west]");
		for (int z = 1; z <= 15; z++) put(w, 5, 1, z, "minecraft:rail[shape=north_south]");
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		w.step(80);
		same(5.5, c.x, 1e-6, "turned onto the x=5 line, centred on it");
		yes(c.z > 1.5, "went round the curve and south: z=" + c.z);
	}

	static void cartLeavesTheTrackAtAnOpenEnd() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 5, "minecraft:rail");
		Minecart c = new RideableMinecart(w, 0.5, 1.0625, 0.5);
		c.vx = 0.4;
		w.step(40);
		no(c.onRails);
		yes(c.x > 6, "rolled off the end: x=" + c.x);
	}

	static void movingCartPassesItsSpeedToACartItHits() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 60, "minecraft:rail");
		Minecart a = new ChestMinecart(w, 0.5, 1.0625, 0.5);
		Minecart b = new ChestMinecart(w, 6.5, 1.0625, 0.5);
		a.vx = 0.4;
		w.step(200);
		yes(b.x > 10, "the struck cart rolls on: x=" + b.x);
		yes(a.x < b.x - 0.9, "carts do not pass through each other");
	}
}
