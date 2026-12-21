package blueprint.mod;

import blueprint.mod.api.BlueprintApi;
import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.plan.Restore;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** The loaded blueprint: comparing it with the world, moving it, building it. */
final class ApiBlueprint implements BlueprintApi {
	private static final int MOST = 65_536;
	private final ApiContext c;
	ApiBlueprint(ApiContext c) { this.c = c; }

	private static Placement plan() { return BlueprintMod.placement; }

	// ---- reading ----
	@Override public List<String> files() { c.check(); return BlueprintMod.files().stream().map(f -> f.getFileName().toString()).toList(); }
	@Override public BlueprintView loaded() {
		c.check();
		Placement p = plan();
		if (p == null) return null;
		int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE};
		for (BlockPos b : p.world.keySet()) { lo[0] = Math.min(lo[0], b.getX()); lo[1] = Math.min(lo[1], b.getZ()); hi[0] = Math.max(hi[0], b.getX()); hi[1] = Math.max(hi[1], b.getZ()); }
		return new BlueprintView(p.file.getFileName().toString(), p.bp.name, p.bp.format, ApiKit.pos(p.origin), p.rotation.ordinal(), axis(p.mirror), p.layers.name().toLowerCase(Locale.ROOT), p.layer, p.visible.size(),
			new Position(lo[0], p.minY, lo[1]), new Position(hi[0], p.maxY, hi[1]), p.bp.regions, p.bp.warnings);
	}
	@Override public Map<String, Integer> materials() {
		c.player();
		Placement p = plan();
		if (p == null) return Map.of();
		if (c.j != null) return Collections.unmodifiableMap(Tally.of(c.j, p));
		return Collections.unmodifiableMap(needed(c.mc));
	}
	/** Never null: when there is nothing to go by yet, or only an old count, it is counted at once. */
	static Map<String, Integer> needed(net.minecraft.client.Minecraft mc) {
		Placement p = plan();
		var had = need(mc);
		if (had != null && (p == null || mc.level == null || p.visible.size() <= Tasks.SMALL || need.age() <= 4 * every(p) + 200)) return had;
		var t = new Tally(mc.level, List.of(new Tally.Part("", p, null, null)));
		while (!t.step(1_000_000_000L)) { }
		need.put(name(mc, p), t.result());
		return t.result().getOrDefault("", Map.of());
	}
	/** Blocks were placed or broken: the count is no good any more. */
	static void changed() { need.forget(); }
	private static final Tally.Kept need = new Tally.Kept();
	private static long needAsked = -9999;
	static String name(net.minecraft.client.Minecraft mc, Placement p) { return System.identityHashCode(mc.level) + "/" + System.identityHashCode(p) + "/" + p.version; }
	/** Ticks after which it is looked at anew: once a second, less often when it is large. */
	static long every(Placement p) { return Math.max(20, p.visible.size() / 1000); }
	/** What the loaded blueprint still needs, on the game's thread. Null: a large one that is being counted (see count). */
	static Map<String, Integer> need(net.minecraft.client.Minecraft mc) {
		Placement p = plan();
		if (p == null || mc.level == null) return Map.of();
		needAsked = Mind.now();
		String name = name(mc, p);
		if (p.visible.size() <= Tasks.SMALL && (need.get(name) == null || need.age() >= every(p))) need.work(name, 0, () -> new Tally(mc.level, List.of(new Tally.Part("", p, null, null))), 1_000_000_000L);
		var had = need.get(name);
		return had == null ? null : had.getOrDefault("", Map.of());
	}
	/** Every tick a slice, for a minute after somebody asked. */
	static void count(net.minecraft.client.Minecraft mc) {
		Placement p = plan();
		if (p == null || mc.level == null || p.visible.size() <= Tasks.SMALL || Mind.now() - needAsked > 1200) return;
		need.work(name(mc, p), every(p), () -> new Tally(mc.level, List.of(new Tally.Part("", p, null, null))), 1_500_000);
	}
	@Override public Map<String, Integer> lacking() { return Map.copyOf(BlueprintAccounting.deficits(materials(), BlueprintAccounting.bag(c.mc), Map.of())); }

	/** The comparison goes through every block of the blueprint: made once a second at most (less often for a large one), for all who ask. */
	private static EnumMap<Placement.Diff, List<BlockPos>> found;
	private static Placement foundFor;
	private static int foundVersion;
	private static long foundAt;
	private EnumMap<Placement.Diff, List<BlockPos>> compare() {
		c.player();
		Placement p = plan();
		if (p == null) return null;
		if (found == null || foundFor != p || foundVersion != p.version || Mind.now() - foundAt >= every(p)) {
			found = p.verify(c.mc.level);
			foundFor = p;
			foundVersion = p.version;
			foundAt = Mind.now();
		}
		return found;
	}
	@Override public ProgressView progress() {
		var m = compare();
		if (m == null) return new ProgressView(0, 0, 0, 0, 0, 0, 0);
		return new ProgressView(plan().visible.size(), m.get(Placement.Diff.CORRECT).size(), m.get(Placement.Diff.MISSING).size(), m.get(Placement.Diff.WRONG).size(), m.get(Placement.Diff.STATE).size(), m.get(Placement.Diff.EXTRA).size(), m.get(Placement.Diff.UNVERIFIED).size());
	}
	private List<CellView> cells(int most, Placement.Diff... kinds) {
		ApiKit.in(most, 1, MOST, "most");
		var m = compare();
		List<CellView> l = new ArrayList<>();
		if (m != null) for (Placement.Diff d : kinds) for (BlockPos p : m.get(d)) {
			if (l.size() >= most) return List.copyOf(l);
			l.add(new CellView(ApiKit.pos(p), ApiKit.state(plan().visible.get(p)), ApiKit.state(c.mc.level.getBlockState(p))));
		}
		return List.copyOf(l);
	}
	@Override public List<CellView> missing(int most) { return cells(most, Placement.Diff.MISSING); }
	@Override public List<CellView> wrong(int most) { return cells(most, Placement.Diff.WRONG, Placement.Diff.STATE); }
	@Override public String wantedAt(Position p) { c.check(); BlockState s = plan() == null ? null : plan().visible.get(ApiKit.at(p)); return s == null ? null : ApiKit.state(s); }
	@Override public double estimateSeconds() { ProgressView v = progress(); return seconds(v.missing() + 2 * v.wrong() + v.settings()); }
	/** Before anything was measured: about .45 s a block, what the last large test build took. */
	static double seconds(int blocks) { return blocks == 0 ? 0 : Mind.meter.seconds("place", "", blocks, blocks * .45); }
	@Override public Result checkSite(int referenceY) {
		c.player();
		SiteCheck.Result r = SiteCheck.check(c.mc, plan(), ApiKit.in(referenceY, -2048, 2048, "referenceY"));
		return new Result(r.ok(), 0, r.why());
	}

	// ---- recordings ----
	private static volatile Map<String, Demonstration.Pattern> patterns = Map.of();
	private static CompletableFuture<?> reading;
	private static long readAt = -1;
	@Override public List<String> recordings() {
		c.check();
		if ((reading == null || reading.isDone()) && (readAt < 0 || Mind.now() - readAt > 200)) {
			readAt = Mind.now();
			Path folder = BlueprintMod.dir.resolveSibling("runcoach");
			reading = CompletableFuture.runAsync(() -> {
				if (!Files.isDirectory(folder)) return;
				try (var dirs = Files.list(folder)) {
					var run = dirs.filter(p -> p.getFileName().toString().matches("[0-9]+") && Files.isRegularFile(p.resolve("profile-1.json"))).max(Comparator.comparing(Path::toString));
					if (run.isEmpty()) return;
					Map<String, Demonstration.Pattern> m = new LinkedHashMap<>();
					for (var q : Demonstration.read(run.get())) m.put(q.name(), q);
					patterns = Collections.unmodifiableMap(m);
				} catch (Exception e) { BlueprintMod.LOG.warn("recordings for plugins", e); }
			});
		}
		return List.copyOf(patterns.keySet());
	}

	// ---- moving it ----
	/** While something is being built its plan stands still. An errand without a blueprint may change it. */
	private String fixed() {
		c.player();
		return (c.j != null ? c.j.pl != null : BlueprintMod.printer.on()) ? "something is being built or done" : c.stopped();
	}
	private Result put(Path f, Position origin) {
		String no = fixed();
		if (no != null) return ApiKit.no(no);
		try {
			BlockPos o = origin == null ? c.mc.player.blockPosition().relative(c.mc.player.getDirection(), 3) : ApiKit.at(origin);
			Placement p = new Placement(Formats.read(f), f, o);
			BlueprintMod.placement = p;
			BlueprintMod.saveWork();
			return ApiKit.ok(p.visible.size(), String.join(", ", p.bp.warnings));
		} catch (Exception e) { return ApiKit.no("cannot read " + f.getFileName() + ": " + e.getMessage()); }
	}
	@Override public Result load(String file, Position origin) {
		if (!files().contains(file)) return ApiKit.no("no such file in the blueprints folder: " + file);
		return put(BlueprintMod.dir.resolve(file), origin);
	}
	@Override public Result loadRecording(String name, int repeats, Position origin) {
		if (!Set.of(1, 2, 4, 8).contains(repeats)) throw new IllegalArgumentException("repeats must be 1, 2, 4 or 8, not " + repeats);
		recordings();
		var q = patterns.get(name);
		String no = q == null ? "no such recording: " + name : fixed();
		if (no != null) return ApiKit.no(no);
		try { return put(Demonstration.export(q, repeats, BlueprintMod.dir), origin); }
		catch (Exception e) { return ApiKit.no("cannot use it: " + e.getMessage()); }
	}
	private Result change(java.util.function.Consumer<Placement> how) {
		String no = plan() == null ? "no blueprint is loaded" : fixed();
		if (no != null) return ApiKit.no(no);
		how.accept(plan());
		plan().update();
		BlueprintMod.saveWork();
		return ApiKit.ok(plan().visible.size(), "");
	}
	@Override public Result moveTo(Position origin) { BlockPos o = ApiKit.at(origin); return change(p -> p.origin = o); }
	private static String axis(Mirror m) { return m == Mirror.NONE ? "none" : m == Mirror.FRONT_BACK ? "x" : "z"; }
	private static Mirror mirrored(String axis) {
		return switch (axis == null ? "none" : axis.toLowerCase(Locale.ROOT)) { case "none" -> Mirror.NONE; case "x" -> Mirror.FRONT_BACK; case "z" -> Mirror.LEFT_RIGHT; default -> throw new IllegalArgumentException("none, x or z, not " + axis); };
	}
	@Override public List<SiteView> compareSites(int radius, int most) {
		Printer.Job j = c.act();
		ApiKit.in(radius, 0, 96, "radius");
		ApiKit.in(most, 1, 32, "most");
		if (plan() == null) return List.of();
		return Plot.options(j, plan(), radius, most).stream().map(o -> new SiteView(ApiKit.pos(o.origin()), o.rotation().ordinal(), axis(o.mirror()), o.seconds(), o.why(), o.warning(), o.present())).toList();
	}
	@Override public Result useSite(SiteView site) {
		if (site == null) throw new IllegalArgumentException("a site is missing");
		var to = new Plot.Option(ApiKit.at(site.origin()), Rotation.values()[ApiKit.in(site.rotation(), 0, 3, "rotation")], mirrored(site.mirror()), site.seconds(), site.why(), site.warning(), site.present(), null);
		String no = plan() == null ? "no blueprint is loaded" : fixed();
		if (no == null) no = Plot.apply(plan(), to);
		return no != null ? ApiKit.no(no) : ApiKit.ok(plan().visible.size(), "");
	}
	@Override public Result rotate(int quarterTurns) {
		int n = Math.floorMod(quarterTurns, 4);
		return change(p -> { for (int i = 0; i < n; i++) p.rotation = p.rotation.getRotated(Rotation.CLOCKWISE_90); });
	}
	@Override public Result mirror(String axis) {
		Mirror m = mirrored(axis);
		return change(p -> p.mirror = m);
	}
	@Override public Result layers(String mode, int layer) {
		Placement.Layers m;
		try { m = Placement.Layers.valueOf(String.valueOf(mode).toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("all, up_to or only, not " + mode); }
		int n = ApiKit.in(layer, 0, 4096, "layer");
		return change(p -> { p.layers = m; p.layer = n; });
	}
	@Override public Result area(Position first, Position second) {
		if (first == null != (second == null)) throw new IllegalArgumentException("two positions, or none");
		BlockPos a = first == null ? null : ApiKit.at(first), b = second == null ? null : ApiKit.at(second);
		return change(p -> { p.partA = a; p.partB = b; });
	}

	// ---- building ----
	@Override public boolean canBuild() { c.check(); return c.j != null && c.j.pl != null; }
	@Override public Result build(boolean gather) {
		Printer.Job j = c.act();
		if (j.pl == null) return ApiKit.no("this errand has no blueprint: start it with runBuildErrand");
		int before = j.pr().placed;
		String end;
		if (gather) {
			var seen = Planner.seen;
			boolean alive = j.survival.active;
			Planner.seen = j.sight::knows;
			j.survival.active = true;
			try { end = j.survival.run(); }
			finally { j.survival.active = alive; if (!j.dead) Planner.seen = seen; }
		} else {
			end = j.construct(); // walks there first, and keeps the stairs and the way out of a build that was begun
		}
		j.releaseAll();
		return new Result(end.startsWith("complete") || end.startsWith("Planted "), j.pr().placed - before, end);
	}
	private Repair.Bill bill(Printer.Job j, boolean extras) { return Repair.bill(j.level, plan(), extras, s -> j.mc.player.isCreative() || !s.requiresCorrectToolForDrops() || j.miner.pick.tool(s) >= 0, j::breathe); }
	@Override public DamageView damage(boolean extras) {
		Printer.Job j = c.act();
		if (plan() == null) return new DamageView(0, 0, 0, 0, 0, Map.of(), Map.of());
		var b = bill(j, extras);
		Map<String, Integer> needs = new LinkedHashMap<>();
		b.needs().forEach((i, n) -> needs.merge(ApiKit.id(i), n, Integer::sum));
		return new DamageView(b.count(Restore.Fix.PLACE), b.count(Restore.Fix.SET), b.count(Restore.Fix.REPLACE), b.count(Restore.Fix.CLEAR), b.count(Restore.Fix.UNSEEN), b.left(), needs);
	}
	@Override public Result repair(boolean extras) {
		Printer.Job j = c.act();
		j.repair = true;
		j.extras = extras;
		try { return build(false); } finally { j.repair = j.extras = false; }
	}
	@Override public Result prepareGround() {
		Printer.Job j = c.act();
		Placement p = plan();
		if (p == null) return ApiKit.no("no blueprint is loaded");
		if (j.home == null) j.home = j.feet();
		List<BlockPos> cells = new ArrayList<>();
		int n = 0;
		for (var e : p.visible.entrySet()) { // what already stands right is not ground in the way; the rest is Excavate's to judge
			if ((++n & 4095) == 0) j.breathe();
			BlockPos b = e.getKey();
			if (!j.level.hasChunkAt(b)) continue;
			BlockState s = j.level.getBlockState(b), w = Placement.buildable(e.getValue());
			if (!s.isAir() && (w == null || !Placement.done(s, w) && !Steps.same(s, w) && !Steps.till(s, w) && !s.canBeReplaced() && !Steps.canGrow(s, w))) cells.add(b);
		}
		for (BlockPos b : p.air) if (!p.visible.containsKey(b) && j.level.hasChunkAt(b) && !j.level.getBlockState(b).isAir()) cells.add(b);
		if (cells.isEmpty()) return ApiKit.ok(0, "nothing in the way");
		Excavate x = new Excavate(j);
		int dug = x.ground(cells, "ground in the way of the build");
		StringJoiner why = new StringJoiner(", ");
		x.left.forEach((w, k) -> why.add(k + " " + w));
		return new Result(dug >= cells.size(), dug, why.toString());
	}
}
