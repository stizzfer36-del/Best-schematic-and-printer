package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import static blueprint.mod.core.plan.SmallBook.*;
import blueprint.mod.core.plan.Cookbook.At;
import blueprint.mod.core.plan.Kitchen.*;
import java.util.*;

public final class KitchenTest {
	static final SmallBook BOOK = new SmallBook();
	static Plan plan(String goal, String have) { return check(of(goal), of(have), of(have)); }
	static Plan check(Map<String, Integer> goal, Map<String, Integer> have, Map<String, Integer> free) {
		Plan p = Kitchen.plan(goal, have, free, BOOK, SmallBook::effort);
		for (Map<String, Integer> bag : List.of(cook(p, have), act(p, have))) {
			goal.forEach((i, n) -> that(bag.getOrDefault(i, 0) >= n, "goal " + i + " " + n + " reached, got " + bag + " by " + p.steps()));
			have.forEach((i, n) -> { int kept = n - free.getOrDefault(i, 0); that(bag.getOrDefault(i, 0) >= kept, "what is held stays: " + i + " " + bag.get(i) + " of " + kept); });
		}
		return p;
	}
	static Step step(Plan p, String out) {
		List<Step> l = p.steps().stream().filter(s -> s.out().equals(id(out))).toList();
		same(1, l.size(), out + " is made in one step: " + p.steps());
		return l.getFirst();
	}
	static int sets(Plan p, String out) { return p.steps().stream().filter(s -> s.out().equals(id(out))).mapToInt(Step::sets).sum(); }

