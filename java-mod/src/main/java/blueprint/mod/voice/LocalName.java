package blueprint.mod.voice;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Answers "who is mod.local?" on the home network (multicast DNS, RFC 6762), so that the phone needs no number. Only this one name, only IPv4, only on private networks. */
final class LocalName implements Closeable {
	private static final int PORT = 5353;
	private final String name; private final InetAddress group; private final MulticastSocket socket; private volatile boolean open = true;

	LocalName(String name) throws IOException {
		this.name = name.toLowerCase(Locale.ROOT); group = InetAddress.getByName("224.0.0.251"); socket = new MulticastSocket(null); socket.setReuseAddress(true); socket.bind(new InetSocketAddress(PORT)); socket.setTimeToLive(255); socket.setSoTimeout(20_000);
		for (NetworkInterface n : cards().keySet()) try { socket.joinGroup(new InetSocketAddress(group, PORT), n); } catch (IOException e) { /* this card has no multicast */ }
		Thread.ofPlatform().daemon().name("blueprint-voice-name").start(this::run);
	}
	/** Cards with an address of a private network. */
	static Map<NetworkInterface, Inet4Address> cards() {
		Map<NetworkInterface, Inet4Address> m = new LinkedHashMap<>();
		try { for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) if (n.isUp() && !n.isLoopback() && !n.isPointToPoint()) for (InetAddress a : Collections.list(n.getInetAddresses())) if (a instanceof Inet4Address v && a.isSiteLocalAddress()) m.putIfAbsent(n, v); }
		catch (SocketException e) { /* none */ }
		return m;
	}
	private void run() {
		byte[] buf = new byte[9000]; long told = 0;
		while (open) try {
			if (System.nanoTime() - told > 60_000_000_000L || told == 0) { told = System.nanoTime(); tell(); }
			DatagramPacket p = new DatagramPacket(buf, buf.length); socket.receive(p);
			if (asks(buf, p.getLength())) tell();
		} catch (SocketTimeoutException e) { /* time to say it again */ } catch (IOException | RuntimeException e) { if (open) try { Thread.sleep(1000); } catch (InterruptedException x) { return; } }
	}
	/** Does this packet ask for the address of the name? */
	boolean asks(byte[] b, int len) {
		if (len < 12 || (b[2] & 0x80) != 0) return false; int n = (b[4] & 255) << 8 | b[5] & 255, at = 12;
		for (int i = 0; i < n && i < 32; i++) {
			StringBuilder s = new StringBuilder(); int k = at, end = -1;
			for (int hops = 0; hops < 64 && k < len; hops++) {
				int l = b[k] & 255; if (l == 0) { if (end < 0) end = k + 1; break; }
				if ((l & 0xC0) == 0xC0) { if (k + 1 >= len) return false; if (end < 0) end = k + 2; k = (l & 63) << 8 | b[k + 1] & 255; continue; }
				if (k + 1 + l > len) return false; if (!s.isEmpty()) s.append('.'); s.append(new String(b, k + 1, l, StandardCharsets.UTF_8)); k += l + 1;
			}
			if (end < 0 || end + 4 > len) return false; int type = (b[end] & 255) << 8 | b[end + 1] & 255; if ((type == 1 || type == 255) && s.toString().equalsIgnoreCase(name)) return true; at = end + 4;
		}
		return false;
	}
	/** The answer: this name is here, for two minutes. On every card with the address it has there. */
	private void tell() {
		for (var e : cards().entrySet()) try {
			byte[] m = answer(e.getValue()); socket.setNetworkInterface(e.getKey()); socket.send(new DatagramPacket(m, m.length, group, PORT));
		} catch (IOException x) { /* the next card */ }
	}
	byte[] answer(Inet4Address a) throws IOException {
		var o = new ByteArrayOutputStream(); var d = new DataOutputStream(o); d.writeShort(0); d.writeShort(0x8400); d.writeShort(0); d.writeShort(1); d.writeShort(0); d.writeShort(0);
		for (String l : name.split("\\.")) { byte[] x = l.getBytes(StandardCharsets.UTF_8); d.writeByte(x.length); d.write(x); } d.writeByte(0);
		d.writeShort(1); d.writeShort(0x8001); d.writeInt(120); d.writeShort(4); d.write(a.getAddress()); return o.toByteArray();
	}
	@Override public void close() { open = false; socket.close(); }
}
