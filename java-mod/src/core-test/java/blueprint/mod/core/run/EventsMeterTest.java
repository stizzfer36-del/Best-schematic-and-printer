package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.nio.file.*;
import java.util.*;

public final class EventsMeterTest {
	public static void main(String[] a) throws Exception {
		Events e = new Events(3); List<String> got = new ArrayList<>(); var h = e.on(Set.of(Events.Type.HURT, Events.Type.DIED), x -> got.add(x.type() + x.what())); e.once(Set.of(Events.Type.HURT), x -> x.n() > 2, x -> got.add("big"));
		e.on(Set.of(Events.Type.HURT), x -> { throw new IllegalStateException(); }); String[] t = {""}; e.trouble = s -> t[0] = s;
		e.fire(Events.Type.HURT, 1, "zombie", null, 1); e.fire(Events.Type.HURT, 2, "zombie", null, 5); e.fire(Events.Type.HURT, 3, "zombie", null, 5); e.fire(Events.Type.BAG_CHANGED, 4, "", "", 0); h.off(); e.fire(Events.Type.DIED, 5, "", "", 0);
		same(List.of("HURTzombie", "HURTzombie", "big", "HURTzombie"), got, "order, once, off"); that(t[0].contains("dropped"), "a broken listener is named"); same(3, e.since(0).size(), "only the last ones are kept"); same(1, e.since(5).size(), "since");
		long[] now = {100}; Events o = new Events(() -> now[0]); o.fire(Events.Type.THREAT, 7, "from a job", "", 0); now[0] = 140; o.fire(Events.Type.THREAT, 9000, "from another", "", 0); o.fire(new Events.Event(Events.Type.THREAT, 140, "whole", "", 0));
		same(List.of(100L, 140L, 140L), o.since(0).stream().map(Events.Event::tick).toList(), "one clock, whatever a job counts"); same(2, o.since(101).size(), "so that since() can be asked");
		Path f = Files.createTempDirectory("m").resolve("s.json"); Meter m = new Meter(f); same(null, m.guess("mine", "x"), "nothing known"); near(9, m.seconds("mine", "x", 3, 9), 0, "then the estimate");
		for (int i = 0; i < 40; i++) m.add("mine", "x", true, 10, 20, 0, i); near(2, m.guess("mine", "x").perPiece(), 1e-9, "seconds per piece"); near(1, m.guess("mine", "x").worked(), 1e-9, "always worked"); that(m.guess("mine", "x").sure() > .9, "sure after many alike"); that(m.guess("mine", "y").sure() < .4, "less sure about another");
		for (int i = 0; i < 40; i++) m.add("mine", "x", i % 2 == 0, i % 2 == 0 ? 10 : 0, 20, 0, i); near(.5, m.guess("mine", "x").worked(), .12, "half fails now"); m.save(); near(m.guess("mine", "x").worked(), new Meter(f).guess("mine", "x").worked(), 1e-12, "kept"); m.add("mine", "x", true, Double.NaN, 1, 0, 1); that(m.guess("mine", "x").perPiece() > 0, "nonsense is left out");
		Files.writeString(f, "{broken"); same(null, new Meter(f).guess("mine", "x"), "a broken file starts anew"); that(Files.exists(f.resolveSibling("s.json.broken")), "and is kept beside"); 
		m = new Meter(null); m.add("buy", "", false, 0, 5, 0, 1); m.add("buy", "", true, 2, 5, 20, 2); near(10, m.guess("buy", "").cost(), 1e-9, "a failure before it does not halve the first price");
		long[] now = {100}; Events c = new Events(() -> now[0]); c.fire(Events.Type.HURT, 7, "", "", 1); now[0] = 101; c.fire(new Events.Event(Events.Type.HURT, 900, "", "", 1)); same(List.of(100L, 101L), c.since(0).stream().map(Events.Event::tick).toList(), "one clock, whatever each part counts in"); same(1, c.since(101).size(), "so since() holds");
		c.on(Set.of(Events.Type.HURT), x -> { throw new NoSuchMethodError("old plugin"); }); c.trouble = s -> t[0] = s; c.fire(Events.Type.HURT, 0, "", "", 1); that(t[0].contains("old plugin"), "a plugin for another version does not end the game"); done(EventsMeterTest.class);
	}
}
