package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import static blueprint.mod.core.plan.SmallBook.*;
import blueprint.mod.core.Cell;
import java.nio.file.*;
import java.util.*;

/** Who may use what, fuel, stations, chests, deliveries and hauls. */
public final class StockTest {
	static Cell at(int x, int z) { return new Cell(x, 64, z); }
	public static void main(String[] a) throws Exception {
		share();
		fuel();
		stations();
		chests();
		delivery();
		haul();
		loadout();
		kit();
		done(StockTest.class);
	}

	static void share() {
		Reserve r = new Reserve();
		r.hold("build", of("oak_planks 500 stick 2"));
		Share s = new Share(of("oak_planks 64 stick 10"), r, "tools");
		same(0, s.free(id("oak_planks"), 64), "the house has all the planks that were there");
		same(4, s.free(id("oak_planks"), 68), "but what the tools got themselves is theirs");
		same(68, s.target(id("oak_planks"), 4), "so many must be in the bag for four free ones");
		same(8, s.free(id("stick"), 10), "two sticks held");
		same(5, s.free(id("coal"), 5), "nobody holds coal");
		same(of("stick 8 coal 5"), s.free(of("stick 10 coal 5 oak_planks 64")), "all at once");
		same(64, new Share(of("oak_planks 64"), r, "build").free(id("oak_planks"), 64), "the owner itself");
		same(of("oak_planks 64"), Share.there(of("oak_planks 500 glass 3"), of("oak_planks 64 dirt 9")), "a build can only hold what is there");
	}

	static void fuel() {
		same(new Fuel.Load(id("coal"), 2), Fuel.choose(9, of("coal 5 oak_planks 64"), null), "coal, two for nine");
		same(new Fuel.Load(id("oak_planks"), 6), Fuel.choose(9, of("coal 1 oak_planks 64 birch_log 64"), null), "not enough coal: planks, not logs");
		same(null, Fuel.choose(9, of("coal 1 oak_planks 5"), null), "neither is enough");
		same(null, Fuel.choose(9, of("crimson_planks 64 cobblestone 64 lava_bucket 1"), null), "does not burn, or would leave its bucket behind");
		same(null, Fuel.choose(8, of("oak_log 64"), id("oak_log")), "what is smelted is not burned");
		same(1, Fuel.pieces(id("charcoal"), 8), "eight on one");
		same(new Fuel.Load(id("coal"), 8), Fuel.choose(64, of("coal 8 coal_block 3"), null), "a full load");
	}

	static void stations() throws Exception {
		Path f = Files.createTempDirectory("s").resolve("stations.json");
		Stations s = new Stations(f);
		s.saw("table", at(10, 0), true, 1);
		s.saw("furnace", at(12, 0), true, 1);
		s.saw("table", at(3, 0), false, 2);
		s.saw("table", at(10, 0), false, 3);
		Stations b = new Stations(f);
		same(2, b.of("table").size(), "kept on disk");
		that(b.of("table").stream().anyMatch(p -> p.at().equals(at(10, 0)) && p.own()), "still its own when it is used again");
		same(at(3, 0), Stations.choose(at(0, 0), b.of("table"), p -> true, false, 20, 24).at(), "the near one");
		same(at(3, 0), Stations.choose(at(0, 0), b.of("table"), p -> true, true, 20, 24).at(), "in reach: before the one in the bag");
		same(null, Stations.choose(at(-20, 0), b.of("table"), p -> true, true, 20, 64).at(), "far away: the one in the bag");
		same(at(10, 0), Stations.choose(at(0, 0), b.of("table"), Stations.Place::own, false, 20, 24).at(), "walking beats making one");
		same(null, Stations.choose(at(0, 0), b.of("table"), p -> false, false, Double.POSITIVE_INFINITY, 24), "none stands and none can be made");
		same(null, Stations.choose(at(100, 0), b.of("table"), p -> true, false, 5, 24).at(), "too far to walk");
		b.gone(at(3, 0));
		same(1, new Stations(f).of("table").size(), "taken away");
	}

