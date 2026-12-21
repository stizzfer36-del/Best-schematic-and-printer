package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.util.*;

public final class CorridorTest {
	/** Flat ground at y 63; the building is drawn as solid cells. */
	static final class World implements Corridor.Finished {
		final Set<Cell> solid = new HashSet<>(), fixed = new HashSet<>();
		public boolean solid(Cell c) { return c.y() < 64 || solid.contains(c); } public boolean floor(Cell c) { return solid(c); } public boolean closes(Cell c) { return solid.contains(c) && !fixed.contains(c); }
		void room(int x0, int z0, int x1, int z1, int y, int high) { for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) { for (int i = 0; i < high; i++) if (x == x0 || x == x1 || z == z0 || z == z1) solid.add(new Cell(x, y + i, z)); solid.add(new Cell(x, y + high, z)); } }
	}
	static Corridor.Plan plan(World w, Set<Cell> work) { return Corridor.plan(new Cell(-3, 64, 5), w, work::contains, new Cell(-6, 60, -6), new Cell(30, 80, 30), 20000, () -> {}); }
	public static void main(String[] a) {
		Cell machine = new Cell(8, 65, 5), other = new Cell(9, 66, 8);
		World shut = new World(); shut.room(0, 0, 10, 10, 64, 3); Corridor.Plan p = plan(shut, Set.of(machine, other));
		same(1, p.gates().size(), "one gap for one room"); Corridor.Gate g = p.gates().getFirst(); same(List.of(new Cell(0, 64, 5), new Cell(0, 65, 5)), g.cells(), "one wide, two high, on the side of home, straight ahead"); same(81, g.room().size(), "the whole room behind it");
		same(Set.copyOf(g.cells()), p.waits().keySet(), "both blocks wait"); same(Set.of(machine, other), Set.copyOf(p.waits().get(g.cells().getFirst())), "for the work inside");
		same(0, plan(shut, Set.of()).waits().size(), "nothing to do inside: nothing waits"); same(0, plan(shut, Set.of(new Cell(-1, 64, 5))).waits().size(), "work outside is no reason");
		same(Set.of(machine), Set.copyOf(plan(shut, Set.of(machine, new Cell(0, 66, 5))).waits().get(new Cell(0, 64, 5))), "what stands on the gap cannot be waited for"); same(Set.of(machine), Set.copyOf(plan(shut, Set.of(machine, new Cell(5, 67, 5))).waits().get(new Cell(0, 64, 5))), "nor the ceiling");
		World door = new World(); door.room(0, 0, 10, 10, 64, 3); door.solid.remove(new Cell(10, 64, 4)); door.solid.remove(new Cell(10, 65, 4)); same(0, plan(door, Set.of(machine)).gates().size(), "it has a way in of its own");
		World roofless = new World(); for (int i = 0; i <= 6; i++) { for (int k : new int[]{0, 6}) { roofless.solid.add(new Cell(i, 64, k)); roofless.solid.add(new Cell(k, 64, i)); } } same(0, plan(roofless, Set.of(new Cell(3, 64, 3))).waits().size(), "over a wall one block high it can hop");
		// a side that may not wait: another one is taken
		World front = new World(); front.room(0, 0, 10, 10, 64, 3); for (int z = 0; z <= 10; z++) front.fixed.add(new Cell(0, 64, z)); p = plan(front, Set.of(machine)); that(!p.gates().isEmpty() && p.gates().getFirst().cells().getFirst().x() > 0, "not through the machine wall"); 
		World all = new World(); all.room(0, 0, 10, 10, 64, 3); all.fixed.addAll(all.solid); same(0, plan(all, Set.of(machine)).gates().size(), "no block may wait: none is held back");
		// a room in a room: the outer gap waits for the work in the inner one too
		World two = new World(); two.room(0, 0, 14, 14, 64, 4); two.room(5, 5, 9, 9, 64, 3); Cell in = new Cell(7, 64, 7); p = plan(two, Set.of(in)); same(2, p.gates().size(), "two gaps"); same(4, p.waits().size(), "all four blocks wait"); for (List<Cell> w : p.waits().values()) same(List.of(in), w, "for the block in the middle");
		// thick walls and rooms above the ground are left to the old rules
		World thick = new World(); thick.room(0, 0, 12, 12, 64, 3); thick.room(1, 1, 11, 11, 64, 3); same(0, plan(thick, Set.of(machine)).gates().size(), "two blocks thick"); World high = new World(); high.room(0, 0, 10, 10, 70, 3); for (int x = 0; x <= 10; x++) for (int z = 0; z <= 10; z++) high.solid.add(new Cell(x, 69, z)); same(0, plan(high, Set.of(new Cell(5, 70, 5))).gates().size(), "up in the air");
		done(CorridorTest.class);
	}
}