	public static void main(String[] a) {
		// yields greater than one, and what is too much of one craft goes into the next
		Plan p = plan("stick 5", "oak_log 1");
		same(2, step(p, "stick").sets(), "two sets for five sticks");
		same(1, step(p, "oak_planks").sets(), "one log");
		same(Map.of(id("stick"), 3), p.left(), "three over");
		that(p.ready(), "nothing to get");
		p = plan("stick 2 chest 1 crafting_table 1", "");
		same(of("oak_log 4"), p.raw(), "8 + 4 + 2 planks of four logs, not one rounding for each recipe");
		same(4, step(p, "oak_planks").sets(), "the planks for all three made at once");
		same(id("oak_planks"), p.steps().getFirst().out(), "and first");

		// shared parts: chest for the hopper, planks for the pistons, ingots for both
		p = plan("hopper 2 piston 3 chest 1", "raw_iron 13 redstone 3 cobblestone 12");
		same(3, step(p, "chest").sets(), "all chests together");
		same(13, step(p, "iron_ingot").sets(), "all ingots together");
		same(of("oak_log 9"), p.raw(), "24 + 9 planks: 9 logs");

		// recipes in a circle: block and ingot
		p = plan("iron_ingot 3", "iron_block 1");
		same(At.BAG, step(p, "iron_ingot").recipe().at(), "ingots from the block that is there");
		same(6, p.left().get(id("iron_ingot")), "six over");
		p = plan("iron_ingot 3", "");
		same(of("raw_iron 3"), p.raw(), "no block: smelted, not from a block made of ingots");
		p = plan("iron_block 1", "iron_ingot 4 raw_iron 5");
		same(5, step(p, "iron_ingot").sets(), "the block from ingots, five of them smelted");
		p = plan("iron_ingot 12 iron_block 1", "iron_block 2");
		same(of("raw_iron 3"), p.raw(), "one block opened, the other stays, the last three are smelted and not taken from a block nobody can get: " + p.steps());
		p = plan("iron_ingot 100", "iron_block 5 iron_nugget 90 raw_iron 20");
		same(of("raw_iron 25"), p.raw(), "all that is there is used, only the rest is dug: " + p.steps());
		p = plan("iron_block 1 iron_nugget 4", "iron_ingot 10");
		that(p.ready(), "block and nuggets from ten ingots");
		p = plan("iron_ingot 1", "iron_nugget 9");
		same(At.TABLE, step(p, "iron_ingot").recipe().at(), "from nuggets");
		p = plan("template 1", "diamond 7 netherrack 1");
		same(of("template 1"), p.raw(), "a template only comes from a template: it has to be got");

		// any planks: what is there, mixed over the sets, one kind in each set
		p = plan("stick 32", "oak_planks 10 birch_planks 6");
		that(p.ready(), "16 planks of two kinds are enough: " + p.steps());
		same(8, sets(p, "stick"), "eight sets");
		same(2, p.steps().size(), "five of oak, three of birch");
		p = plan("crafting_table 1", "oak_planks 3 birch_planks 3");
		same(of("oak_log 1"), p.raw(), "three and three do not make a table of one kind: one log more");
		// no trees anywhere: the planks of two kinds are still two chests, and nobody is sent out for a chest
		java.util.function.ToDoubleFunction<String> bare = i -> i.endsWith("_log") ? Double.POSITIVE_INFINITY : i.equals(id("raw_iron")) ? 60 : 3600;
		p = Kitchen.plan(of("chest 2"), of("oak_planks 8 birch_planks 8"), BOOK, bare);
		that(p.ready(), "one chest of each: " + p);
		p = Kitchen.plan(of("stick 64"), of("oak_log 2 birch_log 6"), BOOK, bare);
		that(p.ready(), "logs of two kinds: " + p);
		p = Kitchen.plan(of("iron_ingot 100"), of(""), BOOK, bare);
		same(of("raw_iron 100"), p.raw(), "a block is no cheaper for being made of ingots");
		p = plan("crafting_table 1", "birch_planks 4 oak_planks 64");
		same(of("birch_planks 4"), p.steps().getFirst().uses(), "the small rest is used up first");
		p = plan("crafting_table 1", "birch_log 1");
		that(p.ready(), "the log in the bag before the oak outside");
		p = plan("barrel 2", "oak_planks 64");
		same(1, step(p, "oak_slab").sets(), "four slabs of one set");
		p = plan("torch 6", "charcoal 2 stick 1 oak_planks 2");
		that(p.ready(), "charcoal does as well as coal, one stick is there and more are made: " + p.steps());

		// what the goal asks for is not used up for something else in the goal
		p = plan("chest 1 oak_planks 8", "oak_planks 8");
		same(of("oak_log 2"), p.raw(), "eight planks stay, eight more for the chest");
		p = plan("oak_planks 8", "oak_planks 8");
		same(0, p.steps().size(), "all there");

		// what others hold is left alone
		p = check(of("chest 1"), of("oak_planks 20"), of("oak_planks 5"));
		same(of("oak_log 1"), p.raw(), "five free planks and one log, though 20 lie in the bag");

		// containers come back, but are not counted on
		p = plan("cake 2", "milk_bucket 6 sugar 4 egg 2 wheat 6");
		same(of("bucket 6"), p.back(), "six buckets back");
		same(1, Kitchen.batch(p.steps().getFirst(), 2, BOOK, 128), "milk does not stack: one cake at a time");
		p = plan("cake 1 bucket 3", "milk_bucket 3 sugar 2 egg 1 wheat 3 iron_ingot 9");
		same(3, sets(p, "bucket"), "the empty ones are not promised to anybody");

		// an ingredient made again after it was first taken from stock still comes before all that use it
		p = plan("crafting_table 1 chest 2", "oak_planks 4 oak_log 4");
		that(p.ready(), "20 planks");
		// a permitted ingredient that itself needs the thing being made
		p = plan("oak_wood 1", "oak_log 4");
		that(p.ready(), "wood");

		// more than a grid holds
		p = plan("oak_planks 1000", "oak_log 250");
		same(250, step(p, "oak_planks").sets(), "250 logs");
		same(64, Kitchen.batch(p.steps().getFirst(), 250, BOOK, 2304), "64 at once");
		same(3, Kitchen.batch(p.steps().getFirst(), 250, BOOK, 15), "only what fits");
		same(64 + 4, Kitchen.room(id("oak_planks"), List.of(60, 64), 1, BOOK), "a gap and a slot");
		same(16, Kitchen.room(id("bucket"), List.of(), 1, BOOK), "buckets");

		// the game's own recipe book lists several ways: only the planned one is clicked
		var way = BOOK.ways(id("iron_ingot"));
		List<String> one = new ArrayList<>(Collections.nCopies(9, null));
		one.set(0, id("iron_block"));
		that(way.get(0).takes(one) && !way.get(1).takes(one) && !way.get(2).takes(one), "ingots from the block, not from nuggets");
		var sticks = BOOK.ways(id("stick")).getFirst();
		that(sticks.takes(Arrays.asList(id("birch_planks"), null, null, id("birch_planks"))) && !sticks.takes(List.of(id("birch_planks"))) && !sticks.takes(List.of(id("oak_log"), id("oak_log"))), "any planks, two of them");

		// one way to name for each thing, when only one can be named
		Cookbook dyes = i -> switch (i) {
			case "white_bed", "black_bed" -> List.of(new Cookbook.Recipe(i, 1, At.TABLE, List.of(List.of(i.equals("white_bed") ? "black_bed" : "white_bed"), List.of("dye"))), new Cookbook.Recipe(i, 1, At.TABLE, List.of(List.of("wool"), List.of("planks"))));
			case "wheat" -> List.of(new Cookbook.Recipe(i, 9, At.BAG, List.of(List.of("hay"))));
			case "hay" -> List.of(new Cookbook.Recipe(i, 1, At.TABLE, Collections.nCopies(9, List.of("wheat"))));
			default -> List.of();
		};
		that(dyes.craft("black_bed").takes(List.of("wool", "planks")), "a bed of wool, not of another bed");
		that(dyes.basic("wheat") && dyes.basic("dye") && !dyes.basic("hay") && !dyes.basic("black_bed"), "wheat is grown, hay is made of it");
		that(dyes.craft("wheat") != null && dyes.craft("dye") == null, "the only way there is, or none");
		same(Map.of("wheat", 9), Kitchen.plan(Map.of("hay", 1), Map.of(), dyes, i -> dyes.basic(i) ? 5 : Double.POSITIVE_INFINITY).raw(), "down to what is found");

		// pick one kind for a goal that says "any"
		same(id("birch_planks"), Kitchen.pick(ids(PLANKS), 4, of("birch_planks 5 oak_planks 64"), BOOK, SmallBook::effort), "enough of the smaller rest");
		same(id("birch_planks"), Kitchen.pick(ids(PLANKS), 8, of("birch_planks 7 oak_planks 1"), BOOK, SmallBook::effort), "least missing");
		same(id("oak_planks"), Kitchen.pick(ids(PLANKS), 8, of(""), BOOK, SmallBook::effort), "least trouble");
		same(null, Kitchen.pick(List.of(), 8, of(""), BOOK, SmallBook::effort), "nothing to pick from");

		// the furnace works while the rest is done
		p = plan("piston 1 torch 4", "coal 1");
		List<Act> l = Kitchen.acts(p);
		int start = -1, take = -1, between = 0;
		for (int i = 0; i < l.size(); i++) if (l.get(i).what() == Do.START) start = i; else if (l.get(i).what() == Do.TAKE) take = i;
		for (int i = start + 1; i < take; i++) between++;
		same(id("raw_iron"), l.getFirst().item(), "the iron first: " + l);
		same(1, start, "straight into the furnace");
		that(between >= 5, "all but the piston meanwhile: " + l);
		p = plan("smooth_stone 2", "cobblestone 2");
		same(List.of(Do.START, Do.TAKE, Do.START, Do.TAKE), Kitchen.acts(p).stream().map(Act::what).toList(), "one after the other in one furnace");
		same(4, p.smelted(), "four pieces smelted");
		p = plan("cobblestone 5", "");
		same(List.of(new Act(Do.GET, id("cobblestone"), 5, null)), Kitchen.acts(p), "only gathering");
		p = plan("wooden_pickaxe 1 chest 1", "oak_log 8");
		List<At> where = Kitchen.acts(p).stream().map(x -> x.step().recipe().at()).toList();
		same(List.of(At.BAG, At.BAG, At.TABLE, At.TABLE), where, "all in the bag first, then one stay at the table");

		// anything against anything: always possible, never uses what is not there
		Random r = new Random(7);
		List<String> all = new ArrayList<>(BOOK.makes()), stock = new ArrayList<>(all);
		stock.addAll(ids(List.of("oak_log", "birch_log", "raw_iron", "cobblestone", "coal", "redstone", "diamond")));
		for (int n = 0; n < 4000; n++) {
			Map<String, Integer> goal = new LinkedHashMap<>(), have = new LinkedHashMap<>(), free = new LinkedHashMap<>();
			for (int i = r.nextInt(4); i >= 0; i--) goal.put(all.get(r.nextInt(all.size())), 1 + r.nextInt(20));
			for (int i = r.nextInt(8); i > 0; i--) have.put(stock.get(r.nextInt(stock.size())), 1 + r.nextInt(40));
			have.forEach((i, k) -> free.put(i, r.nextBoolean() ? k : r.nextInt(k + 1)));
			Plan q = check(goal, have, free);
			Map<String, Integer> uses = new HashMap<>(), made = new HashMap<>();
			for (Step s : q.steps()) {
				s.uses().forEach((i, k) -> uses.merge(i, k, Integer::sum));
				made.merge(s.out(), s.makes(), Integer::sum);
			}
			q.left().forEach((i, k) -> that(k >= 0, "nothing below zero"));
			for (Step s : q.steps()) that(!s.uses().containsKey(s.out()), "nothing made of itself");
		}
		// a book as large as the game's, with circles in it: still a matter of moments
		Map<String, List<Cookbook.Recipe>> big = new HashMap<>();
		for (int i = 0; i < 1500; i++) {
			List<Cookbook.Recipe> ways = new ArrayList<>();
			for (int w = r.nextInt(3); w >= 0; w--) {
				List<List<String>> cells = new ArrayList<>();
				for (int c = 0; c < 4; c++) {
					List<String> any = new ArrayList<>();
					for (int o = r.nextInt(4) == 0 ? 12 : 1; o > 0; o--) any.add("i" + (r.nextInt(10) == 0 ? r.nextInt(1600) : i + 1 + r.nextInt(1599 - i))); // mostly from simpler things, one in ten in a circle
					cells.add(any);
				}
				ways.add(new Cookbook.Recipe("i" + i, 1 + r.nextInt(4), At.TABLE, cells));
			}
			big.put("i" + i, ways);
		}
		Cookbook large = i -> big.getOrDefault(i, List.of());
		var clock = java.lang.management.ManagementFactory.getThreadMXBean(); // other programs on the machine do not count
		long t = clock.getCurrentThreadCpuTime();
		for (int n = 0; n < 20; n++) {
			Map<String, Integer> have = new HashMap<>();
			for (int i = 0; i < 30; i++) have.put("i" + r.nextInt(1600), 64);
			Map<String, Integer> goal = Map.of("i" + r.nextInt(1500), 9, "i" + (1500 + r.nextInt(99)), 3);
			Plan q = Kitchen.plan(goal, have, large, i -> i.length() > 4 && i.compareTo("i1500") >= 0 && i.length() == 5 ? 5 : 3600);
			Map<String, Integer> bag = cook(q, have);
			goal.forEach((i, k) -> that(bag.getOrDefault(i, 0) >= k, "large book: " + i));
		}
		double each = (clock.getCurrentThreadCpuTime() - t) / 20e6;
		that(each < 1500, "a plan from a large book took " + each + " ms");
		System.out.println("  a plan from 1500 items: " + Math.round(each) + " ms");
		done(KitchenTest.class);
	}
}
