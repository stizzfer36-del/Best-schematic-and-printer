package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Patience.*;
import java.util.*;

public final class PatienceTest {
	static Choice go(double now, double each, double hours, double chance, double free, double others) { return Patience.choose(new Ask("iron_ingot", 100, now, each, hours, chance, free, others, 1, 10)); }
	public static void main(String[] a) {
		double no = Double.NaN;
		that(go(1000, 7, 5, .95, 9000, 0).order(), "much cheaper, sure, and there is other work");
		that(!go(1000, 7, 5, no, 9000, 0).order(), "nobody knows: as before"); that(!go(1000, no, 5, .95, 9000, 0).order(), "no price"); that(!go(Double.POSITIVE_INFINITY, 7, 5, .95, 9000, 0).order(), "");
		that(!go(1000, 7, .1, .95, 9000, 0).order(), "needed at once"); that(!go(1000, 7, no, .95, 9000, 0).order(), "no idea when");
		that(!go(1000, 7, 5, .6, 9000, 0).order(), "too unsure for what it saves"); that(!go(1000, 9.9, 5, .99, 9000, 0).order(), "saves next to nothing");
		that(!go(1000, 7, 5, .95, 1600, 0).order(), "if it fails there would be no money to buy it"); that(go(1000, 7, 5, .95, 1700, 0).order(), "just enough"); that(!go(1000, 7, 5, .95, 1700, 1).order(), "the others need some too");
		that(!Patience.choose(new Ask("x", 100, 1000, 7, 5, .95, 9000, 0, 30, 10)).order(), "the second visit costs more than it saves"); that(!go(1000, 7, 5, .95, no, 0).order(), "money unknown");
		// the price
		near(8.5, Patience.offer(0, 10), 1e-9, "nobody else orders"); near(9.09, Patience.offer(9, 10), 1e-9, "a little over the best"); same(true, Double.isNaN(Patience.offer(9.9, 10)), "then buying is as good"); near(102, Patience.offer(100, 120), 1e-9, "whole coins"); same(true, Double.isNaN(Patience.offer(5, no)), ""); same(true, Double.isNaN(Patience.offer(5, 0)), "");
		// how likely
		var none = new OrderBook.Record(0, 0, no);
		same(true, Double.isNaN(Patience.chance(none, no, 100, 9, 10, 5)), "unknown stays unknown"); near(0, Patience.chance(none, 0, 100, 9, 10, 5), 0, "nobody trades it");
		that(Patience.chance(none, 200, 100, 9, 10, 5) > .95, "busy market"); that(Patience.chance(none, 200, 100, 9, 10, 5) > Patience.chance(none, 200, 100, 7, 10, 5), "a better price is served sooner"); near(0, Patience.chance(none, 200, 100, 4, 10, 5), 0, "nobody sells for less than half"); that(Patience.chance(none, 200, 1000, 9, 10, 5) < .6, "many take longer");
		near(.5, Patience.chance(new OrderBook.Record(1, 0, 5), no, 100, 9, 10, 5), 1e-9, "as it went before"); that(Patience.chance(new OrderBook.Record(1, 2, 1), no, 100, 9, 10, 9) < .6, "failed before"); near(0, Patience.chance(none, 200, 100, 9, 10, 0), 0, "no time");
		// other work
		Acquire.Scene s = new Acquire.Scene(); s.missing = Map.of("minecraft:cobblestone", 5000, "minecraft:iron_ingot", 100, "minecraft:redstone", 64); double h = Patience.meanwhile(s, "minecraft:iron_ingot"); near(.7 * 5000 / 3600, h, .05, "only what surely is got by hand"); near(0, Patience.meanwhile(s, "minecraft:cobblestone"), 0, ""); s.cannot = Set.of("minecraft:cobblestone"); near(0, Patience.meanwhile(s, "minecraft:iron_ingot"), 0, "");
		done(PatienceTest.class);
	}
}
