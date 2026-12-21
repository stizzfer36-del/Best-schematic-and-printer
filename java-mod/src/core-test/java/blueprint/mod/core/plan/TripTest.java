package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Hotbar.*;
import java.util.*;

/** Food, turning back, daylight, crops and the quick slots. */
public final class TripTest {
	public static void main(String[] a) {
		food();
		retreat();
		light();
		crops();
		hotbar();
		done(TripTest.class);
	}

	static void food() {
		var beef = new Rations.Food("beef", 8, 12.8, 3);
		var bread = new Rations.Food("bread", 5, 6, 20);
		double need = Rations.need(Rations.Work.MINE, 1200, 120, 0);
		near(1080 * .02 + 120 * .14, need, 1e-9, "twenty minutes of mining, two of them running");
		same(Map.of("beef", 2), Rations.pack(need, List.of(bread, beef)).take(), "two pieces of beef are 41 points");
		var p = Rations.pack(100, List.of(bread, beef));
		same(Map.of("beef", 3, "bread", 4), p.take(), "then bread");
		that(p.enough() && p.pieces() == 7, "enough");
		p = Rations.pack(1000, List.of(beef));
		near(1000 - 62.4, p.missing(), 1e-9, "not enough food in the world");
		same(0, Rations.pack(0, List.of(beef)).pieces(), "no trip, no food");
		same(0, Rations.pack(5, List.of(new Rations.Food("cake", 0, 0, 9))).pieces(), "what fills nothing is not taken");
		near(13 + 5, Rations.body(20, 5), 1e-9, "a full bar");
		near(0, Rations.body(4, 0), 1e-9, "hungry already");
		that(Rations.lasts(Rations.Work.TRAVEL, 20, 5, 20.8) > 270 && Double.isInfinite(Rations.lasts(Rations.Work.CRAFT, 1, 0, 0)), "how long it lasts");
	}

	static Retreat.State state(double home, double health, int food, double points, int tool, int dig, int spare, double light, boolean open, int free) { return new Retreat.State(home, health, 20, food, 0, points, tool, dig, spare, 0, free, light, open); }
	static void retreat() {
		double inf = Double.POSITIVE_INFINITY;
		var v = Retreat.decide(state(60, 20, 20, 40, 500, 0, 32, inf, false, 9), Rations.Work.MINE, 30);
		that(!v.back() && v.why().isEmpty() && v.slack() > 30, "all well");
		that(Retreat.decide(state(60, 20, 9, 0, 500, 0, 32, inf, false, 9), Rations.Work.MINE, 30).why().contains("food"), "two points of food and a minute's run");
		that(!Retreat.decide(state(5, 20, 9, 0, 500, 0, 32, inf, false, 9), Rations.Work.MINE, 10).back(), "the same close to home");
		that(Retreat.decide(state(60, 20, 20, 40, 60, 50, 32, inf, false, 9), Rations.Work.MINE, 30).why().contains("tools"), "sixty uses for fifty blocks is too close");
		that(Retreat.decide(state(60, 20, 20, 40, 500, 0, 3, inf, false, 9), Rations.Work.MINE, 30).why().contains("blocks"), "three blocks");
		that(Retreat.decide(state(60, 7, 12, 0, 500, 0, 32, inf, false, 9), Rations.Work.CRAFT, 1).back(), "hurt and nothing to eat");
		that(!Retreat.decide(state(60, 7, 12, 30, 500, 0, 32, inf, false, 9), Rations.Work.MINE, 30).back(), "hurt but it can eat: rests first");
		that(Retreat.decide(state(60, 20, 20, 40, 500, 0, 32, 100, true, 9), Rations.Work.GATHER, 30).why().contains("dark"), "dusk");
		that(!Retreat.decide(state(60, 20, 20, 40, 500, 0, 32, 100, false, 9), Rations.Work.GATHER, 30).back(), "under ground dusk does not matter");
		that(Retreat.decide(state(1, 20, 20, 40, 500, 0, 32, inf, false, 0), Rations.Work.MINE, 1).why().contains("full"), "full bag");
		// asking again before the slack is over always comes in time
		double food = 40;
		for (double home = 0; ; home += 1) {
			var d = Retreat.decide(new Retreat.State(home, 20, 20, 7, 0, food, 500, 0, 32, 0, 9, inf, false), Rations.Work.MINE, 1);
			if (d.back()) { that(food >= home * .14, "still enough to get home: " + food + " for " + home); break; }
			food -= .14;
		}
	}

