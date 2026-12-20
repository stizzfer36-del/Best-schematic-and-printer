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

/** What the shop needs from the game's own screens, where it differs between the versions. 26.2 and 26.3. Everything on the game thread. */
final class McShop {
	/** Writes one line of a sign, as typing does. */
	static void sign(AbstractSignEditScreen s, int line, String text) { try { field(AbstractSignEditScreen.class, "line").setInt(s, line); method(AbstractSignEditScreen.class, "setMessage", String.class).invoke(s, text); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** Chooses a trade, as a click on it does. */
	static void trade(MerchantScreen s, int at) { try { field(MerchantScreen.class, "shopItem").setInt(s, at); method(MerchantScreen.class, "postButtonClick").invoke(s); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** The slot under the mouse, or null. */
	static Slot under(AbstractContainerScreen<?> s, double x, double y) { try { return (Slot) method(AbstractContainerScreen.class, "getHoveredSlot", double.class, double.class).invoke(s, x, y); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); } }
	/** The commands the server told this client about. */
	static CommandDispatcher<?> commands() { return Minecraft.getInstance().getConnection().getCommands(); }
	/** A button that goes through several values, and the value it shows. */
	static boolean choice(AbstractWidget w) { return w instanceof CycleButton<?>; }
	static Object chosen(AbstractWidget w) { return ((CycleButton<?>) w).getValue(); }
	/** Every piece of a text with its own look, in order. */
	static void pieces(Component c, BiConsumer<Style, String> each) { c.visit((style, text) -> { each.accept(style, text); return Optional.empty(); }, Style.EMPTY); }
	static boolean shown(AbstractWidget w) { return w.visible; }
	private static Field field(Class<?> c, String n) throws ReflectiveOperationException { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; }
	private static Method method(Class<?> c, String n, Class<?>... a) throws ReflectiveOperationException { Method m = c.getDeclaredMethod(n, a); m.setAccessible(true); return m; }
	private McShop() { }
}
