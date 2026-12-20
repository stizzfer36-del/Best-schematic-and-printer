package blueprint.mod;

import java.util.*;
import net.minecraft.world.phys.Vec3;

/** Does a body that was just used for planning predict the same as a new one? */
final class Dirty {
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); for (String s : Courses.CLEAR) r.cmd(s); r.cmd("fill 3 -61 -3 12 -61 3 water"); r.cmd("fill 3 -60 -8 3 -57 -4 stone"); r.cmd("fill 2 -60 -8 2 -57 -4 ladder[facing=west]"); Random d = new Random(5); Model used = new Model(r.mc); int bad = 0, n = 0; r.place(.5, -60, .5); used.now(); for (int i = 0; i < 9; i++) used.step(Model.F | Model.SPRINT, 0, 0); Model.State e = used.now().step(Model.F, 0, 0), g = new Model(r.mc).now().step(Model.F, 0, 0); if (e.vOff(g) > 1e-9) { bad++; System.out.println("never sprinted: differs"); }
		for (int i = 0; i < 3000; i++) {
			if (i % 40 == 0) { r.keys(0); r.place(.5 + d.nextInt(3), -60, .5 - d.nextInt(6)); } int rk = d.nextInt(128); r.keys(rk); r.mc.player.setYRot(d.nextInt(360)); for (int k = d.nextInt(5); k >= 0; k--) r.tick();
			String how = ""; for (int k = d.nextInt(3); k >= 0; k--) { boolean at = d.nextBoolean(); if (at) used.at(new Vec3(d.nextInt(8), -60, d.nextInt(6) - 6), Vec3.ZERO, true); else used.now(); int q = d.nextInt(128), m = d.nextInt(20); for (int j = 0; j < m; j++) used.step(q, d.nextInt(360), 0); how += (at ? " at" : " now") + q + "x" + m; if (d.nextInt(3) == 0) { used.mark(); used.step(q, 0); used.rest(0, 0, 5); used.back(); how += " mark"; } }
			int q = d.nextInt(128); Model fresh = new Model(r.mc); fresh.now(); used.now(); for (int j = 1; j <= 5; j++) { Model.State x = fresh.step(q, 30, 0), y = used.step(q, 30, 0); if (x.off(y) > 1e-9 || x.vOff(y) > 1e-9) { if (bad++ < 5) System.out.println("after" + how + ", keys " + q + " tick " + j + "\n real " + Model.of(r.mc.player) + "\n new  " + x + "\n used " + y); break; } } n++;
		}
		System.out.println(bad + " of " + n + " differ");
	}
}
