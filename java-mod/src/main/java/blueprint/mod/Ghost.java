package blueprint.mod;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.rendering.v1.level.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.block.*;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.*;
import org.joml.*;

/**
 * Missing blocks as see-through real models with a light outline, mistakes as coloured boxes with a pattern.
 * The blueprint is cut into 16x16x16 parts. A part is compared with the world a little every tick; only a part that changed gets a new mesh,
 * which a background thread makes and which then stays on the graphics card. Drawing costs one call per visible part.
 */
public final class Ghost {
	/** Colour and pattern per kind of mistake; the menu's legend uses the same. Chosen to differ in brightness too, not only in hue. */
	public static final int MISSING = 0x8FDCFF, WRONG = 0xE03A1E, TURNED = 0xFFC91F, EXTRA = 0xB44CFF;
	static final int FULL_LIGHT = 0xF000F0, NEAR_LINES = 56, JOBS = 3;
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final Placement.Diff[] DIFFS = Placement.Diff.values();

	/** One mesh on the graphics card. */
	private record Mesh(GpuBuffer buffer, PrimitiveTopology topology, int indices) implements AutoCloseable { @Override public void close() { buffer.close(); } }
	private static final class Part {
		final BlockPos base; final BlockState[] want = new BlockState[4096]; int[] cells = new int[256]; int n; volatile byte[] diff = new byte[4096]; boolean checked, dirty, building; Mesh blocks, marks, lines; GpuBufferSlice still, moved, faint;
		final int[] count = new int[DIFFS.length]; final int[] missing = new int[16], wanted = new int[16]; final Map<Item, int[]> need = new HashMap<>();
		Part(BlockPos base) { this.base = base; Arrays.fill(diff, (byte) Placement.Diff.UNVERIFIED.ordinal()); }
		void add(BlockPos p, BlockState s) { int i = (p.getY() & 15) << 8 | (p.getZ() & 15) << 4 | p.getX() & 15; if (want[i] == null) { if (n == cells.length) cells = Arrays.copyOf(cells, n * 2); cells[n++] = i; } want[i] = s; if (!s.isAir()) wanted[i >> 8]++; }
		void free() { for (Mesh m : new Mesh[]{blocks, marks, lines}) if (m != null) m.close(); blocks = marks = lines = null; }
	}
	private record Made(Map<Long, Part> of, Part part, ByteBufferBuilder[] memory, MeshData blocks, MeshData marks, MeshData lines) { void drop() { for (MeshData m : new MeshData[]{blocks, marks, lines}) if (m != null) m.close(); for (ByteBufferBuilder b : memory) b.close(); } }

	private Map<Long, Part> parts = Map.of(); private Iterator<Part> scan = Collections.emptyIterator(); private List<Part> seen = List.of();
	private final ConcurrentLinkedQueue<Made> made = new ConcurrentLinkedQueue<>(); private final AtomicInteger jobs = new AtomicInteger();
	private Placement of; private int version = -1, quads; private Object models; private boolean drawn; public int rebuilds;
	/** Goes up when a count changed; the HUD looks at this before it adds anything up. */
	public int changes;
	/** Height of the block that became right last. */
	public int lastDone = Integer.MIN_VALUE;

