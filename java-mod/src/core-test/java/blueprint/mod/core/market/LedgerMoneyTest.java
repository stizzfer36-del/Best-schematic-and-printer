package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;

public final class LedgerMoneyTest {
	public static void main(String[] a) {
		Ledger b = new Ledger(null);
		that(Double.isNaN(b.money()), "never said");
		b.add(1, Ledger.Kind.BUY, "sand", 64, -100, "", "", 0, "");
		that(Double.isNaN(b.money()), "still not");
		b.add(2, Ledger.Kind.BALANCE, "", 0, 1000, "", "", 0, "");
		near(1000, b.money(), 0, "as it was said");
		b.add(3, Ledger.Kind.ORDER, "Coal", 10, -400, "", "", 0, "");
		b.add(4, Ledger.Kind.LIST, "sand", -64, 0, "", "", 0, "listed for 90");
		near(600, b.money(), 0, "an order is paid at once");
		near(1000, b.balance(), 0, "what the server said stays");
		done(LedgerMoneyTest.class);
	}
}
