package blueprint.mod.core.project;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.project.Work.State;
import java.util.*;

/** What the queue books of a job that was cut short, and whose goods are whose. */
public final class QueueTest {
	public static void main(String[] a) {
		cut();
		loads();
		holds();
		done(QueueTest.class);
	}
	static void cut() {
		Work w = new Work("w", "MINE", "iron", 64);
		same(64, w.rest(), "all of it");
		w.cut(40, false);
		same(24, w.rest(), "the next try gets the rest only");
		w.cut(-5, false);
		same(24, w.rest(), "what was used up meanwhile is not taken back");
		w.cut(3, true);
		same(64, w.rest(), "a death loses what was carried");
		w.gained = Integer.MAX_VALUE;
		same(1, w.rest(), "never less than one");
		Work sell = new Work("s", "SELL", "iron", 128);
		sell.gained = 64;
		sell.cut(9, true);
		same(64, sell.gained, "what is up for sale stays there");
		Work oven = new Work("o", "SMELT", "glass", 512).seconds(188);
		same(1800 + 6144.0, oven.longest(), "the furnace needs its time");
		oven.gained = 64;
		oven.cut(30, false);
		same(64, oven.gained, "the furnace counts for itself");
		same(1800.0, new Work("g", "GATHER", "dirt", 512).seconds(100).longest(), "half an hour at least");
		same(4000.0, new Work("g", "GATHER", "dirt", 512).seconds(500).longest(), "or eight times as long as expected");
	}
	static void loads() {
		Project p = new Project("p", "", "p");
		Work stage = p.add("stage", "STAGE", "0", 0).recheck(), build = p.add("build", "BUILD", "0", 0).after("stage");
		int size = 9000, stands = 0, runs = 0;
		while (stands < size && runs++ < 50) {
			p.done(stage, "", 1);
			int put = Math.min(2000, size - stands);
			stands += put;
			build.gained += put;
			if (stands == size) p.done(build, "", 1);
			else that(p.load(build, put, size), "load " + runs);
			if (stands < size) that(stage.state == State.TODO && build.state == State.TODO, "the supplies are looked at again");
		}
		that(p.ok() && runs == 5 && build.tries == 0, "five loads and no try used up");
		p.done(stage, "", 1);
		that(!p.load(build, 5, size), "a few blocks are no load");
		// something takes away what is built: it does not go on for ever
		int n = 0;
		for (build.gained = 0; n < 1000; n++) {
			build.gained += 100;
			if (!p.load(build, 100, 500)) break;
		}
		same(10, n, "twice the blueprint at most");
		Project q = new Project("q", "", "q");
		Work alone = q.add("sow", "BUILD", "0", 0);
		that(!q.load(alone, 500, 500), "without a supplies job nobody would bring more");
	}
	static void holds() {
		Map<String, Map<String, Integer>> all = new LinkedHashMap<>();
		all.put("build:a", Map.of("stone", 100));
		all.put("build:b", Map.of("stone", 10));
		all.put("build", Map.of("stone", 64, "glass", 5));
		same(110, Supplies.held(all, Set.of(), "build", Set.of("build:a"), "stone"), "the same goods under two names count once");
		same(5, Supplies.held(all, Set.of(), "build", Set.of("build:a"), "glass"), "what only the second name holds counts");
		same(174, Supplies.held(all, Set.of(), "build", Set.of(), "stone"), "different builds add up");
		same(10, Supplies.held(all, Set.of("build:a", "build"), "build", Set.of("build:a"), "stone"), "its own is free");
		same(Set.of("build:b", "build:c"), Supplies.after(List.of("build:a", "build:b", "build:c"), "build:a"), "the first takes what the others hold");
		same(Set.of(), Supplies.after(List.of("build:a", "build:b"), "build:b"), "the last takes from nobody");
		same(64, Supplies.may(100, 64, 0, 64), "the first of two builds gets all it needs");
		same(36, Supplies.may(100, 64, 64, 64), "the second gets what is left");
		same(36, Supplies.may(100, 64, 0, 0), "what the first would only craft away stays held for the second");
		same(0, Supplies.may(10, 64, 0, 0), "never less than nothing");
		same(Set.of(), Supplies.after(List.of("build:a"), "x"), "not in the queue: from nobody");
		same(0, Supplies.held(Map.of(), Set.of(), "build", Set.of(), "stone"), "nobody holds anything");
		that(Supplies.felled("minecraft:oak_log") && !Supplies.felled("minecraft:stripped_oak_log") && !Supplies.felled("minecraft:mushroom_stem"), "what a tree gives");
	}
}
