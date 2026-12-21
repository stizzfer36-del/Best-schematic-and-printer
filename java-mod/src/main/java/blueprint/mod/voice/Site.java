package blueprint.mod.voice;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/**
 * The page on the phone. It waits with an open question ("is it on?"), sends sound while the key is held, and says when all of it is there.
 * Only for addresses of the home network. It takes sound from the one phone that opened the page last and gives nothing out: no pictures, no files, no chat.
 */
public final class Site implements Closeable {
	public static final int RATE = 16000;
	private static final int CHUNK = 1 << 20, MOST = RATE * 2 * 60 * 30; // half an hour
	private final HttpsServer server; private final ExecutorService pool; private final LocalName name; private final byte[] page; private final Path folder;
	/** (the folder of the recording, milliseconds of sound). */ private final BiConsumer<Path, Long> done;
	private final Object lock = new Object();
	private int seq; private boolean on, ended = true; private String phone = "", id = ""; private Path into; private OutputStream out; private int next; private long bytes, heard, releasedAt; private volatile long startedAt; private int lead;

	public Site(Path folder, int port, byte[] page, BiConsumer<Path, Long> done) throws Exception {
		this.folder = folder; this.page = page; this.done = done; List<String> names = List.of("mod.local"); List<InetAddress> at = new ArrayList<>(LocalName.cards().values()); at.add(InetAddress.getByName("127.0.0.1"));
		var ssl = Cert.context(folder.resolve("page-key.p12"), names, at);
		server = HttpsServer.create(new InetSocketAddress(port), 0); server.setHttpsConfigurator(new HttpsConfigurator(ssl));
		pool = Executors.newCachedThreadPool(r -> Thread.ofPlatform().daemon().name("blueprint-voice").unstarted(r)); server.setExecutor(pool); server.createContext("/", this::serve); server.start();
		LocalName n = null; try { n = new LocalName("mod.local"); } catch (IOException e) { /* the address with the number still works */ } name = n;
		StringBuilder s = new StringBuilder(n == null ? "" : "https://mod.local\n"); for (InetAddress a : at) if (!a.isLoopbackAddress()) s.append("https://").append(a.getHostAddress()).append(port == 443 ? "" : ":" + port).append('\n'); Files.writeString(folder.resolve("address.txt"), s);
		pool.execute(this::watch);
	}
	public int port() { return server.getAddress().getPort(); }
	/** A phone has the page open and its microphone on. */
	public boolean listening() { synchronized (lock) { return !phone.isEmpty() && System.nanoTime() - heard < 25_000_000_000L; } }
	/** When the phone was told, and how much sound from before that it sends along: together, when the recording begins. */
	public long soundFrom() { return startedAt - lead; }

	/** The key went down. into: the folder for this recording. */
	public void press(String id, Path into) throws IOException {
		synchronized (lock) { if (!ended) finish(); this.id = id; this.into = into; Files.createDirectories(into); out = new BufferedOutputStream(Files.newOutputStream(into.resolve("voice.wav"))); out.write(new byte[44]); bytes = 0; next = 0; lead = 0; ended = false; on = true; startedAt = System.currentTimeMillis(); seq++; lock.notifyAll(); }
	}
	/** The key came up: the phone sends the rest and says so. */
	public void release() { synchronized (lock) { if (!on) return; on = false; releasedAt = System.nanoTime(); seq++; lock.notifyAll(); } }

	private void watch() { try { while (true) { Thread.sleep(500); synchronized (lock) { if (!ended && !on && System.nanoTime() - releasedAt > 8_000_000_000L) finish(); } } } catch (InterruptedException e) { /* closed */ } }
	/** Under the lock. */
	private void finish() {
		if (ended) return; ended = true; on = false; Path at = into; long ms = bytes * 1000 / (RATE * 2);
		try { out.close(); try (var f = new RandomAccessFile(at.resolve("voice.wav").toFile(), "rw")) { f.write(head((int) bytes)); } } catch (IOException e) { ms = 0; }
		long l = ms; pool.execute(() -> done.accept(at, l));
	}
	static byte[] head(int n) { return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".getBytes()).putInt(36 + n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(n).array(); }

	private void serve(HttpExchange x) throws IOException {
		try (x) {
			InetAddress a = x.getRemoteAddress().getAddress(); if (!(a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress())) { x.sendResponseHeaders(403, -1); return; }
			String path = x.getRequestURI().getPath(); Map<String, String> q = query(x.getRequestURI().getRawQuery());
			if (path.equals("/") && x.getRequestMethod().equals("GET")) { x.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8"); send(x, 200, page); return; }
			if (!x.getRequestMethod().equals("POST") || x.getRequestHeaders().getFirst("X-Talk") == null) { x.sendResponseHeaders(404, -1); return; } // a page of somebody else cannot send this header
			String who = q.getOrDefault("phone", "");
			switch (path) {
				case "/ready" -> { synchronized (lock) { phone = who; heard = System.nanoTime(); lock.notifyAll(); } text(x, "{\"seq\":-1}"); }
				case "/wait" -> {
					int seen = number(q, "seen"); String s;
					synchronized (lock) {
						if (!who.equals(phone)) { text(x, "{\"other\":true}"); return; } heard = System.nanoTime(); long until = heard + 15_000_000_000L;
						while (seq == seen && who.equals(phone)) { long ms = (until - System.nanoTime()) / 1_000_000; if (ms <= 0) break; lock.wait(ms); }
						if (who.equals(phone)) heard = System.nanoTime(); s = "{\"seq\":" + seq + ",\"on\":" + on + ",\"id\":\"" + id + "\"}";
					}
					text(x, s);
				}
				case "/sound" -> {
					byte[] b = x.getRequestBody().readNBytes(CHUNK + 1); boolean ok;
					synchronized (lock) {
						int n = number(q, "n"); ok = who.equals(phone) && !ended && q.getOrDefault("id", "").equals(id) && n <= next && b.length <= CHUNK;
						if (ok && n == next && bytes + b.length <= MOST) { if (n == 0) lead = Math.clamp(number(q, "lead"), 0, 5000); out.write(b, 0, b.length & ~1); bytes += b.length & ~1; next++; } // one that comes twice counts once
						heard = System.nanoTime(); if (!on) releasedAt = heard;
					}
					text(x, "{\"ok\":" + ok + "}");
				}
				case "/end" -> { synchronized (lock) { if (who.equals(phone) && q.getOrDefault("id", "").equals(id)) finish(); } text(x, "{\"ok\":true}"); }
				default -> x.sendResponseHeaders(404, -1);
			}
		} catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}
	private static int number(Map<String, String> q, String k) { try { return Integer.parseInt(q.getOrDefault(k, "-1")); } catch (NumberFormatException e) { return -1; } }
	private static Map<String, String> query(String s) { Map<String, String> m = new HashMap<>(); if (s != null) for (String p : s.split("&")) { int i = p.indexOf('='); if (i > 0) m.put(p.substring(0, i), URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8)); } return m; }
	private static void text(HttpExchange x, String s) throws IOException { x.getResponseHeaders().set("Content-Type", "application/json"); send(x, 200, s.getBytes(StandardCharsets.UTF_8)); }
	private static void send(HttpExchange x, int code, byte[] b) throws IOException { x.getResponseHeaders().set("Cache-Control", "no-store"); x.sendResponseHeaders(code, b.length); x.getResponseBody().write(b); }
	@Override public void close() { server.stop(0); if (name != null) name.close(); pool.shutdownNow(); }
}
