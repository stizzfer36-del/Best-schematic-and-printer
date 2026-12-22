package blueprint.mod;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Finds a stance + aim whose vanilla-predicted result equals the intended state. Reads the world only. */
final class Planner {
	static final double CROUCH_EYE = 1.27;
	/** From the character's own reach (4.5 in survival), with a margin; planning keeps some more for standing slightly off. */
	static double REACH = 4.4, PLAN_REACH = 4.1;
	static void range(double r) { REACH = r - .1; PLAN_REACH = r - .4; }
	record Click(BlockPos target, BlockState want, BlockPos stance, float yaw, float pitch, BlockHitResult hit, double reach) {}

	private static final Method PLACEMENT;
	static {
		try { PLACEMENT = BlockItem.class.getDeclaredMethod("getPlacementState", BlockPlaceContext.class); PLACEMENT.setAccessible(true); }
		catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}

	/** Clicks are planned crouched, except where the caller says otherwise: chests join differently. */
	static boolean crouching = true;
	/** Where the camera looks now, when a click should be picked that needs little turning; NaN = does not matter. */
	static double viewYaw = Double.NaN, viewPitch;
	/** Vanilla placement logic, evaluated for a view direction the player does not have yet. */
	private static final class Ctx extends BlockPlaceContext {
		final float yaw; final Direction[] order;
		Ctx(Level l, Player p, ItemStack s, BlockHitResult h, float yaw, float pitch) { this(l, p, s, h, yaw, pitch, yaw); }
		/** The game asks the body for north, east, south and west, but the head for "the way he looks"; on the server the head follows one tick later. */
		Ctx(Level l, Player p, ItemStack s, BlockHitResult h, float yaw, float pitch, float head) {
			super(l, p, InteractionHand.MAIN_HAND, s, h);
			this.yaw = yaw;
			Vec3 look = Vec3.directionFromRotation(pitch, head);
			order = Direction.values().clone();
			Arrays.sort(order, Comparator.comparingDouble(d -> -(look.x * d.getStepX() + look.y * d.getStepY() + look.z * d.getStepZ())));
		}
		@Override public boolean isSecondaryUseActive() { return crouching; }
		@Override public Direction getHorizontalDirection() { return Direction.fromYRot(yaw); }
		@Override public float getRotation() { return yaw; }
		@Override public Direction getNearestLookingDirection() { return order[0]; } // the game does not swap in the clicked face here
		@Override public Direction getNearestLookingVerticalDirection() { for (Direction d : order) if (d.getAxis() == Direction.Axis.Y) return d; return Direction.UP; }
		@Override public Direction[] getNearestLookingDirections() {
			Direction[] a = order.clone();
			if (replaceClicked) return a;
			Direction face = getClickedFace().getOpposite();
			int i = 0; while (i < a.length && a[i] != face) i++;
			if (i > 0) { System.arraycopy(a, 0, a, 1, i); a[0] = face; }
			return a;
		}
	}

