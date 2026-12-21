package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Capital.Want;
import blueprint.mod.core.project.*;
import java.util.*;

public final class CapitalTest {
	private static Want saver(String id, double cost, double hands, double alone) { return new Want(id, cost, hands, alone, 0, false, false, 1); }
	private static List<String> buys(Capital.Plan p) { return p.buys().stream().map(Want::id).toList(); }
	public static void main(String[] a) {
		near(0, Capital.room(4_000, 5_000, 1e9), 0, "the reserve stays");
		near(1_000, Capital.room(6_000, 5_000, 1e9), 0, "");
		near(300, Capital.room(6_000, 5_000, 300), 0, "the player's limit");
		near(0, Capital.room(Double.NaN, 5_000, 300), 0, "balance not known");

		// how long everything takes: one pair of hands, furnaces beside it
		near(160, Capital.end(List.of(saver("dig", 1, 60, 0), saver("smelt", 1, 10, 150)), Set.of(), 0), 1e-9, "the furnace first, digging while it burns");
		near(500, Capital.end(List.of(saver("dig", 1, 60, 0)), Set.of(), 500), 1e-9, "the field takes longer anyway");

		// digging happens while the furnace burns: buying it saves nothing, however cheap it is
		var p = Capital.plan(List.of(saver("dig", 10, 60, 0), saver("smelt", 500, 10, 1_000)), 600, 0, 0);
		same("smelt", buys(p).getFirst(), "the critical path");
		p = Capital.plan(List.of(saver("dig", 10, 60, 0), saver("smelt", 500, 10, 1_000)), 100, 0, 0);
		same(List.of(), buys(p), "money for the digging alone changes nothing");
		near(0, p.cost(), 0, "");
		// two furnaces equally long: only both together help
		p = Capital.plan(List.of(saver("a", 100, 1, 500), saver("b", 100, 1, 500), saver("c", 100, 1, 50)), 200, 0, 0);
		same(Set.of("a", "b"), Set.copyOf(buys(p)), "both long ones");
		near(450, p.saves(), 2, "");
		same(List.of(), buys(Capital.plan(List.of(saver("a", 100, 0, 500), saver("b", 100, 0, 500)), 150, 0, 0)), "one of them alone is wasted");
		// a bargain does not take the money from the large saving
		p = Capital.plan(List.of(saver("small", 10, 20, 0), saver("large", 100, 150, 0)), 100, 0, 0);
		same(List.of("large"), buys(p), "150 s, not 20");
		// time has its price
		same(List.of(), buys(Capital.plan(List.of(saver("x", 1_000, 50, 0)), 5_000, 10, 0)), "50 s are worth 500");
		same(List.of("x"), buys(Capital.plan(List.of(saver("x", 1_000, 150, 0)), 5_000, 10, 0)), "150 s are worth 1500");
		same(List.of(), buys(Capital.plan(List.of(saver("x", 1_000, 150, 0)), 5_000, 10, 400)), "the field takes 400 s anyway");

		// what can only be bought goes first, and nothing else is bought while it is owed
		Want star = Want.must("star", 900, 0), pearl = Want.must("pearl", 300, 1_000), odd = Want.must("odd", Double.NaN, 0);
		p = Capital.plan(List.of(saver("dirt", 50, 5_000, 0), star, pearl), 1_250, 0, 0);
		same(List.of("pearl", "star", "dirt"), buys(p), "all of it fits");
		p = Capital.plan(List.of(saver("dirt", 50, 5_000, 0), star, pearl), 1_000, 0, 0);
		same(List.of("pearl"), buys(p), "the star is owed, dirt can be dug");
		same(List.of("star", "dirt"), p.later().stream().map(Want::id).toList(), "");
		same(List.of(), buys(Capital.plan(List.of(saver("dirt", 50, 5_000, 0), odd), 1_000, 0, 0)), "nobody knows what the last thing costs");
		same(List.of("star", "pearl"), Capital.order(List.of(star, pearl), 1_200), "enough for both: as given");
		same(List.of("pearl", "star"), Capital.order(List.of(star, pearl), 1_199), "not enough: what more waits for");
		same(List.of("pearl", "star", "odd"), Capital.order(List.of(odd, star, pearl), 900), "no price: last");
		same(List.of("odd"), Capital.order(List.of(odd), 900), "nothing known");

		// never more than the money, whatever is asked
		Random r = new Random(5);
		for (int i = 0; i < 300; i++) {
			List<Want> l = new ArrayList<>();
			for (int k = r.nextInt(14); k >= 0; k--) l.add(new Want("w" + k, r.nextInt(9) == 0 ? Double.NaN : r.nextInt(500), r.nextInt(300), r.nextInt(3) == 0 ? r.nextInt(900) : 0, r.nextInt(100), r.nextInt(4) == 0, r.nextBoolean(), r.nextDouble()));
			double room = r.nextInt(1_500);
			p = Capital.plan(l, room, r.nextInt(3), r.nextInt(400));
			that(p.buys().stream().mapToDouble(Want::cost).sum() <= room + 1e-6, "too much spent, case " + i);
			that(p.saves() >= -1e-9, "slower than before, case " + i);
			same(l.size(), p.buys().size() + p.later().size(), "each once, case " + i);
		}

		// what waits for an item in a project
		Project q = new Project("p", "", "");
		q.add(new Work("1", "SMELT", "iron", 64).needs(Map.of("raw", 64)).seconds(20).alone(640));
		q.add(new Work("2", "CRAFT", "hopper", 4).needs(Map.of("iron", 20)).ended("1").seconds(30));
		q.add(new Work("3", "CRAFT", "torch", 4).needs(Map.of("redstone", 4)).seconds(15));
		near(690, q.behind("raw"), 1e-9, "smelt and then craft");
		near(15, q.behind("redstone"), 1e-9, "");
		near(0, q.behind("star"), 0, "");
		q.get("1").after("2");
		that(q.behind("raw") > 0, "a plan that waits for itself does not hang");

		// hours to break even
		var b = Payback.of(10_000, 3_600, 100, 5, .5, 2_500);
		near(250, b.perHour(), 1e-9, "half the time it stands still");
		near(50, b.hours(), 1e-9, "10000 for the material and an hour of work");
		near(40, Payback.of(10_000, 3_600, 100, 5, .5, 0).hours(), 1e-9, "the worth of time is not known: only money");
		near(40, Payback.of(10_000, Double.NaN, 100, 5, .5, Double.NaN).hours(), 1e-9, "");
		that(!Payback.of(10_000, 0, 0, 5, 1, 0).known() && !Payback.of(Double.NaN, 0, 100, 5, 1, 0).known() && !Payback.of(1, 0, 100, Double.NaN, 1, 0).known() && !Payback.of(1, 0, 100, 5, Double.NaN, 0).known(), "never measured");
		b = Payback.of(10_000, 0, 100, -1, 1, 0);
		that(b.known() && Double.isInfinite(b.hours()), "it only costs");
		var s = new Payback.Seen(10_000, 0, 100, 600, 50, 5, 4, 1_728, 24, 0);
		b = Payback.of(s);
		near(40, b.hours(), 1e-9, "by the 50 an hour that were sold");
		that(b.least() < 40 && b.least() > 10 && b.most() > 40 && b.most() <= 80 + 1e-9, "between " + b.least() + " and " + b.most());
		that(b.text().contains("40.0 h") && b.text().contains("250 an hour"), b.text());
		that(!Payback.of(new Payback.Seen(10_000, 0, 100, 600, 50, 5, 2, 0, 24, 0)).known(), "two sales say nothing");
		that(!Payback.of(new Payback.Seen(10_000, 0, 0, 600, 50, 5, 9, 0, 24, 0)).known(), "never seen to give anything");
		done(CapitalTest.class);
	}
}
