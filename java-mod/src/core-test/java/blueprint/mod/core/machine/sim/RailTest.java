package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class RailTest {
	public static void main(String[] a) {
		run("straightLineCurveAndSlope", RailTest::straightLineCurveAndSlope);
		run("straightRailsNeverCurve", RailTest::straightRailsNeverCurve);
		run("tJunctionSwitchesWithRedstone", RailTest::tJunctionSwitchesWithRedstone);
		run("railBreaksWithoutSupport", RailTest::railBreaksWithoutSupport);
		run("poweredRailPassesPowerEightRails", RailTest::poweredRailPassesPowerEightRails);
		run("nineRailsOneSourceInTheMiddleReachEightEachWay", RailTest::nineRailsOneSourceInTheMiddleReachEightEachWay);
		run("activatorRailsChainSeparatelyFromPoweredRails", RailTest::activatorRailsChainSeparatelyFromPoweredRails);
		blueprint.mod.core.Check.done(RailTest.class);
	}

	static void straightLineCurveAndSlope() {
		TickWorld w = new TickWorld(1);
		fill(w, -3, 0, -3, 6, 0, 6, "minecraft:stone");
		w.set(p(0, 1, 0), "minecraft:rail");
		w.set(p(1, 1, 0), "minecraft:rail");
		same("east_west", shape(w, 0, 1, 0));
		same("east_west", shape(w, 1, 1, 0));
		w.set(p(1, 1, 1), "minecraft:rail");
		same("south_west", shape(w, 1, 1, 0), "corner rail curves toward its two neighbours");
		same("north_south", shape(w, 1, 1, 1));
		// slope: a rail one block up next to the line end
		put(w, -1, 1, 0, "minecraft:stone");
		w.set(p(-1, 2, 0), "minecraft:rail");
		same("ascending_west", shape(w, 0, 1, 0), "rail climbs toward the higher rail");
	}

	static void straightRailsNeverCurve() {
		TickWorld w = new TickWorld(1);
		fill(w, -3, 0, -3, 6, 0, 6, "minecraft:stone");
		w.set(p(0, 1, 0), "minecraft:powered_rail");
		w.set(p(1, 1, 0), "minecraft:powered_rail");
		w.set(p(1, 1, 1), "minecraft:powered_rail");
		same("east_west", shape(w, 1, 1, 0));
		same("north_south", shape(w, 1, 1, 1));
	}

	static void tJunctionSwitchesWithRedstone() {
		TickWorld w = new TickWorld(1);
		fill(w, -3, 0, -3, 6, 0, 6, "minecraft:stone");
		// T: west, east and south arms around (1,1,0)
		w.set(p(0, 1, 0), "minecraft:rail");
		w.set(p(2, 1, 0), "minecraft:rail");
		w.set(p(1, 1, 1), "minecraft:rail");
		w.set(p(1, 1, 0), "minecraft:rail");
		String unpowered = shape(w, 1, 1, 0);
		same("south_east", unpowered, "unpowered T favours south-east (Java's RailState order)");
		w.set(p(1, 1, -1), "minecraft:lever[face=floor,facing=north,powered=false]");
		w.use(p(1, 1, -1));
		same("south_west", shape(w, 1, 1, 0), "powered T switches to south-west");
	}

	static void railBreaksWithoutSupport() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 0, 0, "minecraft:stone");
		w.set(p(0, 1, 0), "minecraft:rail");
		w.set(p(0, 0, 0), "minecraft:air");
		yes(w.get(p(0, 1, 0)).isAir());
	}

	static void poweredRailPassesPowerEightRails() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 9, "minecraft:powered_rail");
		w.set(p(-1, 1, 0), "minecraft:redstone_block");
		for (int x = 0; x <= 8; x++) yes(powered(w, x, 1, 0), "rail " + x + " powered");
		no(powered(w, 9, 1, 0), "the 10th rail (9 away from the powered one) stays off");
		w.set(p(-1, 1, 0), "minecraft:air");
		for (int x = 0; x <= 9; x++) no(powered(w, x, 1, 0), "rail " + x + " off after the source goes");
	}

	static void nineRailsOneSourceInTheMiddleReachEightEachWay() {
		TickWorld w = new TickWorld(1);
		lineX(w, -9, 9, "minecraft:powered_rail");
		put(w, 0, 0, 0, "minecraft:redstone_block");
		w.set(p(0, 1, 0), "minecraft:powered_rail[shape=east_west]");
		w.updateAll();
		int on = 0;
		for (int x = -9; x <= 9; x++) if (powered(w, x, 1, 0)) on++;
		same(17, on, "17 rails per source (mechanic rails)");
		no(powered(w, -9, 1, 0));
		no(powered(w, 9, 1, 0));
	}

	static void activatorRailsChainSeparatelyFromPoweredRails() {
		TickWorld w = new TickWorld(1);
		lineX(w, 0, 3, "minecraft:activator_rail");
		put(w, 4, 1, 0, "minecraft:powered_rail[shape=east_west]");
		w.set(p(-1, 1, 0), "minecraft:redstone_block");
		for (int x = 0; x <= 3; x++) yes(powered(w, x, 1, 0));
		no(powered(w, 4, 1, 0), "a powered rail does not take power from an activator rail");
	}
}
