package blueprint.mod;

import com.google.gson.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Which way to walk, and where to stand. Finds several good ways instead of always the same one, gives each its time in seconds (gait, jumps, drops, corners, edges),
 * and takes one by chance among those that are at most "bound" percent slower than the best; 0 = always the best. Cells and jumps used lately are less likely, a step that failed is left out.
 * The chance comes from the seed and the number of the choice: the same seed and the same situations give the same choices.
 * Every way stays inside the cells the flood found walkable, so variety never leads anywhere the plain way was not allowed to go.
 */
final class Routes {
	/** path: every step. keep: numbers of steps that are not cut short. corners: where it turns. body: every cell the body passes. */
	record Route(List<BlockPos> path, Set<Integer> keep, List<BlockPos> corners, List<BlockPos> body, List<BlockPos> jumps, double time) {}
	private record Step(BlockPos a, BlockPos b) {}
	/** Shorter trips have nothing to choose. */
	static final int SHORT = 6; private static final int TRIES = 8;
	/** Estimates, not measured: seconds more than walking on, for a step up, each block down, a corner of 90 degrees, and each cell beside a drop. The log sets the real time of every trip against them. */
	private static final double UP = .35, DOWN = .15, CORNER = .12, EDGE = .02;
	final long seed; private long choices; private final Map<BlockPos, Double> worn = new HashMap<>(); private final Map<Step, Integer> failed = new HashMap<>();
	Routes(long seed) { this.seed = seed; }

	private Random chance() { return new Random(seed * 0x9E3779B97F4A7C15L + choices++ * 7919); }
	private double used(BlockPos p) { return worn.getOrDefault(p, 0.0); }
	private void wear(Collection<BlockPos> cells, Collection<BlockPos> jumps) { worn.replaceAll((p, v) -> v * .85); worn.values().removeIf(v -> v < .05); for (BlockPos p : cells) worn.merge(p, 1.0, Double::sum); for (BlockPos p : jumps) worn.merge(p, 2.0, Double::sum); }
	private static int draw(Random r, double[] w) { double sum = 0; for (double v : w) sum += v; double x = r.nextDouble() * sum; int i = 0; while (i < w.length - 1 && (x -= w[i]) > 0) i++; return i; }
	private JsonObject line(String choice, String why) { JsonObject o = new JsonObject(); o.addProperty("choice", choice); o.addProperty("number", choices); o.addProperty("why", why); return o; }

	/** One of several spots to stand on, all within the bound already; best first. */
	<T> T spot(List<T> good, Function<T, BlockPos> cell, List<Double> cost, int bound, Consumer<JsonObject> log) {
		if (good.size() < 2) return good.isEmpty() ? null : good.getFirst(); int take = draw(chance(), good.stream().mapToDouble(g -> Math.exp(-used(cell.apply(g)))).toArray());
		JsonObject o = line("spot", "by chance among " + good.size() + " within " + bound + "%, less used ones more likely"); JsonArray a = new JsonArray(), c = new JsonArray(); for (T g : good) a.add(cell.apply(g).toShortString()); for (double d : cost) c.add(Math.round(d * 1e4) / 1e4); o.add("candidates", a); o.add("cost", c); o.addProperty("taken", take); log.accept(o); return good.get(take);
	}
	/** This step did not work out. Left out until something has been built, unless there is no other way. */
	void failed(BlockPos a, BlockPos b, int built) { failed.put(new Step(a, b), built); }

