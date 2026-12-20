package blueprint.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/** A widget that only says what it draws: 26.2 and 26.3. */
abstract class McWidget extends AbstractWidget {
	McWidget(int x, int y, int w, int h, Component c) { super(x, y, w, h, c); }
	abstract void draw(GuiGraphicsExtractor g);
	@Override protected final void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float time) { draw(g); }
}
