package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Block light and sky light (mechanic {@code light}), stored as raw levels: the sky darkening for time of day is
 * applied when read ({@link MobWorld#rawBrightness}).
 *
 * <p>Light is computed for the box around all placed blocks, padded by 15 so light can go round structures; outside
 * it sky light is 15 (empty world) and block light 0. Rules: an emitter's cell has its emission; light drops by
 * max(1, opacity) per step (opacity 15 opaque cubes, 1 for water/leaves/ice/slime/honey/cobweb, 0 otherwise); sky
 * light 15 goes straight down through cells with opacity 0 without dropping; single slabs and stairs block light
 * through their full horizontal face. The engine re-checks the world every {@link #recheckInterval} ticks (a
 * fingerprint of all blocks) and recomputes everything when it changed. Also keeps the WORLD_SURFACE heightmap
 * (highest non-air block + 1) used for pack-spawn heights.
 */
public final class LightEngine {
	private final TickWorld w;
	private final MobWorld mw;
	public int recheckInterval = 20;
	public static int PAD = 15;
	public static long MAX_VOLUME = 24_000_000L;

	private int ox, oy, oz, sx, sy, sz;
	private byte[] sky, block;
	private boolean computed, coarse;
	private long fingerprint = Long.MIN_VALUE, lastCheck = Long.MIN_VALUE;
	private final HashMap<Long, Integer> top = new HashMap<>();
	private final HashSet<Long> blockChunks = new HashSet<>();
	private final HashMap<Long, Integer> opaqueTop = new HashMap<>();
	public int recomputes;

	LightEngine(TickWorld w, MobWorld mw) { this.w = w; this.mw = mw; }

	/** Forces a recompute on the next read (after the test changed blocks within the same tick). */
	public void invalidate() { lastCheck = Long.MIN_VALUE; fingerprint = Long.MIN_VALUE; }

	public int sky(Pos p) { return sky(p.x(), p.y(), p.z()); }
	public int block(Pos p) { return block(p.x(), p.y(), p.z()); }

	public int sky(int x, int y, int z) {
		if (!mw.dimension.hasSkyLight) return 0;
		refresh();
		if (coarse) { Integer t = opaqueTop.get(col(x, z)); return t == null || y > t ? 15 : 0; }
		int i = idx(x, y, z);
		return i < 0 ? 15 : sky[i];
	}

	public int block(int x, int y, int z) {
		refresh();
		if (coarse) return MobBlocks.emission(w.get(new Pos(x, y, z)));
		int i = idx(x, y, z);
		return i < 0 ? 0 : block[i];
	}

	/** WORLD_SURFACE heightmap: highest non-air block in the column + 1 (minY if none). */
	public int surface(int x, int z) { refresh(); Integer t = top.get(col(x, z)); return t == null ? mw.minY : t + 1; }

	/** Whether the chunk or one of its 8 neighbours holds any block (pack spawns cannot reach further). */
	public boolean chunkNearBlocks(int cx, int cz) {
		refresh();
		for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (blockChunks.contains(col(cx + dx, cz + dz))) return true;
		return false;
	}

	/** Chunks that hold blocks, each as x in the upper and z in the lower half. */
	List<Long> chunks() { refresh(); List<Long> l = new ArrayList<>(blockChunks); Collections.sort(l); return l; }

	static long col(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

	private int idx(int x, int y, int z) {
		int a = x - ox, b = y - oy, c = z - oz;
		if (a < 0 || b < 0 || c < 0 || a >= sx || b >= sy || c >= sz) return -1;
		return (b * sz + c) * sx + a;
	}

	void refresh() {
		long now = w.gameTime();
		if (computed && now - lastCheck < recheckInterval && now >= lastCheck) return;
		lastCheck = now;
		long fp = 0x9E3779B97F4A7C15L;
		for (var e : w.blocks().entrySet()) { // only what light notices; a flowing current or a growing plant changes nothing
			BlockState s = e.getValue(); int k = MobBlocks.opacity(w, s) * 64 + MobBlocks.emission(s) * 4 + (MobBlocks.passesVertically(s, true) ? 2 : 0) + (MobBlocks.passesVertically(s, false) ? 1 : 0);
			if (k != 3) fp += (e.getKey().hashCode() * 0x5DEECE66DL) * (k + 7L);
			else fp += (Math.floorDiv(e.getKey().x(), 16) * 31L + Math.floorDiv(e.getKey().z(), 16)) & 1;
		}
		if (computed && fp == fingerprint) return;
		fingerprint = fp;
		recompute();
	}

	private void recompute() {
		recomputes++;
		computed = true;
		top.clear(); blockChunks.clear(); opaqueTop.clear();
		Map<Pos, BlockState> bl = w.blocks();
		if (bl.isEmpty()) { sx = sy = sz = 0; sky = block = new byte[0]; coarse = false; return; }
		int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
		for (var e : bl.entrySet()) {
			Pos p = e.getKey();
			x0 = Math.min(x0, p.x()); y0 = Math.min(y0, p.y()); z0 = Math.min(z0, p.z());
			x1 = Math.max(x1, p.x()); y1 = Math.max(y1, p.y()); z1 = Math.max(z1, p.z());
			long c = col(p.x(), p.z());
			top.merge(c, p.y(), Math::max);
			blockChunks.add(col(Math.floorDiv(p.x(), 16), Math.floorDiv(p.z(), 16)));
			if (MobBlocks.opacity(w, e.getValue()) >= 15) opaqueTop.merge(c, p.y(), Math::max);
		}
		ox = x0 - PAD; oy = y0 - PAD; oz = z0 - PAD;
		sx = x1 - x0 + 1 + 2 * PAD; sy = y1 - y0 + 1 + 2 * PAD; sz = z1 - z0 + 1 + 2 * PAD;
		long vol = (long) sx * sy * sz;
		coarse = vol > MAX_VOLUME;
		if (coarse) { sky = block = new byte[0]; return; }
		int n = (int) vol;
		byte[] op = new byte[n];
		byte[] vert = new byte[n]; // bit 1: light cannot leave/enter through the top face; bit 2: through the bottom face
		sky = new byte[n];
		block = new byte[n];
		IntQueue[] q = new IntQueue[16];
		for (int i = 0; i < 16; i++) q[i] = new IntQueue();
		for (var e : bl.entrySet()) {
			Pos p = e.getKey(); BlockState s = e.getValue();
			int i = idx(p.x(), p.y(), p.z());
			op[i] = (byte) MobBlocks.opacity(w, s);
			int v = 0;
			if (!MobBlocks.passesVertically(s, true)) v |= 1;
			if (!MobBlocks.passesVertically(s, false)) v |= 2;
			vert[i] = (byte) v;
			int em = MobBlocks.emission(s);
			if (em > 0) { block[i] = (byte) em; q[em].add(i); }
		}
		spread(block, op, vert, q);
		if (mw.dimension.hasSkyLight) {
			for (int c = 0; c < sz; c++) for (int a = 0; a < sx; a++) {
				for (int b = sy - 1; b >= 0; b--) {
					int i = (b * sz + c) * sx + a;
					if (op[i] != 0 || (vert[i] & 1) != 0) break;
					sky[i] = 15;
					q[15].add(i);
					if ((vert[i] & 2) != 0) break;
				}
			}
			spread(sky, op, vert, q);
		}
	}

	private void spread(byte[] lv, byte[] op, byte[] vert, IntQueue[] q) {
		int plane = sx * sz;
		for (int L = 15; L >= 2; L--) {
			IntQueue qu = q[L];
			for (int k = 0; k < qu.size; k++) {
				int i = qu.a[k];
				if (lv[i] != L) continue;
				int a = i % sx, c = (i / sx) % sz, b = i / plane;
				if (a > 0) push(lv, op, q, i - 1, L);
				if (a < sx - 1) push(lv, op, q, i + 1, L);
				if (c > 0) push(lv, op, q, i - sx, L);
				if (c < sz - 1) push(lv, op, q, i + sx, L);
				if (b < sy - 1 && (vert[i] & 1) == 0 && (vert[i + plane] & 2) == 0) push(lv, op, q, i + plane, L);
				if (b > 0 && (vert[i] & 2) == 0 && (vert[i - plane] & 1) == 0) push(lv, op, q, i - plane, L);
			}
			qu.size = 0;
		}
		q[1].size = 0; q[0].size = 0;
	}

	private static void push(byte[] lv, byte[] op, IntQueue[] q, int j, int L) {
		int nl = L - Math.max(1, op[j]);
		if (nl > lv[j]) { lv[j] = (byte) nl; q[nl].add(j); }
	}

	private static final class IntQueue {
		int[] a = new int[256]; int size;
		void add(int v) { if (size == a.length) a = Arrays.copyOf(a, a.length * 2); a[size++] = v; }
	}
}
