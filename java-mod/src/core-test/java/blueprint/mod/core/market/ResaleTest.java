package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Resale.Answer;
import java.util.*;

public final class ResaleTest {
	static Past past(String id, double usual, Past.Bid... b) { return new Past(id, 5, usual, usual, 5, 3, 4, List.of(b), true, 0); }
	static Quote quote(Lot... l) { return new Quote("x", List.of(l), 0, 1, true, true, true); }
	static Demand sells(double chance) { return new Demand() { @Override public double perHour(String id) { return 10; } @Override public double chance(String id, double each, int amount, double hours) { return amount <= 64 ? chance : 0; } }; }
	static Resale of(Quote q, Past p, Demand d, double money) { return Resale.of(q, p, Fees.ASSUMED, d, money, 2304, 64, 0, 0); }
	static void is(Answer want, String part, Resale r) { that(r.answer() == want && r.why().contains(part), "wanted " + want + " with \"" + part + "\", got " + r); }
	public static void main(String[] a) {
		Quote cheap = quote(new Lot(64, 640), new Lot(64, 1280), new Lot(64, 1300));
		// orders
		Resale r = of(cheap, past("x", 12, new Past.Bid(15, 100)), Demand.UNKNOWN, 1e6);
		is(Answer.WORTH, "quicker", r); same(64, r.pieces(), "the second stack costs more than they pay"); near(64 * 15 * .95 - 640, r.profit(), 1e-6, ""); near(.9 * 912 - 640, r.expected(), 1e-6, "one in ten times nobody takes it");
		is(Answer.NOT, "whole lots", of(cheap, past("x", 12, new Past.Bid(15, 40)), sells(0), 1e6));
		is(Answer.NOT, "too little", of(cheap, past("x", 10.4, new Past.Bid(11, 64)), sells(1), 1e6)); is(Answer.NOT, "no more than", of(cheap, past("x", 10, new Past.Bid(9, 64)), sells(1), 1e6)); is(Answer.UNKNOWN, "special", of(cheap, past("x", 12, new Past.Bid(500, 64)), sells(0), 1e6));
		// put up again
		r = of(cheap, past("x", 20), sells(.9), 1e6); is(Answer.WORTH, "90 %", r); same(64, r.pieces(), "one stack, two do not sell"); near(64 * 19 * .95, r.income(), 1e-6, "below the usual price and below the next one there");
		is(Answer.UNKNOWN, "not known", of(cheap, past("x", 20), Demand.UNKNOWN, 1e6)); is(Answer.NOT, "risk", of(cheap, past("x", 20), sells(.4), 1e6)); is(Answer.NOT, "nothing is left", of(cheap, past("x", 10), sells(1), 1e6));
		is(Answer.NOT, "nothing is left", of(quote(new Lot(64, 640), new Lot(1, 10.5, true, 9999)), past("x", 20), sells(1), 1e6));
		is(Answer.UNKNOWN, "usual price", of(cheap, new Past("x", 10, 10, 0, 1, 0, Double.NaN, List.of(), false, 0), sells(1), 1e6));
		// a shop that never runs out is no bargain to sell against
		is(Answer.NOT, "nothing is left", of(quote(new Lot(1, 10, true, 9999)), past("x", 20), sells(1), 1e6));
		// the ground rules
		is(Answer.NOT, "not the same", of(cheap, past("x [sharpness 5]", 20), sells(1), 1e6)); is(Answer.NOT, "within the money", of(cheap, past("x", 20), sells(1), 600)); is(Answer.UNKNOWN, "balance", of(cheap, past("x", 20), sells(1), Double.NaN)); is(Answer.UNKNOWN, "older", Resale.of(cheap, past("x", 20), Fees.NONE, sells(1), 1e6, 64, 64, 0, 2 * Past.RECENT)); is(Answer.NOT, "bag", Resale.of(cheap, past("x", 20), Fees.NONE, sells(1), 1e6, 0, 64, 0, 0)); is(Answer.UNKNOWN, "for one or for all", of(new Quote("x", cheap.lots, 0, 1, true, true, false), past("x", 20), sells(1), 1e6)); is(Answer.UNKNOWN, "for sale", of(quote(), past("x", 20), sells(1), 1e6)); is(Answer.UNKNOWN, "nothing is known", of(cheap, null, sells(1), 1e6));
		// what the server's shop pays catches the fall
		that(Resale.of(cheap, past("x", 20), Fees.ASSUMED, sells(.5), 1e6, 2304, 64, 0, 0).answer() == Answer.NOT && Resale.of(cheap, past("x", 20), Fees.ASSUMED, sells(.5), 1e6, 2304, 64, 9, 0).answer() == Answer.WORTH, "half the time it stays: only with /sell behind it");
		// variants
		same("", Resale.variant("{minecraft:custom_name=>literal{Damage}, minecraft:custom_data=>{id:1}}"), "a name is no other thing"); same("damage", Resale.variant("{minecraft:damage=>12, !minecraft:trim}"), "worn"); same("container dyed_color", Resale.variant("{minecraft:dyed_color=>5, minecraft:container=>[]}"), ""); same("", Resale.variant(null), "");
		done(ResaleTest.class);
	}
}
