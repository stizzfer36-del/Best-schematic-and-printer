package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import blueprint.mod.core.Disk;
import blueprint.mod.core.plan.Daylight;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * Where the character was attacked, by what and at what time of day. Once is chance; where it happened on several occasions it will happen again: such a spot is passed at a distance
 * and is no place to work, but only at those hours, and less with every day that passes. Missing fields in an older file keep their defaults.
 */
public final class Ambush {
	/** Attacks kept, the newest. */
	static final int MOST = 400;
	/** Blocks round a spot in which it counts; attacks so near each other are one spot. Up and down counts twice: a cave is not the meadow above it. */
	public static final double REACH = 16;
	/** Milliseconds: after so long an attack counts half. Attacks closer together than ONCE are one occasion. */
	static final long HALF = 3 * 86_400_000L, ONCE = 600_000;
	/** Ticks of the day: so near the same hour it counts in full, further than the other one not at all. */
	static final int SAME = 1500, OTHER = 4000;
	/** So many occasions, faded, make a spot. */
	static final double AGAIN = 1.2;

	/** time: of the day, 0 to 23999. open: under the open sky; elsewhere the hour does not matter to monsters. harm: health it cost. at: milliseconds. */
	public static final class Met {
		String world, kind;
		int x, y, z, time;
		boolean open;
		double harm;
		long at;
	}
	/** chance: that they are there again now. harm: health it costs then. times: how often it happened. */
	public record Spot(Cell where, String kind, int times, double chance, double harm) {
		/** Health that going right through it costs on average. */
		public double loss() { return chance * harm; }
		private double far(double x, double y, double z) { return Math.hypot(Math.hypot(where.x() + .5 - x, where.z() + .5 - z), (where.y() - y) * 2); }
	}
	private static final class Saved {
		int version = 1;
		List<Met> met = new ArrayList<>();
	}
	private final List<Met> all = new ArrayList<>();
	private boolean dirty;

	/** file: null, or one that need not exist yet. */
	public static Ambush load(Path file) {
		Ambush a = new Ambush();
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s != null && s.met != null) for (Met m : s.met) if (m != null && m.world != null) {
			if (m.kind == null) m.kind = "something";
			a.all.add(m);
		}
		return a;
	}
	/** Writes only when something changed. */
	public synchronized void save(Path file) throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		s.met.addAll(all);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
	public synchronized int size() { return all.size(); }

	/** It was attacked here. Several fights on one occasion count as one that cost more. */
	public synchronized void met(String world, Cell c, String kind, int time, boolean open, double harm, long now) {
		double cost = Double.isFinite(harm) ? Math.clamp(harm, 1, 20) : 1; // one that cost nothing still held it up
		dirty = true;
		for (Met m : all) {
			if (!m.world.equals(world) || Math.abs(now - m.at) > ONCE || far(m, c) > REACH) continue;
			if (cost > m.harm) m.kind = kind;
			m.harm = Math.min(20, m.harm + cost);
			m.at = Math.max(m.at, now);
			return;
		}
		Met m = new Met();
		m.world = world;
		m.kind = kind;
		m.x = c.x();
		m.y = c.y();
		m.z = c.z();
		m.time = Math.floorMod(time, 24000);
		m.open = open;
		m.harm = cost;
		m.at = now;
		all.add(m);
		if (all.size() > MOST) all.remove(all.stream().min(Comparator.comparingLong(x -> x.at)).get());
	}
	private static double far(Met m, Cell c) { return Math.hypot(Math.hypot(m.x - c.x(), m.z - c.z()), (m.y - c.y()) * 2); }

	/** How much an attack at that time of day says about now: 1 the same hour, 0 quite another one. All of the night is one hour. */
	static double hour(int then, int now) {
		if (Daylight.light(then, Daylight.Sky.CLEAR) == 0 && Daylight.light(now, Daylight.Sky.CLEAR) == 0) return 1;
		int d = Math.floorMod(then - now, 24000);
		d = Math.min(d, 24000 - d);
		return Math.clamp((OTHER - d) / (double) (OTHER - SAME), 0, 1);
	}
	/** The spots to keep away from at this time of day, the worst first. */
	public synchronized List<Spot> spots(String world, int time, long now) {
		Map<Met, Double> left = new LinkedHashMap<>();
		for (Met m : all) {
			if (!m.world.equals(world)) continue;
			double w = Math.pow(.5, Math.max(0, now - m.at) / (double) HALF) * (m.open ? hour(m.time, time) : 1);
			if (w > .05) left.put(m, w);
		}
		List<Spot> l = new ArrayList<>();
		while (!left.isEmpty()) {
			Met first = Collections.max(left.entrySet(), Map.Entry.comparingByValue()).getKey();
			Cell c = new Cell(first.x, first.y, first.z);
			double w = 0, harm = 0, x = 0, y = 0, z = 0;
			int n = 0;
			Set<String> kinds = new LinkedHashSet<>();
			for (var i = left.entrySet().iterator(); i.hasNext(); ) {
				var e = i.next();
				Met m = e.getKey();
				double v = e.getValue();
				if (far(m, c) > REACH) continue;
				i.remove();
				n++;
				w += v;
				harm += v * m.harm;
				x += v * m.x;
				y += v * m.y;
				z += v * m.z;
				if (kinds.size() < 2) kinds.add(m.kind);
			}
			if (n < 2 || w < AGAIN) continue;
			l.add(new Spot(new Cell((int) Math.round(x / w), (int) Math.round(y / w), (int) Math.round(z / w)), String.join("; ", kinds), n, w / (w + 1), harm / w));
		}
		l.sort(Comparator.comparingDouble(Spot::loss).reversed());
		return l;
	}

	/** Health a step of one block costs here on average. All steps of a way right through a spot come to its loss. */
	public static double at(List<Spot> spots, double x, double y, double z) {
		double sum = 0;
		for (Spot s : spots) sum += s.loss() * Math.max(0, 1 - s.far(x, y, z) / REACH) / REACH;
		return sum;
	}
	/** The same for a way of cells {x, y, z}, one block apart. */
	public static double along(List<Spot> spots, List<double[]> way) {
		double sum = 0;
		if (!spots.isEmpty()) for (double[] c : way) sum += at(spots, c[0], c[1], c[2]);
		return sum;
	}
	/** The same for the straight line between two places: a rough answer when the way itself is not known. */
	public static double line(List<Spot> spots, Cell from, Cell to) {
		if (spots.isEmpty()) return 0;
		double sum = 0, far = from.far(to);
		int n = Math.clamp((int) Math.ceil(far), 1, 2000);
		for (int i = 0; i <= n; i++) {
			double k = i / (double) n;
			sum += at(spots, from.x() + .5 + (to.x() - from.x()) * k, from.y() + (to.y() - from.y()) * k, from.z() + .5 + (to.z() - from.z()) * k);
		}
		return sum * Math.max(1, far) / n;
	}
	/** The worst spot this place lies in, or null. */
	public static Spot in(List<Spot> spots, Cell c) {
		for (Spot s : spots) if (s.far(c.x() + .5, c.y(), c.z() + .5) < REACH) return s;
		return null;
	}
	/** Without those it is in already or wants to go into: a way cannot avoid them. */
	public static List<Spot> between(List<Spot> spots, Cell from, Cell to) {
		List<Spot> l = new ArrayList<>(spots);
		l.removeIf(s -> in(List.of(s), from) != null || in(List.of(s), to) != null);
		return l;
	}
}
