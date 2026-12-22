package blueprint.test;

import blueprint.mod.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** Pictures of every screen, the ghost and the HUD, the layout check, and the frame rate of a big ghost. Works on the old and the new look alike. */
final class Look {
	static final String LONG = "my very long blueprint name from a forum post v2 final (3).litematic";
	private final ModTest t; private final ClientGameTestContext ctx; private final JsonObject result;
	Look(ModTest t, ClientGameTestContext ctx, JsonObject result) { this.t = t; this.ctx = ctx; this.result = result; }

	// ---- sizes ----
	private record Size(int w, int h, int scale) { @Override public String toString() { return w + "x" + h + "-s" + scale; } }
	private int max(int w, int h) { return Math.max(1, Math.min(w / 320, h / 240)); }
	/** Every scale the game allows in the window that is open. */
	private List<Size> sizes() { List<Size> l = new ArrayList<>(); for (int s = 1; s <= max(wide, high); s++) l.add(new Size(wide, high, s)); return l; }
	private Size normal() { return new Size(wide, high, 2); }
	private int wide, high;
	private void size(Size s) {
		if (s.w != wide || s.h != high) throw new AssertionError("the window must keep its size: " + s); ctx.runOnClient(c -> { c.options.guiScale().set(s.scale); c.resizeGui(); }); ctx.waitTicks(3);
		int got = ctx.computeOnClient(c -> (int) c.getWindow().getGuiScale()); if (got != s.scale) throw new AssertionError("scale " + got + " instead of " + s);
	}


	// ---- layout check ----
	static List<AbstractWidget> widgets(ContainerEventHandler c) { List<AbstractWidget> l = new ArrayList<>(); for (GuiEventListener x : c.children()) { if (x instanceof AbstractWidget a && McTest.visible(a)) l.add(a); if (x instanceof ContainerEventHandler i) l.addAll(widgets(i)); } return l; }
	/** Scrolls until the widget with this label is in view, as the mouse wheel would. */
	static void show(ContainerEventHandler screen, String label) {
		for (GuiEventListener x : screen.children()) if (x instanceof net.minecraft.client.gui.components.AbstractScrollArea s && x instanceof ContainerEventHandler i) for (AbstractWidget a : widgets(i)) if (a.active && a.getMessage().getString().startsWith(label)) {
			if (a.getY() < s.getY()) s.setScrollAmount(s.scrollAmount() + a.getY() - s.getY() - 4); else if (a.getBottom() > s.getBottom()) s.setScrollAmount(s.scrollAmount() + a.getBottom() - s.getBottom() + 4); return;
		}
	}
	/** No two widgets overlap, none is outside the screen (one inside a scrolling area: none is outside its width). */
	private List<String> layout() { return ctx.computeOnClient(c -> layout(c.gui.screen())); }
	private static List<String> layout(net.minecraft.client.gui.screens.Screen s) {
			List<String> bad = new ArrayList<>(); Map<AbstractWidget, AbstractWidget> in = new IdentityHashMap<>(); List<AbstractWidget> all = widgets(s);
			for (AbstractWidget a : all) if (a instanceof ContainerEventHandler i) for (AbstractWidget k : widgets(i)) in.put(k, a);
			for (AbstractWidget a : all) {
				String n = a.getMessage().getString() + "@" + a.getX() + "," + a.getY() + " " + a.getWidth() + "x" + a.getHeight(); AbstractWidget p = in.get(a);
				if (a.getX() < 0 || a.getRight() > s.width || p == null && (a.getY() < 0 || a.getBottom() > s.height)) bad.add("outside: " + n); if (p != null && (a.getX() < p.getX() || a.getRight() > p.getRight())) bad.add("outside its area: " + n);
				if (a.getWidth() < 1 || a.getHeight() < 1) bad.add("no size: " + n);
				for (AbstractWidget b : all) if (a != b && System.identityHashCode(a) <= System.identityHashCode(b) && in.get(a) == in.get(b) && a.getX() < b.getRight() && b.getX() < a.getRight() && a.getY() < b.getBottom() && b.getY() < a.getBottom()) bad.add("overlap: " + n + " / " + b.getMessage().getString());
			}
			if (all.isEmpty()) bad.add("no widgets"); List<String> say = all.stream().map(a -> a.getMessage().getString()).toList();
			if (s instanceof MenuScreen) { for (String g : List.of("Start Printer", "Stop")) if (!say.contains(g)) bad.add("not there: " + g); if (say.contains("Blueprint file") || !say.contains("Close list")) for (String g : List.of("Blueprint file", "Position", "Check", "Layers and area", "Speed profile", "Look after me", "Supply chests", "Save from world", "Market")) if (!say.contains(g)) bad.add("not there: " + g); }
			return bad;
	}
	/** Pages of other windows, by calculation only: nothing is ever drawn at these sizes. 320x240 is the smallest page there is. */
	private static final int[][] WINDOWS = {{640, 480}, {854, 480}, {1024, 768}, {1280, 720}, {1280, 960}, {1366, 768}, {1600, 900}, {1920, 1017}, {1920, 1080}, {2560, 1080}, {2560, 1440}, {3840, 2160}};
	private void calculated(String name) {
		Set<List<Integer>> pages = new LinkedHashSet<>(); for (int[] w : WINDOWS) for (int k = 1; k <= max(w[0], w[1]); k++) pages.add(List.of((w[0] + k - 1) / k, (w[1] + k - 1) / k));
		List<String> bad = ctx.computeOnClient(c -> { List<String> l = new ArrayList<>(); var s = c.gui.screen(); int w = s.width, h = s.height; try { for (List<Integer> g : pages) { s.resize(g.get(0), g.get(1)); if (s.width != g.get(0) || s.height != g.get(1)) l.add("size not taken over: " + g); for (String x : layout(s)) l.add(name + " " + g + " " + x); } } finally { s.resize(w, h); } return l; });
		t.check("layout_calculated_" + name, bad.isEmpty(), pages.size() + " page sizes, " + bad.size() + " problems " + bad.stream().limit(6).toList());
	}
	private void page(String name, Size s, List<String> bad) { size(s); for (String l : layout()) bad.add(name + " " + s + " " + l); ctx.waitTicks(2); ctx.takeScreenshot(name + "-" + s); }
	private void everySize(String name) { List<String> bad = new ArrayList<>(); List<Size> l = sizes(); for (Size s : l) page(name, s, bad); size(normal()); t.check("layout_" + name + "_" + wide, bad.isEmpty(), l.size() + " sizes, " + bad.size() + " problems " + bad.stream().limit(6).toList()); calculated(name); }

