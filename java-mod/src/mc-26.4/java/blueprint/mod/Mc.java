package blueprint.mod;

import com.mojang.blaze3d.vertex.QuadInstance;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.Fluid;

/** What is written differently in some game versions: 26.4 and later. The same names in every src/mc-* folder; only these two classes may differ. */
public final class Mc {
	public static void hud(String mod, String name, Consumer<GuiGraphicsExtractor> draw) { HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(mod, name), g -> draw.accept(g)); }
	static int color(QuadInstance i) { return i.getColor(); }
	/** Both water or both lava, still or flowing: one type each for water and lava. */
	static boolean same(Fluid a, Fluid b) { return a == b; }
	private Mc() { }
}