	static ChestRoute.Chest chest(int x, int z, String holds) { return new ChestRoute.Chest(at(x, z), holds == null ? null : of(holds)); }
	static List<Cell> stops(ChestRoute.Route r) { return r.stops().stream().map(ChestRoute.Stop::at).toList(); }
	static void chests() throws Exception {
		Cell o = at(0, 0);
		var r = ChestRoute.plan(o, o, List.of(chest(5, 0, "stone 64"), chest(20, 0, "stone 64 glass 64"), chest(6, 0, "dirt 64")), of("stone 32 glass 5"));
		same(List.of(at(20, 0)), stops(r), "one chest has both: only that one");
		same(of("stone 32 glass 5"), r.stops().getFirst().take(), "takes what is missing");
		r = ChestRoute.plan(o, o, List.of(chest(5, 0, "stone 20"), chest(20, 0, "stone 64")), of("stone 100"));
		same(of("stone 16"), r.missing(), "84 of 100");
		same(2, r.stops().size(), "both");
		r = ChestRoute.plan(o, at(30, 0), List.of(chest(25, 0, "a 1"), chest(5, 0, "b 1"), chest(15, 0, "c 1")), of("a 1 b 1 c 1"));
		same(List.of(at(5, 0), at(15, 0), at(25, 0)), stops(r), "along the way to the end");
		r = ChestRoute.plan(o, null, List.of(chest(9, 0, null), chest(4, 0, null), chest(2, 0, "dirt 1")), of("stone 1"));
		same(List.of(at(4, 0), at(9, 0)), r.unknown(), "nobody knows of any: look into the unseen ones, the nearest first");
		that(r.stops().isEmpty() && r.seconds() == 0, "no walk for nothing");
		same(List.of(), stops(ChestRoute.plan(o, o, List.of(chest(1, 1, "stone 5")), of("stone 0"))), "nothing missing");
		List<ChestRoute.Chest> many = new ArrayList<>();
		for (int i = 0; i < 40; i++) many.add(chest(i * 3, i % 5, "stone " + (1 + i) + " k" + i % 7 + " 5"));
		long t = System.nanoTime();
		r = ChestRoute.plan(o, o, many, of("stone 200 k0 5 k3 9 k6 1"));
		that(r.missing().isEmpty(), "forty chests: " + r.missing());
		that(System.nanoTime() - t < 1_000_000_000L, "and quickly");
		// against every order of every set, small cases
		Random rnd = new Random(3);
		for (int n = 0; n < 200; n++) {
			List<ChestRoute.Chest> l = new ArrayList<>();
			for (int i = 0; i < 4; i++) l.add(chest(rnd.nextInt(40), rnd.nextInt(40) + i * 41, "a " + rnd.nextInt(5) + " b " + rnd.nextInt(5)));
			Map<String, Integer> want = of("a " + (1 + rnd.nextInt(8)) + " b " + (1 + rnd.nextInt(8)));
			var got = ChestRoute.plan(o, o, l, want);
			double least = brute(o, o, l, want, new ArrayList<>());
			near(least, got.seconds(), 1e-6, "the shortest round");
		}
		Path f = Files.createTempDirectory("c").resolve("chests.json");
		StoreBook b = new StoreBook(f);
		that(b.saw(at(1, 1), of("stone 5 dirt 0"), 100), "new");
		that(!b.saw(at(1, 1), of("stone 5"), 200), "the same again");
		b.saw(at(2, 1), of("stone 7 glass 1"), 100);
		StoreBook c = new StoreBook(f);
		same(of("stone 5"), c.in(at(1, 1)), "read again");
		same(12, c.total(List.of(at(1, 1), at(2, 1), at(1, 1), at(9, 9))).get(id("stone")), "each chest counted once");
		same(null, c.in(at(9, 9)), "never seen is not empty");
		Files.writeString(f, "{\"chests\":{\"nonsense\":{},\"1 2 3\":{}}}");
		same(Map.of(), new StoreBook(f).in(new Cell(1, 2, 3)), "a file with parts missing still loads");
	}
	static double brute(Cell at, Cell end, List<ChestRoute.Chest> all, Map<String, Integer> want, List<ChestRoute.Chest> been) {
		boolean covered = true;
		for (var e : want.entrySet()) {
			int sum = all.stream().mapToInt(c -> c.holds().getOrDefault(e.getKey(), 0)).sum(), have = been.stream().mapToInt(c -> c.holds().getOrDefault(e.getKey(), 0)).sum();
			covered &= have >= Math.min(sum, e.getValue());
		}
		if (covered) return been.isEmpty() ? 0 : ChestRoute.walk(at, end);
		double least = Double.POSITIVE_INFINITY;
		for (var c : all) if (!been.contains(c)) {
			been.add(c);
			least = Math.min(least, ChestRoute.walk(at, c.at()) + ChestRoute.OPEN + brute(c.at(), end, all, want, been));
			been.removeLast();
		}
		return least;
	}

