package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;

/** Every movement skill on its own small course, ten tries each, in the real client. The Printer is only told where to go (Printer.go); it presses the keys itself. */
public final class MovesCheck {
	public interface Film { void start(String name, boolean pictures) throws Exception; void stop() throws Exception; }
	private final ClientGameTestContext ctx; private final TestSingleplayerContext w; private final Path out; private final MarketCheck.Check check; private final Film film; private final Runnable allow;
	public MovesCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Path out, MarketCheck.Check check, Film film, Runnable allow) { this.ctx = ctx; this.w = w; this.out = out; this.check = check; this.film = film; this.allow = allow; }
	private void cmd(String s) { w.getServer().runCommand(s); }
	private static String f(double d) { return String.format(Locale.ROOT, "%.3f", d); }
	private Model.State now() { return ctx.computeOnClient(c -> Model.of(c.player)); }

	/** part: names of groups or courses, with + between them; empty = all. */
	public void run(String part, int tries) throws Exception {
		Printer pr = BlueprintMod.printer; for (String s : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule fall_damage false", "difficulty peaceful", "effect give @a saturation infinite 1 true")) cmd(s);
		allow.run(); StringBuilder t = new StringBuilder("course\tgood\ttries\tseconds\tblocks/s\toff at the end\tplanned seconds\tknocks\tends\n"); Random d = new Random(3); String group = "";
		for (Courses.Course c : Courses.all()) {
			String name = c.group() + " / " + c.name(); if (!part.isBlank() && Arrays.stream(part.split("\\+")).noneMatch(name::contains)) continue;
			int good = 0, ticks = 0; double off = 0, len = 0, plan = 0; int k0 = pr.track.knocks; Map<String, Integer> ends = new LinkedHashMap<>();
			for (int i = 0; i < tries; i++) {
				if (i == 0 || c.dirt()) { Courses.CLEAR.forEach(this::cmd); c.make().forEach(this::cmd); cmd("clear @a"); if (c.dirt()) cmd("give @a dirt 64"); cmd("tp @a " + c.x() + " " + c.y() + " " + c.z()); ctx.waitTicks(12); }
				if (i == 0) { film.start(c.group().equals(group) ? null : c.group(), true); group = c.group(); } else if (i == 1) film.start(null, false);
				cmd("tp @a " + f(c.x() + (d.nextDouble() - .5) * .3) + " " + c.y() + " " + f(c.z() + (d.nextDouble() - .5) * .3) + " " + (d.nextInt(360) - 180) + " 10"); ctx.waitTicks(8);
				boolean[] r = go(c, c.to(), i); Model.State s = now(); int n = used; double e = Math.hypot(c.to().getX() + .5 - s.x(), c.to().getZ() + .5 - s.z()); boolean ok = c.gets() ? r[0] : !r[0] && s.y() > c.y() - .6 && pr.status.startsWith("not there"); String end = pr.status + (r[0] ? ", " + pr.way : "");
				if (ok && c.name().startsWith("pillar")) { BlockPos home = BlockPos.containing(c.x(), c.y(), c.z()); ok = go(c, home, -1)[0]; end += ok ? ", and down again" : ", but not down again: " + pr.status; }
				ends.merge(end, 1, Integer::sum); if (ok) { good++; ticks += n; off += e; len += walked; plan += pr.byModel / 20; } else System.out.println("BPSKILL   " + name + " try " + i + ": " + end + " at " + s);
			}
			int g = Math.max(good, 1); String row = name + "\t" + good + "\t" + tries + "\t" + f(ticks / 20.0 / g) + "\t" + f(len / Math.max(ticks, 1) * 20) + "\t" + f(off / g) + "\t" + f(plan / g) + "\t" + (pr.track.knocks - k0) + "\t" + ends; t.append(row).append('\n'); System.out.println("BPSKILL " + row); check.that("moves_" + name.replaceAll("\\W+", "_"), good == tries, good + " of " + tries);
		}
		film.stop(); System.out.println("BPSKILL kind, ticks ahead, n, average, 95%, worst\nBPSKILL " + pr.track.table().strip().replace("\n", "\nBPSKILL ") + "\nBPSKILL promises dropped because the keys changed: " + pr.track.voided); pr.track.large.forEach(x -> System.out.println("BPSKILL off " + x));
		Files.writeString(out.resolve("moves.tsv"), t); Files.writeString(out.resolve("trace.tsv"), ModelCheck.trace); Files.writeString(out.resolve("model-error.tsv"), pr.track.table()); Files.write(out.resolve("large-errors.txt"), pr.track.large);
	}
	private int used; private double walked;
	/** {is it there}. push: thrown aside once by the server, the way an explosion or a hit does it. */
	private boolean[] go(Courses.Course c, BlockPos to, int push) throws Exception {
		Printer pr = BlueprintMod.printer; used = 0; walked = 0; boolean began = ctx.computeOnClient(m -> { pr.pick(c.fast() ? Feel.Profile.FAST : Feel.Profile.CALM); return pr.go(to, c.dirt()); }); if (!began) return new boolean[]{false}; Vec3 from = now().at();
		for (; pr.on() && used < 900; used++) {
			if (c.push() && used == 22 + push) w.getServer().runOnServer(s -> { var p = s.getPlayerList().getPlayers().getFirst(); p.setDeltaMovement(new Vec3(.1, .35, push % 2 == 0 ? .7 : -.7)); p.connection.send(new ClientboundSetEntityMotionPacket(p)); });
			ctx.waitTick(); Model.State at = now(); ModelCheck.trace("printer / " + c.name() + " / " + push, used, at, ctx.computeOnClient(m -> m.player.getYRot())); Vec3 q = at.at(); walked += q.subtract(from).horizontalDistance(); from = q;
		}
		if (pr.on()) { ctx.runOnClient(m -> pr.stop("took too long")); } Model.State s = now(); double floor = ctx.computeOnClient(m -> Planner.floorY(m.level, to));
		return new boolean[]{pr.status.equals("there") && Math.hypot(to.getX() + .5 - s.x(), to.getZ() + .5 - s.z()) < .35 && Math.abs(s.y() - floor) < .1};
	}
}
