package blueprint.mod.core.market;

import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.*;

/**
 * What the character put up for sale and nobody bought yet, read from the book, and how a sale of it shows: by a line of the server that says so, or by a balance that rose by just what was asked.
 * A sale is booked as two lines: the listing is over (its pieces come back into the count), and the pieces are sold for the money.
 */
public final class Listings {
	private Listings() {}
	/** price: asked for all of it. at: when it was put up. */
	public record Open(long at, String item, int n, double price) { String id() { return "listing-" + at + "-" + item; } }
	/** money: what came in. */
	public record Sale(Open open, double money) {}
	/** Auction houses take listings back long before this. */
	static final long OLD = 7 * 24 * 3_600_000L;
	/** The server may keep this share of a sale. */
	static final double FEE = .2;
	private static final Pattern ASKED = Pattern.compile("listed for ([0-9][0-9,]*(?:\\.[0-9]+)?)");
	private static final Pattern SUM = Pattern.compile("(?:(\\$)\\s*|\\bfor\\s+)([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kmbt])?(?![\\p{L}0-9])");
	private static final Pattern MINE = Pattern.compile("\\byour\\b.*\\b(?:sold|bought|purchased)\\b|\\b(?:bought|purchased)\\b.*\\byour\\b|\\byou(?:'ve| have)? sold\\b.*\\bto\\b"), NOT = Pattern.compile("^\\s*<|\\byou(?:'ve| have)? (?:bought|purchased|listed)\\b|\\b(?:not|cancelled|canceled|expired)\\b");

	/** The oldest first. */
	public static List<Open> open(List<Ledger.Entry> book, long now) {
		List<Open> l = new ArrayList<>();
		for (Ledger.Entry e : book) {
			if (e.kind() == Ledger.Kind.CANCEL) { for (int i = 0; i < l.size(); i++) if (l.get(i).item.equals(e.item())) { l.remove(i); break; } continue; }
			if (e.kind() != Ledger.Kind.LIST) continue;
			if (e.n() >= 0) { l.removeIf(o -> o.id().equals(e.id())); continue; }
			Matcher m = ASKED.matcher(e.note() == null ? "" : e.note());
			if (m.find() && now - e.at() < OLD) l.add(new Open(e.at(), e.item(), -e.n(), Double.parseDouble(m.group(1).replace(",", ""))));
		}
		return l;
	}

	/** Worth a closer look: the line speaks of something of his that was sold. */
	public static boolean about(String line) { String s = line.toLowerCase(Locale.ROOT); return MINE.matcher(s).find() && !NOT.matcher(s).find(); }
	/** What this line of the server says was sold; null when it says nothing of the kind, or not about something that stands there at about this price. name: how a thing is called on the screen. */
	public static Sale told(List<Open> open, String line, UnaryOperator<String> name) {
		String s = line.toLowerCase(Locale.ROOT);
		if (open.isEmpty() || !about(line)) return null;
		Sale best = null;
		Matcher m = SUM.matcher(s);
		while (m.find()) {
			String digits = m.group(2);
			int point = digits.indexOf('.');
			double unit = m.group(3) == null ? 1 : switch (m.group(3)) { case "k" -> 1e3; case "m" -> 1e6; case "b" -> 1e9; default -> 1e12; };
			double money = Double.parseDouble(digits.replace(",", "")) * unit, step = unit * (point < 0 ? 1 : Math.pow(10, point + 1 - digits.length()));
			if (unit == 1) step = .011;
			for (Open o : open) {
				String called = name.apply(o.item).toLowerCase(Locale.ROOT);
				if (called.isBlank() || !Pattern.compile("(?<![\\p{L}0-9_])" + Pattern.quote(called) + "s?(?![\\p{L}0-9_])").matcher(s).find()) continue;
				if (money > o.price + step || money < o.price * (1 - FEE) - step) continue;
				if (best == null || Math.abs(money - o.price) < Math.abs(best.money - best.open.price) - 1e-9) best = new Sale(o, Math.min(money, o.price));
			}
		}
		return best;
	}

	/**
	 * What must have been sold, for the balance to stand here. It has to have risen since the last one in the book, beyond all that was booked in between, by just what is asked for some of the listings, and only one choice of them may fit;
	 * for one listing alone the server may have kept a share. step: how exactly the balance is told.
	 */
	public static List<Sale> shown(List<Ledger.Entry> book, double balance, double step, long now) {
		int last = -1;
		for (int i = book.size() - 1; i >= 0 && last < 0; i--) if (book.get(i).kind() == Ledger.Kind.BALANCE) last = i;
		List<Open> open = open(book, now);
		if (last < 0 || open.isEmpty()) return List.of();
		double more = balance - book.get(last).money();
		for (Ledger.Entry e : book.subList(last + 1, book.size())) more -= e.money();
		double off = Math.max(.011, step * 1.01);
		if (more <= off) return List.of();
		open.removeIf(o -> o.price <= 4 * off); // too cheap to be told apart
		if (open.size() > 12) return List.of();
		Set<String> kinds = new HashSet<>();
		List<Open> fits = null;
		for (int bits = 1; bits < 1 << open.size(); bits++) {
			double sum = 0;
			List<Open> some = new ArrayList<>();
			for (int i = 0; i < open.size(); i++) if ((bits >> i & 1) == 1) { some.add(open.get(i)); sum += open.get(i).price; }
			if (Math.abs(sum - more) > off) continue;
			// the same goods at the same price are the same choice: the oldest went
			if (kinds.add(some.stream().map(o -> o.item + " " + o.n + " " + o.price).sorted().toList().toString()) && fits == null) fits = some;
		}
		if (kinds.size() == 1) return fits.stream().map(o -> new Sale(o, o.price)).toList();
		if (kinds.isEmpty() && open.size() == 1 && more < open.getFirst().price && more >= open.getFirst().price * (1 - FEE)) return List.of(new Sale(open.getFirst(), more));
		return List.of();
	}

	/** This line is a sale out of a listing. */
	static boolean sale(Ledger.Entry e) { return e.kind() == Ledger.Kind.SELL && e.id() != null && e.id().startsWith("listing-"); }
	/** What listings brought between the last two balances in the book, so that it is not taken for something else that was sold then. */
	public static double lately(List<Ledger.Entry> book) {
		double sum = 0;
		int seen = 0;
		for (int i = book.size() - 1; i >= 0 && seen < 2; i--) { Ledger.Entry e = book.get(i); if (e.kind() == Ledger.Kind.BALANCE) seen++; else if (sale(e)) sum += e.money(); }
		return seen < 2 ? 0 : sum;
	}
	/** What listings of this item brought after that moment, as far as it is in the book. */
	public static double since(List<Ledger.Entry> book, String item, long after) {
		double sum = 0;
		for (Ledger.Entry e : book) if (e.at() > after && sale(e) && item.equals(e.item())) sum += e.money();
		return sum;
	}
	/** Into the book, once. False: it stands there already. */
	public static boolean book(Ledger to, Sale s, String how, String job, long now) {
		if (!to.add(now, Ledger.Kind.LIST, s.open.item, s.open.n, 0, s.open.id(), job, 0, "this listing is over")) return false;
		return to.add(now, Ledger.Kind.SELL, s.open.item, -s.open.n, s.money, s.open.id(), job, (now - s.open.at) / 1000.0, "from the auction house, " + how);
	}
}
