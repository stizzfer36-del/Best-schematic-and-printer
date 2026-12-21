package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class ScoreTest {
	public static void main(String[] a) {
		var sure = new Score.Option("sell", 100, 0, 60, 1, 0);
		var risky = new Score.Option("flip", 300, 0, 60, .2, 100);
		var slow = new Score.Option("mine", 150, 0, 7200, 1, 0);
		var unknown = new Score.Option("?", Double.NaN, 0, 0, Double.NaN, 0);
		var l = Score.rank(List.of(unknown, risky, slow, sure), 100);
		same(List.of("sell", "flip", "mine", "?"), l.stream().map(r -> r.option().id()).toList(), "sure and quick first, unknown last");
		same(-20.0, risky.worth(), "the loss counts");
		same(.5, unknown.chance(), "no idea is one half");
		done(ScoreTest.class);
	}
}
