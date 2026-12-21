package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.plan.Reserve;
import java.nio.file.*;
import java.util.*;

public final class LedgerReserveTest {
	public static void main(String[] a) throws Exception {
		Path f = Files.createTempDirectory("l").resolve("b.jsonl"); Ledger l = new Ledger(f); that(Double.isNaN(l.balance()), "no balance yet"); that(l.add(1, Ledger.Kind.BUY, "iron", 64, -500, "a1", "farm", 9, null), "booked"); that(!l.add(2, Ledger.Kind.BUY, "iron", 64, -500, "a1", "farm", 9, null), "not twice"); that(l.add(2, Ledger.Kind.FEE, "iron", 0, -5, "a1", "farm", 0, null), "another kind with the same id"); l.add(3, Ledger.Kind.BALANCE, "", 0, 1234.5, "", "", 0, "");
		Files.writeString(f, "{\"at\":4,\"ki", StandardOpenOption.APPEND); Ledger b = new Ledger(f); same(3, b.all().size(), "read again, the cut line left out"); near(1234.5, b.balance(), 0, "balance"); that(b.booked(Ledger.Kind.BUY, "a1"), "ids too"); b.add(5, Ledger.Kind.SELL, "iron", -1, 9, "s", "", 0, ""); same(4, new Ledger(f).all().size(), "the line after the cut one is whole");
		Reserve r = new Reserve(); r.hold("farm", Map.of("iron", 40, "dirt", 0)); r.hold("food", Map.of("wheat", 9)); same(24, r.free("shop", "iron", 64), "others keep theirs"); same(64, r.free("farm", "iron", 64), "its own"); same(Map.of("iron", 24), r.spare(Map.of("iron", 64, "wheat", 9)), "spare"); r.used("farm", "iron", 30); same(10, r.of("farm", "iron"), "used"); r.used("farm", "iron", 30); same(1, r.all().size(), "gone when used up");
		proceeds();
		done(LedgerReserveTest.class);
	}
	/** Listings against the balance. */
	private static void proceeds() {
		Ledger b = new Ledger(null);
		b.add(1, Ledger.Kind.BALANCE, "", 0, 10_000, "", "", 0, ""); same(null, Proceeds.since(b.all(), 0), "nothing listed");
		b.add(2, Ledger.Kind.LIST, "iron", -64, 0, "", "market", 0, "listed for 6400"); same(null, Proceeds.since(b.all(), 0), "not looked again yet");
		b.add(3, Ledger.Kind.BUY, "dirt", 64, -500, "", "", 0, ""); b.add(4, Ledger.Kind.LIST, "gold", -10, 0, "", "", 0, "perhaps listed for 1,250.50"); b.add(5, Ledger.Kind.BALANCE, "", 0, 9_500, "", "", 0, "");
		var t = Proceeds.since(b.all(), 0); near(0, t.came(), 0, "only the purchase shows"); near(7650.5, t.asked(), 1e-9, "both prices");
		b.add(6, Ledger.Kind.BALANCE, "", 0, 15_900, "", "", 0, ""); t = Proceeds.since(b.all(), 0); near(6400, t.came(), 1e-9, "the iron went"); near(-500, t.booked(), 0, "bought meanwhile");
		b.add(7, Ledger.Kind.BALANCE, "", 0, 99_000, "", "", 0, ""); near(7650.5, Proceeds.since(b.all(), 0).came(), 1e-9, "never more than was asked: the rest came from elsewhere");
		near(1250.5, Proceeds.since(b.all(), 4).asked(), 0, "from the second one on"); near(0, Proceeds.asked(b.all().get(2)), 0, "a purchase is no listing");
		// a sale that was recognized stands in the book itself: it is what the listing brought, and it ends no other listing
		b = new Ledger(null); b.add(1, Ledger.Kind.BALANCE, "", 0, 10_000, "", "", 0, ""); b.add(2, Ledger.Kind.LIST, "iron", -64, 0, "", "market", 0, "listed for 6400");
		var sold = Listings.shown(b.all(), 16_400, 1, 5); same(1, sold.size(), "the listing is seen to be sold"); same(true, Listings.book(b, sold.getFirst(), "test", "market", 5), "booked"); b.add(6, Ledger.Kind.BALANCE, "", 0, 16_400, "", "", 0, "");
		near(6400, Proceeds.since(b.all(), 0).came(), 1e-9, "a booked sale still counts as what the listing brought"); same(null, Proceeds.since(b.all(), 4), "the line that ends a listing is no new listing");
		near(6400, Listings.since(b.all(), "iron", 1), 0, "after the first look"); near(0, Listings.since(b.all(), "iron", 5), 0, "counted already"); near(0, Listings.since(b.all(), "gold", 0), 0, "something else");
	}
}
