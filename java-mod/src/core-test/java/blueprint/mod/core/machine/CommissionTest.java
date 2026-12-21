package blueprint.mod.core.machine;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.machine.Farm.*;
import blueprint.mod.core.machine.sim.*;
import blueprint.mod.core.market.Ledger;
import java.nio.file.*;
import java.util.*;

/** What is said about a finished farm: the comparison with the design, the verdict, the parts that move, what holds it back, and the book of measurements. */
public final class CommissionTest {
	private static Pos p(int x, int y, int z) { return new Pos(x, y, z); }
	private static Facts facts(double perHour, String from, String output) { return new Facts(List.of(), true, List.of(), List.of(), "", false, perHour, from, output, List.of(), List.of()); }

	public static void main(String[] a) throws Exception { verdicts(); needs(); moves(); scale(); dupers(); book(); done(CommissionTest.class); }

	private static void verdicts() {
		same(180, Farm.watch(0), "not known how much"); same(Farm.LEAST, Farm.watch(1e6), "short"); same(Farm.MOST, Farm.watch(1), "never longer"); same(330, Farm.watch(60), "five items' time and a bit");
		Facts f = facts(600, "the simulator", "chest"); Verdict v = Farm.judge(f, 300, 50, true); same(Kind.WORKS, v.kind(), v.text()); near(600, v.perHour(), 1e-9, "rate"); that(v.text().startsWith("works, 600 per hour"), v.text());
		v = Farm.judge(f, 300, 5, true); same(Kind.SLOW, v.kind(), v.text()); v = Farm.judge(f, 300, 0, false); same(Kind.NOTHING, v.kind(), v.text()); that(v.text().startsWith("built right but gives nothing in 5 min, first suspect: "), v.text());
		v = Farm.judge(facts(12, "the simulator", "chest"), 300, 0, true); same(Kind.CANNOT, v.kind(), "one item expected: chance"); same(Kind.CANNOT, Farm.judge(facts(0, "", "chest"), 300, 0, true).kind(), "nothing is known"); same(Kind.CANNOT, Farm.judge(facts(600, "x", ""), 300, 0, true).kind(), "nothing can be counted"); same(Kind.CANNOT, Farm.judge(f, 10, 0, true).kind(), "too short");
		v = Farm.judge(new Facts(List.of(), true, List.of("the lever is off"), List.of("water gone"), "a hopper is full", false, 600, "x", "chest", List.of(), List.of()), 300, 0, true); same("the lever is off", v.suspect(), "power first");
		same(Kind.CANNOT, Farm.before(new Facts(List.of("a"), false, List.of(), List.of(), "", false, 0, "", "", List.of(), List.of())).kind(), "not loaded comes first"); same(Kind.NOT_BUILT, Farm.before(new Facts(List.of("a"), true, List.of(), List.of(), "", true, 0, "", "", List.of(), List.of())).kind(), "not built right");
		v = Farm.before(new Facts(List.of(), true, List.of(), List.of(), "", true, 0, "", "", List.of(), List.of())); that(v.kind() == Kind.CANNOT && v.text().contains(Dupers.SAYS), v.text()); same(null, Farm.before(f), "go on");
	}
	private static void needs() {
		Grid d = new Grid().put(0, 0, 0, "minecraft:lever[face=floor,facing=north,powered=true]").put(1, 0, 0, "minecraft:piston[extended=false,facing=up]").put(2, 0, 0, "minecraft:water[level=0]").put(3, 0, 0, "minecraft:dispenser[facing=up,triggered=false]"), n = new Grid().put(0, 0, 0, "minecraft:lever[face=floor,facing=north,powered=false]").put(1, 0, 0, "minecraft:piston[extended=true,facing=up]").put(3, 0, 0, "minecraft:dispenser[facing=up,triggered=false]");
		Needs x = Farm.needs(d, n); same(1, x.dark().size(), "lever"); same(1, x.dry().size(), "water"); same(1, x.inputs().size(), "dispenser"); same(List.of(), Farm.needs(d, d).dark(), "as designed"); same(List.of("nothing in it gives power"), Farm.needs(new Grid().put(0, 0, 0, "minecraft:piston[extended=false,facing=up]"), new Grid().put(0, 0, 0, "minecraft:piston[extended=false,facing=up]")).dark(), "no source");
		same(List.of(), Verify.differs(d, n).stream().filter(s -> !s.contains("water")).toList(), "what moves by itself is no difference"); n.cells.put(p(1, 0, 0), BlockState.parse("minecraft:piston[extended=false,facing=down]")); that(Verify.differs(d, n).stream().anyMatch(s -> s.contains("facing down, not up")), "turned round"); n.cells.remove(p(1, 0, 0)); that(Verify.differs(d, n).stream().anyMatch(s -> s.contains("missing")), "gone");
	}
	private static void moves() {
		Grid g = new Grid().put(0, 0, 0, "minecraft:piston").put(1, 0, 0, "minecraft:observer").put(2, 0, 0, "minecraft:redstone_lamp"); Map<Pos, Integer> want = Map.of(p(0, 0, 0), 100, p(1, 0, 0), 100, p(2, 0, 0), 0);
		that(Verify.compare(g, want, 1000, Map.of(p(0, 0, 0), 48, p(1, 0, 0), 55, p(2, 0, 0), 0), 500).ok(), "near enough"); var r = Verify.compare(g, want, 1000, Map.of(p(0, 0, 0), 0, p(1, 0, 0), 55, p(2, 0, 0), 0), 500); that(!r.ok() && r.odd().getFirst().at().equals(p(0, 0, 0)), r.says());
		that(!Verify.compare(g, want, 1000, Map.of(p(0, 0, 0), 50, p(1, 0, 0), 50, p(2, 0, 0), 40), 500).ok(), "a lamp that should rest"); same(null, Verify.compare(g, Map.of(p(0, 0, 0), 2), 1000, Map.of(p(0, 0, 0), 0), 500).ok(), "too rare to tell"); same(null, Verify.compare(g, want, 0, Map.of(), 0).ok(), "nothing watched");
	}
	private static void scale() {
		long h = 3_600_000L; List<Ledger.Entry> l = new ArrayList<>(); for (int i = 0; i < 4; i++) l.add(new Ledger.Entry(i * h, Ledger.Kind.SELL, "minecraft:gold_ingot", 100, 200, "s" + i, "", 0, "")); l.add(new Ledger.Entry(h, Ledger.Kind.FEE, "gold_ingot", 0, -80, "f", "", 0, "")); l.add(new Ledger.Entry(h, Ledger.Kind.SELL, "dirt", 999, 999, "d", "", 0, ""));
		var s = Scale.sold(l, "gold_ingot", 0, 4 * h); near(100, s.perHour(), 1e-9, "sold"); near(1.8, s.price(), 1e-9, "after fees"); same(4, s.sales(), "sales"); same(0, Scale.sold(l, "iron_ingot", 0, 4 * h).sales(), "none");
		same(1, Scale.more(Scale.next(new Scale.Facts(100, 0, 3456, 95, 1.8, 4, 5000, 8))), "one more pays"); same(0, Scale.more(Scale.next(new Scale.Facts(0, 0, 0, 0, 0, 0, 0, 8))), "none without a measurement");
		same(Scale.Next.UNKNOWN, Scale.next(new Scale.Facts(0, 0, 0, 0, 0, 0, 0, 8)).next(), "never measured"); same(Scale.Next.MODULE, Scale.next(new Scale.Facts(100, 0, 3456, 95, 1.8, 4, 5000, 8)).next(), "pays"); near(5000 / 180.0, Scale.next(new Scale.Facts(100, 0, 3456, 95, 1.8, 4, 5000, 8)).payback(), 1e-9, "payback");
		same(Scale.Next.NOTHING, Scale.next(new Scale.Facts(100, 0, 3456, 95, 1.8, 4, 1e6, 8)).next(), "too dear"); same(Scale.Next.STORAGE, Scale.next(new Scale.Facts(1000, 0, 3456, 950, 1.8, 4, 5000, 8)).next(), "full before somebody comes"); same(Scale.Next.SELLING, Scale.next(new Scale.Facts(1000, 0, 34560, 100, 1.8, 4, 5000, 8)).next(), "nobody buys it all"); same(Scale.Next.STORAGE, Scale.next(new Scale.Facts(100, 1728, 1728, 95, 1.8, 4, 5000, 8)).next(), "full"); same(Scale.Next.UNKNOWN, Scale.next(new Scale.Facts(100, 0, 3456, 0, 0, 1, 5000, 8)).next(), "one sale says nothing");
	}
	private static void dupers() {
		Grid g = new Grid().put(0, 5, 0, "minecraft:tnt[unstable=false]").put(0, 4, 0, "minecraft:slime_block").put(1, 5, 0, "minecraft:dead_brain_coral_fan[waterlogged=true]").put(0, 3, 0, "minecraft:sticky_piston[extended=false,facing=up]"); that(Dupers.find(g).contains(p(0, 5, 0)), "a TNT duper is marked"); var r = SimRun.run(g, SimRun.Want.of(300, 5), null); that(!r.judged() && r.why().contains(Dupers.SAYS), r.why());
		same(Set.of(), Dupers.find(new Grid().put(0, 0, 0, "minecraft:tnt[unstable=false]").put(0, 1, 0, "minecraft:stone").put(1, 0, 0, "minecraft:rail[shape=east_west]")), "TNT beside a rail is none"); same(Set.of(), Dupers.find(new Grid().put(0, 0, 0, "minecraft:sticky_piston[extended=false,facing=up]").put(0, 1, 0, "minecraft:slime_block").put(1, 1, 0, "minecraft:stone")), "a flying piece is none");
	}
	private static void book() throws Exception {
		Path f = Files.createTempDirectory("farms").resolve("farms.json"); Measured m = new Measured(f); Measured.Entry e = new Measured.Entry(); e.farm = "cane@1,2,3"; e.perHour = 512; e.item = "sugar_cane"; m.put(e); near(512, new Measured(f).get("cane@1,2,3").perHour, 0, "read again"); same(null, new Measured(f).get("other"), "not there");
		Files.writeString(f, "{\"farms\":{\"x\":{\"farm\":\"x\"}}}"); same("", new Measured(f).get("x").verdict, "missing fields"); Files.writeString(f, "{}"); same(0, new Measured(f).all().size(), "nothing in it");
	}
}
