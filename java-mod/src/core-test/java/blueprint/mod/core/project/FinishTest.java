package blueprint.mod.core.project;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.project.Finish.*;
import blueprint.mod.core.project.Work.State;
import java.util.*;

public final class FinishTest {
	/** Ground up to y 63, air above, and what is put in. */
	static final class Land implements Ground {
		final Map<Cell, What> put = new HashMap<>();
		final Set<Cell> dark = new HashSet<>();
		public What at(int x, int y, int z) { return put.getOrDefault(new Cell(x, y, z), y < 64 ? What.FLOOR : What.FREE); }
		public boolean dark(int x, int y, int z) { return dark.contains(new Cell(x, y, z)); }
		Land set(int x, int y, int z, What w) {
			put.put(new Cell(x, y, z), w);
			return this;
		}
		Land fill(int x0, int y0, int z0, int x1, int y1, int z1, What w) {
			for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) set(x, y, z, w);
			return this;
		}
	}
	static final Cell LO = new Cell(0, 64, 0), HI = new Cell(6, 68, 6), CHEST = new Cell(3, 64, 5), OUT = new Cell(-2, 64, 3);
	/** Walls and a roof round a room, a chest in it, no door. */
	static Land house() { return new Land().fill(0, 64, 0, 6, 68, 6, What.FLOOR).fill(1, 64, 1, 5, 67, 5, What.FREE).set(3, 64, 5, What.FLOOR); }
	static Land open() { return house().set(0, 64, 3, What.DOOR).set(0, 65, 3, What.DOOR); }
	static Way walk(Land l) { return Finish.way(l, LO, HI, List.of(CHEST), OUT, () -> { }); }

	public static void main(String[] a) {
		ways();
		dangers();
		verdict();
		farms();
		jobs();
		deliver();
		done(FinishTest.class);
	}

	static void ways() {
		same(Reach.NONE, walk(house()).reach(), "no door, no way in");
		same(CHEST, walk(house()).first(), "it says what cannot be got at");
		same(Reach.BOTH, walk(open()).reach(), "in through the door");
		same(1, walk(open()).got(), "and to the chest");
		same(Reach.BOTH, Finish.way(open(), LO, HI, List.of(CHEST), null, () -> { }).reach(), "found from outside too when nobody stands there");
		same(Reach.BOTH, Finish.way(open(), LO, HI, List.of(CHEST), new Cell(3, 64, 3), () -> { }).reach(), "standing inside is not a way in, but there is one");
		same(Reach.NONE, Finish.way(house(), LO, HI, List.of(CHEST), new Cell(3, 64, 3), () -> { }).reach(), "standing inside does not count");
		Land low = house().set(0, 64, 3, What.DOOR);
		same(Reach.NONE, walk(low).reach(), "a hole of one block is no way in");
		same(1, walk(open().set(0, 64, 3, What.LOCK)).locks(), "an iron door is named");
		same(Reach.NONE, walk(open().set(0, 64, 3, What.HURTS)).reach(), "nobody walks through fire");
		// the floor lies three blocks down: in, but not out
		Land pit = open().fill(1, 61, 1, 5, 63, 5, What.FREE).set(3, 64, 5, What.FREE).set(3, 61, 5, What.FLOOR);
		List<Cell> deep = List.of(new Cell(3, 61, 5));
		same(Reach.IN, Finish.way(pit, new Cell(0, 60, 0), HI, deep, OUT, () -> { }).reach(), "a jump down is no way out");
		pit.fill(1, 61, 3, 1, 63, 3, What.CLIMB);
		same(Reach.BOTH, Finish.way(pit, new Cell(0, 60, 0), HI, deep, OUT, () -> { }).reach(), "with a ladder it is");
		Land far = house().fill(-1, 64, 0, -1, 68, 6, What.UNSEEN);
		same(Reach.UNKNOWN, walk(far).reach(), "what was not seen is not judged");
		same(Reach.UNKNOWN, Finish.way((Ground) new Land().fill(-9, 50, -9, 15, 80, 15, What.UNSEEN), LO, HI, List.of(CHEST), OUT, () -> { }).reach(), "nothing seen at all");
		same(Reach.FREE, Finish.way(new Land().fill(0, 64, 0, 6, 68, 6, What.FLOOR), LO, HI, List.of(), OUT, () -> { }).reach(), "a block of stone has nothing to get at");
		same(Reach.BOTH, Finish.way(new Land(), LO, HI, List.of(), OUT, () -> { }).reach(), "a floor is walked on");
		Way half = Finish.way(open(), LO, HI, List.of(CHEST, new Cell(6, 64, 6)), new Cell(-2, 64, 3), () -> { });
		same(2, half.got(), "a chest in the wall is used from outside");
	}

	static void dangers() {
		same(0, walk(open()).lava() + walk(open()).falls() + walk(open()).dark(), "nothing to fear");
		same(null, walk(open()).danger(), "and no place named");
		Way w = walk(open().set(1, 64, 2, What.LAVA).set(1, 64, 4, What.LAVA));
		that(w.lava() > 0 && w.danger() != null, "lava beside the only way");
		w = walk(open().set(5, 64, 1, What.LAVA));
		same(0, w.lava(), "lava in the far corner is not on the way");
		Land dark = open();
		for (int x = 1; x < 6; x++) for (int z = 1; z < 6; z++) dark.dark.add(new Cell(x, 64, z));
		that(walk(dark).dark() > 0, "a room without a light");
		dark.dark.remove(new Cell(1, 64, 3));
		dark.dark.remove(new Cell(2, 64, 3));
		dark.dark.remove(new Cell(3, 64, 3));
		same(0, walk(dark).dark(), "the lit way counts when there is one");
		// a bridge of one block over a deep hole, over water and over lava
		for (What floor : List.of(What.FLOOR, What.WATER, What.LAVA)) {
			Land l = open().fill(1, 50, 1, 5, 63, 5, What.FREE).fill(1, 49, 1, 5, 49, 5, floor).fill(1, 63, 3, 5, 63, 3, What.FLOOR).set(3, 63, 5, What.FLOOR);
			Way b = Finish.way(l, new Cell(0, 48, 0), HI, List.of(CHEST), OUT, () -> { });
			same(Reach.BOTH, b.reach(), "over the bridge");
			same(floor == What.FLOOR, b.falls() > 0, "a deep fall onto " + floor);
			same(floor == What.LAVA, b.lava() > 0, "lava below: " + floor);
		}
	}

	static final Way GOOD = new Way(Reach.BOTH, 2, 2, null, 0, 0, 0, 0, null);
	static Facts facts(int wrong, int scaffolds, int blocking, int going, Way w, Tried t, String farm) { return new Facts(wrong, Map.of(), 0, scaffolds, blocking, going, 0, w, t, farm, "", false); }

	static void verdict() {
		Report r = Finish.judge(facts(0, 0, 0, 0, GOOD, Tried.WORKS, "works, 300 per hour"));
		that(r.done() && r.todo().isEmpty(), "finished");
		that(r.text().startsWith("finished: ") && r.text().contains("300 per hour") && !r.text().contains("To know"), r.text());
		r = Finish.judge(facts(3, 2, 0, 0, GOOD, Tried.NONE, ""));
		same(EnumSet.of(Todo.REPAIR, Todo.CLEAN), r.todo(), "both are jobs");
		that(!r.done() && r.text().startsWith("not finished: 3 blocks"), r.text());
		that(!Finish.judge(facts(0, 0, 0, 0, new Way(Reach.NONE, 1, 0, CHEST, 0, 0, 0, 0, null), Tried.NONE, "")).done(), "without a way in it is not finished");
		that(!Finish.judge(facts(0, 0, 0, 0, new Way(Reach.IN, 1, 0, CHEST, 0, 0, 0, 0, null), Tried.NONE, "")).done(), "nor without a way out");
		that(!Finish.judge(facts(0, 0, 0, 0, new Way(Reach.BOTH, 1, 1, null, 1, 0, 0, 0, CHEST), Tried.NONE, "")).done(), "nor with lava beside it");
		r = Finish.judge(facts(0, 0, 0, 0, new Way(Reach.BOTH, 2, 1, CHEST, 0, 1, 4, 0, CHEST), Tried.NOT_JUDGED, "built to design, not judged"));
		that(r.done() && r.text().contains("To know") && r.text().contains("put up a light") && r.text().contains("not judged"), "said, but finished: " + r.text());
		that(Finish.judge(facts(0, 0, 0, 0, Way.UNKNOWN, Tried.OFF, "")).done(), "what is not known is no fault");
		r = Finish.judge(facts(0, 0, 0, 2, GOOD, Tried.NONE, ""));
		that(r.done() && r.todo().contains(Todo.CLEAN), "its tables are taken along, but the build is finished with them");
		that(!Finish.judge(facts(0, 0, 1, 0, GOOD, Tried.NONE, "")).done(), "one that stands in the design is in the way");
		that(!Finish.judge(facts(0, 0, 0, 0, GOOD, Tried.NOTHING, "built right but gives nothing")).done(), "a farm that gives nothing is not finished");
		r = Finish.judge(new Facts(0, Map.of("cannot be placed by hand", 2), 5, 0, 0, 0, 1, GOOD, Tried.NONE, "", "spent 5 of 10", true));
		that(r.done() && r.text().contains("2 x cannot") && r.text().contains("5 blocks were too far") && r.text().contains("last purchase") && !r.text().contains("spent"), r.text());
	}

	static Spot spot(String name) {
		Spot s = new Spot();
		s.name = name;
		s.file = name + ".litematic";
		s.origin = "0 64 0";
		return s;
	}
	static Project built(String farm) {
		Project p = new Project("p", "", "p");
		p.spots.add(spot("farm"));
		Work b = p.add("build0", "BUILD", "0", 0);
		p.done(b, "", 1);
		if (farm != null) Templates.tryOut(p, b, farm);
		Finish.plan(p, b);
		return p;
	}

	static void farms() {
		Project p = built("COMMISSION");
		Work t = p.get("try-build0"), f = p.get("finish-build0");
		same(Tried.NONE, Finish.tried(p, f, false, true), "a house");
		same(Tried.NOT_YET, Finish.tried(p, f, true, true), "nobody tried it");
		same(Tried.OFF, Finish.tried(p, f, true, false), "nobody is to try it");
		p.done(t, "works, 80 per hour", 2);
		same(Tried.WORKS, Finish.tried(p, f, true, true), "it works");
		same("works, 80 per hour", Finish.said(p, f), "and that is said");
		p.done(t, "cannot judge: no output can be counted", 2);
		same(Tried.NOT_JUDGED, Finish.tried(p, f, true, true), "not judged");
		p.done(t, "cannot judge: it holds a duper: " + blueprint.mod.core.machine.Dupers.SAYS, 2);
		same(Tried.NOT_JUDGED, Finish.tried(p, f, true, true), "a duper never is");
		p.give(t, "built right but gives nothing in 5 min, first suspect: x", 2);
		same(Tried.NOTHING, Finish.tried(p, f, true, true), "it gives nothing");
		p.give(t, "no way to farm", 2);
		same(Tried.NOT_YET, Finish.tried(p, f, true, true), "it did not come to a try");
	}

	static void jobs() {
		Project p = built("PARTS");
		Work f = p.get("finish-build0");
		same(List.of("try-build0"), f.ended, "after the try, however it ends");
		Finish.plan(p, p.get("build0"));
		same(3, p.works.size(), "once for each build");
		p.done(p.get("try-build0"), "moves as designed", 2);
		Report bad = Finish.judge(facts(3, 2, 0, 0, GOOD, Tried.NOTHING, "gives nothing"));
		List<Work> l = Finish.next(p, f, bad, "PARTS");
		same(List.of("STAGE", "BUILD", "CLEAN", "PARTS"), l.stream().map(w -> w.kind).toList(), "supplies, repair, clearing up, another try");
		that(l.stream().allMatch(w -> w.optional) && l.get(1).repair && !l.get(1).extras, "none of them holds up the rest, and nobody else's work is taken out");
		that(p.split(f, l), "they go before the second look");
		same(List.of(), p.problems(), "nothing waits for itself");
		Work repair = p.works.stream().filter(w -> w.repair).findFirst().orElseThrow();
		Finish.plan(p, repair);
		same(1L, p.works.stream().filter(w -> w.kind.equals("FINISH")).count(), "the repair gets no look of its own");
		List<String> order = new ArrayList<>();
		var g = new ProjectTest.Fake();
		for (Work w; (w = Chooser.choose(List.of(p), g, Chooser.Night.SHELTER).work()) != null && order.size() < 20; ) {
			order.add(w.kind);
			if (w.kind.equals("STAGE") || w.kind.equals("BUILD")) p.give(w, "nothing to be had", 3);
			else p.done(w, "", 3);
		}
		same(List.of("STAGE", "BUILD", "CLEAN", "PARTS", "FINISH"), order, "in this order, also when one fails");
		same(List.of(), Finish.next(p, f, bad, "PARTS"), "the second time nothing is added");
		that(p.ok(), "what was only an attempt does not fail the project");

		p = built(null);
		f = p.get("finish-build0");
		p.get("build0").repair = true;
		same(List.of(), Finish.next(p, f, Finish.judge(facts(3, 0, 0, 0, GOOD, Tried.NONE, "")), null), "a repair that did not help is not done twice");
		// after a restart in the middle the look is planned anew
		p = built(null);
		f = p.get("finish-build0");
		p.split(f, Finish.next(p, f, bad, null));
		p.resume();
		same(2, p.works.size(), "its jobs are forgotten");
		same(0, f.phase, "and it looks again");
		p.done(p.get("build0"), "", 4);
		p.done(f, "finished: all", 4);
		same("finished: all", p.found(), "the queue tells the verdict");

		// a field that is harvested is no building
		Project farm = Templates.farm("2", new Templates.Facts(4, true, 20, 2, 3), spot("field"), "0 64 0/8 64 8", 80, List.of(spot("a")), 1800);
		Finish.plan(farm, farm.get("sow"));
		Finish.plan(farm, farm.get("build1"));
		that(farm.get("finish-sow") == null && farm.get("finish-build1") != null, "only the building is looked at");
	}

	static void deliver() {
		Project p = Templates.deliver("d", new Templates.Facts(0, false, 0, 0, 90), "90 64 0", spot("house"), 500);
		same(List.of(), p.problems(), "a plan that can be worked through");
		same("build0", p.works.getLast().id, "the build at the end");
		that(p.get("build0").after.contains("stage0") && p.get("stage0").after.contains("station"), "after the supplies, which come after the station");
		near(500, p.room(), 0, "no more than the budget");
	}
}
