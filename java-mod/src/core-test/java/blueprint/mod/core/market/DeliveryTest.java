package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Disk;
import blueprint.mod.core.market.Delivery.*;

public final class DeliveryTest {
	static Open open(int want, int before, double cost, double balance, double step) { Open o = new Open(); o.id = "w1"; o.item = "minecraft:redstone"; o.want = want; o.before = before; o.cost = cost; o.balance = balance; o.step = step; return o; }
	static Verdict v(Open o, int have, double balance, double step, double booked, boolean receipt) { return Delivery.settle(o, new Proof(have, balance, step, booked, receipt)).verdict(); }
	public static void main(String[] a) {
		Open o = open(64, 10, 900, 50_000, 1); double no = Double.NaN;
		same(Verdict.ARRIVED, v(o, 74, 49_100, 1, no, false), "all there"); near(900, Delivery.settle(o, new Proof(74, 49_120, 1, no, false)).paid(), 21, "what the balance shows");
		near(870, Delivery.settle(o, new Proof(74, 49_100, 1, 870, false)).paid(), 0, "what the purchases noted counts first");
		same(Verdict.PARTLY, v(o, 42, 49_550, 1, no, false), "half for half the money"); same(Verdict.PAID_MISSING, v(o, 42, 49_100, 1, no, false), "all the money for half");
		same(Verdict.NOT_PAID, v(o, 10, 50_000, 1, no, false), "nothing happened"); same(Verdict.PAID_MISSING, v(o, 10, 49_100, 1, no, false), "money gone, nothing came"); same(Verdict.PAID_MISSING, v(o, 10, 50_000, 1, no, true), "the server says bought"); same(Verdict.PAID_MISSING, v(o, 10, no, 0, 900, false), "the shop counted it as gone"); same(Verdict.NOT_PAID, v(o, 10, 50_000, 1, 900, false), "counted as the worst case, but the money is still there");
		same(Verdict.UNSURE, v(o, 10, no, 0, no, false), "no balance"); same(Verdict.UNSURE, v(open(64, 10, 900, 1_200_000, 100_000), 10, 1_200_000, 100_000, no, false), "$1.2M hides 900"); same(Verdict.UNSURE, v(o, 10, 52_000, 1, no, false), "money came in: a purchase could hide in it"); same(Verdict.UNSURE, v(open(64, 10, 900, -1, 0), 10, 40_000, 1, no, false), "the balance before was not known"); same(Verdict.PARTLY, v(o, 9 + 20, no, 0, no, false), "some came");
		same(Verdict.NOT_PAID, v(o, 5, 50_000, 1, no, false), "fewer than before: used up meanwhile");
		// money that came in meanwhile and nearly equals the price
		same(Verdict.UNSURE, v(o, 10, 49_990, 1, no, false), "900 may have gone and 890 come"); same(Verdict.UNSURE, v(o, 10, 50_001, 1, no, false), "or 901 come"); same(Verdict.UNSURE, v(o, 10, 49_999.5, 1, no, false), "or 899.50"); same(Verdict.NOT_PAID, v(o, 10, 50_000 + 1e-9, 1, no, false), "worked out from two balances"); same(Verdict.UNSURE, v(open(64, 10, 900, 2e9, 1), 10, 2e9 - 5, 1, no, false), "also when he is rich");
		// every answer leads to an end
		same(Next.BOOK, Delivery.next(o, Delivery.settle(o, new Proof(74, 0, 0, no, false)), true, false), ""); same(Next.RETRY, Delivery.next(o, Delivery.settle(o, new Proof(10, 50_000, 1, no, false)), true, false), "not paid: may be tried again");
		for (Proof p : new Proof[]{new Proof(10, 49_100, 1, no, false), new Proof(10, no, 0, no, false), new Proof(10, 60_000, 1, no, true)}) for (boolean claim : new boolean[]{true, false}) for (boolean again : new boolean[]{true, false}) {
			Open x = open(64, 10, 900, 50_000, 1); int n = 0; Next e;
			while (true) { e = Delivery.next(x, Delivery.settle(x, p), claim, again); if (e == Next.CLAIM) x.claimed = true; else if (e == Next.ASK) x.asked++; else break; that(++n < 10, "it ends"); }
			that(e == Next.LOST || e == Next.STOP && !again, "never paid again: " + e); that(e != Next.RETRY && e != Next.BOOK, "not forgotten");
		}
		Open back = Disk.GSON.fromJson(Disk.GSON.toJson(o), Open.class); same(o.item, back.item, "kept in a file"); same(o.want, back.want, ""); near(o.balance, back.balance, 0, ""); Open old = Disk.GSON.fromJson("{\"item\":\"x\"}", Open.class); near(-1, old.balance, 0, "missing fields"); same("", old.id, "");
		done(DeliveryTest.class);
	}
}
