package blueprint.mod.core;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.plan.*;
import java.nio.file.*;
import java.util.*;

public class PerDimensionTest {
	public static void main(String[] a) throws Exception {
		String over = "minecraft:overworld", nether = "minecraft:the_nether";
		Path d = Files.createTempDirectory("dims"), e = Files.createTempDirectory("dims");
		Cell at = new Cell(1, 64, 2);
		new StoreBook(d.resolve("chests.json")).saw(at, Map.of("stone", 5), 1); // as an older version left it

		PerDimension<StoreBook> p = new PerDimension<>("chests", StoreBook::new);
		same(null, p.in(d, nether).in(at), "the old file is not taken for the Nether");
		that(Files.exists(d.resolve("chests.json")), "and is still there");
		same(Map.of("stone", 5), p.in(d, over).in(at), "it becomes the overworld's");
		that(!Files.exists(d.resolve("chests.json")) && Files.exists(d.resolve("chests-minecraft_overworld.json")), "under its new name");

		p.in(d, nether).saw(at, Map.of("quartz", 7), 2);
		same(Map.of("stone", 5), p.in(d, over).in(at), "the same place in another dimension is another chest");
		same(Map.of("quartz", 7), p.in(d, nether).in(at), "each keeps its own");
		StoreBook now = p.in(d, nether);
		that(now == p.in(d, null), "between two dimensions the last one stays open");
		that(now == p.in(d, nether), "read only once");
		same(null, p.in(e, null).in(at), "another world, no dimension yet: nothing known");
		same(null, p.in(e, over).in(at), "nor of another world");
		same(null, p.in(null, null).in(at), "nor outside any");
		p.in(null, over).saw(at, Map.of("dirt", 1), 3); // only in memory, no file
		same(Map.of("quartz", 7), new PerDimension<>("chests", StoreBook::new).in(d, nether).in(at), "after a restart");
	}
}
