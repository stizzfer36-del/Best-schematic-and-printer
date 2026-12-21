package blueprint.mod.voice;

import java.io.*;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.security.spec.ECGenParameterSpec;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.net.ssl.*;

/** A certificate this PC makes for itself, once: phones give a page the microphone only over https. The key stays in the folder it is made in and is good for nothing but this page. */
final class Cert {
	private Cert() {}
	private static final char[] PASS = "blueprint".toCharArray(); // the file is protected by the user's own account; the format wants a word

	static SSLContext context(Path file, List<String> names, List<InetAddress> addresses) throws GeneralSecurityException, IOException {
		KeyStore ks = KeyStore.getInstance("PKCS12"); boolean good = false;
		if (Files.exists(file)) try (InputStream in = Files.newInputStream(file)) {
			ks.load(in, PASS); var c = (X509Certificate) ks.getCertificate("talk"); c.checkValidity(Date.from(Instant.now().plus(Duration.ofDays(14)))); good = true;
		} catch (IOException | GeneralSecurityException | RuntimeException e) { good = false; }
		if (!good) {
			ks.load(null, null);
			var g = KeyPairGenerator.getInstance("EC"); g.initialize(new ECGenParameterSpec("secp256r1")); KeyPair k = g.generateKeyPair();
			byte[] der = make(k, names, addresses);
			ks.setKeyEntry("talk", k.getPrivate(), PASS, new java.security.cert.Certificate[]{CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der))});
			Files.createDirectories(file.getParent()); try (OutputStream out = Files.newOutputStream(file)) { ks.store(out, PASS); }
		}
		var kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); kmf.init(ks, PASS);
		SSLContext c = SSLContext.getInstance("TLS"); c.init(kmf.getKeyManagers(), null, null); return c;
	}

	// ---- X.509 v3 in DER ----
	private static byte[] make(KeyPair k, List<String> names, List<InetAddress> addresses) throws GeneralSecurityException {
		byte[] alg = seq(oid(1, 2, 840, 10045, 4, 3, 2)), name = seq(tlv(0x31, seq(oid(2, 5, 4, 3), tlv(0x0C, names.getFirst().getBytes(StandardCharsets.UTF_8)))));
		List<byte[]> san = new ArrayList<>(); for (String n : names) san.add(tlv(0x82, n.getBytes(StandardCharsets.US_ASCII))); for (InetAddress a : addresses) san.add(tlv(0x87, a.getAddress()));
		byte[] extensions = tlv(0xA3, seq(
			ext(oid(2, 5, 29, 17), false, seq(san.toArray(byte[][]::new))),
			ext(oid(2, 5, 29, 19), true, seq()),
			ext(oid(2, 5, 29, 37), false, seq(oid(1, 3, 6, 1, 5, 5, 7, 3, 1)))));
		Instant now = Instant.now(); // phones refuse certificates that are good for more than 825 days
		byte[] body = seq(tlv(0xA0, tlv(2, new byte[]{2})), tlv(2, new BigInteger(120, new SecureRandom()).add(BigInteger.ONE).toByteArray()), alg, name,
			seq(time(now.minus(Duration.ofDays(1))), time(now.plus(Duration.ofDays(800)))), name, k.getPublic().getEncoded(), extensions);
		Signature s = Signature.getInstance("SHA256withECDSA"); s.initSign(k.getPrivate()); s.update(body);
		return seq(body, alg, bits(s.sign()));
	}
	private static byte[] ext(byte[] id, boolean critical, byte[] value) { return critical ? seq(id, tlv(1, new byte[]{(byte) 0xFF}), tlv(4, value)) : seq(id, tlv(4, value)); }
	private static byte[] time(Instant t) { return tlv(0x17, DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC).format(t).getBytes(StandardCharsets.US_ASCII)); }
	private static byte[] bits(byte[] b) { byte[] r = new byte[b.length + 1]; System.arraycopy(b, 0, r, 1, b.length); return tlv(3, r); }
	private static byte[] seq(byte[]... parts) { var o = new ByteArrayOutputStream(); for (byte[] p : parts) o.writeBytes(p); return tlv(0x30, o.toByteArray()); }
	private static byte[] tlv(int tag, byte[] v) {
		var o = new ByteArrayOutputStream(); o.write(tag);
		if (v.length < 128) o.write(v.length); else if (v.length < 256) { o.write(0x81); o.write(v.length); } else { o.write(0x82); o.write(v.length >> 8); o.write(v.length); }
		o.writeBytes(v); return o.toByteArray();
	}
	private static byte[] oid(int... n) {
		var o = new ByteArrayOutputStream(); o.write(40 * n[0] + n[1]);
		for (int i = 2; i < n.length; i++) { int v = n[i]; for (int s = 28; s > 0; s -= 7) if (v >> s != 0) o.write(0x80 | v >> s & 0x7F); o.write(v & 0x7F); }
		return tlv(6, o.toByteArray());
	}
}
