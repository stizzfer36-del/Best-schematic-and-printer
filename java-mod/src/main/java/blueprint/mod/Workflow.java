package blueprint.mod;

import blueprint.mod.Printer.Job;
import blueprint.mod.shop.Shopper;
import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * One-click autonomous ocean build workflow. Started/resumed by the normal Start print action; runs all phases
 * itself with persistent checkpoints, no configuration screens and no outside intervention.
 */
public final class Workflow {
	public enum Phase { PRECHECK, HOME, BOOTSTRAP, PLATFORM, SCAN, ECONOMY, BUILD, RECOVERY, DONE, FAILED }

	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod"), FILE = DIR.resolve("workflow.json"), PRICES = DIR.resolve("price-scan.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final List<String> MSGS = new ArrayList<>();
	private static boolean registered, active, jobPending, jobFinished;
	private static State s = new State();
	private static String statusText = "idle", lastJobStatus = "", jobResult = "";
	private static String cmdTag = "", cmdFail = "";
	private static int cmdStartMsg, cmdTicks, jobTicks, waitTicks, msgSeq;
	private static BlockPos cmdStartPos, homePos, anchorFloor;
	private static final List<String> cmdLines = new ArrayList<>();
	private static Map<String, Integer> lastDeficits = new LinkedHashMap<>();
	private static List<Economy.Task> lastPlan = new ArrayList<>();
	private static WorkflowStorage.Layout layout;
	private static String actionItem = ""; private static int actionNeed, actionBefore; private static double actionCost, sellBalanceBefore; private static long sellStartedAt; private static String sellMsgs = "";

	/** Persistent state saved after every sub-step. */
	private static final class State {
		String key = "", phase = "PRECHECK", sub = "", homeName = "build", lastError = "", sellForm = "", resumePhase = "";
		int referenceY, anchorFeetX, anchorFeetY, anchorFeetZ, anchorFloorX, anchorFloorY, anchorFloorZ;
		double rawBalance = -1, moneyPerHour = 0;
		boolean platformBuilt, sellVerified, scanned;
		int platformRetries;
		int retries, harvestFails, buildFails;
		Map<String, Double> buyUnit = new LinkedHashMap<>(), sellUnit = new LinkedHashMap<>(), buyCost = new LinkedHashMap<>();
		Map<String,Integer> protectedStock = new LinkedHashMap<>();
        Map<String, Integer> stored = new LinkedHashMap<>(), failedIds = new LinkedHashMap<>(), buyCan = new LinkedHashMap<>();
		Set<String> sellFailed = new LinkedHashSet<>(), rescanned = new LinkedHashSet<>();
		List<int[]> chests = new ArrayList<>();
	}

