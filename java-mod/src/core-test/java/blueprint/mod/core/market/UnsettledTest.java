package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Disk;
import java.util.*;

public final class UnsettledTest {
	static Delivery.Open open(String place, String item) { Delivery.Open o = new Delivery.Open(); o.id = "w-" + item; o.item = item; o.place = place; o.want = 64; o.cost = 900; return o; }
	public static void main(String[] a) {
		Unsettled u = new Unsettled(); Tries t = new Tries();
		same(null, u.enter("one"), "nothing yet");
		t.lost("hopper"); t.blocked.add("redstone");
		u.leave("one", open("one", "iron"), true, t, false);
		u.leave("two", open("two", "coal"), false, new Tries(), false); // a start on a third server
		u = Disk.GSON.fromJson(Disk.GSON.toJson(u), Unsettled.class);
		same(null, u.enter("three"), "another server"); same(null, u.enter(""), "nobody knows where"); same(Set.of("one", "two"), u.places.keySet(), "nothing is forgotten on the way");
		var p = u.enter("one"); same("iron", p.open.item, "back there it is settled first"); that(p.stoppedAt, "he looked for it"); same(Set.of("hopper", "redstone"), p.blocked, "not bought again"); same(Set.of("hopper"), p.lost, "nor this");
		same(null, u.enter("one"), "handed over once"); same("coal", u.enter("two").open.item, "the other one");
		u.leave("one", null, false, t, true); same(null, u.enter("one"), "the build is done: a clean start");
		u.leave("one", open("one", "iron"), false, t, true); p = u.enter("one"); same("iron", p.open.item, "but never an open purchase"); that(p.blocked.isEmpty(), "");
		u.leave("", open("one", "iron"), false, null, false); same("iron", u.enter("one").open.item, "the purchase knows best where it was"); u.leave("two", open("", "iron"), false, null, false); same("iron", u.enter("two").open.item, "an older file");
		p = Disk.GSON.fromJson("{\"places\":{\"x\":{}}}", Unsettled.class).enter("x"); that(p.open == null && p.lost.isEmpty() && p.blocked.isEmpty(), "missing fields");
		done(UnsettledTest.class);
	}
}
