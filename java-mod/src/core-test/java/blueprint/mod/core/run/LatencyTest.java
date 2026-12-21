package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.run.Latency.Kind;
import java.nio.file.*;

public final class LatencyTest {
	private static void add(Latency l, Kind k, int n, int ticks) { for (int i = 0; i < n; i++) l.answered(k, ticks); }
	public static void main(String[] a) throws Exception {
		Latency l = new Latency();
		same(10, l.wait(Kind.PLACE, 10), "unknown: the old number");
		same(-1, l.high(Kind.PLACE), "unknown");
		that(Double.isNaN(l.takenBack(Kind.PLACE)), "no share yet");
		same("not known yet", l.line(), "log, unknown");
		add(l, Kind.PLACE, Latency.ENOUGH - 1, 14);
		same(10, l.wait(Kind.PLACE, 10), "too few answers change nothing");
		l.answered(Kind.PLACE, 14);
		same(24, l.wait(Kind.PLACE, 10), "a slow server gets longer: 14 and half of it and 3");
		same(60, l.wait(Kind.PLACE, 60), "long enough already");
		same(24, l.wait(Kind.BREAK, 10), "what is not known itself is at least as slow as the line");
		same(40, l.wait(Kind.SCREEN, 40, 20), "but not shortened by the line");
		add(l, Kind.PLACE, Latency.KEEP, 100);
		same(30, l.wait(Kind.PLACE, 10), "never more than three times");

		Latency q = new Latency();
		add(q, Kind.SCREEN, 20, 3);
		same(40, q.wait(Kind.SCREEN, 40), "never shorter unless asked");
		same(20, q.wait(Kind.SCREEN, 40, 20), "shorter, but not below the least");
		same(8, q.wait(Kind.SCREEN, 40, 5), "3 and half of it and 3");
		q.missed(Kind.SCREEN);
		same(40, q.wait(Kind.SCREEN, 40, 20), "after one miss the full old wait");
		q.missed(Kind.SCREEN); q.missed(Kind.SCREEN);
		same(80, q.wait(Kind.SCREEN, 40, 20), "after several in a row longer");
		for (int i = 0; i < 50; i++) q.missed(Kind.SCREEN);
		same(120, q.wait(Kind.SCREEN, 40, 20), "with an end");
		q.answered(Kind.SCREEN, 3);
		same(20, q.wait(Kind.SCREEN, 40, 20), "an answer ends that");
		q.answered(Kind.SCREEN, 200);
		same(3, q.high(Kind.SCREEN), "one odd answer of many does not count");
		q.answered(Kind.SCREEN, 5000); q.answered(Kind.SCREEN, -1);
		same(3, q.high(Kind.SCREEN), "a pause is no answer");
		add(q, Kind.SCREEN, Latency.KEEP, 30);
		same(48, q.wait(Kind.SCREEN, 40, 20), "it follows when the server gets slower");
		add(q, Kind.SCREEN, Latency.KEEP, 2);
		same(20, q.wait(Kind.SCREEN, 40, 20), "and quicker again");

		for (int i = 0; i < 90; i++) q.kept(Kind.PLACE, true);
		for (int i = 0; i < 10; i++) q.kept(Kind.PLACE, false);
		near(.1, q.takenBack(Kind.PLACE), 1e-9, "share taken back");
		add(q, Kind.PLACE, 20, 4);
		same("place 4 ticks (10 of 100 taken back), screen 2 ticks", q.line(), "log");
		for (int i = 0; i < 2000; i++) q.kept(Kind.PLACE, true);
		that(q.takenBack(Kind.PLACE) < .01, "old ones fade");

		Path d = Files.createTempDirectory("latency"), f = d.resolve("timing.json");
		same(10, Latency.load(f).wait(Kind.PLACE, 10), "no file");
		same(10, Latency.load(null).wait(Kind.PLACE, 10), "no world");
		new Latency().save(f);
		that(!Files.exists(f), "nothing learned, nothing written");
		l.save(f); l.save(null);
		Latency r = Latency.load(f);
		same(100, r.high(Kind.PLACE), "read again");
		add(r, Kind.PLACE, Latency.KEEP - Latency.OLD, 2);
		add(r, Kind.PLACE, Latency.OLD, 2);
		same(2, r.high(Kind.PLACE), "the last session goes out soon");
		Files.writeString(f, "{\"kinds\":{\"PLACE\":{},\"BREAK\":{\"ticks\":null,\"kept\":-5},\"SLOT\":null,\"LATER\":{\"ticks\":[1]},\"SCREEN\":{\"ticks\":[4,null,9999]}}}");
		same(10, Latency.load(f).wait(Kind.PLACE, 10), "missing fields");
		Files.writeString(f, "{}");
		same(10, Latency.load(f).wait(Kind.PLACE, 10), "empty");
		Files.writeString(f, "{broken");
		same(10, Latency.load(f).wait(Kind.PLACE, 10), "broken");
		done(LatencyTest.class);
	}
}
