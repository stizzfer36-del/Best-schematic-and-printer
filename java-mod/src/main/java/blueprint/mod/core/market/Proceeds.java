package blueprint.mod.core.market;

import java.util.*;
import java.util.regex.*;

/** What listings brought in, told by the balance before and after them: the auction house does not say when something was sold. Only from the book. */
public final class Proceeds {
	private Proceeds() {}
	/** before, now: the balances that were read. booked: what is known to have come and gone in between for other reasons. asked: the prices of all listings since then. came: what the listings brought, never more than was asked. */
	public record Told(double before, double now, double booked, double asked, double came) {}
	private static final Pattern PRICE = Pattern.compile("listed for \\$?([0-9][0-9,]*(?:\\.[0-9]+)?)");

	/** What was asked for a listing, from its line in the book; 0 when it does not say. */
	public static double asked(Ledger.Entry e) {
		if (e.kind() != Ledger.Kind.LIST || e.note() == null) return 0;
		Matcher m = PRICE.matcher(e.note());
		return m.find() ? Double.parseDouble(m.group(1).replace(",", "")) : 0;
	}
	/** From the last balance before the first listing since then to the latest one. Null: nothing was listed, or the balance was not read both before and after. */
	public static Told since(List<Ledger.Entry> book, long since) {
		int first = -1, last = -1;
		for (int i = 0; i < book.size(); i++) if (book.get(i).kind() == Ledger.Kind.LIST && book.get(i).n() < 0 && book.get(i).at() >= since) { first = i; break; } // n above 0: the line that ends a listing
		if (first < 0) return null;
		int from = -1;
		for (int i = first - 1; i >= 0 && from < 0; i--) if (book.get(i).kind() == Ledger.Kind.BALANCE) from = i;
		for (int i = book.size() - 1; i > first && last < 0; i--) if (book.get(i).kind() == Ledger.Kind.BALANCE) last = i;
		if (from < 0 || last < 0) return null;
		double booked = 0, asked = 0;
		for (int i = from + 1; i < last; i++) {
			Ledger.Entry e = book.get(i);
			if (e.kind() == Ledger.Kind.LIST) asked += i >= first ? asked(e) : 0; else if (e.kind() != Ledger.Kind.BALANCE && !Listings.sale(e)) booked += e.money();
		}
		double before = book.get(from).money(), now = book.get(last).money();
		return new Told(before, now, booked, asked, Math.clamp(now - before - booked, 0, asked));
	}
}
