package blueprint.mod;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Disk;
import blueprint.mod.core.market.*;
import java.util.*;

public final class EconomyTest {
	private static Economy.Task first(String id, int need, double cost, int can, double balance, double perHour, Set<String> cannot) {
		return Economy.plan(Map.of(id, need), Map.of(id, cost / can), Map.of(id, cost), Map.of(id, can), Map.of(), Map.of(), Set.of(), balance, perHour, cannot, true, Set.of()).getFirst();
	}
	public static void main(String[] a) {
		for (String s : List.of("minecraft:dirt", "minecraft:cobblestone", "minecraft:oak_log", "minecraft:dark_oak_planks", "minecraft:stone_brick_slab", "minecraft:spruce_trapdoor", "minecraft:glass", "minecraft:andesite", "minecraft:tuff")) that(Economy.gathered(s), s);
		for (String s : List.of("minecraft:redstone", "minecraft:glowstone", "minecraft:lodestone", "minecraft:grindstone", "minecraft:stonecutter", "minecraft:redstone_torch", "minecraft:tinted_glass", "minecraft:nautilus_shell", "minecraft:end_stone", "minecraft:iron_ingot")) that(!Economy.gathered(s), s);
		// the reported fault: a dear lot of cobblestone that only the balance would have stopped
		same(Economy.Kind.HARVEST, first("minecraft:cobblestone", 640, 90_000, 640, 1_000_000, 0, Set.of()).kind(), "no known income: dig it");
		same(Economy.Kind.HARVEST, first("minecraft:dirt", 64, 500, 64, 1_000_000, 20_000, Set.of()).kind(), "51 s of digging is worth 284, not 500");
		same(Economy.Kind.BUY, first("minecraft:dirt", 64, 200, 64, 1_000_000, 20_000, Set.of()).kind(), "but it is worth 200");
		same(Economy.Kind.BUY, first("minecraft:oak_log", 64, 900, 64, 1_000_000, 0, Set.of("minecraft:oak_log")).kind(), "tried and not to be had: bought");
		same(Economy.Kind.BUY, first("minecraft:redstone", 64, 900, 64, 1_000_000, 0, Set.of()).kind(), "redstone is not stone");
		same(Economy.Kind.HARVEST, first("minecraft:redstone", 64, 900, 64, 5_500, 0, Set.of()).kind(), "the reserve stays");
		near(0, Economy.perHour(100_000, 5), 0, "five seconds at the sell screen are no hourly income");
		near(298_755, Economy.perHour(100_000, 1_205), 1, "20 minutes of work and 5 seconds of selling");

		// too little money: surplus goes, one stack where the price is not known, and never what is needed or a tool
		Economy.Scene s = scene(Map.of(RED, 64), 5_100, Map.of(RED, new Quote(RED, List.of(new Lot(64, 900)), 0, 1, true, true, true)));
		s.surplus = new TreeMap<>(Map.of("minecraft:cactus", 500, "minecraft:diamond_pickaxe", 1, RED, 9)); var t = Economy.plan(s).getFirst(); same(Economy.Kind.SELL, t.kind(), ""); same("minecraft:cactus", t.id(), ""); same(64, t.amount(), "one stack to learn the price");
		s.sellUnit = Map.of("minecraft:cactus", 2.0); t = Economy.plan(s).getFirst(); same(500, t.amount(), "known: all"); near(1000, t.cost(), 1e-9, "");
		s.get.past = Map.of("minecraft:cactus", new Past("minecraft:cactus", 10, 10, 10, 6, 4, 2, List.of(), true, 0)); s.listing = true; t = Economy.plan(s).getFirst(); same(Economy.Kind.LIST, t.kind(), "five times the price in the auction house"); same(64, t.amount(), ""); s.unlisted = Set.of("minecraft:cactus"); same(Economy.Kind.SELL, Economy.plan(s).getFirst().kind(), "went wrong there");
		s.sellFailed = Set.of("minecraft:cactus"); same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "no way to sell"); s.get.quotes = Map.of(); s.sellFailed = Set.of(); same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "nothing to buy: nothing is sold");
		// what the missing thing is made of is no surplus, even when the rest for it is not there and nothing can be crafted yet
		String iron = "minecraft:iron_ingot", hop = "minecraft:hopper"; s = scene(Map.of(hop, 10, RED, 64), 5_100, Map.of(RED, new Quote(RED, List.of(new Lot(64, 900)), 0, 1, true, true, true))); s.get.making = id -> id.equals(hop) ? List.of(new Making.Way(Making.How.CRAFT, 1, Map.of(iron, 5, "minecraft:oak_log", 2))) : List.of();
		s.get.stock = Map.of(iron, 30, "minecraft:cactus", 9); s.surplus = Map.of(iron, 30, "minecraft:cactus", 9); s.sellUnit = Map.of(iron, 50.0, "minecraft:cactus", 1.0); t = Economy.plan(s).getFirst(); same(Economy.Kind.SELL, t.kind(), ""); same("minecraft:cactus", t.id(), "the iron is for the hoppers");
		s.get.stock = Map.of(iron, 80); s.surplus = Map.of(iron, 80); t = Economy.plan(s).getFirst(); same(iron, t.id(), "more than they take"); same(30, t.amount(), "only what is over");
		// the player's limit for the build
		s = scene(Map.of(RED, 128), 50_000, Map.of(RED, new Quote(RED, List.of(new Lot(64, 900), new Lot(64, 901)), 0, 1, true, true, true))); s.surplus = Map.of("minecraft:cactus", 500); s.sellUnit = Map.of("minecraft:cactus", 2.0); s.cap = 1_000; t = Economy.plan(s).getFirst(); same(Economy.Kind.BUY, t.kind(), "within the limit"); same(64, t.amount(), "one lot fits the limit"); s.cap = 100; same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "used up: nothing is bought, and selling would not help"); s.balance = 5_050; same(Economy.Kind.SELL, Economy.plan(s).getFirst().kind(), "too little money and a limit: money is what lacks first");
		// a part of it is affordable
		s = scene(Map.of(RED, 128), 6_000, Map.of(RED, new Quote(RED, List.of(new Lot(64, 900), new Lot(64, 901)), 0, 1, true, true, true))); t = Economy.plan(s).getFirst(); same(64, t.amount(), "a half now"); near(900, t.cost(), 1e-9, "");
		// dirt could be dug: with too little money for both, what can only be bought is paid first, and nothing goes for dirt while it is owed
		String star = "minecraft:nether_star", dirt = "minecraft:dirt"; var both = Map.of(star, new Quote(star, List.of(new Lot(1, 900)), 0, 1, true, true, true), dirt, new Quote(dirt, List.of(new Lot(640, 200)), 0, 1, true, true, true));
		s = scene(Map.of(star, 1, dirt, 640), 6_000, both); s.get.rate = 10; same(star, Economy.plan(s).getFirst().id(), "the star first");
		s = scene(Map.of(star, 1, dirt, 640), 5_800, both); s.get.rate = 10; t = Economy.plan(s).getFirst(); that(t.kind() != Economy.Kind.BUY, "800 do not pay for the star, so they are kept: " + t);
		s.cap = 500; t = Economy.plan(s).getFirst(); that(t.kind() == Economy.Kind.BUY && t.id().equals(dirt), "the limit never lets it buy the star: nothing to save up for");
		// from the stock
		s = scene(Map.of("minecraft:chest", 3), 0, Map.of()); s.get.making = id -> id.equals("minecraft:chest") ? List.of(new Making.Way(Making.How.CRAFT, 1, Map.of("minecraft:oak_planks", 8))) : List.of(); s.get.stock = Map.of("minecraft:oak_planks", 17); t = Economy.plan(s).getFirst(); same(Economy.Kind.CRAFT, t.kind(), ""); same(2, t.amount(), "planks for two"); same(Map.of("minecraft:oak_planks", 16), t.parts(), "fetched first"); s.get.uncraftable = Set.of("minecraft:chest"); same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "that way is closed");
		// a better pickaxe only for enough rock
		s = scene(Map.of("minecraft:cobblestone", 4_000), 9_000, Map.of()); s.pick = new Economy.Pick("minecraft:diamond_pickaxe", 17, 11, 3_000); t = Economy.plan(s).getFirst(); same(Economy.Kind.UPGRADE, t.kind(), "20 minutes saved"); near(3_000, t.cost(), 0, "bought"); s.get.missing = Map.of("minecraft:cobblestone", 300); same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "90 s are not worth it"); s.get.missing = Map.of("minecraft:oak_log", 4_000); same(Economy.Kind.HARVEST, Economy.plan(s).getFirst().kind(), "no rock in it");
		same(0, Economy.plan(scene(Map.of(RED, 0), 9_000, Map.of())).size(), "nothing missing");

		Tries q = new Tries(); same(Tries.Next.GO_ON, q.hand(RED, 0), ""); same(Tries.Next.LOOK_FOR_PRICE, q.hand(RED, 0), "twice"); same(Tries.Next.GO_ON, q.hand(RED, 0), ""); same(Tries.Next.GIVE_UP, q.hand(RED, 0), "and twice again"); q = new Tries(); q.lost(RED); q.hand(RED, 0); same(Tries.Next.GIVE_UP, q.hand(RED, 0), "paid for once: no price is asked again"); that(q.why(RED).contains("never came"), q.why(RED));
		that(q.mayScan(), "never looked"); q.scanned(); that(!q.mayScan(), "not twice in a row"); q.bought(RED); that(q.mayScan(), "after some work"); same(q.blocked, Disk.GSON.fromJson(Disk.GSON.toJson(q), Tries.class).blocked, "kept in a file"); that(Disk.GSON.fromJson("{}", Tries.class).cannot.isEmpty(), "an old file");
		runs();
		done(EconomyTest.class);
	}
	private static final String RED = "minecraft:redstone";
	private static Economy.Scene scene(Map<String, Integer> missing, double balance, Map<String, Quote> quotes) { Economy.Scene s = new Economy.Scene(); s.get.missing = missing; s.balance = balance; s.get.quotes = quotes; return s; }

	/** Whole errands against a world in which anything can fail at any time: it always comes to an end, never touches the reserve, never pays again for what did not come. */
	private static void runs() {
		String[] all = {"minecraft:cobblestone", "minecraft:oak_log", "minecraft:chest", RED, "minecraft:iron_ingot", "minecraft:hopper", "minecraft:nether_star", "minecraft:glass"};
		Making book = id -> switch (id) { case "minecraft:chest" -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of("minecraft:oak_planks", 8))); case "minecraft:oak_planks" -> List.of(new Making.Way(Making.How.CRAFT, 4, Map.of("minecraft:oak_log", 1))); case "minecraft:hopper" -> List.of(new Making.Way(Making.How.CRAFT, 1, Map.of("minecraft:iron_ingot", 5, "minecraft:chest", 1))); case "minecraft:glass" -> List.of(new Making.Way(Making.How.SMELT, 1, Map.of("minecraft:sand", 1))); case "minecraft:iron_ingot" -> List.of(new Making.Way(Making.How.SMELT, 1, Map.of("minecraft:raw_iron", 1))); default -> List.of(); };
		int finished = 0, gaveUp = 0, longest = 0; Map<Economy.Kind, Integer> kinds = new TreeMap<>();
		for (int seed = 0; seed < 400; seed++) {
			Random r = new Random(seed); double luck = r.nextDouble(); Tries tries = new Tries(); double balance = 5_000 + r.nextInt(40_000), rate = r.nextBoolean() ? 0 : r.nextInt(40);
			Map<String, Integer> need = new TreeMap<>(), have = new TreeMap<>(), junk = new TreeMap<>(Map.of("minecraft:cactus", r.nextInt(900), "minecraft:bone", r.nextInt(300))); for (String id : all) if (r.nextInt(3) == 0) need.put(id, 1 + r.nextInt(300)); have.put("minecraft:iron_ingot", r.nextInt(90));
			Map<String, Quote> quotes = new HashMap<>(); Map<String, Double> sell = new HashMap<>(); int steps = 0; boolean over = false;
			while (true) {
				Map<String, Integer> miss = new TreeMap<>(); need.forEach((id, n) -> { int m = n - have.getOrDefault(id, 0); if (m > 0) miss.put(id, m); }); if (miss.isEmpty()) { finished++; break; }
				that(++steps < 600, "it goes on for ever, seed " + seed + ": " + miss + " " + Disk.GSON.toJson(tries));
				if (steps == 1 || steps % 40 == 0 && tries.mayScan()) { tries.scanned(); for (String id : all) { quotes.remove(id); if (r.nextInt(3) > 0) quotes.put(id, market(id, r)); } }
				Economy.Scene s = scene(miss, balance, quotes); s.get.stock = Surplus.spare(have, need, id -> 0); s.get.making = book; s.get.rate = rate; s.get.cannot = tries.cannot; s.get.blocked = tries.blocked; s.get.uncraftable = tries.uncraftable; s.surplus = junk; s.sellUnit = sell; s.sellFailed = tries.unsold; s.unlisted = tries.unlisted; s.listing = tries.mayList(); s.get.past = Map.of("minecraft:bone", new Past("minecraft:bone", 9, 9, 9, 9, 3, 3, List.of(), true, 0)); if (!tries.upgraded) s.pick = new Economy.Pick("minecraft:diamond_pickaxe", 17, 11, 500);
				var plan = Economy.plan(s); that(!plan.isEmpty(), "something to do"); var t = plan.getFirst(); kinds.merge(t.kind(), 1, Integer::sum); boolean ok = r.nextDouble() < luck; int n = ok ? 1 + r.nextInt(t.amount()) : 0; if (ok && r.nextBoolean()) n = t.amount();
				switch (t.kind()) {
					case BUY, UPGRADE -> {
						that(t.cost() <= balance - Economy.RESERVE + 1e-6, "within the budget"); that(!tries.blocked.contains(t.id()), "never again what was lost"); if (t.kind() == Economy.Kind.UPGRADE) { tries.upgraded = true; if (ok) balance -= t.cost(); break; }
						if (Times.gathered(t.id(), book) && rate == 0) that(tries.cannot.contains(t.id()), "gathered things are not bought without an income: " + t);
						if (ok) { have.merge(t.id(), n, Integer::sum); balance -= t.cost() * n / t.amount(); tries.bought(t.id()); Quote old = quotes.remove(t.id()); if (r.nextBoolean() && old.lots.size() > 1) quotes.put(t.id(), new Quote(t.id(), old.lots.subList(1, old.lots.size()), 0, 3, true, true, true)); }
						else { quotes.remove(t.id()); if (r.nextInt(4) == 0) { balance -= t.cost(); tries.lost(t.id()); } else tries.unpaid(t.id()); }
					}
					case CRAFT -> { tries.crafted(t.id(), n); if (n > 0) { have.merge(t.id(), n, Integer::sum); t.parts().forEach((id, k) -> have.merge(id, -k, Integer::sum)); } }
					case HARVEST -> { if (t.id().equals("minecraft:nether_star")) n = 0; have.merge(t.id(), n, Integer::sum); var next = tries.hand(t.id(), n); if (next == Tries.Next.LOOK_FOR_PRICE) { quotes.remove(t.id()); if (r.nextBoolean()) quotes.put(t.id(), market(t.id(), r)); } over = next == Tries.Next.GIVE_UP; }
					case SELL -> { tries.sold(t.id(), n > 0); if (n > 0) { double u = 1 + r.nextInt(9); sell.put(t.id(), u); balance += u * n; junk.merge(t.id(), -n, Integer::sum); } }
					case LIST -> { tries.listed(t.id(), n > 0); if (n > 0) junk.merge(t.id(), -t.amount(), Integer::sum); }
				}
				that(balance >= Economy.RESERVE - 1e-6, "the reserve stays"); if (over) { gaveUp++; break; }
			}
			longest = Math.max(longest, steps);
		}
		that(finished > 100 && gaveUp > 50, finished + " finished, " + gaveUp + " given up"); that(kinds.size() == Economy.Kind.values().length, "every kind of task came up: " + kinds); System.out.println("   400 errands: " + finished + " finished, " + gaveUp + " given up, at most " + longest + " steps, " + kinds);
	}
	private static Quote market(String id, Random r) { List<Lot> l = new ArrayList<>(); double base = Times.rough(id) * (2 + r.nextInt(20)); for (int i = 0; i < 1 + r.nextInt(12); i++) { int n = 1 + r.nextInt(64); l.add(new Lot(n, base * n * (.8 + r.nextDouble()))); } return new Quote(id, l, 0, 3, true, true, true); }
}
