package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.nio.file.*;
import java.util.*;

public final class WorldTripTest {
	static final String W = "minecraft:overworld";
	static TripPlan.Place at(String k, int x, int z, int n) { return new TripPlan.Place(k, new Cell(x, 64, z), n); }
	public static void main(String[] a) throws Exception {
		Path f = Files.createTempDirectory("w").resolve("world-memory.json");
		WorldMemory m = new WorldMemory(f);
		List<Cell> coal = new ArrayList<>();
		for (int i = 0; i < 12; i++) coal.add(new Cell(100 + i % 4, 40 + i / 4, -20));
		m.see(W, "minecraft:coal", coal, 12, 1000);
		m.see(W, "minecraft:coal", List.of(new Cell(300, 40, 0)), 1, 2000);
		m.see("minecraft:the_nether", "minecraft:quartz", List.of(new Cell(1, 40, 0)), 3, 2000);
		var l = m.near(W, "minecraft:coal", new Cell(0, 64, 0), 500, 9);
		same(2, l.size(), "two places");
		same(12, l.getFirst().n(), "how many there");
		same(new Cell(100, 41, -20).far(new Cell(0, 64, 0)) >= l.getFirst().where().far(new Cell(0, 64, 0)), true, "the nearest known block of it");
		same(1, m.near(W, "minecraft:coal", new Cell(0, 64, 0), 200, 9).size(), "only so far");
		same(0, m.near(W, "minecraft:quartz", new Cell(0, 64, 0), 500, 9).size(), "another dimension");
		m.save();
		m.see(W, "minecraft:coal", coal, 12, 1001);
		long wrote = Files.getLastModifiedTime(f).toMillis();
		Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(wrote - 5000));
		m.save();
		same(wrote - 5000, Files.getLastModifiedTime(f).toMillis(), "seen again and nothing new: no writing");
		WorldMemory again = new WorldMemory(f);
		same(2, again.near(W, "minecraft:coal", new Cell(0, 64, 0), 500, 9).size(), "kept over sessions");
		for (Cell c : coal) again.gone(W, "minecraft:coal", c, true);
		same(1, again.near(W, "minecraft:coal", new Cell(0, 64, 0), 500, 9).size(), "taken: not a place to go to any more");
		again.empty(W, "minecraft:coal", new Cell(300, 40, 0));
		same(List.of(), again.near(W, "minecraft:coal", new Cell(0, 64, 0), 500, 9), "nothing left");
		again.gone(W, "minecraft:iron", new Cell(0, 0, 0), true);
		again.danger(W, new Cell(10, 64, 10), "creeper", 4, 0);
		near(4, again.dangerNear(W, new Cell(12, 64, 10), 16, 0), 1e-9, "danger near");
		near(2, again.dangerNear(W, new Cell(12, 64, 10), 16, 86_400_000L), 1e-9, "half of it a day later");
		near(0, again.dangerNear(W, new Cell(90, 64, 10), 16, 0), 0, "not here");
		again.save();
		near(4, new WorldMemory(f).dangerNear(W, new Cell(12, 64, 10), 16, 0), 1e-9, "danger is kept");
		WorldMemory fades = new WorldMemory(null);
		fades.danger(W, new Cell(10, 64, 10), "lava", 8, 0);
		fades.danger(W, new Cell(10, 64, 10), "attacker", 1.5, 3 * 86_400_000L);
		near(1.5, fades.dangerNear(W, new Cell(10, 64, 10), 16, 3 * 86_400_000L), 1e-9, "something small does not bring the old danger back");
		// somebody else felled the tree: the places seen to be gone are struck out, the rest stays
		WorldMemory tree = new WorldMemory(null);
		List<Cell> logs = new ArrayList<>();
		for (int i = 0; i < 6; i++) logs.add(new Cell(5, 64 + i, 5));
		tree.see(W, "minecraft:oak_log", logs, 6, 0);
		Cell other = new Cell(9, 64, 9);
		same(6, tree.places(W, "minecraft:oak_log", other).size(), "remembered in this part of the world");
		for (Cell c : tree.places(W, "minecraft:oak_log", other)) tree.gone(W, "minecraft:oak_log", c, false);
		tree.see(W, "minecraft:oak_log", List.of(other), 1, 1);
		var left = tree.near(W, "minecraft:oak_log", new Cell(5, 64, 5), 50, 9).getFirst();
		same(other, left.where(), "the log that still stands");
		same(1, left.n(), "and only that one");
		same(List.of(), tree.places(W, "minecraft:oak_log", new Cell(500, 64, 5)), "nothing known there");
		// small
		WorldMemory big = new WorldMemory(f.resolveSibling("big.json"));
		for (int i = 0; i < 4000; i++) big.see(W, "kind" + i % 3, List.of(new Cell(i * 16, 0, 0)), 5, i);
		that(big.size() <= 3 * WorldMemory.PER_KIND, "old places are forgotten: " + big.size());
		same(List.of(), big.near(W, "kind0", new Cell(0, 0, 0), 100, 9), "the oldest first");
		big.save();
		that(Files.size(f.resolveSibling("big.json")) < 200_000, "the file stays small");
		// old and broken files
		Files.writeString(f, "{\"spots\":{\"minecraft:overworld|minecraft:clay|0|4|0\":{\"n\":3,\"at\":[\"1 64 2\",\"rubbish\"]},\"bad\":{},\"a|b|0|0|0\":null}}");
		same(1, new WorldMemory(f).near(W, "minecraft:clay", new Cell(0, 64, 0), 20, 9).size(), "missing fields are fine");
		Files.writeString(f, "{nonsense");
		same(0, new WorldMemory(f).size(), "a broken file starts anew");