	/** Also null when the block would land in another cell than t: a click on the side of a half slab goes next door. */
	static BlockState predict(Level l, Player p, ItemStack s, BlockHitResult h, float yaw, float pitch, BlockPos t) {
		if (scaffold(s)) { // its own item class moves the block on to the next free cell: along the clicked face when crouched, otherwise up, or ahead when clicked on top
			Ctx c = new Ctx(l, p, s, h, yaw, pitch); BlockPlaceContext to = c.canPlace() ? ((BlockItem) s.getItem()).updatePlacementContext(c) : null; return to != null && to.getClickedPos().equals(t) ? state(s, to) : null;
		}
		return new Ctx(l, p, s, h, yaw, pitch).getClickedPos().equals(t) ? predict(l, p, s, h, yaw, pitch) : null;
	}
	static boolean scaffold(ItemStack s) { return s.is(net.minecraft.world.item.Items.SCAFFOLDING); }
	private static BlockState state(ItemStack s, BlockPlaceContext c) { try { return (BlockState) PLACEMENT.invoke(s.getItem(), c); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	/** Outlines as they are with this item in hand: scaffolding is a full block for whoever holds scaffolding, and a lattice for everybody else. */
	private static final class Holding extends net.minecraft.world.phys.shapes.EntityCollisionContext { Holding(Player p, ItemStack s) { super(p.isDescending(), false, p.getY(), s, false, p); } }
	static BlockState predict(Level l, Player p, ItemStack s, BlockHitResult h, float yaw, float pitch) { return predict(l, p, s, h, yaw, pitch, yaw); }
	static BlockState predict(Level l, Player p, ItemStack s, BlockHitResult h, float yaw, float pitch, float head) {
		if (!(s.getItem() instanceof BlockItem item)) return null;
		Ctx c = new Ctx(l, p, s, h, yaw, pitch, head);
		if (!c.canPlace()) return null;
		try { return (BlockState) PLACEMENT.invoke(item, c); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}

	/** Does the same click still give the wanted block when the aim or the spot is slightly off? (door hinges, slab halves, log axes) */
	private static boolean steady(Level l, Player p, ItemStack stack, BlockPos t, BlockState want, BlockHitResult h, float yaw, float pitch) {
		Direction.Axis a = h.getDirection().getAxis(); Vec3 c = h.getLocation();
		for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) {
			double u = i * .08, v = j * .08;
			Vec3 q = a == Direction.Axis.X ? c.add(0, u, v) : a == Direction.Axis.Y ? c.add(u, 0, v) : c.add(u, v, 0);
			if (!Steps.gives(predict(l, p, stack, new BlockHitResult(q, h.getDirection(), h.getBlockPos(), false), yaw + i * 3, pitch + j * 3, t), want)) return false;
		}
		return true;
	}

	private static final double[] POINTS = {.5, .2, .8}, RIM = {.5, .2, .8, .06, .94};
	/** Where on a face to aim. A hopper, cauldron or composter is hollow: only its rim is at the top. */
	private static double[] points(BlockState s, Direction f) { var b = s.getBlock(); return f == Direction.UP && (b instanceof net.minecraft.world.level.block.HopperBlock || b instanceof net.minecraft.world.level.block.AbstractCauldronBlock || b instanceof net.minecraft.world.level.block.ComposterBlock) ? RIM : POINTS; }
	/** A face is only clicked when a player would see it: the strip it makes on the screen is at least 0.8 degrees high (about 12 pixels at 1920x1080), and at least a third of it is in view. */
	static final double SLANT = Math.toRadians(.8); static final int IN_VIEW = 3;
	private static boolean seen(Level l, BlockPos n, Direction f, AABB b, Vec3 eye, Holding held) {
		int in = 0; double slant = 0; double[] at = points(l.getBlockState(n), f);
		for (double u : at) for (double v : at) {
			double x = b.minX + (b.maxX - b.minX) * u, y = b.minY + (b.maxY - b.minY) * v, z = b.minZ + (b.maxZ - b.minZ) * (f.getAxis() == Direction.Axis.X ? u : v);
			switch (f) { case UP -> y = b.maxY; case DOWN -> y = b.minY; case EAST -> x = b.maxX; case WEST -> x = b.minX; case SOUTH -> z = b.maxZ; case NORTH -> z = b.minZ; }
			Vec3 dir = new Vec3(x, y, z).subtract(eye); double d = dir.length(); if (d > 6 || d < .3) continue; double s = -(dir.x * f.getStepX() + dir.y * f.getStepY() + dir.z * f.getStepZ()) / d; if (s <= 0) continue; slant = Math.max(slant, s / d);
			BlockHitResult h = l.clip(new ClipContext(eye, eye.add(dir.scale((d + .05) / d)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, held));
			if (h.getType() == HitResult.Type.BLOCK && h.getDirection() == f && h.getBlockPos().equals(n) && slant >= SLANT && ++in >= IN_VIEW) return true;
		}
		return false;
	}

	static Click aimFrom(Level l, Player p, ItemStack stack, BlockPos t, BlockState want, BlockPos stance, Vec3 eye, double reach, boolean steadyOnly) {
		Click best = null; double bestScore = 1e9; var held = new Holding(p, stack);
		if (want.getBlock() instanceof net.minecraft.world.level.block.BedBlock) { BlockPos head = t.relative(want.getValue(net.minecraft.world.level.block.BedBlock.FACING)); if (head.equals(stance) || head.equals(stance.above())) return null; } // the other half would land on the character
		List<BlockPos> bases = new ArrayList<>(); List<Direction> faces = new ArrayList<>();
		if (!l.getBlockState(t).getShape(l, t).isEmpty()) for (Direction d : Direction.values()) { bases.add(t); faces.add(d); }
		else for (Direction d : Direction.values()) { bases.add(t.relative(d)); faces.add(d.getOpposite()); }
		if (scaffold(stack) && !crouching) for (BlockPos k = t.below(); l.getBlockState(k).is(net.minecraft.world.level.block.Blocks.SCAFFOLDING); k = k.below()) for (Direction d : Direction.Plane.HORIZONTAL) { bases.add(k); faces.add(d); }
		for (int i = 0; i < bases.size(); i++) {
			BlockPos n = bases.get(i);
			BlockState ns = l.getBlockState(n);
			if (ns.isAir()) continue;
			var shape = ns.getShape(l, n);
			if (shape.isEmpty()) continue;
			AABB b = shape.bounds().move(n);
			Direction f = faces.get(i);
			if (!seen(l, n, f, b, eye, held)) continue;
			double[] at = points(ns, f); for (double u : at) for (double v : at) {
				double x = b.minX + (b.maxX - b.minX) * u, y = b.minY + (b.maxY - b.minY) * v, z = b.minZ + (b.maxZ - b.minZ) * (f.getAxis() == Direction.Axis.X ? u : v);
				switch (f) { case UP -> y = b.maxY; case DOWN -> y = b.minY; case EAST -> x = b.maxX; case WEST -> x = b.minX; case SOUTH -> z = b.maxZ; case NORTH -> z = b.minZ; }
				Vec3 to = new Vec3(x, y, z), dir = to.subtract(eye);
				double dist = dir.length();
				if (dist > reach || dist < .3) continue;
				BlockHitResult hit = l.clip(new ClipContext(eye, eye.add(dir.scale((dist + .05) / dist)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, held));
				if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != f || !hit.getBlockPos().equals(n)) continue;
				float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), pitch = (float) Math.toDegrees(-Math.atan2(dir.y, Math.hypot(dir.x, dir.z)));
				if (!Steps.gives(predict(l, p, stack, hit, yaw, pitch, t), want)) continue;
				boolean steady = steady(l, p, stack, t, want, hit, yaw, pitch); if (steadyOnly && !steady) continue;
				double score = dist + (u == .5 && v == .5 ? 0 : .5) + (steady ? 0 : 10) + (Double.isNaN(viewYaw) ? 0 : .012 * Math.hypot(net.minecraft.util.Mth.wrapDegrees(yaw - viewYaw), pitch - viewPitch));
				if (score < bestScore) { bestScore = score; best = new Click(t, want, stance, yaw, pitch, hit, dist); }
			}
		}
		return best;
	}

	/** A crouched click with a full bucket that lands in t: on any block face that looks into it. */
	static Click pourFrom(Level l, Player p, BlockPos t, BlockState want, BlockPos stance, Vec3 eye, double reach) {
		Click best = null; double score = 1e9;
		for (Direction d : Direction.values()) {
			BlockPos n = t.relative(d); Direction f = d.getOpposite(); var shape = l.getBlockState(n).getShape(l, n); if (shape.isEmpty()) continue; AABB b = shape.bounds().move(n);
			for (double u : new double[]{.5, .2, .8}) for (double v : new double[]{.5, .2, .8}) {
				double x = b.minX + (b.maxX - b.minX) * u, y = b.minY + (b.maxY - b.minY) * v, z = b.minZ + (b.maxZ - b.minZ) * (f.getAxis() == Direction.Axis.X ? u : v);
				switch (f) { case UP -> y = b.maxY; case DOWN -> y = b.minY; case EAST -> x = b.maxX; case WEST -> x = b.minX; case SOUTH -> z = b.maxZ; case NORTH -> z = b.minZ; }
				Vec3 dir = new Vec3(x, y, z).subtract(eye); double dist = dir.length(); if (dist > reach || dist < .3) continue;
				boolean ok = true; float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), pitch = (float) Math.toDegrees(-Math.atan2(dir.y, Math.hypot(dir.x, dir.z))); BlockHitResult hit = null;
				for (int i = 0; i < 5 && ok; i++) { // also when the aim is slightly off
					Vec3 look = Vec3.directionFromRotation(pitch + (i == 1 ? 1 : i == 2 ? -1 : 0), yaw + (i == 3 ? 1 : i == 4 ? -1 : 0)); BlockHitResult h = l.clip(new ClipContext(eye, eye.add(look.scale(reach + .2)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
					ok = h.getType() == HitResult.Type.BLOCK && h.getBlockPos().relative(h.getDirection()).equals(t); if (i == 0) hit = h;
				}
				if (!ok) continue; double s = dist + (u == .5 && v == .5 ? 0 : .5); if (s < score) { score = s; best = new Click(t, want, stance, yaw, pitch, hit, dist); }
			}
		}
		return best;
	}

	static boolean standable(Level l, BlockPos c) {
		if (!l.getBlockState(c).getCollisionShape(l, c).isEmpty() || !l.getBlockState(c.above()).getCollisionShape(l, c.above()).isEmpty()) return false;
		BlockState b = l.getBlockState(c.below()); if (b.is(net.minecraft.world.level.block.Blocks.SCAFFOLDING)) return false; // crouching on it goes down through it
		return low(l, c) || b.isFaceSturdy(l, c.below(), Direction.UP) || b.isCollisionShapeFullBlock(l, c.below());
	}
	/** The floor of this cell is a bottom slab or the bowl of a hopper, so the feet are lower. */
	static boolean low(Level l, BlockPos c) { BlockState b = l.getBlockState(c.below()); return b.getBlock() instanceof net.minecraft.world.level.block.HopperBlock || b.getBlock() instanceof net.minecraft.world.level.block.SlabBlock && b.getValue(net.minecraft.world.level.block.SlabBlock.TYPE) == net.minecraft.world.level.block.state.properties.SlabType.BOTTOM; }
	static double floorY(Level l, BlockPos c) { return !low(l, c) ? c.getY() : l.getBlockState(c.below()).getBlock() instanceof net.minecraft.world.level.block.HopperBlock ? c.getY() - .3125 : c.getY() - .5; }
	static Vec3 eye(Level l, BlockPos c, int up) { return new Vec3(c.getX() + .5, floorY(l, c) + up + (crouching ? CROUCH_EYE : 1.62), c.getZ() + .5); }
	/** Good to walk over, not to work from. */
	private static boolean walkable(Level l, BlockPos c) {
		if (seen != null && !seen.test(c.below())) return false;
		BlockState b = l.getBlockState(c.below());
		return standable(l, c) || b.getBlock() instanceof net.minecraft.world.level.block.StairBlock && l.getBlockState(c).getCollisionShape(l, c).isEmpty() && l.getBlockState(c.above()).getCollisionShape(l, c.above()).isEmpty();
	}
	/** Inside the outline of a plant or rail every look hits that block first. */
	private static boolean blind(Level l, Vec3 eye) { BlockPos b = BlockPos.containing(eye); var s = l.getBlockState(b).getShape(l, b); return !s.isEmpty() && s.bounds().move(b).contains(eye); }

	static final class Flood {
		final Map<BlockPos, BlockPos> prev = new HashMap<>(); final Map<BlockPos, Integer> cost = new HashMap<>(); final BlockPos from; BlockPos blocked; int drop = 2;
		Flood(BlockPos from) { this.from = from; }
		boolean contains(BlockPos p) { return prev.containsKey(p); }
		List<BlockPos> path(BlockPos to) { if (!contains(to)) return null; LinkedList<BlockPos> out = new LinkedList<>(); for (BlockPos k = to; !k.equals(from); k = prev.get(k)) out.addFirst(k); return out; }
	}

	/** Everywhere the character can walk, hop up one block or step down two. "blocked" is treated as solid. */
	static Flood flood(Level l, BlockPos from, BlockPos center, int radius, BlockPos blocked, int drop, Runnable breathe) { return flood(l, from, center.getX() - radius, center.getX() + radius, center.getZ() - radius, center.getZ() + radius, blocked, drop, breathe); }
	/** The same, but only over cells that pass "sure": one bad cell on the short way no longer hides a good way beside it. The cell it starts from is not asked. */
	static Flood flood(Level l, BlockPos from, BlockPos center, int radius, BlockPos blocked, int drop, java.util.function.Predicate<BlockPos> sure, Runnable breathe) { return flood(l, from, center.getX() - radius, center.getX() + radius, center.getZ() - radius, center.getZ() + radius, blocked, drop, sure, breathe); }
	static Flood flood(Level l, BlockPos from, int x0, int x1, int z0, int z1, BlockPos blocked, int drop, Runnable breathe) { return flood(l, from, x0, x1, z0, z1, blocked, drop, p -> true, breathe); }
	private static Flood flood(Level l, BlockPos from, int x0, int x1, int z0, int z1, BlockPos blocked, int drop, java.util.function.Predicate<BlockPos> sure, Runnable breathe) {
		Flood f = new Flood(from); f.blocked = blocked; f.drop = drop; ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(from)); f.prev.put(from, from); f.cost.put(from, 0);
		while (!q.isEmpty() && f.prev.size() < 12000) {
			BlockPos c = q.poll(); if ((f.prev.size() & 63) == 0) breathe.run();
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockPos n = c.relative(d); if (n.getX() < x0 || n.getX() > x1 || n.getZ() < z0 || n.getZ() > z1) continue;
				BlockPos go = step(l, c, n, blocked, drop);
				if (go != null && !f.prev.containsKey(go) && sure.test(go)) { f.prev.put(go, c); f.cost.put(go, f.cost.get(c) + 1); q.add(go); }
			}
		}
		return f;
	}
	static BlockPos step(Level l, BlockPos c, BlockPos n, BlockPos blocked, int drop) {
		if (free(l, n, blocked) && free(l, n.above(), blocked)) { for (int k = 0; k <= drop; k++) { BlockPos g = n.below(k); if (!free(l, g, blocked)) break; if (k > 0 && low(l, g)) break; if (!g.below().equals(blocked) && walkable(l, g)) return g; } }
		else if (!low(l, c) && standable(l, n.above()) && free(l, n.above(), blocked) && free(l, n.above(2), blocked) && free(l, c.above(2), blocked) && (l.getBlockState(n).isCollisionShapeFullBlock(l, n) || l.getBlockState(n).getBlock() instanceof net.minecraft.world.level.block.HopperBlock || l.getBlockState(n).getBlock() instanceof net.minecraft.world.level.block.SlabBlock)) return n.above();
		return null;
	}
	/** Is there a way there and back with one more solid block in the world? Looks towards the goal first, so it is quick when there is. */
	static boolean reaches(Level l, BlockPos from, BlockPos to, BlockPos blocked, int x0, int x1, int z0, int z1) {
		Set<BlockPos> seen = new HashSet<>(Set.of(from)); PriorityQueue<BlockPos> q = new PriorityQueue<>(Comparator.comparingInt(p -> p.distManhattan(to))); q.add(from);
		while (!q.isEmpty() && seen.size() < 8000) { BlockPos c = q.poll(); if (c.equals(to)) return true; for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos g = step(l, c, c.relative(d), blocked, 1); if (g != null && g.getX() >= x0 && g.getX() <= x1 && g.getZ() >= z0 && g.getZ() <= z1 && seen.add(g)) q.add(g); } }
		return false;
	}
	/** A second cell to treat as solid, for questions about two blocks at once. */
	static BlockPos also;
	/** Cells that are about to be under water or lava. */
	static Set<BlockPos> flooded = Set.of();
	/** On a long walk over open country: keep out of what burns, pricks or swallows. The build itself is never asked this. */
	static boolean travel;
	/** While gathering and mining: only cells the character has seen count as a way (Sight). null: everything loaded, for building. */
	static java.util.function.Predicate<BlockPos> seen;
	static boolean harms(BlockState s, BlockState floor) { Block b = s.getBlock(), f = floor.getBlock(); return b instanceof BaseFireBlock || b instanceof SweetBerryBushBlock || b instanceof PowderSnowBlock || b instanceof WebBlock || b instanceof WitherRoseBlock || f instanceof MagmaBlock || f instanceof CampfireBlock || f instanceof PowderSnowBlock; }
	private static boolean free(Level l, BlockPos p, BlockPos blocked) { return (seen == null || seen.test(p)) && !flooded.contains(p) && !(travel && l.hasChunkAt(p) && harms(l.getBlockState(p), l.getBlockState(p.below()))) && !p.equals(blocked) && !p.equals(also) && l.hasChunkAt(p) && l.getBlockState(p).getFluidState().isEmpty() && l.getBlockState(p).getCollisionShape(l, p).isEmpty(); }

	/** Stance must be reachable now, and must still have a way home after the block is placed. */
	static Click plan(Level l, Player p, ItemStack stack, BlockPos t, BlockState want, Flood now, Flood safe, Set<BlockPos> planned, Set<BlockPos> bad, Runnable breathe) { return plan(l, p, stack, t, want, now, safe, planned, bad, breathe, 0, List::getFirst); }
	/** The same, with a choice among the first few good clicks whose spots are at most "bound" percent further away than the nearest. */
	static Click plan(Level l, Player p, ItemStack stack, BlockPos t, BlockState want, Flood now, Flood safe, Set<BlockPos> planned, Set<BlockPos> bad, Runnable breathe, int bound, java.util.function.Function<List<Click>, Click> choose) {
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos c : now.prev.keySet()) if (Math.abs(c.getX() - t.getX()) <= 4 && Math.abs(c.getZ() - t.getZ()) <= 4 && Math.abs(c.getY() - t.getY()) <= 5 && !c.equals(t) && !c.above().equals(t) && !bad.contains(c) && safe.contains(c)) cells.add(c);
		cells.removeIf(c -> !standable(l, c) || blind(l, eye(l, c, 0)));
		cells.sort(Comparator.comparingInt(c -> now.cost.get(c) + (planned.contains(c) ? 6 : 0)));
		for (boolean steady : new boolean[]{true, false}) {
			List<Click> good = new ArrayList<>(); double most = 0;
			for (BlockPos c : cells) { int cost = now.cost.get(c) + (planned.contains(c) ? 6 : 0); if (!good.isEmpty() && (bound == 0 || cost > most || good.size() >= 4)) break; breathe.run(); Click k = aimFrom(l, p, stack, t, want, c, eye(l, c, 0), PLAN_REACH, steady); if (k != null) { if (good.isEmpty()) most = cost * (1 + bound / 100.0); good.add(k); } }
			if (!good.isEmpty()) return choose.apply(good);
		}
		return null;
	}

