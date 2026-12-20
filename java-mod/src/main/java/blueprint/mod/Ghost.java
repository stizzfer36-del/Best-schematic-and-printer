package blueprint.mod;

import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.*;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.*;
import net.minecraft.gizmos.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/** See-through real block models for missing blocks, coloured boxes for mistakes. Only changed 16x16x16 parts are rebuilt. */
public final class Ghost {
	static final double RANGE = 64; static final int FULL_LIGHT = 0xF000F0, MAX_BOXES = 400;
	private record Quad(BakedQuad quad, float x, float y, float z, int color) {}
	private static final class Part { final List<BlockPos> cells = new ArrayList<>(); int hash = 0; boolean built; List<Quad> quads = List.of(); Map<BlockPos, Placement.Diff> boxes = Map.of(); BlockPos base; }
	private final Map<Long, Part> parts = new HashMap<>(); private Iterator<Part> scan = Collections.emptyIterator();
	private Placement of; private int version = -1; public int rebuilds;

	public void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(c -> {
			if (of == null || parts.isEmpty()) return;
			var cam = c.levelState().cameraRenderState.pos; var seen = c.levelState().cameraRenderState.cullFrustum;
			List<Part> near = new ArrayList<>(); for (Part p : parts.values()) if (!p.quads.isEmpty() && (seen == null || seen.isVisible(new net.minecraft.world.phys.AABB(p.base).expandTowards(15, 15, 15))) && Math.sqrt(p.base.distToCenterSqr(cam.x - 7.5, cam.y - 7.5, cam.z - 7.5)) < RANGE) near.add(p);
			if (near.isEmpty()) return;
			near.sort(Comparator.comparingDouble(p -> -p.base.distToCenterSqr(cam.x - 7.5, cam.y - 7.5, cam.z - 7.5)));
			c.submitNodeCollector().submitCustomGeometry(c.poseStack(), RenderTypes.translucentMovingBlock(), (pose, out) -> {
				QuadInstance q = new QuadInstance(); PoseStack ps = new PoseStack(); ps.last().set(pose);
				for (Part p : near) for (Quad g : p.quads) {
					ps.pushPose(); ps.translate(p.base.getX() - cam.x + g.x, p.base.getY() - cam.y + g.y, p.base.getZ() - cam.z + g.z);
					q.setColor(g.color); q.setLightCoords(FULL_LIGHT); out.putBakedQuad(ps.last(), g.quad, q); ps.popPose();
				}
			});
		});
	}

	public int quads() { return parts.values().stream().mapToInt(p -> p.quads.size()).sum(); }

	/** Called every client tick; spends a bounded amount of work. */
	public void tick(Minecraft mc, Placement pl) {
		if (pl == null || mc.level == null) { of = null; parts.clear(); scan = Collections.emptyIterator(); return; }
		if (pl != of || pl.version != version) {
			of = pl; version = pl.version; parts.clear();
			for (BlockPos p : pl.visible.keySet()) parts.computeIfAbsent(SectionPos.asLong(p), k -> { Part n = new Part(); n.base = new BlockPos(p.getX() & ~15, p.getY() & ~15, p.getZ() & ~15); return n; }).cells.add(p);
			scan = parts.values().iterator();
		}
		long end = System.nanoTime() + 3_000_000;
		if (!scan.hasNext()) scan = parts.values().iterator();
		while (scan.hasNext() && System.nanoTime() < end) check(mc, pl, scan.next());
		int n = 0;
		try (var ignored = mc.collectPerTickGizmos()) {
			for (Part p : parts.values()) for (var e : p.boxes.entrySet()) {
				if (n >= MAX_BOXES || e.getKey().distSqr(mc.player.blockPosition()) > RANGE * RANGE) continue; n++;
				int rgb = switch (e.getValue()) { case WRONG -> 0xFF3333; case STATE -> 0xFFAA00; default -> 0x33BBFF; };
				BlockState s = pl.visible.get(e.getKey()); var shape = s.getShape(mc.level, e.getKey());
				if (shape.isEmpty()) Gizmos.cuboid(e.getKey(), GizmoStyle.stroke(0xFF000000 | rgb, 2f)); else Gizmos.cuboid(shape.bounds().move(e.getKey()).inflate(.003), GizmoStyle.strokeAndFill(0xFF000000 | rgb, 2f, 0x30000000 | rgb));
			}
		}
	}

	private void check(Minecraft mc, Placement pl, Part part) {
		int h = 1; Map<BlockPos, Placement.Diff> d = new HashMap<>();
		for (BlockPos p : part.cells) { var x = Placement.diff(mc.level, p, pl.visible.get(p)); h = h * 31 + x.ordinal(); if (x != Placement.Diff.CORRECT && x != Placement.Diff.UNVERIFIED) d.put(p, x); }
		if (part.built && h == part.hash) return;
		part.hash = h; part.built = true; rebuilds++;
		Map<BlockPos, Placement.Diff> boxes = new HashMap<>(); List<Quad> quads = new ArrayList<>();
		ModelBlockRenderer r = new ModelBlockRenderer(false, true, mc.getBlockColors()); var models = mc.getModelManager().getBlockStateModelSet(); View view = new View(mc.level, pl);
		d.forEach((p, x) -> {
			if (x != Placement.Diff.MISSING) { boxes.put(p, x); return; }
			BlockState s = pl.visible.get(p); int before = quads.size(); float ox = p.getX() - part.base.getX(), oy = p.getY() - part.base.getY(), oz = p.getZ() - part.base.getZ();
			r.tesselateBlock((qx, qy, qz, q, i) -> quads.add(new Quad(q, ox + qx, oy + qy, oz + qz, 0xA0000000 | tint(i.getColor()))), 0, 0, 0, view, p, s, models.get(s), s.getSeed(p));
			// chests, beds, signs and fluids have no plain model; hidden inner blocks legitimately have no faces
			if (quads.size() == before && (s.hasBlockEntity() || !s.getFluidState().isEmpty())) boxes.put(p, x);
		});
		part.quads = quads; part.boxes = boxes;
	}
	/** A little blue, so a ghost never looks like a real block. */
	private static int tint(int c) { return ((c >> 16 & 255) * 3 / 4) << 16 | ((c >> 8 & 255) * 9 / 10) << 8 | c & 255; }

	/** The world as it will look: lets the game hide faces between neighbouring ghosts. */
	private record View(net.minecraft.client.multiplayer.ClientLevel level, Placement pl) implements BlockAndTintGetter {
		public BlockState getBlockState(BlockPos p) { BlockState s = pl.visible.get(p); return s == null || Placement.diff(level, p, s) != Placement.Diff.MISSING ? Blocks.AIR.defaultBlockState() : s; }
		public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
		public BlockEntity getBlockEntity(BlockPos p) { return null; }
		public int getHeight() { return level.getHeight(); }
		public int getMinY() { return level.getMinY(); }
		public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
		public CardinalLighting cardinalLighting() { return level.cardinalLighting(); }
		public int getBlockTint(BlockPos p, ColorResolver c) { return level.getBlockTint(p, c); }
	}
}
