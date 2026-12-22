package blueprint.mod;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.tags.*;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * Ways that plain walking does not cover: gaps, ladders, scaffolding, water, stairs and odd floors, bridging and pillaring.
 * Every step of a way is tried out on the model before it is offered, with the same rules that then press the keys. What the model cannot do is not offered.
 */
final class Moves {
	enum How { WALK, GAP, CLIMB, SWIM, SPAN, PILLAR }
	/** Where the feet can be. kind: f floor, c ladder or scaffolding, w water. low: only crouched. */
	record Node(BlockPos cell, char kind, double y, boolean low) { double x() { return cell.getX() + .5; } double z() { return cell.getZ() + .5; } Vec3 at() { return new Vec3(x(), y, z()); } }
	/** back: cells of run-up. margin: how far from missing the landing is, in blocks. */
	record Jump(int back, boolean sprint, double margin, int ticks) {}
	record Leg(Node from, Node to, How how, double ticks, Jump jump) {}
	private final Printer.Job j; private final Level level; private final Model model; private final Map<List<Object>, Object> known = new HashMap<>();
	/** Why the last way failed; how many ticks the model gives the way; the smallest landing margin that counts as safe. */
	String why = ""; double expected; static final double SAFE = .15; int sims; String took = "";
	Moves(Printer.Job j, Model model) { this.j = j; level = j.level; this.model = model; }