	static void delivery() {
		Map<String, Integer> stock = Map.of("stone", 300, "glass", 10, "bucket", 5, "dirt", 64);
		Delivery<String> d = new Delivery<>(Map.of("stone", 10), 3, i -> stock.getOrDefault(i, 0), false, i -> i.equals("bucket") ? 1 : 64);
		that(d.next(1, "stone", 60, 0), "fifty more: one slot");
		that(d.next(1, "glass", 4, 0), "a slot of glass");
		that(d.next(2, "stone", 10, 0), "fits in the stack that is taken anyway");
		that(d.next(2, "bucket", 1, 0), "the last slot");
		that(!d.next(3, "dirt", 1, 0), "no room");
		that(d.next(3, "stone", 4, 0), "still in the stack of stone");
		that(!d.next(4, "stone", 1, 0), "75 are one more than fit");
		same(Map.of("stone", 74, "glass", 4, "bucket", 1), d.goal(), "the goal");
		same(List.of("stone", "glass", "bucket"), new ArrayList<>(d.goal().keySet()), "in the order of work");
		same(2, d.whole(), "two sections whole");
		Delivery<String> big = new Delivery<>(Map.of("stone", 10), 3, i -> stock.getOrDefault(i, 0), false, i -> 64);
		that(!big.to("stone", 2000, 1), "2000 do not fit");
		same(Map.of("stone", 138), big.goal(), "but two slots full are brought rather than nothing");
		that(!big.to("glass", 30, 0), "only ten there");
		same(10, big.goal().get("glass"), "those are brought");
		same(0, d.room(), "full");
		d = new Delivery<>(Map.of(), 9, i -> 0, false, i -> 64);
		that(!d.next(1, "sand", 1, 0), "no chest has it");
		same(Integer.MIN_VALUE, d.whole(), "not even the first");
		d = new Delivery<>(Map.of(), 9, i -> 0, true, i -> 64);
		that(d.next(1, "sand", 1, 0) && d.next(1, "sand", 70, 0), "an unseen chest may have it");
		same(7, d.room(), "two slots");
		same(1, d.whole(), "all of it");
		d = new Delivery<>(Map.of(), 3, i -> 640, false, i -> 64);
		that(!d.next(1, "sand", 200, 2) && d.room() == 2, "two slots stay empty");
	}

	static void haul() {
		Reserve r = new Reserve();
		r.hold("farm", of("wheat 30"));
		same(of("wheat 10 stone 60"), Haul.surplus(of("wheat 40 stone 64 dirt 5 glass 3"), of("stone 4 glass 9"), of("dirt 5 wheat 2"), r), "surplus");
		Cell o = at(0, 0), end = at(40, 0);
		List<Haul.Drop> l = List.of(new Haul.Drop(at(30, 1), "a", 10), new Haul.Drop(at(10, 2), "a", 10), new Haul.Drop(at(20, 30), "a", 64), new Haul.Drop(at(15, 0), "junk", 64), new Haul.Drop(at(20, 0), "b", 1));
		same(List.of(at(10, 2), at(20, 0), at(30, 1)), Haul.along(o, end, l, Map.of("a", 64, "b", 5), 8, .5).stream().map(Haul.Drop::at).toList(), "in walking order, not the far one, not the junk");
		same(List.of(at(30, 1)), Haul.along(o, end, l, Map.of("a", 5), 8, .5).stream().map(Haul.Drop::at).toList(), "only what fits");
		same(List.of(), Haul.along(o, end, l, Map.of(), 8, .5), "nothing wanted");
		same(1, Haul.along(o, o, List.of(new Haul.Drop(at(3, 0), "a", 64)), Map.of("a", 64), 8, .5).size(), "there and back");
	}

