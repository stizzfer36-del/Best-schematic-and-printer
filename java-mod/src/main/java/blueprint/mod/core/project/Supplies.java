package blueprint.mod.core.project;

import java.util.*;

/**
 * What a build still lacks, and how to get it: counts the bag and the chests once, uses what earlier crafts leave over, puts every part before what is made of it,
 * and names what cannot be made here. Item ids throughout.
 */
public final class Supplies {
	public enum Way { GATHER, MINE, SMELT, CRAFT }
	/** One set: what goes in and how many come out. Mined and gathered things have no ingredients. */
	public record Recipe(Way way, int yield, Map<String, Integer> per) {}
	/** How an item is made here, or null when it has to be bought or brought. */
	public interface Book { Recipe of(String item); }
	/** How long it takes to make n. */
	public interface Pace { double seconds(Way way, String item, int n); }
	/** uses: everything it takes, for the whole amount. */
	public record Make(Way way, String item, int amount, Map<String, Integer> uses) {}
	/** need: the bill. have: the part of it that is there. makes: in working order. shortage: neither there nor to be made. */
	public record Plan(Map<String, Integer> need, Map<String, Integer> have, List<Make> makes, Map<String, Integer> shortage) {
		public boolean ready() { return makes.isEmpty() && shortage.isEmpty(); }
		/** How many pieces of the bill are missing. */
		public int missing() {
			int n = 0;
			for (var e : need.entrySet()) n += e.getValue() - have.getOrDefault(e.getKey(), 0);
			return n;
		}
	}
	private static final int DEEP = 12;
	private Supplies() {}

	/** Several builds on one bill. Tools do every build in turn, so the most any of them asks for is enough. */
	public static Map<String, Integer> merge(Collection<Map<String, Integer>> bills, Set<String> tools) {
		Map<String, Integer> m = new LinkedHashMap<>();
		for (var b : bills) b.forEach((k, v) -> { if (v > 0) m.merge(k, v, tools.contains(k) ? Math::max : Integer::sum); });
		return m;
	}
	/** Hands the stock out to the builds in their order: the first gets all it asks for before the next gets any. What each one lacks. */
	public static List<Map<String, Integer>> share(List<Map<String, Integer>> bills, Map<String, Integer> stock, Set<String> tools) {
		Map<String, Integer> left = new HashMap<>(stock);
		List<Map<String, Integer>> out = new ArrayList<>();
		for (var b : bills) {
			Map<String, Integer> lack = new LinkedHashMap<>();
			b.forEach((k, v) -> {
				int have = Math.min(v, Math.max(0, left.getOrDefault(k, 0)));
				if (!tools.contains(k)) left.merge(k, -have, Integer::sum);
				if (v > have) lack.put(k, v - have);
			});
			out.add(lack);
		}
		return out;
	}
	/** What others hold of an item. mine: names whose goods are free for the one who asks. again: a second name for what the owners in same hold already; only what it holds beyond them counts. */
	public static int held(Map<String, Map<String, Integer>> all, Set<String> mine, String again, Set<String> same, String item) {
		int n = 0, twin = 0;
		for (var e : all.entrySet()) {
			if (mine.contains(e.getKey()) || e.getKey().equals(again)) continue;
			int v = e.getValue().getOrDefault(item, 0);
			n += v;
			if (same.contains(e.getKey())) twin += v;
		}
		return n + (mine.contains(again) ? 0 : Math.max(0, all.getOrDefault(again, Map.of()).getOrDefault(item, 0) - twin));
	}
	/** Comes from a tree as it is. Stripped wood does not. */
	public static boolean felled(String id) { return id.endsWith("_log") && !id.contains("stripped_"); }
	/** Water is carried in buckets, and an empty one is filled at the pool: with enough empty ones only those are asked for. */
	public static Map<String, Integer> buckets(Map<String, Integer> bill, Map<String, Integer> stock, int most) {
		String water = "minecraft:water_bucket", empty = "minecraft:bucket";
		Map<String, Integer> m = new LinkedHashMap<>(bill);
		Integer fills = m.remove(water);
		if (fills == null || fills <= 0) return m;
		int more = Math.min(fills, most) - stock.getOrDefault(water, 0);
		if (more > 0) m.merge(empty, more, Integer::sum);
		return m;
	}