	// ---- where can the feet be ----
	private static boolean harmful(BlockState s) { return s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE) || s.is(BlockTags.CAMPFIRES) || s.is(Blocks.CACTUS) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.WITHER_ROSE) || s.is(Blocks.COBWEB) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.MAGMA_BLOCK) || s.getBlock() instanceof Portal; }
	private boolean room(double x, double y, double z, double h) { return level.noCollision(new AABB(x - .299, y + .001, z - .299, x + .299, y + h, z + .299)); }
	Node spot(BlockPos c) {
		if (!level.hasChunkAt(c)) return null; BlockState s = level.getBlockState(c), up = level.getBlockState(c.above()), b = level.getBlockState(c.below()); if (harmful(s) || harmful(up) || harmful(b)) return null;
		if (s.is(BlockTags.CLIMBABLE)) return new Node(c, 'c', c.getY(), false); var in = s.getCollisionShape(level, c);
		if (s.getFluidState().is(FluidTags.WATER)) return in.isEmpty() && up.getCollisionShape(level, c.above()).isEmpty() ? new Node(c, 'w', c.getY(), false) : null;
		double y; if (!in.isEmpty()) { double t = in.max(Direction.Axis.Y); if (t >= 1) return null; y = c.getY() + t; } else { var under = b.getCollisionShape(level, c.below()); double u = under.isEmpty() ? 0 : under.max(Direction.Axis.Y); if (u < 1 || u > 1.5) return null; y = c.getY() + u - 1; } // walls and fences are 1.5 high
		double x = c.getX() + .5, z = c.getZ() + .5; return room(x, y, z, 1.8) ? new Node(c, 'f', y, false) : room(x, y, z, 1.5) ? new Node(c, 'f', y, true) : null;
	}
	/** The place the character is at now, also when only a corner of it still stands on something. */
	Node here() {
		var p = j.mc.player; BlockPos c = BlockPos.containing(p.getX(), p.getY() + .01, p.getZ()); Node n = spot(c); if (n != null && (n.kind != 'f' || Math.abs(n.y - p.getY()) < .3)) return n; Node best = null; double far = 9;
		for (BlockPos q : BlockPos.betweenClosed(c.offset(-1, -1, -1), c.offset(1, 1, 1))) { Node k = spot(q.immutable()); if (k == null || Math.abs(k.y - p.getY()) > .6) continue; double d = Math.hypot(k.x() - p.getX(), k.z() - p.getZ()); if (d < far && d < 1.2) { far = d; best = k; } } return best;
	}
	private boolean plain(Node n) { BlockState b = level.getBlockState(n.cell.below()); return n.kind == 'f' && !n.low && n.y == n.cell.getY() && b.getBlock().getFriction() == .6f && b.getBlock().getSpeedFactor() == 1 && b.getBlock().getJumpFactor() == 1 && level.getBlockState(n.cell).getBlock().getSpeedFactor() == 1; }
	/** A fall of more than three blocks beside this place. */
	boolean cliff(Node n) { if (n.kind != 'f') return false; for (Direction d : Direction.Plane.HORIZONTAL) { boolean open = true; for (int i = 0; i < 4 && open; i++) { BlockPos c = n.cell.relative(d).below(i); open = level.getBlockState(c).getCollisionShape(level, c).isEmpty() && level.getFluidState(c).isEmpty(); } if (open) return true; } return false; }

	// ---- which keys, from a state, to get from a to g ----
	boolean careful; private double ux, uz, d;
	/** The real character is under way, not a plan: what was learned about slides and jumps counts. Plans go by the model alone. */
	private boolean live;
	/** stop: come to rest on g. Used for trying out and for doing. */
	int keys(Model.State s, Node a, Node g, boolean stop, boolean run, float yaw) {
		double dx = g.x() - s.x(), dz = g.z() - s.z(), dy = g.y - s.y(); if (dy < -.3 && s.ground() && level.getBlockState(a.cell.below()).getBlock() instanceof LadderBlock) { Direction o = level.getBlockState(a.cell.below()).getValue(LadderBlock.FACING); dx += o.getStepX() * .15; dz += o.getStepZ() * .15; } /* in the middle of its cell the character still stands on the ladder's upper edge */ d = Math.hypot(dx, dz); ux = d < .01 ? 0 : dx / d; uz = d < .01 ? 0 : dz / d;
		boolean column = a.cell.getX() == g.cell.getX() && a.cell.getZ() == g.cell.getZ(), scaffold = level.getBlockState(BlockPos.containing(s.x(), s.y() - .01, s.z())).is(Blocks.SCAFFOLDING) || level.getBlockState(BlockPos.containing(s.x(), s.y() + .01, s.z())).is(Blocks.SCAFFOLDING); int k = 0;
		if (column) { if (d > (s.ground() && dy < -.3 ? .02 : .2)) k = Model.toward(dx, dz, yaw, false); return k | (dy > .01 ? Model.JUMP : scaffold || g.kind == 'w' ? Model.SNEAK : 0); }
		double along = s.vx() * ux + s.vz() * uz, sx = s.vx() - along * ux, sz = s.vz() - along * uz; boolean low = a.low || g.low || careful && s.ground() && (cliff(g) || cliff(a));
		Model.State r = stop || d < 1 ? model.rest(low ? Model.SNEAK : 0, yaw, s.ground() ? Model.SLIDE : 14) : s; boolean over = stop && (r.x() - s.x()) * ux + (r.z() - s.z()) * uz >= d - .03;
		if (!over && d > .03) k = Model.toward(ux * .25 - sx, uz * .25 - sz, yaw, run && !low && (!stop || d > 1.2));
		if (dy > .01 && (s.climb() || s.water()) || dy > .6 && s.ground() && d < 1.5 || g.kind == 'w' && s.water() && dy > -.35) k |= Model.JUMP;
		return k | (low && (k & Model.JUMP) == 0 ? Model.SNEAK : 0);
	}
	boolean arrived(Model.State s, Node g, double near) {
		if (Math.abs(g.x() - s.x()) > near || Math.abs(g.z() - s.z()) > near) return false;
		return switch (g.kind) { case 'f' -> s.ground() && Math.abs(s.y() - g.y) < .06; case 'c' -> s.y() > g.y - .02 && s.y() < g.y + .9; default -> s.water() && s.y() > g.y - .2 && s.y() < g.y + .95; };
	}
	/** Ticks from standing still on a to g, or -1. */
	private int tryOut(Node a, Node g, boolean run) {
		live = false; sims++; model.at(a.at(), Vec3.ZERO, a.kind == 'f'); float yaw = (float) Printer.Job.yaw(g.x() - a.x(), g.z() - a.z()); Model.State s = model.state();
		for (int n = 1; n <= 70; n++) { s = model.step(keys(s, a, g, true, run, yaw), yaw, 20); if (arrived(s, g, .3)) return n; if (s.y() < Math.min(a.y, g.y) - 1.2) return -1; } return -1;
	}
	/** What lies around the way: the same blocks give the same answer, wherever they are. */
	private List<Object> key(Node a, Node g, Object what, int back) {
		List<Object> k = new ArrayList<>(List.of(what, g.cell.subtract(a.cell), careful)); BlockPos lo = BlockPos.min(a.cell, g.cell), hi = BlockPos.max(a.cell, g.cell); for (BlockPos c : BlockPos.betweenClosed(lo.offset(-1 - back, -2, -1 - back), hi.offset(1 + back, 3, 1 + back))) k.add(level.getBlockState(c)); return k;
	}

	// ---- jumping over gaps ----
	/** From the rollout's present place: jump this very tick, hold forward for some ticks, let go. {how far from missing the landing on g is (negative: misses), ticks in the air, ticks to hold}, for the best time to let go. */
	double[] land(Node g, float yaw, boolean sprint, double ax, double az) {
		Model.State from = model.state(); double start = (from.x() - g.x()) * ax + (from.z() - g.z()) * az; int go = Model.F | (sprint ? Model.SPRINT : 0); if (model.step(go | Model.JUMP, yaw, 15).ground()) return new double[]{-9, 0, 0}; model.mark2(); double[] best = {-9, 0, 0};
		for (int lo = 0, hi = 15; lo <= hi; ) { int h = (lo + hi) / 2; double[] t = fall(g, yaw, go, ax, az, h, start); if (t[0] > best[0]) best = new double[]{t[0], t[2], h}; if (t[1] < 0) lo = h + 1; else hi = h - 1; } return best;
	}
	/** {margin, where it ends along the way, seen from the middle of g, ticks in the air} */
	private double[] fall(Node g, float yaw, int go, double ax, double az, int hold, double start) {
		model.back2(); Model.State s = model.state(); int n = 0; for (; n < 40 && !s.ground() && s.y() > g.y - 1.5; n++) s = model.step(n < hold ? go : 0, yaw, 15); double at = (s.x() - g.x()) * ax + (s.z() - g.z()) * az; if (!s.ground() || Math.abs(s.y() - g.y) > .06) return new double[]{-9, at, n};
		for (int i = 0; i < 14 && s.speed() > .003; i++) s = model.step(0, yaw, 15); double end = (s.x() - g.x()) * ax + (s.z() - g.z()) * az, margin = .8 - Math.max(Math.abs(at), Math.abs(end));
		if (live && margin >= SAFE / 2) { double more = (at - start) * (j.pr().track.longer(j.mc, "gap", (at - start) * ax, (at - start) * az) - 1); at += more; end += more; margin = .8 - Math.max(Math.abs(at), Math.abs(end)); } // experience aims better, it never allows what the model alone does not
		return new double[]{s.y() < g.y - .05 ? -9 : margin, end, n};
	}
	/** The run-up that lands safest, or null when none is safe. */
	Jump jump(Node a, Node g, Direction dir, double safe) {
		if (missed.contains(List.of(a.cell, g.cell))) return null;
		live = false; int room = 0; for (Node b = a; room < 4 && b != null; ) { b = spot(a.cell.relative(dir.getOpposite(), room + 1)); if (b == null || b.kind != 'f' || b.y != a.y || b.low) break; room++; }
		List<Object> key = key(a, g, room, room); if (known.containsKey(key)) return known.get(key) instanceof Jump q && q.margin >= safe ? q : null;
		float yaw = dir.toYRot(); double ax = dir.getStepX(), az = dir.getStepZ(); Jump best = null;
		for (int back = 0; back <= room && (best == null || best.margin < .45); back++) for (boolean sprint : new boolean[]{false, true}) {
			j.breathe(); sims++; model.at(a.at().subtract(ax * back, 0, az * back), Vec3.ZERO, true); Model.State s = model.state();
			for (int n = 0; n < 40 && s.ground() && s.y() > a.y - .1; n++) {
				double left = (a.x() - s.x()) * ax + (a.z() - s.z()) * az + .8; // to the last point that still carries
				if (left < .75) { model.mark(); double[] l = land(g, yaw, sprint, ax, az); model.back(); Jump q = new Jump(back, sprint, l[0], n + (int) l[1]); if (best == null || q.margin > best.margin + .02 && best.margin < .45 || q.margin >= .45 && q.ticks < best.ticks) best = q; }
				s = model.step(Model.F | (sprint ? Model.SPRINT : 0), yaw, 15);
			}
		}
		known.put(key, best); return best != null && best.margin >= safe ? best : null;
	}

	// ---- finding a way ----
	int most = 2500; // cells looked at before it gives up
	/** Ticks a block still to go counts for in the search. More: straighter at the goal and far fewer cells looked at, over open water above all, and the way may be a little longer. */ double pull = 3;
	boolean mayPlace, bold; BlockPos goal; private static final Object NO = new Object();
	private Leg check(Node a, Node g, How how) {
		boolean level0 = plain(a) && plain(g) && a.y == g.y && a.cell.distManhattan(g.cell) == 1; if (level0 && !careful) return new Leg(a, g, How.WALK, 3.6, null);
		Object t = known.computeIfAbsent(key(a, g, how, 0), k -> { int n = tryOut(a, g, false); return n < 0 ? NO : n; }); return t == NO ? null : new Leg(a, g, how, (Integer) t, null);
	}
	List<Leg> legs(Node a) {
		List<Leg> l = new ArrayList<>(); int dirt = mayPlace ? j.count(Printer.HELPER.asItem()) : 0;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			boolean beside = false; for (int y = 1; y >= -3 && !beside; y--) { Node g = spot(a.cell.relative(d).above(y)); if (g == null) continue; Leg k = check(a, g, g.kind == 'w' || a.kind == 'w' ? How.SWIM : How.WALK); if (k != null) { l.add(k); beside = y <= 0 && y > -2; } }
			if (!bold || beside || a.kind != 'f' || a.low) continue; boolean over = false;
			for (int n = 2; n <= 6 && !over; n++) for (int y = 1; y >= -3 && !over; y--) { if (!j.pr().oldHands && (n > 4 && y > 0 || n > 5 && y > -2)) continue; /* nobody jumps that far */ Node g = spot(a.cell.relative(d, n).above(y)); if (g == null || g.kind != 'f' || g.low) continue; Jump q = jump(a, g, d, SAFE); if (q != null && (j.pr().oldHands || q.margin >= .4 || !deadly(a, d, n))) { l.add(new Leg(a, g, How.GAP, q.ticks + 12 + 10 * q.back, q)); over = true; } }
			if (dirt > 0 && level.getBlockState(a.cell.below()).isCollisionShapeFullBlock(level, a.cell.below())) for (int n = 2; n <= Math.min(dirt + 1, 24); n++) { BlockPos c = a.cell.relative(d, n - 1); if (spot(c) != null && n > 2 || !level.getBlockState(c).isAir() || !level.getBlockState(c.above()).isAir() || !level.getBlockState(c.below()).canBeReplaced()) break; Node g = spot(a.cell.relative(d, n)); if (g != null && g.kind == 'f' && g.y == a.y) { l.add(new Leg(a, g, How.SPAN, 22 * n, null)); break; } if (a.cell.relative(d, n).equals(goal)) { l.add(new Leg(a, new Node(goal, 'f', goal.getY(), false), How.SPAN, 22 * n, null)); break; } }
		}
		for (int y : new int[]{1, -1}) { Node g = spot(a.cell.above(y)); if (g == null || a.kind == 'f' && g.kind == 'f') continue; Leg k = check(a, g, g.kind == 'w' && a.kind == 'w' ? How.SWIM : How.CLIMB); if (k != null) l.add(k); }
		if (bold && dirt > 0 && a.kind == 'f' && a.y == a.cell.getY()) for (int h = 1; h <= Math.min(dirt, 8); h++) {
			boolean free = true; for (int i = 0; i <= h + 1 && free; i++) free = level.getBlockState(a.cell.above(i)).isAir(); if (!free) break; BlockPos top = a.cell.above(h);
			if (top.equals(goal)) { l.add(new Leg(a, new Node(top, 'f', top.getY(), false), How.PILLAR, 16 * h + 10, null)); break; } if (h > 1) for (Direction d : Direction.Plane.HORIZONTAL) { Node g = spot(top.relative(d)); if (g != null && g.kind == 'f' && g.y == top.getY()) l.add(new Leg(a, g, How.PILLAR, 16 * h + 16, null)); }
		}
		return l;
	}
	/** Jumps over gaps and building a way are only thought about when nothing else gets there. */
	List<Leg> path(Node from, BlockPos to) { if (spot(to) == null && (!mayPlace || j.count(Printer.HELPER.asItem()) == 0)) return null; /* nothing to stand on there */ bold = false; List<Leg> l = spot(to) == null ? null : path1(from, to); if (l == null) { bold = true; l = path1(from, to); } return l; }
	private List<Leg> path1(Node from, BlockPos to) {
		goal = to; Map<BlockPos, Leg> by = new HashMap<>(); Map<BlockPos, Double> cost = new HashMap<>(Map.of(from.cell, 0.0)); record At(Node n, double c, double f) {} PriorityQueue<At> q = new PriorityQueue<>(Comparator.comparingDouble(At::f)); q.add(new At(from, 0, 0)); Set<BlockPos> done = new HashSet<>(); long till = System.nanoTime() + (j.pr().oldHands ? Long.MAX_VALUE / 4 : 1_500_000_000L); // nobody stands there thinking for minutes
		while (!q.isEmpty() && done.size() < most) {
			if (System.nanoTime() > till) { j.say("no way", "not found in 1.5 s, " + done.size() + " places looked at"); return bold ? part(from, to, by, cost) : null; }
			At a = q.poll(); if (!done.add(a.n.cell)) continue; if (a.n.cell.equals(to)) { LinkedList<Leg> out = new LinkedList<>(); for (BlockPos c = to; !c.equals(from.cell); c = by.get(c).from.cell) out.addFirst(by.get(c)); expected = a.c; return out; }
			j.breathe(); for (Leg l : legs(a.n)) { double c = a.c + l.ticks; if (c < cost.getOrDefault(l.to.cell, 1e9)) { cost.put(l.to.cell, c); by.put(l.to.cell, l); q.add(new At(l.to, c, c + pull * Math.hypot(l.to.x() - to.getX() - .5, l.to.z() - to.getZ() - .5))); } }
		}
		return bold && !q.isEmpty() ? part(from, to, by, cost) : null;
	}
	/** The time is up: the way to the reached place on firm ground that is nearest to the goal, when it is at least 5 blocks nearer than here and nothing has to be built for it. Null: none. */
	private List<Leg> part(Node from, BlockPos to, Map<BlockPos, Leg> by, Map<BlockPos, Double> cost) {
		BlockPos best = null; double least = Math.sqrt(from.cell.distSqr(to)) - 5; for (var e : by.entrySet()) { double d = Math.sqrt(e.getKey().distSqr(to)); if (d <= least && e.getValue().to.kind == 'f') { least = d; best = e.getKey(); } } if (best == null) return null;
		LinkedList<Leg> out = new LinkedList<>(); for (BlockPos c = best; !c.equals(from.cell); c = by.get(c).from.cell) { Leg k = by.get(c); if (k.how == How.SPAN || k.how == How.PILLAR) return null; out.addFirst(k); } expected = cost.get(best); return out;
	}

	// ---- going there ----
	/** Goes to the cell, whatever it takes. After a knock: stops, waits until it lies still, looks where it is and starts anew. */
	boolean go(BlockPos to) {
		if (spot(to) == null && Planner.standable(level, to) && spot(to.below()) != null) to = to.below(); // the walking search calls a half slab by the cell above it
		why = ""; took = ""; expected = 0; double first = 0; Vec3 failed = null;
		for (int n = 0; n < 8; n++) {
			if (failed != null && failed.distanceTo(j.mc.player.position()) < .5) { j.say("no way", why = "twice stuck at the same place, on the way to " + to.toShortString()); return false; } // the same way again ends the same
			if (j.pr().track.takeKnock()) settle();
			Node from = here(); if (from == null) { settle(); from = here(); } if (from == null) { why = "nothing to stand on here"; return false; }
			if (from.cell.equals(to) && arrived(Model.of(j.mc.player), from, .35)) { if (n == 0) return true; j.halt(); return true; }
			List<Leg> l = path(from, to); if (first == 0) first = expected; expected = first; if (l == null) { why = "no way the model calls safe, from " + from.cell.toShortString() + " to " + to.toShortString(); j.say("no way", why); return false; }
			StringBuilder b = new StringBuilder(); How h = null; for (Leg k : l) if (k.how != h) b.append(b.isEmpty() ? "" : ", ").append((h = k.how).name().toLowerCase(Locale.ROOT)).append(k.jump == null ? "" : String.format(Locale.ROOT, " of %d (run-up %d, %s, margin %.2f)", k.from.cell.distManhattan(k.to.cell) - 1, k.jump.back, k.jump.sprint ? "sprinting" : "walking", k.jump.margin)); took += (took.isEmpty() ? "" : " | ") + b; j.say("way", b + ", " + Math.round(expected) + " ticks by the model");
			Vec3 from0 = j.mc.player.position(); int gaps = missed.size(); if (follow(l)) { if (!l.getLast().to.cell.equals(to)) { j.halt(); why = "only part of the way to " + to.toShortString(); j.say("part of the way", "on from here"); continue; } j.halt(); j.release(j.mc.options.keyShift); return true; }
			if (!j.pr().track.knocked && from0.distanceTo(j.mc.player.position()) < .5 && missed.size() == gaps) failed = j.mc.player.position();
		}
		return false;
	}
	/** Lets go of everything and waits until the character lies still. */
	void settle() { j.halt(); j.release(j.mc.options.keyShift); Vec3 was; for (int i = 0; i < 60; i++) { was = j.mc.player.position(); if (j.mc.player.isInWater()) j.hold(j.mc.options.keyJump); j.tick(); if (was.distanceTo(j.mc.player.position()) < .003 && i > 2) break; } j.release(j.mc.options.keyJump); j.pr().track.takeKnock(); }
	private void apply(int k) { var o = j.mc.options; j.set(o.keyUp, (k & Model.F) != 0); j.set(o.keyDown, (k & Model.B) != 0); j.set(o.keyLeft, (k & Model.L) != 0); j.set(o.keyRight, (k & Model.R) != 0); j.set(o.keyShift, (k & Model.SNEAK) != 0); j.set(o.keySprint, (k & Model.SPRINT) != 0); j.set(o.keyJump, (k & Model.JUMP) != 0); }
	private Model.State real() { model.now(); return model.state(); }
	private static boolean column(Leg k) { return k.from.cell.getX() == k.to.cell.getX() && k.from.cell.getZ() == k.to.cell.getZ(); }
	private static Direction way(Node a, Node g) { int x = g.cell.getX() - a.cell.getX(), z = g.cell.getZ() - a.cell.getZ(); return x == 0 && z == 0 ? g.cell.getY() > a.cell.getY() ? Direction.UP : Direction.DOWN : Math.abs(x) > Math.abs(z) ? x > 0 ? Direction.EAST : Direction.WEST : z > 0 ? Direction.SOUTH : Direction.NORTH; }
	boolean follow(List<Leg> in) {
		List<Leg> l = new ArrayList<>(); // straight level runs in one go
		for (Leg k : in) { Leg p = l.isEmpty() ? null : l.get(l.size() - 1); if (p != null && p.how == How.WALK && k.how == How.WALK && plain(p.from) && plain(p.to) && plain(k.to) && p.from.y == k.to.y && p.to.y == p.from.y /* not over a block and down again: that is no level run */ && way(p.from, p.to) == way(k.from, k.to)) l.set(l.size() - 1, new Leg(p.from, k.to, How.WALK, p.ticks + k.ticks, null)); else if (p != null && p.how == How.CLIMB && k.how == How.CLIMB && column(p) && column(k) && way(p.from, p.to) == way(k.from, k.to)) l.set(l.size() - 1, new Leg(p.from, k.to, How.CLIMB, p.ticks + k.ticks, null)); else l.add(k); }
		if (!j.pr().oldHands) l = straight(l);
		for (int i = 0; i < l.size(); i++) {
			Leg k = l.get(i), n = i + 1 < l.size() ? l.get(i + 1) : null; boolean ok = switch (k.how) { case GAP -> { j.leaping = true; try { yield leap(k); } finally { j.leaping = false; } } /* no eating between run-up and landing */ case SPAN -> span(k); case PILLAR -> pillar(k); default -> walk(k, n); };
			if (!ok) { if (j.pr().track.knocked) { j.say("knocked off course", j.pr().track.how); } else if (why.isEmpty()) why = k.how.name().toLowerCase(Locale.ROOT) + " to " + k.to.cell.toShortString() + " did not work"; j.halt(); return false; }
		}
		j.ease(); return true;
	}
	/** The search goes from cell to cell in four directions, so a slanting way comes out as a stair with a stop and a turn at every block. Over level ground and open water it becomes one line, as far as nothing is in the way. */
	private List<Leg> straight(List<Leg> l) {
		List<Leg> out = new ArrayList<>(); Map<BlockPos, Boolean> free = new HashMap<>();
		for (int i = 0; i < l.size(); ) {
			Leg k = l.get(i); int to = i; double ticks = k.ticks;
			if (k.how == How.WALK || k.how == How.SWIM) { double sum = k.ticks; for (int n = i + 1; n < l.size() && n < i + 40 && l.get(n).how == k.how; n++) { sum += l.get(n).ticks; if (clear(k.from, l.get(n).to, free)) { to = n; ticks = sum; } else if (n > to + 6) break; } }
			out.add(to == i ? k : new Leg(k.from, l.get(to).to, k.how, ticks, null)); i = to + 1;
		}
		return out;
	}
	private boolean clear(Node a, Node g, Map<BlockPos, Boolean> free) {
		if (careful || a.kind == 'c' || a.kind != g.kind || a.y != g.y || a.low || g.low) return false; j.breathe();
		double dx = g.x() - a.x(), dz = g.z() - a.z(), d = Math.hypot(dx, dz); if (d < .1 || d > 40) return false;
		for (double t = 0; t <= d; t += .25) for (int x = -1; x <= 1; x += 2) for (int z = -1; z <= 1; z += 2) {
			BlockPos c = BlockPos.containing(a.x() + dx * t / d + x * .4, a.cell.getY(), a.z() + dz * t / d + z * .4);
			if (!free.computeIfAbsent(c, q -> { Node n = spot(q); return n != null && n.kind == a.kind && n.y == a.y && !n.low && (n.kind == 'w' || plain(n)); })) return false;
		}
		return true;
	}
	/** How far the way turns from one leg to the next, in degrees; straight up or down counts as a full stop. */
	private static double turns(Leg k, Leg n) { if (column(k) || column(n)) return way(k.from, k.to) == way(n.from, n.to) ? 0 : 180; return Math.abs(net.minecraft.util.Mth.wrapDegrees(Printer.Job.yaw(n.to.x() - n.from.x(), n.to.z() - n.from.z()) - Printer.Job.yaw(k.to.x() - k.from.x(), k.to.z() - k.from.z()))); }
	/** A drop of three blocks that the way was planned over is none that the guard at the edge should stop at: it used to crouch there until the time was up. */
	private boolean walk(Leg k, Leg n) {
		double down = k.from.y - k.to.y; if (down <= 2.5 || down > 3.05) return walk1(k, n);
		j.pr().track.fall = 3.1; try { return walk1(k, n); } finally { j.pr().track.fall = 2.9; }
	}
	private boolean walk1(Leg k, Leg n) {
		Node g = k.to; boolean stop = n == null || n.how == How.GAP || n.how == How.SPAN || n.how == How.PILLAR || (j.pr().oldHands || cliff(g) ? way(k.from, g) != way(n.from, n.to) : turns(k, n) > 50) || n.to.y < g.y - 1.1; boolean run = j.feel().gait() > 0, braked = false; double len = Math.hypot(g.x() - k.from.x(), g.z() - k.from.z()); Vec3 since = null;
		for (int t = 0, max = (int) (k.ticks * 4) + 60; t < max; t++) {
			if (t % 20 == 0) { Vec3 now = j.mc.player.position(); if (since != null && since.distanceTo(now) < .1 && len > 1) { why = "something is in the way before " + g.cell.toShortString(); return false; } since = now; } // a second at the same place
			if (j.pr().track.knocked) return false; j.atStart(); Model.State s = real(); double near = n == null ? .2 : stop ? .25 : .45;
			if (arrived(s, g, near) && (!stop || g.kind != 'f' || s.speed() < .06)) { if (n == null) { int last = g.kind == 'w' ? Model.JUMP : g.low ? Model.SNEAK : 0; apply(last); if (last == Model.SNEAK) j.crouched(true, 2); else j.stopped(2); } return true; }
			if (len > 0 && Math.hypot(g.x() - s.x(), g.z() - s.z()) > .8) { double a = Printer.Job.yaw(g.x() - s.x(), g.z() - s.z()); if (!j.pr().oldHands && n != null && n.how == k.how && Math.hypot(n.to.x() - s.x(), n.to.z() - s.z()) > 1.5) a += Math.clamp(net.minecraft.util.Mth.wrapDegrees(Printer.Job.yaw(n.to.x() - s.x(), n.to.z() - s.z()) - a), -25, 25); j.look(a, 18); } live = true; int q = keys(s, k.from, g, stop, run && len > 1.5, j.mc.player.getYRot()); apply(q);
			j.say(g.kind == 'w' || k.from.kind == 'w' ? "swim" : len == 0 ? "climb" : (q & 15) == 0 ? "brake" : (q & Model.JUMP) != 0 ? "jump" : (q & Model.SNEAK) != 0 ? "crouch along" : (q & Model.SPRINT) != 0 ? "sprint" : "walk", (q & 15) == 0 && len > 0 ? "the model says it slides the rest" : "to " + g.cell.toShortString());
			if ((q & 15) == 0 && len > 0 && s.ground() && s.speed() > .05 && !braked) { braked = true; j.pr().track.promise(j.mc, "stop", q); } if (q == 0 || q == Model.SNEAK) j.pr().track.slides(j.mc, q); if ((q & Model.JUMP) != 0 && s.ground()) { j.pr().track.promise(j.mc, "jump", q); j.pr().track.leaps(j.mc, "up", q, 99); }
			j.tick();
		}
		return false;
	}
	/** Back for the run-up, face the gap, run, and jump at the tick from which the model lands best. Never over the edge without a good landing. */
	/** Lava under the gap, or a fall that costs more than half of the health: over that only with room to spare. */
	private boolean deadly(Node a, Direction d, int len) {
		int most = 3 + (int) (j.mc.player.getHealth() / 2);
		for (int i = 1; i < len; i++) for (int down = 1; ; down++) {
			BlockPos p = a.cell.relative(d, i).below(down); if (down > most || !level.hasChunkAt(p) || level.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA)) return true;
			if (!level.getFluidState(p).isEmpty() || !level.getBlockState(p).getCollisionShape(level, p).isEmpty()) break;
		}
		return false;
	}
	private final Set<List<BlockPos>> missed = new HashSet<>(); // gaps it did not get over: another way from now on
	private boolean leap(Leg k) {
		try { boolean ok = leap1(k); if (!ok && !j.pr().oldHands) missed.add(List.of(k.from.cell, k.to.cell)); return ok; } finally { j.takeOff = false; }
	}
	private boolean leap1(Leg k) {
		Direction dir = way(k.from, k.to); Node a = k.from, g = k.to; double ax = dir.getStepX(), az = dir.getStepZ(); float yaw = dir.toYRot(); Track track = j.pr().track;
		if (k.jump.back > 0) { Node b = spot(a.cell.relative(dir.getOpposite(), k.jump.back)); j.say("run-up", k.jump.back + " back"); if (b == null || !walk(new Leg(a, b, How.WALK, 5 * k.jump.back, null), null)) return false; }
		j.turn(yaw, 15, 40, .3); int go = Model.F | (k.jump.sprint ? Model.SPRINT : 0); yaw = j.mc.player.getYRot(); j.takeOff = !j.pr().oldHands; // from here the landing itself is looked at before every step, the guard at the edge would only hold it back
		for (int t = 0; t < 40; t++) {
			if (track.knocked) return false; j.atStart(); Model.State s = real(); double left = (a.x() - s.x()) * ax + (a.z() - s.z()) * az + .8; double[] now = {-9}, next = {-9}; boolean off = false, stays = true;
			if (left < .8) { live = true; model.mark(); now = land(g, yaw, k.jump.sprint, ax, az); model.back(); Model.State m = model.step(go, yaw, 15); off = !m.ground(); if (!off) { stays = model.rest(Model.SNEAK, yaw, 12).y() > a.y - .1; next = land(g, yaw, k.jump.sprint, ax, az); } }
			if (now[0] >= SAFE / 2 && (off || now[0] >= next[0] || now[0] > .45)) { j.say("jump", "gap of " + (a.cell.distManhattan(g.cell) - 1) + String.format(Locale.ROOT, ", %.2f before the edge, %.1f blocks/s, the model lands %.2f from missing", left - .3, s.speed() * 20, now[0])); apply(go | Model.JUMP); track.promise(j.mc, "jump", go | Model.JUMP); track.leaps(j.mc, "gap", go, (int) now[2]); j.tick(); return fly(g, yaw, go, (int) now[2], ax, az); }
			if (off || !stays && next[0] < SAFE / 2) { apply(Model.SNEAK); why = "no safe take-off"; j.crouched(true, 2); j.stopped(4); return false; }
			apply(go); j.say("run up", k.jump.sprint ? "sprinting" : "walking"); j.tick();
		}
		return false;
	}
	private boolean fly(Node g, float yaw, int go, int hold, double ax, double az) {
		Track track = j.pr().track;
		for (int t = 0; t < 50; t++) {
			if (track.knocked) return false; j.atStart(); Model.State s = real(); if (s.ground()) { if (arrived(s, g, .85)) return walk(new Leg(g, g, How.WALK, 5, null), null); return false; }
			apply(t < hold ? go : 0); j.tick();
		}
		return false;
	}
	/** Crouched, leaning out backwards, one block after the other against the side of the last. Each is written down first and never walked on before the server has it. */
	private boolean span(Leg k) {
		Direction d = way(k.from, k.to); var mc = j.mc; Printer pr = j.pr(); if (!j.select(Printer.HELPER.asItem())) return false; int len = k.from.cell.distManhattan(k.to.cell); j.hold(mc.options.keyShift); j.crouched(true, 2);
		for (int i = 1; i <= len; i++) {
			BlockPos p = k.from.cell.below().relative(d, i); if (!level.getBlockState(p).canBeReplaced()) continue; pr.temporary.add(p); BlueprintMod.saveWork(); j.say("bridge", "crouched, over the edge at " + k.from.cell.relative(d, i - 1).toShortString()); boolean put = false;
			for (int t = 0; t < 80 && !put; t++) {
				if (pr.track.knocked) return false; j.atStart(); double ahead = (mc.player.getX() - p.getX() - .5) * d.getStepX() + (mc.player.getZ() - p.getZ() - .5) * d.getStepZ() + .5; if (ahead < .22) j.steer(d.getStepX(), d.getStepZ(), false); else j.halt();
				Planner.Click c = Planner.aimFrom(level, mc.player, mc.player.getMainHandItem(), p, Printer.HELPER.defaultBlockState(), k.from.cell.relative(d, i - 1), mc.player.getEyePosition(), Planner.REACH, false); if (c == null) j.look(Printer.Job.yaw(-d.getStepX(), -d.getStepZ()), 78); else j.look(c.yaw(), c.pitch());
				if (c != null && mc.player.raycastHitResult(1, mc.player) instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && h.getBlockPos().relative(h.getDirection()).equals(p)) { pr.clicks++; j.click(mc.options.keyUse); j.halt(); put = j.settle(p) >= 0 && level.getBlockState(p).is(Printer.HELPER); } else j.tick();
			}
			if (!put) { if (level.getBlockState(p).isAir()) { pr.temporary.remove(p); BlueprintMod.saveWork(); } return false; } pr.helpers++;
		}
		for (int t = 0; t < 120; t++) { if (pr.track.knocked) return false; j.atStart(); Model.State s = real(); double dx = k.to.x() - s.x(), dz = k.to.z() - s.z(), e = Math.hypot(dx, dz); if (e < .25) break; apply(Model.toward(dx, dz, mc.player.getYRot(), false) | Model.SNEAK); j.tick(); }
		j.halt(); j.stopped(2); return true;
	}
	private boolean pillar(Leg k) {
		int h = k.to.cell.getY() - k.from.cell.getY(); if (!walk(new Leg(k.from, k.from, How.WALK, 5, null), null) || !j.raise(h)) { why = "could not pillar up"; return false; } boolean stay = k.to.cell.getX() == k.from.cell.getX() && k.to.cell.getZ() == k.from.cell.getZ(); if (stay) return true;
		j.raised = 0; Node top = new Node(k.from.cell.above(h), 'f', k.from.cell.getY() + h, false); return walk(new Leg(top, k.to, How.WALK, 10, null), null);
	}
}
