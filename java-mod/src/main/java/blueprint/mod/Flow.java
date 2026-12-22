package blueprint.mod;

import blueprint.mod.core.flow.Next;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * The movement engine of 1.0. Feet, eyes and hands each have their own next action and go on at the same time: the hand digs, the eyes are on the next block as soon as one is broken,
 * the feet fetch what fell. It gets a goal ("4 logs"), not a script: every few ticks the cheapest next block is chosen again (core.flow.Next), and nothing it meets ends the run:
 * what cannot be reached is put aside, and when it gets nowhere the old way takes over. Only blocks that were seen are used (Gather.candidates).
 */
final class Flow {
	/** Off: everything goes the way it did in 0.9.8. */
	static boolean on = true;
	/** For the panel and the tests: tick at which each thing was reached, counted from the start. */
	static final Map<String, Long> marks = Collections.synchronizedMap(new LinkedHashMap<>());

	private final Printer.Job j; private final Survival s; private final Gather g; private final long began;
	private final Set<BlockPos> aside = new HashSet<>();
	private Planner.Flood ground; private long groundAt; private BlockPos groundFrom;
	Flow(Printer.Job j) { this.j = j; s = j.survival; g = j.gather; began = j.age; }

	private void mark(String what) { marks.put(what, j.age - began); j.say("flow", what + " after " + (j.age - began) + " ticks"); }
	private int have(Predicate<ItemStack> is) { int n = 0; for (ItemStack x : j.bag()) if (is.test(x)) n += x.getCount(); return n; }
	private boolean pick(Item... l) { return s.pick(l); }

	// ---- goals ----
	/** From whatever is in the bag to an iron pickaxe, as far as what was seen allows. What is left, the old way does afterwards. */
	void tools() {
		if (pick(Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE)) return;
		Predicate<ItemStack> log = x -> x.is(ItemTags.LOGS), plank = x -> x.is(ItemTags.PLANKS), cobble = x -> x.is(Items.COBBLESTONE), raw = x -> x.is(Items.RAW_IRON);
		if (!pick(Items.WOODEN_PICKAXE, Items.STONE_PICKAXE)) {
			int planks = 14 - (have(x -> x.is(Items.CRAFTING_TABLE)) > 0 ? 4 : 0) - Math.min(4, have(x -> x.is(Items.STICK)) / 2), lack = planks - have(plank); // table 4, pickaxe 3, sticks for three pickaxes 4, to burn 3
			int logs = Math.max(0, (lack + 3) / 4);
			if (have(log) < logs) {
				if (g.candidates(null, true).isEmpty()) g.lookAround(null, true);
				if (!get("log", () -> g.candidates(null, true), log, logs)) return;
			}
			mark("wood");
			if (have(x -> x.is(Items.CRAFTING_TABLE)) == 0 && !s.supply(Items.CRAFTING_TABLE, 1) || !s.sticks(4)) return; // in the bag, where it stands; the table is set down at the stone
			BlockPos stone = nearest(g.candidates(Items.COBBLESTONE, false));
			if (stone == null) { g.lookAround(Items.COBBLESTONE, false); stone = nearest(g.candidates(Items.COBBLESTONE, false)); }
			if (stone != null) near(stone);
			if (!s.bench() || !s.fresh(Items.WOODEN_PICKAXE)) return;
			mark("wooden pickaxe");
		}
		if (!pick(Items.STONE_PICKAXE)) {
			if (!get("stone", () -> g.candidates(Items.COBBLESTONE, false), cobble, 3) || !s.sticks(2) || !s.fresh(Items.STONE_PICKAXE)) return;
			mark("stone pickaxe");
		}
		int iron = 3 - have(x -> x.is(Items.IRON_INGOT));
		if (have(raw) < iron && g.candidates(Items.RAW_IRON, false).isEmpty() && !g.lookAround(Items.RAW_IRON, false)) return;
		if (iron > 0) {
			if (!get("stone", () -> g.candidates(Items.COBBLESTONE, false), cobble, 8)) return;
			if (!get("iron", () -> g.candidates(Items.RAW_IRON, false), raw, iron)) return;
			mark("raw iron");
			if (!s.startSmelt(Items.RAW_IRON, Items.IRON_INGOT, 3)) return;
			mark("melting"); s.bench(); s.sticks(2);
			if (!s.smelt(3)) return;
		}
		if (s.fresh(Items.IRON_PICKAXE)) mark("iron pickaxe");
	}
	private BlockPos nearest(List<BlockPos> l) { BlockPos at = j.feet(); return l.stream().min(Comparator.comparingDouble(p -> p.distSqr(at))).orElse(null); }

