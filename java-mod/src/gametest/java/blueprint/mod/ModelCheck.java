package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.*;

/** Is the model right? Random keys and turns on every kind of floor; the next 20 ticks are predicted first and then played. No Printer involved. */
public final class ModelCheck {
	private final ClientGameTestContext ctx; private final TestSingleplayerContext w; private final Path out; private final MarketCheck.Check check;
	public ModelCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Path out, MarketCheck.Check check) { this.ctx = ctx; this.w = w; this.out = out; this.check = check; }
	private void cmd(String s) { w.getServer().runCommand(s); }
	static void press(Options o, int k) { KeyMapping[] m = {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint}; for (int i = 0; i < 7; i++) { boolean d = (k >> i & 1) != 0; if (m[i].isDown() != d) m[i].setDown(d); } }
	private static final int ROUNDS = Math.min(8, Integer.parseInt(System.getenv().getOrDefault("BP_ROUNDS", "8"))); private int switched;
	/** Does the game count it as sprinting, and does it have the sprint bonus? */
	private static boolean[] sprint(Minecraft c) { var a = c.player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED); return new boolean[]{c.player.isSprinting(), a != null && a.getModifiers().stream().anyMatch(m -> m.id().getPath().equals("sprinting"))}; }
	/** Every tick in full, to compare two runs with each other (logs/same.mjs): what, which tick, place, direction. */
	static final StringBuilder trace = new StringBuilder();
	static void trace(String what, int tick, Model.State s, float yaw) { trace.append(what).append('\t').append(tick).append('\t').append(s.x()).append('\t').append(s.y()).append('\t').append(s.z()).append('\t').append(yaw).append('\n'); }
	static String f(double d) { return String.format(Locale.ROOT, "%.5f", d); }

	public void run() throws Exception {
		for (String s : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule fall_damage false")) cmd(s);
		Map<String, List<String>> places = Places.all();
		StringBuilder t = new StringBuilder("place\tticks\tahead\taverage\tp95\tworst\tvelocityWorst\tspeedWorst\n"); Random r = new Random(7); List<String> big = new ArrayList<>(); Model[] m = {null}; double worstAll = 0; long[] cost = new long[2]; Options o = ctx.computeOnClient(c -> c.options);
		for (var p : places.entrySet()) {
			Places.CLEAR.forEach(this::cmd); if (p.getKey().equals("cobweb and berries")) cmd("difficulty peaceful"); for (String s : p.getValue()) cmd(s);
			TreeMap<Integer, List<double[]>> err = new TreeMap<>(); for (int i : new int[]{1, 5, 10, 20}) err.put(i, new ArrayList<>()); int blocks = ROUNDS, n = 0;
			for (int b = 0; b < blocks; b++) {
				if (b % 5 == 0) { ctx.runOnClient(c -> press(o, 0)); cmd("tp @a " + (r.nextInt(3) - 1 + .5) + " " + (p.getKey().equals("ladders") ? -58 : p.getKey().equals("scaffolding") ? -54 : p.getKey().startsWith("blocks") || p.getKey().startsWith("slow") ? -57 : -60 + (p.getKey().matches("slabs|carpet.*") ? 1 : 0)) + " 0.5"); ctx.waitTicks(12); }
				int[] keys = new int[20]; float[] yaw = new float[20]; int k = 0; float y = r.nextInt(360), turn = r.nextBoolean() ? 0 : r.nextFloat() * 30 - 15; for (int i = 0; i < 20; i++) { if (i % (2 + r.nextInt(6)) == 0) k = r.nextInt(4) == 0 ? r.nextInt(128) : Model.F | (r.nextBoolean() ? Model.SPRINT : 0) | (r.nextInt(3) == 0 ? Model.JUMP : 0) | (r.nextInt(6) == 0 ? Model.SNEAK : 0) | (r.nextInt(4) == 0 ? Model.R : 0); keys[i] = k; yaw[i] = y += turn; }
				Model.State[] will = new Model.State[20];
				ctx.runOnClient(c -> { if (m[0] == null) m[0] = new Model(c); long s = System.nanoTime(); m[0].now(); cost[0] += System.nanoTime() - s; s = System.nanoTime(); for (int i = 0; i < 20; i++) will[i] = m[0].step(keys[i], yaw[i], 10); cost[1] += System.nanoTime() - s; });
				String was = ""; int since = 99; boolean[] before = ctx.computeOnClient(c -> sprint(c)), wrong = {false};
				for (int i = 0; i < 20; i++) { // to the end also after a mistake: the later errors belong in the table
					int q = i; ctx.runOnClient(c -> { press(o, keys[q]); c.player.setYRot(yaw[q]); c.player.setXRot(10); }); ctx.waitTick(); n++; Model.State s = ctx.computeOnClient(c -> Model.of(c.player)); trace("keys / " + p.getKey() + " / " + b / 5, b % 5 * 20 + i, s, yaw[i]); boolean[] sp = ctx.computeOnClient(c -> sprint(c)); if (!Arrays.equals(sp, before)) since = 0; else since++; before = sp; switched += since == 0 ? 1 : 0; double off = s.off(will[i]), voff = s.vOff(will[i]);
					if (err.containsKey(i + 1)) err.get(i + 1).add(new double[]{off, voff, s.speed()}); if (off > 1e-4 && !wrong[0]) { wrong[0] = true; big.add(p.getKey() + " round " + b + " tick " + (i + 1) + " keys " + keys[i] + (i > 0 ? " before " + keys[i - 1] : "") + " off " + f(off) + " v " + f(voff) + "; sprint changed " + since + " ticks ago, now flag " + sp[0] + " bonus " + sp[1] + "\n   was  " + was + "\n   will " + will[i] + "\n   is   " + s); } was = s.toString();
				}
			}
			for (var e : err.entrySet()) { double[] d = e.getValue().stream().mapToDouble(x -> x[0]).sorted().toArray(); if (d.length == 0) continue; double worst = d[d.length - 1]; worstAll = Math.max(worstAll, worst); t.append(p.getKey()).append('\t').append(d.length).append('\t').append(e.getKey()).append('\t').append(f(Arrays.stream(d).average().orElse(0))).append('\t').append(f(d[(int) (d.length * .95)])).append('\t').append(f(worst)).append('\t').append(f(e.getValue().stream().mapToDouble(x -> x[1]).max().orElse(0))).append('\t').append(f(e.getValue().stream().mapToDouble(x -> x[2]).max().orElse(0) * 20)).append('\n'); }
			double[] one = err.get(20).stream().mapToDouble(x -> x[0]).toArray(); check.that("model_" + p.getKey().replace(' ', '_'), one.length == blocks && Arrays.stream(one).allMatch(d -> d < 1e-4), one.length + " of " + blocks + " rounds of 20 ticks stayed right to the end, worst " + f(Arrays.stream(one).max().orElse(9)));
		}
		ctx.runOnClient(c -> press(o, 0)); cmd("effect clear @a"); int all = places.size() * ROUNDS; System.out.println("BPMODEL sprint changed on " + switched + " of " + all * 20 + " ticks"); System.out.println("BPMODEL copy " + cost[0] / all / 1000 + " us, 20 ticks " + cost[1] / all / 1000 + " us"); big.forEach(s -> System.out.println("BPOFF " + s)); System.out.println(t); Files.writeString(out.resolve("model.tsv"), t); Files.writeString(out.resolve("trace.tsv"), trace); Files.write(out.resolve("model-off.txt"), big);
	}
}
