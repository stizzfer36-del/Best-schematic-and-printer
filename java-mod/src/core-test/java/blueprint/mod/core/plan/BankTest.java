package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class BankTest {
	static final String IRON = "minecraft:raw_iron", SAND = "minecraft:sand", COAL = "minecraft:coal", PLANKS = "minecraft:oak_planks";
	static final double INF = Double.POSITIVE_INFINITY;
	static int pieces(Bank.Plan p, String kind) { return p.ovens().stream().flatMap(o -> o.fills().stream()).filter(f -> f.kind().equals(kind)).mapToInt(Bank.Fill::pieces).sum(); }
	static int fresh(Bank.Plan p) { return (int) p.ovens().stream().filter(o -> o.standing() < 0).count(); }
	static int coal(Bank.Plan p) { return p.ovens().stream().mapToInt(o -> o.fills().getFirst().fuel().pieces()).sum(); }
	public static void main(String[] a) {
		Map<String, Integer> coal = Map.of(COAL, 64);
		Bank.Plan p = Bank.plan(Map.of(IRON, 3), List.of(0.0), 0, 64, 3, Map.of(COAL, 1));
		same(1, p.ovens().size(), "three pieces and one coal: the one that stands");
		same(0, p.ovens().getFirst().standing(), "that one");
		same(new Fuel.Load(COAL, 1), p.ovens().getFirst().fills().getFirst().fuel(), "its fuel");
		near(Bank.FILL + 30, p.back(), 0, "filled, then ten seconds a piece");
		p = Bank.plan(Map.of(IRON, 24), List.of(0.0), 0, 64, 3, coal);
		that(p.ovens().size() >= 4 && p.back() < 75, "iron for a suit of armour, stone and coal in plenty: several at once, a third of the time");
		same(1, Bank.plan(Map.of(IRON, 6), List.of(0.0), 0, 8, 3, Map.of(COAL, 1)).ovens().size(), "little stone, one coal: one");

		p = Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 64, 3, coal);
		that(p.ovens().size() > 1 && fresh(p) == p.ovens().size() - 1, "a stack: more are set up");
		same(64, pieces(p, IRON), "all of it");
		that(p.seconds() < 200, "less than a third of the time of one furnace");
		same(8, coal(Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 64, 3, Map.of(COAL, 9))), "little coal: in eights, none is lost");
		that(p.back() <= p.seconds(), "back before all is out");
		int stack = p.ovens().size();
		same(1, Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 0, INF, coal).ovens().size(), "no stone to be had: one");
		same(2, Bank.plan(Map.of(IRON, 64), List.of(0.0), 1, 0, INF, coal).ovens().size(), "one is in the bag: two");
		same(2, Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 15, INF, coal).ovens().size(), "stone for one more");
		that(Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 0, 60, coal).ovens().size() == 1, "stone is far away: one");
		that(Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 0, 3, coal).ovens().size() <= stack, "stone that has to be dug first: not more than with it in the bag");

		p = Bank.plan(Map.of(IRON, 64), List.of(0.0, 2.0, 1.0, INF), 0, 0, INF, coal);
		same(List.of(0, 2, 1), p.ovens().stream().map(Bank.Oven::standing).toList(), "those that stand, the nearest first; one that cannot be reached is left out");

		// ---- fuel sets a limit ----
		same(null, Bank.plan(Map.of(IRON, 64), List.of(0.0), 0, 64, 3, Map.of()), "nothing to burn");
		same(null, Bank.plan(Map.of(), List.of(0.0), 0, 64, 3, coal), "nothing to smelt");
		p = Bank.plan(Map.of(IRON, 40), List.of(0.0, 0.0, 0.0, 0.0), 0, 0, INF, Map.of(COAL, 5));
		same(5, coal(p), "coal for forty, and no more is asked for");
		same(40, pieces(p, IRON), "all forty");
		p = Bank.plan(Map.of(PLANKS, 30, IRON, 30), List.of(0.0, 0.0), 0, 0, INF, Map.of(PLANKS, 99, COAL, 8));
		that(p.ovens().stream().allMatch(o -> o.fills().getFirst().fuel().item().equals(COAL)), "what is to be smelted is not burned");

		// ---- several kinds ----
		p = Bank.plan(Map.of(IRON, 40, SAND, 20), List.of(0.0, 0.0), 0, 0, INF, coal);
		same(40, pieces(p, IRON), "iron");
		same(20, pieces(p, SAND), "sand");
		for (Bank.Oven o : p.ovens()) for (Bank.Fill f : o.fills()) that(f.pieces() > 0 && f.pieces() <= Bank.LOAD, "a load is a stack at most");
		p = Bank.plan(Map.of(IRON, 20, SAND, 10), List.of(0.0), 0, 0, INF, coal);
		same(List.of(IRON, SAND), p.ovens().getFirst().fills().stream().map(Bank.Fill::kind).toList(), "one furnace: one kind after the other");
		same(null, p.ovens().getFirst().fills().getLast().fuel(), "fuel for later is got later");
		near(Bank.FILL + 200, p.back(), 0, "back when the first kind is done");
		near(Bank.FILL + 200 + Bank.EMPTY + Bank.FILL + 100 + Bank.EMPTY, p.seconds(), 1e-9, "and the end of it");

		// ---- a lot ----
		p = Bank.plan(Map.of(IRON, 1000), List.of(0.0), 0, 640, 3, coal);
		same(Bank.MOST, p.ovens().size(), "never more than that");
		same(1000, pieces(p, IRON), "nothing is lost");
		for (Bank.Oven o : p.ovens()) that(o.fills().size() > 1, "several rounds");
		for (int n = 1; n < 300; n += 7) {
			p = Bank.plan(Map.of(IRON, n), List.of(0.0, 1.0), 1, 20, 3, Map.of(PLANKS, 300));
			that(p != null, "a plan for " + n);
			same(n, pieces(p, IRON), "all of " + n);
			for (Bank.Oven o : p.ovens()) that(o.fills().getFirst().fuel().pieces() * 1.5 >= o.fills().getFirst().pieces(), "burns long enough");
		}
		done(BankTest.class);
	}
}
