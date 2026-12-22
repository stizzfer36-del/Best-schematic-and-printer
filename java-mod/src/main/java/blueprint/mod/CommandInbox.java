package blueprint.mod;

import blueprint.mod.core.market.OrderBook;
import blueprint.mod.shop.Shopper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ContainerInput;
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
 *   @orders [forget <item_id>]         -> orders that are out; forget: the player took them back himself
 *   @screen / @close                   -> describe or close the open screen
 *   @printer stop                      -> stop the Printer
 *   @site compare [radius] | @site list | @site use <number> | @site ground
 *                                      -> the best place for the loaded blueprint, put it there, dig the ground out of its way
 *   @repair [extras]                   -> take wrong blocks out and put in what is missing; extras: also what stands in the blueprint's air
 *   @supply sort                       -> carry what is fetched often into marked chests nearer to the work, when that saves more walking than it costs
 *   @plan start [money] | next | why | stop
 *   @farm check | parts [seconds] | trace <x y z> [x y z] | scale [item] [cost of one more] | list
 *                                      -> what the finished farm of the loaded blueprint gives, whether it moves, where items get stuck, whether one more pays
 *   @api state|seen [block_id] [n]|skills|ledger [hours]|income [hours]|reserve|events [n]|tasks|prices|resale <item_id>|places|blueprint
 *                                      -> what the mod knows, for a program outside: one line "api <word> <JSON>"; reads only
 * Empty lines and lines starting with # are ignored. Replies are written to config/blueprintmod/replies.log.
 * Only local files are used; there is no network listener. Server permissions still apply.
 */
public final class CommandInbox {
	static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod"), INBOX = DIR.resolve("commands.txt"), REPLIES = DIR.resolve("replies.log");
	private static final String HEADER = "# Blueprint Mod command inbox. Lines appended while in a world:\n# /command ...  -> sent as a slash command\n# chat text...  -> sent as public chat\n# @shop balance | @shop find <id> <count> [cap] | @shop buy <id> <count> [cap] | @shop status | @status | @screen | @close | @printer stop\n# @site compare [radius] | @site list | @site use <number> | @site ground | @repair [extras] | @supply sort | @plan start [money]|next|why|stop | @farm check|parts [seconds]|trace <x y z> [x y z]|scale [item] [cost]|list\n# @api state|seen [block_id] [n]|skills|ledger [hours]|income [hours]|reserve|events [n]|tasks|prices <item_id>|places|blueprint -> one line of JSON\n# Empty lines and lines starting with # are ignored. Append lines with a newline; do not rewrite old lines.\n";
	private static long offset = -1; private static int errors; private static boolean registered;

