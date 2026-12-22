package blueprint.mod;

import it.unimi.dsi.fastutil.longs.*;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * What the character has really seen: one remembered block per cell, filled by rays from the eye through the picture on the screen.
 * A block is known when a ray reaches one of its faces, the face is lit, and the block is large enough on the screen to be recognised. Everything else stays unknown,
 * also when the game has it loaded: where to dig, where to walk and what to look for is decided from here only.
 */
final class Sight {
	/** Rays per tick, spread evenly over the picture. The pattern never repeats, so that small things are found within a few ticks. */
	static final int RAYS = 600;
	/** A block smaller than this on the screen, in pixels, is not recognised. */
	static final double PIXELS = 8;
	/** Light a face needs: at 0 the picture is black. */
	static final int LIGHT = 1;
	private static Sight now;
	/** One memory per visit of a world. */
	static Sight of(Minecraft mc) { if (now == null || now.level != mc.level) now = new Sight(mc.level); return now; }
	static void forget() { now = null; }

	final ClientLevel level; final Long2ObjectOpenHashMap<BlockState> cells = new Long2ObjectOpenHashMap<>();
	/**
	 * The world index: per kind of block, per 16x16x16 section of the world (as the game stores it), the cells of that kind that were seen.
	 * A question about one kind near one place looks up a few sections, and a question about one kind looks only at cells of that kind, instead of going through every cell ever seen.
	 */
	private final Map<Block, Long2ObjectOpenHashMap<LongOpenHashSet>> kinds = new HashMap<>();
	/** Per kind: how many cells of it are known [0], and a stamp [1] that goes up whenever one of that kind is added or goes away. */
	private final Map<Block, int[]> tally = new HashMap<>();
	/** Per section: a stamp that goes up whenever a cell in it changes. A plan made from some sections still holds while their stamps stay the same. */
	private final Long2IntOpenHashMap stamps = new Long2IntOpenHashMap();
	private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(), from = new BlockPos.MutableBlockPos();
	private long drawn; int changes; long rays, cost;
	/** For tests and the panel: every block of these kinds that was ever seen. */
	final Map<BlockPos, BlockState> ores = new LinkedHashMap<>();
	private Sight(ClientLevel level) { this.level = level; }

