package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.util.*;

public final class StanceTogetherTest {
	static Stance.Spot spot(double walk, int n, double work) {
		double[] yaw = new double[n], pitch = new double[n], w = new double[n];
		for (int i = 0; i < n; i++) { yaw[i] = i * 10; w[i] = work; }
		return new Stance.Spot(walk, yaw, pitch, w, 0);
	}
	static boolean[] can(String s) { boolean[] b = new boolean[s.length()]; for (int i = 0; i < b.length; i++) b[i] = s.charAt(i) == '1'; return b; }
	public static void main(String[] a) {
		near(20, Stance.angle(350, 0, 10, 0), 1e-9, "over north");
		near(5, Stance.angle(0, 3, 4, 0), 1e-9, "both ways");
		near(0, Stance.walk(0, 0, 0, 0, .2), 0, "standing there already");
		near(50 + Stance.STOP, Stance.walk(10, 0, 0, 0, .2), 1e-9, "ten blocks");
		that(Stance.walk(10, 2, 0, 0, .28) > Stance.walk(10, 0, 0, 0, .28), "steps cost");
		// one block close by against eight blocks a few steps further
		double one = Stance.perBlock(spot(10, 1, 13), 0, 0, 27), many = Stance.perBlock(spot(24, 8, 13), 0, 0, 27);
		that(many < one, "the place that reaches more is quicker although it is further");
		that(Stance.perBlock(spot(400, 8, 13), 0, 0, 27) > one, "but not at any distance");
		that(Stance.perBlock(spot(24, 8, 13), 180, 0, 5) > many, "a slow turn costs");
		near(Stance.all(spot(20, 1, 13), 100, 0, 10), 33, 1e-9, "the first turn is done on the way");
		that(Double.isInfinite(Stance.perBlock(spot(3, 0, 1), 0, 0, 27)), "reaches nothing");
		that(Double.isInfinite(Stance.perBlock(new Stance.Spot(0, new double[]{Double.NaN}, new double[1], new double[1], 0), 0, 0, 1)), "nonsense is never chosen");
		same(List.of(2, 0), Stance.good(new double[]{10.5, 30, 10, Double.POSITIVE_INFINITY}, 10), "within ten percent, the best first");
		same(List.of(2), Stance.good(new double[]{10.5, 30, 10}, 0), "0: always the best");
		same(List.of(), Stance.good(new double[]{Double.POSITIVE_INFINITY}, 50), "none");
		Cell p = new Cell(0, 0, 0), q = new Cell(1, 0, 0);
		same(List.of(p), Stance.spare(List.of(p, q), Set.of(q)), "the floor of the next place stays");
		same(List.of(q), Stance.spare(List.of(q), Set.of(q)), "nothing else left: then it goes");

		List<double[]> way = Together.ahead(new double[]{0, 64, 0}, List.of(new double[]{1, 64, 0}, new double[]{1, 65, 1}), .25, 12);
		same(13, way.size(), "one per tick and the start");
		near(1, way.get(4)[0], 1e-9, "at the corner after four ticks");
		near(1, way.get(8)[2], 1e-9, "at the end after eight");
		near(65, way.get(12)[1], 1e-9, "and it stays there");
		same(8, Together.over(way), "over at");
		same(-1, Together.over(Together.ahead(new double[]{0, 0, 0}, List.of(new double[]{9, 0, 0}), .25, 5)), "still going");
		same(0, Together.over(Together.ahead(new double[]{0, 0, 0}, List.of(), .25, 5)), "standing");
		same(2, Together.begin(can("1111111111"), 2, 5, false), "in reach long enough");
		same(-1, Together.begin(can("1111100000"), 2, 5, false), "out of reach before it is gone");
		same(4, Together.begin(can("0000111111"), 0, 5, false), "in passing, later");
		same(-1, Together.begin(can("0000001111"), 0, 5, false), "too short");
		same(6, Together.begin(can("0000001111"), 0, 50, true), "the walk ends there: it is finished standing");
		same(7, Together.begin(can("1110110111"), 0, 50, true), "from the last gap on");
		same(-1, Together.begin(can("1111110000"), 0, 50, true), "the end does not reach it");
		same(12, Together.begin(can("1111"), 12, 5, true), "a long turn, then it stands there");
		same(-1, Together.begin(can("1111"), 12, 5, false), "a long turn, already past");
		same(-1, Together.begin(can(""), 0, 5, true), "nothing known");
		done(StanceTogetherTest.class);
	}
}
