package blueprint.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.network.chat.Component;

/** A scrolling widget that only says what it draws, under its scroll bar: 26.4 and later. */
abstract class McScroll extends AbstractScrollArea {
	McScroll(int x, int y, int w, int h, Component c, ScrollbarSettings s) { super(x, y, w, h, c, s); }
	abstract void draw(GuiGraphicsExtractor g);
	@Override protected final void extractWidgetRenderState(GuiGraphicsExtractor g) { draw(g); extractScrollbar(g); }
}
