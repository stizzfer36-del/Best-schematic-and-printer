package blueprint.mod;

import blueprint.mod.api.*;
import com.google.gson.*;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Plugin loader and host for autonomous workflows. Built-in workflow is "ocean-build"; further plugins are jar files
 * dropped into config/blueprintmod/workflows/ with a META-INF/services/blueprint.mod.api.WorkflowPlugin entry.
 * The active plugin is stored in config/blueprintmod/workflows.json and loaded with one game start.
 */
public final class WorkflowPlugins {
	private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod");
	private static final Path DIR = CONFIG.resolve("workflows"), SELECT = CONFIG.resolve("workflows.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final List<Entry> ENTRIES = new ArrayList<>();
	private static final List<String> MSGS = new ArrayList<>();
	private static URLClassLoader loader;
	private static WorkflowPlugin active;
	private static volatile HostImpl activeHost;
    private static int discarded;
	private static String lastStatus = "Workflow idle";
	private static boolean registered, loaded;

	public record Entry(WorkflowPlugin plugin, String source) {}

	private WorkflowPlugins() {}

	private static final WorkflowPlugin BUILTIN = new WorkflowPlugin() {
		@Override public String id() { return "ocean-build"; }
		@Override public int priority() { return -1000; }
		@Override public String description() { return "Built-in autonomous ocean build workflow"; }
		@Override public boolean start(WorkflowHost host) { return Workflow.startOrResume(); }
		@Override public void tick(WorkflowHost host) { Workflow.tick(Minecraft.getInstance()); }
		@Override public void stop(WorkflowHost host, String why) { Workflow.stop(why); }
	};

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { if (m == null) return; String line = m.getString(); synchronized (MSGS) { MSGS.add(line); if(MSGS.size()>1500){MSGS.remove(0);discarded++;} } });
		load();
	}

	static synchronized void load() {
		if(loader!=null){try{loader.close();}catch(IOException e){BlueprintMod.LOG.warn("closing workflow loader",e);} loader=null;}
        ENTRIES.clear(); ENTRIES.add(new Entry(BUILTIN, "built-in"));
		try { Files.createDirectories(DIR); } catch (IOException e) { BlueprintMod.LOG.warn("workflow plugin folder: {}", e.getMessage()); }
		List<URL> urls = new ArrayList<>();
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(DIR, "*.jar")) {
			for (Path p : ds) try { urls.add(p.toUri().toURL()); } catch (Exception e) { BlueprintMod.LOG.warn("workflow plugin {}: {}", p.getFileName(), e.getMessage()); }
		} catch (IOException e) { BlueprintMod.LOG.warn("workflow plugin list: {}", e.getMessage()); }
		if (!urls.isEmpty()) {
			loader = new URLClassLoader(urls.toArray(URL[]::new), WorkflowPlugins.class.getClassLoader());
			try {
				for (WorkflowPlugin p : ServiceLoader.load(WorkflowPlugin.class, loader)) {
					if (p == null || p.id() == null || p.id().isBlank() || ENTRIES.stream().anyMatch(e -> e.plugin().id().equals(p.id()))) continue;
					ENTRIES.add(new Entry(p, "plugin"));
					BlueprintMod.LOG.info("workflow plugin loaded: {} ({})", p.id(), p.description());
				}
			} catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugins not loaded: {}", t.toString()); }
		}
		ENTRIES.sort(Comparator.comparingInt((Entry e) -> -e.plugin().priority()));
		loaded = true;
		BlueprintMod.LOG.info("workflow plugins ready: {}", ENTRIES.stream().map(e -> e.plugin().id()).toList());
	}

	private static void ensureLoaded() { if (!loaded) load(); }

	static List<Entry> entries() { ensureLoaded(); return List.copyOf(ENTRIES); }

	static String selectedId() {
		try {
			if (Files.exists(SELECT)) {
				JsonObject o = JsonParser.parseString(Files.readString(SELECT, StandardCharsets.UTF_8)).getAsJsonObject();
				if (o.has("active")) return o.get("active").getAsString();
			}
		} catch (Exception e) { BlueprintMod.LOG.warn("workflows.json: {}", e.getMessage()); return ""; }
		return "ocean-build";
	}

	static void select(String id) {
		try { Files.createDirectories(CONFIG); JsonObject o = new JsonObject(); o.addProperty("active", id); Files.writeString(SELECT, GSON.toJson(o), StandardCharsets.UTF_8); }
		catch (IOException e) { BlueprintMod.LOG.warn("workflows.json: {}", e.getMessage()); }
	}

	static boolean selectById(String id) { ensureLoaded(); if (find(id) == null) return false; select(id); return true; }

	private static Entry find(String id) { ensureLoaded(); for (Entry e : ENTRIES) if (e.plugin().id().equals(id)) return e; return null; }

	public static boolean startOrResume() {
		ensureLoaded();
		if (active == BUILTIN) { if (Workflow.active()) return true; active = null; activeHost = null; }
		else if (active != null) return true;
		if (!BlueprintMod.permission.allowed() || BlueprintMod.busy()) { lastStatus="workflow unavailable: check permission and active jobs"; return false; }
        Entry e = find(selectedId());
        if(e==null){lastStatus="Selected plugin unavailable";return false;}
		WorkflowPlugin p = e.plugin(); HostImpl host = new HostImpl(p.id());
		active = p; activeHost = host;
		boolean ok;
		try { ok = p.start(host); }
		catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} start failed", p.id(), t); host.status = "plugin error: " + t; ok = false; }
		if (!ok) {
			lastStatus = host.status.isEmpty() || host.status.equals("idle") ? "workflow did not start: " + p.id() : host.status;
			active = null; activeHost = null; host.cancelJob("workflow start failed"); return false;
		}
		lastStatus = p == BUILTIN ? Workflow.statusLine() : host.statusLine();
		return true;
	}

	public static void tick(Minecraft mc) {
		WorkflowPlugin p = active;
		if (p == null) return;
		if (p == BUILTIN) {
			Workflow.tick(mc);
			if (!Workflow.active()) { lastStatus = Workflow.statusLine(); active = null; activeHost = null; }
			return;
		}
		HostImpl h = activeHost;
		try { p.tick(h); }
		catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} tick failed", p.id(), t); h.status = "plugin error: " + t; h.stopRequested = true; h.stopReason = "plugin error"; }
		if (h.completed && !h.stopRequested) { lastStatus = h.statusLine(); active = null; activeHost = null; }
		else if (h.stopRequested) {
			String why = h.stopReason;
			active = null; activeHost = null;
			h.cancelJob(why);
            try { p.stop(h, why); } catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} stop failed", p.id(), t); }
			h.status = "paused: " + why; lastStatus = h.statusLine();
		}
	}

	public static void stop(String why) {
		WorkflowPlugin p = active; HostImpl h = activeHost;
		if (p == null) { if (Workflow.active()) Workflow.stop(why); return; }
		active = null; activeHost = null;
		if(h!=null)h.cancelJob(why);
        try { p.stop(h, why == null ? "" : why); } catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} stop failed", p.id(), t); }
		lastStatus = p == BUILTIN ? Workflow.statusLine() : (h != null ? h.statusLine() : "workflow paused: " + why);
	}

	public static void worldChanged() {
        synchronized(MSGS){discarded+=MSGS.size();MSGS.clear();}
		if (active == BUILTIN) { Workflow.worldChanged(); lastStatus = Workflow.statusLine(); active = null; activeHost = null; }
		else if (active != null) stop("world changed");
		else if (Workflow.active()) Workflow.worldChanged();
	}

	public static boolean active() { return active != null && (active != BUILTIN || Workflow.active()); }

	public static String statusLine() {
		if (active == BUILTIN) return Workflow.statusLine();
		if (active != null && activeHost != null) return activeHost.statusLine();
		return lastStatus;
	}

	public static String statusText() {
		if (active == BUILTIN) return Workflow.statusText();
		if (active != null && activeHost != null) return activeHost.status;
		return lastStatus;
	}

	public static boolean failed() {
		if (active == BUILTIN) return Workflow.phase() == Workflow.Phase.FAILED;
		return activeHost != null && activeHost.status.toLowerCase(Locale.ROOT).contains("error");
	}

	public static String pluginList() {
		ensureLoaded();
		String sel = selectedId();
		StringBuilder b = new StringBuilder("workflow plugins:");
		for (Entry e : ENTRIES) {
			WorkflowPlugin p = e.plugin();
			b.append(" | ").append(p.id()).append(p == BUILTIN ? " (built-in)" : " [" + e.source() + ", priority " + p.priority() + "]");
			if (p.id().equals(sel)) b.append(" *selected");
			if (p == active) b.append(" *active");
			if (!p.description().isEmpty()) b.append(" - ").append(p.description());
		}
		return b.toString();
	}

	public static String reload() {
		load();
		return pluginList();
	}

	public static String diagnose(Minecraft mc) {
		ensureLoaded();
		return "workflow plugins: selected=" + selectedId() + " active=" + (active == null ? "(none)" : active.id())
			+ " status=" + statusLine() + " | " + pluginList();
	}

	private static final class HostImpl implements WorkflowHost {
		final String id; final Path stateFile;
		String status = "idle"; String lastResult = ""; volatile boolean stopRequested, completed;
        private boolean ownsJob;
        private boolean live(){return activeHost==this && !stopRequested && !completed && BlueprintMod.permission.allowed();}
        private void cancelJob(String why){if(ownsJob && BlueprintMod.printer.on())BlueprintMod.printer.stop(why);ownsJob=false;}
        String stopReason = "";

		HostImpl(String id) { this.id = id; this.stateFile = CONFIG.resolve("workflows").resolve(id.replaceAll("[^A-Za-z0-9._-]", "_") + ".json"); }

		String statusLine() { return "Plugin " + id + " - " + status; }

		@Override public String pluginId() { return id; }
		@Override public String placementKey() { return Workflow.key(BlueprintMod.placement); }
		@Override public int[] placementOrigin() { Placement p = BlueprintMod.placement; return p == null ? new int[0] : new int[]{p.origin.getX(), p.origin.getY(), p.origin.getZ()}; }
		@Override public String playerName() { Minecraft mc = Minecraft.getInstance(); return mc.player == null ? "" : mc.player.getName().getString(); }
		@Override public boolean printerOn() { return BlueprintMod.printer.on(); }
		@Override public String printerStatus() { return BlueprintMod.printer.status; }
		@Override public boolean startPrinter() { Minecraft mc = Minecraft.getInstance(); if(!live() || printerOn() || mc.player==null || BlueprintMod.placement==null)return false; return ownsJob=BlueprintMod.printer.start(BlueprintMod.placement); }
		@Override public boolean runErrand(String kind, WorkflowErrand body) {
			if(!live() || printerOn())return false;
            lastResult = "";
            boolean ok = BlueprintMod.printer.errand(null, j -> {
				if (j.home == null) j.home = j.feet();
				try { String r = body.run(new ActionsImpl(j)); lastResult = r == null ? "ok" : r; return lastResult; }
				catch (Printer.Stopped | Printer.Halt stop) { throw stop; }
                catch (Throwable t) { BlueprintMod.LOG.warn("plugin {} errand {}", id, kind, t); lastResult = "error: " + t; return lastResult; }
			});
			ownsJob=ok;
            if (!ok) lastResult = "not started: " + BlueprintMod.printer.status;
			return ok;
		}
		@Override public String lastErrandResult() { return lastResult; }
		@Override public void log(String message) { BlueprintMod.LOG.info("[{}] {}", id, message); CommandInbox.log("[" + id + "] " + message); }
		@Override public void reply(String message) { CommandInbox.log(message); }
		@Override public void status(String text) { status = text == null ? "" : text; }
		@Override public void complete(String text) { status = text == null ? "complete" : text; completed = true; log("complete: " + status); }
		@Override public void stop(String why) { stopRequested = true; stopReason = why == null ? "" : why; }
		@Override public String loadState() {
			try { return Files.exists(stateFile) ? Files.readString(stateFile, StandardCharsets.UTF_8) : ""; }
			catch (IOException e) { BlueprintMod.LOG.warn("plugin state read: {}", e.getMessage()); return ""; }
		}
		@Override public void saveState(String json) {
			try { Files.createDirectories(stateFile.getParent()); Path t = stateFile.resolveSibling(stateFile.getFileName() + ".tmp"); Files.writeString(t, json == null ? "" : json, StandardCharsets.UTF_8); Files.move(t, stateFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
			catch (IOException e) { BlueprintMod.LOG.warn("plugin state write: {}", e.getMessage()); }
		}
		@Override public List<String> commandTree() {
			try { List<String> out = new ArrayList<>(); for (var n : McShop.commands().getRoot().getChildren()) out.add(n.getName()); Collections.sort(out); return out; }
			catch (Throwable t) { return List.of(); }
		}
		@Override public void sendCommand(String command) { Minecraft mc = Minecraft.getInstance(); if (live() && mc.getConnection() != null) mc.getConnection().sendCommand(command); }
		@Override public void chat(String text) { Minecraft mc = Minecraft.getInstance(); if (live() && mc.getConnection() != null) mc.getConnection().sendChat(text); }
		@Override public int messageCount() { synchronized (MSGS) { return discarded+MSGS.size(); } }
		@Override public List<String> messagesSince(int count) { synchronized (MSGS) { return new ArrayList<>(MSGS.subList(Math.clamp(count-discarded, 0, MSGS.size()), MSGS.size())); } }
		@Override public Map<String, Integer> bag() { return BlueprintAccounting.bag(Minecraft.getInstance()); }
		@Override public Map<String, Integer> blueprintNeed() { return BlueprintAccounting.need(Minecraft.getInstance(), BlueprintMod.placement); }
		@Override public int count(String itemId) {
			try { Item it = BlueprintAccounting.item(itemId); return it == null || it == Items.AIR ? 0 : BlueprintAccounting.count(Minecraft.getInstance(), it); }
			catch (Exception e) { return 0; }
		}
	}

	private static final class ActionsImpl implements WorkflowActions {
		final Printer.Job j;
        private final BlockPos start;
        private final Thread worker;

        ActionsImpl(Printer.Job j) {
            this.j = j;
            start = j.feet().immutable();
            worker = Thread.currentThread();
        }

        private void checkWorker() {
            if (Thread.currentThread() != worker) throw new IllegalStateException("Actions require the errand worker");
            if (j.dead || !BlueprintMod.permission.allowed()) throw new Printer.Stopped();
        }

        private static BlockPos block(Position p) { return new BlockPos(p.x(), p.y(), p.z()); }

        @Override public PlayerState playerState() {
            checkWorker();
            BlockPos p = j.feet();
            return new PlayerState(new Position(p.getX(), p.getY(), p.getZ()),
                j.mc.player.getHealth(), j.mc.player.getFoodData().getFoodLevel(), j.age);
        }
        @Override public boolean walkTo(Position target) { checkWorker(); return j.reach(block(target)); }
        @Override public boolean returnToStart() { checkWorker(); return j.reach(start); }
        @Override public boolean aimAt(Position target) { checkWorker(); return j.gather.aim(block(target)); }
        @Override public boolean survey() {
            checkWorker();
            boolean busy = j.gather.busy;
            j.gather.busy = true;
            try { return j.gather.lookAround(); }
            finally { j.gather.busy = busy; }
        }
        @Override public boolean collectDrops(Position near) { checkWorker(); return j.gather.collect(block(near)); }
        @Override public boolean excavate(Position first, Position second) {
            checkWorker();
            Excavate work = new Excavate(j);
            work.box(block(first), block(second));
            return work.cleared();
        }
        @Override public boolean smelt(String outputId, int targetCount) {
            checkWorker();
            Item output = item(outputId);
            Item input = Tasks.raw.get(output);
            if(input == null || targetCount < 1 || targetCount > 4096) return false;
            boolean survival = j.survival.active;
            j.survival.active = true;
            try { return j.survival.smelt(input, output, targetCount); }
            finally { j.survival.active = survival; }
        }
        @Override public int mine(String dropItemId, int additional) {
            checkWorker();
            Item drop = item(dropItemId);
            Ore ore = Ore.of(drop);
            if (ore == null || additional < 1 || additional > 4096) {
                throw new IllegalArgumentException("Use a supported ore drop ID and a quantity from 1 to 4096");
            }
            int before = j.count(drop);
            var previousSight = Planner.seen;
            Planner.seen = j.sight::knows;
            try {
                j.miner.runFor(ore, additional);
                return Math.max(0, j.count(drop) - before);
            } finally {
                if (!j.dead) Planner.seen = previousSight;
            }
        }
        @Override public ProjectStock queuedBuildStock() {
            checkWorker();
            int[] fills = new int[1];
            var need = Tasks.buildNeeds(j.mc, fills);
            Map<String, Integer> stored = new LinkedHashMap<>();
            List<Position> unread = new ArrayList<>();
            Set<BlockPos> visited = new HashSet<>();
            BlockPos start = j.feet();
            for (BlockPos chest : List.copyOf(BlueprintMod.printer.supplies)) {
                if (!visited.add(chest)) continue;
                if (j.level.hasChunkAt(chest)) {
                    visited.add(Supply.half(chest, j.level.getBlockState(chest)));
                    var stock = j.supply.inspectStock(chest);
                    if (stock != null) {
                        stock.forEach((item, count) -> stored.merge(BlueprintAccounting.id(item), count, Integer::sum));
                        continue;
                    }
                }
                unread.add(new Position(chest.getX(), chest.getY(), chest.getZ()));
            }
            if (!j.feet().equals(start) && !j.reach(start)) throw j.end("Could not return from supply scan");
            var bag = BlueprintAccounting.bag(j.mc);
            return new ProjectStock(need, bag, stored, BlueprintAccounting.deficitsWithBuckets(need, bag, stored), unread, fills[0]);
        }
        @Override public boolean eat() {
            checkWorker();
            int before = j.mc.player.getFoodData().getFoodLevel();
            j.eat();
            return j.mc.player.getFoodData().getFoodLevel() > before;
        }
        @Override public boolean refillWater() { checkWorker(); return j.refill(); }

		private static Item item(String id) { try { Item it = BlueprintAccounting.item(id); return it == null ? Items.AIR : it; } catch (Exception e) { return Items.AIR; } }

		@Override public int count(String itemId) { Item it = item(itemId); return it == Items.AIR ? 0 : j.count(it); }

		@Override public boolean supply(String itemId, int totalTarget) {
			Item it = item(itemId); if (it == Items.AIR) return false;
			j.survival.active = true; j.gather.busy = true; j.gather.bulk = true;
			try {
				int stall = 0;
				for (int iter = 0; iter < 4096 && j.count(it) < totalTarget; iter++) {
					int was = j.count(it);
					j.survival.supply(it, Math.min(totalTarget, was + 64));
					if (j.count(it) <= was) { if (++stall >= 2) break; j.gather.lookAround(null, false); } else stall = 0;
				}
			} finally { j.gather.busy = false; j.gather.bulk = false; }
			return j.count(it) >= totalTarget;
		}

		@Override public boolean obtain(String itemId, int totalTarget) {
			Item it = item(itemId); if (it == Items.AIR) return false;
			j.gather.busy = true; j.gather.bulk = true;
			try {
				int stall = 0;
				for (int iter = 0; iter < 4096 && j.count(it) < totalTarget; iter++) {
					int was = j.count(it);
					j.gather.obtain(it, Math.min(totalTarget, was + 4096), 0);
					if (j.count(it) <= was) { if (++stall >= 2) break; j.gather.lookAround(null, false); } else stall = 0;
				}
			} finally { j.gather.busy = false; j.gather.bulk = false; }
			return j.count(it) >= totalTarget;
		}

		@Override public String depositAll(List<int[]> chests, Set<String> skipIds) {
			List<BlockPos> list = new ArrayList<>();
			if (chests != null) for (int[] c : chests) if (c != null && c.length >= 3) list.add(new BlockPos(c[0], c[1], c[2]));
			return WorkflowStorage.depositAll(j, list, skipIds == null ? Set.of() : skipIds, new LinkedHashMap<>());
		}

		@Override public String withdraw(Map<String, Integer> wanted) {
			return WorkflowStorage.withdraw(j, wanted == null ? Map.of() : wanted, new LinkedHashMap<>());
		}
	}
}
