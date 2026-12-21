package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

import java.util.HashMap;
import java.util.Map;

public final class FarmTest {
	public static void main(String[] a) {
		run("sugarCaneObserverFarmHarvestsIntoChest", FarmTest::sugarCaneObserverFarmHarvestsIntoChest);
		run("hopperChainThroughput", FarmTest::hopperChainThroughput);
		run("poweredHopperIsLocked", FarmTest::poweredHopperIsLocked);
		run("kelpMeanGrowthInterval", FarmTest::kelpMeanGrowthInterval);
		run("sugarCaneMeanGrowthPerBlock", FarmTest::sugarCaneMeanGrowthPerBlock);
		run("sugarCaneStopsAtThree", FarmTest::sugarCaneStopsAtThree);
		run("cropsAndStemsGrow", FarmTest::cropsAndStemsGrow);
		run("bambooGrowsAndBreaks", FarmTest::bambooGrowsAndBreaks);
		blueprint.mod.core.Check.done(FarmTest.class);
	}

	/**
	 * (e) Sugar cane observer farm (crosscheck sugar_cane_observer_piston; mechanics sugar_cane_growth, observer,
	 * piston_push, hopper). Cane on mud next to water; an observer watches the 2nd cane block; dust carries its pulse to
	 * a piston at height 2 facing the cane; the drop falls onto the mud and a hopper below it moves it into a chest.
	 * (The piston head enters the watched cell, so in Java this also runs as an observer-piston clock after the first
	 * harvest; the test only checks the first harvest chain.)
	 */
	static void sugarCaneObserverFarmHarvestsIntoChest() {
		TickWorld w = new TickWorld(11);
		// soil, water, collection
		put(w, 0, 0, 0, "minecraft:mud");
		put(w, 0, -1, 0, "minecraft:hopper[enabled=true,facing=down]");
		put(w, 0, -2, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		put(w, -1, 0, 0, "minecraft:water[level=0]");
		put(w, -2, 0, 0, "minecraft:stone");
		put(w, -1, 0, 1, "minecraft:stone");
		put(w, -1, 0, -1, "minecraft:stone");
		put(w, -1, -1, 0, "minecraft:stone");
		put(w, 1, 0, 0, "minecraft:stone");
		put(w, 0, 0, 1, "minecraft:stone");
		put(w, 0, 0, -1, "minecraft:stone");
		// glass walls around the cane column so the drop falls back onto the mud
		put(w, -1, 1, 0, "minecraft:glass");
		put(w, 1, 1, 0, "minecraft:glass");
		put(w, 0, 1, 1, "minecraft:glass");
		put(w, 0, 1, -1, "minecraft:glass");
		put(w, -1, 2, 0, "minecraft:glass");
		put(w, 0, 2, 1, "minecraft:glass");
		put(w, 0, 3, 0, "minecraft:glass");
		put(w, 0, 1, 0, "minecraft:sugar_cane[age=0]");
		// observer watching the 2nd block space, piston at height 2 facing the cane, dust between them
		put(w, 1, 2, 0, "minecraft:observer[facing=west,powered=false]");
		put(w, 0, 2, -1, "minecraft:piston[extended=false,facing=south]");
		put(w, 2, 1, 0, "minecraft:stone");
		put(w, 2, 1, -1, "minecraft:stone");
		put(w, 1, 1, -1, "minecraft:stone");
		put(w, 2, 2, 0, "minecraft:redstone_wire[power=0]");
		put(w, 2, 2, -1, "minecraft:redstone_wire[power=0]");
		put(w, 1, 2, -1, "minecraft:redstone_wire[power=0]");

		w.setRandomTickSpeed(300);
		Pos chest = p(0, -2, 0);
		long t = w.stepUntil(() -> w.container(chest).getOrDefault("minecraft:sugar_cane", 0) > 0, 20000);
		yes(t > 0, "cane reached the chest");

		int grown = firstIndex(w, SimEvent.Type.BLOCK_GROWN, e -> e.pos().equals(p(0, 2, 0)));
		int pulse = firstIndex(w, SimEvent.Type.OBSERVER_PULSE, e -> e.pos().equals(p(1, 2, 0)));
		int extend = firstIndex(w, SimEvent.Type.PISTON_EXTEND, e -> e.pos().equals(p(0, 2, -1)));
		int broken = firstIndex(w, SimEvent.Type.BLOCK_BROKEN, e -> e.pos().equals(p(0, 2, 0)) && e.detail().contains("sugar_cane"));
		int dropped = firstIndex(w, SimEvent.Type.ITEM_DROPPED, e -> e.detail().contains("sugar_cane"));
		int collected = firstIndex(w, SimEvent.Type.ITEM_COLLECTED, e -> e.pos().equals(p(0, -1, 0)));
		int stored = firstIndex(w, SimEvent.Type.ITEM_TRANSFERRED, e -> e.pos().equals(chest));
		int[] order = {grown, pulse, extend, broken, dropped, collected, stored};
		String[] names = {"grown", "pulse", "extend", "broken", "dropped", "collected", "stored"};
		for (int i = 0; i < order.length; i++) yes(order[i] >= 0, names[i] + " missing: " + w.events());
		for (int i = 1; i < order.length; i++) yes(order[i - 1] < order[i], names[i - 1] + " before " + names[i]);
		same("sugar_cane", name(w, 0, 1, 0), "the bottom block stays");
		// piston fires 2 gt after growth (observer delay) in the same block-event phase as the pulse
		same(w.events().get(grown).tick() + 2, w.events().get(pulse).tick());
		same(w.events().get(pulse).tick(), w.events().get(extend).tick());
	}

	/** (j) mechanic hopper: a hopper chain moves 2.5 items/s (one item per 8 gt). */
	static void hopperChainThroughput() {
		TickWorld w = new TickWorld(1);
		w.set(0, 3, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		w.insert(p(0, 3, 0), "minecraft:cobblestone", 27 * 64);
		w.set(0, 2, 0, "minecraft:hopper[enabled=true,facing=east]");
		w.set(1, 2, 0, "minecraft:hopper[enabled=true,facing=east]");
		w.set(2, 2, 0, "minecraft:hopper[enabled=true,facing=down]");
		w.set(2, 1, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		w.step(100);
		int a = w.container(p(2, 1, 0)).getOrDefault("minecraft:cobblestone", 0);
		w.step(400);
		int b = w.container(p(2, 1, 0)).getOrDefault("minecraft:cobblestone", 0);
		double perSecond = (b - a) / (400 / 20.0);
		same(2.5, perSecond, 0.1, "items per second");
	}

	static void poweredHopperIsLocked() {
		TickWorld w = new TickWorld(1);
		w.set(0, 2, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		w.insert(p(0, 2, 0), "minecraft:cobblestone", 64);
		w.set(0, 1, 0, "minecraft:hopper[enabled=true,facing=down]");
		w.set(0, 0, 0, "minecraft:chest[facing=north,type=single,waterlogged=false]");
		w.set(1, 1, 0, "minecraft:redstone_block");
		w.step(100);
		same("false", w.get(p(0, 1, 0)).get("enabled"));
		yes(w.container(p(0, 0, 0)).isEmpty());
		w.set(1, 1, 0, "minecraft:air");
		w.step(100);
		no(w.container(p(0, 0, 0)).isEmpty());
	}

	/** (l) mechanic kelp_growth: mean interval between growths is 4096 / (randomTickSpeed * 0.14) gt (9752 gt at 3). */
	static void kelpMeanGrowthInterval() {
		int speed = 300, ticks = 1200;
		long growths = 0, kelps = 0;
		for (long seed = 1; seed <= 3; seed++) {
			TickWorld w = new TickWorld(seed);
			fill(w, 0, 0, 0, 15, 0, 15, "minecraft:stone");
			fill(w, -1, 0, -1, 16, 31, -1, "minecraft:glass");
			fill(w, -1, 0, 16, 16, 31, 16, "minecraft:glass");
			fill(w, -1, 0, 0, -1, 31, 15, "minecraft:glass");
			fill(w, 16, 0, 0, 16, 31, 15, "minecraft:glass");
			fill(w, 0, 2, 0, 15, 30, 15, "minecraft:water[level=0]");
			fill(w, 0, 1, 0, 15, 1, 15, "minecraft:kelp[age=0]");
			w.setRandomTickSpeed(speed);
			w.step(ticks);
			growths += w.events(SimEvent.Type.BLOCK_GROWN).size();
			kelps += 256;
		}
		double measured = (double) kelps * ticks / growths;
		double expected = 4096.0 / (speed * 0.14);
		same(expected, measured, expected * 0.10, "mean gt per growth at speed " + speed);
		double atDefault = measured * speed / 3.0;
		same(4096 / (3 * 0.14), atDefault, 4096 / (3 * 0.14) * 0.10, "scaled to randomTickSpeed 3");
	}

	/** (m) mechanic sugar_cane_growth: a new block every 16 random ticks, 16*4096/3 gt on average at speed 3. */
	static void sugarCaneMeanGrowthPerBlock() {
		int speed = 300;
		double sum = 0;
		int n = 0;
		for (long seed = 1; seed <= 3; seed++) {
			TickWorld w = new TickWorld(seed);
			fill(w, -1, -1, -1, 16, -1, 16, "minecraft:stone");
			fill(w, -1, 0, -1, 16, 0, -1, "minecraft:stone");
			fill(w, -1, 0, 16, 16, 0, 16, "minecraft:stone");
			fill(w, -1, 0, 0, -1, 0, 15, "minecraft:stone");
			fill(w, 16, 0, 0, 16, 0, 15, "minecraft:stone");
			for (int x = 0; x < 16; x++) fill(w, x, 0, 0, x, 0, 15, x % 2 == 0 ? "minecraft:water[level=0]" : "minecraft:sand");
			for (int x = 1; x < 16; x += 2) fill(w, x, 1, 0, x, 1, 15, "minecraft:sugar_cane[age=0]");
			w.setRandomTickSpeed(speed);
			Map<Pos, Long> first = new HashMap<>();
			for (int t = 0; t < 4000 && first.size() < 128; t++) {
				int before = w.events().size();
				w.step(1);
				for (int i = before; i < w.events().size(); i++) {
					SimEvent e = w.events().get(i);
					if (e.type() == SimEvent.Type.BLOCK_GROWN && e.pos().y() == 2) first.putIfAbsent(e.pos(), e.tick());
				}
			}
			same(128, first.size(), "every plant grew once");
			for (long tick : first.values()) { sum += tick; n++; }
		}
		double measured = sum / n;
		double expected = 16 * 4096.0 / speed;
		same(expected, measured, expected * 0.10, "mean gt per new cane block at speed " + speed);
		same(16 * 4096 / 3.0, measured * speed / 3.0, 16 * 4096 / 3.0 * 0.10, "scaled to randomTickSpeed 3");
	}

	/** Mechanic sugar_cane_growth: max height 3. */
	static void sugarCaneStopsAtThree() {
		TickWorld w = new TickWorld(5);
		put(w, 0, -1, 0, "minecraft:stone"); // sand needs support: the cane's shape updates would make it fall
		put(w, 1, -1, 0, "minecraft:stone");
		put(w, 0, 0, 0, "minecraft:sand");
		put(w, 1, 0, 0, "minecraft:water[level=0]");
		put(w, 0, 1, 0, "minecraft:sugar_cane[age=0]");
		w.setRandomTickSpeed(4096);
		w.step(400);
		same("sugar_cane", name(w, 0, 3, 0));
		yes(w.get(p(0, 4, 0)).isAir());
	}

	/** Mechanic crop_growth: wheat on hydrated farmland reaches age 7; stems grow a fruit on dirt. */
	static void cropsAndStemsGrow() {
		TickWorld w = new TickWorld(9);
		fill(w, -2, 0, -2, 2, 0, 2, "minecraft:dirt");
		put(w, 0, 0, 0, "minecraft:farmland[moisture=7]");
		put(w, 0, 1, 0, "minecraft:wheat[age=0]");
		put(w, 0, 0, 2, "minecraft:farmland[moisture=7]");
		put(w, 0, 1, 2, "minecraft:melon_stem[age=0]");
		w.setRandomTickSpeed(4096);
		w.step(600);
		same("7", w.get(p(0, 1, 0)).get("age"));
		same("attached_melon_stem", name(w, 0, 1, 2));
		yes(w.events(SimEvent.Type.BLOCK_GROWN).stream().anyMatch(e -> e.detail().startsWith("melon")));
	}

	/** Mechanic bamboo_growth: 1/3 chance per random tick; breaking the bottom breaks the stalk. */
	static void bambooGrowsAndBreaks() {
		TickWorld w = new TickWorld(4);
		put(w, 0, 0, 0, "minecraft:dirt");
		put(w, 0, 1, 0, "minecraft:bamboo[age=0,leaves=none,stage=0]");
		w.setRandomTickSpeed(4096);
		w.step(200);
		int h = 0;
		while (S.is(w.get(p(0, 1 + h, 0)), "bamboo")) h++;
		yes(h >= 12 && h <= 16, "height " + h);
		w.set(0, 0, 0, "minecraft:air");
		w.step(h + 2);
		yes(w.get(p(0, 1, 0)).isAir() && w.get(p(0, h, 0)).isAir());
		same(h, w.items().stream().mapToInt(i -> i.count).sum());
	}
}