	public static Plan plan(Map<String, Integer> need, Map<String, Integer> stock, Book book) {
		Map<String, Integer> left = new HashMap<>();
		stock.forEach((k, v) -> { if (v > 0) left.put(k, v); });
		Map<String, Integer> have = new LinkedHashMap<>(), lack = new LinkedHashMap<>(), sets = new LinkedHashMap<>(), short0 = new LinkedHashMap<>();
		Map<String, Recipe> how = new HashMap<>();
		// what the bill itself asks for is set aside first, so that no part is made out of a finished block another line needs
		need.forEach((k, v) -> {
			int n = Math.min(v, left.getOrDefault(k, 0));
			if (n > 0) { have.put(k, n); left.merge(k, -n, Integer::sum); }
			if (v > n) lack.put(k, v - n);
		});
		lack.forEach((k, v) -> expand(k, v, left, sets, short0, how, book, new ArrayDeque<>()));
		List<Make> makes = new ArrayList<>();
		for (String k : order(sets.keySet(), how)) {
			Recipe r = how.get(k);
			Map<String, Integer> uses = new LinkedHashMap<>();
			r.per.forEach((i, n) -> uses.put(i, n * sets.get(k)));
			makes.add(new Make(r.way, k, sets.get(k) * Math.max(1, r.yield), uses));
		}
		return new Plan(new LinkedHashMap<>(need), have, makes, short0);
	}
	private static void expand(String item, int n, Map<String, Integer> left, Map<String, Integer> sets, Map<String, Integer> lack, Map<String, Recipe> how, Book book, Deque<String> path) {
		int use = Math.min(n, left.getOrDefault(item, 0));
		if (use > 0) left.merge(item, -use, Integer::sum);
		n -= use;
		if (n <= 0) return;
		// an item that is made out of itself further down (ingots and blocks) is not made at all
		Recipe r = path.contains(item) || path.size() >= DEEP ? null : how.containsKey(item) ? how.get(item) : book.of(item);
		if (r == null) {
			lack.merge(item, n, Integer::sum);
			return;
		}
		how.put(item, r);
		int each = Math.max(1, r.yield), times = (n + each - 1) / each, sets0 = apart(item, r, left, book);
		if (times > sets0) { // the blocks there are get opened; nobody makes blocks of it to open them again
			lack.merge(item, n - sets0 * each, Integer::sum);
			n = sets0 * each;
			times = sets0;
			if (times == 0) return;
		}
		sets.merge(item, times, Integer::sum);
		if (times * each > n) left.merge(item, times * each - n, Integer::sum);
		path.push(item);
		for (var e : r.per.entrySet()) expand(e.getKey(), times * e.getValue(), left, sets, lack, how, book, path);
		path.pop();
	}
	/** How often a recipe can be used that only takes a block of the item apart again (hay into wheat): as often as there are blocks. No limit for all others. */
	private static int apart(String item, Recipe r, Map<String, Integer> left, Book book) {
		if (r.yield < 2 || r.per.size() != 1) return Integer.MAX_VALUE;
		var e = r.per.entrySet().iterator().next();
		if (e.getValue() != 1) return Integer.MAX_VALUE;
		Recipe back = book.of(e.getKey());
		return back != null && back.per.containsKey(item) ? Math.max(0, left.getOrDefault(e.getKey(), 0)) : Integer.MAX_VALUE;
	}
	/** Parts before what is made of them; among those that are free, the furnace first, because it works by itself. */
	private static List<String> order(Collection<String> items, Map<String, Recipe> how) {
		List<String> out = new ArrayList<>(), rest = new ArrayList<>(items);
		while (!rest.isEmpty()) {
			String pick = null;
			for (String k : rest) {
				if (how.get(k).per.keySet().stream().anyMatch(i -> !i.equals(k) && rest.contains(i))) continue;
				if (pick == null || rank(how.get(k)) < rank(how.get(pick))) pick = k;
			}
			if (pick == null) pick = rest.getFirst(); // two recipes that need each other: any order will do, the shortage tells
			rest.remove(pick);
			out.add(pick);
		}
		return out;
	}
	private static int rank(Recipe r) { return switch (r.way) { case SMELT -> 0; case GATHER -> 1; case MINE -> 2; case CRAFT -> 3; }; }

