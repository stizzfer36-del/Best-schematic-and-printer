package blueprint.mod.core.machine;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.machine.SimRun.*;
import blueprint.mod.core.machine.sim.*;
import java.util.*;

/** Whole small farms, from the copied blocks to items in the chest, and against the growth model. */
public final class SimRunTest {
	/** Sugar cane with an observer over the second block that breaks it with a piston; the floor behind is a hopper line into a chest. */
	static Grid cane(int wide) {
		Grid g = new Grid();
		for (int x = 0; x < wide; x++) {
			g.put(x, 0, 0, "minecraft:sand").put(x, 0, -1, "minecraft:water[level=0]").put(x, -1, 0, "minecraft:stone").put(x, -1, -1, "minecraft:stone").put(x, 0, -2, "minecraft:stone").put(x, 1, 0, "minecraft:sugar_cane[age=0]");
			g.put(x, 2, 1, "minecraft:piston[extended=false,facing=north]").put(x, 3, 1, "minecraft:observer[facing=north,powered=false]").put(x, 1, 1, "minecraft:stone").put(x, 3, 2, "minecraft:redstone_wire[east=side,north=side,power=0,south=side,west=side]").put(x, 2, 2, "minecraft:stone");
			g.put(x, 1, -1, "minecraft:stone_slab[type=bottom,waterlogged=false]");
		}
		g.put(-1, 0, -1, "minecraft:stone").put(wide, 0, -1, "minecraft:stone"); return g;
	}
	public static void main(String[] a) {
		// a plain line: what lies in the first hopper reaches the chest
		Grid g = new Grid().put(0, 1, 0, "minecraft:hopper[enabled=true,facing=east]").put(1, 1, 0, "minecraft:hopper[enabled=true,facing=east]").put(2, 1, 0, "minecraft:barrel[facing=up,open=false]"); g.contents.put(new Pos(0, 1, 0), List.of(new Grid.Stack(0, "minecraft:cobblestone", 20)));
		Report r = SimRun.run(g, Want.of(400, 5), null); same(20, r.got().get("minecraft:cobblestone"), "all of it arrives"); that(r.judged() && r.ended().equals("ran") && r.ticks() == 400, r.ended() + " " + r.why());
		same("stopped", SimRun.run(g, Want.of(400, 5), () -> true).ended(), "can be stopped"); that(!SimRun.run(g, Want.of(400, 5), () -> true).judged(), "and then says nothing"); same("time", SimRun.run(cane(16), Want.of(Integer.MAX_VALUE, .2), null).ended(), "keeps its time limit");
		// parts that nobody can play or see
		g.put(5, 1, 0, "minecraft:thing_from_a_mod"); g.fact("minecraft:thing_from_a_mod", true, 0, 1, true); that(!SimRun.run(g, Want.of(400, 5), null).judged(), "an unknown machine: not judged"); Grid h = new Grid().put(0, 0, 0, "minecraft:plain_from_a_mod"); h.fact("minecraft:plain_from_a_mod", true, 0, 1, false); same(List.of(), h.blind(), "a plain block is none"); that(h.unknown().containsKey("plain_from_a_mod"), "but it is told"); h.unseen.add(new Pos(1, 0, 0)); that(!SimRun.run(h, Want.of(400, 5), null).judged(), "not loaded: not judged");
		// growth against the model: how often the pistons fire
		int wide = 24; r = SimRun.run(cane(wide), Want.of(72000, 20), null); double want = Yield.perHour(cane(wide)).get("sugar_cane"), pushes = 0; for (var e : r.moves().entrySet()) if (e.getKey().y() == 2) pushes += e.getValue(); near(wide * Yield.TICKS / 16, want, 1e-9, "one cane in 16 random ticks"); that(r.judged() && r.ended().equals("ran"), r.ended() + " " + r.why()); that(pushes > want * .6 && pushes < want * 1.5, "simulated " + pushes + " harvests an hour, the model says " + want);
		same(true, SimRun.part(BlockState.parse("minecraft:piston")), "part"); same(true, SimRun.on(BlockState.parse("minecraft:observer[powered=true]")), "on");
		// model alone
		Grid f = new Grid(); for (int x = -1; x < 2; x++) for (int z = -1; z < 2; z++) f.put(x, 0, z, "minecraft:farmland[moisture=7]"); f.put(0, 1, 0, "minecraft:wheat[age=0]"); near(1 / 3.0, Yield.chance(f, new Pos(0, 1, 0), "wheat"), 1e-9, "best place, 25 / 10"); near(Yield.TICKS / 21, Yield.perHour(f).get("wheat"), 1e-9, "wheat"); near(52.73, Yield.TICKS, .01, "random ticks an hour");
		done(SimRunTest.class);
	}
}
