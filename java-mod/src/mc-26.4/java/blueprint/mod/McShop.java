package blueprint.mod;

import com.mojang.brigadier.CommandDispatcher;
import java.lang.reflect.*;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.network.chat.*;
import net.minecraft.world.inventory.Slot;

/** What the shop needs from the game's own screens, where it differs between the versions. 26.4. Everything on the game thread. */
final class McShop {
	/** Writes one line of a sign, as typing does. */
	static void sign(AbstractSignEditScreen s, int line, String text) { try { method(AbstractSignEditScreen.class, "setMessage", int.class, String.class).invoke(s, line, text); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** Chooses a trade, as a click on it does. */
	static void trade(MerchantScreen s, int at) { try { method(MerchantScreen.class, "selectTrade", int.class).invoke(s, at); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** The slot under the mouse, or null. The game asks the mouse itself here. */
	static Slot under(AbstractContainerScreen<?> s, double x, double y) { try { var w = (net.minecraft.client.gui.components.inventory.SlotWidget) method(AbstractContainerScreen.class, "getHoveredSlot").invoke(s); return w == null ? null : w.slot(); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** The commands the server told this client about. */
	static CommandDispatcher<?> commands() { try { return (CommandDispatcher<?>) field(net.minecraft.commands.CommandBox.class, "dispatcher").get(Minecraft.getInstance().getConnection().commandSuggestions()); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** A button that goes through several values, and the value it shows. */
	static boolean choice(AbstractWidget w) { return w instanceof AbstractCycleButton<?>; }
	static Object chosen(AbstractWidget w) { return ((AbstractCycleButton<?>) w).getValue(); }
	/** Every piece of a text with its own look, in order. */
	static void pieces(Component c, BiConsumer<Style, String> each) { c.visitWithoutResult((style, text) -> { each.accept(style, text); return Optional.empty(); }, Style.EMPTY); }
	static boolean shown(AbstractWidget w) { return w.isVisible(); }
	private static Field field(Class<?> c, String n) throws ReflectiveOperationException { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; }
	private static Method method(Class<?> c, String n, Class<?>... a) throws ReflectiveOperationException { Method m = c.getDeclaredMethod(n, a); m.setAccessible(true); return m; }
	private McShop() { }
}
