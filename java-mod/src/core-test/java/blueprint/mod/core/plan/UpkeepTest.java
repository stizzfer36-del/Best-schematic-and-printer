package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.plan.Pressure.Flow;
import blueprint.mod.core.plan.Upkeep.*;
import java.util.*;
import java.util.function.ToIntFunction;

/** Room in the bag foretold, and old tools. */
public final class UpkeepTest {
	public static void main(String[] a) {
		pressure();
		flow();
		tools();
		done(UpkeepTest.class);
	}
	static final ToIntFunction<String> MOST = i -> i.equals("egg") ? 16 : 64;

	static void pressure() {
		double inf = Double.POSITIVE_INFINITY;
		var bag = List.of(new Pressure.Stack("cobble", 60, 64), new Pressure.Stack("coal", 64, 64));
		near(4 + 64, Pressure.lasts(bag, 1, Map.of("cobble", 1.0), MOST, inf), .02, "four on the old stack and one new stack");
		near(4, Pressure.lasts(bag, 0, Map.of("cobble", 1.0), MOST, inf), .02, "no empty slot");
		near(0, Pressure.lasts(bag, 0, Map.of("cobble", 1.0, "iron", .02), MOST, inf), .02, "iron has no place at all");
		near(4, Pressure.lasts(bag, 1, Map.of("cobble", 1.0), MOST, 2), .02, "a new pick will take the slot");
		near(68, Pressure.lasts(bag, 1, Map.of("cobble", 1.0), MOST, 500), .02, "the pick lasts longer than the room");
		near(32, Pressure.lasts(List.of(), 2, Map.of("egg", 1.0), MOST, inf), .02, "small stacks");
		that(Double.isInfinite(Pressure.lasts(bag, 0, Map.of(), MOST, inf)), "nothing comes in");
		that(Pressure.fits(bag, 2, Map.of("cobble", 68.0, "coal", 3.0), MOST) && !Pressure.fits(bag, 1, Map.of("cobble", 68.0, "coal", 3.0), MOST), "one slot each");
		that(Pressure.fits(bag, 1, Map.of("iron", .3, "gold", .2, "coal", .1), MOST), "rare drops do not ask for a slot each");
		double before = inf;
		for (int n = 0; n < 64; n++) {
			double now = Pressure.lasts(List.of(new Pressure.Stack("cobble", n, 64)), 1, Map.of("cobble", 1.0, "iron", .05), MOST, inf);
			that(now <= before + .02, "never more room with more in the bag");
			before = now;
		}
	}
	static void flow() {
		var f = new Flow(20, 100);
		f.look(Map.of("cobble", 10), 0);
		that(f.each() == null, "nothing seen yet");
		f.look(Map.of("cobble", 20, "coal", 1), 10);
		that(f.each() == null, "too little seen");
		f.look(Map.of("cobble", 30), 20);
		that(f.each() == null, "just before");
		f.look(Map.of("cobble", 44), 34);
		near(1, f.each().get("cobble"), .05, "one per block; what was used up is not taken off");
		that(f.each().get("coal") > 0 && f.each().get("coal") < .05, "coal is rare");
		f.skip();
		f.look(Map.of("cobble", 500), 40);
		near(1, f.each().get("cobble"), .05, "out of a chest: does not count");
		for (int i = 1; i <= 100; i++) f.look(Map.of("dirt", i * 10), 40 + i * 10);
		that(f.each().get("cobble") == null && Math.abs(f.each().get("dirt") - 1) < .05, "the new ground counts, the old one fades");
		f.look(Map.of("dirt", 5), 1);
		that(f.each() == null, "other work");
	}

	static Tool iron(int at, int left) { return new Tool(at, "iron", left, 250, false); }
	static void tools() {
		double inf = Double.POSITIVE_INFINITY;
		same(12, Upkeep.worn(250), "a twentieth");
		same(8, Upkeep.worn(59), "eight at least");
		same(36, Upkeep.joined(12, 12, 250), "and a twentieth on top");
		same(250, Upkeep.joined(200, 200, 250), "never more than new");
		var p = Upkeep.pair(List.of(iron(0, 12), iron(1, 100), iron(2, 5)));
		same(100 + 12 + 12, p.left(), "the worn one with the most in it goes to the good one");
		that(Upkeep.pair(List.of(iron(0, 100), iron(1, 90))) == null, "two good ones stay two");
		that(Upkeep.pair(List.of(iron(0, 245), iron(1, 10))) == null, "nothing is wasted");
		that(Upkeep.pair(List.of(iron(0, 10), new Tool(1, "iron", 10, 250, true))) == null, "enchantments stay on");
		that(Upkeep.pair(List.of(iron(0, 10), new Tool(1, "stone", 8, 131, false))) == null, "two materials");
		var worn = List.of(iron(0, 12), iron(1, 11));
		same(Do.USE, Upkeep.choose(List.of(iron(0, 200)), 100, 3, 250, 5, false).what(), "good for the work");
		same(Do.JOIN, Upkeep.choose(worn, 100, 3, 250, 180, false).what(), "iron has to be found first");
		same(Do.MAKE, Upkeep.choose(worn, 100, 3, 131, 5, false).what(), "a stone pick out of what is in the bag");
		same(Do.JOIN, Upkeep.choose(worn, 100, 3, 131, 5, true).what(), "but a slot is worth it");
		same(Do.JOIN, Upkeep.choose(worn, 100, 3, 0, inf, false).what(), "no new one");
		same(Do.MAKE, Upkeep.choose(List.of(new Tool(0, "diamond", 70, 1561, true)), 1, 3, 250, 180, false).what(), "the enchanted one is kept aside");
		same(Do.NOTHING, Upkeep.choose(List.of(iron(0, 5)), 1, 3, 250, inf, false).what(), "one worn one alone");
		near(0, Upkeep.spare(1000, 1561, true), 0, "plenty left");
		near(0, Upkeep.spare(80, 1561, false), 0, "plain tools are for use");
		that(Upkeep.spare(100, 1561, true) > Upkeep.spare(250, 1561, true) && Upkeep.spare(78, 1561, true) == 12, "dearer the less is left");
	}
}