	static void light() {
		near((13188 - 1000) / 20.0, Daylight.light(1000, Daylight.Sky.CLEAR), 1e-9, "morning");
		near(0, Daylight.light(18000, Daylight.Sky.CLEAR), 0, "midnight");
		near(0, Daylight.light(6000, Daylight.Sky.STORM), 0, "thunderstorm at noon");
		near((13188 + 24000 - 23000) / 20.0, Daylight.light(23000, Daylight.Sky.CLEAR), 1e-9, "before sunrise: the whole day");
		that(Daylight.light(13000, Daylight.Sky.RAIN) == 0 && Daylight.light(13000, Daylight.Sky.CLEAR) > 0, "rain makes it dark sooner");
		near((22812 - 18000) / 20.0, Daylight.untilDay(18000 + 24000 * 7, Daylight.Sky.CLEAR), 1e-9, "a week later");
		same(Daylight.Sky.RAIN, Daylight.sky(6000, 3), "rain");
		same(Daylight.Sky.STORM, Daylight.sky(6000, 5), "storm");
		same(Daylight.Sky.CLEAR, Daylight.sky(13500, 7), "dusk is not weather");
		that(Daylight.go(6000, Daylight.Sky.CLEAR, 300) && !Daylight.go(12000, Daylight.Sky.CLEAR, 300), "five minutes at noon and at dusk");
		var wood = new Daylight.Work("wood", true, 200);
		var craft = new Daylight.Work("craft", false, 400);
		var hunt = new Daylight.Work("hunt", true, 100, Set.of("craft"));
		same(List.of(wood, craft, hunt), Daylight.arrange(List.of(craft, wood, hunt), 1000, Daylight.Sky.CLEAR), "outside first, but the hunt needs the sword");
		same(List.of(craft, wood), Daylight.arrange(List.of(wood, craft), 14000, Daylight.Sky.CLEAR), "in the dark: inside first");
		same(List.of(craft, wood), Daylight.arrange(List.of(wood, craft), 12500, Daylight.Sky.CLEAR), "too late for the wood");
		var x = new Daylight.Work("x", true, 1, Set.of("y"));
		var y = new Daylight.Work("y", true, 1, Set.of("x"));
		same(2, Daylight.arrange(List.of(x, y), 0, Daylight.Sky.CLEAR).size(), "waiting for each other: still both");
	}

	static void crops() {
		near(68.27 * 3, Crops.stage(10, false), .1, "wet rows: three chances");
		near(68.27 * 6, Crops.stage(10, true), .1, "planted all over: six");
		Crops c = new Crops();
		that(Double.isInfinite(c.until(1)) && !c.due(.5, 0, 1), "no beds");
		for (int i = 0; i < 40; i++) c.saw(new Cell(i, 64, 0), "wheat", 0, 7);
		near(7 * Crops.WET_FIELD, c.until(.8), 1, "seven stages");
		c.pass(1000, p -> p.x() < 20);
		near(7 * Crops.WET_FIELD, c.until(.8), 1, "half of it was not loaded and did not grow");
		near(7 * Crops.WET_FIELD - 1000, c.until(.5), 1, "the other half did");
		for (int i = 0; i < 20; i++) c.saw(new Cell(i, 64, 0), "wheat", 5, 7);
		near((20000 + 20 * Crops.WET_FIELD) / 120, c.perStage(), .5, "five stages in 1000 s: quicker than thought");
		c.pass(10000, p -> true);
		same(40, c.ripe(), "all ripe");
		that(c.due(.8, 60, 2) && !c.due(.8, 600, 2), "worth a minute's walk, not ten");
		c.saw(new Cell(0, 64, 0), "wheat", 0, 7);
		same(39, c.ripe(), "one was replanted");
		c.gone(new Cell(1, 64, 0));
		same(39, c.size(), "one is gone");
		var l = Crops.meanwhile(List.of(new Daylight.Work("long", false, 900), new Daylight.Work("a", false, 200), new Daylight.Work("b", false, 200), new Daylight.Work("c", false, 200)), 420);
		same(List.of("a", "b"), l.stream().map(Daylight.Work::id).toList(), "what fits in before the harvest");
	}

