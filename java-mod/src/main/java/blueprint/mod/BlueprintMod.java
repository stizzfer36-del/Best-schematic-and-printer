package blueprint.mod;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.*;

public final class BlueprintMod implements ClientModInitializer {
	public static final Logger LOG = LoggerFactory.getLogger("blueprintmod");
	public static final Ghost ghost = new Ghost();
	private static final HudPanel panel = new HudPanel();
	public static Path dir;
	public static Permission permission;
	public static Printer printer; public static Care care; public static Shop shop;
	public static Placement placement;
	public static KeyMapping menuKey, stopKey, demoKey, repeatKey;
	public static BlockPos cornerA, cornerB;
	/** Start runs after the menu is really gone, because an open menu stops the printer. */
	static boolean busy() { return printer.on() || Tasks.running || WorkflowPlugins.active() || MarketActions.busy(); }
    static void stopAll(String why) {
        Journal.ended(why); // before the queue stops it with words of its own
        workflowStart=begin=watch=quarry=excavate=survive=respawn=mine=mineHome=false; LostGear.forget(); Tasks.soon(null);
        if(Tasks.running)Tasks.pause();
        Directing.hold();
        CommandInbox.discardPending(); MarketActions.cancel(why);
        WorkflowPlugins.stop(why);
        printer.stop(why);
    }
    static boolean workflowStart, begin, watch, quarry, excavate, survive, respawn, mine, mineHome;
	private static Object level;

