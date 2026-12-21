package blueprint.mod;

import blueprint.mod.api.BlocksApi;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.run.Latency;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Hands on the world. What may be broken is decided by the same rules as for the mod's own digging (Excavate, Gather), plus the loaded blueprint and the supply chests. */
final class ApiBlocks implements BlocksApi {
	private final ApiContext c;
	ApiBlocks(ApiContext c) { this.c = c; }

	/** What plugins put down in this world during this session: only these made blocks may be taken away again. */
	private static final Set<BlockPos> own = new HashSet<>();
	private static Object ownIn;
	static Set<BlockPos> own(Object level) { if (ownIn != level) { ownIn = level; own.clear(); } return own; }

	// ---- what may go ----
	private String keep(Printer.Job j, BlockPos p) {
		if (!j.level.hasChunkAt(p)) return "not loaded";
		if (!j.sight.knows(p) && j.miner.pick.see(p) == null) return "not seen yet";
		BlockState s = j.level.getBlockState(p);
		if (s.isAir()) return null;
		if (Supply.marked(j.mc, j.pr().supplies, p) != null) return "a supply chest";
		if (stands(j, p, s)) return "part of the blueprint, and it stands as it should";
		if (p.equals(j.feet().below())) return "the character stands on it";
		if (own(j.level).contains(p) && j.level.getBlockEntity(p) == null) return null;
		return new Excavate(j).leave(p, s);
	}
	private static boolean stands(Printer.Job j, BlockPos p, BlockState s) {
		Placement b = BlueprintMod.placement;
		BlockState w = b == null ? null : b.visible.get(p);
		return w != null && Placement.done(s, w);
	}
	@Override public String mayBreak(Position p) {
		Printer.Job j = c.act();
		BlockPos b = ApiKit.at(p);
		String no = keep(j, b);
		return no != null || j.level.getBlockState(b).isAir() ? no : new Excavate(j).hazard(b);
	}
	private static String left(Excavate x) { StringJoiner s = new StringJoiner(", "); x.left.forEach((why, n) -> s.add(n + " " + why)); return s.toString(); }