	/** Largest amount of one job: what is made is put away between two of them. */
	public static final int BATCH = 512;
	/** Most jobs from one plan; the rest is planned when these are over. */
	public static final int JOBS = 48;
	/** The same for crafts: whole sets for every number that a craft gives. */
	private static final int CRAFTS = 480;
	/** The plan as jobs. ids are only good inside this list: Project.split() gives them their names. */
	public static List<Work> works(Plan plan, Pace pace) {
		List<Work> out = new ArrayList<>();
		Map<String, List<String>> makers = new HashMap<>();
		for (Make m : plan.makes) {
			int most = m.way == Way.CRAFT ? CRAFTS : BATCH, sets = Math.max(1, (m.amount + most - 1) / most), given = 0;
			Map<String, Integer> rest = new HashMap<>(m.uses);
			for (int i = 0; i < sets && out.size() < JOBS; i++) {
				int n = Math.min(most, m.amount - given);
				given += n;
				Work w = new Work("" + out.size(), m.way.name(), m.item, n);
				w.gives(m.item, n);
				for (var u : m.uses.entrySet()) {
					int part = Math.min(rest.get(u.getKey()), (int) Math.ceil((double) u.getValue() * n / m.amount));
					rest.merge(u.getKey(), -part, Integer::sum); // together never more than there is
					if (part > 0) w.needs.put(u.getKey(), part);
					w.ended(makers.getOrDefault(u.getKey(), List.of()).toArray(String[]::new));
				}
				w.seconds = pace.seconds(m.way, m.item, n);
				if (m.way == Way.SMELT) {
					w.alone = 10.0 * Math.min(64, n);
					w.seconds = Math.min(w.seconds, 60 + n / 4.0); // the burning itself is nobody's time
				}
				w.exposed = m.way == Way.GATHER;
				w.optional = true; // the plan is drawn up again after them, and that one decides
				w.most = 2;
				makers.computeIfAbsent(m.item, k -> new ArrayList<>()).add(w.id);
				out.add(w);
			}
		}
		return out;
	}
	/** Keeps the bill to what the bag can hold where there is no chest to put things in, in the order of the bill. room: free slots, plus those that already hold parts of it. */
	public static Map<String, Integer> fit(Map<String, Integer> need, int room, java.util.function.ToIntFunction<String> stack) {
		Map<String, Integer> m = new LinkedHashMap<>();
		int left = room;
		for (var e : need.entrySet()) {
			int max = Math.max(1, stack.applyAsInt(e.getKey())), slots = (e.getValue() + max - 1) / max, take = Math.min(slots, left);
			if (take <= 0) continue;
			left -= take;
			m.put(e.getKey(), Math.min(e.getValue(), take * max));
		}
		return m;
	}
	/** How many come out of one craft, by the kind of block, for recipes whose book does not say. */
	public static int yields(String id) {
		String n = id.replace("minecraft:", "");
		for (var e : YIELD.entrySet()) if (n.endsWith(e.getKey())) return e.getValue();
		return 1;
	}
	private static final Map<String, Integer> YIELD = new LinkedHashMap<>();
	static {
		YIELD.put("_fence_gate", 1);
		YIELD.put("_slab", 6);
		YIELD.put("_stairs", 4);
		YIELD.put("_wall", 6);
		YIELD.put("_fence", 3);
		YIELD.put("_trapdoor", 2);
		YIELD.put("_door", 3);
		YIELD.put("_sign", 3);
		YIELD.put("glass_pane", 16);
		YIELD.put("iron_bars", 16);
		YIELD.put("_planks", 4);
		YIELD.put("ladder", 3);
		YIELD.put("scaffolding", 6);
	}
	/** "12 slime block, 3 quartz". */
	public static String list(Map<String, Integer> m) {
		StringJoiner j = new StringJoiner(", ");
		int n = 0;
		for (var e : m.entrySet()) {
			if (n++ == 5 && m.size() > 6) { j.add((m.size() - 5) + " more kinds"); break; }
			j.add(e.getValue() + " " + Chooser.plain(e.getKey()));
		}
		return j.toString();
	}
}