	static List<Slot> bag(String... s) {
		List<Slot> l = new ArrayList<>(Collections.nCopies(36, Slot.EMPTY));
		for (String x : s) {
			String[] p = x.split(" ");
			l.set(Integer.parseInt(p[0]), new Slot(p[1], Integer.parseInt(p[2])));
		}
		return l;
	}
	static List<String> uses(String s) {
		List<String> l = new ArrayList<>();
		for (String x : s.split(" ")) {
			String[] p = x.split("\\*");
			for (int i = 0; i < (p.length > 1 ? Integer.parseInt(p[1]) : 1); i++) l.add(p[0]);
		}
		return l;
	}
	static void hotbar() {
		var tools = Set.of("pick", "bread");
		var p = Hotbar.plan(bag("0 pick 1", "1 stone 64", "2 dirt 64", "20 glass 9"), uses("stone*5 glass stone*4"), tools, tools);
		same(List.of(new Swap(20, 3)), p.swaps(), "into the first empty slot");
		same(5, p.reach(), "five without it");
		same(10, p.covered(), "ten with it");
		p = Hotbar.plan(bag("0 pick 1", "1 stone 64", "2 a 9", "3 b 9", "4 c 9", "5 d 9", "6 e 9", "7 f 9", "8 bread 9", "20 glass 9", "21 clay 9"), uses("stone glass a b c d clay e f"), tools, tools);
		same(7, p.covered(), "seven free slots: everything up to the clay");
		same(List.of(new Swap(20, 7), new Swap(21, 6)), p.swaps(), "what is needed last makes room");
		p = Hotbar.plan(bag("0 pick 1", "1 stone 3", "15 stone 64", "16 stone 2"), uses("stone*30"), tools, tools);
		same(1, p.swaps().size(), "one more stack of the same");
		same(30, p.covered(), "enough for all");
		same(3, p.reach(), "three now");
		p = Hotbar.plan(bag("0 stone 64"), uses("stone gold stone"), tools, tools);
		that(p.swaps().isEmpty() && p.covered() == 3, "there is no gold: nothing the slots can help with");
		p = Hotbar.plan(bag("0 stone 64", "30 pick 1"), uses("pick stone pick stone"), Set.of(), tools);
		same(List.of(new Swap(30, 1)), p.swaps(), "a tool that is needed comes too, once");
		same(0, Hotbar.openings(bag("0 stone 64", "1 pick 1"), uses("stone*10 pick stone*5"), tools, tools), "no opening at all");
		// twelve kinds in turn: with nine slots the bag is opened twice, not twelve times
		List<String> kinds = new ArrayList<>(), work = new ArrayList<>();
		for (int i = 0; i < 12; i++) kinds.add((9 + i) + " k" + i + " 64");
		for (int i = 0; i < 12; i++) for (int n = 0; n < 5; n++) work.add("k" + i);
		same(2, Hotbar.openings(bag(kinds.toArray(new String[0])), work, tools, tools), "two openings");
		same(Integer.MAX_VALUE, Hotbar.openings(bag("0 bread 1", "1 bread 1", "2 bread 1", "3 bread 1", "4 bread 1", "5 bread 1", "6 bread 1", "7 bread 1", "8 bread 1", "9 stone 5"), uses("stone"), tools, tools), "no slot to work with");
		// what is kept stays, whatever comes
		Random r = new Random(5);
		for (int n = 0; n < 500; n++) {
			List<Slot> b = bag();
			for (int i = 0; i < 36; i++) if (r.nextInt(3) > 0) b.set(i, r.nextInt(8) == 0 ? new Slot("pick", 1) : new Slot("k" + r.nextInt(14), 1 + r.nextInt(6)));
			List<String> u = new ArrayList<>();
			for (int i = 0; i < 60; i++) u.add("k" + r.nextInt(14));
			Plan q = Hotbar.plan(b, u, tools, tools);
			Set<Integer> to = new HashSet<>(), from = new HashSet<>();
			for (Swap s : q.swaps()) {
				that(s.from() >= 9 && s.to() < 9 && to.add(s.to()) && from.add(s.from()), "each slot once");
				that(!"pick".equals(b.get(s.to()).item()), "tools stay where they are");
			}
			List<Slot> after = new ArrayList<>(b);
			for (Swap s : q.swaps()) Collections.swap(after, s.from(), s.to());
			that(q.covered() >= q.reach(), "never worse than before");
			same(q.covered(), Hotbar.reach(after, u, tools), "as far as it was said to reach");
		}
	}
}
