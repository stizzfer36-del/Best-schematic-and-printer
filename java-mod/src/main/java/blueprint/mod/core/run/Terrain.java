package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * Which ground was looked at, what each kind of ground (biome) gave, and where to look next: at the edge of what was seen, where the most per minute is likely.
 * The world is cut into squares of 32 x 32 blocks. Fields that are missing in an older file keep their defaults.
 */
public final class Terrain {
	static final int SIZE = 32, MOST = 2500;
	/** So much weight a guess has against what was really found: as if that many squares had been looked at. */
	static final double GUESS = 3;
	/** The next square is of the same kind as the one beside it, more often than not. */
	static final double SAME = .6;
	/** Fewer than this expected in a square: not worth a way. */
	static final double LEAST = .5;
	/** Seconds for looking round and for finding the way at each stop. */
	static final double LOOK = 15;
	/** One square. at: when it was last looked at. shut: when it could not be reached. found: the most seen there, per kind. */
	static final class Tile { long at, shut; String ground = ""; Map<String, Integer> found = new TreeMap<>(); }
	/** One kind of ground: how many squares of it were looked at, and what was found on them in all. */
	static final class Yield { double looked; Map<String, Double> found = new TreeMap<>(); }
	/** Where to look next. likely: how many are expected there. rate: how many a minute, the way counted in. */
	public record Step(Cell at, double likely, double rate, String why) {}
	private static final class Saved { int version = 1; Map<String, Tile> tiles = new LinkedHashMap<>(); Map<String, Yield> grounds = new TreeMap<>(); }
	private record Key(String world, int x, int z) {}

	/** What a square of some kinds of ground holds as seen from the surface, until enough was looked at. Rough numbers from how the game makes its worlds. */
	private static final Map<String, Map<String, Integer>> KNOWN = Map.ofEntries(
		Map.entry("minecraft:oak_log", Map.of("forest", 30, "flower_forest", 15, "swamp", 15, "dark_forest", 5, "wooded_badlands", 15, "windswept_forest", 15, "plains", 2, "river", 2)),
		Map.entry("minecraft:birch_log", Map.of("birch_forest", 50, "old_growth_birch_forest", 70, "forest", 10, "flower_forest", 5)),
		Map.entry("minecraft:spruce_log", Map.of("taiga", 50, "snowy_taiga", 50, "old_growth_pine_taiga", 90, "old_growth_spruce_taiga", 90, "grove", 30, "windswept_forest", 15, "windswept_hills", 3, "snowy_plains", 2)),
		Map.entry("minecraft:jungle_log", Map.of("jungle", 60, "bamboo_jungle", 25, "sparse_jungle", 12)),
		Map.entry("minecraft:acacia_log", Map.of("savanna", 8, "savanna_plateau", 8, "windswept_savanna", 6)),
		Map.entry("minecraft:dark_oak_log", Map.of("dark_forest", 60)),
		Map.entry("minecraft:pale_oak_log", Map.of("pale_garden", 60)),
		Map.entry("minecraft:mangrove_log", Map.of("mangrove_swamp", 60)),
		Map.entry("minecraft:cherry_log", Map.of("cherry_grove", 40)),
		Map.entry("minecraft:sand", Map.of("desert", 400, "beach", 200, "snowy_beach", 200, "river", 25)),
		Map.entry("minecraft:red_sand", Map.of("badlands", 200, "eroded_badlands", 200, "wooded_badlands", 40)),
		Map.entry("minecraft:gravel", Map.of("windswept_gravelly_hills", 200, "stony_shore", 15, "river", 10)),
		Map.entry("minecraft:clay_ball", Map.of("river", 8, "swamp", 8, "mangrove_swamp", 5)));
	/** The same for ground nobody knows. */
	private static final Map<String, Double> ANYWHERE = Map.of("minecraft:oak_log", 6.0, "minecraft:birch_log", 5.0, "minecraft:spruce_log", 5.0, "minecraft:sand", 10.0, "minecraft:gravel", 4.0, "minecraft:clay_ball", 2.0);

	private final Path file;
	private final Map<Key, Tile> tiles = new LinkedHashMap<>();
	private final Map<String, Yield> grounds = new TreeMap<>();
	private boolean dirty;

