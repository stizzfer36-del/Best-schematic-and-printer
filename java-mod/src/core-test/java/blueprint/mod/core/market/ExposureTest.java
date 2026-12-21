package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Exposure.*;
import blueprint.mod.core.market.Ledger.Kind;
import java.util.*;

public final class ExposureTest {
	static final Limits L = Exposure.USUAL;
	static Exposure of(Ledger b, double free, Map<String, Integer> idle) { return Exposure.of(b.all(), free, id -> idle.getOrDefault(id, 0), n -> n.equals("Sand") ? "sand" : n, 1000); }
	static Depth lots(int count, double price, int n) { return new Depth(Collections.nCopies(n, new Lot(count, price)), 2000); }
	public static void main(String[] a) {
		Ledger b = new Ledger(null);
		b.add(1, Kind.BUY, "stone", 100, -1000, "1", "remote", 0, "");
		b.add(2, Kind.BUY, "stone", 100, -3000, "2", "remote", 0, "");
		Exposure x = of(b, 6000, Map.of("stone", 200));
		near(4000, x.stock().get("stone"), 1e-6, "all of it lies there"); near(10_000, x.whole(), 1e-6, "");
		near(0, x.more("stone", L), 1e-6, "40 % is in stone already"); near(3000, x.more("sand", L), 1e-6, "70 % in goods at most");
		near(2000, of(b, 6000, Map.of("stone", 100)).stock().get("stone"), 1e-6, "half is used or needed: at the middle price"); that(of(b, 6000, Map.of()).stock().isEmpty(), "all of it built in: nothing is tied up any more");
		same(true, Double.isInfinite(of(b, Double.NaN, Map.of("stone", 200)).more("stone", L)), "no balance: nothing is judged"); near(0, of(b, -5, Map.of()).more("sand", L), 0, "below the reserve");
		// sold, and put up for sale
		b.add(3, Kind.SELL, "stone", -100, 1500, "", "", 0, "/sell"); near(2000, of(b, 6000, Map.of("stone", 100)).stock().get("stone"), 1e-6, "half is sold");
		b.add(4, Kind.LIST, "stone", -64, 0, "", "market", 0, "listed for 2000"); near(2000, of(b, 6000, Map.of("stone", 36)).stock().get("stone"), 1e-6, "a listing is not sold yet"); near(20 * 64, of(b, 6000, Map.of()).stock().get("stone"), 1e-6, "only the listing is left");
		// orders
		b = new Ledger(null); b.add(5, Kind.ORDER, "Sand", 100, -2000, "", "market", 0, ""); b.add(6, Kind.ORDER, "glass", 100, -9000, "", "shop", 0, "");
		x = of(b, 8000, Map.of()); near(2000, x.escrow().get("sand"), 1e-6, "under its name on the screen"); same(1, x.escrow().size(), "the build's own orders do not count"); near(1000, x.order("glass", L), 1e-6, "30 % in orders"); near(4000, x.more("glass", L), 1e-6, "one thing"); near(2000, x.more("sand", L), 1e-6, "the order counts for it");
		x = of(b, 8000, Map.of("sand", 40)); near(1200, x.escrow().get("sand"), 1e-6, "40 came"); near(800, x.stock().get("sand"), 1e-6, "");
		that(Exposure.of(b.all(), 1, i -> 0, i -> i, 8 * 24 * 3_600_000L).escrow().isEmpty(), "a week later it is over");
		// a list that is not for the build
		x = new Exposure(10_000, Map.of(), Map.of());
		Cut c = x.cut(List.of(new Want("stone", 640, 0, lots(64, 640, 20)), new Want("sand", 640, 0, lots(64, 640, 20)), new Want("odd", 7, 0, null)), L);
		same(Map.of("stone", 384, "sand", 256, "odd", 7), c.left(), "4000 for one thing, then what is left of 7000 for goods; no price seen: as it was"); same(Set.of("stone", "sand"), c.why().keySet(), "each is told"); that(c.why().get("stone").contains("40 %"), c.why().get("stone"));
		c = x.cut(List.of(new Want("stone", 640, 512, lots(64, 640, 20)), new Want("sand", 100, 0, lots(64, 64, 1))), L); same(Map.of("stone", 512, "sand", 100), c.left(), "512 are for the build; more sand is not for sale, that is no limit");
		x = new Exposure(Double.NaN, Map.of(), Map.of()); same(640, x.cut(List.of(new Want("stone", 640, 0, lots(64, 640, 20))), L).left().get("stone"), "no balance: as it was");
		// a project
		Want dear = new Want("dear", 1000, 0, lots(1, 100, 1000)), cheap = new Want("cheap", 1000, 0, lots(1, 1, 1000)), odd = new Want("odd", 5, 0, null);
		c = Exposure.even(List.of(dear, cheap, odd), 5000); same(Map.of("dear", 40, "cheap", 1000, "odd", 5), c.left(), "the cheap one gets all it needs, the dear one the rest");
		same(1000, Exposure.even(List.of(dear, cheap), 200_000).left().get("dear"), "enough for all"); same(50, Exposure.even(List.of(dear), 5000).left().get("dear"), "nothing else is needed: all the money");
		c = Exposure.even(List.of(dear, new Want("too", 1000, 0, lots(1, 200, 1000))), 5000); same(Map.of("dear", 26, "too", 12), c.left(), "half each, and the odd hundred to the first");
		c = Exposure.even(List.of(new Want("a", 64, 0, lots(64, 900, 1)), new Want("b", 64, 0, lots(64, 900, 1))), 1000); same(Map.of("a", 64, "b", 0), c.left(), "half the money buys neither stack: one is better than none");
		done(ExposureTest.class);
	}
}
