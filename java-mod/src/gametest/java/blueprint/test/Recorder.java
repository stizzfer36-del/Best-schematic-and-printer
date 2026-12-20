package blueprint.test;

import blueprint.mod.Speed;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;

/** Watches from outside: what the character did each tick, how the camera moved each frame, and an uncut film. Presses nothing. */
final class Recorder {
	static Recorder on; private static boolean hooked;
	private final List<String> ticks = new ArrayList<>(); private final List<float[]> frames = new ArrayList<>(); private final Avi film; private final int every; private int n, taken; /* pictures so far */
	private final ExecutorService pen = Executors.newSingleThreadExecutor(); private final Semaphore room = new Semaphore(40); private int dropped;
	Recorder(Path dir, int filmEvery) throws IOException {
		every = filmEvery; film = filmEvery > 0 ? new Avi(dir.resolve("film.avi"), 20 / filmEvery) : null; this.dir = dir;
		if (!hooked) { hooked = true; ClientTickEvents.END_CLIENT_TICK.register(mc -> { if (on != null) on.tick(mc); }); }
	}
	private final Path dir; private final long began = Speed.real(); private long last = -1;
	static void frame(Minecraft mc) { if (on != null && mc.player != null && Speed.real() != on.last) { on.last = Speed.real(); on.frames.add(new float[]{(Speed.real() - on.began) / 1000000f, mc.player.getYRot(), mc.player.getXRot()}); } }
	private void tick(Minecraft mc) {
		var p = mc.player; if (p == null) return; Options o = mc.options; StringBuilder k = new StringBuilder(); KeyMapping[] ks = {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyUse, o.keyAttack}; for (int i = 0; i < ks.length; i++) if (ks[i].isDown()) k.append("FBLRJCSUA".charAt(i));
		ticks.add(String.format(Locale.ROOT, "%d\t%.3f\t%.3f\t%.3f\t%.2f\t%.2f\t%d\t%d\t%s\t%d\t%d\t%d\t%s", n, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.onGround() ? 1 : 0, mc.gui.screen() == null ? 0 : 1, k, Speed.stamp(), p.getInventory().getSelectedSlot(), taken, blueprint.mod.BlueprintMod.printer.on() ? blueprint.mod.BlueprintMod.printer.track.row : "-"));
		int at = n; if (film != null && n % every == 0 && room.tryAcquire()) { taken++; net.minecraft.client.Screenshot.takeScreenshot(TARGET.apply(mc), img -> {
			if (pen.isShutdown()) { img.close(); return; } int w = img.getWidth(), h = img.getHeight(); int[] px = img.getPixels(); img.close();
			pen.execute(() -> { try { BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); b.setRGB(0, 0, w, h, px, 0, w); var g = b.createGraphics(); g.setFont(new java.awt.Font("Monospaced", java.awt.Font.BOLD, 16)); String clock = String.format(Locale.ROOT, "%02d:%05.2f  tick %d", at / 1200, at % 1200 / 20.0, at); g.setColor(java.awt.Color.BLACK); g.fillRect(0, h - 22, 240, 22); g.setColor(java.awt.Color.WHITE); g.drawString(clock, 6, h - 6); g.dispose(); film.add(b); } catch (IOException e) { dropped++; } finally { room.release(); } });
		}); } else if (film != null && n % every == 0) dropped++;
		n++;
	}
	static java.util.function.Function<Minecraft, com.mojang.blaze3d.pipeline.RenderTarget> TARGET;
	String finish() throws Exception {
		on = null; room.tryAcquire(40, 5, TimeUnit.SECONDS); pen.shutdown(); pen.awaitTermination(30, TimeUnit.SECONDS); if (film != null) film.close();
		Files.write(dir.resolve("ticks.tsv"), ticks); StringBuilder s = new StringBuilder(); for (float[] f : frames) s.append(String.format(Locale.ROOT, "%.1f\t%.2f\t%.2f\n", f[0], f[1], f[2])); Files.writeString(dir.resolve("frames.tsv"), s);
		return n + " ticks, " + frames.size() + " frames, film frames dropped " + dropped;
	}

	/** Motion-JPEG in a plain AVI: plays in ordinary video players. */
	private static final class Avi {
		private final RandomAccessFile f; private final int fps; private final List<int[]> index = new ArrayList<>(); private int w, h; private long movi; private final ImageWriter jpg = ImageIO.getImageWritersByFormatName("jpeg").next(); private final ImageWriteParam q = jpg.getDefaultWriteParam();
		Avi(Path p, int fps) throws IOException { Files.deleteIfExists(p); f = new RandomAccessFile(p.toFile(), "rw"); this.fps = fps; q.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); q.setCompressionQuality(.55f); f.write(new byte[224]); movi = 220; }
		void add(BufferedImage b) throws IOException {
			w = b.getWidth(); h = b.getHeight(); ByteArrayOutputStream o = new ByteArrayOutputStream(); try (var s = ImageIO.createImageOutputStream(o)) { jpg.setOutput(s); jpg.write(null, new IIOImage(b, null, null), q); }
			byte[] d = o.toByteArray(); index.add(new int[]{(int) (f.getFilePointer() - movi), d.length}); ByteBuffer c = ByteBuffer.allocate(8 + d.length + (d.length & 1)).order(ByteOrder.LITTLE_ENDIAN); c.put("00dc".getBytes(StandardCharsets.US_ASCII)).putInt(d.length).put(d); f.write(c.array());
		}
		void close() throws IOException {
			long end = f.getFilePointer(); ByteBuffer x = ByteBuffer.allocate(8 + 16 * index.size()).order(ByteOrder.LITTLE_ENDIAN); x.put("idx1".getBytes()).putInt(16 * index.size()); for (int[] i : index) x.put("00dc".getBytes()).putInt(16).putInt(i[0]).putInt(i[1]); f.write(x.array()); long size = f.getFilePointer();
			ByteBuffer b = ByteBuffer.allocate(224).order(ByteOrder.LITTLE_ENDIAN); int n = index.size();
			b.put("RIFF".getBytes()).putInt((int) (size - 8)).put("AVI ".getBytes()).put("LIST".getBytes()).putInt(192).put("hdrl".getBytes()).put("avih".getBytes()).putInt(56).putInt(1000000 / fps).putInt(0).putInt(0).putInt(0x10).putInt(n).putInt(0).putInt(1).putInt(0).putInt(w).putInt(h).putInt(0).putInt(0).putInt(0).putInt(0);
			b.put("LIST".getBytes()).putInt(116).put("strl".getBytes()).put("strh".getBytes()).putInt(56).put("vids".getBytes()).put("MJPG".getBytes()).putInt(0).putInt(0).putInt(0).putInt(1).putInt(fps).putInt(0).putInt(n).putInt(0).putInt(-1).putInt(0).putInt(0).putShort((short) w).putShort((short) h);
			b.put("strf".getBytes()).putInt(40).putInt(40).putInt(w).putInt(h).putShort((short) 1).putShort((short) 24).put("MJPG".getBytes()).putInt(w * h * 3).putInt(0).putInt(0).putInt(0).putInt(0);
			b.put("LIST".getBytes()).putInt((int) (end - 220)).put("movi".getBytes()); f.seek(0); f.write(b.array(), 0, b.position()); if (b.position() != 224) throw new IOException("header " + b.position()); f.close();
		}
	}
}
