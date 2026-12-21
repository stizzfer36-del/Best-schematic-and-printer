package blueprint.mod.core.machine;

import blueprint.mod.core.market.Ledger;
import java.util.*;

/** What holds a farm back: is another module worth it, does it need room, or does it already give more than is sold. Only measured numbers count. */
public final class Scale {
	private Scale() {}
	public enum Next { MODULE, STORAGE, SELLING, NOTHING, UNKNOWN }
	/** perHour: measured output. used and room: items in its storage and items that fit in all; room 0: not known. sold: pieces an hour really sold. price: money for one, after fees. sales: how many sales that rests on. cost: of one more module, NaN when not known. away: hours it runs between two visits. */
	public record Facts(double perHour, double used, double room, double sold, double price, int sales, double cost, double away) {}
	public record Answer(Next next, String text, double hoursUntilFull, double payback) {}
	public record Sold(double perHour, double price, int sales, double hours) {}

	/** Sales of this item since then, from the book. The time runs from the first line about the item, so that a farm built yesterday is not measured over a year. */
	public static Sold sold(List<Ledger.Entry> book, String item, long since, long now) {
		long first = Long.MAX_VALUE; double n = 0, money = 0; int sales = 0;
		for (Ledger.Entry e : book) {
			if (e.at() < since || !bare(item).equals(bare(e.item()))) continue; first = Math.min(first, e.at());
			if (e.kind() == Ledger.Kind.SELL) { n += Math.abs(e.n()); money += e.money(); sales++; } else if (e.kind() == Ledger.Kind.FEE) money += e.money();
		}
		double h = first == Long.MAX_VALUE ? 0 : Math.max(1, (now - first) / 3.6e6); return new Sold(h == 0 ? 0 : n / h, n > 0 ? money / n : 0, sales, h);
	}
	private static String bare(String s) { return s == null ? "" : s.startsWith("minecraft:") ? s.substring(10) : s; }

	/** How many more modules pay now. One at a time: only the next measurement and the next sales show whether the market takes more. */
	public static int more(Answer a) { return a.next == Next.MODULE ? 1 : 0; }

	public static Answer next(Facts f) {
		if (!(f.perHour > 0)) return new Answer(Next.UNKNOWN, "its output was never measured: check the farm first", Double.NaN, Double.NaN);
		double grow = f.perHour - f.sold, full = f.room <= 0 ? Double.NaN : grow <= 0 ? Double.POSITIVE_INFINITY : Math.max(0, f.room - f.used) / f.perHour, pay = f.price > 0 && f.cost >= 0 ? f.cost / (f.perHour * f.price) : Double.NaN;
		String makes = Farm.round(f.perHour) + " per hour come out";
		if (f.room > 0 && f.used >= f.room * .98) return new Answer(f.sales >= 3 && f.sold < f.perHour * .7 ? Next.SELLING : Next.STORAGE, "its storage is full, so it stands still. " + (f.sales >= 3 && f.sold < f.perHour * .7 ? "Only " + Farm.round(f.sold) + " per hour were sold: sell or use the stock before building anything" : "Empty it or add chests"), 0, pay);
		if (f.sales < 3) return !Double.isNaN(full) && full < f.away ? new Answer(Next.STORAGE, makes + " and fill the storage in " + Farm.round(full) + " h, sooner than somebody comes. More chests first", full, pay) : new Answer(Next.UNKNOWN, makes + ", but too few sales are in the book to say whether more would sell", full, pay);
		if (f.sold < f.perHour * .7) return new Answer(Next.SELLING, makes + ", only " + Farm.round(f.sold) + " per hour were sold. Another module would only fill chests", full, pay);
		if (!Double.isNaN(full) && Math.max(0, f.room - f.used) / f.perHour < f.away) return new Answer(Next.STORAGE, makes + " and are sold, but the storage is full after " + Farm.round(Math.max(0, f.room - f.used) / f.perHour) + " h. More chests first", full, pay);
		if (f.price <= 0) return new Answer(Next.NOTHING, "it sells but earns nothing after fees", full, pay);
		if (Double.isNaN(pay)) return new Answer(Next.MODULE, makes + " and nearly all of it is sold: another module should pay, what it costs is not known", full, pay);
		return pay <= 200 ? new Answer(Next.MODULE, makes + " and nearly all of it is sold: another module pays for itself in " + Farm.round(pay) + " h of running", full, pay) : new Answer(Next.NOTHING, "another module would need " + Farm.round(pay) + " h of running to pay for itself", full, pay);
	}
}
