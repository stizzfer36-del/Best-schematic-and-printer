package blueprint.mod.core.project;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Disk;
import blueprint.mod.core.project.Director.*;
import blueprint.mod.core.project.Supplies.Make;
import blueprint.mod.core.project.Supplies.Recipe;
import blueprint.mod.core.project.Supplies.Way;
import java.util.*;

/** Whole stories of the top planner: what it puts in front, and why. */
public final class DirectorTest {
	static final String CANE = "minecraft:sugar_cane", PAPER = "minecraft:paper", STONE = "minecraft:cobblestone", SLIME = "minecraft:slime_ball", IRON = "minecraft:iron_ingot", RAW = "minecraft:raw_iron", HOPPER = "minecraft:hopper";
	/** A small world of prices, recipes and times. */
	static final class World implements Numbers {
		final Map<String, Double> price = new HashMap<>(Map.of(IRON, 100.0, SLIME, 50.0));
		final Map<String, Double> pace = new HashMap<>(Map.of(CANE, 2.0, STONE, .7, RAW, 8.0));
		public Recipe of(String i) {
			return switch (i) {
				case CANE, STONE -> new Recipe(Way.GATHER, 1, Map.of());
				case RAW -> new Recipe(Way.MINE, 1, Map.of());
				case IRON -> new Recipe(Way.SMELT, 1, Map.of(RAW, 1));
				case HOPPER -> new Recipe(Way.CRAFT, 1, Map.of(IRON, 5));
				case PAPER -> new Recipe(Way.CRAFT, 3, Map.of(CANE, 3));
				default -> null;
			};
		}
		public double seconds(Way w, String i, int n) { return w == Way.CRAFT || w == Way.SMELT ? 15 + n / 4.0 : n * pace.getOrDefault(i, 5.0); }
		public double price(String i) { return price.getOrDefault(i, Double.NaN); }
		public double chance(String i, double each, int n) { return Double.NaN; }
		public double build(int blocks) { return blocks * .45; }
	}
	static final List<Vein> ORES = List.of(new Vein("iron", RAW, IRON, 2));
	static final Design CANES = new Design("cane.litematic", "cane", Map.of(STONE, 200, HOPPER, 4), 300, Map.of(CANE, 8000.0));
	static Goal house(Map<String, Integer> bill) { return new Goal("house", "house", bill, 500, Map.of(), false, false); }
	static Here here(int pick, int food, boolean chest, Map<String, Integer> stock, double money, double limit) { return new Here(pick, pick > 0, food, chest, stock, money, limit, 5000, true, Map.of(), Set.of()); }
	static List<Kind> kinds(Plan p) { return p.steps().stream().map(Step::kind).toList(); }

	public static void main(String[] a) {
		spawn();
		half();
		rich();
		feeder();
		several();
		stuck();
		money();
		state();
		next();
		done(DirectorTest.class);
	}

