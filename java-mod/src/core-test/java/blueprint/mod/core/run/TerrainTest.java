package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.nio.file.*;
import java.util.*;

public final class TerrainTest {
	static final String W = "minecraft:overworld", OAK = "minecraft:oak_log", SAND = "minecraft:sand";
	static final Cell HOME = new Cell(16, 64, 16);
	static Cell sq(int x, int z) { return new Cell(x * 32 + 16, 64, z * 32 + 16); }
	static Terrain.Step next(Terrain t, String kind, double reach, long now) { return t.next(W, kind, HOME, HOME, reach, 5, 16, 1, c -> 0, now); }
	public static void main(String[] a) throws Exception {
		renewal();
		memory();
		Path f = Files.createTempDirectory("t").resolve("terrain.json");
		Terrain t = new Terrain(f);
		same(null, next(t, OAK, 200, 1000), "nothing looked at yet: no edge to go to, the old ways stay");
		that(t.looked(W, HOME, "minecraft:plains", 1000), "first look");
		that(!t.looked(W, HOME, "minecraft:plains", 2000), "the same square again");
		for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) t.looked(W, sq(x, z), x == 1 ? "minecraft:forest" : x == -1 ? "minecraft:desert" : "minecraft:plains", 1000);
		var oak = next(t, OAK, 200, 1000);
		same(2, Math.floorDiv(oak.at().x(), 32), "logs: on past the forest: " + oak);
		var sand = next(t, SAND, 200, 1000);
		same(-2, Math.floorDiv(sand.at().x(), 32), "sand: on past the desert: " + sand);
		same(null, next(t, OAK, 20, 1000), "not further than it may go");
		same(null, next(t, "minecraft:cherry_log", 200, 1000), "nothing speaks for it: no walk");
		same(null, t.next("minecraft:the_nether", OAK, HOME, HOME, 200, 5, 16, 1, c -> 0, 1000), "another dimension");
		// danger and places nobody gets to
		var safe = t.next(W, OAK, HOME, HOME, 200, 5, 16, 1, c -> c.x() > 32 ? 3 : 0, 1000);
		that(safe == null || safe.at().x() <= 32, "not where it was bad");
		t.shut(W, oak.at(), 5000);
		that(!next(t, OAK, 200, 5000).at().equals(oak.at()), "not again where there was no way");
		same(oak.at(), next(t, OAK, 200, 5000 + 86_400_001L).at(), "a day later it may be tried again");
		// history beats the guess: forests here are bare, the plains have trees
		for (int i = 0; i < 30; i++) t.looked(W, sq(50 + i, 50), "minecraft:forest", 1000);
		that(t.likely("minecraft:forest", OAK) < 4, "empty forests count: " + t.likely("minecraft:forest", OAK));
		for (int i = 0; i < 10; i++) {
			t.looked(W, sq(50 + i, 60), "minecraft:plains", 1000);
			t.found(W, sq(50 + i, 60), OAK, 20);
			t.found(W, sq(50 + i, 60), OAK, 12);
		}
		that(t.likely("minecraft:plains", OAK) > 10, "and so does what was found: " + t.likely("minecraft:plains", OAK));
		that(t.likely("minecraft:plains", OAK) <= 20, "seen twice, counted once");
		t.found(W, sq(90, 90), OAK, 500);
		same(0.0, t.known(W, sq(90, 90), 1000), "found in a square that was not looked at: not counted");
		// age
		near(1, t.known(W, HOME, 2000), 1e-4, "just seen");
		near(.5, t.known(W, HOME, 2000 + 86_400_000L), 1e-4, "a day ago");
		// disk
		t.save();
		Terrain again = new Terrain(f);
		same(t.size(), again.size(), "kept");
		near(t.likely("minecraft:plains", OAK), again.likely("minecraft:plains", OAK), 1e-9, "with its history");
		Files.writeString(f, "{\"tiles\":{\"minecraft:overworld|0|0\":{\"at\":5},\"bad\":{},\"a|b|c\":{\"at\":1},\"x|1|1\":null},\"grounds\":{\"minecraft:forest\":{\"looked\":2}}}");
		Terrain old = new Terrain(f);
		same(1, old.size(), "missing fields are fine");
		that(next(old, OAK, 200, 1000) != null, "and it still answers");
		Files.writeString(f, "{nonsense");
		same(0, new Terrain(f).size(), "a broken file starts anew");
		Terrain big = new Terrain(f.resolveSibling("big.json"));
		for (int i = 0; i < 4000; i++) big.looked(W, sq(i, 0), "minecraft:forest", i + 1);
		that(big.size() <= Terrain.MOST, "stays small: " + big.size());
		same(0.0, big.known(W, sq(0, 0), 4000), "the oldest went first");
		// a whole search over a bare land ends by itself
		Terrain bare = new Terrain(null);
		bare.looked(W, HOME, "minecraft:plains", 1);
		int legs = 0;
		for (Terrain.Step s; legs < 500 && (s = next(bare, OAK, 200, 1000)) != null; legs++) bare.looked(W, s.at(), "minecraft:plains", 1000);
		that(legs > 3 && legs < 120, "ends when the land turns out bare: " + legs);
		done(TerrainTest.class);
	}
	static void renewal() {
		same(Renewal.How.NEVER, Renewal.of("minecraft:raw_iron"), "ore");
		same(Renewal.How.NEVER, Renewal.of(SAND), "sand");
		same(Renewal.How.TREE, Renewal.of(OAK), "tree");
		same(Renewal.How.CROP, Renewal.of("minecraft:wheat"), "crop");
		same(Renewal.How.ANIMAL, Renewal.of("animal:cow"), "animal");
		same(0.0, Renewal.back(Renewal.How.TREE, 0, 1e9), "no sapling, no tree");
		near(.59, Renewal.back(Renewal.How.TREE, 1, 2 * Renewal.STEP), .01, "at the mean time a good half stands");
		same(0, Renewal.expect(Renewal.How.NEVER, 60, 3, 1e9, 0), "ore never");
		same(20, Renewal.expect(Renewal.How.TREE, 60, 4, 1e6, 0), "as many trees as saplings");
		same(4, Renewal.expect(Renewal.How.ANIMAL, 8, 0, 3600, 0), "half the herd");
		same(2, Renewal.expect(Renewal.How.ANIMAL, 8, 0, 3600, 1), "less after a way for nothing");
		that(Renewal.sure(Renewal.How.ANIMAL, 86_400_000L) < Renewal.sure(Renewal.How.TREE, 86_400_000L), "animals wander off");
	}
	static void memory() throws Exception {
		Path f = Files.createTempDirectory("m").resolve("world-memory.json");
		WorldMemory m = new WorldMemory(f);
		Cell p = new Cell(100, 64, 100), from = new Cell(0, 64, 0);
		m.see(W, OAK, List.of(p), 1, 1000);
		same(1, m.likely(W, OAK, from, 500, 9, 1000).size(), "seen");
		m.gone(W, OAK, p, true);
		m.pass(W, 1e6, c -> true);
		same(List.of(), m.likely(W, OAK, from, 500, 9, 1000), "chopped and nothing planted: never again");
		m.planted(W, OAK, p, 1000);
		m.pass(W, 1e6, c -> false);
		same(List.of(), m.likely(W, OAK, from, 500, 9, 1000), "not loaded: it does not grow");
		m.pass(W, 300, c -> true);
		same(List.of(), m.likely(W, OAK, from, 500, 9, 1000), "too early");
		m.pass(W, 3000, c -> true);
		m.save();
		m = new WorldMemory(f);
		same(5, m.likely(W, OAK, from, 500, 9, 1000).getFirst().n(), "a tree again, also after a restart");
		same(List.of(), m.near(W, OAK, from, 500, 9), "but nothing that was seen");
		m.empty(W, OAK, p);
		same(List.of(), m.likely(W, OAK, from, 500, 9, 1000), "went there for nothing: it waits again");
		m.see(W, OAK, List.of(p), 5, 2000);
		m.gone(W, OAK, p, true);
		same(List.of(), m.near(W, OAK, from, 500, 9), "the only known place of it is taken: no place to name");
		// the older and the nearer
		m = new WorldMemory(null);
		m.see(W, "animal:cow", List.of(new Cell(50, 64, 0)), 3, 0);
		m.see(W, "animal:cow", List.of(new Cell(80, 64, 0)), 3, 7_200_000);
		same(80, m.likely(W, "animal:cow", from, 500, 9, 7_200_000).getFirst().where().x(), "fresh news before old ones");
		m.drop(W, "animal:cow", new Cell(80, 64, 0));
		same(1, m.likely(W, "animal:cow", from, 500, 9, 7_200_000).size(), "moved on");
	}
}
