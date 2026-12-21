package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Disk;

public final class TakingsTest {
	static void none(double v, String why) { that(Double.isNaN(v), why + ": " + v); }
	public static void main(String[] a) {
		near(500, Takings.seen(1_000, 1_500, 0, 1), 0, "told exactly"); near(300, Takings.seen(1_000, 1_500, 200, .01), 0, "a listing brought 200 of it"); near(0, Takings.seen(1_000, 1_000, 0, 1), 0, "nothing"); near(0, Takings.seen(1_000, 900, 0, 1), 0, "less than nothing");
		none(Takings.seen(1_250_000, 1_250_000, 0, 10_000), "1.25M hides 500"); none(Takings.seen(1_250_000, 1_260_000, 0, 10_000), "one step can be 500 as well"); near(200_000, Takings.seen(1_250_000, 1_450_000, 0, 10_000), 0, "this is seen");
		none(Takings.seen(999_999, 1_010_000, 0, 10_000), "exact before, rough after"); none(Takings.seen(-1, 5_000, 0, 1), "never read before"); none(Takings.seen(5_000, Double.NaN, 0, 1), "nor after");
		Tries t = new Tries(); t.soldUnseen("cobble"); t.soldUnseen("cobble"); that(!t.unsold.contains("cobble"), "it may go on"); t.sold("cobble", true); t.soldUnseen("cobble"); t.soldUnseen("cobble"); that(!t.unsold.contains("cobble"), "counted anew after one that was seen"); t.soldUnseen("cobble"); that(t.unsold.contains("cobble"), "but not for ever");
		that(Disk.GSON.fromJson("{}", Tries.class).unseen != null, "an older file");
		done(TakingsTest.class);
	}
}