	static void spawn() {
		var bill = Map.of(STONE, 300, SLIME, 40);
		Plan p = Director.plan(List.of(house(bill)), here(0, 0, false, Map.of(), 0, 0), List.of(), List.of(), ORES, new World());
		same(List.of(Kind.WORKSITE, Kind.FUND, Kind.BUILD), kinds(p), "empty hands: tools and food, then money for what cannot be made, then the build");
		that(p.next().why().contains("no good tools") && p.next().why().contains("food"), "it says what is missing: " + p.next().why());
		Step fund = p.steps().get(1);
		same("iron", fund.what(), "it mines what has a price");
		same(72, fund.amount(), "2,200 for the slime and 5,000 for the reserve, at 100 each");
		same("", p.steps().get(2).blocked(), "the build waits for the money and for nothing else");
		// tools and food are there now, but no money yet
		p = Director.plan(List.of(house(bill)), here(2, 8, true, Map.of(), 7300, 0), List.of(), List.of(), ORES, new World());
		same(List.of(Kind.FUND, Kind.BUILD), kinds(p), "without a limit of the player's own money it earns its own");
		p = Director.plan(List.of(house(bill)), here(2, 8, true, Map.of(), 7300, 2300), List.of(), List.of(), ORES, new World());
		same(List.of(Kind.BUILD), kinds(p), "with it nothing has to be earned");
	}
	static void half() {
		var bill = Map.of(STONE, 300, PAPER, 100);
		Plan p = Director.plan(List.of(house(bill)), here(3, 20, true, Map.of(STONE, 300, PAPER, 100), Double.NaN, 0), List.of(), List.of(CANES), ORES, new World());
		same(List.of(Kind.BUILD), kinds(p), "everything is there: it only builds");
		same(225.0, p.next().seconds(), "and that is all it takes");
		p = Director.plan(List.of(house(bill)), here(3, 20, true, Map.of(STONE, 150, PAPER, 50), Double.NaN, 0), List.of(), List.of(CANES), ORES, new World());
		same(List.of(Kind.BUILD), kinds(p), "half of it is there, and the other half is no reason for a farm");
		that(p.steps().getFirst().why().startsWith("200 pieces"), "only the missing half counts: " + p.steps().getFirst().why());
		that(p.notes().stream().anyMatch(s -> s.contains("No farm cane") && s.contains("does not pay")), "and it says why there is no farm: " + p.notes());
	}
	static void rich() {
		Plan p = Director.plan(List.of(house(Map.of(SLIME, 2000))), here(4, 64, true, Map.of(), 1e6, 2e5), List.of(), List.of(CANES), ORES, new World());
		same(List.of(Kind.BUILD), kinds(p), "with money it buys and builds");
		near(100_000, p.next().cost(), 1, "what it will cost is said before");
		p = Director.plan(List.of(house(Map.of(SLIME, 2000))), here(4, 64, true, Map.of(), 1e6, 5e4), List.of(), List.of(CANES), ORES, new World());
		same(Kind.FUND, p.next().kind(), "never more than the player's limit, however much there is");
		same(600, p.next().amount(), "only what the limit does not cover is earned");
	}
	static void feeder() {
		var bill = Map.of(PAPER, 9000, STONE, 2000);
		World w = new World();
		Plan p = Director.plan(List.of(house(bill)), here(3, 20, true, Map.of(), Double.NaN, 0), List.of(), List.of(CANES), ORES, w);
		same(List.of(Kind.FEEDER, Kind.COLLECT, Kind.BUILD), kinds(p), "9,000 canes by hand are 5 hours: the farm comes first");
		that(p.next().why().contains("instead of 5 h") && p.next().why().contains("paid back"), "the reason has the numbers: " + p.next().why());
		same(Map.of(CANE, 9000), p.steps().get(1).items(), "then the canes are fetched");
		same(List.of(STONE), p.rest().stream().map(Make::item).toList(), "stone is got while they grow, paper not before");
		// it stands and was measured: nobody builds it twice
		FarmAt cane = new FarmAt("cane.litematic", "cane", Map.of(CANE, 3000.0), true);
		p = Director.plan(List.of(house(bill)), here(3, 20, true, Map.of(CANE, 3000), Double.NaN, 0), List.of(cane), List.of(CANES), ORES, w);
		same(List.of(Kind.COLLECT, Kind.BUILD), kinds(p), "the farm that stands is used");
		same(Map.of(CANE, 6000), p.next().items(), "for what is still missing");
		near(Director.WAIT, p.next().seconds(), 0, "and looked at after two hours at the latest");
		// the same farm for a little paper
		p = Director.plan(List.of(house(Map.of(PAPER, 90))), here(3, 20, true, Map.of(), Double.NaN, 0), List.of(), List.of(CANES), ORES, w);
		same(List.of(Kind.BUILD), kinds(p), "for 90 canes no farm is built");
		// what did not work out is not tried again
		Here failed = new Here(3, true, 20, true, Map.of(), Double.NaN, 0, 5000, true, Map.of(), Set.of("FEEDER:cane.litematic"));
		same(List.of(Kind.BUILD), kinds(Director.plan(List.of(house(bill)), failed, List.of(), List.of(CANES), ORES, w)), "a farm that failed is left out");
		// its own material counts: hoppers of slime nobody sells
		Design dear = new Design("dear", "dear", Map.of("minecraft:beacon", 3), 300, Map.of(CANE, 2000.0));
		p = Director.plan(List.of(house(bill)), here(3, 20, true, Map.of(), Double.NaN, 0), List.of(), List.of(dear), ORES, w);
		same(List.of(Kind.BUILD), kinds(p), "a farm that cannot be had is none");
		that(p.notes().getFirst().contains("3 beacon"), "and it says so: " + p.notes());
	}
	static void several() {
		World w = new World();
		Goal a = new Goal("a", "tower", Map.of(PAPER, 900), 100, Map.of(), false, false), b = new Goal("b", "library", Map.of(PAPER, 9000), 100, Map.of(), false, false);
		Here h = here(3, 20, true, Map.of(), Double.NaN, 0);
		Design small = new Design("s", "small cane", Map.of(HOPPER, 60), 2000, Map.of(CANE, 8000.0));
		Plan alone = Director.plan(List.of(a), h, List.of(), List.of(small), ORES, w), both = Director.plan(List.of(a, b), h, List.of(), List.of(small), ORES, w);
		same(List.of(Kind.BUILD), kinds(alone), "one build does not pay for the farm");
		same(List.of(Kind.FEEDER, Kind.COLLECT, Kind.BUILD, Kind.BUILD), kinds(both), "two together do");
		same("a", both.steps().get(2).what(), "the quick one first");
		// a wanted farm that gives what the other one eats goes first
		Goal farm = new Goal("f", "cane farm", Map.of(STONE, 200), 200, Map.of(CANE, 2000.0), false, false);
		Plan p = Director.plan(List.of(b, farm), h, List.of(), List.of(), ORES, w);
		same(List.of("f", "f", "b"), p.steps().stream().map(Step::what).toList(), "the farm, a look at it, then the build it feeds");
		// what cannot be had waits
		Here off = new Here(3, true, 20, true, Map.of(), Double.NaN, 0, 5000, false, Map.of(), Set.of());
		p = Director.plan(List.of(new Goal("x", "x", Map.of(SLIME, 1), 1, Map.of(), false, false), b), off, List.of(), List.of(), ORES, w);
		same("b", p.next().what(), "the one that can be built goes first");
		that(p.steps().getLast().blocked().contains("buying is off"), "the other one says what it needs");
		Goal stands = new Goal("f", "cane farm", Map.of(), 200, Map.of(CANE, 2000.0), true, false);
		same(List.of(Kind.TRYOUT), kinds(Director.plan(List.of(stands), h, List.of(), List.of(), ORES, w)), "a farm that stands is still looked at");
	}
	static void stuck() {
		World w = new World();
		w.price.clear();
		Plan p = Director.plan(List.of(house(Map.of(SLIME, 10))), here(3, 20, true, Map.of(), Double.NaN, 0), List.of(), List.of(), ORES, w);
		same(Kind.BUILD, p.next().kind(), "nothing can be done before it");
		that(p.next().blocked().contains("no price was seen for slime ball"), "it says what the player can do: " + p.next().blocked());
		Here tired = new Here(0, false, 0, false, Map.of(), Double.NaN, 0, 5000, true, Map.of("WORKSITE:house", 3), Set.of());
		that(!Director.plan(List.of(house(Map.of(STONE, 1))), tired, List.of(), List.of(), ORES, w).next().blocked().isEmpty(), "three tries are enough");
		Here hungry = new Here(2, true, 0, true, Map.of(), Double.NaN, 0, 5000, true, Map.of("WORKSITE:house", 1), Set.of());
		same(Kind.BUILD, Director.plan(List.of(house(Map.of(STONE, 1))), hungry, List.of(), List.of(), ORES, w).next().kind(), "no food to be had here does not hold it up for ever");
	}
	static void money() {
		World w = new World();
		w.price.put(CANE, 40.0);
		Goal g = house(Map.of(SLIME, 20000));
		FarmAt cane = new FarmAt("c", "cane", Map.of(CANE, 3000.0), true);
		Plan p = Director.plan(List.of(g), here(3, 20, true, Map.of(), 5000, 0), List.of(cane), List.of(), ORES, w);
		same("c/" + CANE, p.next().what(), "a farm that earns more than mining pays for the build");
		same(Director.PIECES, p.next().amount(), "a part at a time");
		p = Director.plan(List.of(g), here(3, 20, true, Map.of(), 5000, 0), List.of(), List.of(CANES), ORES, w);
		same(Kind.FEEDER, p.next().kind(), "so much money is worth a farm of its own");
		that(p.next().why().startsWith("to sell sugar cane"), p.next().why());
		p = Director.plan(List.of(house(Map.of(SLIME, 20))), here(3, 20, true, Map.of(), 5000, 0), List.of(), List.of(CANES), ORES, w);
		same("iron", p.next().what(), "for a little money it goes mining");
		near(2.5, Director.payback(1000, 1800, 500, 2, .5, 500), 1e-9, "1,000 and half an hour of 500, at 500 an hour");
		that(Double.isNaN(Director.payback(1000, 0, 0, 2, .5, 500)), "nothing comes back from nothing");
	}
	static void state() {
		State s = new State();
		Spot spot = new Spot();
		spot.file = "h.litematic";
		spot.origin = "0 64 0";
		s.begin(spot, 1000, "world");
		that(!s.want(spot), "the same blueprint at the same place is wanted once");
		s.key = "FUND:iron";
		Project p = Project.single("x", new Work("job", "SELL", "", 1));
		p.earned = 300;
		p.works.getFirst().state = Work.State.FAILED;
		that(s.passes(p), "a sale that did not work out does not stop the plan");
		s.ended(p);
		near(1300, s.room(), 0, "what came in counts");
		that(s.failed.contains("FUND:iron") && s.key.isEmpty(), "and it is not tried again");
		s.key = "BUILD:" + spot.key();
		p = Templates.build("y", new Templates.Facts(3, true, 9, 1, 0), spot, "h");
		p.spent = 200;
		p.pending = 50;
		p.works.forEach(w -> w.state = Work.State.FAILED);
		that(!s.passes(p), "without the build itself nothing goes on");
		p.works.forEach(w -> w.state = Work.State.DONE);
		s.ended(p);
		that(s.wants.getFirst().built && !s.wants.getFirst().tried, "it stands");
		near(1050, s.room(), 0, "an open purchase counts as paid");
		s.shelf.put("k", CANES);
		State back = Disk.GSON.fromJson(Disk.GSON.toJson(s), State.class).mend();
		that(back.wants.getFirst().built && back.shelf.get("k").perHour().get(CANE) == 8000 && back.on, "it is the same after a restart");
		State old = Disk.GSON.fromJson("{\"on\":true,\"wants\":[null,{}],\"shelf\":{\"a\":{}}}", State.class).mend();
		that(!old.on && old.shelf.get("a").bill().isEmpty() && old.farms.isEmpty(), "a file with holes still loads");
		Project c = Templates.collect("z", "cane", "1 2 3", 1000, 5000, List.of(new Work("0", "GATHER", STONE, 5).optional()), CANE, 64);
		same(List.of(), c.problems(), "the project for a farm can be worked through");
		ProjectTest.Fake w = new ProjectTest.Fake();
		w.at = 2000;
		same("0", Chooser.choose(List.of(c), w, Chooser.Night.ANY).work().id, "first the other things");
		c.get("0").state = Work.State.DONE;
		that(Chooser.choose(List.of(c), w, Chooser.Night.ANY).work() == null, "then it waits");
		w.at = 6000;
		same("look", Chooser.choose(List.of(c), w, Chooser.Night.ANY).work().id, "and then it looks into the farm");
	}
	static void next() {
		World w = new World();
		w.price.put(CANE, 40.0);
		var l = Director.suggest(here(3, 20, true, Map.of(), 1e6, 0), List.of(), List.of(CANES, new Design("h", "hall", Map.of(STONE, 10), 10, Map.of())), ORES, w);
		same(List.of("cane"), l.stream().map(r -> r.option().id()).toList(), "of the library only what brings something is proposed");
	}
}
