package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class RedstoneTest {
	public static void main(String[] a) {
		run("leverAndSixteenDustGiveFifteenDownToZero", RedstoneTest::leverAndSixteenDustGiveFifteenDownToZero);
		run("dustWeaklyPowersBlockButNotDustBeyondIt", RedstoneTest::dustWeaklyPowersBlockButNotDustBeyondIt);
		run("repeaterDelayFourIsEightGameTicks", RedstoneTest::repeaterDelayFourIsEightGameTicks);
		run("repeaterLockedByPoweredSideRepeaterKeepsItsOutput", RedstoneTest::repeaterLockedByPoweredSideRepeaterKeepsItsOutput);
		run("torchInvertsWithTwoTickDelay", RedstoneTest::torchInvertsWithTwoTickDelay);
		run("buttonPulseLengths", RedstoneTest::buttonPulseLengths);
		run("observerDelayAndPulseLength", RedstoneTest::observerDelayAndPulseLength);
		run("comparatorReadsHopperFill", RedstoneTest::comparatorReadsHopperFill);
		run("comparatorSubtractMode", RedstoneTest::comparatorSubtractMode);
		run("loadsBlueprintWithContainerItems", RedstoneTest::loadsBlueprintWithContainerItems);
		blueprint.mod.core.Check.done(RedstoneTest.class);
	}

	/** (a) mechanic redstone_dust: a lever powers 16 dust in a line with 15, 14, ..., 1, 0. */
	static void leverAndSixteenDustGiveFifteenDownToZero() {
		TickWorld w = new TickWorld(1);
		fill(w, 0, 0, 0, 17, 0, 0, "minecraft:stone");
		for (int x = 1; x <= 16; x++) w.set(x, 1, 0, "minecraft:redstone_wire[power=0]");
		w.set(0, 1, 0, "minecraft:lever[face=floor,facing=east,powered=false]");
		w.use(p(0, 1, 0));
		for (int x = 1; x <= 16; x++) same(16 - x, w.power(p(x, 1, 0)), "dust at x=" + x);
		w.use(p(0, 1, 0));
		for (int x = 1; x <= 16; x++) same(0, w.power(p(x, 1, 0)), "dust at x=" + x + " after lever off");
	}

	/** Dust weakly powers the block it points into; that block powers no dust beyond it (mechanic strong_weak_power). */
	static void dustWeaklyPowersBlockButNotDustBeyondIt() {
		TickWorld w = new TickWorld(1);
		fill(w, 0, 0, 0, 4, 0, 0, "minecraft:stone");
		put(w, 2, 1, 0, "minecraft:stone");
		w.set(1, 1, 0, "minecraft:redstone_wire[power=0]");
		w.set(3, 1, 0, "minecraft:redstone_wire[power=0]");
		w.set(0, 1, 0, "minecraft:redstone_block");
		same(15, w.power(p(1, 1, 0)));
		yes(w.isPowered(p(2, 1, 0)), "block the dust points into is powered");
		same(0, w.power(p(3, 1, 0)), "weakly powered block does not power dust");
	}

	/** (b) mechanic repeater: delay 4 = 8 game ticks, both on and off. */
	static void repeaterDelayFourIsEightGameTicks() {
		TickWorld w = new TickWorld(1);
		fill(w, 0, 0, 0, 2, 0, 0, "minecraft:stone");
		w.set(1, 1, 0, "minecraft:repeater[delay=4,facing=west,locked=false,powered=false]");
		w.set(0, 1, 0, "minecraft:lever[face=floor,facing=east,powered=false]");
		w.use(p(0, 1, 0));
		same(8, w.stepUntil(() -> w.isPowered(p(1, 1, 0)), 50));
		w.use(p(0, 1, 0));
		same(8, w.stepUntil(() -> !w.isPowered(p(1, 1, 0)), 50));
	}

	static void repeaterLockedByPoweredSideRepeaterKeepsItsOutput() {
		TickWorld w = new TickWorld(1);
		fill(w, -1, 0, -2, 2, 0, 2, "minecraft:stone");
		w.set(1, 1, 0, "minecraft:repeater[delay=1,facing=west,locked=false,powered=false]");
		// side repeater at (1,1,-1) pointing south into the main repeater's side, fed by a lever at (1,1,-2)
		w.set(1, 1, -1, "minecraft:repeater[delay=1,facing=north,locked=false,powered=false]");
		w.set(1, 1, -2, "minecraft:lever[face=floor,facing=south,powered=false]");
		w.set(0, 1, 0, "minecraft:lever[face=floor,facing=east,powered=false]");
		w.use(p(1, 1, -2));
		w.step(4);
		yes(w.isPowered(p(1, 1, -1)));
		same("true", w.get(p(1, 1, 0)).get("locked"));
		w.use(p(0, 1, 0));
		w.step(10);
		no(w.isPowered(p(1, 1, 0)), "locked repeater ignores its input");
	}

	/** Mechanic redstone_torch: an inverter turns off 2 gt after its support block is powered. */
	static void torchInvertsWithTwoTickDelay() {
		TickWorld w = new TickWorld(1);
		fill(w, 0, 0, 0, 2, 0, 0, "minecraft:stone");
		put(w, 1, 1, 0, "minecraft:stone");
		w.set(1, 2, 0, "minecraft:redstone_torch[lit=true]");
		w.set(0, 1, 0, "minecraft:lever[face=wall,facing=west,powered=false]");
		yes(w.isPowered(p(1, 2, 0)));
		w.use(p(0, 1, 0));
		same(2, w.stepUntil(() -> !w.isPowered(p(1, 2, 0)), 20));
	}

	/** Mechanic button: stone 20 gt, wooden 30 gt. */
	static void buttonPulseLengths() {
		for (String[] b : new String[][]{{"stone_button", "20"}, {"oak_button", "30"}}) {
			TickWorld w = new TickWorld(1);
			put(w, 0, 0, 0, "minecraft:stone");
			w.set(0, 1, 0, "minecraft:" + b[0] + "[face=floor,facing=north,powered=false]");
			w.use(p(0, 1, 0));
			yes(w.isPowered(p(0, 1, 0)));
			same(Integer.parseInt(b[1]), w.stepUntil(() -> !w.isPowered(p(0, 1, 0)), 100), b[0]);
		}
	}

	/** Mechanic observer: 2 gt after the watched block changes it pulses for 2 gt from its back. */
	static void observerDelayAndPulseLength() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 0, 0, "minecraft:observer[facing=east,powered=false]");
		put(w, 0, -1, 0, "minecraft:stone");
		w.set(1, 0, 0, "minecraft:stone");
		same(2, w.stepUntil(() -> w.isPowered(p(0, 0, 0)), 20));
		same(15, w.getSignal(p(0, 0, 0), Dir.EAST), "output from the back, to the west");
		same(2, w.stepUntil(() -> !w.isPowered(p(0, 0, 0)), 20));
		same(1, w.events(SimEvent.Type.OBSERVER_PULSE).size());
	}

	/** (k) mechanic comparator: a hopper with N items gives floor(1 + 14 * N / (5*64)), 0 when empty. */
	static void comparatorReadsHopperFill() {
		int[][] cases = {{0, 0}, {1, 1}, {22, 1}, {23, 2}, {45, 2}, {46, 3}, {64, 3}, {160, 8}, {319, 14}, {320, 15}};
		for (int[] c : cases) {
			TickWorld w = new TickWorld(1);
			put(w, 1, 0, 0, "minecraft:stone");
			w.set(0, 1, 0, "minecraft:hopper[enabled=true,facing=down]");
			w.set(1, 1, 0, "minecraft:comparator[facing=west,mode=compare,powered=false]");
			if (c[0] > 0) w.insert(p(0, 1, 0), "minecraft:cobblestone", c[0]);
			w.step(4);
			same(c[1], w.power(p(1, 1, 0)), c[0] + " items");
			int expected = c[0] == 0 ? 0 : (int) Math.floor(1 + 14.0 * c[0] / 320.0);
			same(expected, c[1], "table matches the wiki formula");
		}
	}

	static void comparatorSubtractMode() {
		TickWorld w = new TickWorld(1);
		fill(w, -1, 0, -1, 3, 0, 1, "minecraft:stone");
		w.set(1, 1, 0, "minecraft:comparator[facing=west,mode=subtract,powered=false]");
		// rear: a full-strength redstone block; side: dust at strength 15 - 4 = 11 from a block 5 dust away
		for (int z = -1; z >= -5; z--) put(w, 1, 0, z, "minecraft:stone");
		for (int z = -1; z >= -4; z--) w.set(1, 1, z, "minecraft:redstone_wire[power=0]");
		w.set(1, 1, -5, "minecraft:redstone_block");
		w.set(0, 1, 0, "minecraft:redstone_block");
		w.step(6);
		same(15 - w.power(p(1, 1, -1)), w.power(p(1, 1, 0)));
		same(12, w.power(p(1, 1, -1)));
		same(3, w.power(p(1, 1, 0)));
	}

	/** TickWorld.of loads a blueprint as a settled world, with container contents. */
	static void loadsBlueprintWithContainerItems() {
		var r = new java.util.HashMap<Pos, BlockState>();
		for (int x = 0; x < 4; x++) r.put(p(x, 0, 0), BlockState.parse("minecraft:stone"));
		r.put(p(0, 1, 0), BlockState.parse("minecraft:lever[face=floor,facing=east,powered=false]"));
		r.put(p(1, 1, 0), BlockState.parse("minecraft:redstone_wire[power=0]"));
		r.put(p(2, 1, 0), BlockState.parse("minecraft:redstone_wire[power=0]"));
		r.put(p(3, 1, 0), BlockState.parse("minecraft:chest[facing=north,type=single,waterlogged=false]"));
		TickWorld w = TickWorld.of(r, 42);
		w.insert(p(3, 1, 0), "minecraft:sugar_cane", 12);
		same(12, w.container(p(3, 1, 0)).get("minecraft:sugar_cane"));
		w.use(p(0, 1, 0));
		same(15, w.power(p(1, 1, 0)));
		same(14, w.power(p(2, 1, 0)));
	}
}
