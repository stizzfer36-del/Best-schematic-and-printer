package blueprint.mod;

import blueprint.mod.core.machine.*;
import blueprint.mod.core.machine.sim.Pos;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Errands for a finished farm: does it work and what does it give, does every part move as designed, where do its items get stuck, what holds it back.
 * It watches from where the player stands when it starts, so for a mob farm that is the waiting place. It opens nothing but marked supply chests.
 */
final class Commission {
	private Commission() {}
	private static final int PARTS = 600, HEADS = 24;
	private static Measured book; private static java.nio.file.Path bookAt;
	static synchronized Measured book() { if (book == null || !Objects.equals(bookAt, Mind.here)) { bookAt = Mind.here; book = new Measured(bookAt == null ? null : bookAt.resolve("farms.json")); } return book; }
	/** The same farm at the same place always has the same name. */
	static String key(Placement p) { return p.bp.name + "@" + p.origin.getX() + "," + p.origin.getY() + "," + p.origin.getZ(); }

	// ---- N15: does it work ----
	static String run(Printer.Job j, Placement p) {
		if (p == null || p.world.isEmpty()) return "no blueprint is placed";
		if (j.home == null) j.home = j.feet();
		BlockPos stand = j.feet(); Mind.Run timed = Mind.begin("commission", p.bp.name, j.age); Machines.Running sim = null; boolean ok = false;
		try {
			j.say("check farm", "compare it with its blueprint"); Grid design = Machines.of(p, j::breathe), now = Machines.now(j.level, p, j::breathe);
			List<String> wrong = Verify.differs(design, now); Farm.Needs needs = Farm.needs(design, now); boolean dupers = !Dupers.find(design).isEmpty(); List<BlockPos> chests = marked(j, p);
			Farm.Facts first = new Farm.Facts(wrong, now.unseen.isEmpty(), needs.dark(), needs.dry(), "", dupers, 0, "", "", now.blind(), needs.inputs()); Farm.Verdict early = Farm.before(first);
			if (early != null) { ok = true; return keep(p, early, 0, 0, "", 0, 0); }
			Map<Item, Integer> before = new HashMap<>(); int looked = 0; for (BlockPos c : chests) { Map<Item, Integer> m = look(j, c, now); if (m != null) { looked++; m.forEach((k, v) -> before.merge(k, v, Integer::sum)); } }
			if (!j.feet().equals(stand)) j.reach(stand);
			long started = j.age; String line = lines(now, design); var at = j.mc.player.position();
			sim = Machines.simulate(now, SimRun.Want.of(24000, 12).at(at.x, at.y, at.z).in(j.level.dimension().identifier().getPath())); Machines.Running mine = sim;
			j.say("check farm", "work out what it should give"); j.until(() -> mine.report().isDone(), 20 * 20); SimRun.Report r = sim.report().isDone() && !sim.report().isCompletedExceptionally() ? sim.report().join() : null;
			double plants = Yield.perHour(design).values().stream().mapToDouble(d -> d).sum(), expect = r != null && r.judged() && r.all() > 0 ? r.all() : plants; String from = r != null && r.judged() && r.all() > 0 ? "the simulator" : plants > 0 ? "the plants alone" : "";
			Farm.Facts f = new Farm.Facts(wrong, true, needs.dark(), needs.dry(), line, false, expect, from, looked == 0 ? "" : "the marked chests", now.blind(), needs.inputs());
			int seconds = Farm.watch(expect); j.say("check farm", "watch it for " + seconds + " s" + (from.isEmpty() ? "" : ", about " + Math.round(expect) + " per hour expected")); Map<Pos, Integer> moves = watch(j, now, seconds * 20);
			Map<Item, Integer> after = new HashMap<>(); int again = 0; double used = 0, room = 0;
			for (BlockPos c : chests) { Map<Item, Integer> m = look(j, c, now); if (m == null) continue; again++; for (var e : m.entrySet()) { after.merge(e.getKey(), e.getValue(), Integer::sum); used += e.getValue(); } room += slots(j, c) * 64; }
			int real = (int) Math.max(1, (j.age - started) / 20); if (looked > 0 && again < looked) return keep(p, new Farm.Verdict(Farm.Kind.CANNOT, 0, "", "cannot judge: a chest could be opened before but not afterwards"), real, expect, "", used, room);
			double got = 0; String most = ""; int top = 0; for (var e : after.entrySet()) { int n = e.getValue() - before.getOrDefault(e.getKey(), 0); if (n <= 0) continue; got += n; if (n > top) { top = n; most = BlueprintAccounting.id(e.getKey()); } }
			Farm.Verdict v = Farm.judge(f, real, got, moves.values().stream().anyMatch(n -> n > 0)); ok = v.kind() != Farm.Kind.CANNOT;
			if (r != null && r.judged() && r.all() == 0 && v.kind() == Farm.Kind.NOTHING) v = new Farm.Verdict(v.kind(), 0, v.suspect(), v.text() + ". The simulator gets nothing out of it either");
			return keep(p, v, real, expect, most, used, room);
		} catch (IllegalArgumentException e) { return "cannot judge: " + e.getMessage(); }
		finally { if (sim != null) sim.off(); timed.end(ok, 1, 0, j.age); }
	}
	private static String keep(Placement p, Farm.Verdict v, int seconds, double expect, String item, double used, double room) {
		Measured.Entry e = new Measured.Entry(); e.farm = key(p); e.at = System.currentTimeMillis(); e.verdict = v.kind().name(); e.text = v.text(); e.perHour = v.perHour(); e.expected = expect; e.seconds = seconds; e.item = item; e.used = used; e.room = room;
		try { book().put(e); } catch (IOException x) { BlueprintMod.LOG.warn("farm result not kept: {}", x.getMessage()); }
		return p.bp.name + ": " + v.text();
	}
	/** Marked chests that belong to the build or stand right beside it, nearest first. */
	private static List<BlockPos> marked(Printer.Job j, Placement p) {
		BlockPos lo = null, hi = null; for (BlockPos q : p.world.keySet()) { lo = lo == null ? q : BlockPos.min(lo, q); hi = hi == null ? q : BlockPos.max(hi, q); }
		List<BlockPos> l = new ArrayList<>(); for (BlockPos c : j.pr().supplies) if (c.getX() >= lo.getX() - 2 && c.getX() <= hi.getX() + 2 && c.getY() >= lo.getY() - 2 && c.getY() <= hi.getY() + 2 && c.getZ() >= lo.getZ() - 2 && c.getZ() <= hi.getZ() + 2) l.add(c);
		BlockPos me = j.feet(); l.sort(Comparator.comparingDouble(c -> c.distSqr(me))); return l;
	}
	/** Opens a marked chest and notes what is in it, also for the trace. Null: it could not be opened. */
	private static Map<Item, Integer> look(Printer.Job j, BlockPos c, Grid now) {
		if (!j.level.hasChunkAt(c)) return null; Map<Item, Integer> m = j.supply.inspectStock(c); if (m == null) return null;
		BlockPos half = Supply.half(c, j.level.getBlockState(c)); int each = 27, slot = 0; List<Grid.Stack> a = new ArrayList<>(), b = new ArrayList<>();
		for (var e : m.entrySet()) { int max = new ItemStack(e.getKey()).getMaxStackSize(); for (int n = e.getValue(); n > 0; n -= max, slot++) (slot < each ? a : b).add(new Grid.Stack(slot % each, BlueprintAccounting.id(e.getKey()), Math.min(n, max))); }
		now.contents.put(Machines.pos(c), a); if (!half.equals(c)) now.contents.put(Machines.pos(half), b); return m;
	}
	private static int slots(Printer.Job j, BlockPos c) { return Supply.half(c, j.level.getBlockState(c)).equals(c) ? 27 : 54; }
	/** Counts how often each working part switches on. Whoever breaks off the run breaks off here. */
	private static Map<Pos, Integer> watch(Printer.Job j, Grid g, int ticks) {
		List<Pos> parts = g.all(SimRun::part); if (parts.size() > PARTS) { parts = new ArrayList<>(parts); Collections.shuffle(parts, new Random(1)); parts = parts.subList(0, PARTS); }
		Map<Pos, Integer> n = new TreeMap<>(); BlockPos[] at = new BlockPos[parts.size()]; boolean[] was = new boolean[at.length]; for (int i = 0; i < at.length; i++) { at[i] = Machines.pos(parts.get(i)); was[i] = on(j, at[i]); n.put(parts.get(i), 0); }
		for (int t = 0; t < ticks; t++) { j.tick(); for (int i = 0; i < at.length; i++) { boolean on = on(j, at[i]); if (on && !was[i]) n.merge(parts.get(i), 1, Integer::sum); was[i] = on; } }
		return n;
	}
	private static final Map<net.minecraft.world.level.block.state.BlockState, Boolean> ON = new IdentityHashMap<>();
	private static boolean on(Printer.Job j, BlockPos p) { return j.level.hasChunkAt(p) && ON.computeIfAbsent(j.level.getBlockState(p), s -> SimRun.on(blueprint.mod.core.machine.sim.BlockState.parse(Machines.text(s)))); }
	/** The first fault on the item ways that begin at a hopper nothing feeds, or "". */
	private static String lines(Grid now, Grid design) {
		Set<Pos> fed = new HashSet<>(); List<Pos> hoppers = design.all(s -> s.shortName().equals("hopper")); for (Pos p : hoppers) { String f = design.at(p).get("facing"); if (f != null) fed.add(p.offset(blueprint.mod.core.machine.sim.Dir.byId(f))); }
		int n = 0; for (Pos p : hoppers) { if (fed.contains(p)) continue; if (++n > HEADS) break; Line.Result r = Line.trace(now, design, p, null); if (!r.ok() && r.fault() != Line.Fault.UNKNOWN) return "the item way: " + r.says(); } return "";
	}

