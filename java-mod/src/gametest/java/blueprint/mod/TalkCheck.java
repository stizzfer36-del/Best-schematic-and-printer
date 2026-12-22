package blueprint.mod;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import static blueprint.mod.BlueprintMod.*;

/** Space while the mod works, with a stand-in for the phone that speaks the same four requests as the page. Needs -Dblueprint.talk.port. */
public record TalkCheck(ClientGameTestContext ctx, TestSingleplayerContext w, WoodCheck.Check check) {
	private static HttpClient client() throws Exception {
		var t = new javax.net.ssl.X509ExtendedTrustManager() {
			public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {} public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {} public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
			public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a, java.net.Socket s) {} public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a, java.net.Socket s) {}
			public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a, javax.net.ssl.SSLEngine e) {} public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a, javax.net.ssl.SSLEngine e) {}
		};
		var s = javax.net.ssl.SSLContext.getInstance("TLS"); s.init(null, new javax.net.ssl.TrustManager[]{t}, null); return HttpClient.newBuilder().sslContext(s).build();
	}
	private static String post(HttpClient c, String q, byte[] b) throws Exception { return c.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + System.getProperty("blueprint.talk.port") + q)).header("X-Talk", "1").POST(HttpRequest.BodyPublishers.ofByteArray(b)).build(), HttpResponse.BodyHandlers.ofString()).body(); }
	private void phone(AtomicBoolean on) {
		Thread.ofPlatform().daemon().start(() -> { try {
			var c = client(); post(c, "/ready?phone=p", new byte[0]); int seen = -1;
			while (on.get()) {
				String s = post(c, "/wait?phone=p&seen=" + seen, new byte[0]); seen = Integer.parseInt(s.replaceAll(".*\"seq\":(-?\\d+).*", "$1")); if (!s.contains("\"on\":true")) continue;
				String id = s.replaceAll(".*\"id\":\"([^\"]*)\".*", "$1"); byte[] b = new byte[8000]; for (int i = 0; i < b.length; i += 2) b[i + 1] = (byte) (i / 40 % 2 == 0 ? 40 : -40);
				for (int n = 0; n < 6; n++) { post(c, "/sound?phone=p&lead=1000&id=" + id + "&n=" + n, b); Thread.sleep(150); }
				while (post(c, "/wait?phone=p&seen=" + seen, new byte[0]).contains("\"on\":true")) { }
				post(c, "/end?phone=p&id=" + id, new byte[0]);
			}
		} catch (Exception e) { e.printStackTrace(); } });
	}
	public void run() {
		AtomicBoolean on = new AtomicBoolean(true), space = new AtomicBoolean(); Path at = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("voice"); var was = Talk.key; Talk.key = space::get;
		try {
			for (String c : List.of("gamerule spawn_mobs false", "time set 1000", "clear @a", "fill -10 -60 -10 10 -55 10 air", "tp @a 0.5 -60 0.5 0 0", "fill -2 -60 8 2 -58 8 dirt", "fill -4 -60 -9 4 -60 -9 dirt")) w.getServer().runCommand(c);
			for (int i = 0; i < 30; i++) ctx.waitTick(); phone(on); boolean ear = false; for (int i = 0; i < 100 && !ear; i++) { ctx.waitTick(); try { Thread.sleep(30); } catch (InterruptedException e) { return; } ear = ctx.computeOnClient(c -> Talk.listening()); }
			check.is("talk_phone_seen", ear, "the page answers");
			space.set(true); for (int i = 0; i < 5; i++) ctx.waitTick(); check.is("talk_only_while_it_works", ctx.computeOnClient(c -> !"Listening to you".equals(Talk.line())), "Space is Space when the mod does nothing"); space.set(false); ctx.waitTick();
			ctx.runOnClient(c -> printer.errand(null, j -> { j.home = j.feet(); for (int i = 0; i < 400; i++) { j.moves().go(new net.minecraft.core.BlockPos(0, -60, i % 2 == 0 ? -6 : 5)); if (j.openBag("a look")) { for (int k = 0; k < 6; k++) j.tick(); j.closeBag(); } j.tick(); } return "walked"; }));
			for (int i = 0; i < 80; i++) { ctx.waitTick(); try { Thread.sleep(10); } catch (InterruptedException e) { return; } }
			space.set(true); double y = ctx.computeOnClient(c -> c.player.getY()), top = y; boolean said = false; int knocks = ctx.computeOnClient(c -> printer.track.knocks); double[] way = new double[3]; int opened = 0; long until = System.nanoTime() + 2_500_000_000L;
			while (System.nanoTime() < until) { if (ctx.computeOnClient(c -> c.gui.screen() != null)) { ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_SPACE); opened++; } else ctx.waitTick(); try { Thread.sleep(20); } catch (InterruptedException e) { return; } top = Math.max(top, ctx.computeOnClient(c -> { c.options.keyJump.setDown(true); if (way[2]++ > 0) way[0] += Math.abs(c.player.getZ() - way[1]); way[1] = c.player.getZ(); return c.player.getY(); })); said |= ctx.computeOnClient(c -> "Listening to you".equals(Talk.line())); }
			space.set(false); Path got = null; for (int i = 0; i < 300 && got == null; i++) { ctx.waitTick(); try { Thread.sleep(30); } catch (InterruptedException e) { return; } try (var l = Files.list(at)) { got = l.map(p -> p.resolve("moment.json")).filter(Files::exists).findFirst().orElse(null); } catch (java.io.IOException e) { /* not yet */ } }
			check.is("talk_goes_on_working", said && ctx.computeOnClient(c -> printer.on()), "listening " + said + ", " + ctx.computeOnClient(c -> printer.status));
			int more = ctx.computeOnClient(c -> printer.track.knocks) - knocks; check.is("talk_does_not_hinder", more == 0 && way[0] / way[2] > .1, "thrown off course " + more + " times, " + way[0] + " blocks in " + way[2] + " ticks");
			check.is("talk_with_the_bag_open", opened > 0 && ctx.computeOnClient(c -> printer.on()), "Space came " + opened + " times while the bag was open, " + ctx.computeOnClient(c -> printer.status)); check.is("talk_no_jump", top - y < .2, "up " + (top - y)); check.is("talk_arrived", got != null, at);
			if (got == null) return; Path d = got.getParent(); long shots; try (var l = Files.list(d.resolve("shots"))) { shots = l.count(); } var o = com.google.gson.JsonParser.parseString(Files.readString(got)).getAsJsonObject(); long before = Files.readAllLines(d.resolve("ticks.jsonl")).stream().filter(s -> com.google.gson.JsonParser.parseString(s).getAsJsonObject().get("t").getAsLong() < o.get("pressedAt").getAsLong()).count();
			check.is("talk_sound", Files.size(d.resolve("voice.wav")) == 44 + 6 * 8000, Files.size(d.resolve("voice.wav")) + " bytes, " + o.get("soundMs") + " ms"); check.is("talk_pictures", shots >= 4, shots + " pictures"); check.is("talk_before", before >= 40, before + " ticks from before the key"); check.is("talk_state", o.has("atPress") && o.has("atRelease") && Files.exists(d.resolve("decisions.jsonl")), o.toString());
		} catch (java.io.IOException e) { check.is("talk_exception", false, e); }
		finally { on.set(false); Talk.key = was; ctx.runOnClient(c -> printer.stop("talk done")); }
	}
}
