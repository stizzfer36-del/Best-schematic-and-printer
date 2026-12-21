package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.io.IOException;
import java.nio.file.*;

public final class AllowanceTest {
	public static void main(String[] a) throws Exception {
		Path f = Files.createTempDirectory("allow").resolve("money.json");
		Allowance m = new Allowance(f);
		near(100, m.left("house", 100, 0), 0, "nothing used");
		var t = m.take("house", 60);
		near(40, m.left("house", 100, 0), 0, "the whole cap counts at once");
		near(40, new Allowance(f).left("house", 100, 0), 0, "also after a crash");
		m.settle(t, 25);
		near(75, m.left("house", 100, 0), 0, "the rest comes back");
		var u = m.take("house", 75);
		m.settle(u, Double.NaN);
		near(0, m.left("house", 100, 0), 0, "a cost nobody saw is the whole cap");
		near(100, m.left("farm", 100, 0), 0, "another build has its own limit");
		var v = m.take("farm", 10);
		m.settle(v, 500);
		near(90, m.left("farm", 100, 0), 0, "never more than the cap");
		var w = m.take("farm", 10);
		m.settle(w, -50);
		near(90, m.left("farm", 100, 0), 0, "money that came in meanwhile makes no room");
		near(50, m.left("farm", 100, 40), 0, "what the shop booked itself counts as well");
		near(100, m.left("farm", 100, 0), 0, "a new limit starts anew");
		throwing(IllegalArgumentException.class, () -> { try { m.take("farm", Double.NaN); } catch (IOException e) { throw new RuntimeException(e); } }, "no cap, no money");
		Path blocked = f.resolveSibling("file"); Files.writeString(blocked, "x");
		Allowance n = new Allowance(blocked.resolve("money.json"));
		boolean failed = false;
		try { n.take("house", 5); } catch (IOException e) { failed = true; }
		that(failed, "a limit that cannot be written is told"); near(0, n.used("house"), 0, "and nothing was taken");
		Files.writeString(f, "{}");
		near(7, new Allowance(f).left("house", 7, 0), 0, "a file without the fields");
		n.settle(null, 3); // the world changed in the middle of a purchase
		done(AllowanceTest.class);
	}
}
