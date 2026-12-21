package blueprint.mod.core.market;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Demand as it was seen in one world: what the market pages told (Traces, kept here also when the pages are gone) and how the player's own listings went (from the book).
 * Old things count less and less. With little seen the answers stay near "not likely"; with nothing seen they are NaN.
 */
public final class Seen implements Demand {
	/** After this time something seen counts half. */
	private static final double HALF = 7 * 86_400_000.0;
	private static final long KEEP = 30 * 86_400_000L;
	private static final int MOST = 400;
	private static final double HOUR = 3_600_000.0;
	/** Shorter looks than this say nothing yet, in hours. */
	private static final double LEAST = .25;
	/** Buyers bring about this many at a time to an order. */
	private static final int STACK = 64;
	/** At a price twice as high only one of 2 to the power of this buys. */
	private static final double STEEP = 6;
	/** Never surer than this. */
	private static final double SURE = .95;
	/** How likely a listing at a price that worked before is taken, when nothing was seen of others. */
	private static final double GUESS = .4;

	/** One of the player's own listings. to: when it was sold; 0 while it stands. */
	private record Own(long at, long to, String item, int n, double each) {}
	private static final class File { List<Traces.Sale> sales; List<Traces.Watch> watched; Double stands; }

	private final Map<String, List<Traces.Sale>> sales = new HashMap<>();
	private final Map<String, List<Traces.Watch>> watched = new HashMap<>();
	private final Map<String, List<Own>> own = new HashMap<>();
	private double stands = Double.NaN;
	private boolean changed;
	private Ledger book;
	private int lines;
	/** What time it is; tests set their own. */
	LongSupplier clock = System::currentTimeMillis;

	// ---- what comes in ----
	/** The pages were read again: what they say replaces what was known about their time, older things stay. */
	public synchronized void learn(Traces t) {
		if (t.from > t.to) return;
		long old = clock.getAsLong() - KEEP;
		List<Traces.Sale> s = new ArrayList<>();
		sales.values().forEach(l -> l.forEach(x -> { if (x.to() <= t.from) s.add(x); }));
		s.addAll(t.sales);
		s.removeIf(x -> x.to() < old);
		List<Traces.Watch> w = new ArrayList<>();
		watched.values().forEach(l -> l.forEach(x -> { if (x.to() <= t.from) w.add(x); }));
		w.addAll(t.watched);
		w.removeIf(x -> x.to() < old);
		Map<String, List<Traces.Sale>> hadS = new HashMap<>(sales);
		Map<String, List<Traces.Watch>> hadW = new HashMap<>(watched);
		put(s, w);
		if (!Double.isNaN(t.stands) && t.stands != stands) { stands = t.stands; changed = true; }
		changed |= !hadS.equals(sales) || !hadW.equals(watched);
	}
	private void put(List<Traces.Sale> s, List<Traces.Watch> w) {
		sales.clear();
		watched.clear();
		for (Traces.Sale x : s) sales.computeIfAbsent(x.item(), k -> new ArrayList<>()).add(x);
		for (Traces.Watch x : w) watched.computeIfAbsent(x.item(), k -> new ArrayList<>()).add(x);
		watched.replaceAll((k, l) -> joined(l));
		sales.forEach((k, l) -> {
			l.sort(Comparator.comparingLong(Traces.Sale::to));
			if (l.size() <= MOST) return;
			// the oldest go, and with them the time they were seen in
			long from = l.get(l.size() - MOST - 1).to();
			l.subList(0, l.size() - MOST).clear();
			List<Traces.Watch> v = watched.get(k);
			if (v != null) v.removeIf(x -> x.to() <= from);
		});
	}
	/** Stretches that overlap are one, or the same hour would count twice. They stay short, so that each has its age. */
	private static List<Traces.Watch> joined(List<Traces.Watch> l) {
		l.sort(Comparator.comparing(Traces.Watch::order).thenComparingLong(Traces.Watch::from));
		List<Traces.Watch> out = new ArrayList<>();
		for (Traces.Watch w : l) {
			Traces.Watch last = out.isEmpty() ? null : out.getLast();
			if (last == null || last.order() != w.order() || w.from() > last.to()) { out.add(w); continue; }
			if (w.to() <= last.to()) continue;
			if (w.to() - last.from() <= 86_400_000L) out.set(out.size() - 1, new Traces.Watch(w.item(), w.order(), last.from(), w.to()));
			else out.add(new Traces.Watch(w.item(), w.order(), last.to(), w.to()));
		}
		return out;
	}
	/** The player's own listings, read from the book when it has grown. */
	public synchronized void own(Ledger l) {
		if (l == book && l.size() == lines) return;
		List<Ledger.Entry> all = l.all();
		book = l;
		lines = all.size();
		own.clear();
		for (Ledger.Entry e : all) {
			// a sale that was told by the auction house or by the balance; seconds: how long it stood
			if (e.kind() != Ledger.Kind.SELL || e.n() >= 0 || e.id() == null || !e.id().startsWith("listing-") || !(e.money() > 0)) continue;
			own.computeIfAbsent(e.item(), k -> new ArrayList<>()).add(new Own(e.at() - (long) (Math.max(0, e.seconds()) * 1000), e.at(), e.item(), -e.n(), e.money() / -e.n()));
		}
		for (Listings.Open o : Listings.open(all, clock.getAsLong())) if (o.n() > 0) own.computeIfAbsent(o.item(), k -> new ArrayList<>()).add(new Own(o.at(), 0, o.item(), o.n(), o.price() / o.n()));
	}

