package blueprint.mod;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The cheapest way to a place by walking and digging, in ticks, through what the character knows. What it has not seen counts as plain rock.
 * Steps go one cell sideways and at most one up or down, so every way can also be walked back.
 */
final class Shaft {
	static final int NO = -1, WALK = 4;
	private final Printer.Job j; private final Sight s; private final Pick pick; /** Cells to keep away from for now: a mob behind the wall, sculk. */ Predicate<BlockPos> avoid = p -> false; /** Holes that could not be filled from the side. */ final Set<BlockPos> noFill = new HashSet<>();
	Shaft(Printer.Job j, Pick pick) { this.j = j; s = j.sight; this.pick = pick; }

	/** The cells that have to be free for a step from a to its neighbour b. */
	static List<BlockPos> cells(BlockPos a, BlockPos b) { int dy = b.getY() - a.getY(); return dy > 0 ? List.of(a.above(2), b.above(), b) : dy < 0 ? List.of(b.above(2), b.above(), b) : List.of(b.above(), b); }
	static Direction way(BlockPos a, BlockPos b) { return Direction.getNearest(b.getX() - a.getX(), 0, b.getZ() - a.getZ(), Direction.NORTH); }
	int rock(int y) { return pick.ticks(Game.rock(y)); }
	boolean open(BlockPos p) { BlockState b = s.get(p); return s.open(p) && !Planner.harms(b, Blocks.STONE.defaultBlockState()); }
	boolean floor(BlockPos c) { BlockPos f = c.below(); BlockState b = s.get(f); return b != null && (b.isFaceSturdy(j.level, f, Direction.UP) || b.isCollisionShapeFullBlock(j.level, f)) && !Planner.harms(Blocks.AIR.defaultBlockState(), b); }
	/** Can this step simply be walked, as far as it was seen? */
	boolean walks(BlockPos a, BlockPos b) { if (!floor(b)) return false; for (BlockPos c : cells(a, b)) if (!open(c)) return false; for (Direction d : Direction.values()) if (s.lava(b.relative(d))) return false; return true; }
	/** What a step costs, or NO. */
	int cost(BlockPos a, BlockPos b, boolean dig) {
		if (j.level.isOutsideBuildHeight(b.below()) || avoid.test(b)) return NO; if (dig && b.getY() < a.getY() && !j.pr().oldHands && s.loose(a.below(), false)) return NO; /* the way down beside loose gravel starts from firm ground, or both go down */ int t = WALK + (a.getY() == b.getY() ? 0 : 2);
		for (BlockPos c : cells(a, b)) {
			if (open(c)) { if (s.wet(c.above())) t += 5; continue; } if (!dig) return NO; BlockState b0 = s.get(c); if (b0 == null) t += rock(c.getY()); else { if (!b0.getFluidState().isEmpty()) return NO; int d = pick.ticks(b0); if (d >= 1 << 20) return NO; t += d + (b0.getBlock() instanceof FallingBlock ? 15 : 0); }
			for (Direction d : Direction.values()) { BlockPos n = c.relative(d); if (s.wet(n)) { if (s.lava(n)) return NO; t += 60; } if (d == Direction.UP && s.falls(n)) t += 25; }
		}
		BlockState f = s.get(b.below()); if (f == null) { if (!dig) return NO; } else if (!floor(b)) { // a hole: one block into it, when there is something to click on
			if (!dig || noFill.contains(b.below()) || pick.plugCount() < 4 || !f.canBeReplaced()) return NO; boolean side = false; for (Direction d : Direction.values()) if (d != Direction.UP && d != way(a, b).getOpposite()) side |= s.solid(b.below().relative(d)); if (!side) return NO; t += 30;
		}
		for (Direction d : Direction.values()) if (s.lava(b.relative(d)) || s.lava(b.above().relative(d))) return NO;
		if (dig && !j.pr().oldHands && s.falls(b.below())) { if (s.loose(b.below(), true)) return NO; if (s.loose(b.below(), false)) t += 60; } // gravel over a cave carries only until something beside it is broken
		for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos n = b.relative(d); if (s.open(n) && s.open(n.below()) && s.open(n.below(2))) t += 4; } // an edge
		return t;
	}
	int found, looked; /** The whole way including the start, or null. far: least cost that is still missing, never more than the truth in plain rock. */
	List<BlockPos> find(BlockPos from, Predicate<BlockPos> goal, ToIntFunction<BlockPos> far, boolean dig, int most, int limit) {
		record At(BlockPos p, int cost, int sum) { } Map<BlockPos, Integer> best = new HashMap<>(); Map<BlockPos, BlockPos> prev = new HashMap<>(); PriorityQueue<At> q = new PriorityQueue<>((x, y) -> x.sum != y.sum ? x.sum - y.sum : y.cost - x.cost); best.put(from, 0); q.add(new At(from, 0, far.applyAsInt(from))); looked = 0;
		while (!q.isEmpty() && looked < most) {
			At a = q.poll(); if (best.get(a.p) < a.cost) continue; if (goal.test(a.p)) { found = a.cost; LinkedList<BlockPos> l = new LinkedList<>(); for (BlockPos k = a.p; k != null; k = prev.get(k)) l.addFirst(k); return new ArrayList<>(l); }
			if (a.sum > limit) return null; if ((++looked & 31) == 0) j.breathe(); BlockPos from2 = prev.get(a.p); Direction was = from2 == null ? null : way(from2, a.p);
			for (Direction d : Direction.Plane.HORIZONTAL) for (int dy = -1; dy <= 1; dy++) { BlockPos b = a.p.relative(d).above(dy); int c = cost(a.p, b, dig); if (c < 0) continue; int n = a.cost + c + (was != null && was != d ? 2 : 0); if (n < best.getOrDefault(b, Integer.MAX_VALUE)) { best.put(b, n); prev.put(b, a.p); q.add(new At(b, n, n + far.applyAsInt(b))); } }
		}
		return null;
	}
	/** To a level: what the stairs cost at least. */
	ToIntFunction<BlockPos> toLevel(int y) { return p -> { int n = 0, d = Integer.signum(y - p.getY()); for (int k = p.getY(); k != y; k += d) n += 3 * rock(k) + WALK + 2; return n; }; }
	static ToIntFunction<BlockPos> to(BlockPos g) { return p -> WALK * (Math.abs(p.getX() - g.getX()) + Math.abs(p.getZ() - g.getZ())) + 2 * Math.abs(p.getY() - g.getY()); }
}
