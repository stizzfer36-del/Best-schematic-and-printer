package blueprint.mod.core.machine;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.machine.Line.*;
import blueprint.mod.core.machine.sim.*;
import java.util.*;

public final class LineTest {
	private static Pos p(int x, int y, int z) { return new Pos(x, y, z); }
	private static String hopper(String facing, boolean on) { return "minecraft:hopper[enabled=" + on + ",facing=" + facing + "]"; }
	private static final String CHEST = "minecraft:chest[facing=north,type=single,waterlogged=false]";
	/** Three hoppers in a row into a chest. */
	private static Grid row() { return new Grid().put(0, 1, 0, hopper("east", true)).put(1, 1, 0, hopper("east", true)).put(2, 1, 0, hopper("east", true)).put(3, 1, 0, CHEST); }
	private static void fault(Fault f, Pos at, Result r) { same(f, r.fault(), r.says()); same(at, r.at(), r.says()); }

	public static void main(String[] a) {
		Grid design = row(); Result r = Line.trace(row(), design, p(0, 1, 0), p(3, 1, 0)); that(r.ok(), r.says()); same(4, r.way().size(), "places"); same(3, r.unseen().size(), "nobody looked into them"); same(p(3, 1, 0), Line.trace(row(), null, p(0, 1, 0), null).way().getLast().at(), "any chest will do");
		Grid g = row(); g.cells.put(p(1, 1, 0), BlockState.parse(hopper("east", false))); fault(Fault.LOCKED, p(1, 1, 0), Line.trace(g, design, p(0, 1, 0), p(3, 1, 0))); that(Line.trace(g, g, p(0, 1, 0), p(3, 1, 0)).ok(), "a hopper the design locks is no fault");
		g = row(); g.cells.put(p(1, 1, 0), BlockState.parse(hopper("north", true))); fault(Fault.FACING, p(1, 1, 0), Line.trace(g, design, p(0, 1, 0), p(3, 1, 0))); fault(Fault.FACING, p(1, 1, 0), Line.trace(g, null, p(0, 1, 0), p(3, 1, 0)));
		g = row(); g.cells.remove(p(2, 1, 0)); fault(Fault.MISSING, p(2, 1, 0), Line.trace(g, design, p(0, 1, 0), p(3, 1, 0))); fault(Fault.MISSING, p(2, 1, 0), Line.trace(g, null, p(0, 1, 0), p(3, 1, 0)));
		g = row(); g.contents.put(p(3, 1, 0), stacks(27, 64)); fault(Fault.FULL, p(3, 1, 0), Line.trace(g, design, p(0, 1, 0), p(3, 1, 0))); g.contents.put(p(3, 1, 0), stacks(27, 63)); that(Line.trace(g, design, p(0, 1, 0), p(3, 1, 0)).ok(), "one fits in each slot"); g.contents.put(p(3, 1, 0), stacks(26, 64)); that(Line.trace(g, design, p(0, 1, 0), p(3, 1, 0)).ok(), "a slot is free");
		g = row(); g.cells.remove(p(2, 1, 0)); g.unseen.add(p(2, 1, 0)); fault(Fault.NOT_LOADED, p(2, 1, 0), Line.trace(g, design, p(0, 1, 0), p(3, 1, 0)));
		// chest over hopper over dropper
		g = new Grid().put(0, 3, 0, CHEST).put(0, 2, 0, hopper("down", true)).put(0, 1, 0, "minecraft:dropper[facing=east,triggered=false]").put(1, 1, 0, CHEST); r = Line.trace(g, null, p(0, 3, 0), p(1, 1, 0)); that(r.ok(), r.says());
		// water carries to a hopper at its end
		g = new Grid(); for (int x = 0; x < 6; x++) g.put(x, 0, 0, "minecraft:stone").put(x, 1, 1, "minecraft:stone").put(x, 1, -1, "minecraft:stone"); g.put(-1, 1, 0, "minecraft:stone"); for (int x = 0; x < 5; x++) g.put(x, 1, 0, "minecraft:water[level=" + x + "]"); g.put(5, 0, 0, hopper("down", true)).put(5, -1, 0, CHEST); r = Line.trace(g, null, p(0, 1, 0), p(5, -1, 0)); that(r.ok(), r.says());
		g.cells.put(p(5, 0, 0), BlockState.parse("minecraft:stone")); r = Line.trace(g, null, p(0, 1, 0), p(5, -1, 0)); same(Fault.MISSING, r.fault(), r.says());
		// a cart line: a rail without power stops it
		g = new Grid(); for (int x = 0; x < 5; x++) g.put(x, 1, 0, x == 2 ? "minecraft:powered_rail[powered=true,shape=east_west]" : "minecraft:rail[shape=east_west]"); g.put(4, 0, 0, hopper("down", true)).put(4, -1, 0, CHEST); r = Line.trace(g, null, p(0, 1, 0), p(4, -1, 0)); that(r.ok(), r.says());
		g.cells.put(p(2, 1, 0), BlockState.parse("minecraft:powered_rail[powered=false,shape=east_west]")); fault(Fault.NO_POWER, p(2, 1, 0), Line.trace(g, null, p(0, 1, 0), p(4, -1, 0)));
		done(LineTest.class);
	}
	private static List<Grid.Stack> stacks(int n, int each) { List<Grid.Stack> l = new ArrayList<>(); for (int i = 0; i < n; i++) l.add(new Grid.Stack(i, "minecraft:cobblestone", each)); return l; }
}
