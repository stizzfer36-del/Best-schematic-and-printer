package blueprint.mod;

import java.util.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.narration.*;
import net.minecraft.network.chat.Component;

/** The few pieces the two screens share and the game does not have: a cut-off text that says so, a group title, the legend and a scrolling list. */
final class Parts {
	private static abstract class Plain extends AbstractWidget {
		abstract void draw(GuiGraphicsExtractor g);
		@Override protected void extractWidgetRenderState(GuiGraphicsExtractor g) { draw(g); } // the only line that differs between versions of the game
		Plain(int w, int h, Component c) { super(0, 0, w, h, c); }
		@Override protected void updateWidgetNarration(NarrationElementOutput o) { defaultButtonNarrationText(o); }
		@Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent e, boolean twice) { return false; }
	}
	/** One line. Too long: ends in "..." and the whole text is in the tooltip. */
	static final class Label extends Plain {
		final Font font; final int color, align; final boolean box;
		Label(Font f, String s, int w, int h, int color, int align, boolean box) { super(w, h, Component.literal(s)); font = f; this.color = color; this.align = align; this.box = box; if (f.width(s) > w - (box ? 6 : 0)) setTooltip(Tooltip.create(getMessage())); active = false; }
		@Override void draw(GuiGraphicsExtractor g) {
			if (box) { g.fill(getX(), getY(), getRight(), getBottom(), 0xC0000000); g.outline(getX(), getY(), getWidth(), getHeight(), 0xFF606872); }
			int in = getWidth() - (box ? 6 : 0); String s = HudPanel.cut(font, getMessage().getString(), in); g.text(font, s, getX() + (box ? 3 : 0) + (in - font.width(s)) * align / 2, getY() + (getHeight() - 8) / 2, color);
		}
	}
	/** Title of a group, and the panel behind the whole group. */
	static final class Title extends Plain {
		final Font font; int deep;
		Title(Font f, Component c, int w) { super(w, 11, c); font = f; active = false; }
		@Override void draw(GuiGraphicsExtractor g) { g.fill(getX() - 3, getY() - 2, getRight() + 3, getY() + deep + 2, 0xA0101418); g.fill(getX() - 3, getY() - 2, getX() - 2, getY() + deep + 2, 0xFF2C7FB8); g.text(font, HudPanel.cut(font, getMessage().getString(), getWidth()), getX(), getY(), 0xFF8FDCFF); }
	}
	/** What the colours of the ghost mean, with the same patterns. */
	static final class Legend extends Plain {
		private static final String[] KEYS = {"c.missing", "c.wrong", "c.turned", "c.extra"}; private final Font font;
		Legend(Font f, int w) { super(w, 11, BlueprintMod.t("legend")); font = f; setTooltip(Tooltip.create(BlueprintMod.t("legend.tip"))); active = false; }
		@Override void draw(GuiGraphicsExtractor g) {
			int used = 0; for (String k : KEYS) used += 12 + font.width(BlueprintMod.t(k)); int gap = Math.min(14, (getWidth() - used) / 3), x = getX();
			for (int i = 0; i < 4; i++) { swatch(g, x, getY(), i); Component t = BlueprintMod.t(KEYS[i]); g.text(font, t, x + 12, getY() + 1, 0xFFDDE3EA); x += 12 + font.width(t) + gap; }
		}
		private static void swatch(GuiGraphicsExtractor g, int x, int y, int kind) {
			int rgb = new int[]{Ghost.MISSING, Ghost.WRONG, Ghost.TURNED, Ghost.EXTRA}[kind]; g.fill(x, y, x + 10, y + 10, (kind == 0 ? 0x90000000 : 0x60000000) | (kind == 0 ? 0x5C86A8 : rgb)); g.outline(x, y, 10, 10, 0xFF000000 | rgb);
			for (int a = 1; a < 9; a++) for (int b = 1; b < 9; b++) if (kind == 1 ? Math.abs(a - b) < 1 || a + b == 9 : kind == 2 ? Math.abs(a - b) == 3 : kind == 3 && (b == 4 || b == 5) && a > 1 && a < 8) g.fill(x + a, y + b, x + a + 1, y + b + 1, 0xFF000000 | rgb);
		}
	}
	/** A scrolling list. The owner draws the rows. */
	static final class ListArea extends AbstractScrollArea {
		interface Draw { void row(GuiGraphicsExtractor g, int row, int x, int y, int width, boolean mouse); }
		private final int rows, high; private final Draw draw;
		ListArea(int w, int h, int rows, int high, Component name, Draw draw) { super(0, 0, w, h, name, defaultSettings(high)); this.rows = rows; this.high = high; this.draw = draw; }
		@Override protected int contentHeight() { return rows * high + 6; }
		@Override protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			g.fill(getX(), getY(), getRight(), getBottom(), 0xC0101418); g.enableScissor(getX(), getY() + 1, getRight(), getBottom() - 1);
			int in = getWidth() - 8 - (scrollable() ? scrollbarWidth() + 2 : 0); for (int i = 0; i < rows; i++) { int y = getY() + 3 + i * high - (int) scrollAmount(); if (y + high > getY() && y < getBottom()) draw.row(g, i, getX() + 4, y, in, isMouseOver(g.mouseX(), g.mouseY()) && g.mouseY() >= y && g.mouseY() < y + high); }
			g.disableScissor(); extractScrollbar(g);
		}
		@Override protected void updateWidgetNarration(NarrationElementOutput o) { o.add(NarratedElementType.TITLE, getMessage()); }
	}
}