	private static boolean clear(Planner.Flood now, BlockPos a, BlockPos b, Collection<BlockPos> cells) {
		double x = a.getX() + .5, z = a.getZ() + .5, dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), d = Math.hypot(dx, dz); if (a.getY() != b.getY() || d > 40 || d < .1) return false;
		for (double k = 0; k <= d; k += .25) for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) { BlockPos c = BlockPos.containing(x + dx * k / d + i * .32, a.getY(), z + dz * k / d + j * .32); if (!now.contains(c)) return false; if (cells != null) cells.add(c); }
		return true;
	}
	/** Cuts the steps short the way the walk does, and adds up the time. Null when a step in it failed lately. */
	private Route time(Planner.Flood now, List<BlockPos> path, Set<Integer> keep, double speed, double hop, boolean all, Predicate<BlockPos> edge) {
		BlockPos at = now.from; if (!all) for (BlockPos p : path) { if (failed.containsKey(new Step(at, p))) return null; at = p; } at = now.from;
		List<BlockPos> corners = new ArrayList<>(), jumps = new ArrayList<>(), body = new ArrayList<>(); double time = 0; Vec3 came = null;
		for (int i = 0; i < path.size(); ) {
			int j = i; while (!keep.contains(j) && j + 1 < path.size() && clear(now, at, path.get(j + 1), null)) j++;
			BlockPos to = path.get(j); Set<BlockPos> under = new LinkedHashSet<>(); if (!clear(now, at, to, under)) { under.clear(); under.add(to); }
			double d = Math.hypot(to.getX() - at.getX(), to.getZ() - at.getZ()); int dy = to.getY() - at.getY(); time += d / (d > 8 ? hop : speed) + (dy > 0 ? UP : -dy * DOWN); if (dy > 0) jumps.add(at);
			Vec3 go = new Vec3(to.getX() - at.getX(), 0, to.getZ() - at.getZ()).normalize(); if (came != null) time += CORNER * (1 - came.dot(go)); came = go; for (BlockPos c : under) if (edge.test(c)) time += EDGE;
			corners.add(to); body.addAll(under); at = to; i = j + 1;
		}
		return new Route(path, keep, corners, body, jumps, time);
	}

	/** The cheapest way over the cells of "now" when every cell costs a little more by chance, and more where it has been walked lately. */
	private List<BlockPos> search(Map<BlockPos, List<BlockPos>> next, Level l, Planner.Flood now, BlockPos to, long noise, double amp, Runnable breathe) {
		record At(BlockPos p, double f) {} Map<BlockPos, Double> g = new HashMap<>(Map.of(now.from, 0.0)); Map<BlockPos, BlockPos> prev = new HashMap<>(); Set<BlockPos> done = new HashSet<>(); PriorityQueue<At> q = new PriorityQueue<>(Comparator.comparingDouble(At::f)); q.add(new At(now.from, 0));
		while (!q.isEmpty()) {
			BlockPos c = q.poll().p; if (!done.add(c)) continue; if (c.equals(to)) break; if ((done.size() & 63) == 0) breathe.run();
			for (BlockPos n : next.computeIfAbsent(c, k -> { List<BlockPos> o = new ArrayList<>(); for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos s = Planner.step(l, k, k.relative(d), now.blocked, now.drop); if (s != null && now.contains(s)) o.add(s); } return o; })) {
				if (done.contains(n) || failed.containsKey(new Step(c, n))) continue; int dy = n.getY() - c.getY(); long h = (n.asLong() ^ noise) * 0x9E3779B97F4A7C15L; h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
				double v = g.get(c) + (1 + amp * ((h >>> 40) / (double) (1 << 24))) + (dy > 0 ? 2 : -.8 * dy) + .3 * used(dy > 0 ? c : n); if (v < g.getOrDefault(n, 1e18)) { g.put(n, v); prev.put(n, c); q.add(new At(n, v + Math.abs(n.getX() - to.getX()) + Math.abs(n.getZ() - to.getZ()))); }
			}
		}
		if (!prev.containsKey(to)) return null; LinkedList<BlockPos> out = new LinkedList<>(); for (BlockPos k = to; !k.equals(now.from); k = prev.get(k)) out.addFirst(k); return out;
	}

	/** Null when there is no way at all. */
	Route route(Level l, Planner.Flood now, BlockPos to, Feel.Values feel, int built, Predicate<BlockPos> edge, Runnable breathe, Consumer<JsonObject> log) {
		failed.values().removeIf(b -> built > b); List<BlockPos> plain = now.path(to); if (plain == null) return null; if (plain.isEmpty()) return new Route(List.of(to), Set.of(), List.of(to), List.of(to), List.of(), 0);
		int bound = feel.vary(); double speed = feel.gait() > 0 ? 5.6 : 4.3, hop = feel.gait() > 1 ? 6.9 : speed; Route first = time(now, plain, Set.of(), speed, hop, false, edge); boolean again = false;
		if (first != null && plain.size() < SHORT) return first;
		List<Route> all = new ArrayList<>(); if (first != null) all.add(first); Random r = chance(); Map<BlockPos, List<BlockPos>> next = new HashMap<>();
		for (int i = 0; i < TRIES; i++) {
			List<BlockPos> path = search(next, l, now, to, r.nextLong(), .4 + .3 * (i % 3), breathe); if (path == null) break;
			Set<Integer> keep = new HashSet<>(); if (bound > 0 && i % 2 == 1 && path.size() > 5) keep.add(2 + r.nextInt(path.size() - 4)); // half of them go past a point on purpose, otherwise open ground has only one way: straight on
			Route one = time(now, path, keep, speed, hop, false, edge); if (one != null && all.stream().noneMatch(o -> o.corners.equals(one.corners))) all.add(one);
		}
		if (all.isEmpty()) { again = true; all.add(time(now, plain, Set.of(), speed, hop, true, edge)); }
		all.sort(Comparator.comparingDouble(Route::time)); double best = all.getFirst().time; List<Route> good = bound == 0 ? all.subList(0, 1) : all.stream().filter(o -> o.time <= best * (1 + bound / 100.0) + 1e-9).toList();
		int take = draw(r, good.stream().mapToDouble(o -> { double u = 0; for (BlockPos p : o.body) u += used(p); for (BlockPos p : o.jumps) u += 3 * used(p); return Math.exp(-1.5 * u / Math.max(1, o.body.size())); }).toArray()); Route out = good.get(take); wear(new LinkedHashSet<>(out.body), out.jumps);
		JsonObject o = line("route", again ? "the only way, although a step in it failed before" : bound == 0 ? "always the fastest" : good.size() == 1 ? "no other way within " + bound + "%" : "by chance among " + good.size() + " within " + bound + "%, less used ones more likely");
		JsonArray t = new JsonArray(); for (Route k : all) t.add(Math.round(k.time * 100) / 100.0); o.addProperty("from", now.from.toShortString()); o.addProperty("to", to.toShortString()); o.add("seconds", t); o.addProperty("within", good.size()); o.addProperty("taken", take);
		o.addProperty("corners", String.valueOf(out.corners.stream().map(BlockPos::toShortString).toList())); o.addProperty("jumps", String.valueOf(out.jumps.stream().map(BlockPos::toShortString).toList())); log.accept(o); return out;
	}
	/** The same stand counts as used, so the next time another one near it is more likely. */
	void stood(BlockPos p) { worn.merge(p, 1.0, Double::sum); }
}
