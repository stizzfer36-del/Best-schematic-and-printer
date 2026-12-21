package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;

/**
 * Compares places and orientations for a blueprint by the seconds each one costs on top of the building itself: ground to dig, feet that hang in the air,
 * water, ways to the chests and to the player, room to walk round it. It only ranks; nothing is moved here.
 * Works on the ground seen from above (one height per column), so caves and overhangs below the top are not known to it.
 */
public final class Origins {
	/** What the top of a column is. MADE: somebody built there. OWN: ground with a part of this very build on it, up to top. */
	public enum Kind { UNKNOWN, GROUND, WATER, LAVA, MADE, OWN }
	private static final Kind[] KINDS = Kind.values();
	/** The land round the player. Every column starts as UNKNOWN. */
	public static final class Terrain {
		public final int x0, z0, width, depth; private final short[] ground, top, tall; private final byte[] kind;
		public Terrain(int x0, int z0, int width, int depth) { this.x0 = x0; this.z0 = z0; this.width = width; this.depth = depth; int n = Math.multiplyExact(width, depth); ground = new short[n]; top = new short[n]; tall = new short[n]; kind = new byte[n]; }
		/** ground: height of the highest solid block, or of the surface of water. tall: how many blocks of trees and plants stand above it, the highest at top. */
		public void set(int x, int z, Kind k, int ground, int tall, int top) { int i = at(x, z); if (i < 0) return; kind[i] = (byte) k.ordinal(); this.ground[i] = (short) ground; this.tall[i] = (short) tall; this.top[i] = (short) Math.max(top, ground); }
		private int at(int x, int z) { x -= x0; z -= z0; return x < 0 || z < 0 || x >= width || z >= depth ? -1 : z * width + x; }
		public Kind kind(int x, int z) { int i = at(x, z); return i < 0 ? Kind.UNKNOWN : KINDS[kind[i]]; }
		public int ground(int x, int z) { int i = at(x, z); return i < 0 ? 0 : ground[i]; }
	}
	static final int NONE = Integer.MIN_VALUE;
	/** One column of the blueprint, seen from its lowest corner. low to high: the cells it needs for itself, its own air included. base: its lowest block, NONE when only air is asked for here. */
	public record Column(int x, int z, int low, int high, int base) { public static final int NO_BLOCK = NONE; }
	/** The blueprint in one orientation. door: a cell people go in by, or null. warning: what may work differently turned like this, or empty. */
	public static final class Shape {
		public final String name, warning; public final Cell door; public final int width, depth, foot; private final Column[] all; private final double scale;
		static final int MOST = 1500; // a sample of so many columns is enough to compare places
		public Shape(String name, Collection<Column> columns, Cell door, String warning) {
			if (columns.isEmpty()) throw new IllegalArgumentException("no columns"); this.name = name; this.door = door; this.warning = warning == null ? "" : warning; int w = 0, d = 0, f = Integer.MAX_VALUE;
			for (Column c : columns) { w = Math.max(w, c.x + 1); d = Math.max(d, c.z + 1); if (c.base != NONE) f = Math.min(f, c.base); }
			width = w; depth = d; foot = f == Integer.MAX_VALUE ? 0 : f; List<Column> l = new ArrayList<>(columns); l.sort(Comparator.comparingInt(Column::z).thenComparingInt(Column::x)); int n = l.size();
			if (n > MOST) { Collections.shuffle(l, new Random(7)); l = l.subList(0, MOST); } all = l.toArray(Column[]::new); scale = n / (double) all.length;
		}
	}
	/** Seconds: to dig one block, to place one that hangs over nothing, for one step, for a column of water or of unknown ground. */
	public record Rates(double dig, double hang, double step, double water, double unknown) { public static final Rates USUAL = new Rates(1.2, .6, .23, 1, 2); }
	/** now, shape: where and how it lies at present. trips: how often material is fetched. radius: how far it may move. floating: keeps its height, it hangs in the air on purpose. sink: how deep its foot lies in the ground. kept: seconds of work already done at the present place. */
	public record Ask(Terrain land, List<Shape> shapes, String shape, Cell now, Cell player, List<Cell> storage, int trips, int radius, boolean floating, int sink, double kept, Rates rates) {}
	/** seconds: what this place costs on top of the building. dig, hang, water, made, unknown: columns or blocks as named in why. storage, player: steps. round: how much of the way round it can be walked, 0 to 1. */
	public record Choice(String shape, Cell origin, double seconds, int dig, int hang, int water, int made, int unknown, double storage, double player, double round, boolean present, String why, String warning) {}

