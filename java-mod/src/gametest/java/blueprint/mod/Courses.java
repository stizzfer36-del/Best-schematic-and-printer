package blueprint.mod;

import java.util.*;
import net.minecraft.core.BlockPos;

/** One small course per movement skill. The Printer gets a target cell, nothing else. Used in the client and without one. */
final class Courses {
	/** gets: it should arrive; otherwise it should refuse and stay. push: thrown sideways once, on the way. walls: needs a server (blocks are placed). */
	record Course(String group, String name, List<String> make, double x, double y, double z, BlockPos to, boolean fast, boolean dirt, boolean gets, boolean push) {}
	static final List<String> CLEAR = List.of("fill -16 -60 -8 36 -42 8 air", "fill -16 -61 -8 36 -61 8 grass_block", "fill -16 -62 -8 36 -62 8 dirt", "fill -16 -64 -8 36 -63 8 stone");
	private final List<Course> all = new ArrayList<>();
	private void add(String g, String n, double x, double y, double z, BlockPos to, boolean fast, String... make) { all.add(new Course(g, n, List.of(make), x, y, z, to, fast, false, true, false)); }
	private static BlockPos p(int x, int y, int z) { return new BlockPos(x, y, z); }
	private static String f(int x, int y, int z, int X, int Y, int Z, String b) { return "fill " + x + " " + y + " " + z + " " + X + " " + Y + " " + Z + " " + b; }
	static List<Course> all() { Courses c = new Courses(); c.make(); return c.all; }
	private void make() {
		add("straight", "walk 12", .5, -60, .5, p(12, -60, 0), false); add("straight", "sprint 12", .5, -60, .5, p(12, -60, 0), true); add("straight", "sprint 30", .5, -60, .5, p(30, -60, 0), true); add("straight", "one step", .5, -60, .5, p(1, -60, 0), true);
		add("straight", "sprint to an edge", .5, -52, .5, p(10, -52, 0), true, f(-3, -53, -1, 10, -53, 1, "stone"));
		for (int n = 1; n <= 5; n++) all.add(new Course("gaps", "gap of " + n, List.of(f(-6, -53, -1, 0, -53, 1, "stone"), f(n + 1, -53, -1, n + 6, -53, 1, "stone")), -1.5, -52, .5, p(n + 3, -52, 0), true, false, n < 5, false));
		add("gaps", "gap of 2, one higher", -1.5, -52, .5, p(5, -51, 0), true, f(-6, -53, -1, 0, -53, 1, "stone"), f(3, -52, -1, 8, -52, 1, "stone")); add("gaps", "gap of 1, no run-up", .5, -52, .5, p(2, -52, 0), true, f(0, -53, 0, 0, -53, 0, "stone"), f(2, -53, 0, 2, -53, 0, "stone"));
		add("up and down", "three steps up", .5, -60, .5, p(9, -57, 0), true, f(3, -60, -2, 10, -60, 2, "stone"), f(5, -59, -2, 10, -59, 2, "stone"), f(7, -58, -2, 10, -58, 2, "stone")); add("up and down", "three steps down", 9.5, -57, .5, p(0, -60, 0), true, f(3, -60, -2, 10, -60, 2, "stone"), f(5, -59, -2, 10, -59, 2, "stone"), f(7, -58, -2, 10, -58, 2, "stone"));
		String[] st = new String[8]; for (int i = 0; i < 4; i++) { st[2 * i] = f(3 + i, -60 + i, -2, 3 + i, -60 + i, 2, "stone_stairs[facing=east]"); st[2 * i + 1] = f(4 + i, -60 + i, -2, 12, -60 + i, 2, "stone"); } add("up and down", "stairs up", .5, -60, .5, p(10, -56, 0), true, st); add("up and down", "stairs down", 10.5, -56, .5, p(0, -60, 0), true, st);
		String[] sl = {f(3, -60, -2, 4, -60, 2, "smooth_stone_slab"), f(5, -60, -2, 12, -60, 2, "stone"), f(7, -59, -2, 8, -59, 2, "smooth_stone_slab"), f(9, -59, -2, 12, -59, 2, "stone")}; add("up and down", "slabs up", .5, -60, .5, p(11, -58, 0), true, sl); add("up and down", "slabs down", 11.5, -58, .5, p(0, -60, 0), true, sl);
		String[] la = {f(4, -60, -1, 8, -55, 1, "stone"), f(3, -60, 0, 3, -55, 0, "ladder[facing=west]")}; add("climbing", "ladder up", .5, -60, .5, p(6, -54, 0), true, la); add("climbing", "ladder down", 6.5, -54, .5, p(0, -60, 0), true, la);
		String[] sc = {f(4, -60, -1, 8, -56, 1, "stone"), f(3, -60, 0, 3, -56, 0, "scaffolding[distance=0,bottom=false]")}; add("climbing", "scaffolding up", .5, -60, .5, p(6, -55, 0), true, sc); add("climbing", "scaffolding down", 6.5, -55, .5, p(0, -60, 0), true, sc);
		add("water", "swim across and get out", .5, -60, .5, p(12, -60, 0), true, f(3, -63, -2, 9, -61, 2, "water")); add("water", "out of deep water", 6.5, -62, .5, p(12, -60, 0), true, f(3, -63, -2, 9, -61, 2, "water"));
		add("edges", "along a one-wide beam", .5, -52, .5, p(12, -52, 0), false, f(0, -53, 0, 12, -53, 0, "stone")); add("edges", "one-wide beam with a corner", .5, -52, .5, p(8, -52, 5), false, f(0, -53, 0, 8, -53, 0, "stone"), f(8, -53, 0, 8, -53, 5, "stone")); add("edges", "one-wide beam, sprinting", .5, -52, .5, p(12, -52, 0), true, f(0, -53, 0, 12, -53, 0, "stone"));
		for (String from : List.of("stone", "cobblestone_wall")) for (String half : List.of("bottom", "top")) { // from the top of a wall onto a half slab beside it
			boolean post = from.contains("wall"); if (post && half.equals("bottom")) continue;
			all.add(new Course("up and down", "from a " + from + " onto a " + half + " slab", List.of(f(0, -60, 0, 2, -59, 0, from), f(3, -58, 0, 5, -58, 0, "smooth_stone_slab[type=" + half + "]")), .5, post ? -57.5 : -58, .5, p(5, -57, 0), true, false, true, false)); }
		add("climbing", "ladder up to a half slab", .5, -60, .5, p(6, -54, 0), true, f(4, -60, -1, 8, -56, 1, "stone"), f(3, -60, 0, 3, -56, 0, "ladder[facing=west]"), f(5, -55, -1, 8, -55, 1, "smooth_stone_slab"));
		all.add(new Course("building a way", "bridge of 5 over a drop", List.of(f(-3, -53, -1, 0, -53, 1, "stone")), .5, -52, .5, p(5, -52, 0), true, true, true, false)); all.add(new Course("building a way", "pillar up 4", List.of(), .5, -60, .5, p(0, -56, 0), true, true, true, false));
		add("narrow", "one-wide turns", .5, -60, .5, p(12, -60, 0), true, f(1, -60, -4, 11, -58, 4, "stone"), f(1, -60, 0, 2, -58, 0, "air"), f(2, -60, 0, 2, -58, 3, "air"), f(2, -60, 3, 5, -58, 3, "air"), f(5, -60, -3, 5, -58, 3, "air"), f(5, -60, -3, 8, -58, -3, "air"), f(8, -60, -3, 8, -58, 0, "air"), f(8, -60, 0, 11, -58, 0, "air"));
		add("narrow", "around obstacles", .5, -60, .5, p(16, -60, 0), true, f(4, -60, -3, 4, -58, 1, "oak_fence"), f(8, -60, -1, 8, -58, 5, "stone"), f(12, -60, -3, 12, -58, 2, "cobblestone_wall")); add("narrow", "ceiling two high", .5, -60, .5, p(12, -60, 0), true, f(2, -58, -8, 10, -58, 8, "stone")); add("narrow", "ceiling one and a half high", .5, -60, .5, p(12, -60, 0), true, f(2, -59, -8, 10, -59, 8, "smooth_stone_slab[type=top]"));
		for (String b : List.of("soul_sand", "ice", "honey_block", "slime_block")) add("floors", b, .5, -60, .5, p(14, -60, 0), true, f(3, -61, -3, 11, -61, 3, b)); add("floors", "stop on ice", .5, -60, .5, p(8, -60, 0), true, f(3, -61, -3, 12, -61, 3, "ice")); add("floors", "carpet and snow", .5, -60, .5, p(12, -60, 0), true, f(3, -60, -3, 6, -60, 3, "white_carpet"), f(7, -60, -3, 9, -60, 3, "snow[layers=4]"));
		all.add(new Course("knocked", "pushed while sprinting", List.of(), .5, -60, .5, p(14, -60, 0), true, false, true, true)); all.add(new Course("knocked", "pushed off a platform", List.of(f(-2, -60, -1, 14, -60, 1, "stone")), .5, -59, .5, p(13, -59, 0), true, false, true, true));
	}
}
