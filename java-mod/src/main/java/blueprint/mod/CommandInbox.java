package blueprint.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Local command inbox. While a world or server is loaded, complete lines appended to
 * config/blueprintmod/commands.txt are sent through the player's own connection:
 *   /command ...  -> slash command (without the leading /)
 *   chat text...  -> public chat
 * Empty lines and lines starting with # are ignored. Server replies are written to config/blueprintmod/replies.log.
 * Only local files are used; there is no network listener. Server permissions still apply.
 */
public final class CommandInbox {
	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod"), INBOX = DIR.resolve("commands.txt"), REPLIES = DIR.resolve("replies.log");
	private static final String HEADER = "# Blueprint Mod command inbox. Lines appended while in a world:\n# /command ...  -> sent as a slash command\n# chat text...  -> sent as public chat\n# Empty lines and lines starting with # are ignored. Append lines with a newline; do not rewrite old lines.\n";
	private static long offset = -1; private static int errors; private static boolean registered;

	private CommandInbox() {}

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { if (Minecraft.getInstance().level != null) reply(m.getString()); });
	}

	private static void reply(String text) {
		if (text == null || text.isBlank()) return;
		try {
			Files.createDirectories(DIR);
			Files.writeString(REPLIES, Instant.now() + " " + text.replace("\r", "") + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) { if (errors++ % 200 == 0) BlueprintMod.LOG.warn("command inbox reply log: {}", e.getMessage()); }
	}

	static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null || mc.getConnection() == null) { offset = -1; return; }
		try {
			Files.createDirectories(DIR);
			if (offset < 0) { // start after what was already in the file when this world was joined
				if (!Files.exists(INBOX)) Files.writeString(INBOX, HEADER, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				offset = Files.size(INBOX); return;
			}
			if (!Files.exists(INBOX)) { Files.writeString(INBOX, HEADER, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.WRITE); offset = Files.size(INBOX); return; }
			long size = Files.size(INBOX); if (size < offset) offset = 0; // truncated or replaced: read the new content
			if (size == offset) return;
			byte[] all = Files.readAllBytes(INBOX); int from = (int) Math.min(offset, all.length), sent = 0;
			for (int i = from; i < all.length && sent < 16; i++) {
				if (all[i] != '\n') continue;
				int end = i; if (end > from && all[end - 1] == '\r') end--;
				String line = new String(all, from, end - from, StandardCharsets.UTF_8).trim();
				from = i + 1; sent++;
				if (!line.isEmpty() && !line.startsWith("#")) send(mc, line);
			}
			offset = from;
		} catch (IOException e) { if (errors++ % 200 == 0) BlueprintMod.LOG.warn("command inbox: {}", e.getMessage()); }
		catch (RuntimeException e) { if (errors++ % 200 == 0) BlueprintMod.LOG.warn("command inbox failed", e); }
	}

	private static void send(Minecraft mc, String line) {
		try {
			if (line.startsWith("/")) {
				String c = line.substring(1).trim(); if (c.isEmpty()) return;
				reply("> /" + c); mc.getConnection().sendCommand(c);
			} else if (line.startsWith("chat ")) {
				String c = line.substring(5).trim(); if (c.isEmpty()) return;
				reply("> chat " + c); mc.getConnection().sendChat(c);
			} else reply("! ignored (start with / or chat ): " + line);
		} catch (RuntimeException e) { reply("! failed: " + e.getMessage()); }
	}
}