	// ---- breaking ----
	@Override public Result breakBlock(Position p) { return breakBlock(c.act(), ApiKit.at(p)); }
	private Result breakBlock(Printer.Job j, BlockPos b) {
		String no = keep(j, b);
		if (no != null) return ApiKit.no(no);
		if (j.level.getBlockState(b).isAir()) return ApiKit.ok(0, "nothing there");
		if (j.miner.pick.see(b) == null && !j.gather.aim(b)) return ApiKit.no("no place to break it from");
		j.stopped(3);
		Excavate x = new Excavate(j);
		boolean ok = x.cut(b);
		if (ok) own(j.level).remove(b);
		String why = left(x);
		return ok ? ApiKit.ok(1, why) : ApiKit.no(why.isEmpty() ? j.miner.pick.why : why);
	}
	@Override public Result breakAll(List<Position> cells) { return breakAll(c.act(), ApiKit.at(cells, 4096)); }
	private Result breakAll(Printer.Job j, Collection<BlockPos> cells) {
		if (j.home == null) j.home = j.feet();
		Map<String, Integer> kept = new TreeMap<>();
		List<BlockPos> ground = new ArrayList<>(), mine = new ArrayList<>();
		int asked = 0;
		for (BlockPos p : new LinkedHashSet<>(cells)) {
			if (j.level.hasChunkAt(p) && j.level.getBlockState(p).isAir()) continue;
			asked++;
			String no = keep(j, p);
			if (no != null) kept.merge(no, 1, Integer::sum);
			else if (own(j.level).contains(p)) mine.add(p);
			else ground.add(p);
		}
		int n = 0;
		for (BlockPos p : mine) if (breakBlock(j, p).ok()) n++;
		if (!ground.isEmpty()) {
			Excavate x = new Excavate(j);
			n += x.ground(ground, "a plugin's blocks");
			x.left.forEach((why, k) -> kept.merge(why, k, Integer::sum));
		}
		StringJoiner why = new StringJoiner(", ");
		kept.forEach((w, k) -> why.add(k + " " + w));
		return new Result(n >= asked, n, why.toString());
	}
	@Override public Result breakReachable(Set<String> ids, int most) {
		Printer.Job j = c.act();
		ApiKit.in(most, 1, 256, "most");
		Set<Block> kinds = ApiKit.blocks(ids);
		List<BlockPos> l = j.sight.near(j.feet(), (int) Math.ceil(Planner.REACH) + 1, kinds.isEmpty() ? b -> true : kinds::contains);
		l.removeIf(p -> keep(j, p) != null || j.miner.pick.see(p) == null);
		Vec3 eye = j.mc.player.getEyePosition();
		l.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
		if (l.isEmpty()) return ApiKit.no("nothing in reach that may be broken");
		return breakAll(j, l.size() > most ? l.subList(0, most) : l);
	}
	@Override public Result excavate(Position first, Position second) {
		Printer.Job j = c.act();
		BlockPos a = ApiKit.at(first), b = ApiKit.at(second);
		Placement plan = BlueprintMod.placement;
		BlockPos lo = BlockPos.min(a, b), hi = BlockPos.max(a, b), size = hi.subtract(lo);
		if (Math.max(size.getX(), Math.max(size.getY(), size.getZ())) >= Excavate.SIDE) return ApiKit.no("the box is too large, at most " + Excavate.SIDE + " blocks a side");
		if (plan != null) for (BlockPos p : BlockPos.betweenClosed(lo, hi)) if (j.level.hasChunkAt(p) && stands(j, p, j.level.getBlockState(p))) return ApiKit.no("the box holds a finished part of the blueprint, at " + p.toShortString());
		for (BlockPos p : j.pr().supplies) if (p.getX() >= lo.getX() && p.getX() <= hi.getX() && p.getY() >= lo.getY() && p.getY() <= hi.getY() && p.getZ() >= lo.getZ() && p.getZ() <= hi.getZ()) return ApiKit.no("the box holds a supply chest, at " + p.toShortString());
		if (j.home == null) j.home = j.feet();
		Excavate x = new Excavate(j);
		String end = x.box(a, b);
		return new Result(x.cleared(), x.dug.size(), end);
	}
	@Override public Result quarryMarked() {
		Printer.Job j = c.act();
		if (!Gather.ready()) return ApiKit.no("the player has not marked a quarry of at most 4096 blocks");
		int before = standing(j);
		String end = j.gather.clear();
		int now = standing(j);
		return new Result(now == 0, Math.max(0, before - now), end);
	}
	private static int standing(Printer.Job j) {
		int n = 0;
		for (BlockPos p : BlockPos.betweenClosed(BlockPos.min(Gather.a, Gather.b), BlockPos.max(Gather.a, Gather.b))) if (!j.level.hasChunkAt(p) || !j.level.getBlockState(p).isAir()) n++;
		return n;
	}
	@Override public Result mineVein(Position ore, int most) {
		Printer.Job j = c.act();
		BlockPos at = ApiKit.at(ore);
		ApiKit.in(most, 1, 128, "most");
		Ore kind = j.sight.get(at) == null ? null : Ore.of(j.sight.get(at));
		if (kind == null) return ApiKit.no("no ore was seen there");
		Set<BlockPos> vein = new HashSet<>(Set.of(at)), tried = new HashSet<>();
		int n = 0;
		String why = "";
		while (n < most) { // what a broken block uncovers belongs to the vein as well
			for (boolean more = true; more; ) {
				more = false;
				for (BlockPos p : List.copyOf(vein)) for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
					BlockState s = j.sight.get(q);
					if (s != null && Ore.of(s) == kind) more |= vein.add(q.immutable());
				}
			}
			List<BlockPos> next = new ArrayList<>();
			for (BlockPos p : vein) if (!tried.contains(p) && next.size() < most - n && !j.level.getBlockState(p).isAir()) next.add(p);
			if (next.isEmpty()) break;
			tried.addAll(next);
			Result r = breakAll(j, next);
			n += r.count();
			if (!r.why().isEmpty()) why = r.why();
		}
		return new Result(n > 0, n, why);
	}
	@Override public Result chopTree(Position log) {
		Printer.Job j = c.act();
		BlockPos at = ApiKit.at(log);
		if (j.home == null) j.home = j.feet();
		return c.knowing(true, () -> {
			BlockState s = j.sight.get(at);
			if (s == null || !s.is(BlockTags.LOGS)) return ApiKit.no("no log was seen there");
			if (!j.survival.tree(at) || j.gather.made(at)) return ApiKit.no("it does not look like a wild tree");
			Set<BlockPos> trunk = new LinkedHashSet<>(Set.of(at));
			for (boolean more = true; more && trunk.size() < 128; ) {
				more = false;
				for (BlockPos p : List.copyOf(trunk)) for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 1, 1))) {
					BlockState t = j.sight.get(q);
					if (t != null && t.is(BlockTags.LOGS)) more |= trunk.add(q.immutable());
				}
			}
			List<BlockPos> order = new ArrayList<>(trunk);
			order.sort(Comparator.naturalOrder());
			order.sort(Comparator.comparingInt(BlockPos::getY));
			j.survival.trees.addAll(order);
			int n = 0;
			for (BlockPos p : order) {
				if (keep(j, p) != null || j.gather.made(p) || j.level.getBlockState(p).isAir()) continue;
				if (j.gather.dig(p, false) || j.gather.approach(p) && j.gather.dig(p, false)) n++;
			}
			return new Result(n == order.size(), n, n == order.size() ? "" : order.size() - n + " logs out of reach");
		});
	}
	@Override public List<Position> sources(String item, int most) {
		ApiKit.in(most, 1, 256, "most");
		boolean logs = "logs".equalsIgnoreCase(item);
		Item it = logs ? null : ApiKit.item(item);
		List<BlockPos> l = c.knowing(true, () -> c.j.gather.candidates(it, logs));
		return ApiKit.pos(l.size() > most ? l.subList(0, most) : l);
	}
	@Override public boolean collectDrops(Position near) { return c.act().gather.collect(ApiKit.at(near)); }
	private BlockState known(BlockPos p) { BlockState s = c.sight().get(p); if (s == null) throw new IllegalArgumentException("that block was not seen yet: " + p.toShortString()); return s; }
	@Override public ItemView bestTool(Position p) {
		BlockState s = known(ApiKit.at(p));
		Printer.Job j = c.act();
		int i = j.miner.pick.tool(s);
		return i < 0 ? null : ApiKit.view(i, j.bag().get(i));
	}
	@Override public int breakTicks(Position p) {
		BlockState s = known(ApiKit.at(p));
		Printer.Job j = c.act();
		int i = j.miner.pick.tool(s), t = i < 0 ? 1 << 20 : j.miner.pick.ticks(j.bag().get(i), s);
		return t >= 1 << 20 ? -1 : t;
	}

	// ---- placing ----
	private String mayPlace(Printer.Job j, BlockPos p, BlockState w) {
		if (!j.level.hasChunkAt(p)) return "not loaded";
		if (w.isAir()) return "air is not placed: break the block";
		if (w.getBlock() instanceof LiquidBlock) return "use pour for water and lava";
		if (Placement.buildable(w) == null || Steps.unsupported(w)) return "this block cannot be placed by hand";
		BlockState now = j.level.getBlockState(p);
		if (!now.canBeReplaced()) return "there is " + ApiKit.state(now);
		Placement b = BlueprintMod.placement;
		BlockState plan = b == null ? null : b.visible.get(p);
		if (plan != null && !Steps.same(plan, w)) return "the blueprint wants " + ApiKit.state(plan) + " there";
		Item it = Steps.item(w);
		int have = j.count(it);
		if (have == 0) return "no " + ApiKit.id(it) + " in the bag";
		if (!j.mc.player.isCreative() && Mind.reserve.free(c.owner(), ApiKit.id(it), have) < Placement.count(w)) return "the " + ApiKit.id(it) + " in the bag is held for another job";
		return null;
	}
	private Result place(Printer.Job j, BlockPos p, BlockState w) {
		if (j.level.hasChunkAt(p) && Steps.same(j.level.getBlockState(p), w)) return ApiKit.ok(0, "it stands there already");
		String no = mayPlace(j, p, w);
		if (no != null) return ApiKit.no(no);
		j.home = j.feet(); // the way back it keeps open
		boolean ok = j.place(p, w, false);
		j.releaseAll();
		if (!ok) return ApiKit.no(switch (j.last) { case "item" -> "the item is gone"; case "reach" -> "no place to stand where a click gives this"; case "walk" -> "could not walk to the spot"; case "server" -> "the server did not confirm it"; default -> "the click would give another result"; });
		own(j.level).add(p.immutable());
		j.sight.touch(p);
		Mind.reserve.used(c.owner(), ApiKit.id(Steps.item(w)), Placement.count(w));
		return ApiKit.ok(1, "");
	}
	@Override public Result place(Position p, String state) { return place(c.act(), ApiKit.at(p), ApiKit.state(state)); }
	@Override public Result placeAll(List<Placed> blocks) {
		Printer.Job j = c.act();
		Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
		for (Placed q : ApiKit.most(blocks, 512, "blocks")) todo.put(ApiKit.at(q.at()), ApiKit.state(q.state())); // everything is read before anything is placed
		int n = 0;
		String why = "";
		for (int pass = 0; pass < 2 && !todo.isEmpty(); pass++) for (var it = todo.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			Result r = place(j, e.getKey(), e.getValue());
			if (r.ok()) { n += r.count(); it.remove(); } else why = e.getKey().toShortString() + ": " + r.why();
			j.breathe();
		}
		return new Result(todo.isEmpty(), n, todo.isEmpty() ? "" : todo.size() + " left, " + why);
	}
	@Override public Result placeTemporary(Position p) {
		Printer.Job j = c.act();
		BlockPos b = ApiKit.at(p);
		BlockState dirt = Printer.HELPER.defaultBlockState();
		if (!j.level.hasChunkAt(b) || !j.level.getBlockState(b).canBeReplaced()) return ApiKit.no("something is there");
		if (j.count(Printer.HELPER.asItem()) == 0) return ApiKit.no("no dirt in the bag");
		j.home = j.feet();
		j.pr().temporary.add(b); // on disk before the click, so that a crash cannot leave it behind
		BlueprintMod.saveWork();
		boolean ok = j.place(b, dirt, false);
		j.releaseAll();
		if (!ok && j.level.getBlockState(b).isAir()) { j.pr().temporary.remove(b); BlueprintMod.saveWork(); }
		return ok ? ApiKit.ok(1, "") : ApiKit.no("could not place it: " + j.last);
	}
	@Override public Result removeTemporary() {
		Printer.Job j = c.act();
		int before = j.pr().temporary.size();
		if (j.home == null) j.home = j.feet();
		boolean ok = j.cleanup(List.copyOf(j.pr().temporary));
		j.releaseAll();
		return new Result(ok, before - j.pr().temporary.size(), ok ? "" : j.pr().temporary.size() + " are left");
	}

	// ---- clicking ----
	private static final Set<String> SWITCHES = Set.of("powered", "open", "delay", "mode", "note");
	/** Blocks that change by a bare click and open no menu. */
	private static boolean switches(Printer.Job j, BlockPos p, BlockState s) {
		if (!Steps.opens(s) || j.level.getBlockEntity(p) != null && !ApiKit.id(s.getBlock()).equals("minecraft:comparator")) return false;
		for (var q : s.getProperties()) if (SWITCHES.contains(q.getName())) return true;
		return false;
	}
	/** Upright, with the crosshair on it. */
	private static boolean ready(Printer.Job j, BlockPos p) {
		if (!j.gather.aim(p)) return false;
		j.release(j.mc.options.keyShift);
		j.crouched(false, 3);
		return j.gather.hit(p) || j.gather.aim(p) && j.gather.hit(p);
	}
	@Override public Result interact(Position at) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(at);
		if (!j.level.hasChunkAt(p)) return ApiKit.no("not loaded");
		BlockState s = j.level.getBlockState(p);
		if (!switches(j, p, s)) return ApiKit.no(ApiKit.id(s.getBlock()) + " is not a switch, door or the like");
		if (!ready(j, p)) return ApiKit.no("cannot reach it");
		j.pr().clicks++;
		j.click(j.mc.options.keyUse);
		boolean ok = j.until(() -> j.level.getBlockState(p) != s && !j.pending(p), Mind.patience(Latency.Kind.PLACE, 10));
		j.sight.touch(p);
		return ok ? ApiKit.ok(1, ApiKit.state(j.level.getBlockState(p))) : ApiKit.no("nothing changed");
	}
	@Override public Result tune(Position at, String state) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(at);
		BlockState w = ApiKit.state(state);
		if (!j.level.hasChunkAt(p) || j.level.getBlockState(p).getBlock() != w.getBlock()) return ApiKit.no("another block stands there");
		if (Steps.wet(w) != Steps.wet(j.level.getBlockState(p))) return ApiKit.no("water in a block is not a setting");
		if (!switches(j, p, w)) return ApiKit.no("nothing to set on " + ApiKit.id(w.getBlock()));
		j.home = j.feet();
		boolean ok = j.tune(p, w);
		j.releaseAll();
		j.sight.touch(p);
		return ok ? ApiKit.ok(1, ApiKit.state(j.level.getBlockState(p))) : ApiKit.no("could not set it");
	}
	/** As the Printer pours for a blueprint: crouched, on a face that looks into the cell, and only where nothing runs out. */
	@Override public Result pour(Position at, String fluid) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(at);
		BlockState w = switch (fluid == null ? "" : fluid.toLowerCase(Locale.ROOT)) { case "water" -> Blocks.WATER.defaultBlockState(); case "lava" -> Blocks.LAVA.defaultBlockState(); default -> throw new IllegalArgumentException("water or lava, not " + fluid); };
		Item full = Steps.bucket(w);
		if (!j.level.hasChunkAt(p)) return ApiKit.no("not loaded");
		if (Steps.source(j.level.getBlockState(p))) return ApiKit.no("there is a source already");
		if (!j.level.getBlockState(p).canBeReplaced()) return ApiKit.no("something is there");
		Placement b = BlueprintMod.placement;
		BlockState plan = b == null ? null : b.visible.get(p);
		if (plan != null && plan.getBlock() != w.getBlock()) return ApiKit.no("the blueprint wants " + ApiKit.state(plan) + " there");
		if (Steps.run(j.level, p, w, Map.of(p, w)).leak() != null) return ApiKit.no("it would run out there: close the sides and the floor first");
		if (j.count(full) == 0) return ApiKit.no("no " + ApiKit.id(full) + " in the bag");
		if (Mind.reserve.free(c.owner(), ApiKit.id(full), j.count(full)) < 1) return ApiKit.no("the bucket is held for another job");
		j.home = j.feet();
		Planner.Flood now = j.around(j.feet(), null, p);
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos q : now.prev.keySet()) if (q.distSqr(p) < 36 && !q.equals(p) && Planner.standable(j.level, q)) cells.add(q);
		cells.sort(Comparator.comparingInt(now.cost::get));
		Planner.Click spot = null;
		for (BlockPos q : cells) {
			j.breathe();
			spot = Planner.pourFrom(j.level, j.mc.player, p, w, q, Planner.eye(j.level, q, 0), Planner.PLAN_REACH);
			if (spot != null) break;
		}
		if (spot == null) return ApiKit.no("no safe place to pour it from");
		if (!j.walk(spot.stance(), now) || !j.select(full)) return ApiKit.no("could not get to the spot with the bucket");
		try {
			j.hold(j.mc.options.keyShift);
			j.crouched(true, 2);
			j.stopped(6);
			Planner.Click aim = Planner.pourFrom(j.level, j.mc.player, p, w, j.feet(), j.mc.player.getEyePosition(), Planner.REACH);
			if (aim == null) return ApiKit.no("no clear view from the spot");
			j.turn(aim.yaw(), aim.pitch(), 60, .12);
			if (!j.aimed(h -> h.getBlockPos().relative(h.getDirection()).equals(p), 3)) return ApiKit.no("the crosshair was blocked");
			j.pr().clicks++;
			j.click(j.mc.options.keyUse);
			boolean ok = j.until(() -> !j.pending(p) && Steps.source(j.level.getBlockState(p)), 40);
			j.sight.touch(p);
			return ok ? ApiKit.ok(1, "") : ApiKit.no("the bucket did not empty there");
		} finally { if (!j.dead) j.releaseAll(); }
	}
	@Override public boolean fillBuckets() { Printer.Job j = c.act(); j.home = j.feet(); return j.refill(); }
	@Override public Result fillCauldron(Position at, String content) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(at);
		BlockState w = switch (content == null ? "" : content.toLowerCase(Locale.ROOT)) {
			case "water" -> ApiKit.state("water_cauldron[level=3]");
			case "powder_snow" -> ApiKit.state("powder_snow_cauldron[level=3]");
			case "lava" -> ApiKit.state("lava_cauldron");
			default -> throw new IllegalArgumentException("water, lava or powder_snow, not " + content);
		};
		if (!j.level.hasChunkAt(p) || !Steps.fills(j.level.getBlockState(p), w)) return ApiKit.no("no empty cauldron there");
		j.home = j.feet();
		boolean ok = j.fillCauldron(p, w);
		j.releaseAll();
		return ok ? ApiKit.ok(1, "") : ApiKit.no("could not fill it: " + j.last);
	}
	@Override public Result till(Position ground, boolean path) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(ground);
		BlockState w = (path ? Blocks.DIRT_PATH : Blocks.FARMLAND).defaultBlockState();
		if (!j.level.hasChunkAt(p) || !Steps.till(j.level.getBlockState(p), w)) return ApiKit.no("only dirt and grass can be worked");
		if (stands(j, p, j.level.getBlockState(p))) return ApiKit.no("part of the blueprint, and it stands as it should");
		j.home = j.feet();
		boolean ok = j.till(p, w);
		j.releaseAll();
		j.sight.touch(p);
		return ok ? ApiKit.ok(1, "") : ApiKit.no("could not work it: " + j.last);
	}
	@Override public Result plant(Position at, String seed) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(at);
		BlockState w = Block.byItem(ApiKit.item(seed)).defaultBlockState();
		if (!Printer.Job.plant(w)) return ApiKit.no(seed + " is not planted");
		if (!j.level.hasChunkAt(p) || !w.canSurvive(j.level, p)) return ApiKit.no("it would not grow there");
		return place(j, p, w);
	}
	@Override public Result harvest(Position crop) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(crop);
		if (!j.gather.insideMarked(p)) return ApiKit.no("outside the area the player marked");
		return j.survival.harvestAndReplant(p) ? ApiKit.ok(1, "") : ApiKit.no("not ripe, or it could not be planted again");
	}
	@Override public Result plug(Position hole) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(hole);
		if (!j.level.hasChunkAt(p)) return ApiKit.no("not loaded");
		boolean ok = j.miner.pick.put(p);
		if (ok) own(j.level).add(p.immutable());
		return ok ? ApiKit.ok(1, "") : ApiKit.no(j.miner.pick.why);
	}
	@Override public Result sealLeaks(Position opened) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(opened);
		if (j.miner.pick.leak(p) == null) return ApiKit.ok(0, "nothing runs there");
		int before = j.miner.pick.plugs;
		boolean ok = j.miner.pick.calm(p);
		return ok ? ApiKit.ok(j.miner.pick.plugs - before, "") : ApiKit.no(j.miner.pick.why);
	}
}
