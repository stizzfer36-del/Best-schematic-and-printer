package blueprint.test;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.*;

/** Measures how the character really moves in this client: plain key presses, one row per game tick. No printer involved. */
final class Motion {
	private final ClientGameTestContext ctx; private final TestSingleplayerContext w; private final Path out; private final JsonObject all = new JsonObject(); private final JsonObject raw = new JsonObject();
	static int frames; private Options o;
	Motion(ClientGameTestContext ctx, TestSingleplayerContext w, Path out) { this.ctx = ctx; this.w = w; this.out = out; }
	record Row(double x, double y, double z, boolean ground, boolean sneak, boolean sprint, double speed) {}
	private void cmd(String s) { w.getServer().runCommand(s); }
	private void keys(KeyMapping... down) { Set<KeyMapping> d = Set.of(down); ctx.runOnClient(c -> { for (KeyMapping k : List.of(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyUse)) if (k.isDown() != d.contains(k)) k.setDown(d.contains(k)); }); }
	private Row row() { return ctx.computeOnClient(c -> { var p = c.player; var v = p.getDeltaMovement(); return new Row(p.getX(), p.getY(), p.getZ(), p.onGround(), p.isCrouching(), p.isSprinting(), Math.hypot(v.x, v.z)); }); }
	private void at(double x, double y, double z) { keys(); cmd("tp @a " + x + " " + y + " " + z + " 0 10"); ctx.waitTicks(8); }
	private List<Row> play(String name, int n, IntConsumer each) { List<Row> r = new ArrayList<>(List.of(row())); for (int i = 0; i < n; i++) { each.accept(i); ctx.waitTick(); r.add(row()); } keys(); JsonArray a = new JsonArray(); for (Row q : r) { JsonArray b = new JsonArray(); for (double d : new double[]{q.z, q.y, q.ground ? 1 : 0, q.sneak ? 1 : 0, q.sprint ? 1 : 0}) b.add(Math.round(d * 10000) / 10000.0); a.add(b); } raw.add(name, a); return r; }
	private void put(String k, Object v) { all.addProperty(k, String.valueOf(v)); System.out.println("BPMOTION " + k + ": " + v); }
	private static String f(double d) { return String.format(Locale.ROOT, "%.3f", d); }