		// trips
		Cell home = new Cell(0, 64, 0);
		var places = List.of(at("sand", 60, 0, 40), at("clay", 64, 4, 10), at("log", -50, 0, 30), at("log", 62, -6, 8), at("sand", 400, 0, 500));
		var t = TripPlan.plan(Map.of("sand", 20), Map.of(), places, home, home, 5, k -> 1, 600, 5);
		same(1, t.stops().size(), "one stop");
		same(Map.of("sand", 20), t.stops().getFirst().take(), "only what is needed");
		near(12 + 4 + 20 + 12, t.seconds(), 1, "there, dig, back");
		t = TripPlan.plan(Map.of("sand", 20), Map.of("clay", 6, "log", 20), places, home, home, 5, k -> 1, 600, 5);
		same(1, t.stops().size(), "what lies there is taken along, no way of its own for the rest");
		same(Map.of("sand", 20, "clay", 6, "log", 8), t.stops().getFirst().take(), "clay and some logs from the same place");
		t = TripPlan.plan(Map.of("sand", 20, "log", 30), Map.of(), places, home, home, 5, k -> 1, 600, 5);
		same(Map.of(), t.missing(), "both found");
		that(t.stops().size() == 2, "two stops: " + t);
		t = TripPlan.plan(Map.of("sand", 60, "gold", 1), Map.of(), places, home, home, 5, k -> 1, 100, 5);
		same(Map.of("gold", 1, "sand", 20), t.missing(), "not in the time, and what nobody saw");
		t = TripPlan.plan(Map.of("gold", 1), Map.of("sand", 5), places, home, home, 5, k -> 1, 600, 5);
		same(List.of(), t.stops(), "nothing it is for: no trip");
		// order: a round, not to and fro
		t = TripPlan.plan(Map.of("a", 1, "b", 1, "c", 1), Map.of(), List.of(at("a", 100, 0, 1), at("b", 100, 100, 1), at("c", 0, 100, 1)), home, home, 5, k -> 0, 9999, 5);
		near(400 / 5.0 + 3 * TripPlan.STOP, t.seconds(), .01, "round the square");
		same(new Cell(100, 64, 100), t.stops().get(1).at(), "the far corner in the middle");
		t = TripPlan.plan(Map.of("a", 5), Map.of(), List.of(at("a", 100, 0, 3), at("a", 0, 100, 3), at("a", 0, 0, 0)), home, home, 5, k -> 0, 9999, 1);
		same(1, t.stops().size(), "no more stops than allowed");
		done(WorldTripTest.class);
	}
}
