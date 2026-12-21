package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.nio.file.*;
import java.util.*;
import java.util.function.ToDoubleFunction;

public final class LearnTest {
	static final List<String> WAYS = List.of("old", "new");
	/** n pieces of work of 20 blocks each; speed: blocks a second for a way. Returns how often "new" was taken. */
	static int work(Learn l, int n, Random r, double noise, ToDoubleFunction<String> speed, double fails) {
		int took = 0;
		for (int i = 0; i < n; i++) {
			String w = l.pick("order", "wall", WAYS);
			if (w.equals("new")) took++;
			double v = speed.applyAsDouble(w) * Math.exp(noise * r.nextGaussian());
			l.result("order", "wall", w, !w.equals("new") || r.nextDouble() >= fails, 20, 20 / v);
		}
		return took;
	}
	public static void main(String[] a) throws Exception {
		List<String> news = new ArrayList<>();
		// not marked as harmless: never anything but the present way, whatever the numbers say
		Learn l = new Learn(new Random(1));
		same(0, work(l, 200, new Random(2), 0, w -> 1, 0), "not harmless, not tried");
		for (int i = 0; i < 50; i++) l.result("order", "wall", "new", true, 100, 1);
		same("old", l.pick("order", "wall", WAYS), "and never taken over");
		// clearly faster: tried rarely, then taken over
		l = new Learn(new Random(1)).harmless("order");
		l.news = news::add;
		same(0, work(l, Learn.ENOUGH, new Random(2), .15, w -> 1, 0), "first the present way is measured");
		int tried = work(l, 24, new Random(3), .15, w -> w.equals("new") ? 1.5 : 1, 0);
		that(tried >= 1 && tried <= 10, "tried now and then: " + tried);
		work(l, 100, new Random(4), .15, w -> w.equals("new") ? 1.5 : 1, 0);
		same("new", l.now("order", "wall", WAYS), "a clear lead takes over");
		same(1, news.size(), "told once: " + news);
		same("old", l.now("order", "roof", WAYS), "other circumstances, nothing known");
		same("old", l.now("order", "wall", List.of("old", "third")), "a way that is not to be had now is not taken");
		work(l, 60, new Random(5), .15, w -> w.equals("new") ? 1.5 : 1, 0);
		same("new", l.now("order", "wall", WAYS), "and it is back when it can be had again");
		// saved and read
		Path dir = Files.createTempDirectory("learn"), f = dir.resolve("x/learned.json");
		l.save(f);
		Learn m = Learn.load(f).harmless("order");
		same("new", m.now("order", "wall", WAYS), "remembered");
		// it gets worse: back
		m.news = news::add;
		news.clear();
		work(m, 60, new Random(6), .15, w -> w.equals("new") ? .7 : 1, 0);
		same("old", m.now("order", "wall", WAYS), "worse than what it replaced: back");
		that(news.getFirst().contains("back from"), "said so: " + news);
		// no difference, or a small one: stays
		int wrong = 0;
		for (int s = 0; s < 200; s++) {
			Learn e = new Learn(new Random(s)).harmless("order");
			work(e, 300, new Random(1000 + s), .3, w -> 1, 0);
			if (e.now("order", "wall", WAYS).equals("new")) wrong++;
		}
		that(wrong <= 10, "chance alone rarely takes over: " + wrong + " of 200");
		// faster when it works, but it often fails
		l = new Learn(new Random(8)).harmless("order");
		work(l, 400, new Random(9), .1, w -> w.equals("new") ? 1.6 : 1, .3);
		same("old", l.now("order", "wall", WAYS), "failures weigh more than speed");
		// a much worse one is tried less and less
		l = new Learn(new Random(10)).harmless("order");
		int t = work(l, 1000, new Random(11), .1, w -> w.equals("new") ? .3 : 1, 0);
		that(t < 80, "hardly ever tried: " + t);
		// nonsense is not taken in
		l.result("order", "x", "old", true, 5, 0);
		l.result("order", "x", "old", true, Double.NaN, 5);
		l.result("order", "x", "old", true, 5, Double.POSITIVE_INFINITY);
		l.result("order", "x", null, true, 5, 5);
		same("old", l.pick("order", "x", WAYS), "still works");

		// one piece of work with two choices: never both tried at once, and only the tried one is judged
		l = new Learn(new Random(12)).harmless("order", "drops");
		int one = 0;
		for (int i = 0; i < 600; i++) {
			var r = l.round("wall");
			String o = r.pick("order", WAYS), d = r.pick("drops", List.of("24", "12"));
			same(o, r.pick("order", WAYS), "the same answer for the whole piece");
			boolean x = !o.equals(l.now("order", "wall", WAYS)), y = !d.equals(l.now("drops", "wall", List.of("24", "12")));
			that(!(x && y), "one at a time");
			that((x || y) == (r.trying() != null), "it says what it tries");
			if (x || y) one++;
			r.end(true, 20, 20 / (d.equals("12") ? 1.4 : 1));
		}
		that(one > 5, "something was tried");
		same("12", l.now("drops", "wall", List.of("24", "12")), "the better one of the second choice");
		same("old", l.now("order", "wall", WAYS), "the first has nothing to do with it");

		// fields missing or broken in the file
		Files.writeString(f, "{\"choices\":{\"order|wall\":{\"best\":\"new\"},\"order|roof\":{\"ways\":{\"old\":null}},\"q\":null}}");
		m = Learn.load(f).harmless("order");
		same("new", m.now("order", "wall", WAYS), "what is there is read");
		m.result("order", "wall", "new", true, 1, 1);
		m.pick("order", "roof", WAYS);
		Files.writeString(f, "no json");
		same("old", Learn.load(f).harmless("order").pick("order", "wall", WAYS), "a broken file: begun anew");
		same("old", Learn.load(null).harmless("order").pick("order", "wall", WAYS), "no world yet");

		stay(dir);
		done(LearnTest.class);
	}
	static Trace.Mark mark(long tick, Trace.Kind k, Cell c, double x) { return new Trace.Mark(0, tick, k, c, "minecraft:stone", new double[]{x, 64, .5}); }
	/** A player along a row of blocks two high: stays while the next one is no more than "line" away, otherwise steps to one and a half blocks before it. */
	static Trace player(double line, Trace.Kind k) {
		Trace t = new Trace("you");
		double x = .5;
		long tick = 0;
		for (int i = 2; i < 80; i++) {
			if (i + .5 - x > line) x = i - 1;
			t.marks.add(mark(tick += 10, k, new Cell(i, 65, 0), x));
		}
		return t;
	}
	static void stay(Path dir) throws Exception {
		Path f = dir.resolve("stay.json");
		Stay s = new Stay(f);
		that(Double.isNaN(s.reach(Trace.Kind.BREAK)), "nothing seen");
		that(s.learn("100", player(3, Trace.Kind.BREAK)) > 40, "decisions found");
		near(3, s.reach(Trace.Kind.BREAK), .5, "up to three blocks they stay");
		that(Double.isNaN(s.reach(Trace.Kind.PLACE)), "nothing known of placing");
		same("", s.told(Trace.Kind.PLACE), "and nothing said");
		that(s.told(Trace.Kind.BREAK).contains("up to"), s.told(Trace.Kind.BREAK));
		String told = s.told(Trace.Kind.BREAK);
		s.learn("100", player(3, Trace.Kind.BREAK));
		same(told, s.told(Trace.Kind.BREAK), "the same recording does not count twice");
		s.save();
		near(3, new Stay(f).reach(Trace.Kind.BREAK), .5, "remembered");
		// somebody who always stays: no line
		Stay q = new Stay(null);
		Trace t = new Trace("you");
		for (int i = 0; i < 60; i++) t.marks.add(mark(i * 10, Trace.Kind.BREAK, new Cell(1 + i % 4, 65, i % 2), .5));
		q.learn("1", t);
		that(Double.isNaN(q.reach(Trace.Kind.BREAK)), "always stays: no line made up");
		// steps that have nothing to do with the distance: no line
		q = new Stay(null);
		t = new Trace("you");
		Random r = new Random(3);
		for (int i = 0; i < 300; i++) t.marks.add(mark(i * 10, Trace.Kind.BREAK, new Cell(r.nextInt(4), 65, i % 2), r.nextInt(3)));
		q.learn("1", t);
		that(Double.isNaN(q.reach(Trace.Kind.BREAK)), "no line where there is none");
		// a recording without positions says nothing
		t = new Trace("you");
		for (int i = 0; i < 60; i++) t.marks.add(new Trace.Mark(0, i * 10, Trace.Kind.BREAK, new Cell(i, 65, 0), "", null));
		same(0, q.learn("2", t), "no feet, no decisions");
		Files.writeString(f, "{\"runs\":{\"1\":{\"breakStayed\":[1,2]},\"2\":null}}");
		that(Double.isNaN(new Stay(f).reach(Trace.Kind.BREAK)), "an odd file does no harm");
	}
}