	// ---- what is known ----
	BlockState get(BlockPos p) { return cells.get(p.asLong()); }
	boolean knows(BlockPos p) { return cells.containsKey(p.asLong()); }
	/** Seen, and nothing in the way of the body. */
	boolean open(BlockPos p) { BlockState s = get(p); return s != null && s.getFluidState().isEmpty() && s.getCollisionShape(level, p).isEmpty(); }
	boolean solid(BlockPos p) { BlockState s = get(p); return s != null && !s.getCollisionShape(level, p).isEmpty(); }
	boolean lava(BlockPos p) { BlockState s = get(p); return s != null && s.getFluidState().is(FluidTags.LAVA); }
	boolean wet(BlockPos p) { BlockState s = get(p); return s != null && !s.getFluidState().isEmpty(); }
	/** Sand or gravel with nothing under it, or with something under it that was never seen: one block broken beside it and it is gone. sure: only when the hole is known. */
	boolean loose(BlockPos p, boolean sure) { if (!falls(p)) return false; BlockPos q = p; for (int n = 0; n < 12 && falls(q); n++) q = q.below(); return get(q) == null ? !sure : !solid(q); }
	boolean falls(BlockPos p) { BlockState s = get(p); return s != null && s.getBlock() instanceof FallingBlock; }
	/** All seen blocks this is true for. */
	List<BlockPos> all(Predicate<BlockState> is) { return all(b -> true, is); }
	/** All seen blocks of these kinds this is true for: only the cells of those kinds are gone through. */
	List<BlockPos> all(Predicate<Block> kind, Predicate<BlockState> is) {
		List<BlockPos> l = new ArrayList<>(); for (var e : kinds.entrySet()) { if (count(e.getKey()) == 0 || !kind.test(e.getKey())) continue; for (LongOpenHashSet in : e.getValue().values()) for (LongIterator i = in.iterator(); i.hasNext(); ) { long k = i.nextLong(); if (is.test(cells.get(k))) l.add(BlockPos.of(k)); } } return l;
	}
	boolean any(Predicate<Block> is) { for (var e : tally.entrySet()) if (e.getValue()[0] > 0 && is.test(e.getKey())) return true; return false; }
	/** Seen blocks of these kinds in the box this far round c (rx sideways, ry up and down): only the sections that box touches are looked at. */
	List<BlockPos> near(BlockPos c, int rx, int ry, Predicate<Block> kind) {
		List<BlockPos> l = new ArrayList<>(); int x0 = c.getX() - rx, x1 = c.getX() + rx, y0 = c.getY() - ry, y1 = c.getY() + ry, z0 = c.getZ() - rx, z1 = c.getZ() + rx;
		for (var e : kinds.entrySet()) {
			if (count(e.getKey()) == 0 || !kind.test(e.getKey())) continue; var m = e.getValue();
			for (int sx = x0 >> 4; sx <= x1 >> 4; sx++) for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) for (int sz = z0 >> 4; sz <= z1 >> 4; sz++) {
				LongOpenHashSet in = m.get(SectionPos.asLong(new BlockPos(sx << 4, sy << 4, sz << 4))); if (in == null) continue;
				for (LongIterator i = in.iterator(); i.hasNext(); ) { BlockPos p = BlockPos.of(i.nextLong()); if (p.getX() >= x0 && p.getX() <= x1 && p.getY() >= y0 && p.getY() <= y1 && p.getZ() >= z0 && p.getZ() <= z1) l.add(p); }
			}
		}
		return l;
	}
	List<BlockPos> near(BlockPos c, int r, Predicate<Block> kind) { return near(c, r, r, kind); }
	/** Told about one kind of block in one section: some of the places (never none) and how many are known there. */
	interface InSection { void at(Block b, List<BlockPos> some, int n); }
	/** Every section in which blocks of these kinds were seen. some: how many places are named at most. */
	void sections(Predicate<Block> kind, int some, InSection to) {
		for (var e : kinds.entrySet()) {
			if (count(e.getKey()) == 0 || !kind.test(e.getKey())) continue;
			for (LongOpenHashSet in : e.getValue().values()) {
				List<BlockPos> l = new ArrayList<>(); for (LongIterator i = in.iterator(); l.size() < some && i.hasNext(); ) l.add(BlockPos.of(i.nextLong()));
				if (!l.isEmpty()) to.at(e.getKey(), l, in.size());
			}
		}
	}
	/** How many cells of this kind are known. */
	int count(Block b) { int[] t = tally.get(b); return t == null ? 0 : t[0]; }
	/** Changes whenever a block of these kinds is seen or goes away: what was worked out from them still holds while it stays the same. */
	int stamp(Predicate<Block> kind) { int n = 0; for (var e : tally.entrySet()) if (kind.test(e.getKey())) n += e.getValue()[1]; return n; }
	/** Changes whenever anything in the section of this cell changes. */
	int stamp(BlockPos p) { return stamps.get(SectionPos.asLong(p)); }
	/** Per chunk, over its whole height: how many of its cells were seen. */
	private final Long2IntOpenHashMap columns = new Long2IntOpenHashMap();
	private static long column(int cx, int cz) { return (long) cx << 32 | cz & 0xffffffffL; }
	/** More than a corner of this chunk was seen. */
	boolean column0(int cx, int cz) { return columns.get(column(cx, cz)) >= 12; }
	/** How much of what lies in this direction was seen before, 0 to 1: nobody turns round for a view he knows. */
	double viewed(BlockPos at, double yaw) {
		int n = 0, all = 0; for (int r = 20; r <= 52; r += 16) for (int a = -36; a <= 36; a += 24) { double w = Math.toRadians(yaw + a); all++; if (column0((int) Math.floor(at.getX() - Math.sin(w) * r) >> 4, (int) Math.floor(at.getZ() + Math.cos(w) * r) >> 4)) n++; }
		return (double) n / all;
	}
	/** So many chunks within four of this one were never looked at. */
	int unseen(int cx, int cz, java.util.function.BiPredicate<Integer, Integer> known) { int n = 0; for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) if (x * x + z * z <= 18 && !column0(cx + x, cz + z) && !known.test(cx + x, cz + z)) n++; return n; }

	/** The character knows this cell because it dug it, filled it or stands in it. */
	void touch(BlockPos p) { if (level.hasChunkAt(p)) put(p.asLong(), level.getBlockState(p)); }
	private void put(long k, BlockState s) {
		BlockState was = cells.put(k, s); if (was == s) return; changes++; BlockPos p = BlockPos.of(k); if (was == null) columns.addTo(column(p.getX() >> 4, p.getZ() >> 4), 1); long sec = SectionPos.asLong(p); stamps.addTo(sec, 1);
		if (was != null && was.getBlock() == s.getBlock()) return;
		if (was != null && !was.isAir()) { var m = kinds.get(was.getBlock()); LongOpenHashSet in = m == null ? null : m.get(sec); if (in != null && in.remove(k)) { int[] t = tally.get(was.getBlock()); t[0]--; t[1]++; if (in.isEmpty()) m.remove(sec); } ores.remove(p); }
		if (!s.isAir()) { var m = kinds.computeIfAbsent(s.getBlock(), b -> new Long2ObjectOpenHashMap<>()); LongOpenHashSet in = m.get(sec); if (in == null) { in = new LongOpenHashSet(); m.put(sec, in); } if (in.add(k)) { int[] t = tally.computeIfAbsent(s.getBlock(), b -> new int[2]); t[0]++; t[1]++; } if (Ore.of(s) != null) ores.put(p, s); }
	}

	// ---- looking ----
	/** Once per tick: what is on the screen now. */
	void look(Minecraft mc) {
		var p = mc.player; if (p == null || mc.level != level || mc.gui.screen() != null) return; long began = System.nanoTime();
		BlockPos feet = BlockPos.containing(p.getX(), p.getY() + .01, p.getZ()); touch(feet); touch(feet.above()); if (p.onGround()) touch(BlockPos.containing(p.getX(), p.getY() - .01, p.getZ()));
		double far = far(mc), tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2), wide = tan * mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
		Vec3 eye = p.getEyePosition(), f = Vec3.directionFromRotation(p.getXRot(), p.getYRot()), r = Vec3.directionFromRotation(0, p.getYRot() + 90), u = r.cross(f);
		double big = p.isEyeInFluid(FluidTags.WATER) || far <= 4 ? far : Math.min(mc.options.getEffectiveRenderDistance() * 16, far * 4); // a tree is five blocks wide and more: it shows from further off than one block
		for (int i = 0; i < RAYS; i++) { // the same steps of two irrational numbers cover the picture evenly, whatever the count
			drawn++; double a = drawn * .7548776662466927 % 1 * 2 - 1, b = drawn * .5698402909980532 % 1 * 2 - 1;
			ray(eye, f.x + r.x * a * wide + u.x * b * tan, f.y + r.y * a * wide + u.y * b * tan, f.z + r.z * a * wide + u.z * b * tan, far, big);
		}
		rays += RAYS; cost += System.nanoTime() - began;
	}
	/** A closer look into a cell that is in view anyway: just dug open, or aimed at. */
	void into(Minecraft mc, BlockPos c) {
		var p = mc.player; Vec3 eye = p.getEyePosition(); double far = far(mc);
		for (int i = 0; i < 5; i++) for (int j = 0; j < 5; j++) for (int k = 0; k < 5; k++) { Vec3 d = new Vec3(c.getX() + .04 + i * .23, c.getY() + .04 + j * .23, c.getZ() + .04 + k * .23).subtract(eye); if (onScreen(mc, d)) ray(eye, d.x, d.y, d.z, far); }
	}
	/** Is this direction inside the picture? */
	static boolean onScreen(Minecraft mc, Vec3 d) {
		var p = mc.player; Vec3 f = Vec3.directionFromRotation(p.getXRot(), p.getYRot()), r = Vec3.directionFromRotation(0, p.getYRot() + 90), u = r.cross(f); double z = d.dot(f); if (z <= 0) return false;
		double tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2), wide = tan * mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight()); return Math.abs(d.dot(u)) <= z * tan && Math.abs(d.dot(r)) <= z * wide;
	}
	/** How far blocks are recognised now: as far as they are drawn and large enough on the screen. */
	static double far(Minecraft mc) {
		var p = mc.player; if (p.hasEffect(MobEffects.BLINDNESS) || p.hasEffect(MobEffects.DARKNESS)) return 4; if (p.isEyeInFluid(FluidTags.LAVA)) return 1; if (p.isEyeInFluid(FluidTags.WATER)) return 16;
		return Math.min(mc.options.getEffectiveRenderDistance() * 16, mc.getWindow().getHeight() / (2 * Math.tan(Math.toRadians(mc.options.fov().get()) / 2)) / PIXELS);
	}
	/** Light in this cell: what makes the faces around it visible. */
	private boolean lit(BlockPos c) { return level.getBrightness(LightLayer.BLOCK, c) >= LIGHT || level.getBrightness(LightLayer.SKY, c) - (level.isDarkOutside() ? 11 : 0) >= LIGHT || night || eye != null && Vec3.atCenterOf(c).distanceToSqr(eye) <= 20.25; }
	/** In the dark a player still makes out the faces right in front: as far as the arm reaches, 4.5 blocks round the eyes: there the game also draws a frame round the block that is aimed at. Without this the miner would need torches. */ private boolean night; private Vec3 eye;
	/** Follows one line of sight from cell to cell until something hides what is behind it. */
	private void ray(Vec3 o, double dx, double dy, double dz, double far) { ray(o, dx, dy, dz, far, far); }
	private void ray(Vec3 o, double dx, double dy, double dz, double far, double big) {
		double n = Math.sqrt(dx * dx + dy * dy + dz * dz); if (n < 1e-9) return; dx /= n; dy /= n; dz /= n; night = Minecraft.getInstance().player.hasEffect(MobEffects.NIGHT_VISION); eye = o;
		int x = (int) Math.floor(o.x), y = (int) Math.floor(o.y), z = (int) Math.floor(o.z), sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1, water = 0;
		double tx = dx == 0 ? 1e9 : ((sx > 0 ? x + 1 : x) - o.x) / dx, ty = dy == 0 ? 1e9 : ((sy > 0 ? y + 1 : y) - o.y) / dy, tz = dz == 0 ? 1e9 : ((sz > 0 ? z + 1 : z) - o.z) / dz, ax = dx == 0 ? 1e9 : Math.abs(1 / dx), ay = dy == 0 ? 1e9 : Math.abs(1 / dy), az = dz == 0 ? 1e9 : Math.abs(1 / dz);
		from.set(x, y, z); boolean light = lit(from);
		for (double t = 0; t <= big; ) {
			if (t > far) { // only whether a tree stands there
				if (dy > 0 && y > o.y + 40) return; at.set(x, y, z); if (level.isOutsideBuildHeight(y) || !level.hasChunkAt(at)) return; BlockState s = level.getBlockState(at);
				if (!s.isAir()) { if (light && (s.getBlock() instanceof LeavesBlock || s.is(net.minecraft.tags.BlockTags.LOGS))) { put(at.asLong(), s); return; } if (s.isSolidRender()) return; } else light = lit(at);
				if (tx < ty && tx < tz) { x += sx; t = tx; tx += ax; } else if (ty < tz) { y += sy; t = ty; ty += ay; } else { z += sz; t = tz; tz += az; } continue;
			}
			at.set(x, y, z); if (level.isOutsideBuildHeight(y) || !level.hasChunkAt(at)) return; long k = at.asLong(); BlockState s = level.getBlockState(at);
			if (s.isAir()) { light = lit(at); if (light) put(k, s); }
			else {
				boolean shines = s.getLightEmission() > 0, seen = light || shines;
				if (s.isSolidRender()) { if (seen) put(k, s); return; }
				if (s.getBlock() instanceof LiquidBlock) { if (s.getFluidState().is(FluidTags.LAVA)) { put(k, s); return; } if (seen) put(k, s); if (++water > 12) return; light = lit(at); }
				else { // a torch, a slab, a plant: seen when the line goes through its cell lit, and hides what is behind it when the line meets it
					if (seen || lit(at)) put(k, s); var shape = s.getShape(level, at); if (s.getBlock() instanceof LeavesBlock) return;
					if (!shape.isEmpty() && s.canOcclude()) { Vec3 a = new Vec3(o.x + dx * t, o.y + dy * t, o.z + dz * t); if (shape.clip(a, a.add(dx * 1.8, dy * 1.8, dz * 1.8), at.immutable()) != null) return; }
					light = lit(at);
				}
			}
			if (tx < ty && tx < tz) { x += sx; t = tx; tx += ax; } else if (ty < tz) { y += sy; t = ty; ty += ay; } else { z += sz; t = tz; tz += az; }
		}
	}
}
