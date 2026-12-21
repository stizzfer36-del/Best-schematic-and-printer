package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.plan.Minimums.*;
import blueprint.mod.core.project.*;
import java.nio.file.*;
import java.util.*;

/** What is on its way and for whom, and when a base gets something again. */
public final class MinimumsTest {
	static final long MIN = 60_000, HOUR = 60 * MIN;
	static final Lead HALF = i -> 1800;
	public static void main(String[] a) throws Exception {
		coming();
		rate();
		due();
		again();
		file();
		project();
		done(MinimumsTest.class);
	}

	static void coming() {
		Reserve r = new Reserve();
		r.expect("furnace", "farm", "glass", 64, 1000);
		r.expect("order", "house", "glass", 100, 5000);
		same(64, r.coming(Set.of("farm"), "glass", 500), "its own");
		same(100, r.coming(Set.of("house"), "glass", 500), "the farm's glass is not the house's");
		same(164, r.coming(Set.of("house", "farm"), "glass", 500), "one project under two names");
		same(0, r.coming(Set.of("shed"), "glass", 500), "nobody else counts on it");
		same(0, r.coming(Set.of("farm"), "sand", 500), "another item");
		same(0, r.free("farm", "glass", 0), "not here yet, so nobody may use it");
		r.expect("order", "house", "glass", 40, 5000);
		same(40, r.coming(Set.of("house"), "glass", 500), "a part came: told again, not added");
		r.over("furnace");
		same(0, r.coming(Set.of("farm"), "glass", 500), "here now, the stock counts it");
		r.over("furnace");
		same(40, r.coming(Set.of("house"), "glass", 5000), "until the last moment");
		same(0, r.coming(Set.of("house"), "glass", 5001), "never came");
		r.expect("x", "house", "glass", 5, 9000);
		r.expect("x", "house", "glass", 0, 9000);
		same(0, r.coming(Set.of("house"), "glass", 6000), "nothing left ends it");
	}

	static void rate() {
		Minimums m = new Minimums();
		same(0.0, m.perHour("coal"), "never seen");
		m.saw("coal", 100, 0);
		m.saw("coal", 90, 6 * MIN);
		near(10, m.perHour("coal"), .5, "ten in six minutes is not yet a hundred an hour");
		int left = 90;
		for (int i = 1; i <= 100; i++) {
			left -= 2;
			if (i % 20 == 0) left += 64; // new coal is no use
			m.saw("coal", left, 6 * MIN + i * 6 * MIN);
		}
		near(18, m.perHour("coal"), 1.5, "twenty an hour, less the one look in twenty that new coal hides");
		m.saw("coal", left - 50, 0);
		near(18, m.perHour("coal"), 1.5, "a clock set back changes nothing");
		m.saw("coal", left, 60 * HOUR);
		near(0, m.perHour("coal"), .5, "days without any use");
	}

	static void due() {
		Minimums m = new Minimums();
		Map<String, Want> w = Map.of("iron", new Want(64, 256), "food", new Want(16, 64));
		same(List.of(), m.due(w, Map.of("iron", new Stock(64, 0, 0), "food", new Stock(16, 0, 0)), HALF, 0), "just enough of both");
		List<Get> l = m.due(w, Map.of("iron", new Stock(63, 0, 0), "food", new Stock(16, 0, 0)), HALF, 0);
		same(1, l.size(), "only iron");
		same(new Get("iron", 63, 128, true, Double.POSITIVE_INFINITY), l.getFirst(), "and not just the one piece");
		same(65, l.getFirst().missing(), "missing");
		same(1, m.due(w, Map.of("iron", new Stock(100, 60, 0), "food", new Stock(16, 0, 0)), HALF, 0).size(), "a build holds 60 of the hundred");
		same(0, m.due(w, Map.of("iron", new Stock(100, 60, 24), "food", new Stock(16, 0, 0)), HALF, 0).size(), "24 are on their way for the stock");
		same(0, m.due(w, Map.of("iron", new Stock(100, 5000, 0), "food", new Stock(16, 0, 0)), HALF, 0).size(), "the build is short itself: its own supplies come first");
		same("food", m.due(w, Map.of("iron", new Stock(32, 0, 0)), HALF, 0).getFirst().item(), "none at all before half of it");
		// used up fast: asked for before it is below what should be there
		m.saw("food", 60, 0);
		m.saw("food", 40, HOUR);
		l = m.due(w, Map.of("iron", new Stock(64, 0, 0), "food", new Stock(30, 0, 0)), HALF, HOUR);
		same(1, l.size(), "20 an hour and half an hour to get more: 16 + 15");
		that(!l.getFirst().urgent(), "still above the minimum");
		near(1.5, l.getFirst().hours(), .01, "so long it lasts");
		same(64, l.getFirst().upTo(), "never more than the most");
		same(0, m.due(w, Map.of("iron", new Stock(64, 0, 0), "food", new Stock(31, 0, 0)), HALF, HOUR).size(), "31 are enough");
		same(0, m.due(w, Map.of("iron", new Stock(64, 0, 0), "food", new Stock(21, 0, 0)), i -> Double.NaN, HOUR).size(), "time not known: ten minutes");
		same(List.of(), m.due(Map.of("tools", new Want(1, 1)), Map.of("tools", new Stock(1, 0, 0)), HALF, HOUR), "one set of tools");
		same(1, m.due(Map.of("tools", new Want(1, 1)), Map.of(), HALF, HOUR).getFirst().upTo(), "one set again");
	}

