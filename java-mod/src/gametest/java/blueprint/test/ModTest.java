package blueprint.test;

import blueprint.mod.Speed;
import blueprint.mod.*;
import com.google.gson.*;
import com.mojang.blaze3d.platform.Window;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/** Uses the installed mod the way a player does: menu key, mouse clicks on buttons, then watches the server's world. */
public class ModTest implements FabricClientGameTest {
	final JsonObject result = new JsonObject(); private final List<String> failed = new ArrayList<>();
	ClientGameTestContext ctx; Path run, fixtures; private String name = "";
	private static final String TEST = env("BP_TEST", "build"), RATE = env("BP_RATE", "20");
	static String env(String k, String d) { String v = System.getenv(k); return v == null || v.isBlank() ? d : v; }

	void check(String name, boolean ok, Object detail) {
		name = this.name + name; JsonObject o = new JsonObject(); o.addProperty("pass", ok); o.addProperty("detail", String.valueOf(detail)); result.add(name, o);
		System.out.println("BPCHECK " + (ok ? "PASS " : "FAIL ") + name + " :: " + detail); if (!ok) failed.add(name);
	}

	@Override public void runTest(ClientGameTestContext c) {
		Mc.hud("blueprinttest", "frames", g -> { Motion.frames++; Look.frame(); Recorder.frame(net.minecraft.client.Minecraft.getInstance()); }); ctx = c; run = Path.of(System.getenv("BP_RUN_DIR")); fixtures = Path.of(System.getenv("BP_FIXTURES"));
		ctx.runOnClient(Speed::start); long wall = System.nanoTime();
		try {
			Files.createDirectories(run); forgetWorlds();
			try (var s = Files.list(fixtures)) { for (Path f : s.toList()) if (Formats.READ.stream().anyMatch(e -> f.toString().endsWith(e))) Files.copy(f, BlueprintMod.dir.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING); }
			if (TEST.equals("wildfarm") || TEST.equals("minewild")) {
				try(TestSingleplayerContext w=ctx.worldBuilder().adjustSettings(s->{
					s.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
					s.setWorldType(s.getNormalPresetList().stream().filter(e->e.preset()!=null&&e.preset().is(net.minecraft.world.level.levelgen.presets.WorldPresets.NORMAL)).findFirst().orElseThrow());
					s.setSeed(env("BP_WORLD_SEED","821"));
				}).create()){
					w.getConnection().waitForChunksRender(); if(Speed.X>1)w.getServer().runCommand("tick rate "+Float.parseFloat(RATE)*Speed.X);
					menu(); if(!ctx.computeOnClient(client->BlueprintMod.permission.allowed()))press("I've confirmed");closeMenu();
					if (TEST.equals("minewild")) new blueprint.mod.WildMine(ctx, w, this::check).run(); else new blueprint.mod.WildFarm(ctx,w,this::check).run();
				}
			} else if (TEST.equals("forage")) {
				try (TestSingleplayerContext w = world()) {
					importIt("tiny.nbt", false); menu(); if (!ctx.computeOnClient(client -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
					new blueprint.mod.FoodHuntCheck(ctx, w, this::check).run();
				}
			} else if (TEST.equals("mine")) {
				try (TestSingleplayerContext w = world()) {
					importIt("tiny.nbt", false); menu(); if (!ctx.computeOnClient(client -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
					new blueprint.mod.MineCheck(ctx, w, this::check).run();
				}
			} else if (TEST.equals("gather")) {
				try (TestSingleplayerContext w=world()){
					importIt("tiny.nbt",false); menu(); if(!ctx.computeOnClient(client->BlueprintMod.permission.allowed()))press("I've confirmed");closeMenu();
					new blueprint.mod.GatherCheck(ctx,w,this::check).run();
				}
			} else if (TEST.equals("wood")) {
				try (TestSingleplayerContext w = world()) {
					importIt("tiny.nbt", false); menu(); if (!ctx.computeOnClient(client -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
					if (!env("BP_PART", "").equals("talk")) new blueprint.mod.WoodCheck(ctx, w, this::check).run(env("BP_PART", "")); if (System.getProperty("blueprint.talk.port") != null) new blueprint.mod.TalkCheck(ctx, w, this::check).run();
				}
			} else if (TEST.equals("bench") && env("BP_LIST", "").equals("wild")) { // natural worlds, one per seed: an empty bag, mobs and nights as they come
				JsonObject bench = new JsonObject(); result.add("bench", bench);
				for (String seed : env("BP_SEEDS", "7").split("[ ,]+")) try (TestSingleplayerContext w = ctx.worldBuilder().adjustSettings(s -> {
					s.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL); s.setSeed(seed);
					s.setWorldType(s.getNormalPresetList().stream().filter(e -> e.preset() != null && e.preset().is(net.minecraft.world.level.levelgen.presets.WorldPresets.NORMAL)).findFirst().orElseThrow());
				}).create()) {
					w.getConnection().waitForChunksRender(); ctx.runOnClient(blueprint.mod.Speed::view); if (Speed.X > 1) w.getServer().runCommand("tick rate " + Float.parseFloat(RATE) * Speed.X);
					menu(); if (!ctx.computeOnClient(client -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
					new blueprint.mod.BenchCheck(ctx, w, this::check, bench).wild(Long.parseLong(seed), Integer.parseInt(env("BP_MOST", "24000"))); ctx.runOnClient(mc -> { if (!env("BP_VIEW", "").isEmpty()) mc.options.renderDistance().set(5); }); // the next world is waited for with the small view
				}
			} else if (TEST.equals("bench")) {
				try (TestSingleplayerContext w = world()) {
					importIt("tiny.nbt", false); menu(); if (!ctx.computeOnClient(client -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
					JsonObject bench = new JsonObject(); result.add("bench", bench); new blueprint.mod.BenchCheck(ctx, w, this::check, bench).run(env("BP_LIST", "pit trees tools armour vein house.litematic"), env("BP_SEEDS", "1"));
				}
			} else if (TEST.equals("newest")) {
				newest(env("BP_PART", ""));
			} else if (TEST.equals("moves")) { try (TestSingleplayerContext w = world()) { moves(w, env("BP_PART", "")); } } else if (TEST.equals("model")) { try (TestSingleplayerContext w = world()) { new blueprint.mod.ModelCheck(ctx, w, run, this::check).run(); moves(w, env("BP_PART", "gaps+climbing+building a way")); } } else if (TEST.equals("motion")) { try (TestSingleplayerContext w = world()) { new Motion(ctx, w, run).run(); } } else if (TEST.equals("market")) { try (TestSingleplayerContext w = world()) { new blueprint.mod.MarketCheck(ctx, this::check).run(); } } else if (TEST.equals("shop")) { try (TestSingleplayerContext w = world()) { shop(w); } } else if (TEST.equals("turned")) turned(); else if (TEST.equals("care")) { care(); new SupplyTest(this, ctx).care(); } else if (TEST.equals("living")) living(); else if (TEST.equals("look")) new Look(this, ctx, result).pictures(); else if (TEST.equals("gates")) { gates(); new SupplyTest(this, ctx).gates(); } else if (TEST.equals("supply")) new SupplyTest(this, ctx).run(); else if (TEST.equals("round")) round(); else if (TEST.equals("tools")) tools(); else if (TEST.equals("feel")) feel(); else if (TEST.equals("trips")) trips(); else if (TEST.equals("skills")) new SkillTest(this).run(); else if (TEST.equals("part")) part(System.getenv("BP_FILE")); else { build(System.getenv("BP_FILE")); for (String more : env("BP_MORE", "").split(",")) if (!more.isBlank()) { System.out.println("BPFILE " + more); name = more + ":"; build(more.trim()); } } // several in one client
		} catch (Throwable e) { check("exception", false, e); e.printStackTrace(); }
		result.addProperty("test", TEST); if (TEST.equals("wildfarm")) result.addProperty("worldSeed", env("BP_WORLD_SEED", "821")); result.addProperty("ticksPerSecond", RATE); result.addProperty("speed", Speed.X); System.out.println("BPINFO speed " + Speed.X + ": " + Speed.now() / 1_000_000_000 + " game seconds in " + (System.nanoTime() - wall) / 1_000_000_000 + " s"); result.addProperty("passed", failed.isEmpty());
		try {
			Files.writeString(run.resolve("result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
			Path log = BlueprintMod.dir.resolve("logs").resolve("placements.jsonl"); if (Files.exists(log)) Files.copy(log, run.resolve("placements.jsonl"), StandardCopyOption.REPLACE_EXISTING); Path why = log.resolveSibling("decisions.jsonl"); if (Files.exists(why)) Files.copy(why, run.resolve("decisions.jsonl"), StandardCopyOption.REPLACE_EXISTING);
		} catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
		if (!failed.isEmpty()) throw new AssertionError("failed: " + failed);
	}

	// ---- helpers ----
	/** What the mod remembers of the worlds of earlier runs: a new world can get the name of an old one, and then it would look for that one's chests and ores. Only in the test's own folder. */
	private static void forgetWorlds() throws java.io.IOException {
		Path mind = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().toAbsolutePath().resolve("blueprintmod").resolve("mind"); if (!mind.toString().contains("clientGameTest") || !Files.isDirectory(mind)) return;
		List<Path> old; try (var s = Files.walk(mind)) { old = s.filter(p -> mind.relativize(p).toString().startsWith("world_")).sorted(Comparator.reverseOrder()).toList(); }
		for (Path p : old) Files.deleteIfExists(p);
	}
	TestSingleplayerContext world() {
		TestSingleplayerContext w = ctx.worldBuilder().adjustSettings(s -> s.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL)).create();
		w.getConnection().waitForChunksRender(); w.getServer().runCommand("time set noon"); w.getServer().runCommand("tick rate " + Float.parseFloat(RATE) * Speed.X); return w;
	}
	/** The newer parts, a short run each: names in NewestCheck. */
	private void newest(String parts) throws Exception {
		try (TestSingleplayerContext w = world()) {
			importIt("tiny.nbt", false);
			menu();
			if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) press("I've confirmed");
			closeMenu();
			new blueprint.mod.NewestCheck(ctx, w, this::check).run(parts);
		}
	}
	private void shop(TestSingleplayerContext w) throws Exception {
		importIt("tiny.nbt", false); menu(); if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
		new blueprint.mod.ShopCheck(ctx, w, this::check, new blueprint.mod.ShopCheck.Hand() { public void menu() { ModTest.this.menu(); } public void press(String l) { ModTest.this.press(l); } public void close() { closeMenu(); } public void focus(boolean on) { ModTest.this.focus(on); } }).run(env("BP_LIST", "1"));
	}
	/** Pistons, observers, dispensers and droppers on a server that hangs. */
	private void turned() {
		try (TestSingleplayerContext w = world()) {
			menu(); if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
			new blueprint.mod.TurnCheck(ctx, w, this::check, new blueprint.mod.TurnCheck.Hand() { public void give() { ModTest.this.give(w, 0); } public void start() { ModTest.this.menu(); press("Start Printer"); } public void to(BlockPos p) { tp(w, p); w.getConnection().waitForChunksRender(); } }).run();
		}
	}
	void menu() { ctx.getInput().pressKey(BlueprintMod.menuKey); try { ctx.waitForScreen(MenuScreen.class); } catch (AssertionError e) { debug(); throw e; } ctx.waitTicks(2); }
	void closeMenu() { ctx.setScreen(() -> null); ctx.waitTick(); }
	private AbstractWidget find(String label) {
		return ctx.computeOnClient(c -> { AbstractWidget no = null; for (AbstractWidget a : Look.widgets(c.gui.screen())) if (a.getMessage().getString().startsWith(label)) { if (a.active) return a; if (no == null) no = a; } return no; }); // a title may start with the same word
	}
	/** Real cursor move and real left click. */
	void press(String label) {
		ctx.runOnClient(c -> Look.show(c.gui.screen(), label)); ctx.waitTick(); AbstractWidget w = find(label); if (w == null || !w.active) throw new AssertionError("button not usable: " + label);
		double s = ctx.computeOnClient(c -> (double) c.getWindow().getGuiScale()); boolean box = label.startsWith("I've");
		ctx.getInput().setCursorPos((w.getX() + (box ? 6 : w.getWidth() / 2.0)) * s, (w.getY() + w.getHeight() / 2.0) * s); ctx.waitTick(); ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT); ctx.waitTicks(2);
	}
	void pick(String file) { for (int i = 0; i < 200 && find(file) == null; i++) press(">"); if (find(file) == null) { debug(); throw new AssertionError("not listed: " + file); } }
	private void debug() { System.out.println("BPDEBUG " + ctx.computeOnClient(m -> m.gui.screen() + " mouse " + m.mouseHandler.getScaledXPos(m.getWindow()) + "," + m.mouseHandler.getScaledYPos(m.getWindow()) + " grabbed " + m.mouseHandler.isMouseGrabbed() + (m.gui.screen() == null ? "" : m.gui.screen().children().stream().map(x -> x instanceof AbstractWidget w ? w.getMessage().getString() + "@" + w.getX() + "," + w.getY() + (w.active ? "" : " off") : "?").toList()) + BlueprintMod.files())); ctx.takeScreenshot("failure"); }
	BlockState server(TestSingleplayerContext w, BlockPos p) { return w.getServer().computeOnServer(s -> w.getConnection().getServerLevel().getBlockState(p)); }
	/** Test set-up: exactly the listed materials plus dirt for temporary blocks, handed out before the printer starts. */
	void give(TestSingleplayerContext w, int spare) {
		Map<net.minecraft.world.item.Item, Integer> m = ctx.computeOnClient(c -> BlueprintMod.placement.materials(c.level));
		w.getServer().runCommand("give @a minecraft:dirt " + env("BP_DIRT", "8"));
		m.forEach((i, n) -> w.getServer().runCommand("give @a " + BuiltInRegistries.ITEM.getKey(i) + " " + (n + spare))); ctx.waitTicks(5);
	}
	void importIt(String file, boolean turn) {
		menu(); pick(file); press("Import"); if (turn) { press("Rotate"); press("Mirror"); } closeMenu();
	}
	int waitPrinter(int ticks) { int n = 0; while (BlueprintMod.printer.on() && n < ticks) { ctx.waitTicks(5); n += 5; } return n; }
	void waitPlaced(int count) { for (int i = 0; i < 2000 && BlueprintMod.printer.placed < count && BlueprintMod.printer.on(); i++) ctx.waitTick(); }
	double[] pose() { return ctx.computeOnClient(c -> new double[]{c.player.getX(), c.player.getY(), c.player.getZ(), c.player.getYRot(), c.player.getXRot()}); }
	/** Nothing pressed, nothing turned, nothing counted, over a full second. */
	boolean idle() {
		int in = BlueprintMod.printer.inputs; double[] z = pose();
		boolean up = ctx.computeOnClient(c -> !c.options.keyUp.isDown() && !c.options.keyShift.isDown() && !c.options.keyUse.isDown() && !c.options.keyJump.isDown() && !c.options.keyAttack.isDown());
		ctx.waitTicks(10); double[] a = pose(); ctx.waitTicks(20); double[] b = pose(); // a walking character slides a little after the key is up
		double coast = Math.hypot(a[0] - z[0], a[2] - z[2]), moved = Math.hypot(a[0] - b[0], a[2] - b[2]), turned = Math.abs(z[3] - b[3]) + Math.abs(z[4] - b[4]);
		boolean ok = up && in == BlueprintMod.printer.inputs && turned < 1e-6 && coast < .5 && moved < .01;
		System.out.println("BPINFO idle " + ok + ": keys up " + up + ", inputs " + in + "->" + BlueprintMod.printer.inputs + ", turned " + turned + ", coasted " + coast + ", then moved " + moved); return ok;
	}
	/** The server tells the client this level with its own method and packet; null = none. Not through the operator list: a single-player server calls the owner of its world "owner" whatever that list says. */
	void operator(TestSingleplayerContext w, net.minecraft.server.permissions.LevelBasedPermissionSet level) {
		w.getServer().runOnServer(s -> { try { var m = net.minecraft.server.players.PlayerList.class.getDeclaredMethod("sendPlayerPermissionLevel", net.minecraft.server.level.ServerPlayer.class, net.minecraft.server.permissions.LevelBasedPermissionSet.class); m.setAccessible(true); m.invoke(s.getPlayerList(), s.getPlayerList().getPlayers().get(0), level == null ? net.minecraft.server.permissions.LevelBasedPermissionSet.ALL : level); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } });
	}
	/** The server tells the client the level it gives the player by itself again. */
	void resetOperator(TestSingleplayerContext w) {
		w.getServer().runOnServer(s -> s.getPlayerList().sendPlayerPermissionLevel(s.getPlayerList().getPlayers().get(0)));
	}
	void focus(boolean on) {
		ctx.runOnClient(c -> { try { Field f = Window.class.getDeclaredField("focused"); f.setAccessible(true); f.setBoolean(c.getWindow(), on); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } });
	}
	void compare(TestSingleplayerContext w, String label) {
		Map<BlockPos, BlockState> want = Map.copyOf(BlueprintMod.placement.visible); List<String> bad = new ArrayList<>(); int ok = 0;
		for (var e : want.entrySet()) { BlockState s = server(w, e.getKey()); if (s.equals(e.getValue())) ok++; else bad.add(e.getKey().toShortString() + " want " + e.getValue() + " got " + s); }
		check(label + "_server_readback", bad.isEmpty(), ok + "/" + want.size() + " " + bad.stream().limit(12).toList());
		Set<BlockPos> extra = new TreeSet<>(); int[] lo = {9999, 9999, 9999}, hi = {-9999, -9999, -9999};
		for (BlockPos p : want.keySet()) { int[] q = {p.getX(), p.getY(), p.getZ()}; for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], q[i]); hi[i] = Math.max(hi[i], q[i]); } }
		for (BlockPos p : BlockPos.betweenClosed(lo[0] - 6, lo[1], lo[2] - 6, hi[0] + 6, hi[1] + 4, hi[2] + 6)) if (!want.containsKey(p) && !server(w, p).isAir()) extra.add(p.immutable());
		check(label + "_no_extra_blocks", extra.isEmpty(), extra);
	}
	void look() { ctx.runOnClient(c -> { var b = BlueprintMod.placement; c.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, b.visible.keySet().stream().map(net.minecraft.world.phys.Vec3::atCenterOf).reduce(net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3::add).scale(1.0 / b.visible.size())); }); ctx.waitTicks(4); }

	/** For somebody watching (BP_SHOW=1): after all checks, looks at the finished build from four sides and leaves the window open for a while. */
	private static final boolean SHOW = "1".equals(System.getenv("BP_SHOW"));
	private void showRound(TestSingleplayerContext w) {
		int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}; for (BlockPos p : BlueprintMod.placement.visible.keySet()) { int[] q = {p.getX(), p.getY(), p.getZ()}; for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], q[i]); hi[i] = Math.max(hi[i], q[i]); } }
		int x = (lo[0] + hi[0]) / 2, z = (lo[2] + hi[2]) / 2, rx = (hi[0] - lo[0]) / 2 + 5, rz = (hi[2] - lo[2]) / 2 + 5; w.getServer().runCommand("gamemode spectator @a");
		for (int[] v : new int[][]{{rx, rz}, {rx, -rz}, {-rx, -rz}, {-rx, rz}}) { tp(w, new BlockPos(x + v[0], hi[1] + 2, z + v[1])); look(); ctx.waitTicks(40); ctx.takeScreenshot("5-round"); ctx.waitTicks(200); }
	}

