package blueprint.mod;

import com.mojang.brigadier.CommandDispatcher;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.*;

/** What the practice shop does on the test server and what is written differently in some game versions. 26.4: one list for telling and one for running. */
final class McServer {
	/** The game's own commands and some more. */
	static Commands commands(ServerPlayer p, Consumer<CommandDispatcher<CommandSourceStack>> more) { return new Commands(d -> { Commands.registerVanillaCommands(d, Commands.CommandSelection.INTEGRATED, Commands.createValidationContext()); more.accept(d); }); }
	private static final List<String> KEPT = List.of("suggestionBox", "parseBox");
	/** What a set of commands consists of, to put it back later. */
	static Object[] parts(Commands c) { try { Object[] r = new Object[KEPT.size()]; for (int i = 0; i < r.length; i++) { var f = Commands.class.getDeclaredField(KEPT.get(i)); f.setAccessible(true); r[i] = f.get(c); } return r; } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	static void parts(Commands c, Object... to) { try { for (int i = 0; i < to.length; i++) { var f = Commands.class.getDeclaredField(KEPT.get(i)); f.setAccessible(true); f.set(c, to[i]); } } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	/** The player is told about some commands, and all of them work. */
	static void tell(Commands c, Commands told, Commands all, ServerPlayer p) { parts(c, parts(told)[0], parts(all)[1]); c.sendCommands(p); }
	static List<String> sign(SignBlockEntity s) { return s.getText(SignTextSlot.FRONT).getMessages(false).stream().map(Component::getString).toList(); }
	static void openSign(ServerPlayer p, SignBlockEntity s) { p.openTextEdit(s, SignTextSlot.FRONT); }
	/** Everything that follows a command, as one text. */
	static com.mojang.brigadier.arguments.ArgumentType<String> words() { return net.minecraft.commands.arguments.StringArgument.greedyString(); }
}
