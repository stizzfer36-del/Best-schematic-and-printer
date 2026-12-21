package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.Economy;
import blueprint.mod.core.market.Ledger.Kind;
import blueprint.mod.core.run.Meter;
import java.util.*;

public final class NetIncomeTest {
	static final String RAIL = "minecraft:rail", IRON = "minecraft:iron_ingot", STICK = "minecraft:stick", SAND = "minecraft:sand", CAKE = "minecraft:cake", MILK = "minecraft:milk_bucket", BUCKET = "minecraft:bucket", GLASS = "minecraft:tinted_glass", SHARD = "minecraft:amethyst_shard", BLOCK = "minecraft:iron_block";
	static final long H = 3_600_000;
	static Quote quote(String id, Lot... l) { return new Quote(id, List.of(l), 0, 3, true, true, true); }
	static Past past(double low, int listings, Past.Bid... b) { return new Past("x", low, low, low, listings, 3, 3, List.of(b), true, 0); }
	static Demand demand(double perHour, double chance) { return new Demand() { @Override public double perHour(String id) { return perHour; } @Override public double chance(String id, double each, int amount, double hours) { return chance; } }; }
	static final Making BOOK = id -> switch (id) {
		case RAIL -> List.of(new Making.Way(Making.How.CRAFT, 16, Map.of(IRON, 6, STICK, 1)));
		case CAKE -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(MILK, 3)));
		// two ways to one thing: one from shards, one that gives nine
		case GLASS -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(SHARD, 1)), new Making.Way(Making.How.CRAFT, 9, Map.of(BLOCK, 1)));
		default -> List.of();
	};
	static Economy.Scene scene(Map<String, Integer> missing, Quote... q) { Economy.Scene s = new Economy.Scene(); s.balance = 1e6; s.get.missing = missing; s.get.making = BOOK; Map<String, Quote> m = new HashMap<>(); for (Quote x : q) m.put(x.item, x); s.get.quotes = m; return s; }
	static String first(Economy.Scene s) { var t = Economy.plan(s).getFirst(); return t.kind() + " " + t.id().substring(10); }

	public static void main(String[] a) {
		net();
		choices();
		income();
		done(NetIncomeTest.class);
	}
	private static void net() {
		Net n = new Net(); near(0, n.worth(RAIL, 15), 0, "nothing is known: worth nothing"); near(0, Net.NONE.worth(Map.of(RAIL, 15)), 0, "");
		n = new Net();
		n.shop = Map.of(RAIL, 4.0); near(60, n.worth(RAIL, 15), 1e-9, "the shop takes them all"); that(n.counts(RAIL) && !n.counts(IRON), ""); near(0, n.worth(RAIL, -3), 0, "none left");
		n = new Net(); n.shop = Map.of(RAIL, 4.0); n.shut = Set.of(RAIL); near(0, n.worth(RAIL, 15), 0, "no longer taken"); n = new Net(); n.shop = Map.of(RAIL, 4.0); n.sellable = id -> false; near(0, n.worth(RAIL, 15), 0, "never sold");
		n = new Net(); n.past = Map.of(RAIL, past(10, 5)); near(0, n.worth(RAIL, 15), 0, "no listings here"); n = new Net(); n.past = Map.of(RAIL, past(10, 5)); n.listing = true; near(9.8 * 15 * .95 * .8, n.worth(RAIL, 15), 1e-9, "a listing, after fees, by its chance"); near(n.worth(RAIL, 64), n.worth(RAIL, 640), 1e-9, "one stack at a time");
		n = new Net(); n.past = Map.of(RAIL, past(10, 5)); n.listing = true; n.demand = demand(1, .1); near(9.8 * 15 * .95 * .1, n.worth(RAIL, 15), 1e-9, "others hardly buy it"); n = new Net(); n.past = Map.of(RAIL, past(10, 5)); n.listing = true; n.unlisted = Set.of(RAIL); near(0, n.worth(RAIL, 15), 0, "must not be listed");
		n = new Net(); n.later = Map.of(RAIL, 10); near(0, n.worth(RAIL, 15), 0, "needed, but no price is known"); n = new Net(); n.later = Map.of(RAIL, 10); n.quotes = Map.of(RAIL, quote(RAIL, new Lot(1, 30))); n.shop = Map.of(RAIL, 4.0); near(10 * 30 + 5 * 4, n.worth(RAIL, 15), 1e-9, "ten need not be bought later, five are sold");
		n = new Net(); n.later = Map.of(SAND, 10); n.times = new Times(null); near(0, n.worth(SAND, 10), 0, "time without an income is no money"); n = new Net(); n.later = Map.of(SAND, 10); n.times = new Times(null); n.rate = 5; near(10 * new Times(null).work(SAND, 1) * 5, n.worth(SAND, 20), 1e-9, "ten need not be dug");
		near(40, Net.cost(100, 60), 1e-9, ""); near(10, Net.cost(100, 1e6), 1e-9, "never for nothing"); near(100, Net.cost(100, -5), 1e-9, ""); near(0, Net.cost(0, 50), 0, "");
		same(54, new Depth(List.of(new Lot(64, 640)), 100).over(10), "the rest of the stack"); same(0, new Depth(List.of(new Lot(64, 640)), 100).over(64), ""); same(0, new Depth(List.of(new Lot(64, 640)), 100).over(65), "not so many there"); Depth d = new Depth(List.of(new Lot(64, 640), new Lot(5, 40), new Lot(3, 90)), 100); for (int q = 1; q <= d.reach(); q++) same(d.fill(q).got() - q, d.over(q), "the same as the lots say, " + q);
	}
	private static void choices() {
		// one rail: ready for 60, or 16 of them out of iron for 90
		Quote[] rail = {quote(RAIL, new Lot(1, 60)), quote(IRON, new Lot(6, 90))};
		same("BUY rail", first(scene(Map.of(RAIL, 1), rail)), "nothing is known of the other fifteen");
		var s = scene(Map.of(RAIL, 1), rail); s.sellUnit = Map.of(RAIL, 4.0); same("BUY iron_ingot", first(s), "they bring 60"); that(Economy.plan(s).getFirst().why().contains("left over is worth 60"), "and it says so: " + Economy.plan(s).getFirst().why());
		s = scene(Map.of(RAIL, 1), rail); s.later = Map.of(RAIL, 15); same("BUY iron_ingot", first(s), "a later build needs them"); s.later = Map.of(IRON, 15); same("BUY rail", first(s), "that does not help");
		s = scene(Map.of(RAIL, 16), rail); s.sellUnit = Map.of(RAIL, 4.0); s.balance = 5_050; that(Economy.plan(s).stream().noneMatch(t -> t.kind() == Economy.Kind.BUY && t.cost() > 50), "what it will bring later is no money now");
		// two recipes for the same thing
		Quote[] glass = {quote(SHARD, new Lot(1, 50)), quote(BLOCK, new Lot(1, 100))};
		same("BUY amethyst_shard", first(scene(Map.of(GLASS, 1), glass)), "the cheaper way"); s = scene(Map.of(GLASS, 1), glass); s.sellUnit = Map.of(GLASS, 9.0); same("BUY iron_block", first(s), "eight more to sell"); s = scene(Map.of(GLASS, 1), glass); s.sellUnit = Map.of(GLASS, 9.0); s.sellFailed = Set.of(GLASS); same("BUY amethyst_shard", first(s), "which nobody takes");
		// the empty buckets come back
		s = scene(Map.of(CAKE, 1), quote(CAKE, new Lot(1, 250)), quote(MILK, new Lot(3, 300))); same("BUY cake", first(s), ""); s.later = Map.of(BUCKET, 3); s.get.past = Map.of(BUCKET, past(40, 5)); same("BUY milk_bucket", first(s), "three buckets for later");
		// the rest of a stack that is bought ready
		s = scene(Map.of(GLASS, 1), quote(GLASS, new Lot(64, 200)), quote(SHARD, new Lot(1, 100))); same("BUY amethyst_shard", first(s), ""); s.sellUnit = Map.of(GLASS, 3.0); same("BUY tinted_glass", first(s), "63 of the stack are sold again");
		// what costs only time as long as no income is known stays as it was
		s = scene(Map.of(SAND, 10), quote(SAND, new Lot(64, 100))); s.sellUnit = Map.of(SAND, 50.0); same("HARVEST sand", first(s), "dug, not bought to sell the rest");
		// still quick for a whole farm's bill
		Map<String, Integer> big = new TreeMap<>(); List<Quote> q = new ArrayList<>(); Map<String, Double> sell = new HashMap<>(); Random r = new Random(5);
		for (int i = 0; i < 80; i++) { String id = "minecraft:thing_" + i, in = "minecraft:part_" + i; big.put(id, 15_000); sell.put(id, 1.0); sell.put(in, 1.0); Lot[] x = new Lot[90], y = new Lot[90]; for (int k = 0; k < 90; k++) { x[k] = new Lot(64, 100 + r.nextInt(900)); y[k] = new Lot(64, 50 + r.nextInt(900)); } q.add(quote(id, x)); q.add(quote(in, y)); }
		s = scene(big, q.toArray(Quote[]::new)); s.balance = 1e7; s.sellUnit = sell; s.get.making = id -> id.contains("thing_") ? List.of(new Making.Way(Making.How.CRAFT, 3, Map.of(id.replace("thing", "part"), 2))) : List.of(); long t0 = System.nanoTime(); Economy.plan(s); long ms = (System.nanoTime() - t0) / 1_000_000; that(ms < 8000, "80 things made or bought: " + ms + " ms"); System.out.println("   planned in " + ms + " ms");
	}

	private static Income.Report of(Ledger l, long since, Meter m, Demand d) { return Income.of(l.all(), since, m, d); }
	private static void income() {
		Ledger l = new Ledger(null); same(0, of(l, 0, null, null).lines().size(), "an empty book"); same(1, Income.text(of(l, 0, null, null), 5).size(), "says so");
		// an hour of digging for 1000, a quarter sold in 6 minutes
		l.add(0, Kind.GATHER, SAND, 1000, 0, "", "w", 3600, ""); var r = of(l, 0, null, null); same(0, r.lines().size(), "nothing sold: no income"); that(Double.isNaN(r.perHour()), "");
		l.add(H, Kind.SELL, SAND, -250, 500, "", "w", 360, "/sell"); r = of(l, 0, null, Demand.UNKNOWN); var x = r.lines().getFirst(); same(1, r.lines().size(), ""); same("gather", x.way(), ""); same(250, x.sold(), ""); same(750, x.unsold(), "named, not counted"); near(.35, x.hours(), 1e-9, "a quarter of the hour and the sale"); near(500 / .35, x.perHour(), 1e-6, ""); near(x.perHour(), x.lasting(), 0, "no demand known"); that(x.whole(), "");
		near(500 / .35, r.perHour(), 1e-6, "all together"); l.add(H, Kind.BALANCE, "", 0, 9e9, "", "", 0, ""); near(500, of(l, 0, null, null).money(), 0, "a balance is no income");
		x = of(l, 0, null, demand(100, .5)).lines().getFirst(); near(200, x.lasting(), 1e-9, "100 an hour are bought, 2 each"); x = of(l, 0, null, demand(1e6, .5)).lines().getFirst(); near(x.perHour(), x.lasting(), 0, "they buy more than it makes");
		same(0, of(l, H + 1, null, null).lines().size(), "sold before that"); l.add(3 * H, Kind.SELL, SAND, -750, 1500, "", "w", 1080, "/sell"); x = of(l, 2 * H, null, null).lines().getFirst(); near(.75 + .3, x.hours(), 1e-9, "the digging of these pieces was earlier, it counts all the same"); same(0, x.unsold(), "");
		// bought parts, crafted, listed: money and time go along
		l = new Ledger(null); l.add(0, Kind.BUY, IRON, 12, -240, "a", "w", 60, ""); l.add(1, Kind.GATHER, STICK, 4, 0, "", "w", 40, ""); l.add(2, Kind.CRAFT, RAIL, 16, 0, "", "w", 100, "from stock: {minecraft:iron_ingot=6, minecraft:stick=1}"); l.add(3, Kind.LIST, RAIL, -16, 0, "", "market", 20, "listed for 400"); l.add(4, Kind.BUY, "minecraft:stone", 9, -77, "b", "w", 5, "");
		same(0, of(l, 0, null, null).lines().size(), "up for sale is not sold"); near(317, of(l, 0, null, null).other(), 1e-9, "money for other things");
		l.add(5 * H, Kind.LIST, RAIL, 16, 0, "listing-3-minecraft:rail", "market", 0, "this listing is over"); l.add(5 * H, Kind.SELL, RAIL, -16, 380, "listing-3-minecraft:rail", "market", 5 * 3600, "from the auction house"); r = of(l, 0, null, null); x = r.lines().getFirst();
		same("make", x.way(), ""); near(120, x.spent(), 1e-9, "six iron"); near(260, x.net(), 1e-9, ""); near((30 + 10 + 100 + 20) / 3600., x.hours(), 1e-9, "five hours in the auction house are no work"); near(5, x.waited(), 1e-9, "but told"); near(260 / x.hours(), x.perHour(), 1e-6, ""); near(197, r.other(), 1e-9, "the other six iron and the stone"); that(Income.text(r, 5).get(1).startsWith("make rail: 16 sold in 1 for 260"), Income.text(r, 5).toString());
		// losses and fees
		l = new Ledger(null); l.add(0, Kind.BUY, IRON, 10, -100, "a", "", 10, ""); l.add(1, Kind.LOSS, IRON, 0, -50, "c", "", 0, "paid for, nothing came"); l.add(2, Kind.LOSS, IRON, -5, 0, "", "", 30, "went into /sell and brought nothing"); l.add(3, Kind.FEE, IRON, 0, -7, "", "", 0, ""); l.add(4, Kind.SELL, IRON, -5, 100, "", "", 20, "/sell"); x = of(l, 0, null, null).lines().getFirst(); near(157, x.spent(), 1e-9, "all of it has to be earned back"); near(60 / 3600., x.hours(), 1e-9, ""); that(x.perHour() < 0, "a loss"); near(x.perHour(), x.lasting(), 0, "");
		// pieces that are not in the book
		l = new Ledger(null); l.add(0, Kind.SELL, SAND, -100, 50, "p", "", 0, ""); x = of(l, 0, null, null).lines().getFirst(); that(!x.whole() && Double.isNaN(x.perHour()), "nobody knows how long it took"); that(Income.text(of(l, 0, null, null), 5).get(1).contains("time not known"), ""); Meter m = new Meter(null); m.add("craft", SAND, true, 100, 1, 0, 0); that(!of(l, 0, m, null).lines().getFirst().whole(), "crafting says nothing about where the parts came from"); m.add("gather", SAND, true, 100, 360, 0, 0); x = of(l, 0, m, null).lines().getFirst(); that(x.whole(), "measured"); near(500, x.perHour(), 1e-6, "");
		l.add(1, Kind.GATHER, IRON, 10, 0, "", "", 3600, ""); l.add(2, Kind.SELL, IRON, -10, 10, "", "", 0, ""); r = of(l, 0, m, null); same(SAND, r.lines().getFirst().item(), "the best first"); near(60 / 1.1, r.perHour(), 1e-6, "all the money by all the time"); l.add(3, Kind.CRAFT, RAIL, 1, 0, "", "", 0, ""); l.add(4, Kind.SELL, RAIL, -1, 9e6, "", "", 1, ""); r = of(l, 0, m, null); same(RAIL, r.lines().getLast().item(), "last: its time is not known"); near(60 / 1.1, r.perHour(), 1e-6, "and it does not spoil the sum"); that(Income.text(r, 5).getLast().contains("at most"), "said");
		// an old book, and lines without anything
		l.add(new Ledger.Entry(9, Kind.SELL, null, 0, Double.NaN, null, null, Double.NaN, null)); l.add(new Ledger.Entry(9, Kind.CRAFT, IRON, 1, 0, null, null, 0, null)); that(of(l, 0, m, Demand.UNKNOWN).lines().size() == 3, "stays the same");
	}
}
