package blueprint.mod;

import static blueprint.mod.BlueprintMod.*;

import blueprint.mod.voice.Site;
import com.google.gson.*;
import com.mojang.blaze3d.platform.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Hold Space while the mod works, and say on the phone what is good and bad about it. Kept for each time: the voice, pictures from 10 seconds before until the end,
 * what the keys and the mod did in the 30 seconds before and all the while, the bag, and the last decisions. The mod goes on working meanwhile and does not jump.
 * All of it stays on this PC (config/blueprintmod/voice). Without a phone on the page Space is Space. A file "off" in that folder switches it off.
 */
final class Talk {
	private Talk() {}
	private static final int BEFORE = 600, SHOTS = 20;
	private static Path folder; private static volatile Site site; /** The key; replaced in checks. */ static BooleanSupplier key = () -> InputConstants.isKeyDown(InputConstants.KEY_SPACE);
	private static final ExecutorService disk = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "blueprint-voice-files"); t.setDaemon(true); return t; });
	private record Shot(long at, byte[] jpg) {}
	private static final ArrayDeque<String> trail = new ArrayDeque<>(); private static final ArrayDeque<Shot> shots = new ArrayDeque<>(); // shots: only under its own lock
	private static volatile Moment now; private static boolean was; private static long ticks; private static int pending;
	/** One recording. */
	private static final class Moment { final Path at; final JsonObject o = new JsonObject(); final List<String> trail = new ArrayList<>(); long until; Moment(Path p) { at = p; } }

	static void register() {
		String port = System.getProperty("blueprint.talk.port"); if (port == null && FabricLoader.getInstance().isDevelopmentEnvironment()) return;
		folder = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("voice"); if (Files.exists(folder.resolve("off"))) return;
		Thread.ofPlatform().daemon().name("blueprint-voice-start").start(() -> {
			try (InputStream in = Talk.class.getResourceAsStream("/assets/blueprintmod/voice/talk.html")) {
				Files.createDirectories(folder); byte[] page = in.readAllBytes(); int first = port == null ? 443 : Integer.parseInt(port); Site s;
				try { s = new Site(folder, first, page, Talk::done); } catch (java.net.BindException e) { s = new Site(folder, 8443, page, Talk::done); }
				site = s; LOG.info("Talk page: https://mod.local{}", s.port() == 443 ? "" : ":" + s.port());
			} catch (Exception e) { LOG.warn("Talk page", e); }
		});
	}
	static boolean listening() { Site s = site; return s != null && s.listening(); }
	/** For the panel; null: nothing to say. */
	static String line() { return now != null && now.until == 0 ? "Listening to you" : listening() ? "Hold Space to talk" : null; }

	static void tick(Minecraft mc) {
		Site s = site; if (s == null) return; ticks++; boolean down = mc.isWindowActive() && key.getAsBoolean(), press = down && !was; was = down; Moment m = now;
		boolean ear = m != null && m.until == 0;
		if (!ear && (!busy() || !s.listening() || mc.player == null)) { trail.clear(); synchronized (shots) { shots.clear(); } return; }
		String line = line(mc); trail.addLast(line); while (trail.size() > BEFORE) trail.removeFirst(); if (ear) m.trail.add(line);
		if (press && !ear) { if (mc.gui.screen() == null) begin(mc, s); else was = false; } // the backpack is open: it begins as soon as that is shut
		else if (ear && !down) { m.until = System.currentTimeMillis(); s.release(); keep(m, mc); }
		if (now != null && now.until == 0) quiet(mc);
		if (ticks % (now != null && now.until == 0 ? 5 : 10) == 0) shoot(mc, false);
	}
	/** At the start of a tick, before the feet move: the press that begins a talk is no jump either. Before the Printer plans its step too, or it counts on a jump that never comes and stops as "knocked off course". */
	static void hush(Minecraft mc) { if (site != null && mc.player != null && (now != null && now.until == 0 || mc.gui.screen() == null && busy() && listening()) && mc.isWindowActive() && key.getAsBoolean()) quiet(mc); }
	/** Is this key press the talk's? With the Printer's own chest or backpack open it is no wish to stop. */
	static boolean uses(net.minecraft.client.input.KeyEvent k) { return k.key() == InputConstants.KEY_SPACE && (now != null && now.until == 0 || busy() && listening()); }
	/** Space belongs to the talk now: no jump, unless the mod itself jumps. */
	private static void quiet(Minecraft mc) { if (!printer.holds(mc.options.keyJump)) { mc.options.keyJump.setDown(false); while (mc.options.keyJump.consumeClick()) { } } }

	private static void begin(Minecraft mc, Site s) {
		String id = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")); Path at = folder.resolve(id); Moment m = new Moment(at);
		try { s.press(id, at); } catch (IOException e) { LOG.warn("Talk", e); say(mc, "Could not record: " + e.getMessage()); return; }
		m.trail.addAll(trail); var o = m.o; o.addProperty("pressedAt", System.currentTimeMillis()); o.addProperty("mod", FabricLoader.getInstance().getModContainer("blueprintmod").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("")); o.add("atPress", state(mc)); now = m;
		List<Shot> l; synchronized (shots) { l = List.copyOf(shots); shots.clear(); } disk.execute(() -> l.forEach(x -> write(at, x))); shoot(mc, true); say(mc, "Listening. Let go of Space to send");
	}
	/** What can be asked only on the game thread, at the end of the talk. */
	private static void keep(Moment m, Minecraft mc) {
		m.o.addProperty("releasedAt", m.until); if (mc.player != null) m.o.add("atRelease", state(mc)); printer.flushNotes();
		Path log = dir.resolve("logs").resolve("decisions.jsonl"); disk.execute(() -> { try { tail(log, m.at.resolve("decisions.jsonl"), 200_000); } catch (IOException e) { LOG.warn("Talk", e); } });
	}
	/** All sound is there: the rest is written, and last of all moment.json, so that whoever waits for that file finds everything. */
	private static void done(Path at, long ms) {
		Moment m = now; if (m == null || !m.at.equals(at)) return; Site s = site;
		disk.execute(() -> {
			if (m.until == 0) m.until = System.currentTimeMillis(); // the phone went away
			m.o.addProperty("soundMs", ms); m.o.addProperty("soundStartsAt", s.soundFrom()); m.o.addProperty("about", "Times are milliseconds since 1970. shots/<time>.jpg are the pictures, ticks.jsonl what the keys and the mod did (mod: keys the mod held, you: keys on the keyboard and mouse), decisions.jsonl the last decisions of the mod.");
			try {
				Files.write(at.resolve("ticks.jsonl"), m.trail, StandardCharsets.UTF_8); Path t = at.resolve("moment.tmp"); Files.writeString(t, new GsonBuilder().setPrettyPrinting().create().toJson(m.o)); Files.move(t, at.resolve("moment.json"), StandardCopyOption.REPLACE_EXISTING);
				Minecraft mc = Minecraft.getInstance(); mc.execute(() -> say(mc, ms < 300 ? "No sound came from the phone" : "Got it: " + Math.round(ms / 1000.0) + " seconds"));
			} catch (IOException e) { LOG.warn("Talk", e); }
			if (now == m) now = null;
		});
	}
	private static void say(Minecraft mc, String s) { if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[Blueprint] " + s)); }

	// ---- what is kept ----
	private static String line(Minecraft mc) {
		var p = mc.player; if (p == null) return "{}"; var o = new JsonObject(); o.addProperty("t", System.currentTimeMillis()); o.addProperty("doing", printer.doing); if (Tasks.running) o.addProperty("task", Tasks.hud());
		o.addProperty("at", String.format(Locale.ROOT, "%.2f %.2f %.2f", p.getX(), p.getY(), p.getZ())); var v = p.getDeltaMovement(); o.addProperty("speed", String.format(Locale.ROOT, "%.2f %.2f %.2f", v.x, v.y, v.z)); o.addProperty("view", String.format(Locale.ROOT, "%.1f %.1f", p.getYRot(), p.getXRot()));
		var k = mc.options; StringBuilder mod = new StringBuilder(), you = new StringBuilder();
		for (KeyMapping x : List.of(k.keyUp, k.keyDown, k.keyLeft, k.keyRight, k.keyJump, k.keyShift, k.keySprint, k.keyAttack, k.keyUse)) { String n = x.getName().substring(4); if (printer.holds(x)) mod.append(n).append(' '); else if (x.isDown()) you.append(n).append(' '); }
		o.addProperty("mod", mod.toString().strip()); o.addProperty("you", you.toString().strip()); o.addProperty("slot", p.getInventory().getSelectedSlot()); o.addProperty("health", p.getHealth()); o.addProperty("food", p.getFoodData().getFoodLevel());
		if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult h && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) o.addProperty("aim", h.getBlockPos().toShortString() + " " + BlueprintAccounting.id(mc.level.getBlockState(h.getBlockPos()).getBlock().asItem()));
		return o.toString();
	}
	private static JsonObject state(Minecraft mc) {
		var o = JsonParser.parseString(line(mc)).getAsJsonObject(); o.addProperty("status", printer.status); o.addProperty("queue", Tasks.queue.stream().map(Tasks.Task::label).toList().toString()); o.addProperty("dimension", mc.level.dimension().identifier().toString()); o.addProperty("biome", mc.level.getBiome(mc.player.blockPosition()).getRegisteredName()); o.addProperty("timeOfDay", Math.floorMod(mc.level.getDefaultClockTime(), 24000L));
		var bag = new JsonObject(); for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) { String id = BlueprintAccounting.id(s.getItem()); bag.addProperty(id, (bag.has(id) ? bag.get(id).getAsInt() : 0) + s.getCount()); } o.add("bag", bag);
		var near = new JsonObject(); for (var e : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(24))) { String id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(); near.addProperty(id, (near.has(id) ? near.get(id).getAsInt() : 0) + 1); } o.add("near", near);
		o.addProperty("fps", mc.getFps()); if (!printer.problems.isEmpty()) o.addProperty("problems", printer.problems.toString()); return o;
	}
	private static void shoot(Minecraft mc, boolean full) {
		var t = mc.gameRenderer.mainRenderTarget(); if (t == null || pending > 3) return; long at = System.currentTimeMillis(); int by = 1; if (!full) for (int n = 2; n <= 4; n++) if (t.width % n == 0 && t.height % n == 0 && t.width / n >= 480) by = n;
		pending++; Moment m = now;
		try {
			Screenshot.takeScreenshot(t, by, image -> {
				pending--; int w = image.getWidth(), h = image.getHeight(); int[] argb; try (image) { argb = image.getPixels(); }
				disk.execute(() -> { try { Shot s = new Shot(at, jpg(argb, w, h, full ? .9f : .6f)); if (m != null) write(m.at, s); else synchronized (shots) { shots.addLast(s); while (shots.size() > SHOTS) shots.removeFirst(); } } catch (IOException e) { LOG.warn("Talk picture", e); } });
			});
		} catch (RuntimeException e) { pending--; LOG.warn("Talk picture", e); }
	}
	private static byte[] jpg(int[] argb, int w, int h, float quality) throws IOException {
		var b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); b.setRGB(0, 0, w, h, argb, 0, w); var o = new ByteArrayOutputStream(); var writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next();
		try (var out = new javax.imageio.stream.MemoryCacheImageOutputStream(o)) { writer.setOutput(out); var p = writer.getDefaultWriteParam(); p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT); p.setCompressionQuality(quality); writer.write(null, new javax.imageio.IIOImage(b, null, null), p); } finally { writer.dispose(); }
		return o.toByteArray();
	}
	private static void write(Path at, Shot s) { try { Path d = Files.createDirectories(at.resolve("shots")); Files.write(d.resolve(s.at + ".jpg"), s.jpg); } catch (IOException e) { LOG.warn("Talk picture", e); } }
	private static void tail(Path from, Path to, int most) throws IOException {
		if (!Files.exists(from)) return; try (var f = new RandomAccessFile(from.toFile(), "r")) { long skip = Math.max(0, f.length() - most); f.seek(skip); byte[] b = new byte[(int) (f.length() - skip)]; f.readFully(b); int i = 0; if (skip > 0) while (i < b.length && b[i++] != '\n') { } Files.write(to, Arrays.copyOfRange(b, i, b.length)); }
	}
}