	public static boolean active() { return active; }
	public static Phase phase() { return Phase.valueOf(s.phase); }
	public static String statusLine() { return active ? "Workflow " + s.phase + (s.sub.isEmpty() ? "" : " / " + s.sub) + (s.lastError.isEmpty() ? "" : " - " + s.lastError) : (s.lastError.isEmpty() ? "Workflow idle" : "Workflow " + s.phase + ": " + s.lastError); }
	public static String statusText() { return statusText; }

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> hear(m == null ? "" : m.getString()));
	}

	private static void hear(String line) { if (line == null || line.isBlank()) return; synchronized (MSGS) { MSGS.add(line.replace('\r', ' ')); if (MSGS.size() > 1500) {MSGS.remove(0);discarded++;} } }
	private static int discarded;
    private static int msgCount() { synchronized (MSGS) { return discarded+MSGS.size(); } }
	private static List<String> since(int from) { synchronized (MSGS) { int a = Math.clamp(from-discarded, 0, MSGS.size()); return new ArrayList<>(MSGS.subList(a, MSGS.size())); } }

	private static BlockPos feet(Minecraft mc) {
		BlockPos b = BlockPos.containing(mc.player.getX(), mc.player.getY() + .01, mc.player.getZ());
		return Planner.low(mc.level, b.above()) ? b.above() : b;
	}

	private static String key(Placement p) { return p == null ? "" : BlueprintMod.permission.here().id()+"|"+Minecraft.getInstance().level.dimension().identifier()+"|"+(p.file==null?p.bp.name:p.file.toAbsolutePath()) + "|" + p.origin.toShortString() + "|" + p.rotation.name() + "|" + p.mirror.name(); }

	/** Called by BlueprintMod when Start print is pressed (or again while paused). */
	public static boolean startOrResume() {
		Minecraft mc = Minecraft.getInstance(); Placement p = BlueprintMod.placement;
		if (mc.player == null || mc.level == null || p == null || p.visible.isEmpty()) { statusText = "workflow: no blueprint"; return false; }
		if (active) return true;
		State loaded = load();
		if (loaded != null && key(p).equals(loaded.key) && !loaded.phase.equals(Phase.DONE.name()) && !loaded.phase.equals(Phase.FAILED.name())) { s = loaded; s.sub = ""; if(Phase.ECONOMY.name().equals(s.phase))s.phase=Phase.SCAN.name(); }
		else {
			s = new State(); s.key = key(p); s.referenceY = mc.player.blockPosition().getY(); s.phase = Phase.PRECHECK.name();
			BlockPos f = feet(mc); s.anchorFeetX = f.getX(); s.anchorFeetY = f.getY(); s.anchorFeetZ = f.getZ();
			BlockPos fl = f.below(); s.anchorFloorX = fl.getX(); s.anchorFloorY = fl.getY(); s.anchorFloorZ = fl.getZ();
			homePos = f.immutable(); anchorFloor = fl.immutable();
		}
		restoreRuntime();
		active = true; jobPending = false; jobFinished = false; cmdTag = ""; statusText = "workflow started"; save(); return true;
	}

	private static void restoreRuntime() {
		homePos = new BlockPos(s.anchorFeetX, s.anchorFeetY, s.anchorFeetZ); anchorFloor = new BlockPos(s.anchorFloorX, s.anchorFloorY, s.anchorFloorZ);
		layout = null;
	}

	/** Stop key / Stop button / world change: stop the active workflow but keep the saved phase for the next Start print. */
	public static void stop(String why) {
		if (!active && s.phase.isEmpty()) return;
		active = false; if (s.sub.isEmpty() || s.phase.equals(Phase.DONE.name()) == false) s.lastError = why == null ? "" : why;
		statusText = "workflow paused: " + why; save();
	}

	static void worldChanged() { if (active) { active = false; if (s.phase.equals("BUILD") || s.phase.equals("ECONOMY") || s.phase.equals("SCAN")) s.resumePhase = s.phase; statusText = "workflow paused: world changed"; save(); } }

	// ---- persistence ----
	private static State load() {
		try { if (Files.exists(FILE)) return GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), State.class); } catch (Exception e) { BlueprintMod.LOG.warn("workflow state unreadable: {}", e.getMessage()); }
		return null;
	}
	private static void save() {
		try { Files.createDirectories(DIR); Path t = FILE.resolveSibling(FILE.getFileName() + ".tmp"); Files.writeString(t, GSON.toJson(s), StandardCharsets.UTF_8); Files.move(t, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
		catch (Exception e) { BlueprintMod.LOG.warn("workflow save failed: {}", e.getMessage()); }
	}
	private static void setPhase(Phase p) { s.phase = p.name(); s.sub = ""; s.lastError = ""; waitTicks = 0; save(); CommandInbox.log("workflow phase -> " + s.phase); }
	private static void fail(String why) { s.lastError = why; s.phase = Phase.FAILED.name(); active = false; statusText = "workflow failed: " + why; save(); BlueprintMod.LOG.warn("workflow failed: {}", why); CommandInbox.log("workflow FAILED: " + why); if (BlueprintMod.printer.on()) BlueprintMod.printer.stop("workflow: " + why); }
	private static void log(String m) { BlueprintMod.LOG.info("workflow: {}", m); CommandInbox.log("workflow: " + m); }

	/** Called every client start tick from BlueprintMod. */
	public static void tick(Minecraft mc) {
		if (!active || mc.player == null || mc.level == null) return;
		if (BlueprintMod.placement == null || !key(BlueprintMod.placement).equals(s.key)) { fail("blueprint changed or missing"); return; }
		try {
			if (!mc.player.isAlive()) { cmdTag=""; cmdFail=""; jobPending=jobFinished=false; if (BlueprintMod.printer.on()) BlueprintMod.printer.stop("died"); if (!Phase.RECOVERY.name().equals(s.phase)) { s.resumePhase = s.phase; setPhase(Phase.RECOVERY); s.sub = "wait_respawn"; } }
			if (!cmdTag.isEmpty()) { pollCommand(mc); return; }
			if (jobPending) {
				if (BlueprintMod.printer.on()) { jobTicks++; return; }
				jobPending = false; jobFinished = true; lastJobStatus = BlueprintMod.printer.status; jobResult = lastJobStatus;
			}
			step(mc);
		} catch (Throwable t) { BlueprintMod.LOG.warn("workflow error", t); fail("error: " + t); }
	}

	// ---- command helpers ----
	private static void send(Minecraft mc, String tag, String cmd) { cmdTag = tag; cmdStartMsg = msgCount(); cmdTicks = 0; cmdLines.clear(); cmdFail = ""; cmdStartPos = mc.player.blockPosition(); mc.getConnection().sendCommand(cmd); }
	private static boolean has(List<String> l, String pat) { for (String x : l) if (x.toLowerCase(Locale.ROOT).contains(pat)) return true; return false; }
	private static boolean anyFail(List<String> l) { for (String x : l) if (Sell.failed(x) || x.toLowerCase(Locale.ROOT).contains("does not exist") || x.toLowerCase(Locale.ROOT).contains("unknown command")) return true; return false; }

	private static void finishCmd(boolean ok, String why) { cmdTag = ""; cmdFail = ok ? "" : (why == null ? "command failed" : why); }

	private static void pollCommand(Minecraft mc) {
		cmdTicks++;
		for (String l : since(cmdStartMsg)) if (!cmdLines.contains(l)) cmdLines.add(l);
		String tag = cmdTag;
		switch (tag) {
			case "home_set" -> {
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (has(cmdLines, "home") || has(cmdLines, "set") || has(cmdLines, "saved") || has(cmdLines, "created")) finishCmd(true, "");
				else if (cmdTicks > 80) finishCmd(false, "no response to /home set build");
			}
			case "home_probe" -> {
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (mc.player.blockPosition().distSqr(cmdStartPos) > 25) finishCmd(true, "");
				else if (cmdTicks >= 15) finishCmd(true, "");
			}
			case "home_go" -> {
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (mc.player.blockPosition().distSqr(cmdStartPos) > 25) finishCmd(true, "");
				else if (cmdTicks >= 15 && mc.player.blockPosition().distSqr(homePos) <= 36) finishCmd(true, "");
				else if (cmdTicks > 200) finishCmd(false, "did not arrive home");
			}
			case "balance" -> {
				Double v = null; for (String l : cmdLines) { Double x = Sell.parseBalance(l); if (x != null && x > v0(v)) v = x; }
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (v != null) { s.rawBalance = v; finishCmd(true, ""); }
				else if (cmdTicks > 80) finishCmd(false, "balance not seen");
			}
			case "rtp" -> {
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (mc.player.blockPosition().distSqr(cmdStartPos) > 25) finishCmd(true, "");
				else if (cmdTicks > 220) finishCmd(false, "rtp did not teleport");
			}
			case "sell", "ah_sell" -> {
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (has(cmdLines, "sold") || has(cmdLines, "listed") || has(cmdLines, "selling") || has(cmdLines, "created") || has(cmdLines, "placed")) finishCmd(true, "");
				else if (cmdTicks > 60) finishCmd(false, cmdLines.isEmpty() ? "no response" : String.join(" / ", cmdLines));
			}
			case "chat_check" -> { if (cmdTicks > 1) finishCmd(true, ""); }
			default -> { if (cmdTicks > 100) finishCmd(false, "timeout"); }
		}
	}
	private static double v0(Double v) { return v == null ? -1 : v; }

	private static void startPrinter(Minecraft mc, Placement p, String kind) {
		if (!BlueprintMod.printer.start(p)) { fail("Printer did not start: " + BlueprintMod.printer.status); return; }
		jobPending = true; jobFinished = false; jobTicks = 0; lastJobStatus = ""; s.sub = kind; log("start printer " + kind + " blocks=" + p.visible.size() + " file=" + p.file.getFileName()); save();
	}

	private static void startErrand(Minecraft mc, String kind, java.util.function.Function<Job, String> body) {
		jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; s.sub = kind;
		boolean ok = BlueprintMod.printer.errand(null, j -> { j.home = j.feet(); try { String r = body.apply(j); jobResult = r == null ? "ok" : r; return jobResult; } catch (Printer.Stopped | Printer.Halt stop) { throw stop; } catch (Throwable t) { BlueprintMod.LOG.warn("workflow errand", t); jobResult = "error: " + t; return jobResult; } });
		if (!ok) { jobPending = false; fail("errand did not start: " + BlueprintMod.printer.status); return; }
		log("start errand " + kind + " item=" + actionItem + " need=" + actionNeed); save();
	}

	// ---- main phase machine ----
	private static void step(Minecraft mc) {
		long t0 = System.currentTimeMillis();
		switch (Phase.valueOf(s.phase)) {
			case PRECHECK -> stepPrecheck(mc);
			case HOME -> stepHome(mc);
			case BOOTSTRAP -> stepBootstrap(mc);
			case PLATFORM -> stepPlatform(mc);
			case SCAN -> stepScan(mc);
			case ECONOMY -> stepEconomy(mc);
			case BUILD -> stepBuild(mc);
			case RECOVERY -> stepRecovery(mc);
			case DONE, FAILED -> active = false;
		}
		if (active && System.currentTimeMillis() - t0 > 40) BlueprintMod.LOG.info("workflow step {} took {} ms", s.phase, System.currentTimeMillis() - t0);
	}

	private static void stepPrecheck(Minecraft mc) {
		if (mc.gui.screen() != null) { fail("a screen is open (" + mc.gui.screen().getTitle().getString() + "); close it and press Start again"); return; }
		SiteCheck.Result r = SiteCheck.check(mc, BlueprintMod.placement, s.referenceY);
		if (!r.ok()) { fail(r.why()); return; }
		setPhase(Phase.HOME); log("site check passed, nearest land reference=" + r.minLand());
	}

	private static Set<String> homesBefore = new HashSet<>();
	private static String newHomeLabel = "", sellPhase = "";
	private static int sellStartMsg, transferred, sellStackCount, sellSlot;
    private static boolean saleStack(ItemStack st){
        return !st.isEmpty() && BlueprintAccounting.id(st.getItem()).equals(actionItem)
            && !st.isDamageableItem() && !st.has(net.minecraft.core.component.DataComponents.FOOD)
            && ItemStack.isSameItemSameComponents(st,new ItemStack(st.getItem()));
    }

	private static void stepHome(Minecraft mc) {
		// Actual DonutSMP home syntax: /home <name>, /sethome <name> sets an unnamed slot (Home N);
		// a named home is made/renamed in the /home dialog (New Home -> Home N -> Rename -> text -> Save).
		if (s.sub.isEmpty()) { s.sub = "probe"; s.retries = 0; save(); send(mc, "home_probe", "home " + s.homeName); return; }
		switch (s.sub) {
			case "probe" -> {
				if (!cmdTag.isEmpty()) return;
				if (cmdFail.isEmpty()) { s.sub = ""; setPhase(Phase.BOOTSTRAP); log("home " + s.homeName + " exists"); return; }
				String f = cmdFail; cmdFail = ""; log("home " + s.homeName + " missing (" + f + "), creating via dialog");
				s.sub = "close"; s.retries = 0; save();
			}
			case "close" -> {
				if (ScreenControl.closeOne(mc)) { waitTicks++; if (waitTicks < 3) return; waitTicks = 0; return; }
				s.sub = "open"; save();
			}
			case "open" -> {
				if (mc.gui.screen() == null && s.retries == 0) { s.retries = 1; mc.getConnection().sendCommand("home"); waitTicks = 0; save(); return; }
				waitTicks++;
				if (mc.gui.screen() != null && mc.gui.screen().getTitle().getString().equalsIgnoreCase("Homes")) { homesBefore.clear(); for (AbstractWidget w : ScreenControl.widgets(mc.gui.screen())) { String t = w.getMessage().getString(); if (t.matches(".*\\bHome \\d+.*")) homesBefore.add(t); } s.sub = "new"; waitTicks = 0; save(); return; }
				if (waitTicks > 60) fail("could not open /home dialog");
			}
			case "new" -> {
				if (waitTicks == 0) { if (!ScreenControl.clickButton(mc, "New Home")) { fail("no New Home button in /home dialog"); return; } waitTicks = 1; return; }
				if (++waitTicks < 12) return;
				// find the newly added Home N button
				List<String> now = new ArrayList<>();
				for (AbstractWidget w : ScreenControl.widgets(mc.gui.screen())) { String t = w.getMessage().getString(); if (t.matches(".*\\bHome \\d+.*")) now.add(t); }
				newHomeLabel = "";
				for (String t : now) if (!homesBefore.contains(t)) newHomeLabel = t;
				if (newHomeLabel.isEmpty() && !now.isEmpty()) newHomeLabel = now.getLast();
				if (newHomeLabel.isEmpty()) { fail("New Home did not add a home slot"); return; }
				if (!ScreenControl.clickButton(mc, stripPrefix(newHomeLabel))) { fail("could not click new home " + newHomeLabel); return; }
				waitTicks = 0; s.sub = "detail"; save();
			}
			case "detail" -> {
				waitTicks++;
				if (waitTicks < 10) return;
				if (!ScreenControl.clickButton(mc, "Rename")) { fail("no Rename button for new home"); return; }
				waitTicks = 0; s.sub = "rename"; save();
			}
			case "rename" -> {
				waitTicks++;
				if (waitTicks < 10) return;
				if (!ScreenControl.setText(mc.gui.screen(), s.homeName)) { fail("no Rename text field"); return; }
				waitTicks = 0; s.sub = "save"; save();
			}
			case "save" -> {
				waitTicks++;
				if (waitTicks < 3) return;
				if (!ScreenControl.clickButton(mc, "Save")) { fail("no Save button in Rename dialog"); return; }
				waitTicks = 0; s.sub = "close2"; save();
			}
			case "close2" -> {
				if (waitTicks < 15) { waitTicks++; return; }
				if (ScreenControl.closeOne(mc)) { waitTicks = 15; return; }
				s.sub = "verify"; waitTicks = 0; save(); send(mc, "home_probe", "home " + s.homeName);
			}
			case "verify" -> {
				if (!cmdTag.isEmpty()) return;
				if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("home " + s.homeName + " still not available: " + f); return; }
				s.sub = ""; setPhase(Phase.BOOTSTRAP); log("home " + s.homeName + " created via dialog");
			}
			default -> { s.sub = ""; save(); }
		}
	}
	private static String stripPrefix(String label) { int i = label.lastIndexOf(']'); String t = i >= 0 ? label.substring(i + 1).trim() : label; return t; }

	private static void stepBootstrap(Minecraft mc) {
		// wood only matters when we lack planks/logs/crafting table
		boolean hasTable = BlueprintAccounting.count(mc, Items.CRAFTING_TABLE) > 0;
		boolean hasWood = false; for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) if (st.is(net.minecraft.tags.ItemTags.PLANKS) || st.is(net.minecraft.tags.ItemTags.LOGS)) { hasWood = true; break; }
		if (s.sub.isEmpty()) {
			if (hasTable) { setPhase(Phase.PLATFORM); return; }
			if (hasWood) { actionItem = "workflow:crafting_table"; s.sub = "craft_table"; save(); startErrand(mc, "craft_table", j -> { j.gather.busy = true; j.survival.active = true; try { boolean ok = j.gather.obtain(Items.CRAFTING_TABLE, 1, 0); return ok ? "ok: crafting table crafted" : "could not craft crafting table"; } finally { j.gather.busy = false; } }); return; }
			s.sub = "rtp_send"; s.retries = 0; save();
		}
		if (s.sub.equals("craft_table")) {
			if (BlueprintMod.printer.on()) return;
			if (!jobFinished) return; jobFinished = false;
			if (jobResult.startsWith("ok")) { s.sub = ""; setPhase(Phase.PLATFORM); return; }
			fail("could not craft crafting table: " + jobResult); return;
		}
		if (s.sub.equals("rtp_send")) {
			if (s.retries >= 7) { fail("no wood found after /rtp retries"); return; }
			s.retries++; s.sub = "rtp_wait"; save(); send(mc, "rtp", "rtp"); return;
		}
		if (s.sub.equals("rtp_wait")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; log("/rtp failed: " + f); s.sub = "rtp_send"; save(); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "rtp_settle"; waitTicks = 0; save(); return;
		}
		if (s.sub.equals("rtp_settle")) { if (++waitTicks < 25) return; s.sub = "harvest"; save(); startErrand(mc, "harvest_wood", j -> { j.survival.active = true; j.gather.busy = true; try { boolean ok = j.survival.logs(8); if (ok) ok = j.gather.obtain(Items.CRAFTING_TABLE, 1, 0); return ok ? "ok: wood and table" : "no wood here"; } finally { j.gather.busy = false; } }); return; }
		if (s.sub.equals("harvest")) {
			if (BlueprintMod.printer.on()) return;
			if (!jobFinished) return; jobFinished = false;
			if (jobResult.startsWith("ok")) { s.sub = "return"; save(); send(mc, "home_go", "home " + s.homeName); return; }
			s.sub = "rtp_send"; save(); return;
		}
		if (s.sub.equals("return")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("could not return /home " + s.homeName + ": " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = ""; setPhase(Phase.PLATFORM); return;
		}
		if (hasTable) { s.sub = ""; setPhase(Phase.PLATFORM); }
	}

	private static WorkflowStorage.Layout currentLayout(Minecraft mc) {
		if (layout == null) {
			BlockPos af = anchorFloor;
			if (af == null) af = feet(mc).below();
			layout = WorkflowStorage.layout(mc, BlueprintMod.placement, af);
		}
		return layout;
	}

	private static void stepPlatform(Minecraft mc) {
		WorkflowStorage.Layout l = currentLayout(mc);
		if (s.platformBuilt) {
			// make sure chests are marked and continue with the saved phase
			WorkflowStorage.markChests(mc, l); setPhase(Phase.SCAN); return;
		}
		if (s.sub.isEmpty()) {
			Map<String, Integer> miss = WorkflowStorage.missingItems(mc, l, s.stored);
			if (!miss.isEmpty() || helperDirt(mc) < DIRT_HELP) { // obtain station/floor/helper items first
				s.resumePhase = Phase.PLATFORM.name(); setPhase(s.scanned ? Phase.ECONOMY : Phase.SCAN); return;
			}
			Placement syn = WorkflowStorage.synthetic(l); save(); startPrinter(mc, syn, "platform"); return;
		}
		if (s.sub.equals("platform")) {
			if (BlueprintMod.printer.on()) return;
			if (!jobFinished) return; jobFinished = false;
			boolean ok = lastJobStatus.equals("complete") || lastJobStatus.startsWith("built, but temporary blocks");
			if (!ok) {
				if (lastJobStatus.startsWith("incomplete") && s.platformRetries < 3 && WorkflowStorage.missingItems(mc, l, s.stored).isEmpty()) {
					s.platformRetries++; layout = null; s.sub = ""; save();
					log("platform incomplete (" + lastJobStatus + "), regenerating from placed blocks, retry " + s.platformRetries);
					return;
				}
				fail("platform build failed: " + lastJobStatus); return;
			}
			if (!lastJobStatus.startsWith("complete")) log("platform build note: " + lastJobStatus);
			s.platformRetries = 0;
			int marked = WorkflowStorage.markChests(mc, l);
            if(marked!=l.chests.size()){ fail("platform storage incomplete");return; }
            s.platformBuilt = true;
			s.chests.clear(); for (BlockPos c : l.chests) s.chests.add(new int[]{c.getX(), c.getY(), c.getZ()});
			s.sub = ""; save(); log("platform built, marked chests " + marked);
			// deposit surplus for free slots; keep tools/food/dirt/bucket on player
			s.sub = "deposit"; save(); startErrand(mc, "deposit", j -> WorkflowStorage.depositAll(j, l.chests, Set.of("minecraft:dirt", "minecraft:bucket", "minecraft:water_bucket"), s.stored)); return;
		}
		if (s.sub.equals("deposit")) {
			if (BlueprintMod.printer.on()) return;
			if (!jobFinished) return; jobFinished = false; log("after platform: " + jobResult + " stored=" + s.stored);
			s.sub = ""; setPhase(Phase.SCAN); return;
		}
	}

	private static List<String> storedChests(Minecraft mc) {
		if (s.chests.isEmpty()) return List.of();
		List<BlockPos> out = new ArrayList<>(); for (int[] c : s.chests) out.add(new BlockPos(c[0], c[1], c[2]));
		return List.of();
	}

	private static final int DIRT_HELP = 64;
	private static int helperDirt(Minecraft mc) {
		return BlueprintAccounting.count(mc, Items.DIRT) + s.stored.getOrDefault(BlueprintAccounting.id(Items.DIRT), 0);
	}

	private static void addExtraNeeds(Minecraft mc, Map<String, Integer> need) {
		// helper dirt is always part of the need, so the economy never sells the scaffolding stock
		need.merge(BlueprintAccounting.id(Items.DIRT), DIRT_HELP, Integer::sum);
		// storage/station requirements until the platform is built
		if (!s.platformBuilt) {
			WorkflowStorage.Layout l = currentLayout(mc);
			l.items.forEach((k, v) -> need.merge(k, v, Integer::sum));
		} else {
			boolean bucket = BlueprintAccounting.count(mc, Items.BUCKET) > 0 || BlueprintAccounting.count(mc, Items.WATER_BUCKET) > 0 || s.stored.getOrDefault("minecraft:bucket", 0) > 0 || s.stored.getOrDefault("minecraft:water_bucket", 0) > 0;
			if (!bucket) need.merge("minecraft:bucket", 1, Integer::sum);
		}
	}

	private static Map<String, Integer> currentNeed(Minecraft mc) {
		Map<String, Integer> need = BlueprintAccounting.need(mc, BlueprintMod.placement);
		addExtraNeeds(mc, need);
		return need;
	}

	private static Map<String, Integer> currentDeficits(Minecraft mc) {
		return BlueprintAccounting.deficits(currentNeed(mc), BlueprintAccounting.bag(mc), s.stored);
	}

	/** Items the player owns that neither the blueprint nor the platform layout needs at all. */
	private static Map<String, Integer> pureSurplus(Minecraft mc) {
		Map<String, Integer> need = currentNeed(mc), have = new LinkedHashMap<>(BlueprintAccounting.bag(mc));
		s.stored.forEach((k, v) -> have.merge(k, Math.max(0,v-s.protectedStock.getOrDefault(k,0)), Integer::sum));
		Map<String, Integer> out = new LinkedHashMap<>();
		for (var e : have.entrySet()) if (!need.containsKey(e.getKey()) && e.getValue() > 0) out.put(e.getKey(), e.getValue());
		return out;
	}

	/** Short diagnostic line for the local command inbox (@diag). */
	public static String diagnose(Minecraft mc) {
		if (mc.player == null || mc.level == null) return "workflow diag: no world";
		Map<String, Integer> need = currentNeed(mc), deficits = currentDeficits(mc), surplus = pureSurplus(mc);
		StringBuilder b = new StringBuilder("workflow diag: phase=").append(s.phase).append(" sub=").append(s.sub)
			.append(" rawBalance=").append(s.rawBalance).append(" moneyPerHour=").append(String.format(Locale.ROOT, "%.0f", s.moneyPerHour))
			.append(" platformBuilt=").append(s.platformBuilt).append(" chests=").append(s.chests.size());
		b.append(" | deficits=").append(deficits);
		b.append(" | surplus=").append(surplus);
		b.append(" | buyUnit=").append(s.buyUnit);
		b.append(" | buyCost=").append(s.buyCost).append(" can=").append(s.buyCan);
		b.append(" | sellUnit=").append(s.sellUnit).append(" sellFailed=").append(s.sellFailed);
		b.append(" | stored=").append(s.stored).append(" failedIds=").append(s.failedIds);
		return b.toString();
	}

	private static String readStorage(Job j) {
        Set<BlockPos> visited=new HashSet<>();
        Map<String,Integer> snapshot=new LinkedHashMap<>();
        for(BlockPos chest:chestList()){
            if(!j.level.hasChunkAt(chest))return "unloaded chest "+chest.toShortString();
            var state=j.level.getBlockState(chest);
            if(!Supply.chest(state))return "missing chest "+chest.toShortString();
            if(!visited.add(chest))continue;
            visited.add(Supply.half(chest,state));
            var items=j.supply.inspectStock(chest);
            if(items==null)return "cannot read marked chest "+chest.toShortString();
            items.forEach((item,n)->snapshot.merge(BlueprintAccounting.id(item),n,Integer::sum));
        }
        // Only commit a complete snapshot. Newly discovered stock can be built with,
        // but is never added to the workflow's sale allowance.
        Map<String,Integer> reserved=new LinkedHashMap<>();
        snapshot.forEach((id,n)->{
            int known=Math.max(0,s.stored.getOrDefault(id,0)-s.protectedStock.getOrDefault(id,0));
            if(n>known)reserved.put(id,n-known);
        });
        s.protectedStock=reserved;s.stored=snapshot;
        return "storage checked";
    }

    private static void stepScan(Minecraft mc) {
        if(s.sub.isEmpty() && !s.chests.isEmpty()){
            startErrand(mc,"check_storage",Workflow::readStorage);
            return;
        }
        if(s.sub.equals("check_storage")){
            if(!jobFinished)return;
            jobFinished=false;
            if(!"storage checked".equals(jobResult)){fail("storage scan stopped: "+jobResult);return;}
            s.sub="";
        }
        if (s.sub.isEmpty()) {
			lastDeficits = currentDeficits(mc);
			// subtract items already known failed for harvest? still need; leave in deficits
			if (lastDeficits.isEmpty()) { finishScanNoDeficits(); return; }
			s.sub = "balance"; save(); send(mc, "balance", "balance"); return;
		}
		if (s.sub.equals("balance")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("cannot read raw balance: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "shop_scan"; save(); startShopScan(mc, lastDeficits); return;
		}
		if (s.sub.equals("shop_scan")) {
			if (BlueprintMod.printer.on()) return;
			if (!jobFinished) return; jobFinished = false;
			readScanResults(mc);
			s.sub = ""; setPhase(Phase.ECONOMY); return;
		}
	}

	private static void startShopScan(Minecraft mc, Map<String, Integer> deficits) {
		List<Shopper.Wish> wishes = new ArrayList<>();
		for (var e : deficits.entrySet()) { Item it = BlueprintAccounting.item(e.getKey()); if (it != null && it != Items.AIR) wishes.add(new Shopper.Wish(e.getKey(), BlueprintAccounting.name(it), e.getValue())); }
		s.buyUnit.clear(); s.buyCost.clear(); s.buyCan.clear();
		if (wishes.isEmpty()) { jobResult = "nothing to scan"; jobFinished = true; return; }
		jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; s.sub = "shop_scan";
		boolean ok = BlueprintMod.shop.remote(wishes, false, 1e12);
		if (!ok) { jobPending = false; fail("shop scan did not start: " + String.join(" / ", BlueprintMod.shop.answer)); }
	}

	private static void readScanResults(Minecraft mc) {
		Map<String, Integer> deficits = lastDeficits;
		Shopper sh = BlueprintMod.shop.shopper();
		JsonArray arr = new JsonArray();
		for (Shopper.Line l : BlueprintMod.shop.list()) {
			int can = l.can(); double cost = l.cost(); double unit = can > 0 && cost > 0 ? cost / can : Double.NaN;
			if (deficits.containsKey(l.id()) && can > 0 && cost > 0 && !Double.isNaN(unit) && unit > 0) {
				s.buyUnit.put(l.id(), unit); s.buyCost.put(l.id(), cost); s.buyCan.put(l.id(), can);
			}
			JsonObject o = new JsonObject(); o.addProperty("id", l.id()); o.addProperty("name", l.name()); o.addProperty("need", l.need()); o.addProperty("can", l.can()); o.addProperty("cost", l.cost()); o.addProperty("highest", l.highest()); o.addProperty("unit", Double.isNaN(unit) ? null : unit); arr.add(o);
		}
		JsonObject root = new JsonObject(); root.add("items", arr); root.addProperty("rawBalance", s.rawBalance); root.addProperty("boardBalance", sh == null ? null : sh.balance);
		try { Files.createDirectories(DIR); Files.writeString(PRICES, GSON.toJson(root), StandardCharsets.UTF_8); } catch (IOException e) { BlueprintMod.LOG.warn("price-scan.json {}", e.getMessage()); }
		log("price scan items=" + arr.size() + " rawBalance=" + s.rawBalance + " answer=" + String.join(" | ", BlueprintMod.shop.answer));
		s.scanned = true; save();
	}

	private static void finishScanNoDeficits() {
		if (!s.platformBuilt) { setPhase(Phase.PLATFORM); return; }
		setPhase(Phase.BUILD);
	}

	private static void stepEconomy(Minecraft mc) {
		if (s.sub.isEmpty()) {
			if (!s.platformBuilt && helperDirt(mc) >= DIRT_HELP && WorkflowStorage.missingItems(mc, currentLayout(mc), s.stored).isEmpty()) { setPhase(Phase.PLATFORM); return; }
			Map<String, Integer> deficits = currentDeficits(mc);
			lastDeficits = deficits;
			if (deficits.isEmpty()) { setPhase(s.platformBuilt ? Phase.BUILD : Phase.PLATFORM); return; }
			Map<String, Integer> surplus = pureSurplus(mc);
			boolean hasDiamond = BlueprintAccounting.count(mc, Items.DIAMOND_PICKAXE) > 0;
			Set<String> urgent = new LinkedHashSet<>();
			if (!s.platformBuilt) {
				urgent.addAll(WorkflowStorage.missingItems(mc, currentLayout(mc), s.stored).keySet());
				if (helperDirt(mc) < DIRT_HELP) urgent.add(BlueprintAccounting.id(Items.DIRT));
			}
			lastPlan = Economy.plan(deficits, s.buyUnit, s.buyCost, s.buyCan, surplus, s.sellUnit, s.sellFailed, s.rawBalance, s.moneyPerHour, hasDiamond, urgent);
			save();
			if (lastPlan.isEmpty()) { fail("no economy task available; missing " + deficits); return; }
			Economy.Task t = lastPlan.get(0); actionItem = t.id(); actionNeed = t.amount(); actionCost = t.cost();
			log("task " + t.kind() + " " + t.id() + " x" + t.amount() + " cost=" + String.format(Locale.ROOT, "%.2f", t.cost()) + " why=" + t.why() + " budget=" + String.format(Locale.ROOT, "%.0f", Math.max(0, s.rawBalance - Economy.RESERVE)));
			switch (t.kind()) {
				case SELL -> { s.sub = "do_sell"; save(); doSell(mc, t); }
				case BUY -> { s.sub = "do_buy"; save(); doBuy(mc, t); }
				case HARVEST, CRAFT -> { s.sub = "do_harvest"; s.retries = 0; save(); }
				case UPGRADE -> { s.sub = "do_upgrade"; save(); startErrand(mc, "do_upgrade", j -> { j.survival.active = true; boolean ok = j.survival.supply(Items.DIAMOND_PICKAXE, 1); return ok ? "ok: upgraded" : "upgrade failed"; }); }
			}
			return;
		}
		switch (s.sub) {
			case "do_sell", "sell_withdraw", "sell_balance", "sell_home", "sell_done" -> stepSell(mc);
			case "do_buy", "buy_wait", "buy_deposit", "buy_balance" -> stepBuy(mc);
			case "do_harvest", "harvest_rtp_send", "harvest_rtp_wait", "harvest_settle", "harvest_work", "harvest_home", "harvest_check" -> stepHarvest(mc);
			case "rescan_wait" -> stepRescan(mc);
			case "do_upgrade" -> {
				if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
				s.sub = ""; if (jobResult.startsWith("ok")) { setPhase(Phase.ECONOMY); } else fail("upgrade failed: " + jobResult);
			}
			default -> { log("economy: unexpected sub '" + s.sub + "', replanning"); s.sub = ""; save(); }
		}
	}

	// ---- economy actions ----
	private static void doSell(Minecraft mc, Economy.Task t) {
		actionItem = t.id(); actionNeed = t.amount(); actionCost = t.cost();
		sellPhase = "open"; transferred = 0; sellBalanceBefore = s.rawBalance; sellStartedAt = System.currentTimeMillis(); sellMsgs = ""; save();
	}

	private static void stepSell(Minecraft mc) {
		if (s.sub.equals("do_sell") || s.sub.equals("sell_withdraw")) {
			if (sellPhase.equals("open")) {
				int have = BlueprintAccounting.count(mc, BlueprintAccounting.item(actionItem));
				if (have <= 0) {
					int stored = s.stored.getOrDefault(actionItem, 0);
					if (stored > 0) { sellPhase = "withdraw"; save(); startErrand(mc, "sell_withdraw", j -> WorkflowStorage.withdraw(j, Map.of(actionItem, Math.min(actionNeed, stored)), s.stored)); return; }
					// nothing left to sell: replan and never retry this item
					s.sellFailed.add(actionItem); log("sell: nothing left of " + actionItem); s.sub = ""; setPhase(Phase.ECONOMY); return;
				}
				if (mc.gui.screen() != null) { ScreenControl.closeOne(mc); return; }
				mc.getConnection().sendCommand("sell"); sellPhase = "wait_sell"; waitTicks = 0; save(); return;
			}
			if (sellPhase.equals("withdraw")) {
				if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
				if (BlueprintAccounting.count(mc, BlueprintAccounting.item(actionItem)) <= 0) { s.sellFailed.add(actionItem); log("sell: withdraw brought no " + actionItem + " (" + jobResult + ")"); s.sub = ""; setPhase(Phase.ECONOMY); return; }
				sellPhase = "open"; save(); return;
			}
			if (sellPhase.equals("wait_sell")) {
				waitTicks++;
				if (mc.gui.screen() instanceof AbstractContainerScreen<?> c && c.getTitle().getString().equalsIgnoreCase("Sell")) { sellPhase = "pick"; waitTicks = 0; save(); return; }
				if (waitTicks > 80) fail("sell screen did not open");
				return;
			}
			if (sellPhase.equals("pick") || sellPhase.equals("place") || sellPhase.equals("verify") || sellPhase.equals("confirm")) {
				if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> sc) || !sc.getTitle().getString().equalsIgnoreCase("Sell")) { fail("sell screen closed unexpectedly"); return; }
				if(!(sc.getMenu() instanceof net.minecraft.world.inventory.ChestMenu menu) || menu.getRowCount()!=6){
                    fail("unexpected sell grid");return;
                }
                if (sellPhase.equals("pick")) {
					if (waitTicks > 0) { waitTicks--; return; }
					if(!menu.getCarried().isEmpty()){fail("unexpected item on cursor");return;}
                    int own = -1, count = 0;
					for (var sl : sc.getMenu().slots) if (sl.container instanceof net.minecraft.world.entity.player.Inventory && saleStack(sl.getItem()) && sl.getItem().getCount()<=actionNeed-transferred) { own = sl.index; count = sl.getItem().getCount(); break; }
					if(own<0 && transferred==0){
                        ScreenControl.closeOne(mc);s.sellFailed.add(actionItem);setPhase(Phase.ECONOMY);return;
                    }
                    if (own < 0) { sellPhase = "confirm"; save(); return; }
					sellStackCount = count;
					ScreenControl.clickSlot(mc, own, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
					sellPhase = "place"; waitTicks = 3; save(); return;
				}
				if (sellPhase.equals("place")) {
					if (waitTicks > 0) { waitTicks--; return; }
					if(!saleStack(menu.getCarried())||menu.getCarried().getCount()!=sellStackCount){fail("sale pickup changed");return;}
                    int top = -1;
					for (var sl : sc.getMenu().slots) if (sl.index < 53 && sl.index >= 0 && sl.getItem().isEmpty()) { top = sl.index; break; }
					if (top < 0) { fail("sell grid is full"); return; }
					ScreenControl.clickSlot(mc, top, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
					sellSlot=top;sellPhase="verify";waitTicks=4;return;
                }
                if(sellPhase.equals("verify")){
                    if(waitTicks > 0){waitTicks--;return;}
                    ItemStack placed=menu.getSlot(sellSlot).getItem();
                    if(!menu.getCarried().isEmpty()||!saleStack(placed)||placed.getCount()!=sellStackCount){
                        fail("sale transfer unconfirmed");return;
                    }
                    transferred+=sellStackCount;sellPhase="pick";save();return;
				}
				if (sellPhase.equals("confirm")) {
					if (waitTicks > 0) { waitTicks--; return; }
					if(!menu.getCarried().isEmpty() || transferred<=0 || transferred>actionNeed || menu.getSlot(53).getItem().isEmpty()){fail("invalid sale confirmation");return;}
                    sellStartMsg = msgCount();
					ScreenControl.clickSlot(mc, 53, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
					sellPhase = "confirm_wait"; waitTicks = 12; save(); return;
				}
			}
			if (sellPhase.equals("confirm_wait")) {
				if (waitTicks > 0) { waitTicks--; return; }
				List<String> newMsgs = since(sellStartMsg); sellMsgs = newMsgs.toString(); log("sell result msgs=" + newMsgs);
				if (mc.gui.screen() != null) ScreenControl.closeOne(mc);
				s.sellVerified = false; save();
				s.sub = "sell_balance"; save(); send(mc, "balance", "balance"); return;
			}
		}
		if (s.sub.equals("sell_balance")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("balance after sell failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			double after = s.rawBalance, before = sellBalanceBefore, proceeds = after - before;
			if (transferred <= 0 || proceeds <= 0) {
				s.sellFailed.add(actionItem);
				log("sell produced nothing: item=" + actionItem + " transferred=" + transferred + " balance " + before + " -> " + after + " msgs=" + sellMsgs);
			} else {
				double unit = proceeds / transferred; s.sellUnit.put(actionItem, unit);
				long ms = Math.max(1, System.currentTimeMillis() - sellStartedAt);
				double perHour = proceeds / (ms / 3_600_000.0);
				s.sellVerified=true; s.sellForm="sell_gui";
                if (perHour > s.moneyPerHour) s.moneyPerHour = perHour;
				log("sold " + transferred + " " + actionItem + " for " + String.format(Locale.ROOT, "%.2f", proceeds) + " (unit " + String.format(Locale.ROOT, "%.2f", unit) + ", moneyPerHour " + String.format(Locale.ROOT, "%.0f", s.moneyPerHour) + ")");
			}
			s.sub = "sell_home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("sell_home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("home after sell failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "sell_done"; waitTicks = 0; save(); return;
		}
		if (s.sub.equals("sell_done")) {
			if (++waitTicks < 15) return;
			s.sub = ""; s.retries = 0; setPhase(Phase.ECONOMY);
		}
	}

	private static void doBuy(Minecraft mc, Economy.Task t) {
		actionItem = t.id(); actionNeed = t.amount(); actionCost = t.cost();
		Item item = BlueprintAccounting.item(actionItem);
		actionBefore = item == null ? 0 : BlueprintAccounting.count(mc, item);
		List<Shopper.Wish> w = List.of(new Shopper.Wish(t.id(), BlueprintAccounting.name(item), t.amount()));
		double cap = Math.min(t.cost(), s.rawBalance - Economy.RESERVE);
        if (!Double.isFinite(cap) || cap <= 0 || cap < t.cost() || t.amount() <= 0) { fail("purchase outside available budget"); return; }
		jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; s.sub = "buy_wait"; save();
		boolean ok = BlueprintMod.shop.remoteBuy(w, cap);
		if (!ok) {
			jobPending = false; log("buy did not start: " + String.join(" / ", BlueprintMod.shop.answer));
			s.buyUnit.remove(actionItem); s.buyCost.remove(actionItem); s.buyCan.remove(actionItem);
			s.sub = ""; save();
		}
	}
	private static void stepBuy(Minecraft mc) {
		if (s.sub.equals("buy_wait")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			log("buy result " + jobResult + " | answer=" + String.join(" / ", BlueprintMod.shop.answer));
			Item item = BlueprintAccounting.item(actionItem);
			int gain = (item == null ? 0 : BlueprintAccounting.count(mc, item)) - actionBefore;
			// the scanned lot is used up for planning either way; a new scan can price any remainder later
			s.buyUnit.remove(actionItem); s.buyCost.remove(actionItem); s.buyCan.remove(actionItem);
			if (gain <= 0) {
				log("no delivery confirmed for " + actionItem + "; refresh balance before further spending");
                s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return;
			}
			log("bought " + gain + " " + actionItem + " (wanted lot " + actionNeed + ")");
			if (!s.chests.isEmpty()) { s.sub = "buy_deposit"; save(); startErrand(mc, "buy_deposit", j -> WorkflowStorage.depositAll(j, chestList(), Set.of("minecraft:dirt", "minecraft:bucket", "minecraft:water_bucket"), s.stored)); return; }
			s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return;
		}
		if (s.sub.equals("buy_deposit")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			log("after buy deposit: " + jobResult);
			s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return;
		}
		if (s.sub.equals("buy_balance")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("balance after buy failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = ""; setPhase(Phase.ECONOMY); return;
		}
	}
	private static List<BlockPos> chestList() { List<BlockPos> l = new ArrayList<>(); for (int[] c : s.chests) l.add(new BlockPos(c[0], c[1], c[2])); return l; }

	private static void stepHarvest(Minecraft mc) {
		if (s.sub.equals("do_harvest")) {
			// start by checking if we are at home; go /rtp for resources
			s.sub = "harvest_rtp_send"; save(); return;
		}
		if (s.sub.equals("harvest_rtp_send")) {
			if (s.retries >= 5) { fail("harvest: /rtp failed for " + actionItem); return; }
			s.retries++; s.sub = "harvest_rtp_wait"; save(); send(mc, "rtp", "rtp"); return;
		}
		if (s.sub.equals("harvest_rtp_wait")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; log("harvest /rtp failed: " + f); s.sub = "harvest_rtp_send"; save(); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "harvest_settle"; waitTicks = 0; save(); return;
		}
		if (s.sub.equals("harvest_settle")) { if (++waitTicks < 25) return; s.sub = "harvest_work"; save();
			Item item = BlueprintAccounting.item(actionItem); int amount = actionNeed;
			startErrand(mc, "harvest_work", j -> {
				j.survival.active = true; j.gather.busy = true; j.gather.bulk = true;
				try {
					if (item == null) return "failed: unknown item " + actionItem;
					int before = j.count(item), target = before + amount, stall = 0;
					for (int iter = 0; iter < 4096 && j.count(item) < target; iter++) {
						int was = j.count(item);
						int ask = Math.min(target, was + 64); // small batches keep furnace loads and craft grids safe
						j.survival.supply(item, ask);
						if (j.count(item) <= was) {
							if (++stall >= 2) break;
							j.gather.lookAround(null, false);
						} else stall = 0;
					}
					int got = j.count(item) - before;
					return (got > 0 ? "ok: harvested " : "failed: harvest ") + actionItem + " +" + got + "/" + amount;
				} finally { j.gather.busy = false; j.gather.bulk = false; }
			}); return;
		}
		if (s.sub.equals("harvest_work")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			s.sub = "harvest_home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("harvest_home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("home after harvest failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "harvest_check"; save(); return;
		}
		if (s.sub.equals("harvest_check")) {
			// count if progress happened; jobResult was overwritten by command? keep saved? use s.stored? check inventory still has or item; we rely on deficits next
			if (jobResult.startsWith("ok")) { s.retries = 0; s.sub = ""; setPhase(Phase.ECONOMY); }
			else {
				int fails = s.failedIds.merge(actionItem, 1, Integer::sum);
				if (fails >= 2) {
					if (s.rescanned.add(actionItem)) {
						log("harvest failed twice for " + actionItem + "; scanning its AH price before giving up");
						s.failedIds.remove(actionItem); startRescan(mc, actionItem); return;
					}
					fail("cannot harvest/craft " + actionItem + ": " + jobResult); return;
				}
				s.retries = 0; s.sub = ""; setPhase(Phase.ECONOMY);
			}
		}
	}

	private static void startRescan(Minecraft mc, String id) {
		Item it = BlueprintAccounting.item(id);
		if (it == null || it == Items.AIR) { fail("cannot price unknown item " + id); return; }
		s.buyUnit.remove(id); s.buyCost.remove(id); s.buyCan.remove(id);
		s.sub = "rescan_wait"; s.retries = 0; jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; save();
		boolean ok = BlueprintMod.shop.remote(List.of(new Shopper.Wish(id, BlueprintAccounting.name(it), Math.max(1, actionNeed))), false, 1e12);
		if (!ok) { jobPending = false; fail("price scan for " + id + " did not start: " + String.join(" / ", BlueprintMod.shop.answer)); }
	}

	private static void stepRescan(Minecraft mc) {
		if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
		double unit = Double.NaN, cost = 0; int can = 0;
		for (Shopper.Line l : BlueprintMod.shop.list()) if (l.id().equals(actionItem) && l.can() > 0 && l.cost() > 0) { cost = l.cost(); can = l.can(); unit = cost / can; break; }
		if (!Double.isNaN(unit)) { s.buyUnit.put(actionItem, unit); s.buyCost.put(actionItem, cost); s.buyCan.put(actionItem, can); log("single scan " + actionItem + ": can=" + can + " cost=" + cost + " unit=" + unit); }
		else log("single scan " + actionItem + " found no offers: " + String.join(" / ", BlueprintMod.shop.answer));
		s.sub = ""; setPhase(Phase.ECONOMY);
	}

	private static void stepBuild(Minecraft mc) {
		if (s.sub.isEmpty()) {
			Map<String, Integer> deficits = currentDeficits(mc);
			if (!deficits.isEmpty()) { lastDeficits = deficits; setPhase(Phase.SCAN); return; }
			SiteCheck.Result r = SiteCheck.check(mc, BlueprintMod.placement, s.referenceY);
			if (!r.ok()) { fail(r.why()); return; }
			// make sure we are home and standable before the real build
			if (!cmdTag.isEmpty()) return;
			s.sub = "home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("home before build failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = "building"; save(); startPrinter(mc, BlueprintMod.placement, "building"); return;
		}
		if (s.sub.equals("building")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			String st = lastJobStatus == null ? "" : lastJobStatus;
			log("real build stopped: " + st);
			if(st.startsWith("complete except")){fail("build has skipped blocks: "+st);return;}
            if (st.equals("complete")) { setPhase(Phase.DONE); active = false; statusText = "workflow complete"; save(); return; }
			if (st.startsWith("needs more") || st.startsWith("incomplete")) {
				s.buildFails++; if (s.buildFails > 12) { fail("build stalled: " + st); return; }
				s.sub = ""; setPhase(Phase.SCAN); return;
			}
			s.resumePhase = Phase.BUILD.name(); s.sub = ""; setPhase(Phase.RECOVERY); s.sub = "wait_respawn"; save();
		}
	}

	private static void stepRecovery(Minecraft mc) {
		if (s.sub.equals("wait_respawn") || s.sub.isEmpty()) {
			if (mc.player == null || !mc.player.isAlive()) return;
			if (mc.gui.screen() != null) { try { if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.player.closeContainer(); else mc.gui.setScreen(null); } catch (Throwable ignored) {} return; }
			s.sub = "home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("recovery /home " + s.homeName + " failed: " + f); return; }
			// if already home and command ignored/timed out? home_go checks dist; continue when cmd done
			if (!cmdTag.isEmpty()) return;
			SiteCheck.Result r = SiteCheck.check(mc, BlueprintMod.placement, s.referenceY);
			if (!r.ok()) { fail("recovery site check: " + r.why()); return; }
			Phase p = s.resumePhase.isEmpty() ? Phase.PRECHECK : Phase.valueOf(s.resumePhase); s.resumePhase = ""; s.sub = ""; setPhase(p); return;
		}
	}

	private static String planSummary() {
		StringBuilder b = new StringBuilder(); for (Economy.Task t : lastPlan) b.append(t.kind()).append(':').append(t.id()).append('x').append(t.amount()).append(' '); return b.toString();
	}
}
