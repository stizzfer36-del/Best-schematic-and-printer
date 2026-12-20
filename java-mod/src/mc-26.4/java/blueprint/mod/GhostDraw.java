package blueprint.mod;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.*;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.resources.Identifier;
import org.joml.*;

/** How the ghost gets onto the graphics card in 26.4 and later: the only part of it that differs between game versions. With the game's own block, line and colour shaders. */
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

	static void register(Ghost g) {
		LevelRenderEvents.BEFORE_RENDER_PASS.register(c -> g.prepare(c.levelState().cameraRenderState));
		// In front of it is drawn later: water and glass. With "improved transparency" those have passes of their own, and the main one ends before them.
		LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(c -> { if (c.oitStage() == null) draw(c.renderPass(), g.take()); });
		LevelRenderEvents.END_MAIN.register(c -> draw(c.renderPass(), g.take()));
	}

	private static void draw(RenderPass pass, List<Ghost.Part> seen) {
		if (seen.isEmpty()) return; pass.pushDebugGroup(() -> "blueprint ghost");
		var textures = RenderTypes.translucentMovingBlock().prepare().textures();
		for (RenderPipeline r : List.of(DEPTH, COLOR)) { use(pass, r, PrimitiveTopology.QUADS); for (var t : textures) pass.setUniform(t.name(), t.textureView(), t.sampler()); for (Ghost.Part p : seen) mesh(pass, p.blocks, p.at.still); }
		if (seen.stream().anyMatch(p -> p.lines != null)) { use(pass, LINE, PrimitiveTopology.LINES); int n = 0; for (Ghost.Part p : seen) if (n++ < 200 && p.lines != null) mesh(pass, p.lines, p.at.moved); }
		if (seen.stream().anyMatch(p -> p.marks != null)) for (RenderPipeline r : List.of(BEHIND, MARK)) { use(pass, r, PrimitiveTopology.QUADS); for (Ghost.Part p : seen) if (p.marks != null) mesh(pass, p.marks, r == BEHIND ? p.at.faint : p.at.moved); }
		pass.popDebugGroup();
	}
	private static void use(RenderPass pass, RenderPipeline r, PrimitiveTopology t) { pass.setPipeline(RenderSystem.getCompiledPipeline(r, pass.activeSubpass())); RenderSystem.bindDefaultUniforms(pass); var i = RenderSystem.getSequentialBuffer(t); pass.setIndexBuffer(i.getBuffer(), i.type()); }
	private static void mesh(RenderPass pass, Mesh m, GpuBufferSlice at) { if (m == null || at == null) return; pass.setUniform("DynamicTransforms", at); pass.setVertexBuffer(0, m.buffer.slice()); pass.drawIndexed(m.indices, 1, 0, 0, 0); }
	private GhostDraw() { }
}
