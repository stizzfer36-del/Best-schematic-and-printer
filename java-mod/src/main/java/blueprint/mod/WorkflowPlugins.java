package blueprint.mod;

import blueprint.mod.api.*;
import blueprint.mod.core.run.ScriptPlugin;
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
 * dropped into config/blueprintmod/workflows/ with a META-INF/services/blueprint.mod.api.WorkflowPlugin entry, or .json files there with a list of steps (docs/WORKFLOW-FILES.md).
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
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { if (m == null) return; String line = m.getString(); if (!overlay) Senses.heard(line); synchronized (MSGS) { MSGS.add(line); if(MSGS.size()>1500){MSGS.remove(0);discarded++;} } });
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
					BlueprintMod.LOG.info("workflow plugin loaded: {} ({}), priority {}", p.id(), p.description(), p.priority()); // one that fails here is not in the list yet
					ENTRIES.add(new Entry(p, "plugin"));
				}
			} catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugins not loaded: {}", t.toString()); }
		}
		for (WorkflowPlugin p : ScriptPlugin.load(DIR, ENTRIES.stream().map(e -> e.plugin().id()).toList())) ENTRIES.add(new Entry(p, "workflow file"));
		for (String s : ScriptPlugin.problems()) BlueprintMod.LOG.warn("workflow file not loaded: {}", s);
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
		return begin(e);
	}
	private static boolean begin(Entry e) {
		WorkflowPlugin p = e.plugin(); HostImpl host = new HostImpl(p.id());
		active = p; activeHost = host;
		boolean ok;
		try { ok = p.start(host); }
		catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} start failed", p.id(), t); host.status = "plugin error: " + t; ok = false; }
		if (!ok) {
			lastStatus = host.status.isEmpty() || host.status.equals("idle") ? "workflow did not start: " + p.id() : host.status;
			active = null; activeHost = null; host.cancelJob("workflow start failed"); host.letGo("workflow start failed"); return false;
		}
		lastStatus = p == BUILTIN ? Workflow.statusLine() : host.statusLine();
		return true;
	}

	public static void tick(Minecraft mc) {
		ApiBlueprint.count(mc);
		WorkflowPlugin p = active;
		if (p == null) return;
		if (p == BUILTIN) {
			Workflow.tick(mc);
			if (!Workflow.active()) { lastStatus = Workflow.statusLine(); active = null; activeHost = null; }
			return;
		}
		HostImpl h = activeHost;
		try { h.before(); p.tick(h); } // before() tells the plugin's own listeners
		catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} tick failed", p.id(), t); h.status = "plugin error: " + t; h.stopRequested = true; h.stopReason = "plugin error"; }
		if (h.completed && !h.stopRequested) { lastStatus = h.statusLine(); active = null; activeHost = null; h.letGo("workflow complete"); }
		else if (h.stopRequested) {
			String why = h.stopReason;
			active = null; activeHost = null;
			h.cancelJob(why);
            try { p.stop(h, why); } catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} stop failed", p.id(), t); }
			h.letGo(why);
			h.status = "paused: " + why; lastStatus = h.statusLine();
			Entry then = h.next == null ? null : find(h.next);
			if (then != null) {
				if (BlueprintMod.permission.allowed() && !BlueprintMod.busy()) begin(then);
				else lastStatus = "workflow unavailable: check permission and active jobs";
			}
		}
	}

	public static void stop(String why) {
		WorkflowPlugin p = active; HostImpl h = activeHost;
		if (p == null) { if (Workflow.active()) Workflow.stop(why); return; }
		active = null; activeHost = null;
		if(h!=null)h.cancelJob(why);
        try { p.stop(h, why == null ? "" : why); } catch (Throwable t) { BlueprintMod.LOG.warn("workflow plugin {} stop failed", p.id(), t); }
		if (h != null) h.letGo(why);
		lastStatus = p == BUILTIN ? Workflow.statusLine() : (h != null ? h.statusLine() : "workflow paused: " + why);
	}

	public static void worldChanged() {
        synchronized(MSGS){discarded+=MSGS.size();MSGS.clear();}
		if (active == BUILTIN) { Workflow.worldChanged(); lastStatus = Workflow.statusLine(); active = null; activeHost = null; }
		else if (active != null) stop("world changed");
		else if (Workflow.active()) Workflow.worldChanged();
	}

	/** One that is not built in: the only ones that ask through the plugin API. */
	static boolean pluginActive() { return active != null && active != BUILTIN; }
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
		for (String s : ScriptPlugin.problems()) b.append(" | not loaded: ").append(s);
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
		String status = "idle"; volatile String lastResult = ""; volatile boolean stopRequested, completed;
        private boolean ownsJob;
        private boolean live(){return activeHost==this && !stopRequested && !completed && BlueprintMod.permission.allowed();}
        private void cancelJob(String why){if(ownsJob && BlueprintMod.printer.on())BlueprintMod.printer.stop(why);ownsJob=false;}
        String stopReason = "";
		/** The plugin that takes over when this one has stopped. */
		String next;
		/** What this plugin began outside its errands: it ends with the plugin. */
		private boolean queue, trade;
		/** The errand at work: which one, for how long, and how long it may take (0: no limit). */
		private volatile int errand; private boolean errandOn; private int errandTicks, errandLimit;
		private final List<RunControl.Listener> ears = new ArrayList<>();
		private final ApiContext context;
		private final ApiMe me; private final ApiWorld world; private final ApiBag bag; private final ApiMake make; private final ApiStore store;
		private final ApiMarket market; private final ApiBlueprint blueprint; private final ApiPredict predict; private final ApiMemory memory; private final ApiFarm farms; private final ApiRun run;

		HostImpl(String id) { this.id = id; this.stateFile = CONFIG.resolve("workflows").resolve(id.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
			context = new ApiContext(id, null, this::live);
			me = new ApiMe(context); world = new ApiWorld(context); bag = new ApiBag(context); make = new ApiMake(context); store = new ApiStore(context);
			market = new ApiMarket(context, () -> { if (BlueprintMod.printer.on()) ownsJob = true; else trade = true; });
			blueprint = new ApiBlueprint(context); predict = new ApiPredict(context); memory = new ApiMemory(context); farms = new ApiFarm(context); run = new ApiRun(context, ears, () -> queue = true);
		}

		/** Every tick, before the plugin's own. */
		void before() {
			if (!MarketActions.busy()) trade = false;
			if (!Tasks.running && !Tasks.waiting) queue = false;
			if (!BlueprintMod.printer.on()) {
				if (ownsJob) ApiBlueprint.changed(); // it may have placed blocks
				ownsJob = false;
				if (errandOn && lastResult.isEmpty()) lastResult = "stopped: " + BlueprintMod.printer.status; // by a safety rule, the player or an error
				errandOn = false;
			} else if (errandOn && errandLimit > 0 && ++errandTicks > errandLimit) stopErrand("not done after " + errandLimit + " ticks");
			run.deliver();
		}
		/** Everything of this plugin that would go on without it. */
		void letGo(String why) {
			for (RunControl.Listener l : List.copyOf(ears)) l.off();
			Mind.reserve.drop(context.owner());
			if (queue && Tasks.running) Tasks.pause();
			if (trade && MarketActions.busy()) MarketActions.cancel(why);
			queue = trade = false;
		}

		String statusLine() { return "Plugin " + id + " - " + status; }

		@Override public String pluginId() { return id; }
		@Override public String placementKey() { return Workflow.key(BlueprintMod.placement); }
		@Override public int[] placementOrigin() { Placement p = BlueprintMod.placement; return p == null ? new int[0] : new int[]{p.origin.getX(), p.origin.getY(), p.origin.getZ()}; }
		@Override public String playerName() { Minecraft mc = Minecraft.getInstance(); return mc.player == null ? "" : mc.player.getName().getString(); }
		@Override public boolean printerOn() { return BlueprintMod.printer.on(); }
		@Override public String printerStatus() { return BlueprintMod.printer.status; }
		@Override public boolean startPrinter() { Minecraft mc = Minecraft.getInstance(); if(!live() || printerOn() || MarketActions.busy() || mc.player==null || BlueprintMod.placement==null || twice())return false; return ownsJob=BlueprintMod.printer.start(BlueprintMod.placement); }
		private boolean toldTwice;
		/** The build's own buying does not know what the plugin has paid for orders from the same limit. */
		private boolean twice() {
			if (!BlueprintMod.shop.restock() || BlueprintMod.shop.why() != null || !ApiMarket.usedLimit()) return false;
			if (!toldTwice) log("the build is not started: orders of plugins have used part of its limit, and buying while building would spend that part again. Switch buying while building off.");
			toldTwice = true;
			return true;
		}
		@Override public boolean runErrand(String kind, WorkflowErrand body) { return errand(null, kind, 0, body); }
		@Override public boolean runErrand(String kind, int maxTicks, WorkflowErrand body) { return errand(null, kind, ApiKit.in(maxTicks, 20, 1_728_000, "maxTicks"), body); }
		@Override public boolean runBuildErrand(String kind, int maxTicks, WorkflowErrand body) {
			ApiKit.in(maxTicks, 20, 1_728_000, "maxTicks");
			if (BlueprintMod.placement == null) { lastResult = "not started: no blueprint is loaded"; return false; }
			if (twice()) { lastResult = "not started: orders of plugins have used part of the limit of this build"; return false; }
			return errand(BlueprintMod.placement, kind, maxTicks, body);
		}
		private boolean errand(Placement plan, String kind, int maxTicks, WorkflowErrand body) {
			if(!live() || printerOn() || MarketActions.busy())return false;
            lastResult = "";
			int number = ++errand; // one that was stopped must not write over the result of the next
            boolean ok = BlueprintMod.printer.errand(plan, j -> {
				j.shopping = false; j.caring = false; // as for a task: it cares for itself, and a shop screen has no business here
				if (j.home == null) j.home = j.feet();
				String end;
				try { String r = body.run(new ActionsImpl(id, j, () -> queue = true)); end = r == null ? "ok" : r; }
				catch (Printer.Stopped stop) { throw stop; }
				catch (Printer.Halt stop) { if (errand == number) lastResult = "stopped: " + stop.getMessage(); throw stop; }
                catch (Throwable t) { BlueprintMod.LOG.warn("plugin {} errand {}", id, kind, t); end = "error: " + t; }
				if (errand == number && !j.dead) lastResult = end;
				return end;
			});
			ownsJob = errandOn = ok; errandTicks = 0; errandLimit = maxTicks;
            if (!ok) lastResult = "not started: " + BlueprintMod.printer.status;
			return ok;
		}
		@Override public void stopErrand(String why) {
			if (!ownsJob || !printerOn()) return;
			boolean mine = errandOn; String because = why == null || why.isBlank() ? "by the plugin" : why;
			cancelJob(because); errandOn = false;
			if (mine) { errand++; lastResult = "stopped: " + because; }
		}
		@Override public boolean handOver(String pluginId) {
			if (!live() || pluginId == null || pluginId.equals(id) || find(pluginId) == null) return false;
			next = pluginId; stop("handed over to " + pluginId); return true;
		}
		@Override public MeApi me() { return me; }
		@Override public WorldApi world() { return world; }
		@Override public BagReads backpack() { return bag; }
		@Override public MakeReads recipes() { return make; }
		@Override public StoreReads stores() { return store; }
		@Override public TradeApi trade() { return market; }
		@Override public BlueprintEdits blueprints() { return blueprint; }
		@Override public PredictApi predict() { return predict; }
		@Override public MemoryApi memory() { return memory; }
		@Override public FarmReads farms() { return farms; }
		@Override public RunControl control() { return run; }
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
		@Override public Map<String, Integer> blueprintNeed() {
			Minecraft mc = Minecraft.getInstance(); Placement p = BlueprintMod.placement;
			if (p == null || p.visible.size() <= Tasks.SMALL || !mc.isSameThread()) return BlueprintAccounting.need(mc, p);
			Map<String, Integer> m = new LinkedHashMap<>(ApiBlueprint.needed(mc)); m.remove("minecraft:water_bucket"); return m;
		}
		@Override public int count(String itemId) {
			try { Item it = BlueprintAccounting.item(itemId); return it == null || it == Items.AIR ? 0 : BlueprintAccounting.count(Minecraft.getInstance(), it); }
			catch (Exception e) { return 0; }
		}
	}

	private static final class ActionsImpl implements WorkflowActions {
		final Printer.Job j;
		/** Who sets things aside in Mind.reserve. */
		private final String owner;
        private final BlockPos start;
        private final Thread worker;

		private final ApiBody body; private final ApiBlocks blocks; private final ApiWorld world; private final ApiMe me; private final ApiBag bag; private final ApiMake make; private final ApiStore store;
		private final ApiSurvive survive; private final ApiMarket market; private final ApiBlueprint blueprint; private final ApiPredict predict; private final ApiMemory memory; private final ApiFarm farms; private final ApiRun run;

        ActionsImpl(String plugin, Printer.Job j, Runnable queueStarted) {
            this.j = j;
			ApiContext c = new ApiContext(plugin, j, () -> !j.dead);
			owner = c.owner();
			body = new ApiBody(c); blocks = new ApiBlocks(c); world = new ApiWorld(c); me = new ApiMe(c); bag = new ApiBag(c); make = new ApiMake(c); store = new ApiStore(c);
			survive = new ApiSurvive(c, world); market = new ApiMarket(c, () -> { }); blueprint = new ApiBlueprint(c); predict = new ApiPredict(c); memory = new ApiMemory(c); farms = new ApiFarm(c); run = new ApiRun(c, List.of(), queueStarted);
            start = j.feet().immutable();
            worker = Thread.currentThread();
        }

        private void checkWorker() {
            if (Thread.currentThread() != worker) throw new IllegalStateException("Actions require the errand worker");
            if (j.dead || !BlueprintMod.permission.allowed()) throw new Printer.Stopped();
        }

		@Override public BodyApi body() { return body; }
		@Override public BlocksApi blocks() { return blocks; }
		@Override public WorldApi world() { return world; }
		@Override public MeApi me() { return me; }
		@Override public BagApi bag() { return bag; }
		@Override public MakeApi make() { return make; }
		@Override public StoreApi store() { return store; }
		@Override public SurviveApi survive() { return survive; }
		@Override public MarketApi market() { return market; }
		@Override public BlueprintApi blueprint() { return blueprint; }
		@Override public PredictApi predict() { return predict; }
		@Override public MemoryApi memory() { return memory; }
		@Override public FarmApi farms() { return farms; }
		@Override public RunActions run() { return run; }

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
            return blocks.excavate(first, second).ok();
        }
        @Override public boolean smelt(String outputId, int targetCount) {
            checkWorker();
            Item output = item(outputId);
            Item input = Tasks.raw.get(output);
            if(input == null || targetCount < 1 || targetCount > 4096) return false;
            boolean survival = j.survival.active;
            j.survival.active = true;
            try { return j.survival.as(owner, () -> j.survival.smelt(input, output, targetCount)); }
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
            var need = Tasks.buildNeeds(j, fills);
            Map<String, Integer> stored = new LinkedHashMap<>();
            List<Position> unread = new ArrayList<>();
            Set<BlockPos> visited = new HashSet<>();
            BlockPos start = j.feet();
            for (BlockPos chest : List.copyOf(BlueprintMod.printer.supplies)) {
                if (!visited.add(chest)) continue;
                if (j.level.hasChunkAt(chest)) {
                    visited.add(Supply.half(chest, j.level.getBlockState(chest)));
                    var stock = j.supply.inspectOwn(chest);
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

		@Override public int count(String itemId) { checkWorker(); Item it = item(itemId); return it == Items.AIR ? 0 : j.count(it); }

		@Override public boolean supply(String itemId, int totalTarget) {
			checkWorker();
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
			checkWorker();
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
			checkWorker();
			List<BlockPos> list = new ArrayList<>();
			if (chests != null) for (int[] c : chests) if (c != null && c.length >= 3) list.add(new BlockPos(c[0], c[1], c[2]));
			return WorkflowStorage.depositAll(j, list, skipIds == null ? Set.of() : skipIds, new LinkedHashMap<>());
		}

		@Override public String withdraw(Map<String, Integer> wanted) {
			checkWorker();
			return WorkflowStorage.withdraw(j, wanted == null ? Map.of() : wanted, new LinkedHashMap<>());
		}
	}
}