	// ---- N14: does every part move as it should ----
	/** The built farm is played in the simulator and watched for real for the same time; parts that behave differently are named. */
	static String verify(Printer.Job j, Placement p, int seconds) {
		if (p == null || p.world.isEmpty()) return "no blueprint is placed";
		if (j.home == null) j.home = j.feet();
		int secs = Math.clamp(seconds, 20, 900); Machines.Running sim = null;
		try {
			Grid design = Machines.of(p, j::breathe), now = Machines.now(j.level, p, j::breathe); if (!now.unseen.isEmpty()) return "cannot judge: part of it is not loaded";
			if (!Dupers.find(design).isEmpty()) return "cannot judge: it holds a duper: " + Dupers.SAYS;
			List<String> wrong = Verify.differs(design, now); if (!wrong.isEmpty()) return "not built right yet: " + String.join("; ", wrong.subList(0, Math.min(3, wrong.size()))) + (wrong.size() > 3 ? " and " + (wrong.size() - 3) + " more" : "");
			var at = j.mc.player.position(); Machines.Running mine = sim = Machines.simulate(now, SimRun.Want.of(Math.max(secs * 20, 12000), 30).at(at.x, at.y, at.z).in(j.level.dimension().identifier().getPath()));
			j.say("check parts", "watch every part for " + secs + " s"); Map<Pos, Integer> seen = watch(j, now, secs * 20); j.until(() -> mine.report().isDone(), 20 * 40); if (!sim.report().isDone() || sim.report().isCompletedExceptionally()) return "cannot judge: the simulator did not finish";
			SimRun.Report r = sim.report().join(); if (!r.judged()) return "cannot judge: " + r.why(); Verify.Result v = Verify.compare(now, r.moves(), r.ticks(), seen, secs * 20L); return (v.ok() == null ? "cannot judge: " : v.ok() ? "moves as designed: " : "does not move as designed: ") + v.says();
		} catch (IllegalArgumentException e) { return "cannot judge: " + e.getMessage(); }
		finally { if (sim != null) sim.off(); }
	}

