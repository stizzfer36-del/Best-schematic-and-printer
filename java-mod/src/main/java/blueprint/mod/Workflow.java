package blueprint.mod;

import blueprint.mod.Printer.Job;
import blueprint.mod.core.market.*;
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
	private static String actionItem = ""; private static int actionNeed; private static double sellBalanceBefore, sellStepBefore; private static int sellLeft; private static String sellMsgs = "";
	/** What was for sale at the last look; looked: there was one since the workflow was started. */
	private static final Map<String, Quote> quotes = new HashMap<>(); private static boolean looked;
	/** All that was seen of it is bought; there may be more by now. */
	private static final Set<String> emptied = new HashSet<>();
	private static final HowMade ways = new HowMade();
	/** What the running task uses from the stock, whether it is a tool upgrade, when it began (in active ticks), how long its errand worked, and what came of it. */
	private static Map<String, Integer> actionParts = Map.of(); private static boolean actionUpgrade; private static long actionFrom; private static int workTicks; private static volatile int workGot; private static int buyMsg;
	/** Older quotes are looked up again before money is spent on them. */
	private static final long OLD = 10 * 60_000L;
	private static final String HELD = "workflow", PARTS = "workflow:parts", PICK = "minecraft:diamond_pickaxe";

	/** Persistent state saved after every sub-step. */
	private static final class State {
		String key = "", phase = "PRECHECK", sub = "", homeName = "build", lastError = "", sellForm = "", resumePhase = "";
		int referenceY, anchorFeetX, anchorFeetY, anchorFeetZ, anchorFloorX, anchorFloorY, anchorFloorZ;
		double rawBalance = -1, earned = 0; long activeTicks = 0; // what was sold since the start, and all the time worked for it
		boolean platformBuilt, sellVerified, scanned;
		int platformRetries;
		int retries, harvestFails, buildFails;
		Map<String, Double> sellUnit = new LinkedHashMap<>();
		Map<String,Integer> protectedStock = new LinkedHashMap<>();
        Map<String, Integer> stored = new LinkedHashMap<>(), parts = new LinkedHashMap<>(); // parts: ingredients that were bought for making something
		Tries tries = new Tries();
		/** A purchase that is not settled yet; stoppedAt: the workflow had to stop over it, and the player started again. */
		Delivery.Open open; boolean stoppedAt;
		/** The same of other servers, and what went wrong with buying there. */
		Unsettled elsewhere = new Unsettled();
		double balanceStep; int seq; String blocker = ""; // blocker: what the Printer last stopped for
		/** Only read from files of older versions. */
		Set<String> sellFailed = new LinkedHashSet<>(), rescanned = new LinkedHashSet<>();
		List<int[]> chests = new ArrayList<>();
	}

	public static boolean active() { return active; }
	/** It is at the sell screen or finds out what that paid. */
	static boolean selling() { return active && s.sub != null && (s.sub.equals("do_sell") || s.sub.startsWith("sell_")); }
	/** A listing was sold: that too is what the work brings in. */
	/** What an hour of work was measured to earn; 0 when not known. */
	static double hourValue() { return Economy.perHour(s.earned, s.activeTicks / 20.0); }
	static void earned(double money) { if (active) s.earned += money; }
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

	static String key(Placement p) { return p == null || BlueprintMod.permission.here()==null || Minecraft.getInstance().level==null ? "" : BlueprintMod.permission.here().id()+"|"+Minecraft.getInstance().level.dimension().identifier()+"|"+(p.file==null?p.bp.name:p.file.toAbsolutePath()) + "|" + p.origin.toShortString() + "|" + p.rotation.name() + "|" + p.mirror.name(); }

	/** Called by BlueprintMod when Start print is pressed (or again while paused). */
	public static boolean startOrResume() {
		Minecraft mc = Minecraft.getInstance(); Placement p = BlueprintMod.placement;
		if (mc.player == null || mc.level == null || p == null || p.visible.isEmpty()) { statusText = "workflow: no blueprint"; return false; }
		if (active) return true;
		State loaded = load();
		if (loaded != null && key(p).equals(loaded.key) && !loaded.phase.equals(Phase.DONE.name()) && !loaded.phase.equals(Phase.FAILED.name())) { s = loaded; s.sub = ""; if(Phase.ECONOMY.name().equals(s.phase))s.phase=Phase.SCAN.name(); if (s.open != null && Phase.BUILD.name().equals(s.phase)) s.phase = Phase.SCAN.name(); }
		else {
			s = new State(); s.key = key(p); s.referenceY = mc.player.blockPosition().getY(); s.phase = Phase.PRECHECK.name();
			BlockPos f = feet(mc); s.anchorFeetX = f.getX(); s.anchorFeetY = f.getY(); s.anchorFeetZ = f.getZ();
			BlockPos fl = f.below(); s.anchorFloorX = fl.getX(); s.anchorFloorY = fl.getY(); s.anchorFloorZ = fl.getZ();
			homePos = f.immutable(); anchorFloor = fl.immutable();
			// a purchase whose end is not known outlives everything else: it is settled before anything is bought there again
			if (loaded != null) { s.elsewhere = loaded.elsewhere; s.elsewhere.leave(loaded.key.substring(0, Math.max(0, loaded.key.indexOf('|'))), loaded.open, loaded.stoppedAt, loaded.tries, Phase.DONE.name().equals(loaded.phase)); }
			Unsettled.Place was = s.elsewhere.enter(here());
			if (was != null) { s.open = was.open; s.stoppedAt = was.stoppedAt; if (was.lost != null) s.tries.lost.addAll(was.lost); if (was.blocked != null) s.tries.blocked.addAll(was.blocked); }
		}
		looked = false; went = rested = false; arrived = -9999; thinking = null; recount = true; quotes.clear(); Market.past(here());
		restoreRuntime();
		active = true; jobPending = false; jobFinished = false; cmdTag = ""; statusText = "workflow started"; save(); return true;
	}

	private static void restoreRuntime() {
		homePos = new BlockPos(s.anchorFeetX, s.anchorFeetY, s.anchorFeetZ); anchorFloor = new BlockPos(s.anchorFloorX, s.anchorFloorY, s.anchorFloorZ);
		layout = null;
	}

	/** Stop key / Stop button / world change: stop the active workflow but keep the saved phase for the next Start print. */
	public static void stop(String why) {
		if (!active) return; // what it knows may be older than the file
		active = false; letGo(); if (s.sub.isEmpty() || s.phase.equals(Phase.DONE.name()) == false) s.lastError = why == null ? "" : why;
		statusText = "workflow paused: " + why; save();
	}

	static void worldChanged() { if (active) { active = false; if (s.phase.equals("BUILD") || s.phase.equals("ECONOMY") || s.phase.equals("SCAN")) s.resumePhase = s.phase; statusText = "workflow paused: world changed"; save(); } }

	// ---- persistence ----
	private static State load() {
		try {
			State l = Files.exists(FILE) ? GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), State.class) : null; if (l == null) return null;
			if (l.tries == null) l.tries = new Tries(); if (l.elsewhere == null || l.elsewhere.places == null) l.elsewhere = new Unsettled(); if (l.key == null) l.key = ""; l.tries.unsold.addAll(l.sellFailed); l.tries.cannot.addAll(l.rescanned); l.sellFailed.clear(); l.rescanned.clear(); return l;
		} catch (Exception e) { BlueprintMod.LOG.warn("workflow state unreadable, kept as workflow.json.broken: {}", e.getMessage()); try { Files.copy(FILE, FILE.resolveSibling("workflow.json.broken"), StandardCopyOption.REPLACE_EXISTING); } catch (IOException x) { BlueprintMod.LOG.warn("copy", x); } }
		return null;
	}
	private static boolean save() {
		try { Files.createDirectories(DIR); Path t = FILE.resolveSibling(FILE.getFileName() + ".tmp"); Files.writeString(t, GSON.toJson(s), StandardCharsets.UTF_8); Files.move(t, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); return true; }
		catch (Exception e) { BlueprintMod.LOG.warn("workflow save failed: {}", e.getMessage()); return false; }
	}
	private static void setPhase(Phase p) { if (p == Phase.DONE) letGo(); s.phase = p.name(); s.sub = ""; s.lastError = ""; waitTicks = 0; save(); CommandInbox.log("workflow phase -> " + s.phase); }
	/** Nothing is held for a build that is over, or stopped by the player; it is held anew when that goes on. */
	private static void letGo() { Mind.reserve.drop(HELD); Mind.reserve.drop(PARTS); }
	private static void fail(String why) { letGo(); s.lastError = why; s.phase = Phase.FAILED.name(); active = false; statusText = "workflow failed: " + why; save(); BlueprintMod.LOG.warn("workflow failed: {}", why); CommandInbox.log("workflow FAILED: " + why); if (BlueprintMod.printer.on()) BlueprintMod.printer.stop("workflow: " + why); }
	private static void log(String m) { BlueprintMod.LOG.info("workflow: {}", m); CommandInbox.log("workflow: " + m); }

	/** Called every client start tick from BlueprintMod. */
	public static void tick(Minecraft mc) {
		if (!active || mc.player == null || mc.level == null) return;
		s.activeTicks++;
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
				else if (mc.player.blockPosition().distSqr(cmdStartPos) > 25) { arrived = s.activeTicks; finishCmd(true, ""); }
				else if (cmdTicks >= 15 && mc.player.blockPosition().distSqr(homePos) <= 36) finishCmd(true, "");
				else if (cmdTicks > 200) finishCmd(false, "did not arrive home");
			}
			case "balance" -> {
				Double v = null; for (String l : cmdLines) { Double x = Sell.parseBalance(l); if (x != null) { v = x; s.balanceStep = Sell.balanceStep(l); } }
				if (anyFail(cmdLines)) finishCmd(false, String.join(" / ", cmdLines));
				else if (v != null) { s.rawBalance = v; MarketActions.balance(v, s.balanceStep, true, "/balance"); finishCmd(true, ""); }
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


	private static void startPrinter(Minecraft mc, Placement p, String kind) {
		if (!BlueprintMod.printer.start(p)) { fail("Printer did not start: " + BlueprintMod.printer.status); return; }
		recount = true; jobPending = true; jobFinished = false; jobTicks = 0; lastJobStatus = ""; s.sub = kind; log("start printer " + kind + " blocks=" + p.visible.size() + " file=" + p.file.getFileName()); save();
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
	private static String sellPoint = ""; private static int sellStartMsg, transferred, sellStackCount, sellSlot;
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
		if (s.open != null && s.sub.isEmpty()) { setPhase(Phase.SCAN); return; } // settled before its goods are built with or put into a chest
		WorkflowStorage.Layout l = currentLayout(mc);
		if (s.platformBuilt) {
			// make sure chests are marked and continue with the saved phase
			WorkflowStorage.markChests(mc, l); setPhase(Phase.SCAN); return;
		}
		if (s.sub.isEmpty()) {
			Map<String, Integer> miss = WorkflowStorage.missingItems(mc, l, s.stored);
			if (!miss.isEmpty() || helperDirt(mc) < DIRT_HELP) { // obtain station/floor/helper items first
				s.resumePhase = Phase.PLATFORM.name(); setPhase(s.scanned && looked ? Phase.ECONOMY : Phase.SCAN); return;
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
			s.sub = "deposit"; save(); startErrand(mc, "deposit", j -> WorkflowStorage.depositAll(j, l.chests, KEEP, s.stored)); return;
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

	/** What a large blueprint still needs, counted a slice a tick. recount: blocks were placed since. */
	private static final Tally.Kept counted = new Tally.Kept(); private static boolean recount;
	/** When /home last brought it somewhere, in active ticks. */
	private static long arrived = -9999; private static String chunksOf = ""; private static final Set<Long> chunks = new HashSet<>();
	/** Just after /home the ground is still on its way, and what stands there would count as missing and be got or bought once more. Waits for it, but not for ever: some of it may lie out of sight. */
	private static boolean inSight(Minecraft mc, Placement p) {
		if (s.activeTicks - arrived >= 200) return true;
		String what = ApiBlueprint.name(mc, p);
		if (!what.equals(chunksOf)) { chunks.clear(); for (BlockPos b : p.visible.keySet()) chunks.add((long) (b.getX() >> 4) << 32 | (b.getZ() >> 4) & 0xffffffffL); chunksOf = what; }
		for (long c : chunks) if (!mc.level.hasChunkAt(new BlockPos((int) (c >> 32) << 4, p.origin.getY(), (int) c << 4))) return false;
		return true;
	}
	/** Asked before every decision. False: the blueprint is still being counted, ask again in the next tick. What follows in the same decision uses that count. */
	private static boolean ready(Minecraft mc) {
		Placement p = BlueprintMod.placement; if (!inSight(mc, p)) return false;
		if (p.visible.size() <= Tasks.SMALL) return true; // counted on the spot
		String what = ApiBlueprint.name(mc, p); long old = ApiBlueprint.every(p);
		if (!recount && counted.get(what) != null && counted.age() < old) return true;
		counted.work(what, recount ? 0 : old, () -> new Tally(mc.level, List.of(new Tally.Part("", p, null, null))), 3_000_000);
		if (counted.get(what) == null || counted.age() > 0) return false;
		recount = false; return true;
	}
	private static Map<String, Integer> currentNeed(Minecraft mc) {
		Placement p = BlueprintMod.placement; var had = p == null || mc.level == null ? null : counted.get(ApiBlueprint.name(mc, p));
		Map<String, Integer> need = had == null ? BlueprintAccounting.need(mc, p) : new LinkedHashMap<>(had.getOrDefault("", Map.of()));
		need.remove("minecraft:water_bucket"); // the number of fills, not of buckets: one bucket is asked for below
		addExtraNeeds(mc, need);
		return need;
	}

	private static Map<String, Integer> currentDeficits(Minecraft mc) {
		return BlueprintAccounting.deficits(currentNeed(mc), BlueprintAccounting.bag(mc), s.stored);
	}

	/** What has to be got now: without what is ordered and still in time. The build itself starts only when it is really there. */
	private static Map<String, Integer> wanted(Minecraft mc) {
		Map<String, Integer> m = new LinkedHashMap<>(currentDeficits(mc));
		BlueprintMod.shop.coming().forEach((id, n) -> m.computeIfPresent(id, (k, v) -> v > n ? v - n : null));
		return m;
	}
	/** Between two looks for what was ordered; and how long it waits for that when nothing else is left to do. */
	private static final long LOOK = 10 * 60_000L, IDLE = 10 * 60_000L;
	/** Things that could not be ordered since the game started: they are bought. */
	private static final Set<String> noOrder = new HashSet<>();
	private static String ordering = "";
	/** Orders this instead of buying it now, when that is worth waiting for. False: buy it, also when an order for it is late: that can still come, so there is no second one. */
	private static boolean order(Economy.Task t, Economy.Scene c) {
		Quote q = quotes.get(t.id()); Past p = c.get.past.get(t.id());
		if (!s.platformBuilt || q == null || BlueprintMod.shop.noOrder() != null || noOrder.contains(t.id()) || Shop.book.get().open(Shop.job()).containsKey(t.id()) || c.get.urgent.contains(t.id()) || c.get.missing.getOrDefault(t.id(), 0) < t.amount()) return false;
		long now = System.currentTimeMillis();
		double each = Patience.offer(p == null || p.orders().isEmpty() ? 0 : p.orders().getFirst().price(), q.lowest()), hours = Patience.meanwhile(c.get, t.id()), others = 0;
		for (Economy.Task o : lastPlan) if (o != t && o.kind() == Economy.Kind.BUY) others += o.cost();
		double chance = Patience.chance(Shop.book.get().record(t.id(), now), Mind.demand.perHour(t.id()), t.amount(), each, q.lowest(), hours);
		Patience.Choice y = Patience.choose(new Patience.Ask(t.id(), t.amount(), t.cost(), each, hours, chance, c.get.budget, others, c.get.rate, c.get.times.buy(1)));
		log((y.order() ? "ordering " : "not ordering ") + t.id() + ": " + y.why()); if (!y.order()) return false;
		ordering = t.id(); s.sub = "order_wait"; save(); jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0;
		if (BlueprintMod.shop.order(t.id(), t.amount(), each, now + (long) (hours * 3_600_000))) return true;
		jobPending = false; noOrder.add(t.id()); log("no order: " + String.join(" / ", BlueprintMod.shop.answer)); return false;
	}
	/** Everything owned: in the bag and in the workflow's chests. sellable: without what was found in the chests and was not put there by it. */
	private static Map<String, Integer> owned(Minecraft mc, boolean sellable) {
		Map<String, Integer> have = new LinkedHashMap<>(BlueprintAccounting.bag(mc));
		s.stored.forEach((k, v) -> have.merge(k, sellable ? Math.max(0, v - s.protectedStock.getOrDefault(k, 0)) : v, Integer::sum));
		return have;
	}
	/** What other parts keep for themselves. */
	private static int heldByOthers(String id) { return Math.max(0, Mind.reserve.byOthers(HELD, id) - Mind.reserve.of(PARTS, id) - Mind.reserve.of("build", id)); } // "build": the Printer's own hold for the same blueprint, counted as the need already
	private static String here() { var p = BlueprintMod.permission.here(); return p == null ? "" : p.id(); }
	/** Items the player owns that nothing needs: not this blueprint or its platform, not a queued build, not something about to be crafted, and nobody holds them. */
	private static Map<String, Integer> pureSurplus(Minecraft mc) {
		return Surplus.of(owned(mc, true), currentNeed(mc), List.of(Tasks.buildNeeds(mc, null), s.parts), Workflow::heldByOthers);
	}

	/** The next pickaxe worth thinking about: how long a block of stone takes with the best one in the bag (at least a stone one, which is always to be had) and with a diamond one. */
	private static Economy.Pick pick(Minecraft mc) {
		if (s.tries.upgraded) return null;
		var stone = Blocks.STONE.defaultBlockState(); int then = Game.ticks(mc.player, new ItemStack(Items.DIAMOND_PICKAXE), stone, mc.level), now = Game.ticks(mc.player, new ItemStack(Items.STONE_PICKAXE), stone, mc.level);
		for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) if (st.is(net.minecraft.tags.ItemTags.PICKAXES)) now = Math.min(now, Game.ticks(mc.player, st, stone, mc.level));
		Quote q = quotes.get(PICK); return now <= then ? null : new Economy.Pick(PICK, now, then, q == null ? Double.NaN : q.lowest());
	}
	/** Everything the next decision looks at. */
	private static Economy.Scene scene(Minecraft mc, Map<String, Integer> deficits) {
		Economy.Scene c = new Economy.Scene(); Map<String, Integer> need = currentNeed(mc), have = owned(mc, false);
		// holds are about the bag, for there the others look: what the chests do not cover
		Map<String, Integer> mine = new HashMap<>(), bag = BlueprintAccounting.bag(mc); need.forEach((id, n) -> mine.put(id, Math.min(bag.getOrDefault(id, 0), n - Math.min(n, s.stored.getOrDefault(id, 0))))); Mind.reserve.hold(HELD, mine);
		s.parts.keySet().retainAll(Acquire.uses(deficits.keySet(), ways)); // nothing that is missing is made from it any more: it is free
		s.parts.replaceAll((id, n) -> Math.min(n, Math.max(0, have.getOrDefault(id, 0) - need.getOrDefault(id, 0)))); s.parts.values().removeIf(n -> n <= 0);
		Map<String, Integer> parts = new HashMap<>(); s.parts.forEach((id, n) -> parts.put(id, Math.min(n, bag.getOrDefault(id, 0)))); Mind.reserve.hold(PARTS, parts);
		c.get.missing = new LinkedHashMap<>(deficits); c.get.stock = Surplus.spare(have, need, Workflow::heldByOthers); c.get.quotes = new HashMap<>(quotes);
		c.get.past = Market.past(here()); c.demand = Mind.demand; c.get.making = ways; c.get.now = System.currentTimeMillis();
		int free = 0; for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) if (st.isEmpty()) free++;
		c.get.times = new Times(Mind.meter).withTrips(45, s.chests.isEmpty() ? 0 : 12, Math.max(1, free) * 64); // 45 s: /rtp, waiting for the ground, /home
		c.get.rate = Economy.perHour(s.earned, s.activeTicks / 20.0) / 3600; c.get.cannot = s.tries.cannot; c.get.blocked = s.tries.blocked; c.get.uncraftable = s.tries.uncraftable;
		Set<String> urgent = new LinkedHashSet<>();
		if (!s.platformBuilt) {
			urgent.addAll(WorkflowStorage.missingItems(mc, currentLayout(mc), s.stored).keySet());
			if (helperDirt(mc) < DIRT_HELP) urgent.add(BlueprintAccounting.id(Items.DIRT));
		} else if (deficits.containsKey(s.blocker)) urgent.add(s.blocker);
		c.get.urgent = urgent; c.balance = s.rawBalance; c.cap = BlueprintMod.shop.room(); c.surplus = pureSurplus(mc); c.sellUnit = s.sellUnit; c.sellFailed = s.tries.unsold; c.unlisted = s.tries.unlisted;
		c.listing = s.tries.mayList() && BlueprintMod.permission.allowed() && BlueprintMod.shop.why() == null;
		c.demand = Mind.demand;
		if (Tasks.eachBuild(mc) != null) { Map<String, Integer> later = Tasks.buildNeeds(mc, null); later.replaceAll((id, n) -> n - Math.max(0, have.getOrDefault(id, 0) - need.getOrDefault(id, 0))); later.values().removeIf(n -> n <= 0); c.later = later; } // while a large one is still being counted everything seems needed
		c.stack = id -> { Item it = BlueprintAccounting.item(id); return it == null ? 64 : Math.max(1, new ItemStack(it).getMaxStackSize()); };
		c.pick = pick(mc); return c;
	}
	private static String jobName() { return "workflow " + (BlueprintMod.placement == null ? "" : BlueprintMod.placement.bp.name); }
	private static void book(Ledger.Kind kind, String item, int n, double money, String id, double seconds, String note) { Mind.ledger.add(System.currentTimeMillis(), kind, item, n, money, id, jobName(), seconds, note); }
	/** Books the balance once more after something that it holds already, so that the next one is compared with this. */
	private static void again() { Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.BALANCE, "", 0, s.rawBalance, "", "", 0, "the same, after what was booked late"); }
	private static double taken() { return (s.activeTicks - actionFrom) / 20.0; }

	/** Short diagnostic line for the local command inbox (@diag). */
	public static String diagnose(Minecraft mc) {
		if (mc.player == null || mc.level == null) return "workflow diag: no world";
		Map<String, Integer> need = currentNeed(mc), deficits = currentDeficits(mc), surplus = pureSurplus(mc);
		StringBuilder b = new StringBuilder("workflow diag: phase=").append(s.phase).append(" sub=").append(s.sub)
			.append(" rawBalance=").append(s.rawBalance).append(" perHour=").append(String.format(Locale.ROOT, "%.0f", Economy.perHour(s.earned, s.activeTicks / 20.0)))
			.append(" platformBuilt=").append(s.platformBuilt).append(" chests=").append(s.chests.size());
		b.append(" | deficits=").append(deficits);
		b.append(" | surplus=").append(surplus);
		b.append(" | quotes="); quotes.forEach((id, q) -> b.append(id).append(' ').append(q.count()).append(" from ").append(String.format(Locale.ROOT, "%.2f", q.lowest())).append(", "));
		b.append(" | sellUnit=").append(s.sellUnit).append(" | tries=").append(blueprint.mod.core.Disk.GSON.toJson(s.tries));
		b.append(" | stored=").append(s.stored).append(" parts=").append(s.parts).append(" unsettled=").append(s.open == null ? "none" : s.open.want + " " + s.open.item);
		b.append(" | income=").append(String.join("; ", Income.text(Income.of(Mind.ledger.all(), 0, Mind.meter, Mind.demand), 5)));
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
            var items=j.supply.inspectOwn(chest);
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

	/** went: just looked for orders; a look that was broken off is not begun again at once. rested: a while was waited for them. Kept until the decision, for a large blueprint is counted in between. */
	private static boolean went, rested;
    private static void stepScan(Minecraft mc) {
        if(s.sub.isEmpty() && !s.chests.isEmpty()){
            startErrand(mc,"check_storage",Workflow::readStorage);
            return;
        }
        if(s.sub.equals("check_storage")){
            if(!jobFinished)return;
            jobFinished=false;
            if(!"storage checked".equals(jobResult)){fail("storage scan stopped: "+jobResult);return;}
            s.sub="count";
        }
        if (s.sub.startsWith("settle")) { stepSettle(mc); return; }
		if (s.sub.equals("orders")) { if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; log("orders: " + String.join(" / ", BlueprintMod.shop.answer)); BlueprintMod.shop.late().forEach(Workflow::log); s.sub = ""; went = true; }
		if (s.sub.equals("orders_rest")) { if (++waitTicks < 2400) return; waitTicks = 0; s.sub = ""; rested = true; }
        if (s.sub.isEmpty() || s.sub.equals("count")) {
			if (s.open != null) { s.sub = "settle"; save(); return; } // first of all: did the last purchase arrive?
			if (!ready(mc)) { s.sub = "count"; return; }
			if (!went && BlueprintMod.shop.due(rested ? 110_000 : LOOK)) { rested = false; s.sub = "orders"; save(); jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; if (BlueprintMod.shop.gather()) return; jobPending = false; log("orders not looked for: " + String.join(" / ", BlueprintMod.shop.answer)); }
			went = rested = false; lastDeficits = currentDeficits(mc);
			if (lastDeficits.isEmpty()) { finishScanNoDeficits(); return; }
			lastDeficits = wanted(mc);
			if (lastDeficits.isEmpty()) { // only what is ordered is missing: a while is waited for it, then it is bought after all
				BlueprintMod.shop.hurry(System.currentTimeMillis() + IDLE); log("waiting for what is ordered: " + BlueprintMod.shop.coming()); s.sub = "orders_rest"; waitTicks = 0; save(); return;
			}
			Set<String> want = new LinkedHashSet<>(lastDeficits.keySet()); want.add(PICK);
			s.sub = "recipes"; save(); startErrand(mc, "recipes", j -> { ways.learn(j, want); return "ok"; }); return;
		}
		if (s.sub.equals("recipes")) {
			if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; // without recipes it buys and gathers finished things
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

	private static Map<String, Integer> asked = Map.of();
	private static void startShopScan(Minecraft mc, Map<String, Integer> deficits) {
		quotes.clear(); emptied.clear(); Economy.Scene c = scene(mc, deficits); asked = Acquire.asks(c.get, 12);
		if (c.pick != null) { double rock = 0; for (var e : deficits.entrySet()) rock += Times.rock(e.getKey()) * e.getValue(); if (rock >= 500) asked.putIfAbsent(PICK, 1); } // fewer blocks never pay for a better one
		List<Shopper.Wish> wishes = new ArrayList<>();
		for (var e : asked.entrySet()) { Item it = BlueprintAccounting.item(e.getKey()); if (it != null && it != Items.AIR) wishes.add(new Shopper.Wish(e.getKey(), BlueprintAccounting.name(it), e.getValue())); }
		jobResult = ""; jobTicks = 0; s.sub = "shop_scan";
		if (wishes.isEmpty()) { log("no prices needed: all of it is got by hand"); asked = Map.of(); jobResult = "nothing to scan"; jobFinished = true; return; }
		jobPending = true; jobFinished = false;
		boolean ok = BlueprintMod.shop.remote(wishes, false, 1e12, true);
		if (!ok) { jobPending = false; fail("shop scan did not start: " + String.join(" / ", BlueprintMod.shop.answer)); }
	}

	private static void readScanResults(Minecraft mc) {
		Shopper sh = BlueprintMod.shop.shopper(); Map<String, Past> past = Market.past(here());
		JsonArray arr = new JsonArray(); long now = System.currentTimeMillis();
		for (var e : asked.entrySet()) {
			Quote q = BlueprintMod.shop.quote(e.getKey()); JsonObject o = new JsonObject(); o.addProperty("id", e.getKey()); o.addProperty("need", e.getValue()); arr.add(o); if (q == null || q.lots.isEmpty()) continue;
			quotes.put(e.getKey(), q); Depth d = q.depth(e.getValue()); Depth.Fill f = d.fill(Math.min(e.getValue(), d.reach())); Confidence sure = Confidence.of(q, past.get(e.getKey()), now);
			o.addProperty("can", Math.min(e.getValue(), d.reach())); o.addProperty("cost", f.cost()); o.addProperty("average", f.average()); o.addProperty("each", f.each()); o.addProperty("last", f.marginal()); o.addProperty("lots", q.lots.size()); o.addProperty("pages", q.pages); o.addProperty("trust", sure.score()); o.addProperty("say", sure.say());
			Past p = past.get(e.getKey()); if (p != null) { o.addProperty("usual", p.typical()); o.addProperty("listings", p.listings()); }
		}
		JsonObject root = new JsonObject(); root.add("items", arr); root.addProperty("rawBalance", s.rawBalance); root.addProperty("boardBalance", sh == null ? null : sh.balance);
		try { Files.createDirectories(DIR); Files.writeString(PRICES, GSON.toJson(root), StandardCharsets.UTF_8); } catch (IOException e) { BlueprintMod.LOG.warn("price-scan.json {}", e.getMessage()); }
		log("price scan asked=" + asked.size() + " found=" + quotes.size() + " rawBalance=" + s.rawBalance + " answer=" + String.join(" | ", BlueprintMod.shop.answer));
		if (!asked.isEmpty()) Mind.meter.add("scan", "", true, asked.size(), jobTicks / 20.0, 0, now);
		s.scanned = looked = true; s.tries.scanned(); save();
	}

	private static void finishScanNoDeficits() {
		if (!s.platformBuilt) { setPhase(Phase.PLATFORM); return; }
		setPhase(Phase.BUILD);
	}

	private static java.util.concurrent.CompletableFuture<List<Economy.Task>> thinking; private static Economy.Scene thought;
	private static void stepEconomy(Minecraft mc) {
		if (s.sub.isEmpty()) {
			if (s.open != null) { s.sub = "settle"; save(); return; } // nothing is decided, let alone bought, while a purchase is open
			if (!s.platformBuilt && helperDirt(mc) >= DIRT_HELP && WorkflowStorage.missingItems(mc, currentLayout(mc), s.stored).isEmpty()) { setPhase(Phase.PLATFORM); return; }
			if (!looked) { setPhase(Phase.SCAN); return; } // after a restart the prices and recipes are gone
			if (!ready(mc)) return;
			Map<String, Integer> deficits = wanted(mc);
			lastDeficits = deficits;
			if (deficits.isEmpty() && !currentDeficits(mc).isEmpty()) { setPhase(Phase.SCAN); return; } // the rest is ordered
			if (deficits.isEmpty()) { setPhase(s.platformBuilt ? Phase.BUILD : Phase.PLATFORM); return; }
			// a large bill with many recipes takes a moment: worked out beside the game
			Economy.Scene c = scene(mc, deficits); thought = c; thinking = java.util.concurrent.CompletableFuture.supplyAsync(() -> Economy.plan(c)); s.sub = "planning"; save(); return;
		}
		if (s.sub.equals("planning")) {
			if (thinking == null) { s.sub = ""; return; } if (!thinking.isDone()) return;
			Economy.Scene c = thought; lastPlan = thinking.join(); thinking = null; s.sub = "";
			if (lastPlan.isEmpty()) { fail("no economy task available; missing " + lastDeficits); return; }
			Economy.Task t = lastPlan.get(0);
			Quote q = quotes.get(t.id()); boolean pays = t.kind() == Economy.Kind.BUY || t.kind() == Economy.Kind.UPGRADE && t.cost() > 0;
			if (pays && q != null && System.currentTimeMillis() - q.at > OLD && s.tries.mayScan()) { log("the prices are " + (System.currentTimeMillis() - q.at) / 60_000 + " minutes old, looking again"); setPhase(Phase.SCAN); return; }
			if (t.kind() == Economy.Kind.HARVEST && emptied.contains(t.id()) && !Times.gathered(t.id(), ways) && s.tries.mayScan()) { log("all " + t.id() + " that was for sale is bought, looking whether there is more"); setPhase(Phase.SCAN); return; }
			actionItem = t.id(); actionNeed = t.amount(); actionParts = t.parts(); actionUpgrade = t.kind() == Economy.Kind.UPGRADE; actionFrom = s.activeTicks; workTicks = workGot = 0; s.retries = 0;
			log("task " + t.kind() + " " + t.id() + " x" + t.amount() + " cost=" + String.format(Locale.ROOT, "%.2f", t.cost()) + " why=" + t.why() + " budget=" + String.format(Locale.ROOT, "%.0f", c.get.budget));
			switch (t.kind()) {
				case SELL -> { s.sub = "do_sell"; save(); doSell(mc, t); }
				case LIST -> { s.sub = "list_open"; listUnit = t.unit(); listPhase = "stack"; waitTicks = 0; save(); }
				case BUY -> { if (order(t, c)) return; s.sub = "do_buy"; save(); doBuy(mc, t); }
				case HARVEST, CRAFT -> work(mc, t.kind() == Economy.Kind.CRAFT && s.platformBuilt); // before there is a platform there is no room for a table at home
				case UPGRADE -> {
					s.tries.upgraded = true; // one try: without it the work only takes longer
					if (t.cost() > 0) { s.sub = "do_buy"; save(); doBuy(mc, t); }
					else { var m = new Acquire(c.get).atHand(t.id(), 1); actionParts = m == null ? Map.of() : m.getValue(); work(mc, m != null && s.platformBuilt); }
				}
			}
			return;
		}
		if (s.sub.startsWith("settle")) { stepSettle(mc); return; }
		if (s.sub.equals("order_wait")) {
			if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; log("order: " + String.join(" / ", BlueprintMod.shop.answer));
			if (!BlueprintMod.shop.coming().containsKey(ordering)) noOrder.add(ordering);
			s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return;
		}
		switch (s.sub) {
			case "do_sell", "sell_withdraw", "sell_balance", "sell_home", "sell_done" -> stepSell(mc);
			case "list_open", "list_withdraw" -> stepList(mc);
			case "do_buy", "buy_wait", "buy_deposit", "buy_balance" -> stepBuy(mc);
			case "fetch_parts", "craft_work", "harvest_rtp_send", "harvest_rtp_wait", "harvest_settle", "harvest_work", "harvest_home", "harvest_deposit", "harvest_check" -> stepHarvest(mc);
			case "rescan_wait" -> stepRescan(mc);
			default -> { log("economy: unexpected sub '" + s.sub + "', replanning"); s.sub = ""; save(); }
		}
	}

	// ---- economy actions ----
	private static void doSell(Minecraft mc, Economy.Task t) {
		// something else may keep some of it since the plan was made
		actionNeed = Math.min(actionNeed, pureSurplus(mc).getOrDefault(actionItem, 0)); if (actionNeed <= 0) { log("sell: " + actionItem + " is needed by now"); s.sub = ""; save(); return; }
		sellPhase = "open"; transferred = 0; sellBalanceBefore = s.rawBalance; sellStepBefore = s.balanceStep; sellMsgs = ""; save();
	}

	private static void stepSell(Minecraft mc) {
		if (s.sub.equals("do_sell") || s.sub.equals("sell_withdraw")) {
			if (sellPhase.equals("open")) {
				int have = BlueprintAccounting.count(mc, BlueprintAccounting.item(actionItem));
				if (have <= 0) {
					int stored = s.stored.getOrDefault(actionItem, 0);
					if (stored > 0) { sellPhase = "withdraw"; save(); startErrand(mc, "sell_withdraw", j -> WorkflowStorage.withdraw(j, Map.of(actionItem, Math.min(actionNeed, stored)), s.stored)); return; }
					// nothing left to sell: replan and never retry this item
					s.tries.sold(actionItem, false); log("sell: nothing left of " + actionItem); s.sub = ""; setPhase(Phase.ECONOMY); return;
				}
				if (mc.gui.screen() != null) { ScreenControl.closeOne(mc); return; }
				mc.getConnection().sendCommand("sell"); sellPhase = "wait_sell"; waitTicks = 0; save(); return;
			}
			if (sellPhase.equals("withdraw")) {
				if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
				if (BlueprintAccounting.count(mc, BlueprintAccounting.item(actionItem)) <= 0) { s.tries.sold(actionItem, false); log("sell: withdraw brought no " + actionItem + " (" + jobResult + ")"); s.sub = ""; setPhase(Phase.ECONOMY); return; }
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
                        ScreenControl.closeOne(mc);s.tries.sold(actionItem,false);setPhase(Phase.ECONOMY);return;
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
                    sellStartMsg = msgCount(); sellLeft = inBag(mc, actionItem); sellPoint = Journal.sale(mc, actionItem, transferred, sellBalanceBefore, s.balanceStep);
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
			double after = s.rawBalance, before = sellBalanceBefore, proceeds = Takings.seen(before, after, Listings.lately(Mind.ledger.all()), Math.max(sellStepBefore, s.balanceStep));
			if (transferred > 0 && Double.isNaN(proceeds) && inBag(mc, actionItem) - sellLeft >= transferred) { // it was given back
				s.tries.sold(actionItem, false); log("sell: " + actionItem + " was not taken, msgs=" + sellMsgs);
			} else if (transferred > 0 && Double.isNaN(proceeds)) {
				s.tries.soldUnseen(actionItem); book(Ledger.Kind.NOTE, actionItem, -transferred, 0, "", taken(), "sold for nobody knows what: the balance is told too roughly to see it");
				log("sold " + transferred + " " + actionItem + ", but balance " + before + " -> " + after + " is too rough to see for how much; msgs=" + sellMsgs);
			} else if (transferred <= 0 || proceeds <= 0) {
				s.tries.sold(actionItem, false); if (transferred > 0) book(Ledger.Kind.LOSS, actionItem, -transferred, 0, "", taken(), "went into /sell and brought nothing");
				log("sell produced nothing: item=" + actionItem + " transferred=" + transferred + " balance " + before + " -> " + after + " msgs=" + sellMsgs);
			} else {
				double unit = proceeds / transferred; s.sellUnit.put(actionItem, unit); s.earned += proceeds; s.tries.sold(actionItem, true); book(Ledger.Kind.SELL, actionItem, -transferred, proceeds, "", taken(), "/sell"); again(); Mind.meter.add("sell", actionItem, true, transferred, taken(), 0, System.currentTimeMillis());
				s.sellVerified=true; s.sellForm="sell_gui";
				log("sold " + transferred + " " + actionItem + " for " + String.format(Locale.ROOT, "%.2f", proceeds) + " (unit " + String.format(Locale.ROOT, "%.2f", unit) + ")");
			}
			Journal.done(sellPoint, "booked by the workflow"); sellPoint = "";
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

	/** Counts the way the purchase does: only the bag, for goods come into the bag and stay there until the purchase is settled. */
	private static int inBag(Minecraft mc, String id) { Item it = BlueprintAccounting.item(id); return it == null ? 0 : BlueprintAccounting.count(mc, it); }
	private static void doBuy(Minecraft mc, Economy.Task t) {
		Item item = BlueprintAccounting.item(t.id());
		List<Shopper.Wish> w = List.of(new Shopper.Wish(t.id(), BlueprintAccounting.name(item), t.amount()));
		double cap = Math.min(t.cost(), Math.min(BlueprintMod.shop.room(), s.rawBalance - Economy.RESERVE));
        if (!Double.isFinite(cap) || cap <= 0 || cap < t.cost() - 1e-6 || t.amount() <= 0) { fail("purchase outside available budget"); return; }
		if (s.open != null) { fail("the last purchase is not settled"); return; }
		Delivery.Open o = new Delivery.Open(); o.id = jobName() + "#" + Long.toString(System.currentTimeMillis(), 36) + "-" + ++s.seq; o.item = t.id(); o.place = here();
		o.want = t.amount(); o.before = inBag(mc, t.id()); o.cost = cap; o.balance = s.rawBalance; o.step = s.balanceStep; o.at = System.currentTimeMillis();
		s.open = o; s.stoppedAt = false; s.sub = "buy_wait"; buyMsg = msgCount();
		if (!save()) { s.open = null; fail("the workflow file cannot be written, so nothing is bought"); return; } // money that may go must be on record first
		jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0;
		boolean ok = BlueprintMod.shop.remoteBuy(w, cap, o.id, true);
		if (ok) Mind.reserve.expect(o.id, HELD, o.item, o.want, o.at + 3_600_000);
		if (!ok) {
			jobPending = false; s.open = null; log("buy did not start: " + String.join(" / ", BlueprintMod.shop.answer));
			quotes.remove(actionItem); s.tries.unpaid(actionItem);
			s.sub = ""; save();
		}
	}
	/** What the purchases of this job themselves put in the book. NaN: nothing is there about it. */
	private static double booked(Delivery.Open o) {
		double sum = 0; boolean any = false;
		for (Ledger.Entry e : Mind.ledger.since(o.at - 1000)) if (o.id.equals(e.job()) && (e.kind() == Ledger.Kind.BUY || e.kind() == Ledger.Kind.LOSS)) { sum -= e.money(); any = true; }
		return any ? sum : Double.NaN;
	}
	private static final java.util.regex.Pattern BOUGHT = java.util.regex.Pattern.compile("(?i)\\byou(?:'ve| have)?\\b.{0,20}\\b(?:bought|purchased)\\b");
	/** The server told the player himself that he bought it. Only what was heard since the purchase began in this session counts. */
	private static boolean receipt(Delivery.Open o) {
		if (o.at < sessionFrom) return false; Item it = BlueprintAccounting.item(o.item); String name = it == null ? o.item : BlueprintAccounting.name(it).toLowerCase(Locale.ROOT);
		for (String l : since(buyMsg)) if (l.toLowerCase(Locale.ROOT).contains(name) && BOUGHT.matcher(l).find()) return true; return false;
	}
	private static final long sessionFrom = System.currentTimeMillis();

	private static void stepBuy(Minecraft mc) {
		if (s.sub.equals("buy_wait")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			log("buy result " + jobResult + " | answer=" + String.join(" / ", BlueprintMod.shop.answer)); workTicks = jobTicks;
			if (s.open == null) { s.sub = ""; save(); return; }
			// what the shop itself counted settles the usual case at once
			Shop.Report r = BlueprintMod.shop.report(s.open.id); double after = r == null || r.after() == null ? Double.NaN : r.after();
			settled(mc, new Delivery.Proof(inBag(mc, s.open.item), r != null && r.before() != null ? after + s.open.balance - r.before() : Double.NaN, s.balanceStep, r == null ? booked(s.open) : r.spent(), receipt(s.open)), false);
			return;
		}
		if (s.sub.equals("buy_deposit")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
			Mind.meter.add("stow", "", true, 1, jobTicks / 20.0, 0, System.currentTimeMillis());
			log("after buy deposit: " + jobResult);
			s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return;
		}
		if (s.sub.equals("buy_balance")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("balance after buy failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			s.sub = ""; setPhase(Phase.ECONOMY); return;
		}
	}

	/** Goes on from what is known about the open purchase. fresh: the balance was just asked for. Every way out of here is one of a few tries, a booked end, or a stop. */
	private static void settled(Minecraft mc, Delivery.Proof proof, boolean fresh) {
		Delivery.Open o = s.open; Delivery.Result r = Delivery.settle(o, proof); boolean mayLook = BlueprintMod.shop.why() == null;
		if (!fresh && r.verdict() != Delivery.Verdict.ARRIVED && r.verdict() != Delivery.Verdict.PARTLY) { log("purchase of " + o.want + " " + o.item + " not clear (" + r.why() + "): asking for the balance"); s.sub = "settle"; waitTicks = 0; save(); return; }
		Delivery.Next next = Delivery.next(o, r, mayLook, s.stoppedAt); log("purchase of " + o.want + " " + o.item + ": " + r.why() + " -> " + next);
		double sure = booked(o), seconds = workTicks / 20.0;
		if (next == Delivery.Next.BOOK || next == Delivery.Next.RETRY || next == Delivery.Next.LOST) Mind.reserve.over(o.id);
		switch (next) {
			case BOOK -> {
				if (Double.isNaN(sure)) { Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.BUY, o.item, r.got(), -r.paid(), o.id, o.id, seconds, "settled afterwards"); if (fresh) again(); }
				else { int came = 0; for (Ledger.Entry e : Mind.ledger.since(o.at - 1000)) if (o.id.equals(e.job()) && e.kind() == Ledger.Kind.BUY) came += e.n(); if (r.got() > came) Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.BUY, o.item, r.got() - came, 0, o.id, o.id, 0, "came after all, paid before"); }
				if (workTicks > 0) Mind.meter.add("buy", "", true, 1, seconds, r.paid(), System.currentTimeMillis());
				s.tries.bought(o.item); if (!o.item.equals(PICK) && !currentNeed(mc).containsKey(o.item)) s.parts.merge(o.item, r.got(), Integer::sum); // an ingredient: kept until it is used
				Quote left = BlueprintMod.shop.quote(o.item); if (left == null || left.lots.isEmpty()) { quotes.remove(o.item); emptied.add(o.item); } else quotes.put(o.item, left);
				s.open = null; s.stoppedAt = false; workTicks = 0;
				if (Phase.ECONOMY.name().equals(s.phase) && !s.chests.isEmpty()) { s.sub = "buy_deposit"; save(); startErrand(mc, "buy_deposit", j -> WorkflowStorage.depositAll(j, chestList(), KEEP, s.stored)); return; }
				if (Phase.ECONOMY.name().equals(s.phase)) { s.sub = "buy_balance"; save(); send(mc, "balance", "balance"); return; }
				s.sub = ""; save();
			}
			case RETRY -> { if (workTicks > 0) Mind.meter.add("buy", "", false, 0, seconds, 0, System.currentTimeMillis()); quotes.remove(o.item); s.tries.unpaid(o.item); s.open = null; s.stoppedAt = false; s.sub = ""; workTicks = 0; save(); }
			case CLAIM -> { o.claimed = true; s.sub = "settle_claim"; save(); jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; if (!BlueprintMod.shop.claim(o.item, o.want - r.got())) { jobPending = false; s.sub = "settle"; save(); } }
			case ASK -> { o.asked++; s.sub = "settle_rest"; waitTicks = 0; save(); }
			case LOST -> {
				if (Double.isNaN(sure)) { Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.LOSS, o.item, r.got(), -(r.paid() > 0 ? r.paid() : o.cost), o.id, o.id, seconds, r.why()); if (fresh) again(); }
				else Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.NOTE, o.item, r.got(), 0, o.id, o.id, seconds, "given up as lost: " + r.why());
				s.tries.lost(o.item); quotes.remove(o.item); s.open = null; s.stoppedAt = false; s.sub = ""; workTicks = 0; save();
				CommandInbox.log("workflow: " + o.want + " " + o.item + " were paid for and did not come. Look in your mail or claim page. It is not bought again.");
			}
			case STOP -> { s.stoppedAt = true; fail("cannot tell whether " + o.want + " " + o.item + " for " + Shopper.money(o.cost) + " were bought (" + r.why() + "). Look for them, then press Start again; they are not paid for twice"); }
		}
	}
	private static final Set<String> KEEP = Set.of("minecraft:dirt", "minecraft:bucket", "minecraft:water_bucket");
	private static void stepSettle(Minecraft mc) {
		if (s.open == null) { s.sub = ""; save(); return; }
		switch (s.sub) {
			case "settle" -> { if (mc.gui.screen() != null && ++waitTicks < 40) { ScreenControl.closeOne(mc); return; } s.sub = "settle_balance"; waitTicks = 0; save(); send(mc, "balance", "balance"); }
			case "settle_balance" -> { boolean told = cmdFail.isEmpty(); cmdFail = ""; settled(mc, new Delivery.Proof(inBag(mc, s.open.item), told ? s.rawBalance : Double.NaN, told ? s.balanceStep : 0, booked(s.open), receipt(s.open)), true); }
			case "settle_claim" -> { if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; log("looked for it: " + String.join(" / ", BlueprintMod.shop.answer)); s.sub = "settle"; save(); }
			case "settle_rest" -> { if (++waitTicks < 60) return; waitTicks = 0; s.sub = "settle"; save(); }
			default -> { s.sub = "settle"; save(); }
		}
	}

	// ---- the auction house as a way to sell ----
	private static double listUnit; private static int listCount; private static String listPhase = "";
	private static void stepList(Minecraft mc) {
		if (s.sub.equals("list_withdraw")) { if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; s.sub = "list_open"; listPhase = "again"; save(); return; }
		switch (listPhase) {
			case "stack", "again" -> {
				actionNeed = Math.min(actionNeed, pureSurplus(mc).getOrDefault(actionItem, 0)); // something else may keep some of it since the plan was made
				if (actionNeed <= 0) { log("no listing: " + actionItem + " is needed by now"); s.sub = ""; save(); return; }
				listCount = 0; for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) if (saleStack(st) && st.getCount() <= actionNeed) listCount = Math.max(listCount, st.getCount());
				if (listCount == 0 && listPhase.equals("stack") && s.stored.getOrDefault(actionItem, 0) > 0) { s.sub = "list_withdraw"; save(); int n = Math.min(actionNeed, s.stored.get(actionItem)); String id = actionItem; startErrand(mc, "list_withdraw", j -> WorkflowStorage.withdraw(j, Map.of(id, n), s.stored)); return; }
				// the same gates as for every other step at the market
				if (listCount == 0 || MarketActions.busy() || !BlueprintMod.permission.allowed() || BlueprintMod.shop.why() != null) { log("no listing of " + actionItem + ": " + (listCount == 0 ? "no plain stack in the bag" : "not possible now")); s.tries.listed(actionItem, false); s.sub = ""; save(); return; }
				double price = Math.floor(listUnit * listCount * 100) / 100; if (price >= 100) price = Math.floor(price);
				if (!(price > 0)) { s.tries.listed(actionItem, false); s.sub = ""; save(); return; }
				log("listing " + listCount + " " + actionItem + " for " + Shopper.money(price)); listUnit = price / listCount; MarketActions.ahList(actionItem, price, listCount); listPhase = "wait"; waitTicks = 0; save();
			}
			case "wait" -> {
				if (MarketActions.busy()) { if (++waitTicks < 1200) return; MarketActions.cancel("the listing took too long"); }
				boolean ok = MarketActions.status().startsWith("OK"); log("listing: " + (ok ? "stands" : MarketActions.status()));
				// a listing that stands is in the book already; one that left the bag without an answer is put there by the Journal
				s.tries.listed(actionItem, ok); listPhase = "close"; waitTicks = 0; save();
			}
			default -> { if (mc.gui.screen() != null && ++waitTicks < 40) { ScreenControl.closeOne(mc); return; } waitTicks = 0; s.sub = ""; save(); }
		}
	}

	private static List<BlockPos> chestList() { List<BlockPos> l = new ArrayList<>(); for (int[] c : s.chests) l.add(new BlockPos(c[0], c[1], c[2])); return l; }

	private static boolean atHome;
	/** Begins making or gathering: what it uses from the chests comes into the bag first. home: everything for it is there, so it is made here. */
	private static void work(Minecraft mc, boolean home) {
		atHome = home; Map<String, Integer> bag = BlueprintAccounting.bag(mc), bring = new LinkedHashMap<>();
		Map<String, Integer> need = actionParts.isEmpty() ? Map.of() : currentNeed(mc);
		// on top of what the blueprint needs of it itself
		actionParts.forEach((id, n) -> { int has = bag.getOrDefault(id, 0), chests = s.stored.getOrDefault(id, 0), all = Math.min(n + Math.min(has, need.getOrDefault(id, 0)), has + chests); if (has < all) bring.put(id, all); });
		if (bring.isEmpty()) { begin(mc); return; }
		s.sub = "fetch_parts"; save(); startErrand(mc, "fetch_parts", j -> WorkflowStorage.withdraw(j, bring, s.stored));
	}
	private static void begin(Minecraft mc) {
		Mind.reserve.drop(PARTS); // from here on they are there to be used
		if (atHome) { s.sub = "craft_work"; save(); startWork(mc, "craft_work", false); } else { s.sub = "harvest_rtp_send"; save(); }
	}
	private static void startWork(Minecraft mc, String kind, boolean search) {
		Item item = BlueprintAccounting.item(actionItem); int amount = actionNeed;
		startErrand(mc, kind, j -> {
			j.survival.active = true; j.gather.busy = true; j.gather.bulk = true;
			try {
				if (item == null) return "failed: unknown item " + actionItem;
				int before = j.count(item), target = before + amount, stall = 0;
				for (int iter = 0; iter < 4096 && j.count(item) < target; iter++) {
					int was = j.count(item);
					int ask = Math.min(target, was + 64); // small batches keep furnace loads and craft grids safe
					j.survival.supply(item, ask); workGot = j.count(item) - before;
					if (j.count(item) <= was) {
						if (!search || ++stall >= 2) break;
						j.gather.lookAround(null, false);
					} else stall = 0;
				}
				int got = j.count(item) - before; workGot = got;
				return (got > 0 ? "ok: got " : "failed: ") + actionItem + " +" + got + "/" + amount;
			} finally { j.gather.busy = false; j.gather.bulk = false; }
		});
	}
	/** What came of it goes into the book and the skill times. */
	private static void worked(boolean made) {
		long now = System.currentTimeMillis(); double work = workTicks / 20.0;
		if (workGot > 0) book(made ? Ledger.Kind.CRAFT : Ledger.Kind.GATHER, actionItem, workGot, 0, "", taken(), actionParts.isEmpty() ? "" : "from stock: " + actionParts);
		// with things from the stock it says nothing about getting it from nothing
		Mind.meter.add(made || !actionParts.isEmpty() ? "make" : "gather", actionItem, workGot > 0, Math.max(0, workGot), work, 0, now);
	}

	private static void stepHarvest(Minecraft mc) {
		if (s.sub.equals("fetch_parts")) {
			if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; log("fetched for " + actionItem + ": " + jobResult);
			begin(mc); return;
		}
		if (s.sub.equals("craft_work")) {
			if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; workTicks = jobTicks; log("crafting: " + jobResult);
			worked(true); if (!actionUpgrade) s.tries.crafted(actionItem, workGot); s.sub = ""; setPhase(Phase.ECONOMY); return;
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
		if (s.sub.equals("harvest_settle")) { if (++waitTicks < 25) return; s.sub = "harvest_work"; save(); startWork(mc, "harvest_work", true); return; }
		if (s.sub.equals("harvest_work")) {
			if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false; workTicks = jobTicks; log("harvest: " + jobResult);
			s.sub = "harvest_home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("harvest_home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("home after harvest failed: " + f); return; }
			if (!cmdTag.isEmpty()) return;
			Mind.meter.add("trip", "gather", true, 1, Math.max(0, taken() - workTicks / 20.0), 0, System.currentTimeMillis());
			int free = 0; for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) if (st.isEmpty()) free++;
			if (free < 9 && !s.chests.isEmpty()) { s.sub = "harvest_deposit"; save(); startErrand(mc, "harvest_deposit", j -> WorkflowStorage.depositAll(j, chestList(), KEEP, s.stored)); return; } // the next load needs room
			s.sub = "harvest_check"; save(); return;
		}
		if (s.sub.equals("harvest_deposit")) {
			if (BlueprintMod.printer.on() || !jobFinished) return; jobFinished = false; log("after harvest: " + jobResult); Mind.meter.add("stow", "", true, 1, jobTicks / 20.0, 0, System.currentTimeMillis());
			s.sub = "harvest_check"; save(); return;
		}
		if (s.sub.equals("harvest_check")) {
			worked(false); if (actionUpgrade) { log("upgrade: " + (workGot > 0 ? "got " : "did not get ") + actionItem); s.sub = ""; setPhase(Phase.ECONOMY); return; }
			switch (s.tries.hand(actionItem, workGot)) {
				case GO_ON -> { s.sub = ""; setPhase(Phase.ECONOMY); }
				case LOOK_FOR_PRICE -> { log("harvest failed twice for " + actionItem + "; scanning its AH price before giving up"); startRescan(mc, actionItem); }
				case GIVE_UP -> fail("cannot harvest/craft " + actionItem + ", and " + s.tries.why(actionItem));
			}
		}
	}

	private static void startRescan(Minecraft mc, String id) {
		Item it = BlueprintAccounting.item(id);
		if (it == null || it == Items.AIR) { fail("cannot price unknown item " + id); return; }
		quotes.remove(id);
		s.sub = "rescan_wait"; jobResult = ""; jobPending = true; jobFinished = false; jobTicks = 0; save();
		boolean ok = BlueprintMod.shop.remote(List.of(new Shopper.Wish(id, BlueprintAccounting.name(it), Math.max(1, lastDeficits.getOrDefault(id, actionNeed)))), false, 1e12, true);
		if (!ok) { jobPending = false; fail("price scan for " + id + " did not start: " + String.join(" / ", BlueprintMod.shop.answer)); }
	}

	private static void stepRescan(Minecraft mc) {
		if (BlueprintMod.printer.on()) return; if (!jobFinished) return; jobFinished = false;
		Quote q = BlueprintMod.shop.quote(actionItem);
		if (q != null && !q.lots.isEmpty()) { quotes.put(actionItem, q); log("single scan " + actionItem + ": " + q.count() + " for sale, from " + String.format(Locale.ROOT, "%.2f", q.lowest())); }
		else log("single scan " + actionItem + " found no offers: " + String.join(" / ", BlueprintMod.shop.answer));
		s.sub = ""; setPhase(Phase.ECONOMY);
	}

	private static void stepBuild(Minecraft mc) {
		if (s.sub.isEmpty()) {
			if (!ready(mc)) return;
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
            if (st.equals("complete")) { setPhase(Phase.DONE); BlueprintMod.shop.late().forEach(Workflow::log); active = false; statusText = "workflow complete"; save(); return; }
			s.blocker = ""; if (st.startsWith("needs more ")) for (String id : currentNeed(mc).keySet()) if (st.startsWith("needs more " + BlueprintAccounting.name(BlueprintAccounting.item(id)) + ":")) s.blocker = id; // this one is bought first
			if (st.startsWith("needs more") || st.startsWith("incomplete")) {
				s.buildFails++; if (s.buildFails > 12) { fail("build stalled: " + st); return; }
				s.sub = ""; setPhase(Phase.SCAN); return;
			}
			s.resumePhase = Phase.BUILD.name(); s.sub = ""; setPhase(Phase.RECOVERY); s.sub = "wait_respawn"; save();
		}
	}

	private static void stepRecovery(Minecraft mc) {
		if (s.sub.equals("gear")) { // fetching what was dropped; then home again, from wherever that ended
			if (!mc.player.isAlive() || !mc.player.onGround() || mc.gui.screen() != null || LostGear.before(mc)) return;
			s.sub = "wait_respawn"; save(); return;
		}
		if (s.sub.equals("wait_respawn") || s.sub.isEmpty()) {
			if (mc.player == null || !mc.player.isAlive()) return;
			if (mc.gui.screen() != null) { try { if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.player.closeContainer(); else mc.gui.setScreen(null); } catch (Throwable ignored) {} return; }
			s.sub = "home"; save(); send(mc, "home_go", "home " + s.homeName); return;
		}
		if (s.sub.equals("home")) {
			if (!cmdFail.isEmpty()) { String f = cmdFail; cmdFail = ""; fail("recovery /home " + s.homeName + " failed: " + f); return; }
			// if already home and command ignored/timed out? home_go checks dist; continue when cmd done
			if (!cmdTag.isEmpty()) return;
			if (LostGear.before(mc)) { s.sub = "gear"; return; }
			SiteCheck.Result r = SiteCheck.check(mc, BlueprintMod.placement, s.referenceY);
			if (!r.ok()) { fail("recovery site check: " + r.why()); return; }
			Phase p = s.resumePhase.isEmpty() ? Phase.PRECHECK : Phase.valueOf(s.resumePhase); s.resumePhase = ""; s.sub = ""; setPhase(p); return;
		}
	}

	private static String planSummary() {
		StringBuilder b = new StringBuilder(); for (Economy.Task t : lastPlan) b.append(t.kind()).append(':').append(t.id()).append('x').append(t.amount()).append(' '); return b.toString();
	}
}
