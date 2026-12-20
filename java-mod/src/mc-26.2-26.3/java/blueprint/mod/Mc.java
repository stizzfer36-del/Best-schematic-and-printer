package blueprint.mod;

import com.mojang.blaze3d.vertex.*;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.renderer.block.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;

/** What is written differently in some game versions: 26.2 and 26.3. The same names in every src/mc-* folder; nothing outside those folders may depend on the version. */
public final class Mc {
	public static void hud(String mod, String name, Consumer<GuiGraphicsExtractor> draw) { HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(mod, name), (g, time) -> draw.accept(g)); }
	static int color(QuadInstance i) { return i.getColor(0); }
	/** Both water or both lava, still or flowing: still and flowing are two types here. */
	static boolean same(Fluid a, Fluid b) { return a.isSame(b); }
	static int mouseX, mouseY;
	/** Where the mouse was when the widget now being drawn started. */
	static int mouseX(GuiGraphicsExtractor g) { return mouseX; }
	static int mouseY(GuiGraphicsExtractor g) { return mouseY; }
	static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) { g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, id, x, y, w, h); }
	static ScrollableLayout scrolling(Minecraft mc, Layout in, int high, int step) { var l = new ScrollableLayout(mc, in, high, ScrollableLayout.ReserveStrategy.RIGHT); l.setScrollbarSpacing(2); return l; }
	static double scroll(ScrollableLayout l) { double[] at = {0}; l.visitWidgets(w -> { if (w instanceof AbstractScrollArea a) at[0] = a.scrollAmount(); }); return at[0]; }
	static void scroll(ScrollableLayout l, double at) { l.visitWidgets(w -> { if (w instanceof AbstractScrollArea a) a.setScrollAmount(at); }); }
	/** The fluid maker writes corners here, already shaded; they get the ghost's colour and full light. */
	static void fluid(FluidRenderer r, net.minecraft.client.renderer.block.BlockAndTintGetter view, BlockPos p, BufferBuilder out, BlockState s) { r.tesselate(view, p, layer -> new Corners(out), s, s.getFluidState()); }
	private record Corners(BufferBuilder out) implements VertexConsumer {
		public VertexConsumer addVertex(float x, float y, float z) { out.addVertex(x, y, z).setLight(Ghost.FULL_LIGHT); return this; }
		public VertexConsumer setColor(int c) { out.setColor(0xB0000000 | Ghost.tint(c, 1)); return this; }
		public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
		public VertexConsumer setUv(float u, float v) { out.setUv(u, v); return this; }
		public VertexConsumer setUv1(int u, int v) { return this; }
		public VertexConsumer setUv2(int u, int v) { return this; }
		public VertexConsumer setUv3(float u, float v) { return this; } // only asked for in 26.3
		public VertexConsumer setNormal(float x, float y, float z) { return this; }
		public VertexConsumer setLineWidth(float w) { return this; }
	}
	static String text(net.minecraft.network.chat.FormattedText t) { return t.getString(); }
	/** What the game asks when a fluid wants into a block. */
	static final Class<?> FLUID = Fluid.class;
	static Object flowing(net.minecraft.world.level.material.FlowingFluid f) { return f.getFlowing(); }
	private Mc() { }
}
