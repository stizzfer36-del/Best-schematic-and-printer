package blueprint.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.server.permissions.Permissions;

/**
 * Is this the player's own place? Single-player, a world he opened to others himself, or a server that told this client that the account is an operator (gamemaster or higher).
 * For things that must not run anywhere else: the small mistakes on purpose, and fighting. The permission tick, Start and Stop stay on top of it. No setting and no file changes the answer.
 * Ask before every single action and keep nothing: the server sends the level on joining, after every death or change of world, and whenever it changes (entity events 24 to 28 for the own player),
 * and a new player object starts without any. So "not told yet" and "no operator" look the same here, and both mean no.
 */
public final class OwnPlace {
	private OwnPlace() { }
	/** Null when it is his own place, otherwise the reason why not. Game thread, or the worker while the game thread waits for it. */
	public static String why() {
		Minecraft mc = Minecraft.getInstance(); if (mc.level == null || mc.player == null || mc.getConnection() == null) return "no world is open";
		if (mc.hasSingleplayerServer()) return null;
		return mc.player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) ? null : "only in your own world, or on a server where you are an operator";
	}
	public static boolean yes() { return why() == null; }
}