	void run() throws Exception {
		o = ctx.computeOnClient(c -> c.options); double Y = -60;
		for (String s : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule fall_damage false")) cmd(s);
		int f0 = frames; long t0 = System.nanoTime(); ctx.waitTicks(60); put("frames_per_tick", f((frames - f0) / 60.0) + ", ticks per second " + f(60 / ((System.nanoTime() - t0) / 1e9)));
		var eye = ctx.computeOnClient(c -> f(c.player.getEyeHeight()) + " standing, reach " + c.player.blockInteractionRange()); put("eye_and_reach", eye);
		// steady speed, time to get there, and how far it runs on after the keys are up
		Object[][] gaits = {{"walk", new KeyMapping[]{o.keyUp}}, {"sprint", new KeyMapping[]{o.keyUp, o.keySprint}}, {"strafe", new KeyMapping[]{o.keyLeft}}, {"diagonal", new KeyMapping[]{o.keyUp, o.keyLeft}}, {"sprint_diagonal", new KeyMapping[]{o.keyUp, o.keyLeft, o.keySprint}}, {"back", new KeyMapping[]{o.keyDown}}, {"sneak", new KeyMapping[]{o.keyUp, o.keyShift}}, {"sprint_jump", new KeyMapping[]{o.keyUp, o.keySprint, o.keyJump}}, {"walk_jump", new KeyMapping[]{o.keyUp, o.keyJump}}};
		for (String floor : List.of("full", "slab")) for (Object[] g : gaits) {
			at(0.5, Y, 0.5); if (floor.equals("slab")) { cmd("fill -20 -60 -20 20 -60 30 smooth_stone_slab"); at(0.5, Y + .5, 0.5); }
			KeyMapping[] k = (KeyMapping[]) g[1]; List<Row> r = play(floor + "_" + g[0], 60, i -> { if (i < 40) keys(k); else keys(); });
			Row a = r.get(16), b = r.get(40), e = r.get(60); double v = Math.hypot(b.x - a.x, b.z - a.z) / 24, top = r.stream().mapToDouble(Row::y).max().getAsDouble() - r.get(0).y; int to = 1; while (to < 40 && Math.hypot(r.get(to + 1).x - r.get(to).x, r.get(to + 1).z - r.get(to).z) < v * .95) to++;
			put(floor + "_" + g[0], f(v * 20) + " blocks/s, 95% after " + to + " ticks, runs on " + f(Math.hypot(e.x - b.x, e.z - b.z)) + ", rise " + f(top));
		}
		cmd("fill -20 -60 -20 20 -60 30 air");
		// stopping distance by speed: release after n ticks
		StringBuilder st = new StringBuilder(); for (int n : new int[]{2, 4, 8, 20}) for (boolean sp : new boolean[]{false, true}) { at(.5, Y, .5); int q = n; List<Row> r = play("stop_" + n + sp, n + 20, i -> { if (i < q) { if (sp) keys(o.keyUp, o.keySprint); else keys(o.keyUp); } else keys(); }); double v = r.get(n).z - r.get(n - 1).z, d = r.get(n + 20).z - r.get(n).z; st.append(sp ? "sprint " : "walk ").append(n).append("t: step ").append(f(v)).append(" stops in ").append(f(d)).append("; "); } put("stopping", st);
		st = new StringBuilder(); for (boolean sp : new boolean[]{false, true}) { at(.5, Y, .5); List<Row> r = play("brake_sneak" + sp, 40, i -> { if (i < 20) { if (sp) keys(o.keyUp, o.keySprint); else keys(o.keyUp); } else keys(o.keyShift); }); st.append(f(r.get(40).z - r.get(20).z)).append(' '); at(.5, Y, .5); r = play("brake_back" + sp, 40, i -> { if (i < 20) { if (sp) keys(o.keyUp, o.keySprint); else keys(o.keyUp); } else if (i < 22) keys(o.keyDown); else keys(); }); st.append("with back key 2t ").append(f(r.get(40).z - r.get(20).z)).append("; "); } put("braking_walk_then_sprint", st);
		// jumps: from rest, walk, sprint, after a landing; open and low ceilings
		for (int roof : new int[]{0, 3, 2}) for (String how : List.of("rest", "walk", "sprint", "second")) {
			at(.5, Y, .5); if (roof > 0) cmd("fill -2 " + (int) (Y + roof) + " -2 2 " + (int) (Y + roof) + " 30 glass"); int go = how.equals("rest") ? 0 : 14;
			List<Row> r = play("jump_" + how + "_roof" + roof, 50, i -> { boolean j = how.equals("second") ? i >= go && i < go + 14 : i == go; List<KeyMapping> k = new ArrayList<>(); if (i < 45) { k.add(o.keyUp); if (!how.equals("walk")) k.add(o.keySprint); if (j) k.add(o.keyJump); } keys(k.toArray(KeyMapping[]::new)); });
			List<String> js = new ArrayList<>(); for (int i = 1; i < r.size(); i++) if (r.get(i - 1).ground && !r.get(i).ground) { int a = i - 1, b = i, ap = i; while (b < r.size() - 1 && !r.get(b).ground) { b++; if (r.get(b).y > r.get(ap).y) ap = b; } js.add("rise " + f(r.get(ap).y - r.get(a).y) + " apex tick " + (ap - a) + " lands tick " + (b - a) + " distance " + f(r.get(b).z - r.get(a).z) + " takeoff step " + f(r.get(a).z - r.get(Math.max(0, a - 1)).z)); i = b; } put("jump_" + how + (roof == 0 ? "_open" : "_roof" + roof), js); cmd("fill -2 -60 -2 2 -56 30 air");
		}
		// what sneaking in the air does
		for (String how : List.of("jump_then_sneak", "sneak_jump", "sneak_then_walk_off")) { at(.5, Y, .5); cmd("fill -2 -60 -3 2 -58 8 stone"); at(.5, Y + 3, how.equals("sneak_then_walk_off") ? 6 : 3.5);
			List<Row> r = play(how, 45, i -> { if (how.equals("sneak_then_walk_off")) keys(o.keyUp, o.keyShift); else if (how.equals("sneak_jump")) { if (i < 6) keys(o.keyUp, o.keyShift); else if (i < 8) keys(o.keyUp, o.keyShift, o.keyJump); else keys(o.keyUp, o.keyShift); } else if (i < 14) { if (i == 10) keys(o.keyUp, o.keyJump); else keys(o.keyUp); } else keys(o.keyUp, o.keyShift); });
			put(how, "ends z " + f(r.get(45).z) + " (edge 9.0), y " + f(r.get(45).y - Y) + ", crouched in the air " + r.stream().anyMatch(q -> q.sneak && !q.ground)); cmd("fill -2 -60 -3 2 -58 8 air"); }
		// gaps: which takeoff points land, by distance from the edge
		for (int gap : new int[]{1, 2, 3, 4}) for (boolean sp : new boolean[]{false, true}) { StringBuilder s = new StringBuilder(); int good = 0; double lo = 9, hi = -9;
			cmd("fill -1 -60 -12 1 -58 0 stone"); cmd("fill -1 -60 " + (1 + gap) + " 1 -58 " + (8 + gap) + " stone");
			for (double off = 0; off < 1.4; off += .2) { at(.5, Y + 3, -5.5 + off * .2); double edge = 1.0, jumpAt = edge + .25 - off; boolean[] did = {false}; List<Row> r = play("gap" + gap + sp + f(off), 55, i -> { double z = row().z; boolean j = !did[0] && z >= jumpAt; if (j) did[0] = true; if (z > 1 + gap + 1.2) { keys(); return; } List<KeyMapping> k = new ArrayList<>(List.of(o.keyUp)); if (sp) k.add(o.keySprint); if (j) k.add(o.keyJump); keys(k.toArray(KeyMapping[]::new)); }); boolean ok = r.get(55).y > Y + 2.9; if (ok) { good++; lo = Math.min(lo, off); hi = Math.max(hi, off); } s.append(ok ? 'o' : 'x'); }
			put("gap_" + gap + (sp ? "_sprint" : "_walk"), s + " (takeoff 0 to 1.2 blocks before the last possible point, step 0.2)"); cmd("fill -1 -60 -12 1 -58 14 air"); }
		// hopping up one block: how much time it costs against walking on the flat
		for (String step : List.of("stone", "smooth_stone_slab")) for (boolean sp : new boolean[]{false, true}) { at(.5, Y, .5); cmd("fill -1 -60 4 1 -60 14 " + step); List<Row> r = play("step_" + step + sp, 50, i -> { Row q = row(); List<KeyMapping> k = new ArrayList<>(List.of(o.keyUp)); if (sp) k.add(o.keySprint); if (step.equals("stone") && q.ground && q.y < Y + .4 && q.z > 2.4) k.add(o.keyJump); keys(k.toArray(KeyMapping[]::new)); }); int n = 0; while (n < 50 && r.get(n).z < 8) n++; put("up_" + step + (sp ? "_sprint" : "_walk"), n + " ticks to 7.5 blocks further"); cmd("fill -1 -60 4 1 -60 14 air"); }
		// held right-click against separate clicks, looking down a row while moving back
		cmd("clear @a"); cmd("give @a stone 64"); ctx.waitTicks(5);
		for (boolean held : new boolean[]{true, false}) { at(.5, Y, .5); cmd("fill -1 -60 -20 1 -60 20 air"); cmd("tp @a 0.5 -60 0.5 0 40"); ctx.waitTicks(6); int before = count(); play("hold_" + held, 60, i -> { if (held) keys(o.keyDown, o.keyUse); else { keys(o.keyDown); ctx.runOnClient(c -> KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(o.keyUse))); } }); ctx.waitTicks(5); put(held ? "row_held_button" : "row_one_click_per_tick", (before - count()) + " blocks in 60 ticks walking backwards"); cmd("fill -1 -60 -20 1 -59 20 air"); }
		Files.writeString(out.resolve("motion.json"), new GsonBuilder().setPrettyPrinting().create().toJson(all)); Files.writeString(out.resolve("motion-ticks.json"), raw.toString());
	}
	private int count() { return ctx.computeOnClient(c -> { int n = 0; for (var s : c.player.getInventory().getNonEquipmentItems()) n += s.getCount(); return n; }); }
}