	/** The whole comparison in one go, for tests and for a worker that may take its time. */
	public static List<Choice> rank(Ask a, int most) { Search s = new Search(a); s.step(Long.MAX_VALUE); return s.best(most); }

	/** The same in small pieces: step() until it says true. */
	public static final class Search {
		private final Ask a; private final Map<String, Shape> shapes = new LinkedHashMap<>(); private final ArrayDeque<Object[]> todo = new ArrayDeque<>(); private final Set<String> seen = new HashSet<>(); private final List<Choice> found = new ArrayList<>(); private int grid; private Choice present;
		public Search(Ask a) {
			this.a = a; for (Shape s : a.shapes) shapes.put(s.name, s); grid = Math.max(1, a.radius / 8); Shape own = shapes.get(a.shape); if (own != null) present = weigh(a, own, a.now.x(), a.now.z(), a.now.y(), true);
			double mx = a.now.x() + (own == null ? 0 : own.width / 2.0), mz = a.now.z() + (own == null ? 0 : own.depth / 2.0); // it moves and turns round its present middle
			for (Shape s : a.shapes) for (int dx = -a.radius; dx <= a.radius; dx += grid) for (int dz = -a.radius; dz <= a.radius; dz += grid) add(s, (int) Math.round(mx - s.width / 2.0) + dx, (int) Math.round(mz - s.depth / 2.0) + dz);
		}
		private void add(Shape s, int x, int z) { if (Math.abs(x - a.now.x()) > a.radius + s.width + s.depth || Math.abs(z - a.now.z()) > a.radius + s.width + s.depth) return; if (seen.add(s.name + " " + x + " " + z)) todo.add(new Object[]{s, x, z}); }
		/** Works until this System.nanoTime(). True: done. */
		public boolean step(long until) {
			while (true) {
				if (todo.isEmpty()) { if (grid <= 1) return true; grid = Math.max(1, grid / 2); if (grid == 1 && found.isEmpty()) return true; for (Choice c : spread(12)) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) add(shapes.get(c.shape), c.origin.x() + dx * grid, c.origin.z() + dz * grid); if (todo.isEmpty()) continue; }
				Object[] o = todo.poll(); Choice c = weigh(a, (Shape) o[0], (int) o[1], (int) o[2], NONE, false); if (c != null && !(present != null && c.shape.equals(present.shape) && c.origin.equals(present.origin))) found.add(c);
				if (until != Long.MAX_VALUE && System.nanoTime() - until > 0) return todo.isEmpty() && grid <= 1;
			}
		}
		/** The best ones, not two that are nearly the same place the same way round. */
		private List<Choice> spread(int most) {
			found.sort(ORDER); List<Choice> l = new ArrayList<>(); int apart = Math.max(3, a.radius / 6);
			for (Choice c : found) { if (l.size() >= most) break; boolean close = false; for (Choice k : l) close |= k.shape.equals(c.shape) && Math.abs(k.origin.x() - c.origin.x()) < apart && Math.abs(k.origin.z() - c.origin.z()) < apart; if (!close) l.add(c); }
			return l;
		}
		/** Best first. The present place is always among them, so that its number can be compared. */
		public List<Choice> best(int most) { List<Choice> l = new ArrayList<>(spread(most)); if (present != null) { if (l.size() >= most && most > 0) l.removeLast(); l.add(present); l.sort(ORDER); } return List.copyOf(l); }
	}
	/** Somebody's work is never built over, and a place nobody has seen is no better than a guess: those come last. */
	private static final Comparator<Choice> ORDER = Comparator.comparingInt((Choice c) -> c.made > 0 ? 1 : 0).thenComparingDouble(Choice::seconds).thenComparing(c -> c.shape).thenComparing(Choice::origin);
	private static final double RISK = 30; // a turned machine that may work differently has to be a good deal better than one that does not

	/** One place. y NONE: the best height for the ground there. Null when nothing at all is known about it. */
	static Choice weigh(Ask a, Shape s, int x, int z, int y, boolean present) {
		if (y == NONE && a.floating) y = a.now.y(); if (y != NONE) return at(a, s, x, y, z, present);
		int[] g = new int[s.all.length]; int n = 0; for (Column c : s.all) if (c.base != NONE && c.base <= s.foot + 1) { Kind k = a.land.kind(x + c.x, z + c.z); if (k != Kind.UNKNOWN) g[n++] = a.land.ground(x + c.x, z + c.z); }
		if (n == 0) return null; Arrays.sort(g, 0, n); Choice best = null; int last = NONE;
		for (int p : new int[]{10, 30, 50, 70, 90, 100}) { int h = g[Math.min(n - 1, n * p / 100)]; if (h == last) continue; last = h; Choice c = at(a, s, x, h + 1 - s.foot - a.sink, z, present); if (best == null || ORDER.compare(c, best) < 0) best = c; }
		return best;
	}
	private static Choice at(Ask a, Shape s, int x, int y, int z, boolean present) {
		Terrain t = a.land; Rates r = a.rates; double dig = 0, hang = 0, deep = 0, water = 0, lava = 0, made = 0, unknown = 0;
		for (Column c : s.all) {
			int i = t.at(x + c.x, z + c.z); Kind k = i < 0 ? Kind.UNKNOWN : KINDS[t.kind[i]]; if (k == Kind.UNKNOWN) { unknown++; continue; }
			int g = t.ground[i], lo = y + c.low, hi = y + c.high; boolean foot = c.base != NONE && c.base <= s.foot + 1;
			if (k == Kind.MADE) { if (g >= lo) { made++; continue; } } else if (k == Kind.GROUND || k == Kind.OWN) { if (k == Kind.OWN && !present && t.top[i] >= lo) { made++; continue; } if (g >= lo) dig += Math.min(g, hi) - lo + 1; }
			else if (foot && y + c.base <= g + 2) { if (k == Kind.LAVA) lava++; else water++; }
			if (t.tall[i] > 0 && t.top[i] >= lo && g < hi) dig += Math.min(t.tall[i], hi - Math.max(lo - 1, g));
			if (foot && !a.floating) { int gap = y + c.base - g - 1; if (gap > 0) { hang++; deep += Math.min(gap, 8); } }
		}
		double f = s.scale; dig *= f; hang *= f; deep *= f; water *= f; lava *= f; made *= f; unknown *= f; double sec = dig * r.dig + hang * r.hang + deep * .25 * r.hang + water * r.water + lava * 40 + unknown * r.unknown;
		int x1 = x + s.width - 1, z1 = z + s.depth - 1, floor = y + s.foot; double round = 1;
		if (!a.floating) { int ok = 0, all = 0; for (int side = 0; side < 4; side++) { int len = side < 2 ? s.width : s.depth, step = Math.max(1, len / 24); for (int i = 0; i < len; i += step) { int px = side < 2 ? x + i : side == 2 ? x - 2 : x1 + 2, pz = side < 2 ? side == 0 ? z - 2 : z1 + 2 : z + i; all++; if (t.kind(px, pz) == Kind.GROUND && Math.abs(t.ground(px, pz) + 1 - floor - a.sink) <= 2) ok++; } } round = ok / (double) all; sec += 20 * (1 - round) + (ok == 0 ? 60 : 0); }
		double[] in = way(s, x, z); if (s.door != null && !a.floating) { Kind k = t.kind((int) in[0], (int) in[1]); if (k == Kind.WATER || k == Kind.LAVA || k == Kind.MADE || k == Kind.OWN && !present || k == Kind.GROUND && Math.abs(t.ground((int) in[0], (int) in[1]) + 1 - y - s.door.y()) > 1) sec += 15; }
		double store = 0; if (!a.storage.isEmpty()) { double[] d = new double[a.storage.size()]; for (int i = 0; i < d.length; i++) { Cell c = a.storage.get(i); d[i] = steps(s, in, x, z, x1, z1, c.x(), c.z()) + 2 * Math.abs(c.y() - floor); } Arrays.sort(d); int n = Math.min(3, d.length); for (int i = 0; i < n; i++) store += d[i] / n; sec += Math.max(1, a.trips) * 2 * store * r.step; }
		double me = Math.hypot(out(a.player.x(), x, x1), out(a.player.z(), z, z1)); sec += me * r.step; if (!present) sec += a.kept; if (!s.warning.isEmpty() && !s.name.equals(a.shape)) sec += RISK;
		int d = (int) Math.round(dig), h = (int) Math.round(hang), w = (int) Math.round(water + lava), m = (int) Math.ceil(made), u = (int) Math.round(unknown); List<String> why = new ArrayList<>();
		why.add(d == 0 ? "nothing to dig" : "about " + d + " blocks to dig"); if (h > 0) why.add(h + " blocks of its foot over lower ground"); if (lava > 0) why.add("lava under it"); if (w > 0) why.add(w + " columns on water" + (lava > 0 ? " or lava" : "")); if (m > 0) why.add(m + " columns where something is built: not usable");
		if (!a.storage.isEmpty()) why.add(Math.round(store) + " steps to the chests" + (s.door != null ? " from its door" : "")); if (round < .75) why.add("only " + Math.round(round * 100) + "% of the way round can be walked"); if (u > 0) why.add(u + " columns not loaded, not judged"); if (present && a.kept > 0) why.add("work already done here");
		return new Choice(s.name, new Cell(x, y, z), sec, d, h, w, m, u, store, me, round, present, String.join(", ", why), s.warning);
	}
	private static double out(int v, int lo, int hi) { return v < lo ? lo - v : v > hi ? v - hi : 0; }
	/** Two steps outside the door, on the side the door is nearest to. Without a door: the middle, which counts as any side. */
	private static double[] way(Shape s, int x, int z) {
		if (s.door == null) return new double[]{x + s.width / 2, z + s.depth / 2}; int dx = s.door.x(), dz = s.door.z(), w = dx, e = s.width - 1 - dx, n = dz, o = s.depth - 1 - dz, m = Math.min(Math.min(w, e), Math.min(n, o));
		return m == w ? new double[]{x - 2, z + dz} : m == e ? new double[]{x + s.width + 1, z + dz} : m == n ? new double[]{x + dx, z - 2} : new double[]{x + dx, z + s.depth + 1};
	}
	/** Steps from the door round the building to this chest; without a door from the nearest side. */
	private static double steps(Shape s, double[] in, int x0, int z0, int x1, int z1, double tx, double tz) {
		if (s.door == null) return Math.hypot(tx < x0 ? x0 - tx : Math.max(0, tx - x1), tz < z0 ? z0 - tz : Math.max(0, tz - z1));
		double a = x0 - 1.5, b = z0 - 1.5, c = x1 + 1.5, d = z1 + 1.5; if (!through(in[0], in[1], tx, tz, x0, z0, x1, z1)) return Math.hypot(tx - in[0], tz - in[1]);
		double[][] k = {{a, b}, {c, b}, {c, d}, {a, d}}; double best = 1e9; // over one corner or two
		for (int i = 0; i < 4; i++) { if (through(in[0], in[1], k[i][0], k[i][1], x0, z0, x1, z1)) continue; double one = Math.hypot(k[i][0] - in[0], k[i][1] - in[1]);
			for (int j : new int[]{i, (i + 1) % 4, (i + 3) % 4}) { double two = one + (j == i ? 0 : Math.hypot(k[j][0] - k[i][0], k[j][1] - k[i][1])); if (!through(k[j][0], k[j][1], tx, tz, x0, z0, x1, z1)) best = Math.min(best, two + Math.hypot(tx - k[j][0], tz - k[j][1])); } }
		return best < 1e9 ? best : Math.hypot(tx - in[0], tz - in[1]) + s.width + s.depth;
	}
	/** Does the straight line go through the building? */
	private static boolean through(double ax, double az, double bx, double bz, double x0, double z0, double x1, double z1) {
		double from = 0, to = 1; double[] p = {ax, az}, d = {bx - ax, bz - az}, lo = {x0, z0}, hi = {x1, z1};
		for (int i = 0; i < 2; i++) { if (Math.abs(d[i]) < 1e-9) { if (p[i] <= lo[i] || p[i] >= hi[i]) return false; continue; } double u = (lo[i] - p[i]) / d[i], v = (hi[i] - p[i]) / d[i]; from = Math.max(from, Math.min(u, v)); to = Math.min(to, Math.max(u, v)); }
		return to - from > 1e-6;
	}
}
