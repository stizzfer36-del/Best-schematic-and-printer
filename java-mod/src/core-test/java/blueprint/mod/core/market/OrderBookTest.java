package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.OrderBook.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.UnaryOperator;

public final class OrderBookTest {
	static final long H = 3_600_000L, T = 1_000 * H;
	static final UnaryOperator<String> NAMES = id -> id.replace('_', ' ');
	public static void main(String[] a) throws Exception {
		Path dir = Files.createTempDirectory("orders"), f = dir.resolve("sub").resolve("orders.json");
		OrderBook b = OrderBook.load(f);
		same(Map.of(), b.open("house"), "nothing yet");
		// a crash right after the click: written down before, so it counts and is not ordered again
		b.send("house", "iron_ingot", 100, 12, 1200, T, T + 10 * H);
		b = OrderBook.load(f);
		same(Map.of("iron_ingot", 100), b.coming("house", T + H), "after a restart it is known");
		that(b.twice("house", "iron_ingot", 1, 100, T + H) != null, "the same need is not ordered twice");
		same(null, b.twice("house", "iron_ingot", 50, 150, T + H), "a grown need may be");
		that(b.twice("house", "iron_ingot", 51, 150, T + H) != null, "but no more than that");
		same(null, b.twice("house", "coal", 5, 0, T), "another thing"); same(null, b.twice("farm", "iron_ingot", 5, 5, T), "another build");
		same(0, b.flagged("house", T + 60_000).size(), "a minute is nothing"); same(1, b.flagged("house", T + H).size(), "not sure whether it stands");
		that(OrderBook.say(b.flagged("house", T + H).getFirst(), "Iron Ingot", T + H).contains("did not see"), "said");
		b.stands(b.standing().getFirst()); b = OrderBook.load(f); same(State.STANDS, b.standing().getFirst().state, "kept"); same(0, b.flagged("house", T + H).size(), "sure now");
		// the balance tells later how one ended that nobody saw end
		OrderBook c = OrderBook.load(null);
		c.send("house", "sand", 64, 2, 128, T, 0); that(!c.settle("house", "sand", 64, 2, T + 50, true), "it was in there already"); same(State.STANDS, c.standing().getFirst().state, "now it is sure"); that(!c.settle("house", "sand", 64, 2, T + 50, false), "what stands is not taken out");
		Order gone = c.send("house", "clay", 64, 2, 128, T, 0); that(c.settle("house", "clay", 64, 2, T, false), "never paid"); that(!c.standing().contains(gone), "out"); that(!c.settle("house", "clay", 64, 2, T, false), "once");
		that(c.settle("house", "clay", 64, 2, T, true), "taken for refused, but it was paid"); same(64, c.coming("house", T + H).get("clay"), "counted on again"); near(256, c.tied("house", T + H), 1e-9, "both"); that(!c.settle("house", "clay", 64, 2, T, true), "once");
		// money
		near(1200, b.tied("house", T), 1e-9, "all of it is out"); near(0, b.tied("farm", T), 0, ""); near(0, b.tied("house", T + 11 * H), 0, "late: nobody waits for it");
		// partly filled, then all
		that(!b.due("house", T + 60_000, H / 6), "just ordered"); that(b.due("house", T + H, H / 6), "time for a look");
		b.fetched("house", Map.of("iron_ingot", 40), T + H); same(60, b.open("house").get("iron_ingot"), "what is left"); near(720, b.tied("house", T + H), 1e-9, "the rest is tied up"); that(!b.due("house", T + H + 1000, H / 6), "looked just now");
		b.fetched("house", Map.of(), T + 2 * H); same(60, b.open("house").get("iron_ingot"), "nothing came");
		b.fetched("house", Map.of("iron_ingot", 70), T + 3 * H); same(Map.of(), b.open("house"), "all there, more does no harm"); same(new OrderBook.Record(1, 0, 3), b.record("iron_ingot", T + 4 * H), "learned"); near(0, b.tied("house", T + 3 * H), 0, "nothing tied up");
		// the oldest first, those of this build before others
		Order one = b.send("house", "coal", 10, 1, 10, T, 0), two = b.send("farm", "coal", 10, 1, 10, T - H, 0), three = b.send("house", "coal", 10, 1, 10, T + 1, 0);
		same(T + OrderBook.PATIENT, one.until, "a date of its own"); b.fetched("house", Map.of("coal", 25), T + H);
		same(10, one.got, ""); same(10, three.got, ""); same(5, two.got, "what is too much was for the other one"); same(0, two.looks, "");
		// late: not counted on, still fetched, and said
		long late = two.until + 1; same(Map.of(), b.coming("farm", late), "not waited for"); same(Map.of("coal", 5), b.open("farm"), "still to be fetched"); same(1, b.flagged("farm", late).size(), "told"); that(OrderBook.say(two, "Coal", late).contains("take it back"), "what to do"); same(null, b.twice("farm", "coal", 9, 9, late), "may be got another way");
		that(b.due("farm", late, H), "first look"); two.looks = 10; two.lookedAt = late; that(!b.due("farm", late + 5 * H, H), "more rarely"); that(b.due("farm", late + 10 * H, H), "but never forgotten");
		same(1, b.record("coal", late).failed(), "a late one counts against it"); b.fetched("farm", Map.of("coal", 5), late + H); same(3, b.record("coal", late + H).filled(), "came after all"); same(0, b.record("coal", late + H).failed(), "");
		// nothing else to do
		b.send("house", "bone", 5, 1, 5, T, T + 9 * H); b.hurry("house", T + H); same(Map.of(), b.coming("house", T + H + 1), "waited long enough");
		// not made after all, or made up his mind
		Order no = b.send("house", "glass", 5, 1, 5, T, 0); b.drop(no); same(null, b.open("house").get("glass"), "never was"); same(0, b.record("glass", T).failed(), "nor does it count"); same(1, b.forget("house", "bone", T), "taken back"); same(0, b.forget("house", "bone", T), "once"); same(Map.of(), b.open("house"), ""); same(1, OrderBook.load(f).record("bone", T).failed(), "kept");
		// lines of the server
		b.send("house", "iron_ingot", 64, 1, 64, T, 0); b.send("house", "iron_ingot", 32, 1, 32, T, 0); b.send("house", "iron", 7, 1, 7, T, 0);
		same(null, b.told("Your order for Iron Ingot was cancelled", NAMES, T), "which one?"); same(null, b.told("<Max> your order for 64 iron ingot was cancelled", NAMES, T), "a player"); same(null, b.told("Max cancelled the order for 64 Iron Ingot", NAMES, T), "not his"); same(null, b.told("Your order for 64 Iron Ingot was not cancelled", NAMES, T), "not"); same(null, b.told("Your order for 64 Coal was cancelled", NAMES, T), "none of that");
		Order x = b.told("Your order for 64 Iron Ingots was cancelled, $64 refunded", NAMES, T); same(State.GONE, x.state, "over"); same(32, b.open("house").get("iron_ingot"), "the other stands");
		Order y = b.told("Your order of 32x Iron Ingot has been filled!", NAMES, T); that(y == null || y.ready, "may be fetched"); y = b.told("Your order for Iron Ingot has been completed", NAMES, T); that(y.ready && b.due("house", T, H), "at once"); b.fetched("house", Map.of("iron_ingot", 32), T + 1); same(Map.of("iron", 7), b.open("house"), "");
		// old counts, and files with holes
		b.adopt("tower", "sand", 30, T); b.adopt("tower", "sand", 30, T); same(Map.of("sand", 30), b.open("tower"), "taken over once"); same(0, b.flagged("tower", T + H).size(), "it stands");
		Files.writeString(f, "{\"orders\":[{\"item\":\"clay\",\"n\":4,\"at\":" + T + "},null,{\"n\":3},{\"item\":\"mud\",\"n\":2,\"state\":\"NEW\",\"build\":null}]}"); b = OrderBook.load(f); same(Map.of("clay", 4), b.coming("", T + H), "missing fields"); same(Map.of("clay", 4, "mud", 2), b.open(""), "an unknown state counts as open");
		Files.writeString(f, "{\"other\":1}"); same(0, OrderBook.load(f).standing().size(), ""); same(0, OrderBook.load(null).standing().size(), "no world"); OrderBook.load(null).send("", "x", 1, 1, 1, T, 0);
		// a file that cannot be written: nothing is made
		Path wall = dir.resolve("wall"); Files.writeString(wall, ""); OrderBook w = OrderBook.load(wall.resolve("orders.json")); boolean threw = false; try { w.send("", "x", 1, 1, 1, T, 0); } catch (java.io.IOException e) { threw = true; } that(threw && w.standing().isEmpty(), "not on record, not clicked");
		done(OrderBookTest.class);
	}
}