	@Override public void onInitializeClient() {
		dir = FabricLoader.getInstance().getGameDir().resolve("blueprints");
		try { Files.createDirectories(dir); } catch (java.io.IOException e) { LOG.error("blueprints folder", e); }
		permission = new Permission(FabricLoader.getInstance().getConfigDir().resolve("blueprint-mod.json"));
		care = new Care(FabricLoader.getInstance().getConfigDir().resolve("blueprint-care.json")); printer = new Printer(permission, dir.resolve("logs").resolve("placements.jsonl")); printer.feel.open(FabricLoader.getInstance().getConfigDir().resolve("blueprint-feel.json"));
		var cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("blueprintmod", "main"));
		menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.blueprintmod.menu", InputConstants.KEY_B, cat));
		demoKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.blueprintmod.demo", InputConstants.KEY_F9, cat));
  repeatKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.blueprintmod.repeat", InputConstants.KEY_F10, cat));
  stopKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.blueprintmod.stop", InputConstants.KEY_N, cat));
		for (Path log : List.of(dir.resolve("logs").resolve("placements.jsonl"), dir.resolve("logs").resolve("decisions.jsonl"), FabricLoader.getInstance().getConfigDir().resolve("blueprint-market").resolve("pages.jsonl"), CommandInbox.REPLIES)) // they only ever grow
			try { if (blueprint.mod.core.Disk.trim(log, 64L << 20, 32L << 20)) LOG.info("{}: only the newest half was kept", log.getFileName()); } catch (java.io.IOException e) { LOG.warn("log not shortened", e); }
		Supply.listen(printer); ghost.register(); Market.register(FabricLoader.getInstance().getConfigDir().resolve("blueprint-market")); CommandInbox.register(); Workflow.register(); WorkflowPlugins.register(); MarketActions.register(); Senses.register(); Talk.register();
		shop = printer.shop = new Shop(FabricLoader.getInstance().getConfigDir().resolve("blueprint-shop"), dir.resolve("logs").resolve("decisions.jsonl"), printer); shop.register();
		ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { stopAll("disconnected"); Mind.save(); });
		ClientPlayConnectionEvents.JOIN.register((h, s, mc) -> { WorkflowPlugins.worldChanged(); printer.stop("joined a server"); });
		ClientTickEvents.START_CLIENT_TICK.register(mc -> {
			// A new world object also covers being moved to another server behind the same connection.
			if (mc.level != level) { level = mc.level; workflowStart=false; CommandInbox.discardPending(); MarketActions.cancel("world changed"); WorkflowPlugins.worldChanged(); Journal.ended("the world changed"); Tasks.reset(); printer.stop("the world changed"); begin = watch = quarry = excavate = survive = respawn = mine = mineHome = false; Gather.reset(); printer.digFirst=false; Sight.forget(); Miner.lastHome = null; arrive(mc); }
			while (demoKey.consumeClick()) Demonstration.request(mc,false);
   while (repeatKey.consumeClick()) Demonstration.request(mc,true);
   while (stopKey.consumeClick()) stopAll("Stop key");
			if (respawn && mc.player!=null && mc.player.isAlive() && (mc.player.onGround() || mc.player.isInWater()) && mc.gui.screen()==null && !LostGear.before(mc)){respawn=false;survive=true;}
			if (survive){survive=false;if(mc.gui.screen()==null)printer.survive(placement);}
			while (menuKey.consumeClick()) if (mc.gui.screen() == null && mc.level != null) mc.gui.setScreen(new MenuScreen());
			if (mine) { mine = false; if (mc.gui.screen() == null) printer.mine(); } if (mineHome) { mineHome = false; if (mc.gui.screen() == null) printer.mineHome(); }
			if (quarry) { quarry = false; if (mc.gui.screen() == null) printer.quarry(); } if (excavate) { excavate = false; if (mc.gui.screen() == null) printer.excavate(); } if (begin) { begin = false; if (mc.gui.screen() == null && !busy()) printer.start(placement); }
            if (workflowStart) { workflowStart=false; if(mc.gui.screen()==null)WorkflowPlugins.startOrResume(); } if (watch) { watch = false; if (mc.gui.screen() == null) printer.guard(); }
			if(!permission.allowed() && (WorkflowPlugins.active() || MarketActions.busy() || Tasks.running))stopAll("permission revoked");
            Mind.tick(); Senses.tick(mc); LostGear.tick(mc); WorkflowPlugins.tick(mc); MarketActions.tick(mc); Tasks.tick(mc); Heard.answered(); Talk.hush(mc); printer.tick(mc, true); Talk.hush(mc);
			ghost.tick(mc, mc.player == null ? null : placement); panel.tick(mc);
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> { Heard.sent(mc); printer.tick(mc, false); Talk.tick(mc); Market.tick(mc); CommandInbox.tick(mc); });
		Mc.hud("blueprintmod", "status", g -> {
			Minecraft mc = Minecraft.getInstance(); Heard.frame(); printer.frame(mc); panel.draw(g, mc);
		});
	}

	/** New world or server: printer off, permission looked up for this exact place, unfinished work shown again as a ghost only. */
	private static void arrive(Minecraft mc) {
		placement = null; cornerA = cornerB = null; printer.temporary.clear(); printer.supplies.clear(); permission.arrive(Permission.locate(mc)); printer.status = "off"; Mind.enter(permission.here() == null ? "nowhere" : permission.here().id());
		JsonObject w = permission.work(); if (mc.level == null || w == null) return;
		try {
			for (JsonElement e : w.getAsJsonArray("temporary")) printer.temporary.add(pos(e));
			if (w.has("chests")) for (JsonElement e : w.getAsJsonArray("chests")) printer.supplies.add(pos(e));
			if (!w.has("file")) return;
			Path f = dir.resolve(w.get("file").getAsString()).normalize(); if (!f.startsWith(dir) || !Files.exists(f)) return;
			Placement p = new Placement(Formats.read(f), f, pos(w.get("origin")));
			p.rotation = Rotation.valueOf(w.get("rotation").getAsString()); p.mirror = Mirror.valueOf(w.get("mirror").getAsString());
			p.layers = Placement.Layers.valueOf(w.get("layers").getAsString()); p.layer = w.get("layer").getAsInt(); if (w.has("partA")) { p.partA = pos(w.get("partA")); p.partB = pos(w.get("partB")); }
			if (w.has("hidden")) for (JsonElement e : w.getAsJsonArray("hidden")) if (e.getAsInt() < p.bp.regions.size()) p.hidden.add(e.getAsInt());
			p.update(); placement = p;
		} catch (Exception e) { LOG.warn("Could not restore the last blueprint here", e); }
	}
	private static BlockPos pos(JsonElement e) { JsonArray a = e.getAsJsonArray(); return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()); }
	private static JsonArray arr(BlockPos p) { JsonArray a = new JsonArray(); a.add(p.getX()); a.add(p.getY()); a.add(p.getZ()); return a; }

	static void saveWork() {
		JsonObject o = new JsonObject(); Placement p = placement;
		if (p != null) { o.addProperty("file", p.file.getFileName().toString()); if (p.partA != null && p.partB != null) { o.add("partA", arr(p.partA)); o.add("partB", arr(p.partB)); } o.add("origin", arr(p.origin)); o.addProperty("rotation", p.rotation.name()); o.addProperty("mirror", p.mirror.name()); o.addProperty("layers", p.layers.name()); o.addProperty("layer", p.layer); if (!p.hidden.isEmpty()) { JsonArray h = new JsonArray(); p.hidden.forEach(h::add); o.add("hidden", h); } }
		JsonArray t = new JsonArray(); printer.temporary.forEach(b -> t.add(arr(b))); o.add("temporary", t);
		JsonArray c = new JsonArray(); printer.supplies.forEach(b -> c.add(arr(b))); o.add("chests", c);
		permission.work(o);
	}

	public static List<Path> files() {
		try (var s = Files.list(dir)) { return s.filter(f -> Formats.READ.stream().anyMatch(x -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(x))).sorted().toList(); }
		catch (java.io.IOException e) { return List.of(); }
	}
	public static void load(Path f) throws Exception {
		Minecraft mc = Minecraft.getInstance(); Blueprint b = Formats.read(f);
		stopAll("another blueprint was loaded");
		placement = new Placement(b, f, mc.player.blockPosition().relative(mc.player.getDirection(), 3)); saveWork();
	}
	/** Marks the chest in view, or takes the mark off again. */
	static void mark(BlockPos p) {
		Minecraft mc = Minecraft.getInstance(); printer.stop("the supply chests changed"); BlockPos old = Supply.marked(mc, printer.supplies, p);
		if (old != null) printer.supplies.remove(old); else printer.supplies.add(p); saveWork();
	}
	public static void changed() { stopAll("the blueprint moved"); placement.update(); saveWork(); }

	public static Path capture(String ext) throws Exception {
		var l = Minecraft.getInstance().level; BlockPos a = BlockPos.min(cornerA, cornerB), b = BlockPos.max(cornerA, cornerB), size = b.subtract(a).offset(1, 1, 1);
		if ((long) size.getX() * size.getY() * size.getZ() > 2_000_000) throw new IllegalArgumentException("area too large");
		SortedMap<BlockPos, BlockState> m = new TreeMap<>();
		for (BlockPos p : BlockPos.betweenClosed(a, b)) { if (!l.hasChunkAt(p)) throw new IllegalArgumentException("part of the area is not loaded"); m.put(p.subtract(a).immutable(), l.getBlockState(p)); }
		return Formats.write(dir, "capture", ext, m, size);
	}
	static Component t(String k, Object... a) { return Component.translatable("blueprintmod." + k, a); }
}
