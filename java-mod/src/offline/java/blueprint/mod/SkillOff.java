package blueprint.mod;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.world.phys.Vec3;

/** The Printer's own steering on every course, without a client: it presses the keys, the game's player class moves. Placing blocks needs a server and is left out. */
final class SkillOff {
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); int tries = a.length > 0 ? Integer.parseInt(a[0]) : 10; String only = a.length > 1 ? a[1] : ""; int show = a.length > 2 ? Integer.parseInt(a[2]) : -1; Path dir = Files.createTempDirectory("rig");
		Permission perm = new Permission(dir.resolve("p.json")); perm.arrive(new Permission.Place("rig", true)); perm.set(true); BlueprintMod.care = new Care(dir.resolve("care.json")); Printer pr = new Printer(perm, dir.resolve("log.jsonl")); Field job = Printer.class.getDeclaredField("job"); job.setAccessible(true);
		pr.guess = Boolean.getBoolean("guess"); Rhythm.offline = !Boolean.getBoolean("even"); pr.steady = Boolean.getBoolean("before"); pr.seed = Long.getLong("seed", 0); pr.slice = Long.getLong("slice", 11_000_000); Random d = new Random(3); int wrong = 0; System.out.println("course\tgood\tseconds\tblocks/s\toff at the end\tmodel's time\tknocks\tend");
		for (Courses.Course c : Courses.all()) {
			if (!(c.group() + " " + c.name()).contains(only) || c.dirt()) continue; for (String s : Courses.CLEAR) r.cmd(s); for (String s : c.make()) r.cmd(s); int good = 0, ticks = 0, knocks = 0; double off = 0, len = 0, model = 0; Map<String, Integer> ends = new LinkedHashMap<>();
			for (int t = 0; t < tries; t++) {
				r.keys(0); r.place(c.x() + (d.nextDouble() - .5) * .3, c.y(), c.z() + (d.nextDouble() - .5) * .3); r.mc.player.setYRot(d.nextInt(360) - 180); r.mc.player.setXRot(10); for (int i = 0; i < 5; i++) r.tick();
				pr.pick(c.fast() ? Feel.Profile.FAST : Feel.Profile.CALM); int k0 = pr.track.knocks; if (!pr.go(c.to(), false)) throw new IllegalStateException("did not start: " + pr.status); int n = 0; String did = ""; Vec3 from = r.mc.player.position(); boolean pushed = false;
				while (pr.on() && n < 900) {
					Object j = job.get(pr); if (j != null) ((Printer.Job) j).looked = System.nanoTime() - 50_000_000; pr.tick(r.mc, true); r.tick(); n++; Vec3 q = r.mc.player.position(); len += q.subtract(from).horizontalDistance(); from = q;
					if (c.push() && !pushed && n == 25 + t) { pushed = true; r.mc.player.setDeltaMovement(r.mc.player.getDeltaMovement().add(.1, .35, t % 2 == 0 ? .7 : -.7)); }
					if (t == show && Boolean.getBoolean("all")) System.out.println("    . " + n + " keys " + Model.keys(r.mc) + " " + Model.of(r.mc.player)); pr.tick(r.mc, false); if (t == show && !pr.doing.equals(did)) { did = pr.doing; System.out.println("   " + n + " " + String.format(Locale.ROOT, "%.2f %.2f %.2f", q.x, q.y, q.z) + "  " + did); }
				}
				if (pr.on()) pr.stop("took too long"); Model.State s = Model.of(r.mc.player); double e = Math.hypot(c.to().getX() + .5 - s.x(), c.to().getZ() + .5 - s.z()); boolean there = e < .35 && Math.abs(s.y() - Planner.floorY(r.level, c.to())) < .1, ok = c.gets() ? there && pr.status.equals("there") : !there && s.y() > c.y() - .6 && pr.status.startsWith("not there");
				if (!ok) System.out.println("  try " + t + " ended at " + s.at() + " " + pr.status + ", off " + ModelOff.f(e)); if (ok) { good++; ticks += n; off += e; model += pr.byModel; } ends.merge(pr.status + (pr.status.equals("there") ? ", " + pr.way : ""), 1, Integer::sum); knocks += pr.track.knocks - k0;
			}
			if (good < tries) wrong++; System.out.printf(Locale.ROOT, "%s / %s\t%d of %d\t%.2f\t%.2f\t%.3f\t%.2f\t%d\t%s%n", c.group(), c.name(), good, tries, ticks / 20.0 / Math.max(good, 1), len / Math.max(ticks, 1) * 20, off / Math.max(good, 1), model / 20 / Math.max(good, 1), knocks, ends.toString().replaceAll("\\s+", " "));
		}
		System.out.println(wrong + " courses not all good\nkind, ticks ahead\tn\taverage\t95%\tworst"); System.out.print(pr.track.table()); pr.track.large.stream().limit(12).forEach(System.out::println);
	}
}
