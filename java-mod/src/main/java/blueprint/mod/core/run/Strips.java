package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * How far digging got in this world, so that a later session goes on inside a half-dug chunk or box instead of starting it anew.
 * Tunnels: for each level and each Z, the stretches of X that are dug; stretches that touch become one, whatever chunk they were dug for.
 * Boxes: where the sweep began, so that it goes on in the same order; which blocks are out shows the world itself.
 * Refused blocks: tried on two visits to the server and still there. After one visit it may have been a ghost block, which joining again puts right.
 * where: the dimension. Fields that are missing in an older file count as nothing known.
 */
public final class Strips {
	/** What was not touched for longest goes first when there is more than this. */
	static final int ROWS = 8000, NOS = 4000, BOXES = 200;
	/** A refusal is forgotten after this long: claims end, and the world changes. */
	static final long STALE = 7L * 24 * 3600 * 1000;
	private static class Dated { long at; }
	private static final class Row extends Dated { /** from, to, from, to... rising, both ends included. */ int[] x = {}; }
	private static final class No extends Dated { int visits; long visit; }
	/** A box that was begun. from: where the character stood then. swap: the side the lanes follow in a square box. all: blocks to dig at first. left: at the last stop. */
	public static final class Box extends Dated {
		String from; public boolean swap; public int all, left;
		public Cell from() { return Cell.of(from); }
	}
	private static final class Saved { int version = 1; Map<String, Row> rows = new TreeMap<>(); Map<String, No> refused = new TreeMap<>(); Map<String, Box> boxes = new TreeMap<>(); }
	/** A stretch still to be dug, in the direction it is dug: it begins at the end that is nearer. */
	public record Piece(int z, int from, int to) { public int length() { return Math.abs(to - from) + 1; } }

	private final Saved s;
	private boolean dirty;
	private Strips(Saved s) { this.s = s; }