	/** A click from the top of a temporary pillar: stand at click.stance(), go up "up" blocks. */
	record High(Click click, int up) {}
	static High high(Level l, BlockPos t, Flood now, Flood safe, Set<BlockPos> bad, int max, Runnable breathe, java.util.function.BiFunction<BlockPos, Vec3, Click> aim) {
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos c : now.prev.keySet()) if (Math.abs(c.getX() - t.getX()) <= 4 && Math.abs(c.getZ() - t.getZ()) <= 4 && c.getY() <= t.getY() && !bad.contains(c) && safe.contains(c)) cells.add(c);
		cells.sort(Comparator.comparingInt(now.cost::get));
		cells.removeIf(c -> low(l, c) || !standable(l, c));
		for (int up = 1; up <= max; up++) for (BlockPos c : cells) {
			if (t.getX() == c.getX() && t.getZ() == c.getZ() && t.getY() <= c.getY() + up + 1) continue;
			if (Math.abs(c.getY() + up - t.getY()) > 4 || !column(l, c, up)) continue;
			breathe.run(); Click k = aim.apply(c, new Vec3(c.getX() + .5, c.getY() + up + CROUCH_EYE, c.getZ() + .5)); if (k != null) return new High(k, up);
		}
		return null;
	}
	private static boolean column(Level l, BlockPos c, int up) { for (int j = 0; j <= up + 1; j++) if (!l.getBlockState(c.above(j)).isAir()) return false; return true; }

	/** Temporary blocks, lowest first, the last one next to t so that the wanted placement becomes possible. */
	static List<BlockPos> scaffoldFor(Level l, Player p, ItemStack stack, BlockPos t, BlockState want, Flood now, Flood safe, Set<BlockPos> planned, Set<BlockPos> bad, Runnable breathe) {
		List<BlockPos> best = null;
		for (Direction d : new Direction[]{Direction.DOWN, Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH, Direction.UP}) {
			BlockPos n = t.relative(d); Direction f = d.getOpposite();
			if (planned.contains(n) || bad.contains(n) || !l.getBlockState(n).isAir()) continue;
			// shortest chain of free cells from something solid to n: usually a column, round a corner when needed
			LinkedList<BlockPos> col = new LinkedList<>(); boolean held = false; Map<BlockPos, BlockPos> from = new HashMap<>(Map.of(n, n)); Map<BlockPos, Integer> len = new HashMap<>(Map.of(n, 1)); ArrayDeque<BlockPos> todo = new ArrayDeque<>(List.of(n));
			while (!todo.isEmpty() && !held) {
				BlockPos b = todo.poll();
				for (Direction q : Direction.values()) if (!b.relative(q).equals(t) && !l.getBlockState(b.relative(q)).getShape(l, b.relative(q)).isEmpty() && l.getFluidState(b.relative(q)).isEmpty()) held = true;
				if (held) { for (BlockPos k = b; ; k = from.get(k)) { col.add(k); if (k.equals(n)) break; } break; }
				if (len.get(b) < 8) for (Direction q : new Direction[]{Direction.DOWN, Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH, Direction.UP}) { BlockPos k = b.relative(q); if (!from.containsKey(k) && !planned.contains(k) && !k.equals(t) && l.getBlockState(k).isAir()) { from.put(k, b); len.put(k, len.get(b) + 1); todo.add(k); } }
			}
			if (!held || best != null && best.size() <= col.size()) continue;
			Vec3 middle = Vec3.atCenterOf(n).add(f.getStepX() * .5, f.getStepY() * .5, f.getStepZ() * .5); boolean ok = false;
			for (BlockPos c : now.prev.keySet()) {
				if (ok) break;
				if (!safe.contains(c) || low(l, c) || !standable(l, c) || Math.abs(c.getX() - t.getX()) > 4 || Math.abs(c.getZ() - t.getZ()) > 4) continue;
				breathe.run();
				for (int up = 0; up <= 6 && !ok; up++) {
					BlockPos s = c.above(up); if (up > 0 && !column(l, c, up)) break;
					if (s.equals(t) || s.equals(n) || s.above().equals(t) || s.above().equals(n)) continue;
					for (int g = 0; g < 9 && !ok; g++) {
					double gu = (g % 3 == 2 ? -1 : g % 3) * .3, gv = (g / 3 == 2 ? -1 : g / 3) * .3;
					Vec3 to = f.getAxis() == Direction.Axis.X ? middle.add(0, gu, gv) : f.getAxis() == Direction.Axis.Y ? middle.add(gu, 0, gv) : middle.add(gv, gu, 0), eye = new Vec3(s.getX() + .5, s.getY() + CROUCH_EYE, s.getZ() + .5), dir = to.subtract(eye);
					if (dir.length() > PLAN_REACH || dir.x * f.getStepX() + dir.y * f.getStepY() + dir.z * f.getStepZ() > -.2) continue;
					if (l.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) continue;
					float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), pitch = (float) Math.toDegrees(-Math.atan2(dir.y, Math.hypot(dir.x, dir.z)));
					ok = Steps.gives(predict(l, p, stack, new BlockHitResult(to, f, n, false), yaw, pitch), want);
					}
				}
			}
			if (ok) best = List.copyOf(col);
		}
		return best;
	}

	/** Clear line to the middle of the real shape: a repeater is only two pixels high. */
	static Click line(Level l, Player p, BlockPos b, BlockPos c, Vec3 eye) {
		var shape = l.getBlockState(b).getShape(l, b); if (shape.isEmpty()) return null;
		var box = shape.bounds().move(b); Vec3 to = box.getCenter(), dir = to.subtract(eye); if (dir.length() > PLAN_REACH) return null;
		BlockHitResult hit = l.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
		if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(b)) { // the middle is hidden: a low block (repeater, rail, carpet) still shows the near part of its top
			if (box.getYsize() > .5) return side(l, p, b, c, eye, box); hit = null;
			for (double fx : new double[]{.2, .8}) for (double fz : new double[]{.2, .8}) { if (hit != null) break; Vec3 v = new Vec3(box.minX + box.getXsize() * fx, box.maxY - .01, box.minZ + box.getZsize() * fz); if (v.subtract(eye).length() > PLAN_REACH || eye.y <= box.maxY) continue;
				BlockHitResult h = l.clip(new ClipContext(eye, v, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p)); if (h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(b)) { hit = h; to = v; dir = v.subtract(eye); } }
			if (hit == null) return null;
		}
		return new Click(b, l.getBlockState(b), c, (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), (float) Math.toDegrees(-Math.atan2(dir.y, Math.hypot(dir.x, dir.z))), hit, dir.length());
	}

	/** The middle of the block is hidden, but part of a side that faces the eye may be in clear view: seen past an edge, under another block, through a gap. */
	private static Click side(Level l, Player p, BlockPos b, BlockPos c, Vec3 eye, net.minecraft.world.phys.AABB box) {
		for (net.minecraft.core.Direction f : net.minecraft.core.Direction.values()) {
			double plane = switch (f) { case UP -> box.maxY; case DOWN -> box.minY; case EAST -> box.maxX; case WEST -> box.minX; case SOUTH -> box.maxZ; case NORTH -> box.minZ; };
			double in = f.getStepX() != 0 ? eye.x : f.getStepY() != 0 ? eye.y : eye.z; if ((in - plane) * (f.getStepX() + f.getStepY() + f.getStepZ()) < .03) continue; // turned away
			BlockPos n = b.relative(f); if (l.getBlockState(n).isSolidRender()) continue; // covered
			for (double[] at : SIDE) {
				double x = f.getStepX() != 0 ? plane : box.minX + box.getXsize() * at[0], y = f.getStepY() != 0 ? plane : box.minY + box.getYsize() * at[1], z = f.getStepZ() != 0 ? plane : box.minZ + box.getZsize() * (f.getStepX() != 0 ? at[0] : at[1]);
				Vec3 to = new Vec3(x, y, z), dir = to.subtract(eye); double far = dir.length(); if (far > PLAN_REACH || far < .05) continue;
				BlockHitResult h = l.clip(new ClipContext(eye, eye.add(dir.scale((far + .05) / far)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
				if (h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(b)) return new Click(b, l.getBlockState(b), c, (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), (float) Math.toDegrees(-Math.atan2(dir.y, Math.hypot(dir.x, dir.z))), h, far);
			}
		}
		return null;
	}
	/** Points on a side: its middle, then nearer to the corners. */
	private static final double[][] SIDE = {{.5, .5}, {.5, .2}, {.5, .8}, {.2, .5}, {.8, .5}};

	/** Any clear line to an existing block, used only to mine our own temporary blocks. */
	static Click reach(Level l, Player p, BlockPos b, Flood now, Set<BlockPos> bad) {
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos c : now.prev.keySet()) if (c.distSqr(b) <= 30 && !c.below().equals(b) && !bad.contains(c) && standable(l, c) && !blind(l, eye(l, c, 0))) cells.add(c);
		cells.sort(Comparator.comparingInt(now.cost::get));
		for (BlockPos c : cells) {
			Click k = line(l, p, b, c, eye(l, c, 0)); if (k != null) return k;
		}
		return null;
	}
}