	// ---- what it draws with: the game's own block, line and colour shaders ----
	private static RenderPipeline.Builder with(String name, String shader, VertexFormat f, PrimitiveTopology t, boolean blend, CompareOp depth, boolean write) {
		return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET).withLocation(Identifier.fromNamespaceAndPath("blueprintmod", "pipeline/" + name)).withVertexShader(shader).withFragmentShader(shader)
			.withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withVertexBinding(0, f).withPrimitiveTopology(t)
			.withColorTargetState(blend ? new ColorTargetState(BlendFunction.TRANSLUCENT) : new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE)).withDepthStencilState(new DepthStencilState(depth, write));
	}
	private static RenderPipeline block(String name, boolean blend) { return with(name, "core/block", DefaultVertexFormat.BLOCK, PrimitiveTopology.QUADS, blend, CompareOp.GREATER_THAN_OR_EQUAL, !blend).withBindGroupLayout(BindGroupLayouts.FOG).withBindGroupLayout(BindGroupLayouts.SAMPLER0).withBindGroupLayout(BindGroupLayouts.SAMPLER2).withShaderDefine("ALPHA_CUTOUT", .1f).build(); }
	/** First only the depth, then the colour of what is in front: a ghost never shows its own inside, and nothing needs sorting. */
	private static final RenderPipeline DEPTH = block("ghost_depth", false), COLOR = block("ghost_color", true),
		MARK = with("ghost_mark", "core/position_color", DefaultVertexFormat.POSITION_COLOR, PrimitiveTopology.QUADS, true, CompareOp.GREATER_THAN_OR_EQUAL, false).build(),
		BEHIND = with("ghost_mark_behind", "core/position_color", DefaultVertexFormat.POSITION_COLOR, PrimitiveTopology.QUADS, true, CompareOp.ALWAYS_PASS, false).build(),
		LINE = with("ghost_line", "core/rendertype_lines", DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, PrimitiveTopology.LINES, true, CompareOp.GREATER_THAN_OR_EQUAL, false).withBindGroupLayout(BindGroupLayouts.FOG).withCull(false).build();

	public void register() {
		LevelRenderEvents.BEFORE_RENDER_PASS.register(c -> prepare(c.levelState().cameraRenderState));
		// In front of it is drawn later: water and glass. With "improved transparency" those have passes of their own, and the main one ends before them.
		LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(c -> { if (c.oitStage() == null) draw(c.renderPass()); });
		LevelRenderEvents.END_MAIN.register(c -> draw(c.renderPass()));
	}

	private void prepare(net.minecraft.client.renderer.state.level.CameraRenderState cam) {
		drawn = false; upload(); seen = List.of(); if (of == null || parts.isEmpty()) return;
		List<Part> l = new ArrayList<>(); Map<Part, Double> far = new IdentityHashMap<>(); int most = 0;
		for (Part p : parts.values()) {
			if (p.blocks == null && p.marks == null && p.lines == null || cam.cullFrustum != null && !cam.cullFrustum.isVisible(new AABB(p.base).expandTowards(15, 15, 15))) continue;
			l.add(p); far.put(p, p.base.distToCenterSqr(cam.pos.x - 7.5, cam.pos.y - 7.5, cam.pos.z - 7.5)); for (Mesh m : new Mesh[]{p.blocks, p.marks}) if (m != null) most = java.lang.Math.max(most, m.indices);
		}
		if (l.isEmpty()) return; l.sort(Comparator.comparingDouble(far::get)); if (most > 0) RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(most);
		int lines = 0; Matrix4f view = RenderSystem.getModelViewMatrixCopy(); var data = RenderSystem.getDynamicUniforms();
		for (Part p : l) {
			float x = (float) (p.base.getX() - cam.pos.x), y = (float) (p.base.getY() - cam.pos.y), z = (float) (p.base.getZ() - cam.pos.z);
			p.still = data.writeTransform(new Matrix4f(view), new Vector4f(1, 1, 1, 1), new Vector3f(x, y, z), new Matrix4f()); p.moved = p.marks == null && p.lines == null ? null : data.writeTransform(new Matrix4f(view).translate(x, y, z)); p.faint = p.marks == null ? null : data.writeTransform(new Matrix4f(view).translate(x, y, z), new Vector4f(1, 1, 1, .3f), new Vector3f(), new Matrix4f()); // weaker where something stands in front
			if (p.lines != null) lines = java.lang.Math.max(lines, p.lines.indices);
		}
		if (lines > 0) RenderSystem.getSequentialBuffer(PrimitiveTopology.LINES).getBuffer(lines); seen = l;
	}

	private void draw(RenderPass pass) {
		if (drawn || seen.isEmpty()) return; drawn = true; pass.pushDebugGroup(() -> "blueprint ghost");
		var textures = RenderTypes.translucentMovingBlock().prepare().textures();
		for (RenderPipeline r : List.of(DEPTH, COLOR)) { use(pass, r, PrimitiveTopology.QUADS); for (var t : textures) pass.setUniform(t.name(), t.textureView(), t.sampler()); for (Part p : seen) mesh(pass, p.blocks, p.still); }
		if (seen.stream().anyMatch(p -> p.lines != null)) { use(pass, LINE, PrimitiveTopology.LINES); int n = 0; for (Part p : seen) if (n++ < 200 && p.lines != null) mesh(pass, p.lines, p.moved); }
		if (seen.stream().anyMatch(p -> p.marks != null)) for (RenderPipeline r : List.of(BEHIND, MARK)) { use(pass, r, PrimitiveTopology.QUADS); for (Part p : seen) if (p.marks != null) mesh(pass, p.marks, r == BEHIND ? p.faint : p.moved); }
		pass.popDebugGroup();
	}
	private static void use(RenderPass pass, RenderPipeline r, PrimitiveTopology t) { pass.setPipeline(RenderSystem.getCompiledPipeline(r, pass.activeSubpass())); RenderSystem.bindDefaultUniforms(pass); var i = RenderSystem.getSequentialBuffer(t); pass.setIndexBuffer(i.getBuffer(), i.type()); }
	private static void mesh(RenderPass pass, Mesh m, GpuBufferSlice at) { if (m == null || at == null) return; pass.setUniform("DynamicTransforms", at); pass.setVertexBuffer(0, m.buffer.slice()); pass.drawIndexed(m.indices, 1, 0, 0, 0); }

	/** New meshes go to the graphics card here, a few per frame. */
	private void upload() {
		long end = System.nanoTime() + 2_000_000; Made m;
		while ((m = made.poll()) != null) {
			if (m.of == parts) { Part p = m.part; quads -= faces(p); p.free(); p.blocks = put(m.blocks); p.marks = put(m.marks); p.lines = put(m.lines); quads += faces(p); p.building = false; rebuilds++; }
			m.drop(); if (System.nanoTime() > end) break;
		}
	}
	private static int faces(Part p) { return p.blocks == null ? 0 : p.blocks.indices / 6; }
	private static Mesh put(MeshData d) { return d == null ? null : new Mesh(RenderSystem.getDevice().createBuffer(() -> "blueprint ghost", GpuBuffer.USAGE_VERTEX, d.vertexBuffer()), d.drawState().primitiveTopology(), d.drawState().indexCount()); }

	// ---- numbers for the HUD and the tests ----
	public int quads() { return quads; }
	/** Everything compared and drawn at least once, nothing waiting. */
	public boolean complete() { if (!made.isEmpty() || jobs.get() > 0) return false; for (Part p : parts.values()) if (!p.checked || p.dirty || p.building) return false; return of != null; }
	public int count(Placement.Diff d) { int n = 0; for (Part p : parts.values()) n += p.count[d.ordinal()]; return n; }
	/** Missing blocks in one height, and what they are made of. */
	public int missingAt(int y) { int n = 0; for (Part p : parts.values()) if (y >> 4 == p.base.getY() >> 4) n += p.missing[y & 15]; return n; }
	public Map<Item, Integer> needAt(int y) { Map<Item, Integer> m = new LinkedHashMap<>(); for (Part p : parts.values()) if (y >> 4 == p.base.getY() >> 4) p.need.forEach((i, n) -> { if (n[y & 15] > 0) m.merge(i, n[y & 15], Integer::sum); }); return m; }

	// ---- comparing with the world ----
	/** Called every client tick; spends a bounded amount of work. */
	public void tick(Minecraft mc, Placement pl) {
		if (pl == null || mc.level == null) { if (of != null) { of = null; clear(Map.of()); } return; }
		if (pl != of || pl.version != version) {
			of = pl; version = pl.version; Map<Long, Part> n = new HashMap<>(); pl.visible.forEach((p, s) -> part(n, p).add(p, s)); for (BlockPos p : pl.air) if (!pl.visible.containsKey(p)) part(n, p).add(p, AIR);
			clear(n); lastDone = Integer.MIN_VALUE;
		}
		Object now = mc.getModelManager().getBlockStateModelSet(); if (now != models) { models = now; for (Part p : parts.values()) p.dirty = p.checked; } // other textures: every mesh points at the old places in the atlas
		long end = System.nanoTime() + 1_000_000; int left = parts.size();
		while (left-- > 0 && System.nanoTime() < end) { if (!scan.hasNext()) scan = parts.values().iterator(); check(mc.level, pl, scan.next()); }
		if (jobs.get() < JOBS) start(mc);
	}
	private static Part part(Map<Long, Part> m, BlockPos p) { return m.computeIfAbsent(SectionPos.asLong(p), k -> new Part(new BlockPos(p.getX() & ~15, p.getY() & ~15, p.getZ() & ~15))); }
	private void clear(Map<Long, Part> next) { for (Part p : parts.values()) p.free(); parts = next; quads = 0; seen = List.of(); scan = Collections.emptyIterator(); changes++; }

	private void check(ClientLevel level, Placement pl, Part p) {
		byte[] old = p.diff, now = null; boolean here = level.hasChunkAt(p.base); int y0 = level.getSectionIndex(p.base.getY()); var chunk = here ? level.getChunk(p.base.getX() >> 4, p.base.getZ() >> 4) : null; var sec = chunk == null || y0 < 0 || y0 >= chunk.getSectionsCount() ? null : chunk.getSection(y0);
		for (int k = 0; k < p.n; k++) {
			int i = p.cells[k]; BlockState s = sec == null ? AIR : sec.getBlockState(i & 15, i >> 8, i >> 4 & 15); byte d = (byte) (here ? compare(s, p.want[i]) : Placement.Diff.UNVERIFIED).ordinal();
			if (d == old[i]) continue; if (now == null) now = old.clone(); now[i] = d;
			if (d == Placement.Diff.CORRECT.ordinal() && old[i] == Placement.Diff.MISSING.ordinal()) lastDone = p.base.getY() + (i >> 8);
			if (hides(d) != hides(old[i])) touch(p, i);
		}
		if (now != null) p.diff = now; if (now == null && p.checked) return;
		p.checked = true; p.dirty = true; changes++; Arrays.fill(p.count, 0); Arrays.fill(p.missing, 0); p.need.clear(); byte[] a = p.diff;
		for (int k = 0; k < p.n; k++) {
			int i = p.cells[k], y = i >> 8; BlockState w = p.want[i]; Placement.Diff d = DIFFS[a[i]]; if (w.isAir() && d == Placement.Diff.CORRECT) continue; p.count[d.ordinal()]++; if (w.isAir()) continue;
			if (d == Placement.Diff.MISSING || d == Placement.Diff.WRONG) { p.missing[y]++; Item it = w.getBlock().asItem(); if (it != Items.AIR && !Placement.secondHalf(w)) p.need.computeIfAbsent(it, q -> new int[16])[y] += Placement.count(w); }
			if (Steps.wet(w) && d != Placement.Diff.CORRECT && d != Placement.Diff.UNVERIFIED && !(sec != null && Steps.wet(sec.getBlockState(i & 15, y, i >> 4 & 15)))) p.need.computeIfAbsent(Items.WATER_BUCKET, q -> new int[16])[y]++;
		}
	}
	private static Placement.Diff compare(BlockState s, BlockState want) { return s == want ? Placement.Diff.CORRECT : want.isAir() ? s.isAir() ? Placement.Diff.CORRECT : Placement.Diff.EXTRA : Placement.diff(s, want); }
	/** Right or still missing: either way the finished block is what a neighbour borders on. */
	private static boolean hides(int d) { return d != Placement.Diff.WRONG.ordinal() && d != Placement.Diff.STATE.ordinal() && d != Placement.Diff.EXTRA.ordinal(); }
	private void touch(Part p, int i) { int x = i & 15, z = i >> 4 & 15, y = i >> 8; for (Direction d : Direction.values()) { int a = x + d.getStepX(), b = y + d.getStepY(), c = z + d.getStepZ(); if ((a | b | c) >= 0 && a < 16 && b < 16 && c < 16) continue; Part q = parts.get(SectionPos.asLong(p.base.offset(a, b, c))); if (q != null && q.checked) q.dirty = true; } }

	// ---- making meshes, away from the game thread ----
	private void start(Minecraft mc) {
		if (mc.player == null) return; List<Part> l = new ArrayList<>(); for (Part p : parts.values()) if (p.dirty && !p.building) l.add(p); if (l.isEmpty()) return;
		Vec3 eye = mc.player.getEyePosition(); l.sort(Comparator.comparingDouble(p -> p.base.distToCenterSqr(eye.x - 7.5, eye.y - 7.5, eye.z - 7.5))); Map<Long, Part> all = parts; ClientLevel level = mc.level;
		Iterator<Part> it = l.iterator(); int room = JOBS - jobs.get(); Set<BlockPos> ours = Set.copyOf(BlueprintMod.printer.temporary);
		for (int j = 0; j < room && it.hasNext(); j++) {
			List<Part> bunch = new ArrayList<>(); int size = 0; while (it.hasNext() && bunch.size() < 8 && size < 6000) { Part p = it.next(); p.dirty = false; p.building = true; bunch.add(p); size += p.n; }
			jobs.incrementAndGet(); Util.backgroundExecutor().execute(() -> { try { for (Part p : bunch) if (all == parts) made.add(build(mc, level, all, p, ours)); } catch (Throwable e) { BlueprintMod.LOG.error("ghost mesh", e); } finally { jobs.decrementAndGet(); } });
		}
	}

	private static Made build(Minecraft mc, ClientLevel level, Map<Long, Part> all, Part part, Set<BlockPos> ours) {
		ByteBufferBuilder[] mem = {new ByteBufferBuilder(1 << 16), new ByteBufferBuilder(1 << 12), new ByteBufferBuilder(1 << 12)}; BufferBuilder out = new BufferBuilder(mem[0], PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK), marks = new BufferBuilder(mem[1], PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR), lines = new BufferBuilder(mem[2], PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH);
		View view = new View(level, all, part); var set = mc.getModelManager().getBlockStateModelSet(); ModelBlockRenderer r = new ModelBlockRenderer(false, true, mc.getBlockColors()); FluidRenderer wet = new FluidRenderer(mc.getModelManager().getFluidStateModelSet()); byte[] diff = part.diff; BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), q = new BlockPos.MutableBlockPos(); int[] made = {0};
		for (int k = 0; k < part.n; k++) {
			int i = part.cells[k], x = i & 15, y = i >> 8, z = i >> 4 & 15; Placement.Diff d = DIFFS[diff[i]]; BlockState s = part.want[i]; p.set(part.base.getX() + x, part.base.getY() + y, part.base.getZ() + z);
			if (d == Placement.Diff.CORRECT || d == Placement.Diff.UNVERIFIED) continue;
			if (d != Placement.Diff.MISSING) { if (ours.contains(p)) continue; var shape = level.getBlockState(p).getShape(level, p); mark(marks, lines, shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds(), x, y, z, d); continue; }
			made[0] = 0; r.tesselateBlock((qx, qy, qz, f, c) -> { made[0]++; face(out, f, x + qx, y + qy, z + qz, 0xB0000000 | tint(c.getColor(), shade(f.direction()))); }, 0, 0, 0, view, p.immutable(), s, set.get(s), s.getSeed(p));
			if (s.getBlock() instanceof LiquidBlock) wet.tesselate(view, p.immutable(), (layer, fx, fy, fz, f, c, light, overlay) -> face(out, f, fx, fy, fz, 0xB0000000 | tint(c, shade(f.direction()))), s, s.getFluidState());
			// chests, beds and signs have no plain model: their outline shape, with the block's own texture
			else if (made[0] == 0 && s.hasBlockEntity()) { TextureAtlasSprite t = set.getParticleMaterial(s).sprite(); for (AABB b : s.getShape(EmptyBlockGetter.INSTANCE, p).toAabbs()) box(out, t, b, x, y, z); }
			if (s.isSolidRender()) outline(lines, view, p, q, x, y, z); else if (s.hasBlockEntity()) edges(lines, s.getShape(EmptyBlockGetter.INSTANCE, p).bounds(), x, y, z, MISSING, 1.5f);
		}
		return new Made(all, part, mem, out.build(), marks.build(), lines.build());
	}
	private static float shade(Direction d) { return switch (d) { case UP -> 1; case NORTH, SOUTH -> .9f; case EAST, WEST -> .8f; case DOWN -> .68f; }; }
	/** A little blue, so a ghost never looks like a real block. */
	private static int tint(int c, float l) { return (int) ((c >> 16 & 255) * .72f * l) << 16 | (int) ((c >> 8 & 255) * .9f * l) << 8 | (int) ((c & 255) * l); }
	private static void face(BufferBuilder b, BakedQuad f, float x, float y, float z, int color) { for (int i = 0; i < 4; i++) { Vector3fc v = f.position(i); long uv = f.packedUV(i); b.addVertex(x + v.x(), y + v.y(), z + v.z()).setColor(color).setUv(UVPair.unpackU(uv), UVPair.unpackV(uv)).setLight(FULL_LIGHT); } }

	/** The four corners of one side of a box, seen from outside, first corner low. */
	private static float[][] side(AABB b, Direction d) {
		float x = (float) b.minX, y = (float) b.minY, z = (float) b.minZ, X = (float) b.maxX, Y = (float) b.maxY, Z = (float) b.maxZ;
		return switch (d) { case DOWN -> new float[][]{{x, y, z}, {X, y, z}, {X, y, Z}, {x, y, Z}}; case UP -> new float[][]{{x, Y, Z}, {X, Y, Z}, {X, Y, z}, {x, Y, z}}; case NORTH -> new float[][]{{X, y, z}, {x, y, z}, {x, Y, z}, {X, Y, z}}; case SOUTH -> new float[][]{{x, y, Z}, {X, y, Z}, {X, Y, Z}, {x, Y, Z}}; case WEST -> new float[][]{{x, y, z}, {x, y, Z}, {x, Y, Z}, {x, Y, z}}; case EAST -> new float[][]{{X, y, Z}, {X, y, z}, {X, Y, z}, {X, Y, Z}}; };
	}
	private static void box(BufferBuilder b, TextureAtlasSprite t, AABB a, float x, float y, float z) {
		for (Direction d : Direction.values()) { float[][] c = side(a, d); int color = 0xB0000000 | tint(0xFFFFFF, shade(d)); for (float[] v : c) { float u = d.getAxis() == Direction.Axis.X ? v[2] : v[0], w = d.getAxis() == Direction.Axis.Y ? v[2] : 1 - v[1]; b.addVertex(x + v[0], y + v[1], z + v[2]).setColor(color).setUv(t.getU(u), t.getV(w)).setLight(FULL_LIGHT); } }
	}
	/** The pattern of one kind of mistake on a side that is 1 by 1: strips given by their corners. The menu's legend draws the same strips. */
	static final float[][] CROSS = {{0, .13f, .13f, 0, 1, .87f, .87f, 1}, {.87f, 0, 1, .13f, .13f, 1, 0, .87f}}, STRIPES = {{.72f, 1, .48f, 1, 0, .52f, 0, .28f}, {.28f, 0, .52f, 0, 1, .48f, 1, .72f}}, BAR = {{.18f, .38f, .82f, .38f, .82f, .62f, .18f, .62f}};
	static float[][] pattern(Placement.Diff d) { return d == Placement.Diff.WRONG ? CROSS : d == Placement.Diff.STATE ? STRIPES : BAR; }
	static int color(Placement.Diff d) { return d == Placement.Diff.WRONG ? WRONG : d == Placement.Diff.STATE ? TURNED : EXTRA; }
	private static void mark(BufferBuilder b, BufferBuilder lines, AABB a, float x, float y, float z, Placement.Diff d) {
		AABB i = a.inflate(.006), o = a.inflate(.012); int rgb = color(d);
		for (Direction s : Direction.values()) {
			for (float[] v : side(i, s)) b.addVertex(x + v[0], y + v[1], z + v[2]).setColor(0x48000000 | rgb);
			float[][] c = side(o, s); for (float[] t : pattern(d)) for (int k = 0; k < 8; k += 2) { float u = t[k], w = t[k + 1]; b.addVertex(x + at(c, 0, u, w), y + at(c, 1, u, w), z + at(c, 2, u, w)).setColor(0xD0000000 | rgb); }
		}
		edges(lines, o, x, y, z, rgb, 2.5f);
	}
	private static float at(float[][] c, int k, float u, float w) { return c[0][k] + (c[1][k] - c[0][k]) * u + (c[3][k] - c[0][k]) * w; }
	private static void edges(BufferBuilder l, AABB a, float x, float y, float z, int rgb, float width) {
		for (int k = 0; k < 4; k++) { boolean u = (k & 1) > 0, v = (k & 2) > 0; float X = x + (float) (u ? a.maxX : a.minX), Y = y + (float) (u ? a.maxY : a.minY), Y2 = y + (float) (v ? a.maxY : a.minY), Z = z + (float) (v ? a.maxZ : a.minZ);
			line(l, x + (float) a.minX, Y, Z, x + (float) a.maxX, Y, Z, rgb, width); line(l, X, y + (float) a.minY, Z, X, y + (float) a.maxY, Z, rgb, width); line(l, X, Y2, z + (float) a.minZ, X, Y2, z + (float) a.maxZ, rgb, width); }
	}
	/** Dark under light, so it shows in front of the sky as well as stone. */
	private static void line(BufferBuilder b, float x, float y, float z, float X, float Y, float Z, int rgb, float width) {
		float nx = java.lang.Math.signum(X - x), ny = java.lang.Math.signum(Y - y), nz = java.lang.Math.signum(Z - z);
		for (int k = 0; k < 2; k++) { int c = k == 0 ? 0x90000000 | 0x101820 : 0xFF000000 | rgb; float w = k == 0 ? width + 2 : width; b.addVertex(x, y, z).setColor(c).setNormal(nx, ny, nz).setLineWidth(w); b.addVertex(X, Y, Z).setColor(c).setNormal(nx, ny, nz).setLineWidth(w); }
	}
	/** Only the outer edges of a group of full blocks. */
	private static void outline(BufferBuilder l, View view, BlockPos p, BlockPos.MutableBlockPos q, float x, float y, float z) {
		int open = 0; for (Direction d : Direction.values()) if (!view.full(q.setWithOffset(p, d))) open |= 1 << d.ordinal(); if (open == 0) return;
		for (Direction.Axis a : Direction.Axis.values()) for (int k = 0; k < 4; k++) {
			boolean u = (k & 1) > 0, v = (k & 2) > 0; Direction d = Direction.fromAxisAndDirection(a == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X, u ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE), e = Direction.fromAxisAndDirection(a == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z, v ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
			if ((open >> d.ordinal() & open >> e.ordinal() & 1) == 0) continue; float m = u ? 1 : 0, n = v ? 1 : 0;
			switch (a) { case X -> line(l, x, y + m, z + n, x + 1, y + m, z + n, MISSING, 1.5f); case Y -> line(l, x + m, y, z + n, x + m, y + 1, z + n, MISSING, 1.5f); case Z -> line(l, x + m, y + n, z, x + m, y + n, z + 1, MISSING, 1.5f); }
		}
	}

	/** The world as it will look: lets the game hide faces between neighbouring blocks of the blueprint, whether already built or not. */
	private static final class View implements BlockAndTintGetter {
		private final ClientLevel level; private final Map<Long, Part> all; private final Part own; private Part last;
		View(ClientLevel level, Map<Long, Part> all, Part own) { this.level = level; this.all = all; this.own = own; }
		private Part part(BlockPos p) { if (in(own, p)) return own; if (last != null && in(last, p)) return last; Part q = all.get(SectionPos.asLong(p)); if (q != null) last = q; return q; }
		private static boolean in(Part q, BlockPos p) { return p.getX() >> 4 == q.base.getX() >> 4 && p.getY() >> 4 == q.base.getY() >> 4 && p.getZ() >> 4 == q.base.getZ() >> 4; }
		public BlockState getBlockState(BlockPos p) { Part q = part(p); if (q == null) return AIR; int i = (p.getY() & 15) << 8 | (p.getZ() & 15) << 4 | p.getX() & 15; BlockState s = q.want[i]; return s == null || !hides(q.diff[i]) ? AIR : s; }
		/** A full block of the ghost itself. */
		boolean full(BlockPos p) { Part q = part(p); if (q == null) return false; int i = (p.getY() & 15) << 8 | (p.getZ() & 15) << 4 | p.getX() & 15; BlockState s = q.want[i]; return s != null && q.diff[i] == Placement.Diff.MISSING.ordinal() && s.isSolidRender(); }
		public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
		public BlockEntity getBlockEntity(BlockPos p) { return null; }
		public int getHeight() { return level.getHeight(); }
		public int getMinY() { return level.getMinY(); }
		public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
		public CardinalLighting cardinalLighting() { return level.cardinalLighting(); }
		public int getBlockTint(BlockPos p, ColorResolver c) { return level.getBlockTint(p, c); }
	}
}
