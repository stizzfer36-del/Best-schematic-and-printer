package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.run.Fallen.*;
import java.util.*;
import java.util.function.ToDoubleFunction;

public final class FallenTest {
	static final ToDoubleFunction<String> EACH = id -> switch (id) { case "pick" -> 1200; case "dirt" -> 1; case "odd" -> Double.POSITIVE_INFINITY; default -> 10; };
	static final Cell AT = new Cell(100, 60, 0);
	static final Piece PICK = new Piece("pick", 1, .5, 2), DIRT = new Piece("dirt", 64, 1, 0);
	static Fallen fell(String cause, Piece... p) { return new Fallen("over", AT, cause, List.of(p)); }
	static Here here(double blocks, boolean loaded, double preparing) { return new Here("over", blocks, 5, loaded, false, 1000, 0, 0, .6, preparing, 0); }
	static Do what(Fallen f, Here h) { return f.decide(h, EACH).what(); }
	static void ticks(Fallen f, int n) { for (int i = 0; i < n; i++) f.tick(true); }

	public static void main(String[] a) {
		carried();
		clock();
		choices();
		twice();
		done(FallenTest.class);
	}
	static void carried() {
		Carried c = new Carried();
		same(null, c.died(5, ""), "nobody looked");
		c.see(10, "over", AT, List.of(PICK, DIRT));
		c.see(15, "over", new Cell(0, 0, 0), List.of());
		Fallen f = c.died(16, "zombie");
		same(65, f.missing(), "the bag was empty a moment before the death was known");
		same(AT, f.at, "and the place is the one of then");
		same(null, c.died(17, ""), "told once");
		c.see(20, "over", AT, List.of(DIRT));
		same(null, c.died(100, ""), "too long ago");
		c.see(200, "over", AT, List.of(DIRT));
		for (int t = 205; t <= 230; t += 5) c.see(t, "over", AT, List.of());
		same(null, c.died(231, ""), "put away, not dropped");
	}
	static void clock() {
		Fallen f = fell("", PICK);
		for (int i = 0; i < 9000; i++) f.tick(false);
		same(Fallen.LIFE, f.left(), "not loaded: the time stands still");
		ticks(f, 5000);
		same(1000, f.left(), "loaded: it runs");
		same(null, f.late(200, 5, true, 0), "40 s of 50");
		that(f.late(200, 5, true, 20) != null, "not with 20 s of preparing before");
		that(f.late(600, 5, true, 0) != null, "120 s of 50");
		same(null, f.late(600, 5, false, 500), "from afar only the last part counts, 32 s");
		ticks(f, 1000);
		same("the five minutes are over", f.over(), "over");
		same(Do.LEAVE, what(f, here(5, true, Double.NaN)), "even when it is near");
		for (String s : List.of("lava", "void", "fire")) that(fell(s, PICK).over() != null, s + " leaves nothing");
	}
	static void choices() {
		near(1200 * .5 + 2 * 600 + 64, fell("", PICK, DIRT).worth(EACH), 1e-9, "half worn, two enchantments");
		near(3600, fell("", new Piece("odd", 1, 1, 0)).worth(EACH), 1e-9, "nobody knows how to get it");
		same(Do.GO, what(fell("", PICK), here(100, true, Double.NaN)), "good gear near by");
		same(Do.LEAVE, what(fell("", DIRT), here(300, true, Double.NaN)), "dirt is not worth two minutes");
		same(Do.LEAVE, what(fell("zombie", new Piece("x", 9, 1, 0)), new Here("over", 40, 5, true, true, 1000, 8, 0, 0, Double.NaN, 5000)), "not with better things on it into danger");
		same(Do.GO_AFTER_PREPARING, what(fell("zombie", PICK), here(100, true, 60)), "a monster waits there: armour first");
		same(Do.GO, what(fell("", new Piece("x", 30, 1, 0)), here(100, true, 60)), "for little, or without danger, at once");
		Fallen f = fell("zombie", PICK);
		ticks(f, 5000);
		same(Do.GO, what(f, here(100, true, 60)), "no time to prepare");
		same(Do.LEAVE, f.decide(new Here("nether", 10, 5, true, false, 1000, 0, 1, 1, Double.NaN, 0), EACH).what(), "another world");
		Here dark = new Here("over", 100, 5, false, true, 0, 0, 0, 0, Double.NaN, 0);
		same(Do.LEAVE, what(fell("", PICK), dark), "further than it may go now");
		that(fell("", PICK).more(), "but it may be asked again");
	}
	static void twice() {
		Fallen f = fell("", PICK, DIRT);
		f.found("dirt", 60);
		same(5, f.missing(), "found some");
		f.found("dirt", 60);
		that(!f.wants("dirt") && f.wants("pick"), "all of the dirt");
		Fallen near = new Fallen("over", new Cell(103, 60, 0), "", List.of(DIRT)), far = new Fallen("over", new Cell(500, 60, 0), "", List.of(DIRT));
		same(f, Fallen.again(f, far), "the better things stay the goal");
		same(1, f.missing(), "without the others");
		same(65, Fallen.again(f, near).missing(), "together");
		same(f, Fallen.again(f, null), "died with nothing on it");
		Fallen poor = fell("", new Piece("dirt", 3, 1, 0));
		same(far, Fallen.again(poor, far), "the new ones are better");
		same(far, Fallen.again(fell("lava", PICK), far), "the old ones are gone");
		that(f.risk(here(10, true, Double.NaN), 0) > fell("", PICK).risk(here(10, true, Double.NaN), 0), "every death there counts");
		f.trip();
		that(f.more(), "one more try");
		f.trip();
		same(Do.LEAVE, what(f, here(5, true, Double.NaN)), "then it is enough");
		f.found("pick", 1);
		f.found("dirt", 64);
		same("nothing of it is missing", f.over(), "all there");
	}
}