	private CommandInbox() {}

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { if (Minecraft.getInstance().level != null && BlueprintMod.permission.allowed() && !overlay) reply("chat| " + m.getString().replace("\n", " ")); }); // marked: what others write is no answer of the mod
	}

	static void log(String s) { reply(s); }

	private static void reply(String text) {
		if (text == null || text.isBlank()) return;
		try {
			Files.createDirectories(DIR);
			Files.writeString(REPLIES, Instant.now() + " " + text.replace("\r", "") + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) { if (errors++ % 200 == 0) BlueprintMod.LOG.warn("command inbox reply log: {}", e.getMessage()); }
	}

	static void discardPending(){ offset=-1; }
    static void tick(Minecraft mc) {
		if (!BlueprintMod.permission.allowed() || mc.player == null || mc.level == null || mc.getConnection() == null) { offset = -1; return; }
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
				from = i + 1; sent++; offset=from;
				if (!line.isEmpty() && !line.startsWith("#")) { if (line.startsWith("@")) action(mc, line); else send(mc, line); }
                if(offset<0){offset=from;return;} // the line stopped everything: what stands behind it was written after the stop and comes next tick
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
				case "screen" -> reply(ScreenControl.dump(mc));
				case "set" -> {
					int sp = line.indexOf(' '); String val = sp < 0 ? "" : line.substring(sp + 1);
					boolean ok = ScreenControl.setText(mc.gui.screen(), val); reply(ok ? ("set text field to \"" + val + "\"") : "! no text field on " + ScreenControl.dump(mc));
				}
				case "bag" -> reply(bag(mc, a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : ""));
				case "around" -> { int r = 8; if (a.length > 1) try { r = Integer.parseInt(a[1]); } catch (NumberFormatException e) { reply("! around radius must be a whole number"); return; } reply(around(mc, r)); }
				case "blocks" -> {
					int r = 5; if (a.length > 1) try { r = Integer.parseInt(a[1]); } catch (NumberFormatException e) { reply("! blocks radius must be a whole number"); return; }
					if (mc.player == null || mc.level == null) { reply("blocks: no world"); return; }
					r = Math.clamp(r, 1, 12); BlockPos c = mc.player.blockPosition(); StringBuilder sb = new StringBuilder("blocks r=" + r + " at " + c.toShortString() + ":");
					int n = 0;
					for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -3, -r), c.offset(r, 4, r))) {
						var st = mc.level.getBlockState(p); if (st.isAir() || !st.getFluidState().isEmpty()) continue;
						if (n++ >= 100) { sb.append(" ..."); break; }
						sb.append(" | ").append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ()).append(' ').append(st.getBlock().getName().getString());
					}
					reply(sb.toString());
				}
				case "close" -> {
					Screen s = mc.gui.screen();
					if (s != null) { if (s instanceof AbstractContainerScreen<?> && mc.player != null) mc.player.closeContainer(); else mc.gui.setScreen(null); }
					reply("screen closed -> " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString()));
				}
				case "closeall" -> {
					Screen s = mc.gui.screen(); int n = 0;
					while (s != null && n++ < 8) { if (s instanceof AbstractContainerScreen<?> && mc.player != null) mc.player.closeContainer(); else mc.gui.setScreen(null); s = mc.gui.screen(); }
					reply("closed screens, now " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString()));
				}
				case "balance" -> { boolean ok = BlueprintMod.shop.remoteBalance(); reply(ok ? "shop balance started" : "shop balance failed: " + status(mc)); }
				case "shop" -> shop(mc, a);
				case "click" -> click(mc, a, ContainerInput.PICKUP);
				case "quick" -> click(mc, a, ContainerInput.QUICK_MOVE);
				case "btn" -> btn(mc, line.substring(Math.min(line.length(), line.indexOf(' ') + 1)).trim());
				case "order" -> {
					// @order <amount> <price> <item name...>
					if (a.length < 4) { reply("! usage @order <amount> <price> <item name>"); return; }
					int amt; double pr;
					try { amt = Integer.parseInt(a[1]); pr = Double.parseDouble(a[2]); } catch (NumberFormatException e) { reply("! order amount/price must be numbers"); return; }
					if (amt <= 0 || !Double.isFinite(pr) || pr <= 0 || pr >= Long.MAX_VALUE || Double.parseDouble(Sell.plain(pr))!=pr) { reply("! order amount and price must be positive with at most two price decimals"); return; }
					String[] p4 = line.substring(1).trim().split("\\s+", 4);
					if (p4.length < 4) { reply("! usage @order <amount> <price> <item name>"); return; }
					String nm = p4[3].trim();
					if(BlueprintMod.busy()){reply("! another job is active");return;} MarketActions.order(nm, amt, pr, true); reply("order dialog workflow started: " + nm + " x" + amt + " @" + pr);
				}
				case "orders" -> {
					// @orders [forget <item_id>]: what is out in this world; forget: the player took it back himself
					long now = System.currentTimeMillis(); OrderBook b = Shop.book.get();
					if (a.length > 2 && a[1].equalsIgnoreCase("forget")) { String id = a[2].contains(":") ? a[2] : "minecraft:" + a[2]; reply(b.forget(null, id, now) + " orders for " + id + " are not waited for any more"); return; }
					StringBuilder l = new StringBuilder("orders out: " + b.standing().size());
					for (OrderBook.Order o : b.standing()) l.append(" | ").append(b.flagged(null, now).contains(o) ? "! " + OrderBook.say(o, o.item, now) : o.got + " of " + o.n + " " + o.item + " came");
					reply(l.toString());
				}
				case "ahlist" -> {
					// @ahlist <price> <item_id_or_name>
					if (a.length < 3) { reply("! usage @ahlist <price> <item_id_or_name>"); return; }
					double pr; try { pr = Double.parseDouble(a[1]); } catch (NumberFormatException e) { reply("! price must be a number"); return; }
					if (!Double.isFinite(pr) || pr <= 0 || pr >= Long.MAX_VALUE || Double.parseDouble(Sell.plain(pr))!=pr) { reply("! price must be positive with at most two decimals"); return; }
					String raw = a[2].toLowerCase(Locale.ROOT), id = raw.contains(":") ? raw : "minecraft:" + raw;
					Identifier key = Identifier.tryParse(id); if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) { reply("! unknown item: " + a[2]); return; }
					if(BlueprintMod.busy()){reply("! another job is active");return;} MarketActions.ahList(id, pr); reply("AH GUI listing workflow started: " + id + " @" + pr);
				}
				case "commands" -> reply(commandTree());
				case "diag" -> reply(WorkflowPlugins.diagnose(mc) + (Workflow.active() ? " | " + Workflow.diagnose(mc) : ""));
				case "repair" -> begun(mc, "repair", () -> BlueprintMod.printer.repair(BlueprintMod.placement, a.length > 1 && a[1].equalsIgnoreCase("extras")));
				case "farm" -> farm(mc, a);
				case "supply" -> {
					if (a.length < 2 || !a[1].equalsIgnoreCase("sort")) reply("! usage @supply sort");
					else if (BlueprintMod.busy()) reply("! supply sort: another job is active");
					else if (mc.gui.screen() != null) reply("! supply sort: a screen is open");
					else if (BlueprintMod.printer.supplies.size() < 2) reply("! supply sort: mark at least two chests first");
					else reply(Sorting.start(true) ? "supply sort started" : "! supply sort did not start: " + BlueprintMod.printer.status);
				}
				case "plan" -> plan(mc, a);
				case "site" -> { if (a.length > 1) { site(mc, a); return; } SiteCheck.Result r = SiteCheck.check(mc, BlueprintMod.placement, mc.player == null ? 0 : mc.player.blockPosition().getY()); reply("site ok=" + r.ok() + " why=" + r.why() + " originDy=" + r.originDy() + " standable=" + r.standable() + " loaded=" + r.loaded()); }
				case "workflow" -> {
					String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "status";
					if (sub.equals("start") || sub.equals("resume")) reply(WorkflowPlugins.startOrResume() ? "workflow started: " + WorkflowPlugins.statusLine() : "workflow did not start: " + WorkflowPlugins.statusLine());
					else if (sub.equals("stop")) { BlueprintMod.stopAll("console stop"); reply("workflow stopped: " + WorkflowPlugins.statusLine()); }
					else if (sub.equals("plugins") || sub.equals("list")) reply(WorkflowPlugins.pluginList());
					else if (sub.equals("reload")) reply(WorkflowPlugins.reload());
					else if (sub.equals("use")) {
						if (a.length < 3) { reply("! usage @workflow use <plugin id>"); return; }
						if (WorkflowPlugins.active()) { reply("! stop the active workflow first"); return; }
						reply(WorkflowPlugins.selectById(a[2]) ? "selected workflow plugin " + a[2] + " (next Start uses it)" : "! no such plugin: " + a[2] + " | " + WorkflowPlugins.pluginList());
					}
					else reply(WorkflowPlugins.statusLine() + " | " + WorkflowPlugins.statusText());
				}
				case "printer" -> {
					String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "status";
					if (sub.equals("stop")) { BlueprintMod.stopAll("remote stop"); reply("printer stopped: " + BlueprintMod.printer.status); }
					else if (sub.equals("status")) reply("printer=" + BlueprintMod.printer.status);
					else reply("printer=" + BlueprintMod.printer.status);
				}
				case "api" -> api(mc, a);
				default -> reply("! unknown @ action: " + cmd);
			}
		} catch (Throwable t) { reply("! @ action failed: " + t); }
	}

	/** Starts an errand, with the same gates as the menu's button. */
	private static void begun(Minecraft mc, String what, java.util.function.BooleanSupplier start) {
		if (BlueprintMod.placement == null) { reply("! " + what + ": no blueprint is loaded"); return; }
		if (BlueprintMod.busy()) { reply("! " + what + ": another job is active"); return; }
		if (mc.gui.screen() != null) { reply("! " + what + ": a screen is open"); return; }
		reply(start.getAsBoolean() ? what + " started" : "! " + what + " did not start: " + BlueprintMod.printer.status);
	}
	private static void site(Minecraft mc, String[] a) {
		switch (a[1].toLowerCase(Locale.ROOT)) {
			case "compare" -> { int r = whole(a, 2, Plot.RADIUS, 96); begun(mc, "site compare", () -> Plot.compare(BlueprintMod.placement, r)); }
			case "list" -> reply("site: " + String.join(" | ", Plot.lines()));
			case "use" -> { int n = whole(a, 2, 1, 99); reply(BlueprintMod.busy() ? "! site use: another job is active" : "site: " + Plot.use(n)); }
			case "ground" -> begun(mc, "site ground", () -> BlueprintMod.printer.prepare(BlueprintMod.placement));
			default -> reply("! usage @site | @site compare [radius] | @site list | @site use <number> | @site ground");
		}
	}
	private static BlockPos place(String[] a, int i) { return a.length < i + 3 ? null : new BlockPos(Integer.parseInt(a[i]), Integer.parseInt(a[i + 1]), Integer.parseInt(a[i + 2])); }
	/** The top planner. The money is the most it may take of the player's own. */
	private static void plan(Minecraft mc, String[] a) {
		String no = null;
		switch (a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "why") {
			case "start" -> no = Directing.start(mc, a.length > 2 ? Double.parseDouble(a[2]) : 0);
			case "next" -> no = Directing.next(mc);
			case "stop" -> Directing.stop(mc);
			case "why" -> reply("plan: " + String.join(" | ", Directing.why(mc)));
			default -> no = "usage @plan start [money] | next | why | stop";
		}
		if (no != null) reply("! plan: " + no);
	}
	private static void farm(Minecraft mc, String[] a) {
		Placement p = BlueprintMod.placement;
		switch (a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "") {
			case "check" -> begun(mc, "farm check", () -> BlueprintMod.printer.tryOut(p));
			case "parts" -> { int s = ApiKit.in(whole(a, 2, 120, 900), 20, 900, "seconds"); begun(mc, "farm parts", () -> BlueprintMod.printer.tryParts(p, s)); }
			case "trace" -> {
				BlockPos from = place(a, 2), to = place(a, 5);
				if (from == null) { reply("! usage @farm trace <x y z> [x y z]"); return; }
				begun(mc, "farm trace", () -> BlueprintMod.printer.follow(p, from, to));
			}
			case "scale" -> reply("farm: " + Commission.scale(p, a.length > 2 ? ApiKit.id(ApiKit.item(a[2])) : "", a.length > 3 ? Double.parseDouble(a[3]) : Double.NaN, Commission.AWAY).text());
			case "list" -> reply("farms: " + String.join(" | ", Commission.known()));
			default -> reply("! usage @farm check | parts [seconds] | trace <x y z> [x y z] | scale [item] [cost] | list");
		}
	}

	private static ApiContext reads; private static ApiWorld seen; private static ApiMe me; private static ApiMarket market; private static ApiBlueprint plan; private static ApiMemory memory;
	/** The same reads as a plugin has between errands, as one line of JSON. Nothing here acts. */
	private static void api(Minecraft mc, String[] a) {
		if (reads == null) {
			reads = new ApiContext("command inbox", null, () -> false); seen = new ApiWorld(reads); me = new ApiMe(reads); market = new ApiMarket(reads, () -> { });
			plan = new ApiBlueprint(reads); memory = new ApiMemory(reads);
		}
		String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "state", arg = a.length > 2 ? a[2] : "";
		Object out;
		switch (what) {
			case "state" -> {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("tick", Mind.now()); m.put("at", me.feet()); m.put("yaw", me.yaw()); m.put("pitch", me.pitch()); m.put("health", me.health()); m.put("hunger", me.hunger()); m.put("mode", me.gameMode());
				m.put("dimension", seen.dimension()); m.put("time", seen.timeOfDay()); m.put("printer", BlueprintMod.printer.status); m.put("doing", BlueprintMod.printer.on() ? BlueprintMod.printer.doing : "");
				m.put("workflow", WorkflowPlugins.statusLine()); m.put("queue", Tasks.status); m.put("danger", me.danger()); m.put("bag", BlueprintAccounting.bag(mc));
				out = m;
			}
			case "seen" -> { int n = whole(a, 3, 50, 256); out = arg.isEmpty() ? seen.tally(32) : seen.find(arg, n).stream().map(b -> List.of(b.at().x(), b.at().y(), b.at().z(), b.state())).toList(); }
			case "skills" -> out = memory.skills();
			case "ledger" -> out = memory.books(arg.isEmpty() ? 0 : System.currentTimeMillis() - whole(a, 2, 24, 87_600) * 3_600_000L);
			case "income" -> out = blueprint.mod.core.market.Income.text(blueprint.mod.core.market.Income.of(Mind.ledger.all(), arg.isEmpty() ? 0 : System.currentTimeMillis() - whole(a, 2, 24, 87_600) * 3_600_000L, Mind.meter, Mind.demand), 20);
			case "reserve" -> out = Mind.reserve.all();
			case "events" -> out = ApiRun.recentEvents(whole(a, 2, 50, 512));
			case "tasks" -> out = ApiRun.queue();
			case "prices" -> { if (arg.isEmpty()) { reply("! usage @api prices <item_id>"); return; } out = market.price(arg); if (out == null) { reply("! no price of " + arg + (market.pricesReady() ? " was seen on a page yet" : " yet: the pages are being read, ask again")); return; } }
			case "resale" -> { if (arg.isEmpty()) { reply("! usage @api resale <item_id>"); return; } out = market.resale(arg); if (out == null) { reply("! " + arg + " was not seen on a page yet, or the pages are still being read"); return; } }
			case "places" -> out = memory.places();
			case "blueprint" -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("loaded", plan.loaded()); m.put("progress", plan.progress()); m.put("lacking", plan.lacking()); m.put("seconds", plan.estimateSeconds()); out = m; }
			default -> { reply("! usage @api state|seen [block_id] [n]|skills|ledger [hours]|income [hours]|reserve|events [n]|tasks|prices|resale <item_id>|places|blueprint"); return; }
		}
		reply("api " + what + " " + blueprint.mod.core.Disk.GSON.toJson(out));
	}
	/** A number from 1 to most in this place of the line, or the usual one when there is none. */
	private static int whole(String[] a, int i, int usual, int most) { return a.length > i ? ApiKit.in(Integer.parseInt(a[i]), 1, most, "the number") : usual; }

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
		// what the loaded build needs counts on its limit; while it is still being counted it is taken to need it
		var missing = BlueprintMod.placement == null ? Map.<String, Integer>of() : ApiBlueprint.need(mc); boolean build = missing == null || missing.containsKey(wishes.getFirst().id());
		boolean ok = BlueprintMod.shop.remote(wishes, what.equals("buy"), cap, build);
		reply(ok ? ("shop " + what + " started: " + name + " x" + need + ", cap " + Shopper.money(cap) + (build && what.equals("buy") ? ", counted on the limit of this build" : "")) : ("shop " + what + " failed: " + status(mc)));
	}

	private static void click(Minecraft mc, String[] a, ContainerInput mode) {
		if (mc.player == null) { reply("click: no player"); return; }
		if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> c)) { reply("click: no container screen open (" + screen(mc) + ")"); return; }
		if (a.length < 2) { reply("! usage @click <slot> [button] | @quick <slot>"); return; }
		int slot; try { slot = Integer.parseInt(a[1]); } catch (NumberFormatException e) { reply("! slot must be a number"); return; }
		int button = 0; if (a.length > 2) try { button = Integer.parseInt(a[2]); } catch (NumberFormatException ignored) { }
		if (slot < 0 || slot >= c.getMenu().slots.size()) { reply("! slot out of range 0.." + (c.getMenu().slots.size() - 1)); return; }
		int id = c.getMenu().containerId, b = button;
		mc.gameMode.handleContainerInput(id, slot, b, mode, mc.player);
		reply("click " + mode + " slot " + slot + (mode == ContainerInput.PICKUP ? " button " + button : ""));
	}

	private static void collectWidgets(Collection<? extends GuiEventListener> in, List<AbstractWidget> out) {
		for (GuiEventListener g : in) {
			if (g instanceof ContainerEventHandler c && !(g instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>)) collectWidgets(c.children(), out);
			else if (g instanceof AbstractWidget w) out.add(w);
		}
	}
	private static void widgetMouse(AbstractWidget w, double across) {
		var e = new MouseButtonEvent(w.getX() + across, w.getY() + w.getHeight() / 2.0, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
		w.mouseClicked(e, false); w.mouseReleased(e);
	}
	private static void btn(Minecraft mc, String labelNeedle) {
		Screen s = mc.gui.screen(); if (s == null) { reply("btn: no screen"); return; }
		List<AbstractWidget> all = new ArrayList<>(); collectWidgets(s.children(), all);
		String needle = labelNeedle.toLowerCase(Locale.ROOT);
		for (AbstractWidget w : all) {
			String txt = w.getMessage().getString().trim();
			if (needle.isEmpty() || txt.toLowerCase(Locale.ROOT).contains(needle)) { widgetMouse(w, Math.min(10, w.getWidth() / 2.0)); reply("clicked button \"" + txt + "\""); return; }
		}
		reply("! no button matching \"" + labelNeedle + "\" on " + screen(mc));
	}

	private static String screen(Minecraft mc) {
		Screen s = mc.gui.screen(); if (s == null) return "screen: none";
		StringBuilder b = new StringBuilder("screen: ").append(s.getClass().getSimpleName()).append(" \"").append(s.getTitle().getString()).append("\"");
		if (s instanceof AbstractContainerScreen<?> c) {
			int n = 0;
			for (var sl : c.getMenu().slots) { if (sl.getItem().isEmpty()) continue; b.append(" | ").append(sl.index).append(": ").append(sl.getItem().getHoverName().getString()).append(" x").append(sl.getItem().getCount()); if (++n >= 80) break; }
			b.append(" | cursor=").append(c.getMenu().getCarried().isEmpty() ? "empty" : c.getMenu().getCarried().getHoverName().getString() + " x" + c.getMenu().getCarried().getCount());
		}
		return b.toString();
	}

	private static String commandTree() {
		try {
			var root = McShop.commands().getRoot(); List<String> out = new ArrayList<>();
			for (var n : root.getChildren()) {
				StringBuilder b = new StringBuilder(n.getName());
				List<String> args = new ArrayList<>();
				for (var c : n.getChildren()) if (c instanceof com.mojang.brigadier.tree.LiteralCommandNode<?>) args.add(c.getName()); else args.add("<" + c.getName() + ">");
				if (!args.isEmpty()) b.append(" [").append(String.join(", ", args.stream().limit(24).toList())).append(args.size() > 24 ? ", ..." : "").append("]");
				out.add(b.toString());
			}
			Collections.sort(out);
			return "commands (" + out.size() + "): " + String.join(" | ", out);
		} catch (Throwable t) { return "! commands failed: " + t; }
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
