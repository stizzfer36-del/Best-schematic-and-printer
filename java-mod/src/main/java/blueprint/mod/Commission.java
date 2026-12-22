package blueprint.mod;

import blueprint.mod.core.machine.*;
import blueprint.mod.core.machine.sim.Pos;
import blueprint.mod.core.market.Payback;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;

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

	/** Hours between two visits when nobody says otherwise. */
	static final double AWAY = 24;
	/** What there is to try out in a blueprint: "COMMISSION" for one that collects something, "PARTS" for a machine that only moves, null for a building. breathe: called often. */
	static String kind(Placement p, Runnable breathe) {
		Set<net.minecraft.world.level.block.state.BlockState> told = Collections.newSetFromMap(new IdentityHashMap<>());
		boolean moves = false, takes = false, holds = false; int n = 0;
		for (var s : p.world.values()) {
			if ((++n & 4095) == 0) breathe.run();
			if (!told.add(s)) continue;
			var b = s.getBlock();
			moves |= b instanceof PistonBaseBlock || b instanceof ObserverBlock || b instanceof DispenserBlock || b instanceof CrafterBlock || b instanceof DiodeBlock || b == Blocks.POWERED_RAIL;
			takes |= b instanceof HopperBlock;
			holds |= Supply.chest(s);
		}
		return takes && (holds || moves) ? "COMMISSION" : moves ? "PARTS" : null;
	}

	/** A copy of the world without a piston in the middle of a move, if there is such a moment: some ticks are waited for it. */
	private static Grid still(Printer.Job j, Placement p) {
		Grid g = Machines.now(j.level, p, j::breathe); long by = j.age + 400;
		for (int i = 0; i < 40 && j.age < by && g.cells.values().stream().anyMatch(s -> s.shortName().equals("moving_piston")); i++) { j.tick(); g = Machines.now(j.level, p, j::breathe); }
		return g;
	}

	// ---- N15: does it work ----
	static String run(Printer.Job j, Placement p) { return p == null || p.world.isEmpty() ? "no blueprint is placed" : p.bp.name + ": " + check(j, p).text(); }
	private static Farm.Verdict cannot(String why) { return new Farm.Verdict(Farm.Kind.CANNOT, 0, "", "cannot judge: " + why); }
	/** The same as a verdict: NOT_BUILT and NOTHING name in their text what is missing. */
	static Farm.Verdict check(Printer.Job j, Placement p) {
		if (j.home == null) j.home = j.feet();
		BlockPos stand = j.feet(); Mind.Run timed = Mind.begin("commission", p.bp.name, j.age); Machines.Running sim = null; boolean ok = false;
		try {
			j.say("check farm", "compare it with its blueprint"); Grid design = Machines.of(p, j::breathe), now = still(j, p);
			List<String> wrong = Verify.differs(design, now); Farm.Needs needs = Farm.needs(design, now); boolean dupers = !Dupers.find(design).isEmpty(); List<BlockPos> chests = marked(j, p);
			Farm.Facts first = new Farm.Facts(wrong, now.unseen.isEmpty(), needs.dark(), needs.dry(), "", dupers, 0, "", "", now.blind(), needs.inputs()); Farm.Verdict early = Farm.before(first);
			if (early != null) { ok = true; return keep(p, early, 0, 0, "", 0, 0); }
			Map<Item, Integer> before = new HashMap<>(); int looked = 0; Set<Pos> counted = new HashSet<>(); for (BlockPos c : chests) { Map<Item, Integer> m = look(j, c, now); if (m != null) { looked++; counted.add(Machines.pos(c)); counted.add(Machines.pos(Supply.half(c, j.level.getBlockState(c)))); m.forEach((k, v) -> before.merge(k, v, Integer::sum)); } }
			if (!j.feet().equals(stand)) j.reach(stand);
			long started = j.age; String line = lines(now, design); var at = j.mc.player.position();
			sim = Machines.simulate(now, SimRun.Want.of(24000, 12).asItStands().at(at.x, at.y, at.z).in(j.level.dimension().identifier().getPath())); Machines.Running mine = sim;
			j.say("check farm", "work out what it should give"); j.until(() -> mine.report().isDone(), 20 * 20); SimRun.Report r = sim.report().isDone() && !sim.report().isCompletedExceptionally() ? sim.report().join() : null; sim.off();
			double grown = Yield.perHour(design).values().stream().mapToDouble(d -> d).sum(); boolean told = r != null && r.judged(); double all = told ? r.all() : 0, into = !told ? 0 : looked == 0 ? all : r.into(counted); Farm.Played played = told ? new Farm.Played(all, into, r.mobs(), r.ended().equals("ran"), grown > 0 && grown * 2 >= into) : null;
			double expect = all > 0 ? into : grown; String from = into > 0 ? Farm.SIMULATOR : all <= 0 && grown > 0 ? Farm.PLANTS : "";
			Farm.Facts f = new Farm.Facts(wrong, true, needs.dark(), needs.dry(), line, false, expect, from, looked == 0 ? "" : "the marked chests", now.blind(), needs.inputs(), all > 0 ? r.quiet() / 20.0 : -1); // a run that gives nothing at all is no quiet stretch
			int seconds = Math.max(Farm.watch(expect, f.quiet()), from.equals(Farm.PLANTS) ? 300 : 0); j.say("check farm", "watch it for " + seconds + " s" + (from.isEmpty() ? "" : ", about " + Math.round(expect) + " per hour expected")); Map<Pos, Integer> moves = watch(j, now, seconds * 20);
			Map<Item, Integer> after = new HashMap<>(); int again = 0; double used = 0, room = 0; boolean full = true;
			for (BlockPos c : chests) { Map<Item, Integer> m = look(j, c, null); if (m == null) continue; again++; int stacks = 0; for (var e : m.entrySet()) { after.merge(e.getKey(), e.getValue(), Integer::sum); used += e.getValue(); stacks += Math.ceilDiv(e.getValue(), new ItemStack(e.getKey()).getMaxStackSize()); } room += slots(j, c) * 64; full &= stacks >= slots(j, c); }
			int real = (int) Math.max(1, (j.age - started) / 20); if (looked > 0 && again < looked) return keep(p, new Farm.Verdict(Farm.Kind.CANNOT, 0, "", "cannot judge: a chest could be opened before but not afterwards"), real, expect, "", used, room);
			double got = 0; String most = ""; int top = 0; for (var e : after.entrySet()) { int n = e.getValue() - before.getOrDefault(e.getKey(), 0); if (n <= 0) continue; got += n; if (n > top) { top = n; most = BlueprintAccounting.id(e.getKey()); } }
			boolean less = before.entrySet().stream().anyMatch(e -> after.getOrDefault(e.getKey(), 0) < e.getValue());
			Farm.Verdict v = Farm.judge(f, real, got, moves.values().stream().anyMatch(n -> n > 0)); if (got <= 0) v = Farm.settle(f, v, played, looked == 0 ? "" : full ? "the marked chests are full" : less ? "something takes items out of the marked chests" : ""); ok = v.kind() != Farm.Kind.CANNOT;
			return keep(p, v, real, expect, most, used, room);
		} catch (IllegalArgumentException e) { return cannot(e.getMessage()); }
		finally { if (sim != null) sim.off(); timed.end(ok, 1, 0, j.age); }
	}
	private static Farm.Verdict keep(Placement p, Farm.Verdict v, int seconds, double expect, String item, double used, double room) {
		Measured.Entry e = new Measured.Entry(), was = book().get(key(p)); if (v.kind() == Farm.Kind.CANNOT && was != null && was.perHour > 0) return v; // what was measured before stays
		e.farm = key(p); e.at = System.currentTimeMillis(); e.verdict = v.kind().name(); e.text = v.text(); e.perHour = v.perHour(); e.expected = expect; e.seconds = seconds; e.item = item; e.used = used; e.room = room;
		try { book().put(e); } catch (IOException x) { BlueprintMod.LOG.warn("farm result not kept: {}", x.getMessage()); }
		return v;
	}
	/** Marked chests that belong to the build or stand right beside it, nearest first. */
	private static List<BlockPos> marked(Printer.Job j, Placement p) {
		BlockPos lo = null, hi = null; for (BlockPos q : p.world.keySet()) { lo = lo == null ? q : BlockPos.min(lo, q); hi = hi == null ? q : BlockPos.max(hi, q); }
		List<BlockPos> l = new ArrayList<>(); for (BlockPos c : j.pr().supplies) if (c.getX() >= lo.getX() - 2 && c.getX() <= hi.getX() + 2 && c.getY() >= lo.getY() - 2 && c.getY() <= hi.getY() + 2 && c.getZ() >= lo.getZ() - 2 && c.getZ() <= hi.getZ() + 2) l.add(c);
		BlockPos me = j.feet(); l.sort(Comparator.comparingDouble(c -> c.distSqr(me))); return l;
	}
	/** Opens a marked chest and notes what is in it, also in the copy (null: not there). Null: it could not be opened. */
	private static Map<Item, Integer> look(Printer.Job j, BlockPos c, Grid now) {
		if (!j.level.hasChunkAt(c)) return null; Map<Item, Integer> m = j.supply.inspectStock(c); if (m == null || now == null) return m;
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
	static String verify(Printer.Job j, Placement p, int seconds) { return p == null || p.world.isEmpty() ? "no blueprint is placed" : parts(j, p, seconds).text(); }
	/** ok null: it cannot be judged. */
	record Parts(Boolean ok, String text) {}
	private static Parts unknown(String why) { return new Parts(null, "cannot judge: " + why); }
	static Parts parts(Printer.Job j, Placement p, int seconds) {
		if (j.home == null) j.home = j.feet();
		int secs = Math.clamp(seconds, 20, 900); Machines.Running sim = null;
		try {
			Grid design = Machines.of(p, j::breathe), now = still(j, p); if (!now.unseen.isEmpty()) return unknown("part of it is not loaded");
			if (!Dupers.find(design).isEmpty()) return unknown("it holds a duper: " + Dupers.SAYS);
			List<String> wrong = Verify.differs(design, now); if (!wrong.isEmpty()) return new Parts(false, "not built right yet: " + String.join("; ", wrong.subList(0, Math.min(3, wrong.size()))) + (wrong.size() > 3 ? " and " + (wrong.size() - 3) + " more" : ""));
			var at = j.mc.player.position(); Machines.Running mine = sim = Machines.simulate(now, SimRun.Want.of(Math.max(secs * 20, 12000), 30).at(at.x, at.y, at.z).in(j.level.dimension().identifier().getPath()));
			j.say("check parts", "watch every part for " + secs + " s"); Map<Pos, Integer> seen = watch(j, now, secs * 20); j.until(() -> mine.report().isDone(), 20 * 40); if (!sim.report().isDone() || sim.report().isCompletedExceptionally()) return unknown("the simulator did not finish");
			SimRun.Report r = sim.report().join(); if (!r.judged()) return unknown(r.why()); Verify.Result v = Verify.compare(now, r.moves(), r.ticks(), seen, secs * 20L);
			String other = v.ok() == Boolean.FALSE ? Verify.outside(design, r.mobs()) : ""; if (!other.isEmpty()) return unknown(other + ". Seen: " + v.says()); return new Parts(v.ok(), (v.ok() == null ? "cannot judge: " : v.ok() ? "moves as designed: " : "does not move as designed: ") + v.says());
		} catch (IllegalArgumentException e) { return unknown(e.getMessage()); }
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
	/** What the material of one more would cost by these prices for one (0: none seen), written down with the measurement. Nothing when most of it has no price. */
	static void cost(Printer.Job j, Placement p, java.util.function.ToDoubleFunction<String> price) {
		Measured.Entry e = book().get(key(p)); if (e == null) return;
		Map<Item, Integer> m = new HashMap<>(); int n = 0, all = 0, known = 0; double sum = 0;
		for (var s : p.world.values()) { if ((++n & 1023) == 0) j.breathe(); Tally.count(m, Blocks.AIR.defaultBlockState(), s); }
		for (var x : m.entrySet()) { all += x.getValue(); double each = price.applyAsDouble(BlueprintAccounting.id(x.getKey())); if (each > 0) { known += x.getValue(); sum += each * x.getValue(); } }
		e.cost = all > 0 && known >= .9 * all ? sum * all / known : 0;
		try { book().put(e); } catch (IOException x) { BlueprintMod.LOG.warn("farm result not kept: {}", x.getMessage()); }
	}
	/** All farms measured in this world, one line each, the latest first. */
	static List<String> known() {
		return book().all().stream().sorted(Comparator.comparingLong((Measured.Entry e) -> -e.at)).map(e -> e.farm + ": " + e.text).toList();
	}
	/** From the last measurement of this farm and the sales in the book. cost: money for one more module, NaN for what was worked out from the prices, if that is known. away: hours between two visits. Needs no job. */
	static Scale.Answer scale(Placement p, String item, double cost, double away) {
		Measured.Entry e = p == null ? null : book().get(key(p)); long now = System.currentTimeMillis(); String what = item == null || item.isEmpty() ? e == null ? "" : e.item : item; Scale.Sold s = Scale.sold(Mind.ledger.all(), what, now - 7 * 86_400_000L, now);
		Scale.Answer a = Scale.next(new Scale.Facts(e == null ? 0 : e.perHour, e == null ? 0 : e.used, e == null ? 0 : e.room, s.perHour(), s.price(), s.sales(), Double.isNaN(cost) && e != null && e.cost > 0 ? e.cost : cost, away));
		Payback.Result r = payback(p, what, cost, away);
		return r.known() ? new Scale.Answer(a.next(), a.text() + ". By what was really sold, " + r.text(), a.hoursUntilFull(), a.payback()) : a;
	}
	/** When this farm has brought in what one like it costs, by its last measurement and what was really sold. The same numbers as for scale(). */
	static Payback.Result payback(Placement p, String item, double cost, double away) {
		Measured.Entry e = p == null ? null : book().get(key(p));
		if (e == null) return Payback.UNKNOWN;
		long now = System.currentTimeMillis();
		String what = item == null || item.isEmpty() ? e.item : item;
		Scale.Sold s = Scale.sold(Mind.ledger.all(), what, now - 7 * 86_400_000L, now);
		var placing = Mind.meter.guess("place", "");
		double build = placing == null ? 0 : placing.seconds(p.visible.size());
		return Payback.of(new Payback.Seen(Double.isNaN(cost) && e.cost > 0 ? e.cost : cost, build, e.perHour, e.seconds, s.perHour(), s.price(), s.sales(), e.room, away, Workflow.hourValue()));
	}
}
