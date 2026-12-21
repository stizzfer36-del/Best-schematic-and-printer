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
		copied(); hidden(); small(); done(SimRunTest.class);
	}
	/** The copy of a machine that was running: nothing in it may stay stuck. */
	private static void copied() {
		// two observers face to face never rest; copied while one of them is on
		Grid g = new Grid().put(0, 0, 0, "minecraft:observer[facing=east,powered=true]").put(1, 0, 0, "minecraft:observer[facing=west,powered=false]"); Report r = SimRun.run(g, Want.of(600, 5), null); near(100, r.moves().get(new Pos(0, 0, 0)), 3, "once in 6 ticks");
		// a comparator that was on gives the same as before, so the piston behind the dust does not twitch
		g = new Grid().put(0, 0, 0, "minecraft:stone").put(1, 0, 0, "minecraft:stone").put(2, 0, 0, "minecraft:stone").put(-1, 0, 0, "minecraft:stone").put(-1, 1, 0, "minecraft:barrel[facing=up,open=false]").put(0, 1, 0, "minecraft:comparator[facing=west,mode=compare,powered=true]").put(1, 1, 0, "minecraft:redstone_wire[east=side,north=none,power=1,south=none,west=side]").put(2, 1, 0, "minecraft:piston[extended=true,facing=up]").put(2, 2, 0, "minecraft:piston_head[facing=up,short=false,type=normal]");
		g.contents.put(new Pos(-1, 1, 0), List.of(new Grid.Stack(0, "minecraft:dirt", 1))); r = SimRun.run(g, Want.of(400, 5), null); that(r.judged(), r.why()); same(0, r.moves().get(new Pos(2, 1, 0)), "stays as it was");
		// half a piston
		g = new Grid().put(0, 0, 0, "minecraft:piston[extended=true,facing=up]").put(5, 0, 0, "minecraft:piston_head[facing=up,short=false,type=normal]"); TickWorld w = SimRun.world(g, Want.of(1, 1), new ArrayList<>()); same("false", w.get(0, 0, 0).get("extended"), "a base without its head"); that(w.get(5, 0, 0).isAir(), "a head without its base");
		g.put(1, 0, 0, "minecraft:moving_piston[facing=up,type=normal]"); that(SimRun.run(g, Want.of(400, 5), null).why().startsWith("a piston was moving at 1 0 0"), "copied in the middle of a move");
		// a dropper on a clock of 4 ticks loses no pulse
		w = new TickWorld(1); w.setSilently(new Pos(0, 0, 0), BlockState.parse("minecraft:dropper[facing=up,triggered=false]")); w.fill(new Pos(0, 0, 0), 0, "minecraft:dirt", 64); for (int i = 0; i < 20; i++) { w.set(1, 0, 0, "minecraft:redstone_block"); w.step(2); w.set(1, 0, 0, "minecraft:air"); w.step(2); } w.step(4); same(44, w.containerAt(new Pos(0, 0, 0)).total(), "20 pulses, 20 items");
		w = new TickWorld(1); String fast = "minecraft:observer[facing=west,powered=false]"; for (int x = 0; x < 3; x++) w.setSilently(new Pos(x, -1, 0), BlockState.parse("minecraft:stone")); w.setSilently(new Pos(0, 0, 0), BlockState.parse("minecraft:dropper[facing=down,triggered=false]")); w.setSilently(new Pos(1, 0, 0), BlockState.parse("minecraft:repeater[delay=1,facing=east,locked=false,powered=false]")); w.fill(new Pos(0, 0, 0), 0, "minecraft:dirt", 64);
		w.setSilently(new Pos(0, -1, 0), BlockState.AIR); for (int i = 0; i < 20; i++) { w.set(2, 0, 0, "minecraft:redstone_block"); w.step(2); w.set(2, 0, 0, "minecraft:air"); w.step(2); } w.step(12); same(44, w.containerAt(new Pos(0, 0, 0)).total(), "also when the repeater switches in the same tick as the dropper throws");
	}
	/** What nobody can see from outside is not taken for empty. */
	private static void hidden() {
		Grid g = new Grid().put(0, 0, 0, "minecraft:dispenser[facing=up,triggered=false]"); that(SimRun.run(g, Want.of(400, 5), null).why().contains("dispenser at 0 0 0"), "a closed dispenser"); g.contents.put(new Pos(0, 0, 0), List.of()); that(SimRun.run(g, Want.of(400, 5), null).judged(), "looked into: empty");
		g.put(3, 0, 0, "minecraft:hopper[enabled=true,facing=down]").put(4, 0, 0, "minecraft:comparator[facing=west,mode=compare,powered=false]").put(4, -1, 0, "minecraft:stone"); that(SimRun.run(g, Want.of(400, 5), null).why().contains("hopper at 3 0 0"), "a filter"); g.contents.put(new Pos(3, 0, 0), List.of()); that(SimRun.run(g, Want.of(400, 5), null).judged(), "looked into");
		g.lives("minecraft:zombie"); that(SimRun.run(g, Want.of(400, 5), null).judged(), "a zombie walks by"); g.lives("minecraft:chicken"); that(SimRun.run(g, Want.of(400, 5), null).why().contains("chicken"), "chickens"); same("the mob of the spawner at 0 0 0 is not known", SimRun.hidden(new Grid().put(0, 0, 0, "minecraft:spawner")), "a spawner");
		// how much each chest gets, and how long nothing comes
		g = new Grid(); for (int x : new int[]{0, 5}) { g.put(x, 1, 0, "minecraft:hopper[enabled=true,facing=down]").put(x, 0, 0, "minecraft:barrel[facing=up,open=false]"); g.contents.put(new Pos(x, 1, 0), List.of(new Grid.Stack(0, "minecraft:dirt", x == 0 ? 64 : 16))); }
		Report r = SimRun.run(g, Want.of(1000, 5), null); near(r.all(), r.into(List.of(new Pos(0, 0, 0), new Pos(5, 0, 0))), 1e-6, "all of them"); that(r.into(List.of(new Pos(0, 0, 0))) > r.into(List.of(new Pos(5, 0, 0))), "one of them"); that(r.quiet() > 400 && r.quiet() < 560, "quiet since the last item: " + r.quiet()); same(0, r.mobs(), "nobody came");
	}
	private static void put(TickWorld w, int x, int y, int z, String state) { w.setSilently(new Pos(x, y, z), BlockState.parse("minecraft:" + state)); }
	private static void small() {
		// kelp grows into a current too and makes a source of it
		TickWorld w = new TickWorld(3); put(w, 0, 0, 0, "sand"); put(w, 0, 1, 0, "kelp[age=0]"); put(w, 0, 2, 0, "water[level=3]"); BlockState kelp = w.get(0, 1, 0); for (int i = 0; i < 200; i++) w.behavior(kelp).onRandomTick(w, new Pos(0, 1, 0), kelp); same("kelp", w.get(0, 2, 0).shortName(), "grew into flowing water");
		// a hopper that a dropper fills while it is empty waits before it passes the item on
		w = new TickWorld(1); put(w, 0, 2, 0, "dropper[facing=down,triggered=false]"); put(w, 0, 1, 0, "hopper[enabled=true,facing=down]"); put(w, 0, 0, 0, "barrel[facing=up,open=false]"); w.step(3); w.fill(new Pos(0, 2, 0), 0, "minecraft:dirt", 1); w.set(1, 2, 0, "minecraft:redstone_block"); w.step(4); Pos barrel = new Pos(0, 0, 0); same(0, w.containerAt(barrel).total(), "not at once"); TickWorld v = w; long t = w.stepUntil(() -> v.containerAt(barrel).total() == 1, 40); that(t >= 5 && t <= 8, "after its 8 ticks, was " + t);
		// a hopper cart empties a furnace over the track, and takes from both halves of a double chest
		w = new TickWorld(1); for (int x = 0; x < 2; x++) { put(w, x, 0, 0, "stone"); put(w, x, 1, 0, "rail[shape=east_west,waterlogged=false]"); } put(w, 0, 2, 0, "furnace[facing=north,lit=false]"); w.fill(new Pos(0, 2, 0), 2, "minecraft:glass", 3); HopperMinecart c = (HopperMinecart) CartModule.spawn(w, "hopper_minecart", .5, 1.0625, .5); w.step(10); same(3, c.inventory.total(), "out of the furnace");
		w = new TickWorld(1); put(w, 0, 0, 0, "stone"); put(w, 0, 1, 0, "rail[shape=east_west,waterlogged=false]"); put(w, 0, 2, 0, "chest[facing=north,type=left,waterlogged=false]"); put(w, 1, 2, 0, "chest[facing=north,type=right,waterlogged=false]"); that(w.otherHalf(new Pos(0, 2, 0)) != null, "one chest"); w.fill(new Pos(1, 2, 0), 0, "minecraft:dirt", 2); c = (HopperMinecart) CartModule.spawn(w, "hopper_minecart", .5, 1.0625, .5); w.step(10); same(2, c.inventory.total(), "out of the other half");
		// a ripe crop gives two to five
		int n = 0; w = new TickWorld(1); for (int i = 0; i < 400; i++) { put(w, 0, 0, 0, "carrots[age=7]"); w.destroyBlock(new Pos(0, 0, 0), true); int k = w.items().getLast().count; that(k >= 2 && k <= 5, "carrots " + k); n += k; } near(3.71, n / 400.0, .15, "carrots a harvest");
	}
}
