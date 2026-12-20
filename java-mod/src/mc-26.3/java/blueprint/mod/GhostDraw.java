package blueprint.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.*;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.resources.Identifier;
import org.joml.*;

/** How the ghost gets onto the graphics card in 26.3: the only part of it that differs between game versions. With the game's own block, line and colour shaders. */
public final class GhostDraw {
	/** One mesh on the graphics card. */
	record Mesh(GpuBuffer buffer, PrimitiveTopology topology, int indices) implements AutoCloseable { @Override public void close() { buffer.close(); } }
	/** Where one part is, for this picture. */
	static final class Place {
		GpuBufferSlice still, moved, faint;
		void set(Matrix4f view, float x, float y, float z, boolean more, boolean marks) {
			var data = RenderSystem.getDynamicUniforms(); still = data.writeTransform(new Matrix4f(view), new Vector4f(1, 1, 1, 1), new Vector3f(x, y, z), new Matrix4f()); moved = !more ? null : data.writeTransform(new Matrix4f(view).translate(x, y, z));
			faint = !marks ? null : data.writeTransform(new Matrix4f(view).translate(x, y, z), new Vector4f(1, 1, 1, .3f), new Vector3f(), new Matrix4f()); // weaker where something stands in front
		}
	}
	static void quads(int n) { RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(n); }
	static void lines(int n) { RenderSystem.getSequentialBuffer(PrimitiveTopology.LINES).getBuffer(n); }
	static BufferBuilder blocks(ByteBufferBuilder m) { return new BufferBuilder(m, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK); }
	static BufferBuilder marks(ByteBufferBuilder m) { return new BufferBuilder(m, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR); }
	static BufferBuilder edges(ByteBufferBuilder m) { return new BufferBuilder(m, PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH); }
	static Mesh put(MeshData d) { return d == null ? null : new Mesh(RenderSystem.getDevice().createBuffer(() -> "blueprint ghost", GpuBuffer.USAGE_VERTEX, d.vertexBuffer()), d.drawState().primitiveTopology(), d.drawState().indexCount()); }

	private static RenderPipeline.Builder with(String name, String shader, VertexFormat f, PrimitiveTopology t, boolean blend, CompareOp depth, boolean write) {
		return RenderPipeline.builder().withBindGroupLayout(BindGroupLayouts.GLOBALS).withLocation(Identifier.fromNamespaceAndPath("blueprintmod", "pipeline/" + name)).withVertexShader(shader).withFragmentShader(shader)
			.withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withVertexBinding(0, f).withPrimitiveTopology(t)
			.withColorTargetState(blend ? new ColorTargetState(BlendFunction.TRANSLUCENT) : new ColorTargetState(Optional.empty(), ColorTargetState.DEFAULT.format(), ColorTargetState.WRITE_NONE)).withDepthStencilState(new DepthStencilState(depth, write));
	}
	private static RenderPipeline block(String name, boolean blend) { return with(name, "core/block", DefaultVertexFormat.BLOCK, PrimitiveTopology.QUADS, blend, CompareOp.GREATER_THAN_OR_EQUAL, !blend).withBindGroupLayout(BindGroupLayouts.FOG).withBindGroupLayout(BindGroupLayouts.SAMPLER0).withBindGroupLayout(BindGroupLayouts.SAMPLER2).withShaderDefine("ALPHA_CUTOUT", .1f).build(); }
	/** First only the depth, then the colour of what is in front: a ghost never shows its own inside, and nothing needs sorting. */
	private static final RenderPipeline DEPTH = block("ghost_depth", false), COLOR = block("ghost_color", true),
		MARK = with("ghost_mark", "core/position_color", DefaultVertexFormat.POSITION_COLOR, PrimitiveTopology.QUADS, true, CompareOp.GREATER_THAN_OR_EQUAL, false).build(),
		BEHIND = with("ghost_mark_behind", "core/position_color", DefaultVertexFormat.POSITION_COLOR, PrimitiveTopology.QUADS, true, CompareOp.ALWAYS_PASS, false).build(),
		LINE = with("ghost_line", "core/rendertype_lines", DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH, PrimitiveTopology.LINES, true, CompareOp.GREATER_THAN_OR_EQUAL, false).withBindGroupLayout(BindGroupLayouts.FOG).withCull(false).build();

	private static Ghost ghost; private static List<PreparedRenderType.Texture> textures = List.of();
	static void register(Ghost g) {
		ghost = g; LevelRenderEvents.BEFORE_RENDER_PASS.register(c -> { g.prepare(c.levelState().cameraRenderState); textures = RenderTypes.translucentMovingBlock().prepare().textures(); });
		// With "improved transparency" water and glass have passes of their own after this one.
		LevelRenderEvents.AFTER_RENDER_PASS.register(c -> alone(g.take(), c.gameRenderer().mainRenderTarget(), textures));
	}
	/** Called by the mixin just before water and glass: Fabric does not hand out the open pass in this version. */
	public static void beforeWater(RenderPass pass) { if (ghost != null) draw(pass, ghost.take(), textures); }
	/** A pass of its own on the main picture, for when the game has none open. */
	private static void alone(List<Ghost.Part> seen, com.mojang.blaze3d.pipeline.RenderTarget t, List<PreparedRenderType.Texture> textures) {
		if (seen.isEmpty()) return;
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "blueprint ghost", t.getColorTextureView(), Optional.empty(), t.getDepthTextureView(), OptionalDouble.empty())) { draw(pass, seen, textures); }
	}

	private static void draw(RenderPass pass, List<Ghost.Part> seen, List<PreparedRenderType.Texture> textures) {
		if (seen.isEmpty()) return; pass.pushDebugGroup(() -> "blueprint ghost");
		for (RenderPipeline r : List.of(DEPTH, COLOR)) { use(pass, r, PrimitiveTopology.QUADS); for (var t : textures) pass.setUniform(t.name(), t.textureView(), t.sampler()); for (Ghost.Part p : seen) mesh(pass, p.blocks, p.at.still); }
		if (seen.stream().anyMatch(p -> p.lines != null)) { use(pass, LINE, PrimitiveTopology.LINES); int n = 0; for (Ghost.Part p : seen) if (n++ < 200 && p.lines != null) mesh(pass, p.lines, p.at.moved); }
		if (seen.stream().anyMatch(p -> p.marks != null)) for (RenderPipeline r : List.of(BEHIND, MARK)) { use(pass, r, PrimitiveTopology.QUADS); for (Ghost.Part p : seen) if (p.marks != null) mesh(pass, p.marks, r == BEHIND ? p.at.faint : p.at.moved); }
		pass.popDebugGroup();
	}
	private static void use(RenderPass pass, RenderPipeline r, PrimitiveTopology t) { pass.setPipeline(RenderSystem.getCompiledPipeline(r)); RenderSystem.bindDefaultUniforms(pass); var i = RenderSystem.getSequentialBuffer(t); pass.setIndexBuffer(i.getBuffer(), i.type()); }
	private static void mesh(RenderPass pass, Mesh m, GpuBufferSlice at) { if (m == null || at == null) return; pass.setUniform("DynamicTransforms", at); pass.setVertexBuffer(0, m.buffer.slice()); pass.drawIndexed(m.indices, 1, 0, 0, 0); }
	private GhostDraw() { }
}
