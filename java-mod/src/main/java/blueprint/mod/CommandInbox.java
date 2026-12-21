package blueprint.mod;

import blueprint.mod.shop.Shopper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * Local command inbox and mod controls. While a world or server is loaded, complete lines appended to
 * config/blueprintmod/commands.txt are handled:
 *   /command ...                       -> slash command through the player's own connection
 *   chat text...                       -> public chat
 *   @shop balance                      -> check balance with the mod's Shopper code
 *   @shop find <item_id> <count> [cap] -> look up prices with the mod's Shop/Shopper code
 *   @shop buy <item_id> <count> [cap]  -> look up and buy with the mod's Shop/Shopper code
 *   @shop status / @status             -> write current mod state into replies.log
 *   @screen / @close                   -> describe or close the open screen
 *   @printer stop                      -> stop the Printer
 * Empty lines and lines starting with # are ignored. Replies are written to config/blueprintmod/replies.log.
 * Only local files are used; there is no network listener. Server permissions still apply.
 */
public final class CommandInbox {
	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod"), INBOX = DIR.resolve("commands.txt"), REPLIES = DIR.resolve("replies.log");
	private static final String HEADER = "# Blueprint Mod command inbox. Lines appended while in a world:\n# /command ...  -> sent as a slash command\n# chat text...  -> sent as public chat\n# @shop balance | @shop find <id> <count> [cap] | @shop buy <id> <count> [cap] | @shop status | @status | @screen | @close | @printer stop\n# Empty lines and lines starting with # are ignored. Append lines with a newline; do not rewrite old lines.\n";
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
				if (!line.isEmpty() && !line.startsWith("#")) { if (line.startsWith("@")) action(mc, line); else send(mc, line); }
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
			} else reply("! ignored (start with /, chat or @): " + line);
		} catch (RuntimeException e) { reply("! failed: " + e.getMessage()); }
	}

	private static void action(Minecraft mc, String line) {
		String[] a = line.substring(1).trim().split("\\s+");
		String cmd = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
		try {
			switch (cmd) {
				case "status" -> reply(status(mc));
				case "screen" -> reply(screen(mc));
				case "bag" -> reply(bag(mc, a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : ""));
				case "around" -> { int r = 8; if (a.length > 1) try { r = Integer.parseInt(a[1]); } catch (NumberFormatException e) { reply("! around radius must be a whole number"); return; } reply(around(mc, r)); }
				case "close" -> {
					Screen s = mc.gui.screen();
					if (s != null) { if (s instanceof AbstractContainerScreen<?> && mc.player != null) mc.player.closeContainer(); else mc.gui.setScreen(null); }
					reply("screen closed");
				}
				case "balance" -> { boolean ok = BlueprintMod.shop.remoteBalance(); reply(ok ? "shop balance started" : "shop balance failed: " + status(mc)); }
				case "shop" -> shop(mc, a);
				case "printer" -> {
					if (a.length > 1 && a[1].equalsIgnoreCase("stop")) { BlueprintMod.printer.stop("remote stop"); reply("printer stopped: " + BlueprintMod.printer.status); }
					else reply("printer=" + BlueprintMod.printer.status);
				}
				default -> reply("! unknown @ action: " + cmd);
			}
		} catch (Throwable t) { reply("! @ action failed: " + t); }
	}

	private static void shop(Minecraft mc, String[] a) {
		String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "status";
		if (what.equals("status")) { reply(status(mc)); return; }
		if (what.equals("balance")) { boolean ok = BlueprintMod.shop.remoteBalance(); reply(ok ? "shop balance started" : "shop balance failed: " + status(mc)); return; }
		if (!what.equals("find") && !what.equals("buy")) { reply("! usage @shop find|buy <item_id> <count> [cap] | @shop balance | @shop status"); return; }
		if (a.length < 4) { reply("! usage @shop " + what + " <item_id> <count> [cap]"); return; }
		String raw = a[2].toLowerCase(Locale.ROOT), id = raw.contains(":") ? raw : "minecraft:" + raw;
		Identifier key = Identifier.tryParse(id); Item item = key == null ? null : BuiltInRegistries.ITEM.getValue(key);
		if (item == null || item == Items.AIR || !BuiltInRegistries.ITEM.containsKey(key)) { reply("! unknown item: " + a[2]); return; }
		int need; try { need = Integer.parseInt(a[3]); if (need <= 0) throw new NumberFormatException(); } catch (NumberFormatException e) { reply("! count must be a positive whole number"); return; }
		double cap; try { cap = a.length > 4 ? Double.parseDouble(a[4]) : 10_000; } catch (NumberFormatException e) { reply("! cap must be a number"); return; }
		if (cap <= 0 || Double.isNaN(cap) || Double.isInfinite(cap)) { reply("! cap must be a positive finite number"); return; }
		String name = new ItemStack(item).getHoverName().getString();
		List<Shopper.Wish> wishes = List.of(new Shopper.Wish(BuiltInRegistries.ITEM.getKey(item).toString(), name, need));
		boolean ok = BlueprintMod.shop.remote(wishes, what.equals("buy"), cap);
		reply(ok ? ("shop " + what + " started: " + name + " x" + need + ", cap " + Shopper.money(cap)) : ("shop " + what + " failed: " + status(mc)));
	}

	private static String screen(Minecraft mc) {
		Screen s = mc.gui.screen(); if (s == null) return "screen: none";
		StringBuilder b = new StringBuilder("screen: ").append(s.getClass().getSimpleName()).append(" \"").append(s.getTitle().getString()).append("\"");
		if (s instanceof AbstractContainerScreen<?> c) {
			int n = 0;
			for (var sl : c.getMenu().slots) { if (sl.getItem().isEmpty()) continue; b.append(" | ").append(sl.index).append(": ").append(sl.getItem().getHoverName().getString()).append(" x").append(sl.getItem().getCount()); if (++n >= 24) break; }
		}
		return b.toString();
	}

	private static String bag(Minecraft mc, String filter) {
		if (mc.player == null) return "bag: no player";
		StringBuilder b = new StringBuilder("bag:");
		for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
			if (s.isEmpty()) continue;
			String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); if (!filter.isEmpty() && !id.contains(filter)) continue;
			String patch = s.getComponentsPatch().toString(); if (patch.length() > 180) patch = patch.substring(0, 180) + "...";
			b.append(" | ").append(id).append(" x").append(s.getCount()).append(" \"").append(s.getHoverName().getString()).append("\" ").append(patch);
		}
		return b.toString();
	}

	private static String around(Minecraft mc, int r) {
		if (mc.player == null || mc.level == null) return "around: no world";
		r = Math.clamp(r, 2, 24); BlockPos c = mc.player.blockPosition(); Map<String, Integer> counts = new TreeMap<>();
		for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -4, -r), c.offset(r, 5, r))) {
			var s = mc.level.getBlockState(p); if (s.isAir()) continue;
			String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString().replace("minecraft:", ""); counts.merge(id, 1, Integer::sum);
		}
		List<Map.Entry<String, Integer>> top = new ArrayList<>(counts.entrySet()); top.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
		StringBuilder b = new StringBuilder("around r=" + r + " pos=" + c.toShortString());
		b.append(" feet=").append(mc.level.getBlockState(c).getBlock().getName().getString()).append(" below=").append(mc.level.getBlockState(c.below()).getBlock().getName().getString()).append(" head=").append(mc.level.getBlockState(c.above()).getBlock().getName().getString());
		b.append(" | blocks:"); int n = 0; for (var e : top) { if (n++ >= 20) break; b.append(" ").append(e.getKey()).append(" x").append(e.getValue()); }
		List<String> ents = new ArrayList<>();
		for (Entity e : mc.level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(12), e -> e != mc.player && e.isAlive())) {
			if (ents.size() >= 12) break;
			ents.add(e.getClass().getSimpleName() + "(" + e.getName().getString() + ") at " + e.blockPosition().toShortString() + " d=" + String.format(Locale.ROOT, "%.1f", Math.sqrt(e.distanceToSqr(mc.player))));
		}
		if (!ents.isEmpty()) b.append(" | nearby: ").append(String.join(", ", ents));
		return b.toString();
	}

	private static String status(Minecraft mc) {
		var here = BlueprintMod.permission.here(); Shop sh = BlueprintMod.shop;
		String ans = sh == null ? "" : String.join(" / ", sh.answer), list = sh == null ? "[]" : sh.list().toString();
		return "player=" + (mc.player == null ? "none" : mc.player.getName().getString()) + " place=" + (here == null ? "unknown" : here.id()) + " pos=" + (mc.player == null ? "-" : mc.player.blockPosition().toShortString()) + " | printer=" + BlueprintMod.printer.status + " | screen=" + screen(mc) + " | shop.answer=" + (ans.isEmpty() ? "(none)" : ans) + " | shop.list=" + list;
	}
}
