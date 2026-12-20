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
	static String f(double d) { return String.format(Locale.ROOT, "%.5f", d); }

	public void run() throws Exception {
		for (String s : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule fall_damage false")) cmd(s);
		// name, then commands that make the place around the start (0 -60 0)
		Map<String, List<String>> places = new LinkedHashMap<>();
		places.put("grass", List.of());
		places.put("blocks and gaps", List.of("fill -9 -60 -9 9 -60 9 stone", "fill -5 -60 -9 -4 -60 9 air", "fill 3 -60 -9 4 -60 9 air", "fill -9 -59 4 9 -59 5 stone", "fill -9 -58 5 9 -58 5 stone"));
		places.put("slabs", List.of("fill -9 -60 -9 9 -60 9 smooth_stone_slab", "fill -9 -60 2 9 -60 4 stone", "fill -9 -60 -6 9 -60 -4 air"));
		places.put("stairs", List.of("fill -9 -60 1 9 -60 1 stone_stairs[facing=south]", "fill -9 -60 2 9 -60 9 stone", "fill -9 -59 2 9 -59 2 stone_stairs[facing=south]", "fill -9 -59 3 9 -59 9 stone", "fill -9 -60 -3 9 -60 -3 stone_stairs[facing=north]", "fill -9 -60 -9 9 -60 -4 stone"));
		places.put("fences and walls", List.of("fill -9 -60 2 9 -60 2 oak_fence", "fill 3 -60 -9 3 -60 9 cobblestone_wall", "fill -3 -60 -9 -3 -60 9 oak_fence_gate"));
		places.put("carpet and snow", List.of("fill -9 -60 -9 9 -60 9 white_carpet", "fill -9 -60 2 9 -60 9 snow[layers=3]", "fill -9 -60 -9 9 -60 -2 snow[layers=6]"));
		places.put("ladders", List.of("fill -1 -60 2 1 -50 2 stone", "fill -1 -60 1 1 -50 1 ladder[facing=north]", "fill -1 -60 -2 1 -50 -2 stone", "fill -1 -60 -1 1 -50 -1 ladder[facing=south]"));
		places.put("scaffolding", List.of("fill -2 -60 -2 2 -55 2 scaffolding[distance=0,bottom=false]"));
		places.put("water", List.of("fill -9 -64 -9 9 -61 9 water", "fill -9 -61 4 9 -61 9 stone"));
		places.put("flowing water", List.of("fill -9 -60 -9 9 -60 9 stone", "fill -8 -60 -8 8 -60 8 air", "setblock 0 -60 8 water", "setblock -8 -60 0 water"));
		places.put("soul sand", List.of("fill -9 -61 -9 9 -61 9 soul_sand"));
		places.put("ice", List.of("fill -9 -61 -9 9 -61 0 ice", "fill -9 -61 1 9 -61 9 blue_ice"));
		places.put("slime", List.of("fill -9 -61 -9 9 -61 9 slime_block", "fill -9 -60 4 9 -59 9 slime_block"));
		places.put("honey", List.of("fill -9 -61 -9 9 -61 9 honey_block", "fill -9 -60 3 9 -56 3 honey_block"));
		places.put("low ceiling", List.of("fill -9 -58 -9 9 -58 9 glass", "fill 3 -59 -9 5 -59 9 glass_pane"));
		places.put("cobweb and berries", List.of("fill -9 -60 2 9 -60 4 cobweb", "fill -9 -60 -4 9 -60 -2 sweet_berry_bush[age=1]"));
		places.put("speed potion", List.of("effect give @a speed 600 1 true")); places.put("jump potion", List.of("effect clear @a", "effect give @a jump_boost 600 1 true")); places.put("slow falling", List.of("effect clear @a", "effect give @a slow_falling 600 0 true", "fill -9 -60 -9 0 -58 9 stone"));
		StringBuilder t = new StringBuilder("place\tticks\tahead\taverage\tp95\tworst\tvelocityWorst\tspeedWorst\n"); Random r = new Random(7); List<String> big = new ArrayList<>(); Model[] m = {null}; double worstAll = 0; long[] cost = new long[2]; Options o = ctx.computeOnClient(c -> c.options);
		for (var p : places.entrySet()) {
			cmd("fill -12 -60 -12 12 -48 12 air"); cmd("fill -12 -64 -12 12 -64 12 bedrock"); cmd("fill -12 -63 -12 12 -62 12 dirt"); cmd("fill -12 -61 -12 12 -61 12 grass_block"); if (p.getKey().equals("cobweb and berries")) cmd("difficulty peaceful"); for (String s : p.getValue()) cmd(s);
			TreeMap<Integer, List<double[]>> err = new TreeMap<>(); for (int i : new int[]{1, 5, 10, 20}) err.put(i, new ArrayList<>()); int blocks = Integer.parseInt(System.getenv().getOrDefault("BP_ROUNDS", "14")), n = 0;
			for (int b = 0; b < blocks; b++) {
				if (b % 5 == 0) { ctx.runOnClient(c -> press(o, 0)); cmd("tp @a " + (r.nextInt(3) - 1 + .5) + " " + (p.getKey().equals("ladders") ? -58 : p.getKey().equals("scaffolding") ? -54 : p.getKey().startsWith("blocks") || p.getKey().startsWith("slow") ? -57 : -60 + (p.getKey().matches("slabs|carpet.*") ? 1 : 0)) + " 0.5"); ctx.waitTicks(12); }
				int[] keys = new int[20]; float[] yaw = new float[20]; int k = 0; float y = r.nextInt(360), turn = r.nextBoolean() ? 0 : r.nextFloat() * 30 - 15; for (int i = 0; i < 20; i++) { if (i % (2 + r.nextInt(6)) == 0) k = r.nextInt(4) == 0 ? r.nextInt(128) : Model.F | (r.nextBoolean() ? Model.SPRINT : 0) | (r.nextInt(3) == 0 ? Model.JUMP : 0) | (r.nextInt(6) == 0 ? Model.SNEAK : 0) | (r.nextInt(4) == 0 ? Model.R : 0); keys[i] = k; yaw[i] = y += turn; }
				Model.State[] will = new Model.State[20];
				ctx.runOnClient(c -> { if (m[0] == null) m[0] = new Model(c); long s = System.nanoTime(); m[0].now(); cost[0] += System.nanoTime() - s; s = System.nanoTime(); for (int i = 0; i < 20; i++) will[i] = m[0].step(keys[i], yaw[i], 10); cost[1] += System.nanoTime() - s; });
				for (int i = 0; i < 20; i++) {
					int q = i; ctx.runOnClient(c -> { press(o, keys[q]); c.player.setYRot(yaw[q]); c.player.setXRot(10); }); ctx.waitTick(); n++; Model.State s = ctx.computeOnClient(c -> Model.of(c.player)); double off = s.off(will[i]), voff = s.vOff(will[i]);
					if (err.containsKey(i + 1)) err.get(i + 1).add(new double[]{off, voff, s.speed()}); if (off > 1e-4) { if (big.size() < 60) big.add(p.getKey() + " round " + b + " tick " + (i + 1) + " keys " + keys[i] + " off " + f(off) + " v " + f(voff) + "\n   will " + will[i] + "\n   is   " + s); break; }
				}
			}
			for (var e : err.entrySet()) { double[] d = e.getValue().stream().mapToDouble(x -> x[0]).sorted().toArray(); if (d.length == 0) continue; double worst = d[d.length - 1]; worstAll = Math.max(worstAll, worst); t.append(p.getKey()).append('\t').append(d.length).append('\t').append(e.getKey()).append('\t').append(f(Arrays.stream(d).average().orElse(0))).append('\t').append(f(d[(int) (d.length * .95)])).append('\t').append(f(worst)).append('\t').append(f(e.getValue().stream().mapToDouble(x -> x[1]).max().orElse(0))).append('\t').append(f(e.getValue().stream().mapToDouble(x -> x[2]).max().orElse(0) * 20)).append('\n'); }
			double[] one = err.get(20).stream().mapToDouble(x -> x[0]).toArray(); check.that("model_" + p.getKey().replace(' ', '_'), one.length == blocks && Arrays.stream(one).allMatch(d -> d < 1e-4), one.length + " of " + blocks + " rounds of 20 ticks stayed right to the end, worst " + f(Arrays.stream(one).max().orElse(9)));
		}
		ctx.runOnClient(c -> press(o, 0)); cmd("effect clear @a"); int all = places.size() * Integer.parseInt(System.getenv().getOrDefault("BP_ROUNDS", "14")); System.out.println("BPMODEL copy " + cost[0] / all / 1000 + " us, 20 ticks " + cost[1] / all / 1000 + " us"); big.forEach(s -> System.out.println("BPOFF " + s)); System.out.println(t); Files.writeString(out.resolve("model.tsv"), t); Files.write(out.resolve("model-off.txt"), big);
	}
}