	static void loadout() {
		var U = Loadout.Use.OTHER;
		List<Loadout.Thing> bag = List.of(new Loadout.Thing("pick", Loadout.Use.PICKAXE, 1, 1), new Loadout.Thing("rail", U, 640, 64), new Loadout.Thing("sand", U, 128, 64), new Loadout.Thing("cobble", Loadout.Use.PLUG, 300, 64), new Loadout.Thing("named", Loadout.Use.SAFE, 1, 1), new Loadout.Thing("bread", Loadout.Use.FOOD, 20, 64));
		var p = Loadout.choose(Loadout.Trip.UNDERGROUND, bag, List.of(new Loadout.Thing("sword", Loadout.Use.WEAPON, 1, 1), new Loadout.Thing("pick", Loadout.Use.PICKAXE, 4, 1)), Map.of("sand", 128), 4);
		same(Map.of("sword", 1, "pick", 1), p.bring(), "a sword and a second pickaxe");
		same(640, p.leave().get("rail"), "the rails stay at home");
		that(!p.leave().containsKey("sand") && !p.leave().containsKey("named") && !p.leave().containsKey("bread") && !p.leave().containsKey("pick"), "what is kept, special, food or tool goes along");
		same(236, p.leave().getOrDefault("cobble", 236), "never below what the trip wants");
		that(p.free() >= 12, "room: " + p.free());
		p = Loadout.choose(Loadout.Trip.SURFACE, bag, List.of(), Map.of(), 20);
		that(p.leave().isEmpty(), "room enough: nothing is moved");
		p = Loadout.choose(Loadout.Trip.FARM, List.of(), List.of(), Map.of(), 36);
		same(Set.of(Loadout.Use.HOE), p.lacking(), "no hoe anywhere");
		p = Loadout.choose(Loadout.Trip.UNDERGROUND, List.of(new Loadout.Thing("pick", Loadout.Use.PICKAXE, 1, 1)), List.of(), Map.of(), 30);
		same(Set.of(), p.lacking(), "one pickaxe will do");
		p = Loadout.choose(Loadout.Trip.UNDERGROUND, List.of(new Loadout.Thing("glass", U, 100, 64)), List.of(), Map.of("glass", 60), 0);
		same(36, p.leave().get("glass"), "the smaller stack goes, 64 stay");
		p = Loadout.choose(Loadout.Trip.UNDERGROUND, List.of(new Loadout.Thing("glass", U, 60, 64)), List.of(), Map.of("glass", 10), 0);
		that(p.leave().isEmpty(), "a part of a stack makes no room");
	}

	static void kit() {
		Kit k = new Kit("cane", of("piston 1 hopper 1 oak_planks 4 bucket 1"));
		SmallBook b = new SmallBook();
		Set<String> lasting = Set.of(id("bucket"));
		same(1, k.bill(5, lasting).get(id("bucket")), "one bucket for all");
		same(5, k.bill(5, lasting).get(id("piston")), "five pistons");
		Map<String, Integer> have = of("iron_ingot 15 redstone 9 cobblestone 64 oak_log 64");
		var c = k.check(4, lasting, have, have, b, SmallBook::effort);
		same(2, c.ready(), "3 + 2 * 6 ingots: two modules");
		same(of("raw_iron 12"), c.missing(), "the iron for the other two");
		same(4, k.check(4, lasting, of("piston 4 hopper 4 oak_planks 16 bucket 1"), Map.of(), b, SmallBook::effort).ready(), "all there");
		same(0, k.check(4, lasting, of(""), of(""), b, SmallBook::effort).ready(), "nothing there");
	}
}