	// ---- N16: where do the items get stuck ----
	/** from: a hopper, chest, water or floor cell where the items start. to: the chest they should reach, or null for any. Marked chests within 24 blocks are opened to see whether they are full; nothing else is opened, only watched. */
	static String trace(Printer.Job j, Placement p, BlockPos from, BlockPos to) {
		if (from == null) return "say where the items start";
		try {
			Grid design = p == null ? null : Machines.of(p, j::breathe), now; if (p != null && p.world.containsKey(from)) now = Machines.now(j.level, p, j::breathe); else now = Machines.box(j.level, to == null ? from.offset(-24, -16, -24) : BlockPos.min(from, to).offset(-8, -8, -8), to == null ? from.offset(24, 16, 24) : BlockPos.max(from, to).offset(8, 8, 8), j::breathe);
			for (BlockPos c : j.pr().supplies) if (now.cells.containsKey(Machines.pos(c)) && c.distSqr(from) < 24 * 24) look(j, c, now);
			Line.Result r = Line.trace(now, design, Machines.pos(from), to == null ? null : Machines.pos(to)); j.note("line", from, r.says()); return (r.ok() ? "" : "stuck: ") + r.says() + (r.unseen().isEmpty() || r.ok() ? "" : ". Not looked into: " + r.unseen().size() + " containers before that");
		} catch (IllegalArgumentException e) { return "cannot judge: " + e.getMessage(); }
	}

	// ---- N17: what holds it back ----
	/** From the last measurement of this farm and the sales in the book. cost: money for one more module, NaN when not known. away: hours between two visits. Needs no job. */
	static Scale.Answer scale(Placement p, String item, double cost, double away) {
		Measured.Entry e = p == null ? null : book().get(key(p)); long now = System.currentTimeMillis(); String what = item == null || item.isEmpty() ? e == null ? "" : e.item : item; Scale.Sold s = Scale.sold(Mind.ledger.all(), what, now - 7 * 86_400_000L, now);
		return Scale.next(new Scale.Facts(e == null ? 0 : e.perHour, e == null ? 0 : e.used, e == null ? 0 : e.room, s.perHour(), s.price(), s.sales(), cost, away));
	}
}
