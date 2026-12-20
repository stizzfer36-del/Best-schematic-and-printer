package blueprint.mod;

import java.util.*;
import net.minecraft.world.phys.Vec3;

/** Speeds, slides and jumps as the model has them, to hold against what was measured in the real client (MOTION.md). */
final class Numbers {
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); for (String floor : List.of("grass_block", "soul_sand", "ice", "packed_ice", "blue_ice", "honey_block", "slime_block")) {
			r.level.fill(-3, -61, -3, 3, -61, 90, net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(net.minecraft.core.registries.BuiltInRegistries.BLOCK, floor, false).blockState()); table(r, floor, true);
		}
		r.level.fill(-3, -61, -3, 3, -61, 90, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState()); r.cmd("effect give @a speed 600 1 true"); table(r, "grass, speed II", false); r.cmd("effect clear @a"); r.cmd("effect give @a slowness 600 0 true"); table(r, "grass, slowness I", false); r.cmd("effect clear @a"); table(r, "grass, potions cleared", false);
		r.level.fill(-20, -61, -20, 20, -61, 60, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState()); Model j = new Model(r.mc); r.place(.5, -60, .5); for (int i = 0; i < 5; i++) r.tick(); for (int k : new int[]{Model.F | Model.SPRINT | Model.JUMP, Model.F | Model.JUMP, Model.F | Model.L, Model.F | Model.L | Model.SPRINT}) { j.at(new Vec3(.5, -60, .5), Vec3.ZERO, true); Model.State at = j.state(), s16 = at; for (int i = 1; i <= 40; i++) { at = j.step(k, 0); if (i == 16) s16 = at; } System.out.printf(Locale.ROOT, "ticks 16 to 40 as in --test motion, keys %d: %.2f%n", k, Math.hypot(at.x() - s16.x(), at.z() - s16.z()) / 24 * 20); }
		// does the check notice a wrong model? leave out one thing at a time
		Model m = new Model(r.mc); r.place(.5, -60, .5); for (int i = 0; i < 15; i++) { r.keys(Model.F | Model.SPRINT); r.mc.player.setYRot(0); r.tick(); } Model.State right = run(m.now(), 10, 0), still = run(m.at(r.mc.player.position(), Vec3.ZERO, true), 10, 0), turned = run(m.now(), 10, 1);
		System.out.printf(Locale.ROOT, "wrong on purpose, 10 ticks ahead: start speed forgotten %.3f, one degree of turn left out %.3f%n", still.off(right), turned.off(right));
	}
	private static Model.State run(Model m, int n, float yaw) { Model.State s = m.state(); for (int i = 0; i < n; i++) s = m.step(Model.F | Model.SPRINT, yaw); return s; }
	private static void table(Rig r, String name, boolean jump) {
		Model m = new Model(r.mc); StringBuilder b = new StringBuilder(name); r.place(.5, -60, .5); r.keys(0); for (int i = 0; i < 5; i++) r.tick();
		for (int k : new int[]{Model.F, Model.F | Model.SPRINT, Model.F | Model.SNEAK, Model.F | Model.SPRINT | Model.JUMP}) {
			m.at(new Vec3(.5, floorY(r), .5), Vec3.ZERO, true); Model.State s = m.state(); double[] z = new double[121]; z[0] = .5; for (int i = 1; i <= 120; i++) { s = m.step(k, 0); z[i] = s.z(); if (z[i] > 80) break; } int top = 48; double v = (z[top + 48] - z[top]) / 48 * 20; int to95 = 0; for (int i = 1; i < 60 && to95 == 0; i++) if ((z[i] - z[i - 1]) * 20 > .95 * v) to95 = i;
			m.at(new Vec3(.5, floorY(r), .5), Vec3.ZERO, true); for (int i = 0; i < 40; i++) s = m.step(k & ~Model.JUMP, 0); double slide = m.rest(0, 0, 200).z() - s.z(); b.append(String.format(Locale.ROOT, " | %s %.2f/s, 95%% after %d ticks%s", (k & Model.JUMP) != 0 ? "sprint-jump" : (k & Model.SNEAK) != 0 ? "crouch" : (k & Model.SPRINT) != 0 ? "sprint" : "walk", v, to95, (k & Model.JUMP) != 0 ? "" : String.format(Locale.ROOT, ", slides %.2f", slide)));
		}
		if (jump) { m.at(new Vec3(.5, floorY(r), .5), Vec3.ZERO, true); double top = 0; int n = 0; Model.State s = m.step(Model.JUMP, 0); for (n = 1; n < 60 && !s.ground(); n++) { top = Math.max(top, s.y() - floorY(r)); s = m.step(0, 0); } b.append(String.format(Locale.ROOT, " | jump %.2f high, lands after %d", top, n)); }
		System.out.println(b);
	}
	private static double floorY(Rig r) { return r.mc.player.getY(); }
}
