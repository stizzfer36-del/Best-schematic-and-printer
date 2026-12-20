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

/** What is written differently in some game versions: 26.4 and later. The same names in every src/mc-* folder; nothing outside those folders may depend on the version. */
public final class Mc {
	public static void hud(String mod, String name, Consumer<GuiGraphicsExtractor> draw) { HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(mod, name), g -> draw.accept(g)); }
	static int color(QuadInstance i) { return i.getColor(); }
	/** Both water or both lava, still or flowing: one type each for water and lava. */
	static boolean same(Fluid a, Fluid b) { return a == b; }
	static int mouseX(GuiGraphicsExtractor g) { return g.mouseX(); }
	static int mouseY(GuiGraphicsExtractor g) { return g.mouseY(); }
	static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) { g.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h); }
	static ScrollableLayout scrolling(Minecraft mc, Layout in, int high, int step) { return new ScrollableLayout(mc, in, high, AbstractScrollArea.defaultSettings(step), 2, ScrollableLayout.ReserveStrategy.RIGHT, null); }
	static double scroll(ScrollableLayout l) { return l.getScrollAmount(); }
	static void scroll(ScrollableLayout l, double at) { l.setScrollAmount(at); }
	static void fluid(FluidRenderer r, BlockAndTintGetter view, BlockPos p, BufferBuilder out, BlockState s) { r.tesselate(view, p, (layer, x, y, z, f, c, light, overlay) -> Ghost.face(out, f, x, y, z, 0xB0000000 | Ghost.tint(c, Ghost.shade(f.direction()))), s, s.getFluidState()); }
	static String text(net.minecraft.network.chat.FormattedText t) { return t.getString(4096); }
	/** What the game asks when a fluid wants into a block. */
	static final Class<?> FLUID = net.minecraft.world.level.material.FluidState.class;
	static Object flowing(net.minecraft.world.level.material.FlowingFluid f) { return f.getFlowing(1); }
	private Mc() { }
}