	// ---- what is asked ----
	private double weight(long at) { return Math.pow(.5, Math.max(0, clock.getAsLong() - at) / HALF); }
	/** Hours in which a sale would have been seen. */
	private double hours(String id, boolean order) {
		double h = 0;
		for (Traces.Watch w : watched.getOrDefault(id, List.of())) if (w.order() == order) h += (w.to() - w.from()) / HOUR * weight((w.from() + w.to()) / 2);
		return h;
	}
	@Override public synchronized double perHour(String id) {
		double sum = Double.NaN;
		for (boolean order : new boolean[]{false, true}) {
			double h = hours(id, order);
			if (h < LEAST) continue;
			double n = 0;
			for (Traces.Sale s : sales.getOrDefault(id, List.of())) if (s.order() == order) n += s.n() * s.sure() * weight(s.to());
			sum = (Double.isNaN(sum) ? 0 : sum) + n / (h + .5);
		}
		if (!Double.isNaN(sum)) return sum;
		// nothing seen of others: what the player's own listings brought in the time they stood
		double n = 0, h = 0;
		for (Own o : own.getOrDefault(id, List.of())) {
			double w = weight(o.to > 0 ? o.to : clock.getAsLong());
			if (o.to > 0) n += o.n * w;
			double stood = ((o.to > 0 ? o.to : clock.getAsLong()) - o.at) / HOUR;
			h += (stands > 0 ? Math.min(stands, stood) : stood) * w;
		}
		return h < LEAST && n == 0 ? Double.NaN : n / (Math.max(0, h) + .5);
	}
	/** Of those who bought at one price, how many would at another. */
	private static double still(double paid, double each) { return paid >= each ? 1 : Math.pow(paid / each, STEEP); }
	@Override public synchronized double chance(String id, double each, int amount, double hours) {
		if (!(each > 0) || amount <= 0 || !(hours > 0)) return Double.NaN;
		double others = others(id, each, amount, hours);
		// his own listings: the same or less for as many or more, and how it went within that time
		double tries = 0, went = 0, worked = 0, ref = 0;
		for (Own o : own.getOrDefault(id, List.of())) {
			double w = weight(o.to > 0 ? o.to : clock.getAsLong()), stood = ((o.to > 0 ? o.to : clock.getAsLong()) - o.at) / HOUR;
			ref += w * o.each;
			worked += w;
			boolean sold = o.to > 0 && stood <= hours;
			if (!sold && stood < hours) continue; // still time
			if (sold ? o.each < each * .95 || o.n * 2L < amount : o.each > each * 1.05 || o.n > amount * 2L) continue;
			tries += w;
			if (sold) went += w;
		}
		if (Double.isNaN(others) && worked < .1) return Double.NaN;
		double first = Double.isNaN(others) ? GUESS * still(ref / worked, each) : others;
		return Math.min(SURE, (went + 2 * first) / (tries + 2));
	}
	/**
	 * How likely others take so many. Buyers come by chance, so many an hour, and how many is itself only known as well as was looked: seldom seen means a wide range (a gamma for the rate, so a negative binomial for the number of buyers).
	 */
	private double others(String id, double each, int amount, double hours) {
		double rate = 0, seen = 0, came = 0, pieces = 0, lots = 0;
		for (boolean order : new boolean[]{false, true}) {
			double h = hours(id, order);
			if (h < LEAST) continue;
			seen = Math.max(seen, h);
			double c = 0;
			for (Traces.Sale s : sales.getOrDefault(id, List.of())) {
				if (s.order() != order) continue;
				double w = s.sure() * weight(s.to()), k = order ? Math.max(1, s.n() / (double) STACK) : 1;
				pieces += w * s.n();
				lots += w * k;
				c += w * k * still(s.each(), each);
			}
			came += c;
			rate += c / (h + .5);
		}
		if (seen == 0) return Double.NaN;
		double lot = lots > 0 ? pieces / lots : STACK, need = Math.max(1, Math.ceil(amount / lot - 1e-9));
		double shape = came + .25, mean = rate + .25 / (seen + 1);
		return atLeast(need, shape, shape / mean, hours);
	}
	/** P(at least need buyers within h hours) when the rate has a gamma distribution with this shape and these hours behind it. */
	static double atLeast(double need, double shape, double behind, double h) {
		double q = h / (h + behind), mean = shape * h / behind;
		if (need > 2000) return 1 / (1 + Math.exp(1.7 * (need - .5 - mean) / Math.sqrt(mean / (1 - q))));
		double log = shape * Math.log(1 - q), less = 0;
		for (int k = 0; k < (int) need; k++) {
			less += Math.exp(log);
			log += Math.log((k + shape) / (k + 1)) + Math.log(q);
		}
		return Math.clamp(1 - less, 0, 1);
	}
	@Override public synchronized double stands() { return stands; }

	// ---- the file ----
	/** An empty one when there is no file, or null is given. */
	public static Seen load(Path file) {
		Seen s = new Seen();
		File f = file == null ? null : Disk.read(file, File.class);
		if (f == null) return s;
		List<Traces.Sale> a = new ArrayList<>();
		if (f.sales != null) for (Traces.Sale x : f.sales) if (x != null && x.item() != null && x.each() > 0 && x.n() > 0 && x.sure() > 0 && x.to() >= x.from()) a.add(x);
		List<Traces.Watch> b = new ArrayList<>();
		if (f.watched != null) for (Traces.Watch x : f.watched) if (x != null && x.item() != null && x.to() > x.from()) b.add(x);
		s.put(a, b);
		if (f.stands != null) s.stands = f.stands;
		return s;
	}
	/** Written only when something is new. */
	public synchronized void save(Path file) throws IOException {
		if (!changed) return;
		File f = new File();
		f.sales = sales.values().stream().flatMap(List::stream).toList();
		f.watched = watched.values().stream().flatMap(List::stream).toList();
		f.stands = stands;
		Disk.write(file, Disk.GSON.toJson(f));
		changed = false;
	}
}
