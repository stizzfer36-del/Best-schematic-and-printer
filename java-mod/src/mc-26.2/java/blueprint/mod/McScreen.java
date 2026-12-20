package blueprint.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A screen that only says what it draws, after its buttons: 26.2 and 26.3. */
abstract class McScreen extends Screen {
	McScreen(Component title) { super(title); }
	protected abstract void draw(GuiGraphicsExtractor g);
	@Override public final void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float time) { super.extractRenderState(g, mouseX, mouseY, time); draw(g); }
}
