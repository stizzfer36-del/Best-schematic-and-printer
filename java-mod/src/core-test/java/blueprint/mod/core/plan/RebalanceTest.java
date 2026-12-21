package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.nio.file.*;
import java.util.*;

/** Which things go to a nearer chest, and that nothing is carried when it does not pay. */
public final class RebalanceTest {
	static final long NOW = 1_000L * 86_400_000, DAY = 86_400_000;
	static final Cell WORK = at(0, 0), NEAR = at(4, 0), FAR = at(40, 0), SIDE = at(0, 6);
	static Cell at(int x, int z) { return new Cell(x, 64, z); }
	static Rebalance.Chest chest(Cell c, Map<String, Integer> m) { return new Rebalance.Chest(c, m, 27); }
	static List<Fetches.Trip> trips(int n, Map<String, Integer> got, long at) { return new ArrayList<>(Collections.nCopies(n, new Fetches.Trip(WORK, got, at))); }
	static Rebalance.Plan plan(List<Fetches.Trip> trips, Set<String> not, int bag, double margin, Rebalance.Chest... c) {
		return Rebalance.plan(WORK, List.of(c), trips, not, i -> i.equals("bucket") ? 16 : 64, bag, margin, NOW, () -> { });
	}

	public static void main(String[] a) throws Exception {
		pays();
		doesNot();
		together();
		room();
		many();
		book();
		done(RebalanceTest.class);
	}
	static void pays() {
		var p = plan(trips(8, Map.of("stone", 128), NOW), Set.of(), 20, 1, chest(NEAR, Map.of("dirt", 64)), chest(FAR, Map.of("stone", 1000, "sand", 640)));
		same(1, p.moves().size(), "one move is enough");
		same(FAR, p.moves().getFirst().from(), "out of the far chest");
		same(NEAR, p.moves().getFirst().to(), "into the near one");
		same(Map.of("stone", 512), p.moves().getFirst().items(), "as much as will be fetched, not all there is, and nothing nobody asks for");
		that(p.saves() > p.costs(), "it saves more than it costs");
	}
	static void doesNot() {
		var far = chest(FAR, Map.of("stone", 640));
		var near = chest(NEAR, Map.of("dirt", 64));
		same(0, plan(trips(2, Map.of("stone", 64), NOW), Set.of(), 20, 1, near, far).moves().size(), "twice says nothing");
		same(0, plan(trips(8, Map.of("stone", 64), NOW - 28 * DAY), Set.of(), 20, 1, near, far).moves().size(), "long ago is not worth the walk");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 20, 50, near, far).moves().size(), "a margin nothing can reach");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of("stone"), 20, 1, near, far).moves().size(), "somebody counts on it");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 0, 1, near, far).moves().size(), "no room in the bag");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 20, 1, far).moves().size(), "only one chest");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 20, 1, chest(NEAR, Map.of("stone", 640)), far).moves().size(), "it lies near already");
		same(0, plan(trips(8, Map.of("glass", 64), NOW), Set.of(), 20, 1, near, far).moves().size(), "there is none of it");
		same(0, plan(trips(20, Map.of("stone", 64), NOW), Set.of(), 20, 1, chest(at(5, 0), Map.of("stone", 640)), chest(at(4, 0), Map.of("dirt", 1))).moves().size(), "a step nearer pays for nothing");
	}
	static void together() {
		var p = plan(trips(8, Map.of("stone", 64, "glass", 32), NOW), Set.of(), 20, 1, chest(NEAR, Map.of()), chest(FAR, Map.of("stone", 640, "glass", 640)));
		same(1, p.moves().size(), "one way for both");
		same(Set.of("stone", "glass"), p.moves().getFirst().items().keySet(), "one of them alone would save nothing");
		p = plan(trips(8, Map.of("stone", 64, "glass", 32), NOW), Set.of("glass"), 20, 1, chest(NEAR, Map.of()), chest(FAR, Map.of("stone", 640, "glass", 640)));
		same(0, p.moves().size(), "with the glass held back the stone may stay too");
		p = plan(trips(10, Map.of("stone", 64, "glass", 32), NOW), Set.of(), 20, 1, chest(NEAR, Map.of()), chest(FAR, Map.of("stone", 640)), chest(at(-40, 0), Map.of("glass", 640)));
		same(2, p.moves().size(), "from two far chests");
		that(p.moves().stream().allMatch(m -> m.to().equals(NEAR)), "both into the near one");
	}
	static void room() {
		var full = chest(NEAR, Map.of("dirt", 27 * 64));
		var p = plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 20, 1, full, chest(SIDE, Map.of()), chest(FAR, Map.of("stone", 640)));
		same(SIDE, p.moves().getFirst().to(), "the nearest is full, the next one has room");
		same(0, plan(trips(8, Map.of("stone", 64), NOW), Set.of(), 20, 1, full, chest(FAR, Map.of("stone", 640))).moves().size(), "no room anywhere near");
		p = plan(trips(8, Map.of("stone", 128), NOW), Set.of(), 20, 1, chest(NEAR, Map.of("dirt", 23 * 64)), chest(FAR, Map.of("stone", 1000)));
		same(Map.of("stone", 192), p.moves().getFirst().items(), "no more than fits, one slot is left alone");
		p = plan(trips(8, Map.of("bucket", 16), NOW), Set.of(), 20, 1, chest(NEAR, Map.of("dirt", 23 * 64)), chest(FAR, Map.of("bucket", 100)));
		same(Map.of("bucket", 48), p.moves().getFirst().items(), "buckets take more slots");
		double small = plan(trips(8, Map.of("stone", 128), NOW), Set.of(), 2, 1, chest(NEAR, Map.of()), chest(FAR, Map.of("stone", 1000))).costs(), big = plan(trips(8, Map.of("stone", 128), NOW), Set.of(), 20, 1, chest(NEAR, Map.of()), chest(FAR, Map.of("stone", 1000))).costs();
		that(small == 0 || small > big, "a small bag walks more than once");
	}
	/** A big store: a short list, in reasonable time, and it can be stopped. */
	static void many() {
		Random r = new Random(5);
		List<Rebalance.Chest> chests = new ArrayList<>();
		for (int k = 0; k < 60; k++) {
			Map<String, Integer> m = new HashMap<>();
			for (int i = 0; i < 6; i++) m.put("item" + r.nextInt(40), 64 + r.nextInt(300));
			chests.add(new Rebalance.Chest(at(r.nextInt(60) - 30, r.nextInt(60) - 30), m, 54));
		}
		List<Fetches.Trip> trips = new ArrayList<>();
		for (int k = 0; k < 64; k++) {
			Map<String, Integer> m = new HashMap<>();
			for (int i = 0; i < 8; i++) m.put("item" + (int) (40 * Math.pow(r.nextDouble(), 2)), 1 + r.nextInt(200));
			trips.add(new Fetches.Trip(at(r.nextInt(8), r.nextInt(8)), m, NOW - k * DAY / 4));
		}
		long began = System.nanoTime();
		var p = Rebalance.plan(WORK, chests, trips, Set.of("item1"), i -> 64, 20, 1, NOW, () -> { });
		double took = (System.nanoTime() - began) / 1e9;
		System.out.println("  " + p.moves().size() + " moves, saves " + Math.round(p.saves()) + " s, costs " + Math.round(p.costs()) + " s, planned in " + Math.round(took * 10) / 10.0 + " s");
		that(p.moves().size() <= 6, "a short list");
		that(p.moves().isEmpty() || p.saves() > p.costs(), "all of it together pays");
		that(p.moves().stream().noneMatch(m -> m.items().containsKey("item1")), "what is held stays");
		that(took < 20, "in reasonable time");
		throwing(IllegalStateException.class, () -> Rebalance.plan(WORK, chests, trips, Set.of(), i -> 64, 20, 1, NOW, () -> { throw new IllegalStateException(); }), "it can be stopped");
	}
	static void book() throws Exception {
		Path f = Files.createTempDirectory("fetches").resolve("fetches.json");
		Fetches b = Fetches.load(f);
		b.save(f);
		that(!Files.exists(f), "nothing to write yet");
		b.add(WORK, Map.of("stone", 64, "bread", -3), NOW);
		b.add(WORK, Map.of("bread", -3), NOW);
		b.save(f);
		Fetches c = Fetches.load(f);
		same(1, c.recent(NOW).size(), "a trip that brought nothing is none");
		same(Map.of("stone", 64), c.recent(NOW).getFirst().got, "what was eaten on the way does not count");
		same(0, c.recent(NOW + 40 * DAY).size(), "forgotten after a month");
		near(.5, Fetches.weight(c.recent(NOW).getFirst(), NOW + 7 * DAY), 1e-9, "half after a week");
		for (int i = 0; i < 100; i++) c.add(WORK, Map.of("stone", 1), NOW);
		same(64, c.recent(NOW).size(), "a small history");
		Files.writeString(f, "{\"trips\":[{\"got\":{\"stone\":3}},{\"work\":\"1 2 3\",\"got\":{\"stone\":3}},{\"work\":\"1 2 3\"},null]}");
		same(0, Fetches.load(f).recent(NOW).size(), "without a date it is from long ago");
		Files.writeString(f, "{}");
		same(0, Fetches.load(f).recent(NOW).size(), "an empty file");
	}
}
