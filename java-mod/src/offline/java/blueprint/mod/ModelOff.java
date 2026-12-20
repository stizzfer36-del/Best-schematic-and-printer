package blueprint.mod;

import java.util.*;

/** The same question as ModelCheck, without a client: random keys on every kind of floor, 20 ticks predicted first, then played by the game's own player class. */
final class ModelOff {
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); int rounds = a.length > 0 ? Integer.parseInt(a[0]) : 100, off = 0, all = 0; Random d = new Random(7); Model m = new Model(r.mc); long cost = 0, copy = 0; int shown = 0;
		System.out.println("place\trounds\tstayed right 20 ticks\taverage off\tworst off\ttop blocks/s");
		for (var p : Places.all().entrySet()) {
			for (String c : Places.CLEAR) r.cmd(c); for (String c : p.getValue()) r.cmd(c); int good = 0; double sum = 0, worst = 0, top = 0;
			for (int b = 0; b < rounds; b++) {
				if (b % 5 == 0) { r.keys(0); r.place(d.nextInt(3) - .5, Places.start(p.getKey()), .5); for (int i = 0; i < 12; i++) r.tick(); }
				int[] keys = new int[20]; float[] yaw = new float[20]; int k = 0; float y = d.nextInt(360), turn = d.nextBoolean() ? 0 : d.nextFloat() * 30 - 15;
				for (int i = 0; i < 20; i++) { if (i % (2 + d.nextInt(6)) == 0) k = d.nextInt(4) == 0 ? d.nextInt(128) : Model.F | (d.nextBoolean() ? Model.SPRINT : 0) | (d.nextInt(3) == 0 ? Model.JUMP : 0) | (d.nextInt(6) == 0 ? Model.SNEAK : 0) | (d.nextInt(4) == 0 ? Model.R : 0); keys[i] = k; yaw[i] = y += turn; }
				Model.State[] will = new Model.State[20]; long t = System.nanoTime(); m.now(); copy += System.nanoTime() - t; t = System.nanoTime(); for (int i = 0; i < 20; i++) will[i] = m.step(keys[i], yaw[i], 10); cost += System.nanoTime() - t; double w = 0;
				for (int i = 0; i < 20; i++) { r.keys(keys[i]); r.mc.player.setYRot(yaw[i]); r.mc.player.setXRot(10); r.tick(); Model.State s = Model.of(r.mc.player); double e = s.off(will[i]); top = Math.max(top, s.speed() * 20); w = Math.max(w, e); if (e > 1e-4) { if (shown++ < 6) System.out.println("  off at " + p.getKey() + " round " + b + " tick " + (i + 1) + " keys " + keys[i] + "\n   will " + will[i] + "\n   is   " + s); break; } }
				all++; sum += w; worst = Math.max(worst, w); if (w <= 1e-4) good++; else off++;
			}
			System.out.println(p.getKey() + "\t" + rounds + "\t" + good + "\t" + ModelOff.f(sum / rounds) + "\t" + f(worst) + "\t" + f(top));
		}
		System.out.println(all - off + " of " + all + " rounds right; a copy takes " + copy / all / 1000 + " us, 20 ticks " + cost / all / 1000 + " us");
	}
	static String f(double d) { return String.format(Locale.ROOT, "%.5f", d); }
}