	// ---- tests ----
	private void build(String file) throws Exception {
		try (TestSingleplayerContext w = world()) {
			importIt(file, "1".equals(System.getenv("BP_TURNED")));
			check("imported", BlueprintMod.placement != null, MenuScreen.info()); if (BlueprintMod.placement == null) return;
			int total = BlueprintMod.placement.visible.size(), pre = Integer.parseInt(env("BP_PRE", "0")), floor = BlueprintMod.placement.origin.getY();
			// Shortcut for testing upper layers: the test itself puts the lower layers there first. Recorded in the result.
			if (pre > 0) { var want = Map.copyOf(BlueprintMod.placement.visible); w.getServer().runOnServer(s -> want.entrySet().stream().filter(e -> e.getKey().getY() < floor + pre && !(e.getValue().getBlock() instanceof net.minecraft.world.level.block.DoorBlock)).sorted(Comparator.comparingInt(e -> e.getKey().getY())).forEach(e -> w.getConnection().getServerLevel().setBlock(e.getKey(), e.getValue(), 2 | 16))); ctx.waitTicks(10); result.addProperty("layersPlacedByTest", pre); }
			look(); ctx.waitTicks(10); for (int frame = 0; frame < 400 && BlueprintMod.ghost.quads() == 0; frame++) ctx.waitTick(); ctx.takeScreenshot("1-ghost");
			check("ghost_textured", BlueprintMod.ghost.quads() > 0, BlueprintMod.ghost.quads() + " faces for " + total + " blocks");
			boolean creative = "1".equals(System.getenv("BP_CREATIVE")); if (creative) { w.getServer().runCommand("clear @a"); w.getServer().runCommand("gamemode creative @a"); ctx.waitTicks(20); check("creative_empty_bag", ctx.computeOnClient(c -> c.player.isCreative() && c.player.getInventory().isEmpty()), "in Creative with nothing"); } else give(w, 0);
			if ("1".equals(System.getenv("BP_PASTE"))) { String said = ctx.computeOnClient(c -> blueprint.mod.Paste.start(c, BlueprintMod.placement)); check("paste_started", said.startsWith("Pasting"), said); long t0 = System.nanoTime(); ctx.waitFor(c -> MenuScreen.info().stream().anyMatch(x -> x.startsWith("Pasted")), 6000); System.out.println("BPINFO paste " + (System.nanoTime() - t0) / 1_000_000 + " ms wall, " + MenuScreen.info()); ctx.waitTicks(10); compare(w, "paste"); w.getServer().runCommand("gamemode survival @a"); ctx.waitFor(c -> !c.player.isCreative(), 400); String no = ctx.computeOnClient(c -> blueprint.mod.Paste.why(c)); check("paste_refused_in_survival", no != null, no); return; }
			menu(); closeMenu(); profile(env("BP_PROFILE", "fast")); menu(); check("profile", BlueprintMod.printer.feel.profile().name().equalsIgnoreCase(env("BP_PROFILE", "fast")), BlueprintMod.printer.feel.profile()); if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) press("I've confirmed"); ctx.takeScreenshot("2-menu"); if (!env("BP_FILM", "off").equals("off")) { Recorder.TARGET = m -> m.gameRenderer.mainRenderTarget(); Recorder.on = new Recorder(run, Integer.parseInt(env("BP_FILM", "0"))); } if (SHOW) { closeMenu(); ctx.waitTicks(120); menu(); } press("Start Printer"); ctx.waitTicks(3);
			check("started", BlueprintMod.printer.on(), BlueprintMod.printer.status); long t0 = Speed.now();
			waitPlaced(total / 2); ctx.takeScreenshot("3-half"); int ticks = waitPrinter(60000); if (Recorder.on != null) System.out.println("BPFILM " + Recorder.on.finish());
			check("finished", BlueprintMod.printer.status.equals("complete"), BlueprintMod.printer.status + ", placed=" + BlueprintMod.printer.placed + " clicks=" + BlueprintMod.printer.clicks + " helpers=" + BlueprintMod.printer.helpers + " seconds=" + (Speed.now() - t0) / 1_000_000_000L + " " + BlueprintMod.printer.problems.stream().limit(12).toList());
			compare(w, "build"); int left = ctx.computeOnClient(c -> { int n = 0; for (var s : c.player.getInventory().getNonEquipmentItems()) if (!s.is(Printer.HELPER.asItem()) && !s.is(net.minecraft.world.item.Items.BUCKET)) n += s.getCount(); return n; });
			// A still pool makes some of its own sources: exactly that many full buckets stay in the bag. Empty buckets come back by design.
			long poured = BlueprintMod.placement.visible.values().stream().filter(s -> s.getFluidState().isSource()).count(), formed = poured - BlueprintMod.printer.filled; check("materials_exact", "1".equals(System.getenv("BP_CREATIVE")) || left == formed && (formed == 0 || BlueprintMod.placement.visible.values().stream().anyMatch(s -> s.is(net.minecraft.world.level.block.Blocks.WATER))), "left over: " + left + ", sources that formed by themselves: " + formed); look(); ctx.takeScreenshot("4-finished"); if (SHOW) showRound(w);
		}
	}

	/** The test as a disobedient server: turns one placed log round, and later takes one placed block away, as if the click had been refused. */
	private void fault(TestSingleplayerContext w, Printer pr, Map<BlockPos, BlockState> plan, List<String> made) {
		if (pr.placed < plan.size() * (made.size() + 2) / 4 || made.size() > 1) return; var axis = net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS; boolean turn = made.isEmpty();
		String done = w.getServer().computeOnServer(s -> { var l = w.getConnection().getServerLevel(); for (BlockPos p : new TreeSet<>(plan.keySet())) { BlockState b = l.getBlockState(p); if (!b.equals(plan.get(p)) || b.hasProperty(axis) != turn) continue; BlockState to = turn ? b.setValue(axis, net.minecraft.core.Direction.Axis.X) : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(); l.setBlock(p, to, 3); return p.toShortString() + " " + b + " -> " + to; } return null; }); if (done != null) { made.add(done); System.out.println("BPINFO fault " + done); }
	}
	/** Several small builds in one world, one after the other, each with its own folder of logs. BP_LIST = file:profile[:switch], separated by spaces. */
	/** Several tests in one client start, gates first: BP_LIST = gates supply tools redstone.nbt ... */
	private void round() throws Exception {
		String game = net.minecraft.SharedConstants.getCurrentVersion().id(), asked = env("BP_MC", ""); check("game_version", asked.isBlank() || asked.equals(game), "Minecraft " + game + ", mod " + net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("blueprintmod").orElseThrow().getMetadata().getVersion());
		for (String x : env("BP_LIST", "gates supply tools").split("[ ,]+")) { System.out.println("BPROUNDTEST " + x); try { if (x.equals("gates")) { gates(); new SupplyTest(this, ctx).gates(); } else if (x.equals("supply")) new SupplyTest(this, ctx).run(); else if (x.equals("tools")) tools(); else if (x.equals("care")) { care(); new SupplyTest(this, ctx).care(); } else if (x.equals("newest")) newest(""); else if (x.equals("turned")) turned(); else if (x.equals("living")) living(); else if (x.equals("fight")) new FightTest(this, ctx).run(); else if (x.equals("skills")) new SkillTest(this).run(); else if (x.equals("part")) part(System.getenv("BP_FILE")); else { name = x + ":"; build(x); name = ""; } } catch (Throwable e) { check(x + "_exception", false, e); e.printStackTrace(); } }
	}
	private void feel() throws Exception {
		Printer pr = BlueprintMod.printer; int n = 0;
		try (TestSingleplayerContext w = world()) {
			for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) w.getServer().runCommand(c);
			for (String item : env("BP_LIST", "house.litematic:fast").split("[ ,]+")) {
				String[] a = item.split(":"); String name = n + "-" + a[0].replaceAll("\\W.*", "") + "-" + a[1] + (a.length > 2 ? "-" + a[2] : ""); Path dir = run.resolve(name); Files.createDirectories(dir); Path log = BlueprintMod.dir.resolve("logs");
				w.getServer().runCommand("clear @a"); w.getServer().runCommand("effect give @a minecraft:saturation 1 20 true"); tp(w, new BlockPos(40 * (n++ + 1), w.getServer().computeOnServer(s -> w.getConnection().getServerLevel().getMinY()) + 4, 0)); ctx.runOnClient(c -> { c.player.setYRot(0); c.player.setXRot(10); }); w.getConnection().waitForChunksRender(); Files.deleteIfExists(log.resolve("placements.jsonl")); Files.deleteIfExists(log.resolve("decisions.jsonl"));
				ctx.runOnClient(c -> { try { BlueprintMod.load(BlueprintMod.dir.resolve(a[0])); } catch (Exception e) { throw new IllegalStateException(e); } }); boolean wrong = a.length > 2 && a[2].equals("fault"); give(w, wrong ? 1 : 0); profile(a[1]); Map<BlockPos, BlockState> plan = Map.copyOf(BlueprintMod.placement.visible); List<String> faults = new ArrayList<>(); pr.feel.mistakes(a.length > 2 && a[2].equals("slips")); pr.mistakesMade = 0; pr.steady = a.length > 2 && a[2].equals("before"); pr.seed = Long.parseLong(env("BP_SEED", "0")); pr.bridges = a.length < 3 || !a[2].equals("nobridge"); pr.decks = a.length < 3 || !a[2].equals("nodeck"); pr.byThing = a.length < 3 || !a[2].equals("layers");
				if (n == 1) { menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu(); } Recorder.TARGET = m -> m.gameRenderer.mainRenderTarget(); Recorder.on = new Recorder(dir, env("BP_FILM", "off").equals("off") ? 0 : Integer.parseInt(env("BP_FILM", "0")));
				menu(); press("Start Printer"); ctx.waitTicks(2); long t = Speed.now(); for (int i = 0; pr.on() && i < 20 * 60 * 8; i++) { ctx.waitTick(); if (wrong) fault(w, pr, plan, faults); } if (wrong) check(name + "_faults_made", faults.size() == 2, faults); if (pr.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); double sec = (Speed.now() - t) / 1e9; ctx.waitTicks(3);
				System.out.println("BPFILM " + name + " " + Recorder.on.finish()); for (String f : List.of("placements.jsonl", "decisions.jsonl")) if (Files.exists(log.resolve(f))) Files.copy(log.resolve(f), dir.resolve(f), StandardCopyOption.REPLACE_EXISTING);
				check(name + "_finished", pr.status.equals("complete"), String.format(Locale.ROOT, "%.1f s, ", sec) + pr.status + ", clicks " + pr.clicks + ", helpers " + pr.helpers + (pr.feel.mistakes() ? ", mistakes on purpose " + pr.mistakesMade : "") + " " + pr.problems.stream().limit(6).toList()); compare(w, name);
			}
		}
	}
	/** Back and forth between the same two places, 20 trips, nothing built. BP_LIST = percent:seed, separated by spaces. The yard (a wall one block high right across, a pillar in the way, a two block high wall with three gaps) is set up by command before the first Start. */
	private void trips() throws Exception {
		Printer pr = BlueprintMod.printer; int n = 0;
		try (TestSingleplayerContext w = world()) {
			for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) w.getServer().runCommand(c);
			BlockPos a = new BlockPos(0, w.getServer().computeOnServer(s -> w.getConnection().getServerLevel().getMinY()) + 4, 0), b = a.offset(24, 0, 0); tp(w, a); w.getConnection().waitForChunksRender();
			for (String f : List.of("6 0 -14 6 0 14 stone", "11 0 -1 12 2 1 stone", "18 0 -14 18 1 14 stone", "18 0 -4 18 1 -3 air", "18 0 0 18 1 1 air", "18 0 4 18 1 5 air")) { String[] v = f.split(" "); w.getServer().runCommand("fill " + xyz(a.offset(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]))) + " " + xyz(a.offset(Integer.parseInt(v[3]), Integer.parseInt(v[4]), Integer.parseInt(v[5]))) + " minecraft:" + v[6]); }
			for (String item : env("BP_LIST", "0:7 10:7 10:7 10:8").split("[ ,]+")) {
				String[] v = item.split(":"); String name = n + "-trips-" + v[0] + "-seed" + v[1]; Path dir = run.resolve(name); Files.createDirectories(dir); Path log = BlueprintMod.dir.resolve("logs"); tp(w, a); w.getServer().runCommand("effect give @a minecraft:saturation 1 20 true"); ctx.runOnClient(c -> { c.player.setYRot(-90); c.player.setXRot(10); }); Files.deleteIfExists(log.resolve("decisions.jsonl"));
				ctx.runOnClient(c -> { try { BlueprintMod.load(BlueprintMod.dir.resolve(env("BP_FIXTURE", "tiny.nbt"))); } catch (Exception e) { throw new IllegalStateException(e); } }); profile("fast"); pr.feel.vary(Integer.parseInt(v[0])); pr.pick(Feel.Profile.OWN); pr.seed = Long.parseLong(v[1]); pr.trips = new ArrayList<>(); for (int i = 0; i < 20; i++) pr.trips.add(i % 2 == 0 ? b : a);
				if (n++ == 0) { menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu(); } Recorder.TARGET = m -> m.gameRenderer.mainRenderTarget(); Recorder.on = new Recorder(dir, 0);
				try { menu(); press("Start Printer"); ctx.waitTicks(2); for (int i = 0; pr.on() && i < 20 * 60 * 4; i++) ctx.waitTick(); if (pr.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(3); } finally { pr.trips = null; pr.seed = 0; }
				System.out.println("BPFILM " + name + " " + Recorder.on.finish()); Files.copy(log.resolve("decisions.jsonl"), dir.resolve("decisions.jsonl"), StandardCopyOption.REPLACE_EXISTING); check(name + "_finished", pr.status.equals("complete"), pr.status + ", health " + ctx.computeOnClient(c -> c.player.getHealth()));
			}
		}
	}
	/** The movement skills; part = names of groups or courses with + between them. */
	private void moves(TestSingleplayerContext w, String part) throws Exception {
		Recorder[] film = {null, null}; Recorder.TARGET = m -> m.gameRenderer.mainRenderTarget(); new blueprint.mod.MovesCheck(ctx, w, run, this::check, new blueprint.mod.MovesCheck.Film() {
				// pictures of the first try of every course, one film per group; every other tick goes to the group's ticks.tsv
				@Override public void start(String name, boolean pictures) throws Exception { if (name != null) { stop(); Path d = run.resolve(name.replace(' ', '-')); Files.createDirectories(d.resolve("first-tries")); film[0] = new Recorder(d.resolve("first-tries"), env("BP_FILM", "off").equals("off") ? 0 : Integer.parseInt(env("BP_FILM", "0"))); film[1] = new Recorder(d, 0); } Recorder.on = film[pictures ? 0 : 1]; }
				@Override public void stop() throws Exception { Recorder.on = null; for (Recorder r : film) if (r != null) System.out.println("BPFILM " + r.finish()); film[0] = film[1] = null; }
			}, () -> { menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu(); }).run(part, Integer.parseInt(env("BP_TRIES", "10")));
	}
	void profile(String name) { ctx.runOnClient(c -> {
		Printer p = BlueprintMod.printer; if (!name.startsWith("own")) { p.pick(Feel.Profile.valueOf(name.toUpperCase(Locale.ROOT))); return; } // own2_900_40_0_0_4 = gait, turn, smooth, click, pause, ahead
		int[] v = Arrays.stream(name.substring(3).split("_")).mapToInt(Integer::parseInt).toArray(); p.feel.gait(v[0]); p.feel.turn(v[1]); p.feel.smooth(v[2]); p.feel.click(v[3]); p.feel.pause(v[4]); p.feel.ahead(v[5]); p.pick(Feel.Profile.OWN);
	}); }

	/** A big blueprint, one area of it, against a list made by a separate reader. BP_PART = x0,z0,x1,z1,top layer (file coordinates). */
	private void part(String file) throws Exception {
		int[] a = Arrays.stream(env("BP_PART", "0,84,18,127,5").split(",")).mapToInt(Integer::parseInt).toArray(); Map<BlockPos, String> all = new HashMap<>();
		for (String l : Files.readAllLines(fixtures.resolve(file.replace(".litematic", "-expected.tsv")))) { String[] t = l.split("\t"); all.put(new BlockPos(Integer.parseInt(t[0]), Integer.parseInt(t[1]), Integer.parseInt(t[2])), t[3]); }
		Printer pr = BlueprintMod.printer;
		try (TestSingleplayerContext w = world()) {
			for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) w.getServer().runCommand(c);
			long t0 = System.nanoTime(); importIt(file, false); check("imported", BlueprintMod.placement != null, MenuScreen.info() + " in " + (System.nanoTime() - t0) / 1_000_000 + " ms"); if (BlueprintMod.placement == null) return;
			Placement pl = BlueprintMod.placement; BlockPos o = pl.origin; int same = 0; String off = "";
			for (var e : all.entrySet()) { BlockState s = pl.visible.get(e.getKey().offset(o)); if (matches(s, e.getValue(), true)) same++; else off = e + " / " + s; }
			check("every_block_read_the_same", same == all.size() && pl.visible.size() == all.size(), same + "/" + all.size() + " " + off);
			result.addProperty("fpsWholeGhost", (Number) ctx.computeOnClient(c -> (Integer) c.getFps())); ctx.runOnClient(c -> c.player.setYRot(-60)); ctx.waitTicks(200); ctx.takeScreenshot("1-whole-ghost"); result.addProperty("fpsWholeGhostLater", (Number) ctx.computeOnClient(c -> (Integer) c.getFps())); result.addProperty("ghostFaces", BlueprintMod.ghost.quads());
			// Test set-up: move to the two points, and to the working side; a 2x2 pool to refill from.
			tp(w, o.offset(a[0], 0, a[1])); menu(); press("Point 1"); closeMenu(); tp(w, o.offset(a[2], 0, a[3])); menu(); press("Point 2"); press("Build:"); press("Layers"); for (int i = 0; i < a[4]; i++) press("Layer +"); ctx.takeScreenshot("2-menu"); closeMenu(); profile("fast");
			int mid = (a[1] + a[3]) / 2; BlockPos home = o.offset(a[0] - 5, 0, a[3] - 4), pool = home.offset(-4, -1, 0); w.getServer().runCommand("fill " + xyz(pool) + " " + xyz(pool.offset(1, 0, 1)) + " minecraft:water"); tp(w, home);
			Map<BlockPos, String> want = new HashMap<>(); all.forEach((p, n) -> { if (p.getX() >= a[0] && p.getX() <= a[2] && p.getZ() >= a[1] && p.getZ() <= a[3] && p.getY() <= a[4]) want.put(p.offset(o), n); });
			check("part_chosen", pl.visible.keySet().equals(want.keySet()), want.size() + " blocks, " + (a[4] + 1) + " layers"); look(); ctx.waitTicks(40); ctx.takeScreenshot("3-part-ghost");
			w.getServer().runCommand("give @a minecraft:dirt 40"); w.getServer().runCommand("give @a minecraft:bucket 20"); w.getServer().runCommand("give @a minecraft:bread 32"); menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu();
			SupplyTest sup = env("BP_SUPPLY", "0").equals("1") ? new SupplyTest(this, ctx) : null; if (sup != null) sup.part(w, o.offset(a[0], 0, 0), o.getZ() + a[3] - 4); int cmds = sup == null ? 0 : sup.commands;
				if (!env("BP_FILM", "off").equals("off")) { Recorder.TARGET = m -> m.gameRenderer.mainRenderTarget(); Recorder.on = new Recorder(run, Integer.parseInt(env("BP_FILM", "0"))); }
			int placed = 0, clicks = 0, filled = 0, helpers = 0, rounds = 0; double build = 0; Set<String> problems = new LinkedHashSet<>(); long limit = System.nanoTime() + Long.parseLong(env("BP_MINUTES", "60")) * 60_000_000_000L;
			while (rounds++ < 60 && System.nanoTime() < limit) {
				if (sup == null) restock(w, pl); menu(); press("Start Printer"); ctx.waitTicks(2); long t = Speed.now(); int shot = 0;
				while (pr.on() && System.nanoTime() < limit) { ctx.waitTicks(20); if (++shot % 60 == 0) System.out.println("BPPROGRESS " + pr.placed + " placed, " + pr.filled + " filled, at " + Arrays.toString(pose()).substring(0, 40)); }
				if (pr.on()) { ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(3); }
				double sec = (Speed.now() - t) / 1e9; build += sec; placed += pr.placed; clicks += pr.clicks; filled += pr.filled; helpers += pr.helpers; problems.addAll(pr.problems.stream().limit(25).toList());
				System.out.println("BPROUND " + rounds + ": " + pr.status + " placed " + pr.placed + " filled " + pr.filled + " in " + (int) sec + " s " + pr.problems.stream().limit(6).toList()); ctx.takeScreenshot("4-round-" + rounds);
				if (sup != null) { check("start_pressed_once_no_command_after", sup.commands == cmds, sup.told()); result.addProperty("supplyTrips", pr.supplyTrips); result.addProperty("chestsOpened", pr.chestsOpened); result.addProperty("supplySeconds", pr.supplyTicks / 20); }
				if (sup != null || !pr.status.startsWith("needs more")) break;
			}
			if (Recorder.on != null) System.out.println("BPFILM " + Recorder.on.finish());
			result.addProperty("printerSeconds", build); result.addProperty("restocks", rounds); result.addProperty("clicks", clicks); result.addProperty("helpers", helpers); result.addProperty("waterFills", filled);
			Map<String, Integer> skips = new TreeMap<>(); want.forEach((p, n) -> { if (skipped(server(w, p), n)) skips.merge(n.replaceAll("\\[.*", ""), 1, Integer::sum); }); int out = skips.values().stream().mapToInt(i -> i).sum(); result.addProperty("leftOutOnPurpose", skips.toString()); System.out.println("BPTYPE left out on purpose, counted neither right nor wrong: " + skips);
			check("finished", pr.status.equals(out == 0 ? "complete" : "complete except " + out + " left out on purpose"), pr.status + " placed=" + placed + " seconds=" + (int) build + " " + problems.stream().limit(25).toList());
			Map<String, int[]> types = new TreeMap<>(); List<String> bad = new ArrayList<>(); List<BlockPos> order = new ArrayList<>(want.keySet()); Collections.sort(order);
			for (BlockPos p : order) { String n = want.get(p), type = n.replaceAll("\\[.*", ""); int[] c = types.computeIfAbsent(type, k -> new int[2]); c[1]++; BlockState s = server(w, p); if (matches(s, n, false)) c[0]++; else if (skipped(s, n)) continue; else if (bad.size() < 400) bad.add(p.subtract(o).toShortString() + " want " + n + " got " + s); }
			JsonObject per = new JsonObject(); types.forEach((k, c) -> { per.addProperty(k, c[0] + "/" + c[1]); System.out.println("BPTYPE " + k + " " + c[0] + "/" + c[1]); }); result.add("perType", per); JsonArray ba = new JsonArray(); bad.forEach(ba::add); result.add("wrong", ba);
			int right = types.values().stream().mapToInt(c -> c[0]).sum(); check("server_readback", bad.isEmpty(), right + "/" + want.size() + (out > 0 ? " and " + out + " left out on purpose " : " ") + bad.stream().limit(8).toList());
			Set<String> extra = new TreeSet<>(); for (BlockPos p : BlockPos.betweenClosed(o.offset(a[0] - 8, 0, a[1] - 6), o.offset(a[2] + 6, a[4] + 4, a[3] + 6))) if (!want.containsKey(p) && !server(w, p).isAir()) extra.add(p.subtract(o).toShortString() + " " + server(w, p));
			check("no_extra_blocks", extra.isEmpty(), extra.size() + " " + extra.stream().limit(12).toList());
			menu(); press("Verifier"); check("mod_agrees", MenuScreen.info().contains("correct: " + right), MenuScreen.info()); closeMenu();
			for (int[] v : new int[][]{{a[0] - 9, 9, mid}, {a[0] + 9, 12, a[3] + 8}, {a[0] + 9, 4, a[3] - 10}}) { w.getServer().runCommand("gamemode spectator @a"); tp(w, o.offset(v[0], v[1], v[2])); look(); ctx.waitTicks(20); ctx.takeScreenshot("5-finished"); }
		}
	}
	static String xyz(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }
	void tp(TestSingleplayerContext w, BlockPos p) { w.getServer().runCommand("tp @a " + (p.getX() + .5) + " " + p.getY() + " " + (p.getZ() + .5)); ctx.waitTicks(10); }
	/** The approved exceptions, judged here without the mod's own rule: no loose piston head, and a piston stored pushed out stands there pulled in. */
	private static boolean skipped(BlockState s, String want) {
		if (matches(s, want, false)) return false; if (want.startsWith("piston_head[")) return s.isAir();
		return want.matches("(sticky_)?piston\\[.*extended=true.*") && matches(s, want.replace("extended=true", "extended=false"), false);
	}
	static boolean matches(BlockState s, String want, boolean age) {
		if (s == null) return false; String have = s.toString(); int b = want.indexOf('['); if (!have.startsWith("Block{minecraft:" + (b < 0 ? want : want.substring(0, b)) + "}")) return false; if (b < 0) return true;
		Set<String> h = new HashSet<>(List.of(have.substring(have.indexOf('[') + 1, have.length() - 1).split(","))); for (String kv : want.substring(b + 1, want.length() - 1).split(",")) if (!h.contains(kv) && (age || !kv.startsWith("age="))) return false; return true;
	}
	/** Between runs, with the printer off: the next blocks from the bottom up, as many as fit, only what is still missing. Same as emptying a chest. */
	private void restock(TestSingleplayerContext w, Placement pl) {
		Map<net.minecraft.world.item.Item, Integer> give = ctx.computeOnClient(c -> {
			Map<net.minecraft.world.item.Item, Integer> need = new LinkedHashMap<>(), out = new LinkedHashMap<>(); int room = -2; Map<net.minecraft.world.item.Item, Integer> held = new HashMap<>(); StringBuilder bag = new StringBuilder(); // two slots stay free for swaps
			for (var s : c.player.getInventory().getNonEquipmentItems()) { if (s.isEmpty()) room++; else { held.merge(s.getItem(), 1, Integer::sum); bag.append(s.getCount()).append(" ").append(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath()).append(", "); } } System.out.println("BPBAG free=" + (room + 2) + " " + bag);
			List<BlockPos> l = new ArrayList<>(pl.visible.keySet()); String ask = BlueprintMod.printer.status; l.sort(Comparator.comparing((BlockPos p) -> !ask.startsWith("needs more " + pl.visible.get(p).getBlock().getName().getString() + ":")).thenComparingInt(BlockPos::getY)); // what the Printer asked for first
			for (BlockPos p : l) { BlockState s = pl.visible.get(p); int more = Placement.lacking(c.level.getBlockState(p), s); if (more == 0 || Placement.leftOut(s) != null && !(s.getBlock() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock)) continue; var i = s.is(net.minecraft.world.level.block.Blocks.LAVA) && s.getFluidState().isSource() ? net.minecraft.world.item.Items.LAVA_BUCKET : s.getBlock().asItem(); if (i == net.minecraft.world.item.Items.AIR) continue; for (int most = i.getDefaultMaxStackSize(); more > 0; more--) { int n = need.getOrDefault(i, 0); if (n % most == 0 && n / most >= held.getOrDefault(i, 0)) { if (room <= 0) break; room--; } need.put(i, n + 1); } }
			need.forEach((i, n) -> { int have = 0; for (var s : c.player.getInventory().getNonEquipmentItems()) if (s.is(i)) have += s.getCount(); if (n > have) out.put(i, n - have); }); return out;
		});
		give.forEach((i, n) -> w.getServer().runCommand("give @a " + BuiltInRegistries.ITEM.getKey(i) + " " + n)); ctx.waitTicks(5); System.out.println("BPRESTOCK " + give);
	}

	<X> X player(TestSingleplayerContext w, java.util.function.Function<net.minecraft.server.level.ServerPlayer, X> f) { return w.getServer().computeOnServer(s -> f.apply(s.getPlayerList().getPlayers().get(0))); }
	void hunger(TestSingleplayerContext w, int food, float sat) { player(w, p -> { p.getFoodData().setFoodLevel(food); p.getFoodData().setSaturation(sat); return 0; }); }
	private static int has(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.item.Item i) { int n = 0; for (var s : p.getInventory().getNonEquipmentItems()) if (s.is(i)) n += s.getCount(); return n; }
	private static net.minecraft.world.item.ItemStack on(net.minecraft.server.level.ServerPlayer p, net.minecraft.world.entity.EquipmentSlot s) { return p.getItemBySlot(s); }
	private boolean until(int ticks, java.util.function.BooleanSupplier ok) { for (int i = 0; i < ticks; i++) { if (ok.getAsBoolean()) return true; ctx.waitTick(); } return false; }

	/** Small living-things fixtures, side by side in one world: the Printer builds each from bare ground, then commands feed it and the result is counted. From fixtures/living.json, chosen with BP_LIST. */
	private void living() throws Exception {
		Printer pr = BlueprintMod.printer; Set<String> only = new HashSet<>(List.of(env("BP_SKILLS", TEST.equals("living") ? env("BP_LIST", "") : "").trim().split("[ ,]+"))); only.remove(""); int n = 0; List<String> table = new ArrayList<>();
		try (TestSingleplayerContext w = world()) {
			var srv = w.getServer(); for (String c : List.of("gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) srv.runCommand(c);
			for (JsonElement line : JsonParser.parseString(Files.readString(Path.of(System.getenv("BP_FIXTURES")).resolve("living.json"))).getAsJsonArray()) {
				JsonObject skill = line.getAsJsonObject(); String name = skill.get("name").getAsString(); if (!only.isEmpty() && !only.contains(name)) continue; n++; String row = name; int before = failed.size();
				try {
					srv.runCommand("gamerule random_tick_speed 3"); srv.runCommand("tick rate " + Float.parseFloat(RATE) * Speed.X); srv.runCommand("kill @e[type=!minecraft:player]"); srv.runCommand("clear @a"); srv.runCommand("effect give @a minecraft:saturation 1 20 true"); tp(w, new BlockPos(48 * n, srv.computeOnServer(s -> w.getConnection().getServerLevel().getMinY()) + 4, 0)); ctx.runOnClient(c -> { c.player.setYRot(0); c.player.setXRot(10); }); w.getConnection().waitForChunksRender();
					ctx.runOnClient(c -> { try { BlueprintMod.load(BlueprintMod.dir.resolve("skill-" + name + ".nbt")); } catch (Exception e) { throw new IllegalStateException(e); } }); give(w, 0); srv.runCommand("give @a minecraft:dirt " + env("BP_DIRT", "56")); profile("fast"); if (n == 1) { menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu(); }
					Map<BlockPos, BlockState> want = Map.copyOf(BlueprintMod.placement.visible); BlockPos o = BlueprintMod.placement.origin; menu(); press("Start Printer"); long t = Speed.now(); waitPrinter(6000); if (pr.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(5); long sec = (Speed.now() - t) / 1_000_000_000L;
					List<String> bad = new ArrayList<>(); int aged = 0; for (var e : want.entrySet()) { BlockState s = server(w, e.getKey()); boolean ok = srv.computeOnServer(x -> Placement.diff(w.getConnection().getServerLevel(), e.getKey(), e.getValue()) == Placement.Diff.CORRECT); if (!ok) bad.add(e.getKey().subtract(o).toShortString() + " want " + e.getValue() + " got " + s); else if (!s.equals(e.getValue())) aged++; }
					check(name + "_built", bad.isEmpty() && pr.status.equals("complete"), (want.size() - bad.size()) + "/" + want.size() + " (" + aged + " right but already grown, wetter or bubbling), " + sec + " s, clicks " + pr.clicks + ", helpers " + pr.helpers + ", " + pr.status + " " + pr.problems.stream().limit(6).toList() + " " + bad.stream().limit(6).toList()); row += " | " + (want.size() - bad.size()) + "/" + want.size() + " in " + sec + " s";
					look(); ctx.takeScreenshot("skill-" + name + "-built"); tp(w, o.offset(-14, 0, 0)); List<String> said = new ArrayList<>(); boolean all = true; int at = 0; SkillMeasure look = srv.computeOnServer(x -> new SkillMeasure(w.getConnection().getServerLevel(), o, skill)); srv.runCommand("tick rate 100");
					for (JsonElement f : skill.getAsJsonArray("feed")) {
						if (f.isJsonObject()) { String r = srv.computeOnServer(x -> look.test(f.getAsJsonObject())); all &= !r.startsWith("NO "); if (!r.isEmpty()) said.add(r); }
						else if (f.getAsJsonPrimitive().isNumber()) for (int i = 0; i < f.getAsInt(); i++) { ctx.waitTick(); srv.runOnServer(x -> look.tick()); at++; }
						else srv.runCommand(SkillMeasure.put(f.getAsString(), o));
					}
					srv.runCommand("tick rate " + Float.parseFloat(RATE) * Speed.X); check(name + "_ran", all, "after " + at + " ticks: " + said); ctx.takeScreenshot("skill-" + name + "-ran"); row += " | " + (all ? "ran" : "DID NOT RUN") + " " + said;
				} catch (Throwable e) { check(name + "_error", false, e); if (pr.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); row += " | " + e; }
				table.add((failed.size() == before ? "pass " : "FAIL ") + row); System.out.println("BPSKILL " + table.getLast());
			}
		}
	}
	/** Looking after the character in the middle of a build. Hurting, hunger and the things in the bag come from commands; everything else the Printer does by itself. */
	private void care() {
		Printer pr = BlueprintMod.printer; Care c = BlueprintMod.care; var HEAD = net.minecraft.world.entity.EquipmentSlot.HEAD; var OFF = net.minecraft.world.entity.EquipmentSlot.OFFHAND;
		try (TestSingleplayerContext w = world()) {
			w.getServer().runCommand("gamerule spawn_mobs false"); importIt("house.litematic", false); Map<BlockPos, BlockState> want = Map.copyOf(BlueprintMod.placement.visible); give(w, 0);
			for (String s : List.of("give @a minecraft:totem_of_undying 1", "give @a minecraft:totem_of_undying 1", "give @a minecraft:totem_of_undying 1", "give @a minecraft:rotten_flesh 3", "give @a minecraft:bread 10", "give @a minecraft:cooked_beef 6", "give @a minecraft:golden_apple 1", "give @a minecraft:dead_bush 3", "give @a minecraft:cobweb 2", "item replace entity @a armor.head with minecraft:iron_helmet[damage=160]", "give @a minecraft:diamond_helmet", "give @a minecraft:iron_chestplate", "item replace entity @a inventory.24 with minecraft:cobblestone 5", "item replace entity @a inventory.25 with minecraft:cobblestone 7", "item replace entity @a inventory.26 with minecraft:cobblestone 9")) w.getServer().runCommand(s);
			ctx.waitTicks(5); c.junk(net.minecraft.world.item.Items.DEAD_BUSH, true); int cobble = player(w, p -> has(p, net.minecraft.world.item.Items.COBBLESTONE)), in = pr.inputs; ctx.waitTicks(30);
			check("off_means_nothing", in == pr.inputs && player(w, p -> on(p, OFF).isEmpty() && on(p, HEAD).is(net.minecraft.world.item.Items.IRON_HELMET)), "Printer off: no input, no totem, old helmet");
			profile("fast"); menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); press("Start Printer"); long t0 = Speed.now(); waitPlaced(15);
			check("totem_in_other_hand", player(w, p -> on(p, OFF).is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING) && has(p, net.minecraft.world.item.Items.TOTEM_OF_UNDYING) == 2), player(w, p -> on(p, OFF).toString()));
			check("armour_on_and_changed_before_breaking", player(w, p -> on(p, HEAD).is(net.minecraft.world.item.Items.DIAMOND_HELMET) && on(p, net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.IRON_CHESTPLATE) && has(p, net.minecraft.world.item.Items.IRON_HELMET) == 1), player(w, p -> on(p, HEAD) + ", " + on(p, net.minecraft.world.entity.EquipmentSlot.CHEST) + ", old helmet kept in the bag"));
			check("only_marked_junk_thrown", player(w, p -> has(p, net.minecraft.world.item.Items.DEAD_BUSH) == 0 && has(p, net.minecraft.world.item.Items.COBWEB) == 2 && has(p, net.minecraft.world.item.Items.ROTTEN_FLESH) == 3), "dead bushes (marked) out, cobwebs and rotten flesh (not marked) kept");
			long stacks = player(w, p -> p.getInventory().getNonEquipmentItems().stream().filter(s -> s.is(net.minecraft.world.item.Items.COBBLESTONE)).count()); check("half_stacks_joined", stacks <= 1 + cobble / 64, stacks + " stacks of cobblestone, " + cobble + " pieces at the start");
			waitPlaced(40); w.getServer().runCommand("damage @p 100 minecraft:generic"); boolean back = until(100, () -> player(w, p -> on(p, OFF).is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING) && has(p, net.minecraft.world.item.Items.TOTEM_OF_UNDYING) == 1 && p.isAlive()));
			check("totem_popped_and_replaced", back && pr.on(), "health right after " + player(w, p -> p.getHealth()) + ", totems left in the bag " + player(w, p -> has(p, net.minecraft.world.item.Items.TOTEM_OF_UNDYING)));
			int at = pr.placed; boolean on = until(2400, () -> pr.placed > at + 8 || !pr.on()); check("rests_then_goes_on_after_the_totem", on && pr.on() && player(w, p -> p.getHealth()) >= c.restAt(), "health " + player(w, p -> p.getHealth()) + ", placed " + at + " -> " + pr.placed);
			waitPlaced(90); int ate = pr.eaten, beef = player(w, p -> has(p, net.minecraft.world.item.Items.COOKED_BEEF)); hunger(w, 5, 0); boolean fed = until(400, () -> pr.eaten > ate && player(w, p -> p.getFoodData().getFoodLevel()) >= 13); check("eats_when_hungry", fed && pr.on() && player(w, p -> has(p, net.minecraft.world.item.Items.ROTTEN_FLESH) == 3 && has(p, net.minecraft.world.item.Items.GOLDEN_APPLE) == 1), "food " + player(w, p -> p.getFoodData().getFoodLevel()) + ", saturation " + player(w, p -> p.getFoodData().getSaturationLevel()) + ", eaten " + (pr.eaten - ate) + " of which beef " + (beef - player(w, p -> has(p, net.minecraft.world.item.Items.COOKED_BEEF))));
			waitPlaced(115); player(w, p -> { p.setHealth(6); return 0; }); ctx.waitTicks(10); int b = pr.placed; ctx.waitTicks(40); boolean still = pr.placed <= b + 1; boolean again = until(2400, () -> pr.placed > b + 8 || !pr.on()); check("rests_at_low_health", still && again && pr.on() && player(w, p -> p.getHealth()) >= c.goOnAt() - 1, "nothing placed while resting: " + still + ", went on at " + player(w, p -> p.getHealth()));
			waitPrinter(20000); check("build_finished_right", pr.status.equals("complete"), pr.status + ", placed=" + pr.placed + " eaten=" + pr.eaten + " seconds=" + (Speed.now() - t0) / 1_000_000_000L + " " + pr.problems); compare(w, "care_build"); look(); ctx.takeScreenshot("care-1");
			// All switches off: the same needs, and nothing happens.
			w.getServer().runCommand("item replace entity @a weapon.offhand with minecraft:air"); w.getServer().runCommand("tp @a ~60 ~ ~60"); ctx.waitTicks(20); for (int i = 0; i < 1; i++) { c.eat(false); c.rest(false); c.totem(false); c.armour(false); c.sort(false); }
			w.getServer().runCommand("item replace entity @a armor.head with minecraft:air"); w.getServer().runCommand("give @a minecraft:iron_helmet"); importIt("staircase.schem", false); give(w, 0); hunger(w, 6, 0); player(w, p -> { p.setHealth(7); return 0; }); menu(); press("Start Printer"); waitPrinter(6000);
			check("switches_off", pr.status.equals("complete") && pr.eaten == 0 && player(w, p -> on(p, OFF).isEmpty() && on(p, HEAD).isEmpty() && has(p, net.minecraft.world.item.Items.TOTEM_OF_UNDYING) == 1), pr.status + ", eaten " + pr.eaten);
			// No food and nothing to heal with: it rests, looks for food, and then says so and stops, instead of building on until the character dies.
			c.eat(true); c.rest(true); c.totem(true); c.armour(true); c.sort(true); for (String s : List.of("clear @a", "tp @a ~60 ~ ~60")) w.getServer().runCommand(s); ctx.waitTicks(20); importIt("staircase.schem", false); give(w, 0); hunger(w, 12, 0); player(w, p -> { p.setHealth(20); return 0; }); menu(); press("Start Printer"); ctx.waitTicks(3); waitPlaced(3); player(w, p -> { p.setHealth(6); return 0; }); ctx.waitTicks(20); int held = pr.placed; waitPrinter(1200);
			check("stops_when_health_does_not_come_back", pr.status.startsWith("stopped: health is") && pr.placed <= held + 1 && idle(), pr.status + ", placed " + held + " -> " + pr.placed);
			// Rests at once, and is hurt again and again there: it stops before it is dead. On a fresh site, for the rest of the old one is built in a few seconds.
			for (String s : List.of("clear @a", "tp @a ~60 ~ ~60")) w.getServer().runCommand(s); ctx.waitTicks(20); importIt("staircase.schem", false); give(w, 0); hunger(w, 20, 0); player(w, p -> { p.setHealth(20); return 0; }); menu(); press("Start Printer"); ctx.waitTicks(3); waitPlaced(3); player(w, p -> { p.setHealth(8); return 0; }); ctx.waitTicks(10); for (int i = 0; i < 12 && pr.on(); i++) { w.getServer().runCommand("damage @p 2 minecraft:generic"); ctx.waitTicks(25); }
			check("stops_when_health_keeps_falling", pr.status.startsWith("stopped: health is down") && player(w, p -> p.isAlive()), pr.status + ", health " + player(w, p -> p.getHealth()));
		}
	}

	/** One check of several: when it breaks off, that is a failure of its own, and the next one still runs. */
	private void step(String what, Runnable r) { try { r.run(); } catch (Throwable e) { check(what + "_broke_off", false, e); e.printStackTrace(); } }
	/** Printer off, window in front, no screen, allowed, nothing built yet and all the material in the bag. */
	private void fresh(TestSingleplayerContext w, Map<BlockPos, BlockState> want) {
		ctx.runOnClient(c -> { if (BlueprintMod.printer.on()) BlueprintMod.printer.stop("next check"); }); focus(true); ctx.setScreen(() -> null); ctx.waitTicks(3);
		w.getServer().runOnServer(s -> want.keySet().forEach(p -> w.getConnection().getServerLevel().setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16))); w.getServer().runCommand("clear @a"); ctx.waitTicks(5); give(w, 0);
		if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) { menu(); press("I've confirmed"); closeMenu(); }
	}
	private void gates() {
		Printer pr = BlueprintMod.printer; int inputsBeforeVisit = pr.inputs; TestWorldSave saveA; String file = "tiny.nbt"; Map<BlockPos, BlockState> want;
		try (TestSingleplayerContext a = world()) {
			saveA = a.getWorldSave(); importIt(file, false); give(a, 0); want = Map.copyOf(BlueprintMod.placement.visible);
			check("own_world_ticked_by_itself", ctx.computeOnClient(c -> BlueprintMod.permission.allowed()) && !pr.on() && pr.inputs == inputsBeforeVisit, "inputs before and after visit: " + inputsBeforeVisit + ", " + pr.inputs); ctx.runOnClient(c -> { BlueprintMod.permission.set(false); blueprint.mod.PermissionCheck.again(BlueprintMod.permission); }); check("tick_taken_away_stays_away", !ctx.computeOnClient(c -> BlueprintMod.permission.allowed()), "after coming back");
			check("servers_start_unticked", blueprint.mod.PermissionCheck.serversUnticked(), "server, Realm and LAN places"); menu(); check("start_disabled_until_ticked", !find("Start Printer").active, "button inactive"); closeMenu();
			int before = pr.inputs; boolean forced = ctx.computeOnClient(c -> pr.start(BlueprintMod.placement)); ctx.waitTicks(5); check("unticked_zero_inputs", !forced && pr.inputs == before && idle(), pr.status + ", inputs=" + (pr.inputs - before));
			menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); closeMenu(); check("tick_alone_does_not_start", !pr.on() && idle(), pr.status);
			boolean off = ctx.computeOnClient(c -> { pr.feel.mistakes(false); return pr.mistakesOff() != null; }), alone = ctx.computeOnClient(c -> { pr.feel.mistakes(true); return pr.mistakesOff() == null; });
			check("mistakes_switch", off && alone, "switched off: " + off + ", on: " + alone);
			operator(a, null); ctx.waitTicks(3);
			boolean noOp = ctx.computeOnClient(c -> c.player.permissions() == net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS), slips = ctx.computeOnClient(c -> pr.mistakesOff() == null);
			check("mistakes_and_guard_without_operator", noOp && slips && ctx.computeOnClient(c -> pr.guard()) && pr.on(), "client has no operator permission: " + noOp + ", mistakes allowed: " + slips + ", guard: " + pr.status);
			ctx.waitTicks(2); ctx.runOnClient(c -> pr.stop("test done")); resetOperator(a); ctx.waitTicks(3); ctx.runOnClient(c -> pr.feel.mistakes(false));
			// each for itself on an empty site, so that one that goes wrong does not take the others with it
			step("focus", () -> { // another window in front: it goes on, that is meant so
				fresh(a, want); menu(); press("Start Printer"); waitPlaced(1); boolean was = pr.on(); focus(false); ctx.waitTicks(4); boolean on = pr.on() || pr.status.equals("complete"); check("focus_loss_goes_on", was && on, pr.status + ", placed=" + pr.placed);
				int at = pr.placed; focus(true); ctx.waitTicks(5); System.out.println("BPINFO screen after focus loss: " + ctx.computeOnClient(c -> String.valueOf(c.gui.screen())) + ", " + pr.status); until(400, () -> pr.placed > at || !pr.on()); check("focus_back_goes_on_too", pr.status.equals("complete") || pr.on() && pr.placed > at, pr.status + ", placed=" + at + " -> " + pr.placed);
			});
			step("menu", () -> { fresh(a, want); menu(); press("Start Printer"); waitPlaced(1); boolean was = pr.on(); menu(); check("opening_a_menu_stops", was && !pr.on(), pr.status); closeMenu(); });
			step("stop_key", () -> { fresh(a, want); menu(); press("Start Printer"); ctx.waitTicks(8); boolean was = pr.on(); ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(2); check("stop_key_stops", was && !pr.on() && idle(), pr.status); });
			step("permission", () -> { fresh(a, want); menu(); press("Start Printer"); ctx.waitTicks(8); boolean was = pr.on(); ctx.runOnClient(c -> BlueprintMod.permission.set(false)); ctx.waitTicks(2); check("removing_permission_stops", was && !pr.on() && idle(), pr.status); });
			step("site_before_closing", () -> fresh(a, want));
			menu(); if (!ctx.computeOnClient(c0 -> BlueprintMod.permission.allowed())) press("I've confirmed"); press("Start Printer"); ctx.waitTicks(12); check("running_when_world_closes", pr.on(), pr.status + ", placed this time=" + pr.placed);
		}
		ctx.waitTicks(3); int n = pr.inputs; check("world_close_stops", !pr.on(), pr.status);
		try (TestSingleplayerContext b = world()) {
			boolean started = ctx.computeOnClient(c -> { BlueprintMod.placement = null; try { BlueprintMod.load(BlueprintMod.dir.resolve(file)); } catch (Exception e) { throw new IllegalStateException(e); } BlueprintMod.permission.set(false); return pr.start(BlueprintMod.placement); });
			check("unticked_second_world_zero_inputs", !started && !pr.on() && pr.inputs == n && idle(), BlueprintMod.permission.here().id() + ": " + pr.status);
		}
		try (TestSingleplayerContext a = saveA.open()) {
			a.getConnection().waitForChunksRender(); ctx.waitTicks(5);
			check("blueprint_back_printer_off", BlueprintMod.placement != null && BlueprintMod.placement.visible.equals(want) && BlueprintMod.permission.allowed() && !pr.on() && idle(), pr.status);
			Set<BlockPos> done = new HashSet<>(); want.forEach((p, s) -> { if (server(a, p).equals(s)) done.add(p); });
			menu(); press("Start Printer"); waitPrinter(6000); check("resume_completes", pr.status.equals("complete"), "already right=" + done.size() + " placed=" + pr.placed + " clicks=" + pr.clicks + " " + pr.status + pr.problems);
			compare(a, "resume"); check("temporary_blocks_gone", pr.temporary.isEmpty(), pr.temporary); look(); ctx.takeScreenshot("resumed");
		}
	}

	/** Import of every format, capture, round trip, transforms, layers. No printing. */
	/** A copy of a fixture that says it was saved by another game version. */
	private static String dated(String file, int version) throws Exception {
		var root = net.minecraft.nbt.NbtIo.readCompressed(BlueprintMod.dir.resolve(file), net.minecraft.nbt.NbtAccounter.unlimitedHeap()); (root.contains("Schematic") ? root.getCompoundOrEmpty("Schematic") : root).putInt("DataVersion", version);
		String name = "dated-" + version + "-" + file; net.minecraft.nbt.NbtIo.writeCompressed(root, BlueprintMod.dir.resolve(name)); return name;
	}
	private void tools() throws Exception {
		try (TestSingleplayerContext w = world()) {
			var same = new Object() { boolean of(String x, String y) throws Exception { Blueprint a = Formats.read(BlueprintMod.dir.resolve(x)), b = Formats.read(BlueprintMod.dir.resolve(y)); Map<BlockPos, BlockState> m = new HashMap<>(), n = new HashMap<>(); a.cells.forEach((p, c) -> m.put(p, c.state())); b.cells.forEach((p, c) -> n.put(p, c.state())); return m.equals(n); } };
			check("litematic_negative_size_same", same.of("house.litematic", "house-negative.litematic"), "house"); check("old_schematic_numbers", same.of("old.schematic", "old-expected.nbt"), "6 blocks with 1.12 numbers"); check("schem_v2_equals_v3", same.of("staircase.schem", "staircase-v2.schem"), "staircase");
			int now = net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version(); check("new_version_number_with_old_names_same", same.of("tiny.nbt", dated("tiny.nbt", now)), "tiny, saved the way Litematica does, data version " + now); check("schem_of_this_version_same", same.of("staircase.schem", dated("staircase.schem", now)), "data version " + now);
			String newer = null; try { Formats.read(BlueprintMod.dir.resolve(dated("tiny.nbt", now + 1))); } catch (Exception e) { newer = e.getMessage(); } check("refused_newer_game", newer != null && newer.contains("newer game version"), newer);
			Path cut = BlueprintMod.dir.resolve("cut.litematic"); byte[] all = Files.readAllBytes(BlueprintMod.dir.resolve("house.litematic")); Files.write(cut, Arrays.copyOf(all, all.length / 2)); String why = null; try { Formats.read(cut); } catch (Exception e) { why = e.toString(); } check("refused_half_file", why != null, why); Files.delete(cut);
			// Put a build into the world by test command, capture it with the menu, read it back.
			importIt("redstone.nbt", false); Map<BlockPos, BlockState> want = Map.copyOf(BlueprintMod.placement.visible); BlockPos o = BlueprintMod.placement.origin;
			w.getServer().runOnServer(s -> want.entrySet().stream().sorted(Comparator.comparingInt(e -> e.getKey().getY())).forEach(e -> w.getConnection().getServerLevel().setBlock(e.getKey(), e.getValue(), 2 | 16))); ctx.waitTicks(10);
			menu(); press("Verifier"); check("verifier_all_correct", MenuScreen.info().contains("correct: " + want.size()) && MenuScreen.info().contains("missing: 0") && MenuScreen.info().contains("wrong: 0"), MenuScreen.info());
			ctx.runOnClient(c -> { BlueprintMod.cornerA = o; BlueprintMod.cornerB = o.offset(7, 2, 5); }); closeMenu(); menu(); press("Save .litematic"); String lm = MenuScreen.info().get(0); press("Save .nbt"); String nb = MenuScreen.info().get(0);
			check("capture_litematic_round_trip", same.of("redstone.nbt", lm.replace("Saved ", "")), lm); check("capture_nbt_round_trip", same.of("redstone.nbt", nb.replace("Saved ", "")), nb); closeMenu(); for (String s : List.of(lm, nb)) { String n = s.replace("Saved ", ""); Files.copy(BlueprintMod.dir.resolve(n), run.resolve(n)); } // the Bedrock tests read these
			w.getServer().runOnServer(s -> { var l = w.getConnection().getServerLevel(); l.setBlock(o, net.minecraft.world.level.block.Blocks.BEDROCK.defaultBlockState(), 2 | 16); l.setBlock(o.offset(1, 0, 0), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16); l.setBlock(o.offset(3, 2, 3), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2 | 16); l.setBlock(o.offset(0, 1, 0), want.get(o.offset(0, 1, 0)).rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_180), 2 | 16); }); ctx.waitTicks(10);
			menu(); press("Verifier"); check("verifier_finds_each_mistake", MenuScreen.info().containsAll(List.of("missing: 1", "wrong: 1", "state: 1")), MenuScreen.info()); closeMenu(); look(); ctx.waitTicks(10); ctx.takeScreenshot("mistakes");
			// Turning four times and mirroring twice must give back the start.
			var start = Map.copyOf(BlueprintMod.placement.visible); menu(); for (int i = 0; i < 4; i++) press("Rotate"); check("four_turns_identity", BlueprintMod.placement.visible.equals(start), "rotate x4"); press("Mirror"); check("mirror_changes", !BlueprintMod.placement.visible.equals(start), "mirror once"); press("Mirror"); press("Mirror"); check("mirror_cycle_identity", BlueprintMod.placement.visible.equals(start), "mirror x3");
			press("Layers"); press("Layers"); int one = BlueprintMod.placement.visible.size(); check("single_layer", one == 48, one + " blocks in layer 0"); press("Layer +"); check("next_layer", BlueprintMod.placement.visible.keySet().stream().allMatch(p -> p.getY() == o.getY() + 1), BlueprintMod.placement.visible.size()); ctx.takeScreenshot("menu"); closeMenu();
		}
	}
}
