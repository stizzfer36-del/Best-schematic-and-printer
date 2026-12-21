package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Ledger.Kind;
import java.util.*;

public final class ListingsTest {
	private static final String LOG = "minecraft:oak_log", IRON = "minecraft:iron_ingot";
	private static String name(String id) { return id.equals(LOG) ? "Oak Log" : id.equals(IRON) ? "Iron Ingot" : id; }
	private static Ledger ledger() {
		Ledger l = new Ledger(null);
		l.add(1, Kind.BALANCE, "", 0, 10_000, "", "", 0, "");
		l.add(2, Kind.LIST, LOG, -64, 0, "", "market", 9, "listed for 500");
		l.add(3, Kind.LIST, IRON, -32, 0, "", "market", 9, "perhaps listed for 1,250.50");
		return l;
	}
	private static Listings.Sale told(Ledger l, String line) { return Listings.told(Listings.open(l.all(), 9), line, ListingsTest::name); }
	private static List<Listings.Sale> shown(Ledger l, double balance, double step) { return Listings.shown(l.all(), balance, step, 9); }

	public static void main(String[] a) {
		Ledger l = ledger();
		same(2, Listings.open(l.all(), 9).size(), "two stand there");
		near(1250.5, Listings.open(l.all(), 9).getLast().price(), 0, "its price");
		same(0, Listings.open(l.all(), 9 + Listings.OLD).size(), "long over");

		// lines of the server
		for (String s : List.of("Bob bought your 64x Oak Log for $500", "Your Oak Log was sold to Bob for $500.00", "[AH] Your 64 Oak Logs sold for 500", "You sold 64x Oak Log to Bob for $500")) { var x = told(l, s); that(x != null && x.open().item().equals(LOG), s); near(500, x.money(), 0, s); }
		near(475, told(l, "Your Oak Log was sold for $475 after tax").money(), 0, "a share is kept");
		near(1250.5, told(l, "Zed purchased your Iron Ingot for $1.3K").money(), 0, "rounded: no more than was asked");
		for (String s : List.of("You bought 64x Oak Log for $500", "<Bob> I bought your Oak Log for $500", "Bob bought your Oak Log for $9,000", "Bob bought your Dark Oak Logbook for $500", "You listed 64 Oak Log for $500", "Your Oak Log was not sold for $500", "Your listing of Oak Log for $500 expired", "Bob bought your Diamond for $500", "Bob bought your Oak Log")) same(null, told(l, s), s);

		// both ways to see the same sale: booked once
		that(Listings.book(l, told(l, "Bob bought your Oak Log for $500"), "the server said so", "x", 5), "booked");
		same(1, Listings.open(l.all(), 9).size(), "that one is gone");
		same(null, told(l, "Bob bought your Oak Log for $500"), "said twice");
		same(0, shown(l, 10_500, .01).size(), "the balance holds it already");
		same(0, l.all().stream().filter(e -> e.item().equals(LOG)).mapToInt(Ledger.Entry::n).sum() + 64, "64 pieces went, not 128");
		same(1, l.all().stream().filter(e -> e.kind() == Kind.SELL).toList().size(), "one sale");

		near(0, Listings.lately(l.all()), 0, "no second balance yet"); l.add(6, Kind.BALANCE, "", 0, 10_700, "", "", 0, ""); near(500, Listings.lately(l.all()), 0, "200 came from elsewhere");
		// only the balance
		l = ledger();
		same(0, shown(l, 10_000, .01).size(), "nothing came in");
		same(0, shown(l, 10_321, .01).size(), "something else came in");
		var s = shown(l, 10_500, .01);
		same(1, s.size(), "the logs"); same(LOG, s.getFirst().open().item(), "the logs");
		same(2, shown(l, 11_750.5, .01).size(), "both");
		l.add(4, Kind.BUY, "minecraft:sand", 64, -100, "p", "", 0, "");
		same(LOG, shown(l, 10_400, 1).getFirst().open().item(), "something was bought in between");
		same(0, shown(l, 10_500, 1).size(), "and then this is not it");
		same(0, shown(l, 20_000, 10_000).size(), "1.25M says nothing about 500");
		that(Listings.book(l, shown(l, 10_400, 1).getFirst(), "the balance rose by it", "", 6), "booked"); that(!Listings.book(l, new Listings.Sale(new Listings.Open(2, LOG, 64, 500), 500), "", "", 7), "not twice");
		l.add(7, Kind.BALANCE, "", 0, 10_400, "", "", 0, "");
		same(null, told(l, "Bob bought your Oak Log for $500"), "told after the balance showed it");
		var fee = shown(l, 10_400 + 1_200, .01); same(1, fee.size(), "the last one, less a share"); near(1_200, fee.getFirst().money(), 1e-6, "what came in");

		// two choices fit: nothing is made up; two equal ones: the older
		l = ledger(); l.add(4, Kind.LIST, "minecraft:sand", -64, 0, "", "", 0, "listed for 500"); same(0, shown(l, 10_500, .01).size(), "logs or sand");
		l = ledger(); l.add(4, Kind.LIST, LOG, -64, 0, "", "", 0, "listed for 500"); same(2L, shown(l, 10_500, .01).getFirst().open().at(), "the older");
		l.add(5, Kind.CANCEL, LOG, 64, 0, "", "", 0, ""); same(2, Listings.open(l.all(), 9).size(), "taken back");
		done(ListingsTest.class);
	}
}