	// ---- pictures ----
	/** The window keeps the size it starts with. The test API copies the picture to the size Windows reports last, while the image on the way to the screen still has the old one; that resets the graphics driver. */
	private Size window() { int[] x = ctx.computeOnClient(c -> new int[]{c.getWindow().getWidth(), c.getWindow().getHeight()}); if (x[0] != 854 || x[1] != 480) throw new AssertionError("only at 854x480, not " + x[0] + "x" + x[1]); wide = x[0]; high = x[1]; Size s = new Size(wide, high, max(wide, high)); size(s); ctx.waitTicks(20); return s; }
	void pictures() throws Exception {
		Files.copy(BlueprintMod.dir.resolve("house.litematic"), BlueprintMod.dir.resolve(LONG), StandardCopyOption.REPLACE_EXISTING); window();
		try (TestSingleplayerContext w = t.world()) {
			w.getServer().runCommand("gamerule spawn_mobs false"); w.getServer().runCommand("gamerule advance_time false");
			ctx.runOnClient(c -> c.options.menuBackgroundBlurriness().set(0));
			{
				size(normal());
				t.menu(); everySize("menu-empty"); t.pick(LONG); t.press("Import"); everySize("menu-loaded"); if (!BlueprintMod.permission.allowed()) t.press("I've confirmed"); t.press("Verifier"); everySize("menu-verifier"); t.closeMenu();
				t.menu(); t.press("Material List"); everySize("menu-materials"); t.closeMenu();
				BlockPos c = ctx.computeOnClient(m -> m.player.blockPosition()).east(2); w.getServer().runCommand("setblock " + c.getX() + " " + c.getY() + " " + c.getZ() + " minecraft:chest"); ctx.waitTicks(5); float[] turn = ctx.computeOnClient(m -> new float[]{m.player.getYRot(), m.player.getXRot()});
				ctx.runOnClient(m -> m.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, net.minecraft.world.phys.Vec3.atCenterOf(c))); ctx.waitTicks(5); t.menu(); t.press("Mark chest"); everySize("menu-chests"); t.press("Placed here"); everySize("menu-placed"); t.press("Unmark chest"); t.closeMenu(); w.getServer().runCommand("setblock " + c.getX() + " " + c.getY() + " " + c.getZ() + " minecraft:air"); ctx.runOnClient(m -> { m.player.setYRot(turn[0]); m.player.setXRot(turn[1]); });
				LookGroups.add(); t.menu(); everySize("menu-more-groups"); t.closeMenu(); LookGroups.remove();
				LookMarket.fill(); ctx.setScreen(MarketScreen::new); ctx.waitTicks(20); everySize("market"); t.closeMenu();
				BlockPos o = BlueprintMod.placement.origin; ghosts(w); hud(w); w.getServer().runCommand("clear @a"); clean(w, o);
			}
		} finally { Files.deleteIfExists(BlueprintMod.dir.resolve(LONG)); }
	}
	/** Test set-up between Printer runs: takes away what the pictures needed. */
	private void clean(TestSingleplayerContext w, BlockPos o) { w.getServer().runOnServer(s -> { var v = w.getConnection().getServerLevel(); for (BlockPos q : BlockPos.betweenClosed(o.offset(-7, 0, -5), o.offset(22, 14, 22))) if (!v.getBlockState(q).isAir()) v.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | 16); }); ctx.waitTicks(10); }
	private void cam(TestSingleplayerContext w, double x, double y, double z, double tx, double ty, double tz) {
		w.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", x, y - 1.62, z)); ctx.waitTicks(4); ctx.runOnClient(c -> c.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(tx, ty, tz))); ctx.waitTicks(6);
	}
	private void shots(String name) { ctx.waitTicks(20); ctx.takeScreenshot(name + "-" + wide); }
	/** The house half built, with every kind of mistake in it. Test set-up by command. */
	private void ghosts(TestSingleplayerContext w) {
		w.getServer().runCommand("gamemode spectator @a"); Placement p = BlueprintMod.placement; BlockPos o = p.origin; Map<BlockPos, BlockState> want = Map.copyOf(p.visible);
		int[] hi = {0, 0, 0}; for (BlockPos q : want.keySet()) { hi[0] = Math.max(hi[0], q.getX() - o.getX()); hi[1] = Math.max(hi[1], q.getY() - o.getY()); hi[2] = Math.max(hi[2], q.getZ() - o.getZ()); }
		double cx = o.getX() + hi[0] / 2.0 + .5, cy = o.getY() + hi[1] / 2.0, cz = o.getZ() + hi[2] / 2.0 + .5;
		cam(w, cx - 7, cy + 5, cz - 9, cx, cy, cz); shots("ghost-missing-grass"); cam(w, cx - 5, o.getY() + .3, cz - 7, cx, cy + 4, cz); shots("ghost-missing-sky");
		w.getServer().runCommand("fill " + (o.getX() - 6) + " " + (o.getY() - 1) + " " + (o.getZ() + hi[2] + 3) + " " + (o.getX() + hi[0] + 8) + " " + (o.getY() + 9) + " " + (o.getZ() + hi[2] + 3) + " stone");
		cam(w, cx - 3, cy + 1, cz - 9, cx, cy, cz); shots("ghost-missing-stone");
		List<BlockPos> l = new ArrayList<>(want.keySet()); l.sort(Comparator.comparingInt((BlockPos q) -> q.getY()).thenComparing((a, b) -> a.compareTo(b))); int[] made = {0, 0, 0, 0};
		w.getServer().runOnServer(s -> {
			var v = w.getConnection().getServerLevel(); int n = 0;
			for (BlockPos q : l) { BlockState x = want.get(q), y = x; if (q.getY() > o.getY() + hi[1] / 2) break; n++;
				if (n % 11 == 5) { y = Blocks.GOLD_BLOCK.defaultBlockState(); made[1]++; } else if (n % 17 == 3) { made[3]++; continue; } else made[0]++;
				v.setBlock(q, y, 2 | 16); }
			for (BlockPos q : l) { BlockState x = want.get(q), y = x.rotate(Rotation.CLOCKWISE_90); if (!y.equals(x) && !(x.getBlock() instanceof DoorBlock) && made[2] < 8) { v.setBlock(q, y, 2 | 16); made[2]++; } }
			int extra = 0; for (BlockPos q : p.air) if (extra < 5 && q.getY() > o.getY() && (q.getX() + q.getZ()) % 3 == 0) { v.setBlock(q, Blocks.PUMPKIN.defaultBlockState(), 2 | 16); extra++; }
			System.out.println("BPINFO ghost picture: right " + made[0] + ", wrong " + made[1] + ", turned " + made[2] + ", extra " + extra);
		});
		ctx.waitTicks(20); cam(w, cx - 5, cy + 4, cz - 7, cx, cy - .5, cz); shots("ghost-states"); cam(w, cx - 3, cy + 1, cz - 5, cx - .5, cy - .5, cz); shots("ghost-states-near");
		clean(w, o); // so the HUD and the Printer start on clean ground
	}
	private void hud(TestSingleplayerContext w) {
		BlockPos o = BlueprintMod.placement.origin; w.getServer().runCommand("gamemode survival @a"); t.tp(w, o.offset(-3, 0, -3)); t.look(); ctx.runOnClient(c -> { for (int i = 1; i < 12; i++) c.gui.hud.getChat().addClientSystemMessage(net.minecraft.network.chat.Component.literal("Chat line " + i + " so that overlaps with the chat would show")); });
		List<String> bad = new ArrayList<>(); for (Size s : sizes()) { size(s); ctx.waitTicks(4); ctx.takeScreenshot("hud-rest-" + s); } size(normal());
		t.give(w, 0); w.getServer().runCommand("clear @a minecraft:glass_pane"); t.menu(); t.press("calm"); t.press("fast"); t.check("profile_button", BlueprintMod.printer.feel.profile() == Feel.Profile.FAST, BlueprintMod.printer.feel.profile()); t.press("Start Printer"); t.waitPlaced(20); boolean on = BlueprintMod.printer.on();
		for (Size s : sizes()) { size(s); ctx.waitTicks(2); ctx.takeScreenshot("hud-printing-" + s); } t.check("hud_pictures_while_printing_" + wide, on && BlueprintMod.printer.on(), BlueprintMod.printer.status + " placed " + BlueprintMod.printer.placed);
		size(normal()); ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(3); t.check("stopped_again_" + wide, !BlueprintMod.printer.on(), BlueprintMod.printer.status);
	}

	// ---- speed ----
	private static final long[] STAMP = new long[1 << 20]; private static volatile int stamps;
	/** Called from the frame hook of the test. */
	static void frame() { int n = stamps; if (n < STAMP.length) { STAMP[n] = System.nanoTime(); stamps = n + 1; } }
	private static JsonObject sum(int from) {
		int to = stamps; JsonObject o = new JsonObject(); if (to - from < 3) return o; long[] d = new long[to - from - 1]; for (int i = 0; i < d.length; i++) d[i] = STAMP[from + i + 1] - STAMP[from + i]; Arrays.sort(d); double sec = (STAMP[to - 1] - STAMP[from]) / 1e9;
		o.addProperty("seconds", Math.round(sec * 10) / 10.0); o.addProperty("frames", d.length); o.addProperty("fps", Math.round(d.length / sec * 10) / 10.0); o.addProperty("medianMs", d[d.length / 2] / 1e6); o.addProperty("p99Ms", d[(int) (d.length * .99)] / 1e6); o.addProperty("longestMs", d[d.length - 1] / 1e6); return o;
	}
	private JsonObject measure(String name, int ticks) { int from = stamps; ctx.waitTicks(ticks); JsonObject o = sum(from); o.addProperty("ghostFaces", BlueprintMod.ghost.quads()); o.addProperty("at", java.time.Instant.now().toString()); result.add(name, o); System.out.println("BPFPS " + name + " " + o); return o; }
	/** Waits until the ghost has not changed for three seconds; returns when it changed last. */
	private long settled(int maxTicks) { int q = -1, r = -1; long last = System.nanoTime(); for (int i = 0; i < maxTicks; i++) { int a = ctx.computeOnClient(c -> BlueprintMod.ghost.quads()), b = BlueprintMod.ghost.rebuilds; if (a != q || b != r) { q = a; r = b; last = System.nanoTime(); } else if (a > 0 && System.nanoTime() - last > 3_000_000_000L) break; ctx.waitTick(); } return last; }

	void speed(String file) {
		Size s = window();
		try (TestSingleplayerContext w = t.world()) {
			for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) w.getServer().runCommand(c);
			ctx.runOnClient(c -> { c.options.renderDistance().set(12); c.options.framerateLimit().set(260); c.options.enableVsync().set(false); }); ctx.waitTicks(100); w.getConnection().waitForChunksRender();
			result.addProperty("window", s.toString()); measure("noBlueprint", 100);
			t.menu(); t.pick(file); int from = stamps; long t0 = System.nanoTime(); t.press("Import"); t.closeMenu(); long shown = settled(6000); result.addProperty("secondsUntilGhostComplete", Math.round((shown - t0) / 1e7) / 100.0); JsonObject b = sum(from); result.add("whileBuildingGhost", b); System.out.println("BPFPS complete after " + (shown - t0) / 1e9 + " s, " + b);
			Placement p = BlueprintMod.placement; t.check("imported", p != null && p.visible.size() > 1000, p == null ? "" : p.visible.size()); BlockPos o = p.origin; int[] hi = {0, 0, 0}; for (BlockPos q : p.visible.keySet()) { hi[0] = Math.max(hi[0], q.getX() - o.getX()); hi[1] = Math.max(hi[1], q.getY() - o.getY()); hi[2] = Math.max(hi[2], q.getZ() - o.getZ()); }
			w.getServer().runCommand("gamemode spectator @a"); double cx = o.getX() + hi[0] / 2.0, cz = o.getZ() + hi[2] / 2.0;
			// "near": just outside the long side, the middle of the farm in front. "whole": far enough to have every block in view.
			cam(w, o.getX() - 6, o.getY() + hi[1] + 6, cz, cx, o.getY() + 12, cz); settled(1200); ctx.takeScreenshot("farm-near"); for (int i = 1; i <= 3; i++) measure("near" + i, 240);
			cam(w, o.getX() - 45, o.getY() + hi[1] + 45, cz, cx, o.getY(), cz); settled(1200); ctx.takeScreenshot("farm-whole"); for (int i = 1; i <= 3; i++) measure("whole" + i, 240);
			// The real Printer at work inside the whole ghost.
			w.getServer().runCommand("gamemode survival @a"); t.tp(w, o.offset(-4, 0, -4)); settled(1200); Map<net.minecraft.world.item.Item, Integer> m = ctx.computeOnClient(c -> { Map<net.minecraft.world.item.Item, Integer> r = new LinkedHashMap<>(); p.visible.entrySet().stream().filter(e -> e.getKey().getY() == o.getY()).forEach(e -> r.merge(e.getValue().getBlock().asItem(), 1, Integer::sum)); return r; });
			m.forEach((i, n) -> w.getServer().runCommand("give @a " + BuiltInRegistries.ITEM.getKey(i) + " " + Math.min(n, 512))); w.getServer().runCommand("give @a minecraft:dirt 40"); ctx.waitTicks(5);
			t.menu(); if (!BlueprintMod.permission.allowed()) t.press("I've confirmed"); t.press("fast"); t.check("profile_button", BlueprintMod.printer.feel.profile() == Feel.Profile.FAST, BlueprintMod.printer.feel.profile()); t.press("Start Printer"); ctx.waitTicks(60); measure("printing", 1200); ctx.takeScreenshot("farm-printing"); t.check("printer_placed", BlueprintMod.printer.placed > 10, BlueprintMod.printer.placed + " " + BlueprintMod.printer.status + " " + BlueprintMod.printer.doing);
			if (BlueprintMod.printer.on()) ctx.getInput().pressKey(BlueprintMod.stopKey); ctx.waitTicks(3);
		}
	}
}
