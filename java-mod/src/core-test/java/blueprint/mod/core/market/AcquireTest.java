package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.run.Meter;
import java.util.*;

public final class AcquireTest {
	static final String HOP = "minecraft:hopper", IRON = "minecraft:iron_ingot", CHEST = "minecraft:chest", PLANK = "minecraft:oak_planks", LOG = "minecraft:oak_log", RAW = "minecraft:raw_iron", COBBLE = "minecraft:cobblestone", COAL = "minecraft:coal", REDSTONE = "minecraft:redstone";
	static final Making BOOK = id -> switch (id) {
		case HOP -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(IRON, 5, CHEST, 1)));
		case CHEST -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(PLANK, 8)));
		case PLANK -> List.of(new Making.Way(Making.How.CRAFT, 4, Map.of(LOG, 1)));
		case IRON -> List.of(new Making.Way(Making.How.SMELT, 1, Map.of(RAW, 1)), new Making.Way(Making.How.CRAFT, 9, Map.of("minecraft:iron_block", 1)));
		case "minecraft:iron_block" -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(IRON, 9)));
		default -> List.of();
	};
	static Quote quote(String id, Lot... l) { return new Quote(id, List.of(l), 0, 3, true, true, true); }
	static Acquire.Scene scene(Map<String, Integer> missing, double budget, double rate, Quote... q) { Acquire.Scene s = new Acquire.Scene(); s.missing = missing; s.budget = budget; s.rate = rate; s.making = BOOK; Map<String, Quote> m = new HashMap<>(); for (Quote x : q) m.put(x.item, x); s.quotes = m; return s; }
	static Acquire.Buy first(Acquire.Scene s) { var l = new Acquire(s).buys(); return l.isEmpty() ? null : l.getFirst(); }

	static Set<String> withoutBlock(Map<String, Integer> m) { Set<String> s = new TreeSet<>(m.keySet()); s.remove("minecraft:iron_block"); return s; }
	public static void main(String[] a) {
		// 37: the finished hopper against five iron and a chest that costs only wood
		var b = first(scene(Map.of(HOP, 10), 1e6, 0, quote(HOP, new Lot(10, 20_000)), quote(IRON, new Lot(64, 1280))));
		same(IRON, b.item(), "the iron is the dear part, the rest is wood"); same(50, b.n(), "five for each"); same(HOP, b.forItem(), "for the hoppers"); near(1280, b.cost(), 1e-9, "the whole stack goes");
		b = first(scene(Map.of(HOP, 10), 1e6, 0, quote(HOP, new Lot(10, 900)), quote(IRON, new Lot(64, 1280))));
		same(HOP, b.item(), "finished ones for less than the iron alone"); same(10, b.n(), "all");
		b = first(scene(Map.of(HOP, 10), 1e6, 0, quote(HOP, new Lot(10, 20_000))));
		same(HOP, b.item(), "no iron for sale and none measured: bought ready");
		// 33: the cheap ones ready, the rest from iron
		var l = new Acquire(scene(Map.of(HOP, 10), 1e6, 0, quote(HOP, new Lot(4, 200), new Lot(6, 12_000)), quote(IRON, new Lot(30, 900), new Lot(20, 600)))).buys();
		same(2, l.size(), "two purchases " + l); that(l.stream().anyMatch(x -> x.item().equals(HOP) && x.n() == 4 && x.cost() == 200), "four ready hoppers"); that(l.stream().anyMatch(x -> x.item().equals(IRON) && x.n() == 30), "iron for six");
		// 33: no more than there is money for
		b = first(scene(Map.of(REDSTONE, 128), 1_000, 0, quote(REDSTONE, new Lot(64, 900), new Lot(64, 950)))); same(64, b.n(), "one stack is affordable"); near(900, b.cost(), 1e-9, "the cheaper one");
		var acq = new Acquire(scene(Map.of(REDSTONE, 128), 1_000, 0, quote(REDSTONE, new Lot(64, 900), new Lot(64, 950)))); near(850, acq.lacks(), 1e-6, "and what the other would take more");
		same(null, first(scene(Map.of(REDSTONE, 64), 500, 0, quote(REDSTONE, new Lot(64, 900)))), "too dear"); that(Double.isNaN(new Acquire(scene(Map.of(REDSTONE, 64), 5000, 0)).lacks()), "nothing for sale: money is not what is missing");
		// 32: what the next step waits for comes first, also as an ingredient
		var s = scene(new TreeMap<>(Map.of(REDSTONE, 64, HOP, 1)), 1e6, 0, quote(REDSTONE, new Lot(64, 1)), quote(HOP, new Lot(1, 90_000)), quote(IRON, new Lot(5, 500))); same(REDSTONE, first(s).item(), "more time for the money"); s.urgent = Set.of(HOP); same(IRON, first(s).item(), "but the hopper is what the next step waits for");
		// what lies there is used and not bought again
		s = scene(Map.of(HOP, 2), 1e6, 0, quote(IRON, new Lot(64, 640))); s.stock = Map.of(IRON, 6); same(4, first(s).n(), "six of ten are there"); s.stock = Map.of(IRON, 10); same(null, first(s), "nothing to buy");
		same(null, new Acquire(s).atHand(HOP, 2), "the wood is still missing"); s.stock = Map.of(IRON, 12, LOG, 3); var h = new Acquire(s).atHand(HOP, 2); same(1, h.getKey(), "wood for one chest"); same(Map.of(IRON, 5, LOG, 2), h.getValue(), "taken from the stock");
		s.stock = Map.of(IRON, 12, PLANK, 8, LOG, 2); h = new Acquire(s).atHand(HOP, 5); same(2, h.getKey(), "iron for two"); same(Map.of(IRON, 10, LOG, 2, PLANK, 8), h.getValue(), "planks first, then logs");
		s.stock = Map.of(RAW, 9, COAL, 1); h = new Acquire(s).atHand(IRON, 20); same(8, h.getKey(), "one coal smelts eight"); s.uncraftable = Set.of(IRON); same(null, new Acquire(s).atHand(IRON, 20), "it went wrong before");
		// coal for the furnace: each piece at the price it has on top of the coal that is in the bill already, and it is a purchase like any other
		Making lamp = id -> id.equals("minecraft:lamp") ? List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(COAL, 8, IRON, 8))) : id.equals(IRON) ? List.of(new Making.Way(Making.How.SMELT, 1, Map.of(RAW, 1))) : List.of();
		s = scene(Map.of("minecraft:lamp", 1), 1e6, 100, quote(COAL, new Lot(8, 80), new Lot(1, 5_000)), quote(RAW, new Lot(8, 80))); s.making = lamp; l = new Acquire(s).buys(); same(8, l.stream().filter(x -> x.item().equals(COAL)).mapToInt(Acquire.Buy::n).sum(), "the ninth is far too dear: " + l);
		s.quotes = Map.of(COAL, quote(COAL, new Lot(9, 90)), RAW, quote(RAW, new Lot(8, 80))); l = new Acquire(s).buys(); same(9, l.stream().filter(x -> x.item().equals(COAL)).mapToInt(Acquire.Buy::n).sum(), "nine in one lot: " + l);
		Making only = id -> id.equals(IRON) ? List.of(new Making.Way(Making.How.SMELT, 1, Map.of(RAW, 1))) : List.of();
		s = scene(Map.of(IRON, 8), 1e6, 100, quote(COAL, new Lot(1, 1))); s.making = only; s.stock = Map.of(RAW, 8); s.times = new Times(new Meter(null)); same(null, first(s), "one piece of coal is not worth a purchase of its own"); s.times = s.times.withTrips(45, 12, 1728); same(COAL, first(s).item(), "but it saves going out");
		// the same ingredient for two things is one purchase
		Making two = id -> id.equals("minecraft:anvil_part") ? List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(IRON, 3))) : BOOK.ways(id);
		s = scene(new TreeMap<>(Map.of(HOP, 2, "minecraft:anvil_part", 2)), 1e6, 0, quote(IRON, new Lot(64, 640))); s.making = two; l = new Acquire(s).buys(); same(1, l.size(), "one purchase"); same(16, l.getFirst().n(), "for both");

		// what plain tools give is bought only by the measured income
		same(null, first(scene(Map.of(COBBLE, 640), 1e6, 0, quote(COBBLE, new Lot(640, 5)))), "no income known: not even cheap"); same(null, first(scene(Map.of(CHEST, 5), 1e6, 0, quote(CHEST, new Lot(5, 50)), quote(PLANK, new Lot(64, 1)))), "a chest is only wood, and its planks are not bought either");
		b = first(scene(Map.of(COBBLE, 640), 1e6, 10, quote(COBBLE, new Lot(320, 2000), new Lot(320, 4000)))); same(320, b.n(), "448 s at 10 are worth the first half only");
		// 39: with the way there and back the same lot is worth it
		s = scene(Map.of(COBBLE, 64), 1e6, 10, quote(COBBLE, new Lot(64, 700))); same(null, first(s), "45 s of digging for 700"); s.times = new Times(null).withTrips(45, 12, 1728); same(64, first(s).n(), "but the trip is saved as well"); s.quotes = Map.of(COBBLE, quote(COBBLE, new Lot(32, 350), new Lot(32, 700))); same(null, first(s), "half of it saves no trip");
		// tried and not to be had
		s = scene(Map.of(COBBLE, 64), 1e6, 0, quote(COBBLE, new Lot(64, 700))); s.cannot = Set.of(COBBLE); same(64, first(s).n(), "bought after all"); s.blocked = Set.of(COBBLE); same(null, first(s), "never when it was paid for once and did not come");
		// problem 1: a price far above the usual one waits until the other way was tried
		s = scene(Map.of(REDSTONE, 64), 1e6, 0, quote(REDSTONE, new Lot(64, 64_000))); s.past = Map.of(REDSTONE, new Past(REDSTONE, 1000, 1000, 50, 9, 0, Double.NaN, List.of(), true, 0)); same(null, first(s), "twenty times the usual price"); s.cannot = Set.of(REDSTONE); same(64, first(s).n(), "nothing else is left");
		s.cannot = Set.of(); s.past = Map.of(REDSTONE, new Past(REDSTONE, 1000, 1000, 900, 9, 0, Double.NaN, List.of(), true, 0)); same(64, first(s).n(), "the usual price");
		// one good sale makes the hour dear: still no price far above the usual one for a block of stone, unless it could not be got
		s = scene(Map.of(COBBLE, 640), 1e6, 160, quote(COBBLE, new Lot(64, 320), new Lot(576, 28_800))); s.past = Map.of(COBBLE, new Past(COBBLE, 5, 5, 5, 9, 0, Double.NaN, List.of(), true, 0)); same(64, first(s).n(), "five each, not fifty"); s.cannot = Set.of(COBBLE); s.quotes = Map.of(COBBLE, quote(COBBLE, new Lot(640, 32_000))); same(640, first(s).n(), "there is no other way");
		// problem 5: three hours for a little more money before ten seconds
		s = scene(Map.of("minecraft:diamond", 100, "minecraft:clay_ball", 16), 1e6, 0, quote("minecraft:diamond", new Lot(100, 5_000)), quote("minecraft:clay_ball", new Lot(16, 100))); same("minecraft:diamond", first(s).item(), "time saved for the money");
		// 31: the same offer, but nobody knows whether it is the cheapest
		s = scene(new TreeMap<>(Map.of("minecraft:lapis_lazuli", 64, REDSTONE, 64)), 1e6, 0, new Quote("minecraft:lapis_lazuli", List.of(new Lot(64, 640)), 0, 1, false, false, false), quote(REDSTONE, new Lot(64, 700))); same(REDSTONE, first(s).item(), "the surer price first");

		// problem 4: what was measured counts
		Meter m = new Meter(null); for (int i = 0; i < 30; i++) m.add("gather", COBBLE, true, 100, 300, 0, i); Times t = new Times(m); that(t.work(COBBLE, 100) > 200, "three seconds each, not 0.7: " + t.work(COBBLE, 100)); near(70, new Times(null).work(COBBLE, 100), 1e-9, "table"); near(200, t.work(LOG, 100), 1e-9, "nothing is said about wood");
		for (int i = 0; i < 5; i++) m.add("gather", REDSTONE, true, 64, 100, 0, i); t = new Times(m); that(t.measured(REDSTONE) && !t.measured(IRON), "measured"); s = scene(Map.of(REDSTONE, 64), 1e6, 1, quote(REDSTONE, new Lot(64, 900))); same(64, first(s).n(), "not known to be had by hand"); s.times = t; same(null, first(s), "100 s of mining it knows, at 1 a second");
		for (int i = 0; i < 9; i++) m.add("gather", REDSTONE, false, 0, 100, 0, i); that(!new Times(m).measured(REDSTONE), "it stopped working");
		near(57 + 57 + 7, new Times(null).withTrips(45, 12, 1728).gather(COBBLE, 10) + new Times(null).withTrips(45, 12, 1728).ways(1), 1e-9, "each trip once"); near(114, new Times(null).withTrips(45, 12, 1728).ways(1729), 1e-9, "a second load");
		that(Times.gathered(CHEST, BOOK) && !Times.gathered(HOP, BOOK) && !Times.gathered(CHEST), "by the recipe"); that(new Acquire(scene(Map.of(), 0, 0)).hand(CHEST, 10) < 100, "a chest is some logs");
		same(4, Making.yield("minecraft:oak_stairs"), "stairs"); same(6, Making.yield("minecraft:stone_brick_wall"), "walls"); same(1, Making.yield("minecraft:hopper"), "one"); same(16, Making.yield("minecraft:red_stained_glass_pane"), "panes"); same(1, Making.yield("minecraft:iron_trapdoor"), "one"); same(1, Making.yield("minecraft:oak_hanging_sign"), "one, to be safe");
		// what is worth asking a price for
		s = scene(new TreeMap<>(Map.of(HOP, 4, COBBLE, 900, REDSTONE, 7)), 0, 0); same(Set.of(HOP, REDSTONE, IRON, RAW), withoutBlock(Acquire.asks(s, 12)), "not the cobblestone, but the iron"); same(20, Acquire.asks(s, 12).get(IRON), "five for each"); same(2, Acquire.asks(s, 0).size(), "no ingredients"); s.stock = Map.of(IRON, 20); that(!Acquire.asks(s, 12).containsKey(IRON), "there is enough"); s.rate = 5; that(Acquire.asks(s, 0).containsKey(COBBLE), "with an income it may be worth it"); s.blocked = Set.of(REDSTONE); that(!Acquire.asks(s, 0).containsKey(REDSTONE), "never again");
		that(Acquire.uses(List.of(HOP), BOOK).containsAll(Set.of(IRON, CHEST, PLANK, LOG, RAW)) && !Acquire.uses(List.of(CHEST, REDSTONE), BOOK).contains(IRON), "what is still of use, round a circle of recipes too");
		// a whole farm's bill stays quick
		Map<String, Integer> big = new TreeMap<>(); List<Quote> q = new ArrayList<>(); Random r = new Random(5); for (int i = 0; i < 80; i++) { String id = "minecraft:thing_" + i; big.put(id, 15_000); Lot[] lots = new Lot[90]; for (int k = 0; k < 90; k++) lots[k] = new Lot(64, 100 + r.nextInt(900)); q.add(quote(id, lots)); } long t0 = System.nanoTime(); new Acquire(scene(big, 1e7, 5, q.toArray(Quote[]::new))); long ms = (System.nanoTime() - t0) / 1_000_000; that(ms < 4000, "80 things, 90 lots each: " + ms + " ms"); System.out.println("   planned in " + ms + " ms");
		done(AcquireTest.class);
	}
}
