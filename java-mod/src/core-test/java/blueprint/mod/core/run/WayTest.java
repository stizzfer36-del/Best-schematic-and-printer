package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.util.*;

/** Drops on the way, lanes, side veins, threats, footing, the way back. */
public final class WayTest {
	static double[] p(double x, double z) { return new double[]{x, 64, z}; }
	public static void main(String[] a) {
		List<double[]> way = List.of(p(0, 0), p(20, 0));
		same(Set.of(0), Detour.along(way, List.of(p(5, .9), p(5, 3))), "the body takes up what lies beside the way");
		same(Set.of(), Detour.along(way, List.of(new double[]{5, 60, 0})), "not from another floor");
		var bends = Detour.bends(way, List.of(p(10, .5), p(10, 3), p(5, 9)), 6);
		same(1, bends.size(), "a small bend, not the far one");
		same(1, bends.getFirst().drop(), "the near one");
		that(bends.getFirst().extra() < 1, "which costs under a block");
		that(Detour.bends(way, List.of(p(21, 2)), 9).getFirst().extra() < 2 * Math.hypot(1, 2), "just behind the end: cheaper than there and back");
		same(List.of(), Detour.bends(way, List.of(p(10, 4)), .5), "no room for a detour");
		var two = Detour.bends(List.of(p(0, 0), p(10, 0), p(10, 10)), List.of(p(12.5, 5), p(5, -2.5)), 8);
		same(List.of(1, 0), two.stream().map(Detour.Via::drop).toList(), "in the order they are passed");
		same(List.of(0, 1), two.stream().map(Detour.Via::after).toList(), "behind the right corner");

		// lanes
		Cell lo = new Cell(0, 60, 0), hi = new Cell(19, 65, 9);
		Lanes l = new Lanes(lo, hi, new Cell(-2, 66, -2), 5, 3, 7, false);
		same(2, l.lanes(), "two lanes of five");
		same(0, l.step(new Cell(0, 65, 0)), "begins in the corner next to the character");
		same(19, l.step(new Cell(19, 65, 2)), "along the longer side");
		same(20, l.step(new Cell(19, 65, 7)), "back on the next lane");
		same(39, l.step(new Cell(0, 65, 7)), "to the near end");
		same(40, l.step(new Cell(0, 62, 7)), "the next layers begin where the last ended");
		same(79, l.step(new Cell(0, 62, 0)), "and end where all began");
		Set<Integer> all = new HashSet<>();
		int[] last = {-1};
		for (int x = 0; x < 20; x++) for (int z = 0; z < 10; z += 5) for (int y = 60; y < 66; y += 3) all.add(l.step(new Cell(x, y, z)));
		same(80, all.size(), "every piece of every lane has its own number");
		Lanes back = new Lanes(lo, hi, new Cell(30, 66, 30), 5, 3, 7, false);
		same(0, back.step(new Cell(19, 65, 9)), "from the other corner when that one is nearer");
		same(l.section(new Cell(0, 65, 0)), l.section(new Cell(6, 64, 4)), "one section");
		that(l.section(new Cell(0, 65, 0)) != l.section(new Cell(7, 65, 0)), "the next section");
		that(l.leaves(List.of(new Cell(1, 65, 3)), 10, 0, 6), "drops behind: fetched before going on");
		that(!l.leaves(List.of(new Cell(5, 65, 3)), 8, 0, 6), "just across the line: still near enough");
		that(!l.leaves(List.of(new Cell(0, 62, 4)), 6, 0, 6), "still in the same section");
		var order = new ArrayList<>(List.of(new Cell(19, 65, 7), new Cell(0, 64, 0), new Cell(0, 65, 0)));
		order.sort(l.order());
		same(new Cell(0, 65, 0), order.getFirst(), "from the top");
		same(new Lanes(lo, new Cell(9, 65, 9), lo, 5, 3, 7, true).step(new Cell(0, 65, 9)), 9, "a square box may go the other way");

		// side veins
		same(800, SideVein.judge(800, true, 1, 8, 500, 60, 20, 0, 5).limit(), "one ore beside the tunnel is worth what the lab says");
		same(1600, SideVein.judge(800, true, 3, 8, 500, 60, 20, 0, 5).limit(), "three are worth a longer way");
		same(800, SideVein.judge(800, true, 3, 1, 500, 60, 20, 0, 5).limit(), "but only one is still missing");
		that(!SideVein.judge(800, true, 3, 0, 500, 60, 20, 0, 5).go(), "enough already");
		that(!SideVein.judge(60, false, 4, 99, 62, 60, 20, 0, 5).go(), "others are left when the pickaxe is nearly gone");
		that(SideVein.judge(800, true, 1, 8, 70, 60, 20, 0, 5).limit() == 200, "as far as the pickaxe lasts");
		that(!SideVein.judge(800, true, 1, 8, 50, 60, 20, 0, 5).go(), "never at the cost of the way home");
		that(!SideVein.judge(60, false, 1, 9, 500, 60, 20, 200, 5).go(), "far from the way home");
		that(!SideVein.judge(800, true, 1, 8, 500, 60, 20, 0, 0).go(), "no room");
		that(!SideVein.judge(0, false, 1, 8, 500, 60, 20, 0, 5).go(), "not wanted");

		// threats
		var z = new Hazards.Threat("zombie", 10, 64, 0, 2, 12, .1, 3, 20);
		that(Hazards.at(List.of(z), 10, 64, 1) > Hazards.at(List.of(z), 10, 64, 6), "worse the nearer");
		near(0, Hazards.at(List.of(z), 40, 64, 0), 0, "too far to notice");
		List<double[]> through = new ArrayList<>(), round = new ArrayList<>();
		for (int i = 0; i <= 20; i++) { through.add(p(i, 0)); round.add(p(i, 14)); }
		double lost = Hazards.along(List.of(z), through, 4), less = Hazards.along(List.of(z), round, 4);
		that(lost > 1 && less == 0, "the way past him costs health: " + lost);
		same(Hazards.Way.DETOUR, Hazards.choose(80, lost, 150, less, 400, 0, 20).way(), "round him");
		same(Hazards.Way.DIRECT, Hazards.choose(80, .1, 150, 0, 400, 0, 20).way(), "hardly any risk: straight on");
		same(Hazards.Way.SHELTER, Hazards.choose(80, 9, 2000, 0, 300, 0, 12).way(), "wait out of sight");
		same(Hazards.Way.DIRECT, Hazards.choose(80, 3, Double.POSITIVE_INFINITY, 0, Double.POSITIVE_INFINITY, 0, 20).way(), "no other way");
		same(Hazards.Way.STAY, Hazards.choose(Double.POSITIVE_INFINITY, 0, Double.POSITIVE_INFINITY, 0, Double.POSITIVE_INFINITY, 0, 20).way(), "none at all");

		// footing
		var fine = new Explore.Ground(true, 0, 0, false, false, false, false, false, false, false);
		same(null, Explore.no(fine), "plain ground");
		same("floor not seen", Explore.no(new Explore.Ground(false, 0, 0, false, false, false, false, false, false, false)), "never onto what was not seen");
		same("powder snow", Explore.no(new Explore.Ground(true, 0, 0, true, true, false, false, false, false, false)), "powder snow before water");
		same("dripstone", Explore.no(new Explore.Ground(true, 9, 0, false, false, false, false, true, false, false)), "dripstone under it");
		same("drop of 9", Explore.no(new Explore.Ground(true, 9, 0, false, false, false, false, false, false, false)), "a drop");
		same("berry bush", Explore.no(new Explore.Ground(true, 0, 0, false, false, true, false, false, false, false)), "berries");
		that(Explore.dislike(new Explore.Ground(true, 2, 1, false, false, false, false, false, false, false)) > Explore.dislike(fine), "an unknown side is not liked");

		// how far
		same(0.0, Explore.limit(7, 20, 20, 600, true, 5, 300).blocks(), "hurt: stay");
		same(0.0, Explore.limit(20, 7, 0, 600, true, 5, 300).blocks(), "hungry without food: stay");
		same("home before dark", Explore.limit(20, 20, 40, 40, false, 5, 300).why(), "forty seconds of light");
		near(100, Explore.limit(20, 20, 40, 40, false, 5, 300).blocks(), 1e-9, "there and back in them");
		same(48.0, Explore.limit(20, 20, 40, 0, true, 5, 300).blocks(), "at night only near, with blocks to shut itself in");
		same(300.0, Explore.limit(20, 20, 40, 600, true, 5, 300).blocks(), "as far as asked");
		near(260, Explore.limit(20, 20, 0, 600, true, 5, 300).blocks(), 1e-9, "what the last meal is good for, there and back");

		// the way back
		var t = new Explore.Trail(new Cell(0, 64, 0));
		for (int x = 0; x <= 40; x++) t.at(new Cell(x, 64, 0));
		for (int k = 0; k <= 40; k++) t.at(new Cell(40, 64, k));
		that(t.size() < 20, "a crumb every few blocks");
		Cell at = new Cell(40, 64, 40);
		int n = 0;
		for (Cell c; (c = t.back(at, 12)) != null && n < 40; n++) { that(c.far(at) <= 12, "short hops"); at = c; }
		same(new Cell(0, 64, 0), at, "home by the way it came");
		t.at(new Cell(6, 64, 0));
		same(2, t.size(), "back at an old place: the loop is cut off");
		var gap = new Explore.Trail(new Cell(0, 64, 0));
		for (int x : new int[]{8, 40, 48, 56}) gap.at(new Cell(x, 64, 0)); // between 8 and 40 nothing is left
		at = new Cell(56, 64, 0);
		n = 0;
		for (Cell c; (c = gap.back(at, 10)) != null && n < 40; n++) at = c;
		same(new Cell(0, 64, 0), at, "over a gap in the trail too, not to and fro before it");
		same(4, n, "each place once");
		var one = new Explore.Trail(new Cell(0, 0, 0));
		same(new Cell(0, 0, 0), one.back(new Cell(50, 0, 0), 12), "far off the trail: the nearest crumb");
		done(WayTest.class);
	}
}
