package blueprint.mod.core.machine;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.Cell;
import blueprint.mod.core.machine.Blasts.*;
import java.util.*;

public final class BlastsTest {
	/** Floor below y 0; walls and TNT as given. */
	private static Place place(Set<Cell> walls, Set<Cell> tnt) {
		return new Place() {
			@Override public boolean solid(double x, double y, double z) { Cell c = new Cell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)); return c.y() < 0 || walls.contains(c) || tnt.contains(c); }
			@Override public boolean tnt(int x, int y, int z) { return tnt.contains(new Cell(x, y, z)); }
		};
	}
	private static Charge still(double x, int fuse) { return Charge.tnt(x, 0, .5, 0, 0, 0, fuse); }

	public static void main(String[] a) {
		Place open = place(Set.of(), Set.of());
		// damage
		near(57, Blasts.damage(4, 0, 1), 1e-4, "right in it"); near(1, Blasts.damage(4, 3, 0), 1e-6, "fully covered, still in reach"); near(1, Blasts.damage(4, 8, 1), 1e-6, "at the edge"); near(0, Blasts.damage(4, 8.01, 1), 0, "out of reach"); near(22, Blasts.damage(4, 4, 1), 1e-4, "half way"); near(.25, Blasts.impact(4, 4, .5), 1e-9, "push");
		// sight
		Set<Cell> wall = new HashSet<>(); for (int y = 0; y < 4; y++) for (int z = -4; z < 5; z++) wall.add(new Cell(2, y, z));
		near(1, Blasts.exposure(open, .5, .5, .5, 4.5, 0, .5, .6, 1.8), 1e-9, "nothing between"); near(0, Blasts.exposure(place(wall, Set.of()), .5, .5, .5, 4.5, 0, .5, .6, 1.8), 1e-9, "a wall between");
		// one after another; the first pushes the second
		List<Blast> l = Blasts.run(open, List.of(still(.5, 10), still(1.5, 12)), 15); same(2, l.size(), "both go off"); same(10, l.get(0).tick(), "first"); same(12, l.get(1).tick(), "second"); that(l.get(1).x() > 2, "pushed away"); that(!l.get(1).chain(), "by its own fuse"); near(.98 * .0625, l.get(0).y(), 1e-6, "centre a little over its feet");
		l = Blasts.run(open, List.of(still(7.5, 1), still(8.5, 12)), 15); same(12, l.get(1).tick(), "as in the game test"); that(l.get(1).x() > 10.5, "flies on for 11 ticks: " + l.get(1).x());
		// lights TNT blocks, also through other TNT, not through a wall
		l = Blasts.run(place(Set.of(), Set.of(new Cell(3, 0, 0), new Cell(4, 0, 0))), List.of(still(.5, 5)), 60); same(3, l.size(), "both blocks go off"); same(15, l.get(1).tick(), "ten ticks later at the earliest"); same(34, l.get(1).latest(), "29 at the latest"); that(l.get(1).chain(), "chained");
		same(1, Blasts.run(place(wall, Set.of(new Cell(4, 0, 0))), List.of(still(.5, 5)), 60).size(), "behind a wall it stays"); same(1, Blasts.run(place(Set.of(), Set.of(new Cell(12, 0, 0))), List.of(still(.5, 5)), 60).size(), "out of reach");
		// TNT carts
		Charge idle = Charge.cart(2.5, 0, .5, 0, 0, -1); that(idle.idle(), "not lit"); same(0, Blasts.run(open, List.of(idle), 100).size(), "an unlit cart does nothing"); l = Blasts.run(open, List.of(still(.5, 5), idle), 60); same(2, l.size(), "a blast sets it off"); that(l.get(1).chain() && l.get(1).latest() - l.get(1).tick() == 38, "within 38 ticks");
		same(1, Blasts.run(open, List.of(still(.5, 5), Charge.cart(8.2, 0, .5, 0, 0, -1)), 60).size(), "too weak to break a cart, so it is not lit"); near(4.6, Blasts.run(open, List.of(Charge.cart(0, 0, 0, .4, 0, 3)), 10).getFirst().power(), 1e-9, "speed adds to the blast");
		// bounded
		Set<Cell> field = new HashSet<>(); for (int x = 0; x < 20; x++) for (int y = 0; y < 5; y++) for (int z = 0; z < 20; z++) field.add(new Cell(x, y, z)); long t = System.nanoTime(); that(Blasts.run(place(Set.of(), field), List.of(Charge.tnt(-1, 0, 5, 0, 0, 0, 1)), 200).size() <= 64, "no more than 64 are followed"); that(System.nanoTime() - t < 3e9, "and in time");
		done(BlastsTest.class);
	}
}
