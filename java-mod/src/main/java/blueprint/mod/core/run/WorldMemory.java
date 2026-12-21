package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * Where something was seen in this world, kept from one session to the next. Not every block: per kind one entry for each part of the world of 16 x 16 x 16 blocks,
 * with how many of it were seen there and a few of the places. So a world that was walked for days stays a small file.
 * kind: the item a block gives ("minecraft:raw_iron"), "minecraft:water", "minecraft:lava", "animal:cow"... Fields that are missing in an older file keep their defaults.
 */
public final class WorldMemory {
	/** Places kept per entry; entries kept per kind and in all. What was seen longest ago goes first. */
	static final int SPOTS = 6, PER_KIND = 300, ALL = 3000;
	/** One entry. n: how many were seen and not taken since. at: some of the places, "x y z". seen: when, in milliseconds. taken: how many were taken there in all. danger: how bad it was there (0: nothing known), dangerAt: when, note: what it was. */
	public static final class Spot {
		public int n, taken;
		public long seen, dangerAt;
		public double danger;
		public String note;
		public List<String> at = new ArrayList<>();
	}
	/** What a question gives back. where: the nearest of the known places. */
	public record Place(String kind, Cell where, int n, long seen, double danger) {}
	private static final class Saved {
		int version = 1;
		Map<String, Spot> spots = new TreeMap<>();
	}
	private final Path file;
	private final Map<String, Spot> all = new LinkedHashMap<>();
	private boolean dirty;

	/** file: null keeps it in memory only. */
	public WorldMemory(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null || s.spots == null) return;
		s.spots.forEach((k, v) -> {
			if (k == null || v == null || k.split("\\|").length != 5) return;
			if (v.at == null) v.at = new ArrayList<>();
			v.at.removeIf(p -> cell(p) == null);
			all.put(k, v);
		});
	}
	private static Cell cell(String s) {
		try { return s == null ? null : Cell.of(s); } catch (RuntimeException e) { return null; }
	}
	private static String key(String world, String kind, Cell c) { return world + "|" + kind + "|" + (c.x() >> 4) + "|" + (c.y() >> 4) + "|" + (c.z() >> 4); }
	private static String of(String world, String kind) { return world + "|" + kind + "|"; }

	/**
	 * This part of the world was looked at. n: how many of the kind are known there now. some: places of them, any number.
	 * world: the dimension ("minecraft:overworld").
	 */
	public synchronized void see(String world, String kind, Collection<Cell> some, int n, long now) {
		if (some.isEmpty() || n <= 0) return;
		Spot s = all.computeIfAbsent(key(world, kind, some.iterator().next()), k -> new Spot());
		Set<String> at = new LinkedHashSet<>();
		for (Cell c : some) if (at.size() < SPOTS) at.add(c.toString());
		for (String p : s.at) if (at.size() < SPOTS) at.add(p);
		boolean same = s.n == Math.max(n, at.size()) && s.at.equals(List.copyOf(at));
		s.n = Math.max(n, at.size());
		s.at = new ArrayList<>(at);
		if (!same || now - s.seen > 60_000) dirty = true;
		s.seen = now;
		if (all.size() > ALL) forget();
		else if (!same) trim(world, kind);
	}
	/** This one is gone: taken by the character, or not there any more when it came by. mine: it took it itself. */
	public synchronized void gone(String world, String kind, Cell c, boolean mine) {
		String k = key(world, kind, c);
		Spot s = all.get(k);
		if (s == null) return;
		s.at.remove(c.toString());
		s.n = Math.max(s.at.size(), s.n - 1);
		if (mine) s.taken++;
		dirty = true;
		if (s.n == 0 && s.danger <= 0 && s.taken == 0) all.remove(k);
	}
	/** Went there and found nothing of it any more. */
	public synchronized void empty(String world, String kind, Cell c) {
		Spot s = all.get(key(world, kind, c));
		if (s == null) return;
		s.n = 0;
		s.at.clear();
		dirty = true;
	}
	/** Something bad was met here. The entry counts for every kind that is looked for near it. */
	public synchronized void danger(String world, Cell c, String what, double how, long now) {
		Spot s = all.computeIfAbsent(key(world, "danger", c), k -> new Spot());
		s.danger = Math.max(s.danger, how);
		s.dangerAt = now;
		s.note = what;
		s.seen = now;
		s.at = new ArrayList<>(List.of(c.toString()));
		dirty = true;
	}
	/** How bad it was near this place, less with every day that passed. */
	public synchronized double dangerNear(String world, Cell c, double within, long now) {
		double most = 0;
		String these = of(world, "danger");
		for (var e : all.entrySet()) {
			if (!e.getKey().startsWith(these) || e.getValue().at.isEmpty()) continue;
			Cell p = cell(e.getValue().at.getFirst());
			if (p == null || p.far(c) > within) continue;
			most = Math.max(most, e.getValue().danger * Math.pow(.5, Math.max(0, now - e.getValue().dangerAt) / 86_400_000.0));
		}
		return most;
	}
	/** Known places of this kind, the nearest first. */
	public synchronized List<Place> near(String world, String kind, Cell from, double within, int most) {
		List<Place> l = new ArrayList<>();
		String these = of(world, kind);
		for (var e : all.entrySet()) {
			Spot s = e.getValue();
			if (s.n <= 0 || !e.getKey().startsWith(these)) continue;
			Cell best = null;
			for (String p : s.at) {
				Cell c = cell(p);
				if (c != null && (best == null || c.far(from) < best.far(from))) best = c;
			}
			if (best != null && best.far(from) <= within) l.add(new Place(kind, best, s.n, s.seen, s.danger));
		}
		l.sort(Comparator.comparingDouble((Place p) -> p.where.far(from)).thenComparing(Place::where));
		return l.size() > most ? List.copyOf(l.subList(0, most)) : l;
	}
	/** Kinds that are known in this world, with how many. */
	public synchronized Map<String, Integer> kinds(String world) {
		Map<String, Integer> m = new TreeMap<>();
		all.forEach((k, s) -> { if (k.startsWith(world + "|") && s.n > 0) m.merge(k.split("\\|")[1], s.n, Integer::sum); });
		return m;
	}
	public synchronized int size() { return all.size(); }

	private void trim(String world, String kind) {
		List<String> l = new ArrayList<>();
		String these = of(world, kind);
		for (String k : all.keySet()) if (k.startsWith(these)) l.add(k);
		if (l.size() <= PER_KIND) return;
		l.sort(Comparator.comparingLong(k -> all.get(k).seen));
		for (int i = 0; i < l.size() - PER_KIND; i++) all.remove(l.get(i));
	}
	private void forget() {
		List<String> l = new ArrayList<>(all.keySet());
		l.sort(Comparator.comparingLong(k -> all.get(k).seen));
		for (int i = 0; i < l.size() - ALL * 9 / 10; i++) all.remove(l.get(i));
		dirty = true;
	}
	/** Writes only when something changed. */
	public synchronized void save() throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		s.spots.putAll(all);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
}