	// ---- the file ----
	/** file: null, or one that does not exist yet, gives an empty book. */
	public static Strips load(Path file) {
		Saved s = file == null ? null : Disk.read(file, Saved.class), clean = new Saved();
		if (s == null) return new Strips(clean);
		if (s.rows != null) s.rows.forEach((k, v) -> { if (v != null && whole(v.x)) clean.rows.put(k, v); });
		if (s.refused != null) s.refused.forEach((k, v) -> { if (v != null && cell(k) != null) clean.refused.put(k, v); });
		if (s.boxes != null) s.boxes.forEach((k, v) -> { if (v != null && cell("|" + v.from) != null) clean.boxes.put(k, v); });
		return new Strips(clean);
	}
	private static boolean whole(int[] x) {
		if (x == null || x.length == 0 || x.length % 2 != 0) return false;
		for (int i = 0; i < x.length; i++) if (i % 2 == 1 ? x[i] < x[i - 1] : i > 0 && x[i] <= x[i - 1]) return false;
		return true;
	}
	/** The place at the end of a key "where|x y z". */
	private static Cell cell(String key) {
		try { return Cell.of(key.substring(key.lastIndexOf('|') + 1)); } catch (RuntimeException e) { return null; }
	}
	public synchronized void save(Path file) throws IOException {
		if (!dirty || file == null) return;
		oldest(s.rows, ROWS);
		oldest(s.refused, NOS);
		oldest(s.boxes, BOXES);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
	private static void oldest(Map<String, ? extends Dated> m, int most) {
		if (m.size() <= most) return;
		List<String> l = new ArrayList<>(m.keySet());
		l.sort(Comparator.comparingLong(k -> m.get(k).at));
		for (String k : l.subList(0, m.size() - most)) m.remove(k);
	}

	// ---- tunnels ----
	private static String key(String where, int y, int z) { return where + "|" + y + "|" + z; }
	/** Dug from a to b (either way round). */
	public synchronized void dug(String where, int y, int z, int a, int b, long now) {
		Row r = s.rows.computeIfAbsent(key(where, y, z), k -> new Row());
		int lo = Math.min(a, b), hi = Math.max(a, b);
		List<Integer> out = new ArrayList<>();
		boolean in = false;
		for (int i = 0; i < r.x.length; i += 2) {
			if (r.x[i + 1] < lo - 1) { out.add(r.x[i]); out.add(r.x[i + 1]); continue; }
			if (r.x[i] <= hi + 1) { lo = Math.min(lo, r.x[i]); hi = Math.max(hi, r.x[i + 1]); continue; } // touches: one stretch
			if (!in) { out.add(lo); out.add(hi); in = true; }
			out.add(r.x[i]);
			out.add(r.x[i + 1]);
		}
		if (!in) { out.add(lo); out.add(hi); }
		r.x = out.stream().mapToInt(i -> i).toArray();
		r.at = now;
		dirty = true;
	}
	public synchronized boolean isDug(String where, int y, int z, int x) {
		Row r = s.rows.get(key(where, y, z));
		if (r != null) for (int i = 0; i < r.x.length; i += 2) if (x >= r.x[i] && x <= r.x[i + 1]) return true;
		return false;
	}
	private int count(String where, int y, int x0, int x1, Collection<Integer> zs) {
		int n = 0;
		for (int z : zs) {
			Row r = s.rows.get(key(where, y, z));
			if (r != null) for (int i = 0; i < r.x.length; i += 2) n += Math.max(0, Math.min(x1, r.x[i + 1]) - Math.max(x0, r.x[i]) + 1);
		}
		return n;
	}
	/** Part of a tunnel was dug here before, not only the end of one from next door: more than two blocks. */
	public synchronized boolean begun(String where, int y, int x0, int x1, Collection<Integer> zs) { return count(where, y, x0, x1, zs) > 2; }
	/** What is still to be dug on these rows, each stretch from its lower X. Refused blocks are left out, so that a row goes on behind them. */
	public synchronized List<Piece> open(String where, int y, int x0, int x1, Collection<Integer> zs, long now) {
		List<Piece> l = new ArrayList<>();
		for (int z : zs) {
			int a = Integer.MIN_VALUE;
			for (int x = x0; x <= x1 + 1; x++) {
				boolean free = x <= x1 && !isDug(where, y, z, x) && !barred(where, new Cell(x, y, z), now);
				if (free && a == Integer.MIN_VALUE) a = x;
				if (free || a == Integer.MIN_VALUE) continue;
				l.add(new Piece(z, a, x - 1));
				a = Integer.MIN_VALUE;
			}
		}
		return l;
	}
	/** The open end nearest to this place, and from there to the other end. An end at a refused block (once is enough here) is hard to get at: then rather from the other one. Null: all dug. */
	public Piece next(String where, int y, int x0, int x1, Collection<Integer> zs, int x, int z, long now) { return next(where, y, x0, x1, zs, x, z, now, c -> false); }
	/** shut: ends that could not be got at on this trip; such a stretch is begun at its other end, and left out when both are shut. */
	public synchronized Piece next(String where, int y, int x0, int x1, Collection<Integer> zs, int x, int z, long now, Predicate<Cell> shut) {
		Piece best = null;
		int least = Integer.MAX_VALUE;
		for (Piece p : open(where, y, x0, x1, zs, now)) {
			int way = Math.abs(p.z - z);
			int low = way + Math.abs(p.from - x) + (refused(where, y, p.z, p.from - 1, p.from, now) ? 32 : 0);
			int high = way + Math.abs(p.to - x) + (refused(where, y, p.z, p.to, p.to + 1, now) ? 32 : 0);
			if (shut.test(new Cell(p.from, y, p.z))) low = Integer.MAX_VALUE;
			if (shut.test(new Cell(p.to, y, p.z))) high = Integer.MAX_VALUE;
			if (Math.min(low, high) >= least) continue;
			least = Math.min(low, high);
			best = low <= high ? p : new Piece(p.z, p.to, p.from);
		}
		return best;
	}
	/**
	 * Holds these rows against the world. open: is there room now, null for not seen; what had to be dug again counts as shut.
	 * One block that is shut is gravel, or a hole that was closed on purpose. Rows where most of what is seen is shut (three at least) were filled or made anew: their marks go.
	 * A refused block that is open now is no longer refused. How many blocks are to be dug again.
	 */
	public synchronized int check(String where, int y, int x0, int x1, Collection<Integer> zs, Function<Cell, Boolean> open) {
		int shut = 0, free = 0;
		for (int z : zs) for (int x = x0; x <= x1; x++) {
			Boolean now = isDug(where, y, z, x) ? open.apply(new Cell(x, y, z)) : null;
			if (now != null) { if (now) free++; else shut++; }
		}
		if (s.refused.entrySet().removeIf(e -> e.getKey().startsWith(where + "|") && Boolean.TRUE.equals(open.apply(cell(e.getKey()))))) dirty = true;
		if (shut < 3 || shut <= free) return 0;
		int n = count(where, y, x0, x1, zs);
		for (int z : zs) forget(key(where, y, z), x0, x1);
		return n;
	}
	private void forget(String key, int x0, int x1) {
		Row r = s.rows.get(key);
		if (r == null) return;
		List<Integer> out = new ArrayList<>();
		for (int i = 0; i < r.x.length; i += 2) {
			int a = r.x[i], b = r.x[i + 1];
			if (a < x0) { out.add(a); out.add(Math.min(b, x0 - 1)); }
			if (b > x1) { out.add(Math.max(a, x1 + 1)); out.add(b); }
		}
		r.x = out.stream().mapToInt(i -> i).toArray();
		if (r.x.length == 0) s.rows.remove(key);
		dirty = true;
	}

	// ---- refused blocks ----
	/** This block would not go. visit: any number that is another one each time the server is joined; a second try on the same visit proves nothing new. */
	public synchronized void refuse(String where, Cell c, long visit, long now) {
		No n = s.refused.computeIfAbsent(where + "|" + c, k -> new No());
		if (now - n.at > STALE) n.visits = 0;
		if (n.visits == 0 || n.visit != visit) n.visits++;
		n.visit = visit;
		n.at = now;
		dirty = true;
	}
	/** Refused on two visits: not tried again for a week. */
	public synchronized boolean barred(String where, Cell c, long now) {
		No n = s.refused.get(where + "|" + c);
		return n != null && n.visits > 1 && now - n.at <= STALE;
	}

	private boolean refused(String where, int y, int z, int a, int b, long now) {
		for (int x = a; x <= b; x++) {
			No n = s.refused.get(where + "|" + new Cell(x, y, z));
			if (n != null && now - n.at <= STALE) return true;
		}
		return false;
	}
	/** All of them in this dimension. */
	public synchronized List<Cell> barred(String where, long now) {
		List<Cell> l = new ArrayList<>();
		s.refused.forEach((k, n) -> { if (k.startsWith(where + "|") && n.visits > 1 && now - n.at <= STALE) l.add(cell(k)); });
		return l;
	}

	// ---- boxes ----
	private static String key(String where, Cell lo, Cell hi) { return where + "|" + lo + "|" + hi; }
	/**
	 * The box as it was begun, or begun now. left: what is to be dug in it at this moment. Clearly more than at the last stop: it was filled again,
	 * so it starts anew and what was refused in it is tried again.
	 */
	public synchronized Box box(String where, Cell lo, Cell hi, Cell feet, boolean swap, int left, long now) {
		String k = key(where, lo, hi);
		Box b = s.boxes.get(k);
		if (b != null && left > b.left + b.left / 8 + 8) {
			s.refused.keySet().removeIf(r -> r.startsWith(where + "|") && in(cell(r), lo, hi));
			b = null;
		}
		if (b == null) {
			b = new Box();
			b.from = feet.toString();
			b.swap = swap;
			b.all = b.left = left;
			s.boxes.put(k, b);
		}
		b.at = now;
		dirty = true;
		return b;
	}
	private static boolean in(Cell c, Cell lo, Cell hi) { return c.x() >= lo.x() && c.x() <= hi.x() && c.y() >= lo.y() && c.y() <= hi.y() && c.z() >= lo.z() && c.z() <= hi.z(); }
	/** It stops here with so many still there. None: the box is done and forgotten. */
	public synchronized void left(String where, Cell lo, Cell hi, int left, long now) {
		Box b = s.boxes.get(key(where, lo, hi));
		if (b == null) return;
		b.left = left;
		b.at = now;
		if (left == 0) s.boxes.remove(key(where, lo, hi));
		dirty = true;
	}
}
