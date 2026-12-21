package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import java.util.*;

public final class TraceTest {
	static String change(int tick, int x, int y, int z, String was, String now) { return "{\"action\":\"blockChange\",\"tick\":" + tick + ",\"part\":0,\"data\":[[" + x + "," + y + "," + z + "],\"Block{minecraft:" + was + "}\",\"Block{minecraft:" + now + "}[axis=y]\"]}"; }
	static String use(int tick, int x, int y, int z, String face, String held) { return "{\"action\":\"use\",\"tick\":" + tick + ",\"part\":0,\"data\":{\"target\":[" + x + "," + y + "," + z + "],\"face\":\"" + face + "\",\"held\":\"minecraft:" + held + "\"}}"; }
	static String body(int tick, double x, double yaw) { return "{\"action\":\"move\",\"tick\":" + tick + ",\"data\":{\"x\":" + x + ",\"y\":64,\"z\":0.5,\"yaw\":" + yaw + ",\"pitch\":0}}"; }
	public static void main(String[] a) {
		same("minecraft:oak_log", Trace.id("Block{minecraft:oak_log}[axis=y]"), "id out of the game's text");
		same("minecraft:stone", Trace.id("minecraft:stone[x=1]"), "short form");
		// the player: a row of five stones broken 18 ticks apart, a row of four placed 3 ticks apart
		List<String> l = new ArrayList<>(List.of("{\"action\":\"begin\",\"tick\":0,\"part\":0}", "not json", "{\"action\":\"slot\",\"tick\":1}"));
		for (int i = 0; i < 5; i++) l.add(change(20 + 18 * i, i, 64, 2, "stone", "air"));
		l.add(change(95, 40, 64, 40, "grass_block", "dirt"));
		l.add(change(96, 3, 64, 2, "air", "stone")); // came by itself: nobody used anything there
		for (int i = 0; i < 4; i++) { l.add(use(300 + 3 * i, 5, 64 - 1, i, "UP", "cobblestone")); l.add(change(301 + 3 * i, 5, 64, i, "air", "cobblestone")); }
		Trace t = Trace.coach("you", l);
		same(5L, t.marks.stream().filter(m -> m.kind() == Trace.Kind.BREAK).count(), "five breaks");
		same(4L, t.marks.stream().filter(m -> m.kind() == Trace.Kind.PLACE).count(), "four placed, verified");
		same(1, t.unread, "one line is no line");
		same(Map.of("slot", 1), t.other, "an action nobody here knows is named, not dropped");
		same(null, t.pace, "no positions in it: no idle time made up");
		var s = Compare.side(t);
		near(18, s.gapBreak(), 0, "ticks between breaks");
		near(3, s.gapPlace(), 0, "ticks between placements");
		that(Double.isNaN(s.idle()) && Double.isNaN(s.walked()), "unknown stays unknown");
		// with strikes in the file only struck blocks count
		t = Trace.coach("you", List.of("{\"action\":\"attack\",\"tick\":5,\"data\":{\"target\":[1,64,1]}}", change(20, 1, 64, 1, "stone", "air"), change(21, 2, 70, 1, "oak_leaves", "air"), change(22, 3, 64, 1, "stone", "air")));
		same(1L, t.marks.stream().filter(m -> m.kind() == Trace.Kind.BREAK).count(), "only what was struck");
		// with positions
		l = new ArrayList<>();
		for (int i = 0; i < 200; i++) l.add(body(i, i < 100 ? i * .2 : 20, i < 50 ? i * 2 : 100));
		l.add(change(200, 21, 64, 0, "stone", "air"));
		l.add(change(201, 91, 64, 0, "stone", "air"));
		t = Trace.coach("you", l);
		same(1L, t.marks.stream().filter(m -> m.kind() == Trace.Kind.BREAK).count(), "a block far away is not his");
		near(.5, (double) t.pace.idle() / t.pace.ticks(), .02, "half the time nothing");
		near(19.8, t.pace.blocks(), .3, "blocks on foot");

		// the bot
		List<String> d = new ArrayList<>(List.of("{\"t\":1000,\"tick\":0,\"seed\":1}", "cut off {"));
		for (int i = 0; i < 4; i++) d.add("{\"t\":" + (1000 + 1000 * i) + ",\"tick\":" + 20 * i + ",\"broke\":\"" + i + ", 64, 0\",\"id\":\"minecraft:stone\",\"x\":0.5,\"y\":64,\"z\":2.5}");
		d.add("{\"t\":9000,\"tick\":160,\"pace\":200,\"idle\":50,\"turned\":80,\"moved\":100,\"held\":60,\"blocks\":24}");
		List<String> p = List.of("{\"t\":5000,\"pos\":\"1, 64, 9\",\"intended\":\"Block{minecraft:stone}\",\"observed\":\"Block{minecraft:stone}\",\"x\":1,\"y\":64,\"z\":7,\"yaw\":0,\"pitch\":30}", "{\"t\":5100,\"pos\":\"2, 64, 9\",\"intended\":\"Block{minecraft:stone}\",\"observed\":\"Block{minecraft:air}\",\"failure\":\"no\"}");
		Trace b = Trace.bot("bot", d, p);
		var q = Compare.side(b);
		same(4, q.breaks(), "breaks");
		same(1, q.places(), "only the placement that was seen");
		near(20, q.gapBreak(), 0, "ticks between them");
		near(.25, q.idle(), 1e-9, "idle");
		near(24 / 5.0, q.walked(), 1e-9, "walked per block");
		same(true, b.marks.getLast().tick() > 0, "clock set against ticks");
		var lines = Compare.lines(t, b);
		that(Compare.text(lines).stream().anyMatch(x -> x.contains("nothing happening") && x.contains("you 0.5") && x.contains("bot 0.25")), "side by side: " + Compare.text(lines));
		that(lines.stream().anyMatch(x -> x.note().equals("not in the recording")), "what one of them lacks is said");
		Trace two = Trace.bot("bot", List.of("{\"tick\":500,\"broke\":\"0 1 0\",\"id\":\"a\"}", "{\"tick\":3,\"broke\":\"0 1 1\",\"id\":\"a\"}"), List.of());
		Trace mixed = Trace.bot("bot", List.of("{\"t\":1000,\"tick\":500,\"broke\":\"0 1 0\",\"id\":\"a\"}", "{\"t\":90000,\"tick\":3,\"broke\":\"0 1 1\",\"id\":\"a\"}"), List.of("{\"t\":90500,\"pos\":\"1, 64, 9\",\"intended\":\"Block{a}\",\"observed\":\"Block{a}\"}"));
		same(mixed.marks.get(1).part(), mixed.marks.getLast().part(), "a placement belongs to the run it was made in");
		near(10, Compare.side(mixed).turn(), 0, "so the time from a broken block to the next click is known");
		that(two.marks.get(1).tick() > two.marks.get(0).tick() + Compare.CHAIN, "another run does not follow on");

		// patterns
		t = new Trace("x");
		for (int i = 0; i < 6; i++) t.marks.add(new Trace.Mark(0, 10 + 5 * i, Trace.Kind.BREAK, new Cell(i, 64, 0), "stone", new double[]{i - 1.5, 63, .5})); // a row to the east, walked along two behind
		for (int i = 0; i < 6; i++) t.marks.add(new Trace.Mark(0, 500 + 5 * i, Trace.Kind.BREAK, new Cell(9, 64, i), "dirt", new double[]{9.5, 63, i - 1.5})); // the same to the south
		for (int i = 0; i < 4; i++) for (int k = 0; k < 2; k++) t.marks.add(new Trace.Mark(0, 900 + 6 * i + 3 * k, Trace.Kind.PLACE, new Cell(30, 64 + k, -i), "plank", null)); // two high, northwards
		var all = Patterns.of(t);
		same(2, all.size(), "two patterns: " + all);
		var row = all.getFirst();
		same(List.of(new Patterns.Step(1, 0, 0)), row.unit(), "one forward");
		same(2, row.seen(), "east and south are the same");
		same(5, row.times(), "five steps");
		near(5, row.ticks(), 0, "five ticks each");
		that(row.walks(), "the feet went along");
		near(-2, row.stand()[0], 1e-9, "two behind");
		same(List.of("dirt", "stone"), row.what(), "on what");
		var wall = all.get(1);
		same(List.of(new Patterns.Step(0, 1, 0), new Patterns.Step(1, -1, 0)), wall.unit(), "up, then on and down");
		same(null, wall.stand(), "not recorded");
		same(List.of(new Cell(0, 5, 0), new Cell(0, 6, 0), new Cell(-1, 5, 0), new Cell(-1, 6, 0), new Cell(-2, 5, 0)), Patterns.apply(wall, new Cell(0, 5, 0), -1, 0, 2), "the same westwards");
		same(new Cell(0, 63, -2), Patterns.stand(row, new Cell(0, 64, 0), 0, 1), "stands behind it");
		for (int quarter = 0; quarter < 4; quarter++) { var st = Patterns.turn(3, 1, -2, quarter); same(List.of(3, 1, -2), Arrays.stream(Patterns.back(st, quarter)).boxed().toList(), "turned and back " + quarter); }
		same(List.of(), Patterns.of(new Trace("empty")), "nothing");
		done(TraceTest.class);
	}
}