	// ---- the engine ----
	/** Until the bag holds this many. The three tracks run in one loop, one pass per tick. False: it got nowhere for a while, or it is hurt. */
	boolean get(String what, Supplier<List<BlockPos>> seen, Predicate<ItemStack> item, int amount) {
		var o = j.mc.options; BlockPos target = null; List<BlockPos> all = List.of(); long listed = -99, last = j.age, tried = -99; int top = have(item), far = 0;
		boolean wood = what.equals("log"); Item hand = null; aside.clear(); ground = null;
		try {
			while (have(item) < amount) {
				var p = j.mc.player; int n = have(item);
				if (n > top) { top = n; last = j.age; }
				if (j.age - last > 260 || p.getHealth() <= 8) { j.say("flow", "no progress with " + what + ", the old way goes on"); return false; }
				// what lies about is as good as in the bag: nothing more is dug than is needed
				List<ItemEntity> drops = j.level.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(7, 6, 7), e -> item.test(e.getItem()) && !aside.contains(e.blockPosition()));
				int lying = 0; for (ItemEntity e : drops) lying += e.getItem().getCount();
				if (target != null && !still(target, wood)) { target = null; last = j.age; }
				if (n + lying >= amount) target = null;
				else if (target == null) {
					if (j.age - listed > 6) { all = seen.get(); listed = j.age; }
					target = choose(all, wood);
					if (target == null) { // nothing in reach from here: go to where the cheapest one is in reach
						j.halt(); j.release(o.keyAttack); all = seen.get(); listed = j.age;
						BlockPos next = nearest(all.stream().filter(q -> !aside.contains(q)).toList());
						if (next == null) { if (drops.isEmpty()) return have(item) >= amount; }
						else if (!drops.isEmpty() && next.distSqr(j.feet()) > 25) {} // first what fell here
						else if (++far > 40 || !near(next)) { if (!g.harvest(next)) aside.add(next); continue; }
						else { listed = -99; if (choose(seen.get(), wood) == null) { if (!g.harvest(next)) aside.add(next); } continue; }
					}
				}
				// eyes and hand
				if (target != null) {
					Planner.Click c = Planner.line(j.level, p, target, j.feet(), p.getEyePosition());
					if (c == null) target = null;
					else {
						BlockState b = j.level.getBlockState(target); int slot = j.miner.pick.tool(b); Item best = slot < 0 ? null : j.bag().get(slot).getItem();
						if (b.requiresCorrectToolForDrops() && best == null) { aside.add(target); target = null; }
						else {
							j.look(c.yaw(), c.pitch());
							if (best != null && best != hand && j.bag().get(slot).isDamageableItem() && !p.getMainHandItem().is(best)) { j.release(o.keyAttack); if (!j.select(best)) aside.add(target); }
							hand = best;
							if (on(target, all, wood)) { j.say("flow", "dig " + target.toShortString()); j.hold(o.keyAttack); } else j.release(o.keyAttack);
						}
					}
				}
				if (target == null) j.release(o.keyAttack);
				// feet: to what fell, as long as the block that is dug stays in reach
				Vec3 to = null; double d = 99;
				for (ItemEntity e : drops) { double x = Math.hypot(e.getX() - p.getX(), e.getZ() - p.getZ()), y = p.getY() - e.getY(); if (x < 1.1 && y < .4 && y > -2) continue; if (x < d) { d = x; to = e.position(); } }
				if (to != null && (target == null || Vec3.atCenterOf(target).distanceTo(new Vec3(to.x, p.getEyeY(), to.z)) < 4.2)) {
					if (!step(to) && target == null && j.age - tried > 40) { tried = j.age; BlockPos at = BlockPos.containing(to); j.halt(); if (!near(at)) aside.add(at); }
					if (target == null && !j.aiming) j.look(Printer.Job.yaw(to.x - p.getX(), to.z - p.getZ()), 35);
				} else j.halt();
				j.tick();
			}
			return true;
		} finally { if (!j.dead) { j.release(o.keyAttack); j.halt(); j.aiming = false; } }
	}
	private boolean still(BlockPos p, boolean wood) { BlockState b = j.level.getBlockState(p); return !b.isAir() && b.getFluidState().isEmpty() && (!wood || b.is(BlockTags.LOGS) || b.is(BlockTags.LEAVES)); }
	/** The crosshair rests on what may be broken now: the target, another one that is wanted, or leaves in front of a log. */
	private boolean on(BlockPos target, List<BlockPos> all, boolean wood) {
		if (!(j.mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK) return false;
		BlockPos q = h.getBlockPos(); return q.equals(target) || wood && j.level.getBlockState(q).is(BlockTags.LEAVES) || all.contains(q) && still(q, wood) && g.safe(q);
	}
	/** Of all that is in reach and in sight from here, the one with the least turning and way. */
	private BlockPos choose(List<BlockPos> all, boolean wood) {
		var p = j.mc.player; Vec3 eye = p.getEyePosition(); BlockPos best = null; double least = 1e9; int looked = 0;
		for (BlockPos q : all) {
			double away = Vec3.atCenterOf(q).distanceTo(eye); if (away > 5 || aside.contains(q) || !still(q, wood) || !g.safe(q)) continue; if (++looked > 60) break;
			Planner.Click c = Planner.line(j.level, p, q, j.feet(), eye); if (c == null) continue;
			double turn = Math.hypot(net.minecraft.util.Mth.wrapDegrees(c.yaw() - p.getYRot()), c.pitch() - p.getXRot());
			double cost = Next.cost(turn, away, Game.ticks(p, tool(q), j.level.getBlockState(q), j.level), q.getY() - p.getBlockY(), wood);
			if (cost < least) { least = cost; best = q; }
		}
		return best;
	}
	private ItemStack tool(BlockPos q) { int i = j.miner.pick.tool(j.level.getBlockState(q)); return i < 0 ? ItemStack.EMPTY : j.bag().get(i); }

	/** To a place from which this block is in reach. The way itself is walked by the walker the mod has: it knows jumps, water, ladders and drops. */
	private boolean near(BlockPos p) {
		if (Vec3.atCenterOf(p).distanceTo(j.mc.player.getEyePosition()) < 4 && Planner.line(j.level, j.mc.player, p, j.feet(), j.mc.player.getEyePosition()) != null) return true;
		int radius = Math.min(96, Math.max(24, j.feet().distManhattan(p) + 8));
		var f = Planner.flood(j.level, j.feet(), j.feet(), radius, null, 1, j::breathe); var k = Planner.reach(j.level, j.mc.player, p, f, new HashSet<>());
		if (k == null) return false; ground = null; return j.walk(k.stance(), f);
	}
	/** One tick towards a point close by, without letting go of anything else. False: there is no floor that way. */
	private boolean step(Vec3 to) {
		var p = j.mc.player; BlockPos feet = j.feet(), cell = BlockPos.containing(to.x, to.y + .1, to.z);
		if (p.onGround() && (ground == null || j.age - groundAt > 8 || !feet.equals(groundFrom))) { ground = Planner.flood(j.level, feet, feet, 7, null, 1, () -> {}); groundAt = j.age; groundFrom = feet; }
		if (ground == null) return false;
		List<BlockPos> path = ground.path(cell); if (path == null) { j.halt(); return false; }
		BlockPos next = path.isEmpty() ? cell : path.getFirst(); if (path.size() > 1) for (BlockPos q : path) { if (!j.straight(q, ground)) break; next = q; }
		boolean end = next.equals(cell); double dx = (end ? to.x : next.getX() + .5) - p.getX(), dz = (end ? to.z : next.getZ() + .5) - p.getZ();
		if (end && next.getY() < feet.getY()) { dx = next.getX() + .5 - p.getX(); dz = next.getZ() + .5 - p.getZ(); } // down into a hole: over its middle
		if (Math.hypot(dx, dz) < .12) { j.halt(); return true; }
		j.steer(dx, dz, path.size() > 3); j.set(j.mc.options.keyJump, next.getY() > feet.getY() && p.onGround()); return true;
	}
}
