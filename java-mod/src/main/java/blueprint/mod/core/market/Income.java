package blueprint.mod.core.market;

import blueprint.mod.core.run.Meter;
import java.util.*;
import java.util.regex.*;

/**
 * What each kind of work really earns in an hour, over whole cycles: getting the thing or its parts, the way there, crafting, selling, fees. From the book and the measured times.
 * Only what was sold counts, with its own share of the time and money that went into such pieces. What still lies in a chest or stands in the auction house is no income, it is only named.
 */
public final class Income {
	/**
	 * way: how most of the sold pieces came: gather, make, buy, or "" when the book does not say. spent: the money that went into what was sold, with fees and what was lost at selling.
	 * hours: work for it, not the time a listing stood there; waited: that time, on average. unsold: got since the book began and not sold; it may be built in by now.
	 * whole: the time is known for all of it, otherwise perHour is too good. lasting: perHour as long as others buy no more of it than they were seen to; the same as perHour when that is not known.
	 */
	public record Line(String item, String way, int sold, int sales, double money, double spent, double hours, double waited, int unsold, double perHour, double lasting, boolean whole) {
		public double net() { return money - spent; }
	}
	/** hours, perHour: only from the things whose time is known for all of it; NaN when there is none. other: money that went out for what was not sold. The lines: what earns most in an hour first. */
	public record Report(List<Line> lines, double money, double spent, double hours, double perHour, double other) {}

	private static final Pattern PART = Pattern.compile("([a-z0-9_.-]+:[a-z0-9_./-]+)=(\\d+)");
	/** Skills whose time is for one piece out of nothing; the first that was measured counts. */
	private static final List<String> SKILLS = List.of("gather", "task.gather", "task.mine", "mine", "chop", "dig", "harvest");

	/** Pieces that were got, with what they took. They are alike: whatever leaves takes the average with it. blank: how many of them have no known time. */
	private static final class Pool {
		double n, seconds, coins, blank;
		final Map<String, Double> from = new TreeMap<>();
		void add(Pool p) { n += p.n; seconds += p.seconds; coins += p.coins; blank += p.blank; p.from.forEach((k, v) -> from.merge(k, v, Double::sum)); }
		Pool take(double want) {
			Pool p = new Pool();
			double k = n <= 0 ? 0 : Math.min(1, want / n);
			if (k <= 0) return p;
			p.n = n * k; p.seconds = seconds * k; p.coins = coins * k; p.blank = blank * k;
			from.forEach((w, v) -> p.from.put(w, v * k));
			n -= p.n; seconds -= p.seconds; coins -= p.coins; blank -= p.blank;
			from.replaceAll((w, v) -> v * (1 - k));
			return p;
		}
	}
	private static final class Sum { final Pool of = new Pool(); int sold, sales; double money, fees, work, waited, listed; }
	private Income() {}

