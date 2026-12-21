package blueprint.mod;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.ContainerInput;

/** Shared helpers for reading and driving any open Minecraft screen: container slots, dialog buttons and text fields. */
final class ScreenControl {
	private ScreenControl() {}

	static List<AbstractWidget> widgets(Screen s) {
		List<AbstractWidget> out = new ArrayList<>();
		if (s != null) collect(s.children(), out);
		return out;
	}
	private static void collect(Collection<? extends GuiEventListener> in, List<AbstractWidget> out) {
		for (GuiEventListener g : in) {
			if (g instanceof ContainerEventHandler c && !(g instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>)) collect(c.children(), out);
			else if (g instanceof AbstractWidget w) out.add(w);
		}
	}
	static boolean clickWidget(AbstractWidget w) {
		if (w == null || !w.active || !w.isVisible()) return false;
		var e = new MouseButtonEvent(w.getX() + Math.min(10, w.getWidth() / 2.0), w.getY() + w.getHeight() / 2.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
		if(!w.mouseClicked(e, false))return false; w.mouseReleased(e); return true;
	}
	static AbstractWidget findButton(Screen s, String needle) {
		if (s == null || needle == null) return null;
		String n = needle.toLowerCase(Locale.ROOT);
		for (AbstractWidget w : widgets(s)) {
			if (!(w instanceof AbstractButton) || !w.active || !w.isVisible()) continue;
			String t = w.getMessage().getString().trim().toLowerCase(Locale.ROOT);
			if (!t.isEmpty() && t.contains(n)) return w;
		}
		return null;
	}
	static boolean clickButton(Minecraft mc, String needle) {
		Screen s = mc.gui.screen(); AbstractWidget w = findButton(s, needle);
		if (w == null) return false; return clickWidget(w);
	}
	static boolean clickButtonExact(Minecraft mc, String text) {
		Screen s = mc.gui.screen(); if (s == null) return false; String n = text.toLowerCase(Locale.ROOT);
		for (AbstractWidget w : widgets(s)) {
			if (!(w instanceof AbstractButton) || !w.active || !w.isVisible()) continue;
			String t = w.getMessage().getString().trim().toLowerCase(Locale.ROOT);
			if ((t.equals(n) || t.endsWith("] "+n)) && clickWidget(w))return true;
		}
		return false;
	}
	/** Clicks the item button in a Choose Item dialog: accept only the requested display label. */
	static boolean clickItemButton(Minecraft mc, String itemName) {
		Screen s = mc.gui.screen(); if (s == null) return false;
		String want = itemName.trim().toLowerCase(Locale.ROOT);
		for (AbstractWidget w : widgets(s)) {
			if (!(w instanceof AbstractButton) || !w.active || !w.isVisible()) continue;
			String t = w.getMessage().getString().trim(); int close = t.lastIndexOf(']');
			String label = (close >= 0 ? t.substring(close + 1) : t).trim().toLowerCase(Locale.ROOT);
			if (label.equals(want) && clickWidget(w))return true;
		}
		return false;
	}
	static EditBox findEditBox(Screen s) {
		for (AbstractWidget w : widgets(s)) if (w instanceof EditBox e && e.active && e.isVisible()) return e;
		return null;
	}
	static boolean setText(Screen s, String text) {
		EditBox e = findEditBox(s); if (e == null) return false; e.setValue(text); return text.equals(e.getValue());
	}
	static boolean clickSlot(Minecraft mc, int slot, int button, ContainerInput mode) {
		Screen s = mc.gui.screen(); if (!(s instanceof AbstractContainerScreen<?> c) || mc.gameMode == null || mc.player == null) return false;
		if (mc.player.containerMenu!=c.getMenu() || slot < 0 || slot >= c.getMenu().slots.size()) return false;
		mc.gameMode.handleContainerInput(c.getMenu().containerId, slot, button, mode, mc.player);
		return true;
	}
	static boolean clickSlotNamed(Minecraft mc, String needle) {
		Screen s = mc.gui.screen(); if (!(s instanceof AbstractContainerScreen<?> c)) return false;
		String n = needle.toLowerCase(Locale.ROOT);
		int candidate=-1;
        for(var sl:c.getMenu().slots){
            if(sl.container instanceof net.minecraft.world.entity.player.Inventory || sl.getItem().isEmpty())continue;
            String label=sl.getItem().getHoverName().getString().trim().toLowerCase(Locale.ROOT);
            if(label.equals(n))return clickSlot(mc,sl.index,0,ContainerInput.PICKUP);
            if(label.startsWith(n+" "))candidate=candidate==-1?sl.index:-2;
        }
        if(candidate>=0)return clickSlot(mc,candidate,0,ContainerInput.PICKUP);
		return false;
	}
	static boolean closeOne(Minecraft mc) {
		Screen s = mc.gui.screen(); if (s == null) return false;
		if (s instanceof AbstractContainerScreen<?> && mc.player != null) mc.player.closeContainer(); else mc.gui.setScreen(null);
		return true;
	}
	static String dump(Minecraft mc) {
		Screen s = mc.gui.screen(); if (s == null) return "screen: none";
		StringBuilder b = new StringBuilder("screen: ").append(s.getClass().getSimpleName()).append(" \"").append(s.getTitle().getString()).append("\"");
		if (s instanceof AbstractContainerScreen<?> c) {
			int n = 0;
			for (var sl : c.getMenu().slots) if (!sl.getItem().isEmpty()) { b.append(" | ").append(sl.index).append(": ").append(sl.getItem().getHoverName().getString()).append(" x").append(sl.getItem().getCount()); if (++n >= 90) break; }
			var cur = c.getMenu().getCarried(); if (!cur.isEmpty()) b.append(" | cursor=").append(cur.getHoverName().getString()).append(" x").append(cur.getCount());
			return b.toString();
		}
		int shown = 0;
		for (AbstractWidget w : widgets(s)) {
			if (shown++ >= 40) { b.append(" | ..."); break; }
			if (w instanceof EditBox e) b.append(" | text=\"").append(e.getValue()).append("\"");
			else { String t = w.getMessage().getString().trim(); if (!t.isEmpty()) b.append(" | btn=\"").append(t.length() > 60 ? t.substring(0, 60) + "..." : t).append("\""); }
		}
		return b.toString();
	}
}