	/** file: null keeps it in memory only. */
	public Terrain(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null) return;
		if (s.tiles != null) s.tiles.forEach((k, t) -> {
			String[] p = k == null || t == null ? new String[0] : k.split("\\|");
			if (p.length != 3) return;
			if (t.ground == null) t.ground = "";
			if (t.found == null) t.found = new TreeMap<>();
			try { tiles.put(new Key(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2])), t); } catch (NumberFormatException e) { /* not one of ours */ }
		});
		if (s.grounds != null) s.grounds.forEach((k, y) -> {
			if (k == null || y == null) return;
			if (y.found == null) y.found = new TreeMap<>();
			grounds.put(k, y);
		});
	}
	private static Key key(String world, Cell c) { return new Key(world, Math.floorDiv(c.x(), SIZE), Math.floorDiv(c.z(), SIZE)); }

	/** The square round this place was looked at. ground: its biome ("minecraft:forest"), "" when unknown. True: for the first time. */
	public synchronized boolean looked(String world, Cell c, String ground, long now) {
		Tile t = tiles.computeIfAbsent(key(world, c), k -> new Tile());
		boolean first = t.at == 0;
		if (first || now - t.at > 600_000) dirty = true;
		t.at = Math.max(1, now);
		t.shut = 0;
		if (!first) return false;
		t.ground = ground;
		grounds.computeIfAbsent(ground, k -> new Yield()).looked++;
		if (tiles.size() > MOST) forget();
		return true;
	}
	/** So many of the kind were seen in this square. Counts only for squares that were looked at, and only what is more than before. */
	public synchronized void found(String world, Cell c, String kind, int n) {
		Tile t = tiles.get(key(world, c));
		if (t == null || t.at == 0) return;
		int more = n - t.found.getOrDefault(kind, 0);
		if (more <= 0) return;
		t.found.put(kind, n);
		grounds.computeIfAbsent(t.ground, k -> new Yield()).found.merge(kind, (double) more, Double::sum);
		dirty = true;
	}
	/** Nobody gets there from here: left alone for a day. */
	public synchronized void shut(String world, Cell c, long now) {
		tiles.computeIfAbsent(key(world, c), k -> new Tile()).shut = now;
		dirty = true;
	}
	/** How well this place is still known: 1 just looked at, half after a day, 0 never. */
	public synchronized double known(String world, Cell c, long now) {
		Tile t = tiles.get(key(world, c));
		return t == null || t.at == 0 ? 0 : Math.pow(.5, Math.max(0, now - t.at) / 86_400_000.0);
	}
	public synchronized int size() { return tiles.size(); }

	/** How many of the kind one square of this ground shows: what was found so far, together with the rough guess. */
	public synchronized double likely(String ground, String kind) {
		String name = ground.substring(ground.indexOf(':') + 1);
		double guess = KNOWN.getOrDefault(kind, Map.of()).getOrDefault(name, 0);
		Yield y = grounds.get(ground);
		return y == null ? guess : (guess * GUESS + y.found.getOrDefault(kind, 0.0)) / (GUESS + y.looked);
	}
	/** The same over all ground that was ever looked at. */
	private double anywhere(String kind) {
		double looked = GUESS, found = ANYWHERE.getOrDefault(kind, 0.0) * GUESS;
		for (Yield y : grounds.values()) {
			looked += y.looked;
			found += y.found.getOrDefault(kind, 0.0);
		}
		return found / looked;
	}
	/**
	 * The square to look at next, or null when none promises anything. Only squares beside one that was looked at: the edge of what is known.
	 * reach: blocks it may be away from home. pace: blocks per second. want: how many are needed. each: seconds to take one. danger: how bad it was near a place (WorldMemory), 2 and more is left out.
	 */
	public synchronized Step next(String world, String kind, Cell me, Cell home, double reach, double pace, int want, double each, ToDoubleFunction<Cell> danger, long now) {
		Map<Key, List<Tile>> edge = new LinkedHashMap<>();
		for (var e : tiles.entrySet()) {
			Key k = e.getKey();
			if (e.getValue().at == 0 || !k.world.equals(world) || flat(middle(k, me.y()), home) > reach + 2 * SIZE) continue;
			for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
				Key q = new Key(world, k.x + dx, k.z + dz);
				if (flat(middle(q, me.y()), home) <= reach && open(q, now)) edge.computeIfAbsent(q, x -> new ArrayList<>()).add(e.getValue());
			}
		}
		double all = anywhere(kind);
		Step best = null;
		for (var e : edge.entrySet()) {
			Key k = e.getKey();
			Cell at = middle(k, me.y());
			double beside = 0;
			for (Tile t : e.getValue()) beside += likely(t.ground, kind);
			double n = SAME * beside / e.getValue().size() + (1 - SAME) * all;
			if (n < LEAST) continue;
			double take = Math.min(Math.max(1, want), n);
			double way = 1.4 * flat(me, at) + Math.max(0, flat(at, home) - flat(me, home)); // round trees and water; and what the way home gets longer
			double rate = take / (way / Math.max(1, pace) + LOOK + take * Math.max(0, each)) * 60;
			rate *= 1 + .03 * (8 - e.getValue().size()); // with more unseen ground round it more will be seen from there
			if (best != null && rate <= best.rate) continue;
			double bad = danger.applyAsDouble(at);
			if (bad >= 2) continue;
			rate /= 1 + Math.max(0, bad);
			if (best == null || rate > best.rate) best = new Step(at, n, rate, String.format(Locale.ROOT, "beside %s, about %.0f likely, %.1f a minute", e.getValue().getFirst().ground, n, rate));
		}
		return best;
	}
	private boolean open(Key k, long now) {
		Tile t = tiles.get(k);
		return t == null || t.at == 0 && now - t.shut > 86_400_000L;
	}
	private static Cell middle(Key k, int y) { return new Cell(k.x * SIZE + SIZE / 2, y, k.z * SIZE + SIZE / 2); }
	private static double flat(Cell a, Cell b) { return Math.hypot(a.x() - b.x(), a.z() - b.z()); }

	private void forget() {
		List<Key> l = new ArrayList<>(tiles.keySet());
		l.sort(Comparator.comparingLong(k -> Math.max(tiles.get(k).at, tiles.get(k).shut)));
		for (int i = 0; i < l.size() - MOST * 9 / 10; i++) tiles.remove(l.get(i)); // what the ground gave stays in the sums
	}
	/** Writes only when something changed. */
	public synchronized void save() throws IOException {
		if (file == null || !dirty) return;
		Saved s = new Saved();
		tiles.forEach((k, t) -> s.tiles.put(k.world + "|" + k.x + "|" + k.z, t));
		s.grounds.putAll(grounds);
		Disk.write(file, Disk.GSON.toJson(s));
		dirty = false;
	}
}
