package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.nio.file.*;
import java.util.*;

public final class CorrectionsTest {
	private static void add(Corrections c, String kind, String ground, double model, double real) { c.add(kind, ground, model, real, c.factor(kind, ground, model)); }
	public static void main(String[] a) throws Exception {
		Path f = Files.createTempDirectory("c").resolve("moves.json");
		Corrections c = new Corrections(f);
		near(1, c.factor("stop", "ice", 1), 0, "nothing known");
		for (int i = 0; i < 7; i++) add(c, "stop", "ice", 1, 1.2);
		near(1, c.factor("stop", "ice", 1), 0, "too few");
		add(c, "stop", "ice", 1, 1.2);
		near(1.2, c.factor("stop", "ice", 1), 1e-9, "then the measured factor");
		near(1.2, c.factor("stop", "ice", .5), 1e-9, "a factor, so shorter slides too");
		near(1.1, c.factor("stop", "ice", 4), 1e-9, "never more than .4 blocks");
		near(1, c.factor("stop", "normal", 1), 0, "other ground knows nothing of it");
		near(1, c.factor("hop", "ice", 1), 0, "nor another motion");
		near(1, c.factor("stop", "ice", .01), 0, "nothing for a tiny slide");
		near(1, c.factor("stop", "ice", Double.NaN), 0, "nor for no number");
		add(c, "stop", "ice", 1, 9); add(c, "stop", "ice", 1, 0);
		near(1.2, c.factor("stop", "ice", 1), 1e-9, "a wild one changes nothing");
		c.add("stop", "ice", Double.NaN, 1, 1); c.add("stop", "ice", 1, Double.NaN, 1); c.add("stop", "ice", .01, 1, 1);
		near(1.2, c.factor("stop", "ice", 1), 1e-9, "no number is no sample");
		// kept
		c.save();
		near(1.2, new Corrections(f).factor("stop", "ice", 1), 1e-9, "kept on disk");
		Files.writeString(f, "{\"moves\":{\"stop|ice\":{},\"stop|normal\":null}}");
		near(1, new Corrections(f).factor("stop", "ice", 1), 0, "missing fields");
		add(new Corrections(f), "stop", "ice", 1, 1);
		// bounded
		Corrections g = new Corrections(null);
		for (int i = 0; i < 10; i++) { add(g, "gap", "normal", 3, 6); add(g, "stop", "slime", .5, 0); }
		near(1 + .2 / 3, g.factor("gap", "normal", 3), 1e-9, "a jump at most .2 blocks"); near(1.1, g.factor("gap", "normal", 1), 1e-9, "and a tenth"); near(.7, g.factor("stop", "slime", .5), 1e-9, "a slide at most three tenths");
		// noise without a direction
		Random r = new Random(4); Corrections n = new Corrections(null);
		for (int i = 0; i < 200; i++) { add(n, "stop", "normal", .4, .4 * (1 + (i % 2 == 0 ? .1 : -.1) * r.nextDouble())); near(1, n.factor("stop", "normal", .4), 0, "noise is not a correction"); }
		// the ground changed (another version, a potion): follows after a while, and never stays wrong
		Corrections o = new Corrections(null);
		for (int i = 0; i < 25; i++) add(o, "stop", "ice", 1, 1.2);
		int wrong = 0;
		for (int i = 0; i < 40; i++) { if (o.factor("stop", "ice", 1) != 1) wrong++; add(o, "stop", "ice", 1, 1); }
		that(wrong <= 8, "dropped when it makes it worse: " + wrong); near(1, o.factor("stop", "ice", 1), 0, "and gone");
		for (int i = 0; i < 9; i++) add(o, "stop", "ice", 1, .9);
		Corrections p = new Corrections(null);
		for (int i = 0; i < 25; i++) add(p, "stop", "ice", 1, 1.2);
		for (int i = 0; i < 5; i++) add(p, "stop", "ice", 1, 1); // dropped at the fifth
		for (int i = 0; i < 15; i++) add(p, "stop", "ice", 1, 1.2);
		near(1, p.factor("stop", "ice", 1), 0, "after a drop it wants more samples"); add(p, "stop", "ice", 1, 1.2); near(1.2, p.factor("stop", "ice", 1), 1e-9, "and learns again");
		// misses
		Corrections m = new Corrections(null); m.miss("gap", "normal", 1.05);
		for (int i = 0; i < 8; i++) add(m, "gap", "normal", 3, 3.15);
		near(1.05, m.factor("gap", "normal", 3), 1e-9, "a gap"); m.miss("gap", "normal", 1); m.miss("gap", "normal", 1.05); near(1.05, m.factor("gap", "normal", 3), 1e-9, "one miss"); add(m, "gap", "normal", 3, 3.15); m.miss("gap", "normal", 1.05); near(1.05, m.factor("gap", "normal", 3), 1e-9, "not in a row"); m.miss("gap", "normal", 1.05); near(1, m.factor("gap", "normal", 3), 0, "two in a row");
		// ground
		same(List.of("water edge", "sneaking", "ice", "slime", "soul sand", "step", "normal", "normal"), List.of(Corrections.ground(true, true, .6, 1, 0), Corrections.ground(false, true, .98, 1, 0), Corrections.ground(false, false, .98, 1, 0), Corrections.ground(false, false, .8, 1, 0), Corrections.ground(false, false, .6, .4, .875), Corrections.ground(false, false, .6, 1, .5), Corrections.ground(false, false, .6f, 1, 0), Corrections.ground(false, false, .6, 1, .9999)), "names of the ground");
		that(!m.table().isEmpty(), "a table");
	}
}
