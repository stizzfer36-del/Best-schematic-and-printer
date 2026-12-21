package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.run.Checkpoints.*;
import java.nio.file.*;
import java.util.*;

public final class CheckpointsTest {
	static Open o(Map<String, Fact> before) { return new Open("x", "k", "a", 0, before, Map.of(), 0); }
	static Outcome is(Map<String, Fact> before, Map<String, Double> now) { return Checkpoints.settle(o(before), now).outcome(); }
	public static void main(String[] a) throws Exception {
		Path dir = Files.createTempDirectory("checkpoints"), f = dir.resolve("deep").resolve("c.jsonl");
		Checkpoints c = new Checkpoints(f);
		String id = c.id("sell", 1000);
		that(c.begin(id, "sell", "dirt", 1000, Map.of("bag", new Fact(128, -64, 0, true), "money", new Fact(5, Double.POSITIVE_INFINITY, 0, false)), Map.of("n", "64")), "begun");
		that(!c.begin(id, "sell", "dirt", 1001, Map.of(), Map.of()), "not twice while it is open");
		that(!id.equals(c.id("sell", 1000)), "another id in the same moment");
		c.note(id, "object", "3 of 12", 1002);
		c.unknown(id, "no balance", 1003);
		same(Outcome.UNKNOWN, c.outcome(id), "open is unknown");

		// the game is closed here
		c = new Checkpoints(f);
		same("", c.trouble, "read without trouble");
		same(1, c.open().size(), "still open after a restart");
		Open o = c.open("sell").getFirst();
		same(Set.of("dirt", "64", "3 of 12", ""), Set.of(o.about(), o.note("n"), o.note("object"), o.note("none")), "with all that was noted");
		same(1, o.asked(), "and how often it was looked at");
		same(Double.POSITIVE_INFINITY, o.before().get("money").by(), "an unknown amount survives the file");
		same(0, c.open("list").size(), "by kind");
		that(!c.begin(id, "sell", "dirt", 2000, Map.of(), Map.of()), "not begun again after the restart either");
		c.done(id, "sold", 2001);
		same(0, c.open().size(), "ended");
		c = new Checkpoints(f);
		same(Outcome.DONE, c.outcome(id), "known as done after another restart");
		that(!c.begin(id, "sell", "dirt", 3000, Map.of(), Map.of()), "done is not done again");
		c.begin("b", "list", "dirt", 3000, Map.of(), Map.of());
		c.undone("b", "refused", 3001);
		same(Outcome.NOT_DONE, c.outcome("b"), "refused");
		that(c.begin("b", "list", "dirt", 3002, Map.of(), Map.of()), "what did not happen may be tried again");
		c.done("nobody", "", 3003);
		same(null, c.outcome("nobody"), "never begun");

		// cut off in the middle of a line, and fields that are missing
		Files.writeString(f, "{\"id\":\"old\"}\n{\"kind\":\"x\"}\n{\"id\":\"half\",\"ki", StandardOpenOption.APPEND);
		c = new Checkpoints(f);
		same(List.of("b", "old"), c.open().stream().map(Open::id).toList(), "half a line is passed over");
		same("", c.open().getLast().kind(), "missing fields are empty");
		c.begin("after", "k", "", 4000, Map.of(), Map.of());
		same(3, new Checkpoints(f).open().size(), "the next line is whole again");

		// it stays small
		for (int i = 0; i < 2000; i++) { String x = c.id("chest", i); c.begin(x, "chest", "1 2 3", i, Map.of(), Map.of()); c.done(x, "", i); }
		long lines = Files.readAllLines(f).size();
		that(lines <= Checkpoints.LONG + 3, "trimmed: " + lines);
		Checkpoints d = new Checkpoints(f);
		same(c.open(), d.open(), "what is open survives the trimming");
		same(Outcome.DONE, d.outcome(c.open().isEmpty() ? "" : last(f)), "the last ended ones are known");

		// did it happen?
		Map<String, Fact> list = Map.of("bag", new Fact(128, -64, 0, true));
		same(Outcome.DONE, is(list, Map.of("bag", 64.0)), "the stack is gone");
		same(Outcome.NOT_DONE, is(list, Map.of("bag", 128.0)), "it is all there");
		same(Outcome.UNKNOWN, is(list, Map.of("bag", 90.0)), "something in between");
		same(Outcome.UNKNOWN, is(list, Map.of()), "not seen");
		same(Outcome.UNKNOWN, is(list, Map.of("bag", Double.NaN)), "not known");
		Map<String, Fact> sell = Map.of("bag", new Fact(64, -64, 0, true), "money", new Fact(1000, Double.POSITIVE_INFINITY, 0, false));
		same(Outcome.DONE, is(sell, Map.of("bag", 0.0, "money", 1010.0)), "gone and paid");
		same(Outcome.UNKNOWN, is(sell, Map.of("bag", 0.0, "money", 1000.0)), "gone and not paid");
		same(Outcome.NOT_DONE, is(sell, Map.of("bag", 64.0, "money", 1500.0)), "still there: the money came from something else");
		Map<String, Fact> order = Map.of("money", new Fact(1_000_000, -500, 0, true)), rough = Map.of("money", new Fact(1_000_000, -500, 10_000, true));
		same(Outcome.DONE, is(order, Map.of("money", 999_500.0)), "paid");
		same(Outcome.NOT_DONE, is(order, Map.of("money", 1_000_000.0)), "not paid");
		same(Outcome.UNKNOWN, is(rough, Map.of("money", 1_000_000.0)), "told too roughly to be seen");
		Open paid = new Open("o", "order", "Coal", 1, order, Map.of(), 0);
		same(Outcome.NOT_DONE, Checkpoints.paid(paid, 1_000_000, 0).outcome(), "not a coin moved");
		same(Outcome.DONE, Checkpoints.paid(paid, 999_500, 0).outcome(), "paid");
		same(Outcome.UNKNOWN, Checkpoints.paid(paid, 1_000_200, 0).outcome(), "something was sold while he was away: it may be paid all the same");
		same(Outcome.UNKNOWN, Checkpoints.paid(paid, 999_980, 0).outcome(), "a sale of nearly the same sum");
		Map<String, Fact> both = Map.of("chest", new Fact(0, 64, 0, false), "bag", new Fact(64, -64, 0, false));
		same(Outcome.DONE, is(both, Map.of("chest", 64.0, "bag", 0.0)), "moved");
		same(Outcome.NOT_DONE, is(both, Map.of("chest", 0.0, "bag", 64.0)), "not moved");
		same(Outcome.UNKNOWN, is(both, Map.of("chest", 0.0, "bag", 0.0)), "lost on the way: they do not agree");
		same(Outcome.UNKNOWN, is(Map.of(), Map.of("bag", 1.0)), "nothing was counted before");

		// a folder that cannot be written: it still knows it, and says so
		Path file = dir.resolve("file");
		Files.writeString(file, "x");
		Checkpoints e = new Checkpoints(file.resolve("c.jsonl"));
		that(e.begin("x", "k", "", 1, Map.of(), Map.of()) && !e.trouble.isEmpty() && e.open().size() == 1, "in memory only");
		that(new Checkpoints(null).begin("x", "k", "", 1, Map.of(), Map.of()), "no world yet");
		done(CheckpointsTest.class);
	}
	private static String last(Path f) throws Exception { List<String> l = Files.readAllLines(f); String s = l.getLast(); return s.substring(s.indexOf("chest-"), s.indexOf('"', s.indexOf("chest-"))); }
}