	/** since: only sales from then on count, but with what their pieces took before that. meter may be null; it is asked where the book has no time. */
	public static Report of(List<Ledger.Entry> book, long since, Meter meter, Demand demand) {
		Map<String, Pool> pools = new HashMap<>();
		Map<String, Sum> sums = new TreeMap<>();
		Map<String, Meter.Stat> times = meter == null ? Map.of() : meter.all();
		double out = 0;
		for (Ledger.Entry e : book) {
			String id = e.item() == null ? "" : e.item();
			int n = Math.abs(e.n());
			double sec = Double.isFinite(e.seconds()) ? Math.max(0, e.seconds()) : 0, paid = Double.isFinite(e.money()) ? Math.max(0, -e.money()) : 0;
			boolean in = e.at() >= since;
			if (in && e.kind() != Ledger.Kind.BALANCE) out += paid;
			switch (e.kind()) {
				case BUY, ORDER, GATHER, CRAFT, SMELT -> {
					if (id.isEmpty() || n == 0) continue;
					Pool p = new Pool();
					String how = e.kind() == Ledger.Kind.GATHER ? "gather" : e.kind() == Ledger.Kind.BUY || e.kind() == Ledger.Kind.ORDER ? "buy" : "make";
					double own = sec;
					if (own == 0 && how.equals("buy")) { Meter.Guess g = meter == null ? null : meter.guess("buy", ""); own = g == null ? 0 : g.seconds(1); }
					boolean blank = own == 0;
					if (e.note() != null && e.note().startsWith("from stock: ")) for (Matcher m = PART.matcher(e.note()); m.find(); ) { // the parts bring along what they took
						Pool part = got(pools, m.group(1), Double.parseDouble(m.group(2)), times, meter);
						p.seconds += part.seconds; p.coins += part.coins; blank |= part.blank > .5;
					}
					p.from.clear(); p.from.put(how, (double) n);
					p.n = n; p.seconds += own; p.coins += paid; p.blank = blank ? n : 0;
					pools.computeIfAbsent(id, k -> new Pool()).add(p);
				}
				case USE -> { Pool p = pools.get(id); if (p != null) p.take(n); }
				case LOSS -> { // gone without money, or money gone without pieces: whoever sells this has to earn it back
					Pool p = e.n() < 0 && pools.containsKey(id) ? pools.get(id).take(n) : new Pool();
					if (in) { Sum s = sums.computeIfAbsent(id, k -> new Sum()); s.fees += paid + p.coins; s.work += e.n() < 0 ? sec + p.seconds : 0; }
				}
				case LIST, FEE -> { if (in) { Sum s = sums.computeIfAbsent(id, k -> new Sum()); s.fees += paid; s.work += sec; } }
				case SELL -> {
					Pool p = got(pools, id, n, times, meter); // also for a sale before that time: its pieces are gone
					if (!in) continue;
					Sum s = sums.computeIfAbsent(id, k -> new Sum());
					s.of.add(p); s.sold += n; s.sales++; s.money += Double.isFinite(e.money()) ? Math.max(0, e.money()) : 0;
					if (e.id() != null && e.id().startsWith("listing-")) { s.waited += sec; s.listed++; } else s.work += sec;
				}
				default -> { }
			}
		}
		List<Line> lines = new ArrayList<>();
		double money = 0, spent = 0, hours = 0, net = 0;
		for (var e : sums.entrySet()) {
			Sum s = e.getValue();
			if (s.sold == 0) continue; // tried, but never sold: no cycle was finished
			double cost = s.of.coins + s.fees, h = (s.of.seconds + s.work) / 3600, per = h > 0 ? (s.money - cost) / h : Double.NaN, last = per;
			boolean whole = h > 0 && s.of.blank <= .5;
			double buys = demand == null ? Double.NaN : demand.perHour(e.getKey());
			if (per > 0 && buys >= 0 && s.sold / h > buys) last = (s.money - cost) / s.sold * buys;
			String way = s.of.from.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
			Pool rest = pools.get(e.getKey());
			lines.add(new Line(e.getKey(), way, s.sold, s.sales, s.money, cost, h, s.listed == 0 ? 0 : s.waited / s.listed / 3600, rest == null ? 0 : (int) Math.round(rest.n), per, last, whole));
			money += s.money; spent += cost;
			if (whole) { hours += h; net += s.money - cost; }
		}
		lines.sort(Comparator.comparing((Line l) -> !l.whole).thenComparingDouble(l -> Double.isNaN(l.perHour) ? Double.POSITIVE_INFINITY : -l.perHour).thenComparing(Line::item));
		return new Report(List.copyOf(lines), money, spent, hours, hours > 0 ? net / hours : Double.NaN, Math.max(0, out - spent));
	}
	/** So many pieces out of the pool; what the book does not know of is taken to have been got in the measured time. */
	private static Pool got(Map<String, Pool> pools, String id, double n, Map<String, Meter.Stat> times, Meter meter) {
		Pool p = pools.containsKey(id) ? pools.get(id).take(n) : new Pool(), more = new Pool();
		double lack = n - p.n;
		if (lack < .5) return p;
		more.n = lack; more.blank = lack;
		for (String k : SKILLS) { Meter.Stat s = times.get(k + "|" + id); if (s == null || s.perPiece <= 0) continue; more.seconds = meter.guess(k, id).seconds(lack); more.blank = 0; more.from.put("gather", lack); break; }
		p.add(more);
		return p;
	}

	/** For a person to read: one line for everything, then the best few. */
	public static List<String> text(Report r, int most) {
		if (r.lines.isEmpty()) return List.of("nothing was sold yet, so no income is known");
		List<String> l = new ArrayList<>();
		l.add(String.format(Locale.ROOT, "%,.0f from sales, %,.0f spent on what was sold, %s; %,.0f spent on other things", r.money, r.spent, rate(r.perHour, r.hours, true), r.other));
		for (Line x : r.lines.subList(0, Math.min(Math.max(0, most), r.lines.size()))) l.add(String.format(Locale.ROOT, "%s%s: %d sold in %d for %,.0f, %s%s%s%s", x.way.isEmpty() ? "" : x.way + " ", Times.bare(x.item), x.sold, x.sales, x.net(), rate(x.perHour, x.hours, x.whole),
			x.lasting < x.perHour ? String.format(Locale.ROOT, ", others buy only enough for %,.0f", x.lasting) : "", x.waited > 0 ? String.format(Locale.ROOT, ", listed for %.1f h", x.waited) : "", x.unsold > 0 ? ", " + x.unsold + " not sold" : ""));
		return l;
	}
	private static String rate(double per, double hours, boolean whole) { return Double.isNaN(per) ? "time not known" : String.format(Locale.ROOT, "%s%,.0f an hour over %.1f h", whole ? "" : "at most ", per, hours); }
}