	static void again() {
		Minimums m = new Minimums();
		Map<String, Want> w = Map.of("iron", new Want(64, 256));
		long t = 0;
		m.asked("iron", 10);
		same(Set.of("iron"), m.asked(), "asked");
		same(0, m.due(w, Map.of(), HALF, t).size(), "not twice");
		that(m.over("iron", 80, t), "some came");
		same(0, m.due(w, Map.of(), HALF, t + 4 * MIN).size(), "a short pause");
		same(1, m.due(w, Map.of(), HALF, t + 5 * MIN).size(), "then again");
		long last = 0;
		for (int i = 0; i < 9; i++) {
			m.asked("iron", 10);
			that(!m.over("iron", 10, t), "nothing came");
			long wait = 0;
			while (m.due(w, Map.of(), HALF, t + wait).isEmpty()) wait += 5 * MIN;
			that(wait >= last && wait <= 4 * HOUR, "longer each time, but it ends: " + wait / MIN);
			last = wait;
			t += wait;
		}
		same(4 * HOUR, last, "every four hours at last");
		same(1, m.due(w, Map.of(), HALF, t - 100 * HOUR).size(), "a clock set back does not stop it for ever");
		m.asked("iron", 0);
		m.takenOff(t);
		same(Set.of(), m.asked(), "taken off the queue");
		same(0, m.due(w, Map.of(), HALF, t + 59 * MIN).size(), "the player did not want it");
		same(1, m.due(w, Map.of(), HALF, t + 60 * MIN).size(), "an hour later");
	}

	static void file() throws Exception {
		Path f = Files.createTempDirectory("min").resolve("minimums.json");
		Minimums m = Minimums.load(f);
		m.saw("coal", 100, 0);
		m.saw("coal", 60, 2 * HOUR);
		m.asked("coal", 60);
		m.save(f);
		m = Minimums.load(f);
		near(20, m.perHour("coal"), .01, "still known");
		same(Set.of("coal"), m.asked(), "and what was asked for");
		m.saw("coal", 5, 9 * HOUR);
		near(20, m.perHour("coal"), .01, "what went while the game was closed is not counted");
		Files.writeString(f, "{\"items\":{\"a\":null,\"b\":{},\"c\":{\"used\":-3,\"hours\":\"NaN\"}}}");
		m = Minimums.load(f);
		same(0.0, m.perHour("b") + m.perHour("c"), "parts missing or wrong");
		same(0.0, Minimums.load(null).perHour("a"), "no world yet");
	}

	static void project() throws Exception {
		Project p = Templates.restock("p1", new Templates.Facts(1, true, 5, 2, 0), true, 20, 48, Map.of("minecraft:iron_ingot", 128));
		same(List.of("EQUIP", "FOOD", "MINE", "STAGE", "STORE"), p.works.stream().map(w -> w.kind).toList(), "its jobs");
		same(List.of(), p.problems(), "in order");
		same(25, p.get("food").amount, "20 more than the five in the bag");
		same(Map.of("minecraft:iron_ingot", 128), p.get("items").gives, "the bill");
		for (Work w : List.copyOf(p.works)) p.give(w, "no way", 0);
		that(p.over() && p.ok(), "nothing of it stops the queue");
		p = Templates.restock("p2", new Templates.Facts(3, true, 9, 0, 0), false, 0, 0, Map.of("x", 1));
		same(1, p.works.size(), "only what is asked for");
		same(0.0, p.room(), "no money");
		// the settings of the queue
		Path f = Files.createTempDirectory("min").resolve("queue.json");
		Files.writeString(f, "{\"radius\":5}");
		Saved s = Saved.read(f);
		that(!s.restock && s.keep.isEmpty() && s.tryOut, "off in a file from before");
		Files.writeString(f, "{\"restock\":true,\"keep\":{\"a\":64,\"b\":0,\"c\":null,\"d\":99999}}");
		s = Saved.read(f);
		that(s.restock, "on");
		same(Map.of("a", 64, "d", 4096), s.keep, "only numbers that mean something");
		Files.writeString(f, "{\"keep\":null}");
		same(Map.of(), Saved.read(f).keep, "nothing marked");
	}
}
