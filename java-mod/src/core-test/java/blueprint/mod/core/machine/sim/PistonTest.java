package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class PistonTest {
	public static void main(String[] a) {
		run("pushesTwelveButNotThirteen", PistonTest::pushesTwelveButNotThirteen);
		run("immovableBlocksStopThePiston", PistonTest::immovableBlocksStopThePiston);
		run("quasiConnectivityExtendsAfterAnUpdate", PistonTest::quasiConnectivityExtendsAfterAnUpdate);
		run("stickyPistonPullsBackAndNormalPistonDoesNot", PistonTest::stickyPistonPullsBackAndNormalPistonDoesNot);
		run("stickyPistonSpitsOnOneTickPulse", PistonTest::stickyPistonSpitsOnOneTickPulse);
		run("pushedSugarCaneBreaksAndDrops", PistonTest::pushedSugarCaneBreaksAndDrops);
		run("slimeStickinessRules", PistonTest::slimeStickinessRules);
		run("flyingMachineTravelsAndStopsAtObsidian", PistonTest::flyingMachineTravelsAndStopsAtObsidian);
		run("pushedBlockArrivesTwoTicksAfterTheEvent", PistonTest::pushedBlockArrivesTwoTicksAfterTheEvent);
		run("dropperMovesOneItemAfterFourTicks", PistonTest::dropperMovesOneItemAfterFourTicks);
		blueprint.mod.core.Check.done(PistonTest.class);
	}

	private static TickWorld pistonWithLine(int stones, String piston) {
		TickWorld w = new TickWorld(3);
		put(w, 0, 1, 0, "minecraft:" + piston + "[extended=false,facing=east]");
		for (int x = 1; x <= stones; x++) put(w, x, 1, 0, "minecraft:stone");
		return w;
	}

	/** (c) mechanic piston_push: push_limit 12 - twelve blocks move, thirteen do not. */
	static void pushesTwelveButNotThirteen() {
		TickWorld w = pistonWithLine(12, "piston");
		w.set(0, 2, 0, "minecraft:redstone_block");
		w.step(4);
		same("true", w.get(p(0, 1, 0)).get("extended"));
		same("piston_head", name(w, 1, 1, 0));
		for (int x = 2; x <= 13; x++) same("stone", name(w, x, 1, 0), "x=" + x);
		same(1, w.events(SimEvent.Type.PISTON_EXTEND).size());

		TickWorld w13 = pistonWithLine(13, "piston");
		w13.set(0, 2, 0, "minecraft:redstone_block");
		w13.step(4);
		same("false", w13.get(p(0, 1, 0)).get("extended"));
		same("stone", name(w13, 1, 1, 0));
		yes(w13.events(SimEvent.Type.PISTON_EXTEND).isEmpty());
	}

	/** Immovable blocks stop the piston (obsidian; a chest because it has a block entity). */
	static void immovableBlocksStopThePiston() {
		for (String blocker : new String[]{"minecraft:obsidian", "minecraft:chest[facing=north,type=single,waterlogged=false]"}) {
			TickWorld w = pistonWithLine(2, "piston");
			put(w, 3, 1, 0, blocker);
			w.set(0, 2, 0, "minecraft:redstone_block");
			w.step(4);
			same("false", w.get(p(0, 1, 0)).get("extended"), blocker);
		}
	}

	/** (d) mechanic quasi_connectivity: power to the space above a piston extends it once it gets a block update. */
	static void quasiConnectivityExtendsAfterAnUpdate() {
		TickWorld w = pistonWithLine(1, "piston");
		w.set(0, 3, 0, "minecraft:redstone_block"); // powers the air at (0,2,0), not the piston
		w.step(4);
		same("false", w.get(p(0, 1, 0)).get("extended"), "no update reached the piston yet");
		no(w.hasNeighborSignal(p(0, 1, 0)), "the piston itself gets no power");
		w.set(0, 1, 1, "minecraft:stone"); // block update next to the piston
		w.step(4);
		same("true", w.get(p(0, 1, 0)).get("extended"));
		same("stone", name(w, 2, 1, 0));
	}

	static void stickyPistonPullsBackAndNormalPistonDoesNot() {
		for (String type : new String[]{"sticky_piston", "piston"}) {
			TickWorld w = pistonWithLine(1, type);
			w.set(0, 2, 0, "minecraft:redstone_block");
			w.step(4);
			w.set(0, 2, 0, "minecraft:air");
			w.step(4);
			same("false", w.get(p(0, 1, 0)).get("extended"), type);
			if (type.equals("sticky_piston")) { same("stone", name(w, 1, 1, 0)); same("air", name(w, 2, 1, 0)); }
			else { same("air", name(w, 1, 1, 0)); same("stone", name(w, 2, 1, 0)); }
		}
	}

	/** Mechanic piston_pull: a pulse shorter than the extension makes a sticky piston leave ("spit") its block. */
	static void stickyPistonSpitsOnOneTickPulse() {
		TickWorld w = pistonWithLine(1, "sticky_piston");
		// a 1 gt pulse: place a redstone block and remove it one tick later
		w.set(0, 2, 0, "minecraft:redstone_block");
		w.step(1);
		w.set(0, 2, 0, "minecraft:air");
		w.step(6);
		same("false", w.get(p(0, 1, 0)).get("extended"));
		same("stone", name(w, 2, 1, 0), "block stays at the pushed position");
		same("air", name(w, 1, 1, 0));
	}

	/** Mechanic piston_push: plants are broken and dropped instead of moved. */
	static void pushedSugarCaneBreaksAndDrops() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 1, 0, "minecraft:piston[extended=false,facing=east]");
		put(w, 1, 0, 0, "minecraft:sand");
		put(w, 1, 1, 0, "minecraft:sugar_cane[age=0]");
		put(w, 2, 0, 0, "minecraft:water[level=0]");
		w.set(0, 2, 0, "minecraft:redstone_block");
		w.step(3);
		same(1, w.events(SimEvent.Type.BLOCK_BROKEN).size());
		same(1, w.items().size());
		same("minecraft:sugar_cane", w.items().get(0).item);
	}

	/** Mechanic slime_honey_sticky: slime drags its neighbours, but not honey and not glazed terracotta when pulled. */
	static void slimeStickinessRules() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 1, 0, "minecraft:sticky_piston[extended=false,facing=east]");
		put(w, 1, 1, 0, "minecraft:slime_block");
		put(w, 1, 2, 0, "minecraft:stone");	   // stuck, moves
		put(w, 1, 1, 1, "minecraft:honey_block"); // slime-honey don't stick
		put(w, 1, 0, 0, "minecraft:purple_glazed_terracotta"); // pushed sideways? no: glazed terracotta isn't dragged
		w.set(-1, 1, 0, "minecraft:redstone_block");
		w.step(4);
		same("slime_block", name(w, 2, 1, 0));
		same("stone", name(w, 2, 2, 0));
		same("honey_block", name(w, 1, 1, 1));
		same("purple_glazed_terracotta", name(w, 1, 0, 0));
	}

	/**
	 * (f) Two-way flying machine (one push piston and one sticky pull piston, each fired by an observer that pulses when
	 * its half is moved; mechanics flying_machine, observer, piston_push, piston_pull, slime_honey_sticky). It travels
	 * east one block per cycle and stops when obsidian blocks the push.
	 */
	static void flyingMachineTravelsAndStopsAtObsidian() {
		TickWorld w = new TickWorld(7);
		int y = 10;
		// back half: slime, slime, push piston, observer powering the push piston
		put(w, 0, y, 0, "minecraft:slime_block");
		put(w, 1, y, 0, "minecraft:slime_block");
		put(w, 1, y + 1, 0, "minecraft:piston[extended=false,facing=east]");
		put(w, 0, y + 1, 0, "minecraft:observer[facing=west,powered=false]");
		// front half: sticky piston facing back, slime, slime, observer powering the sticky piston
		put(w, 2, y, 0, "minecraft:sticky_piston[extended=false,facing=west]");
		put(w, 2, y + 1, 0, "minecraft:slime_block");
		put(w, 3, y + 1, 0, "minecraft:slime_block");
		put(w, 3, y, 0, "minecraft:observer[facing=east,powered=false]");
		put(w, 8, y + 1, 0, "minecraft:obsidian");
		w.set(-1, y + 1, 0, "minecraft:stone"); // start: the back observer sees this block appear

		w.step(400);
		// both halves moved 4 blocks east, then the push into obsidian failed
		same("observer", name(w, 4, y + 1, 0));
		same("piston", name(w, 5, y + 1, 0));
		same("slime_block", name(w, 4, y, 0));
		same("slime_block", name(w, 5, y, 0));
		same("sticky_piston", name(w, 6, y, 0));
		same("slime_block", name(w, 6, y + 1, 0));
		same("slime_block", name(w, 7, y + 1, 0));
		same("observer", name(w, 7, y, 0));
		same("obsidian", name(w, 8, y + 1, 0));
		same("air", name(w, 0, y, 0));
		int extends1 = w.events(SimEvent.Type.PISTON_EXTEND).size();
		yes(extends1 >= 8, "4 pushes and 4 pulls, got " + extends1);
		w.step(200);
		same(extends1, w.events(SimEvent.Type.PISTON_EXTEND).size(), "machine stopped");
	}

	/** Mechanic piston_push: a pushed block is a moving block for 2 gt (extend_gt 2) and then arrives. */
	static void pushedBlockArrivesTwoTicksAfterTheEvent() {
		TickWorld w = pistonWithLine(1, "piston");
		w.set(0, 2, 0, "minecraft:redstone_block");
		w.step(1);
		long t = w.events(SimEvent.Type.PISTON_EXTEND).get(0).tick();
		same("moving_piston", name(w, 2, 1, 0));
		w.stepUntil(() -> S.is(w.get(p(2, 1, 0)), "stone"), 10);
		same(t + 2, w.gameTime());
	}

	/** Mechanic dropper: 4 gt after a rising edge it moves one item into the container it faces. */
	static void dropperMovesOneItemAfterFourTicks() {
		TickWorld w = new TickWorld(2);
		w.set(0, 1, 0, "minecraft:dropper[facing=east,triggered=false]");
		w.set(1, 1, 0, "minecraft:barrel[facing=up,open=false]");
		w.insert(p(0, 1, 0), "minecraft:bone_meal", 5);
		w.set(-1, 1, 0, "minecraft:redstone_block");
		same(4, w.stepUntil(() -> !w.container(p(1, 1, 0)).isEmpty(), 20));
		same(1, w.container(p(1, 1, 0)).get("minecraft:bone_meal"));
		same(4, w.container(p(0, 1, 0)).get("minecraft:bone_meal"));
	}
}
