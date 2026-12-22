package blueprint.mod;

import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.*;
import blueprint.mod.core.run.Urgency.Danger;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;

/**
 * Mines like somebody who knows how: down by stairs to the level where the ore is, long tunnels side by side with rock between them, every vein that shows up taken out completely,
 * holes to lava, water and caves shut, and home again with what was found. Decides only from what was seen (Sight); presses keys only through Job.
 */
final class Miner {
	enum Way { BEST, BRANCH, CAVE }
	// what the player picked in the menu
	static Ore target = Ore.DIAMOND; static Way method = Way.BEST; static int amount = 8; static boolean back = true, others = true; /** On the way to the first tools: no kit is put together and nobody turns back for the way home. */ static boolean quick;
	/** Test only: another plan than the one from the lab. */ static MinePlan plan0;
	/** Time to go home, and why. */
	private static final class Home extends RuntimeException { Home(String why) { super(why, null, false, false); } }
	/** A mob has seen the character, or the other way round. */
	private static final class Alarm extends RuntimeException { final Mob mob; Alarm(Mob m) { super("", null, false, false); mob = m; } }

	/** Falling further than the game lets one fall unhurt (more than 3 blocks), with a water bucket in the bag. */
	private static final class Falling extends RuntimeException { Falling() { super("", null, false, false); } }
	/** Lava has come next to the character. */
	private static final class Hot extends RuntimeException { final BlockPos at; Hot(BlockPos p) { super("", null, false, false); at = p; } }
	/** Ghost block could not be broken or routed around: stop and ask for a relog. */
	private static final class Relog extends RuntimeException { Relog(String why) { super(why, null, false, false); } }
	final Printer.Job j; final Sight s; final Pick pick; final Shaft shaft; final Map<Ore, Integer> had = new EnumMap<>(Ore.class); final Set<BlockPos> failed = new HashSet<>(), closed = new HashSet<>(), pocket = new HashSet<>(), ghosts = new HashSet<>(); /** Refused on two earlier visits. */ private Set<BlockPos> barred = Set.of();
	/** The latest trip. */ static Miner last;
	boolean on, homing, busy; MinePlan plan; private int rowPitch; BlockPos home; long since; int caves, leaks, alarms, veins; double walked; final List<String> log = new ArrayList<>();
	final Perils perils; /** Breaking while still walking, for everybody who digs. */ final OnTheWay onWay;
	Miner(Printer.Job j) { this.j = j; s = j.sight; perils = new Perils(j); onWay = new OnTheWay(j); pick = new Pick(j); shaft = new Shaft(j, pick); shaft.avoid = this::keepOut; }
	/** Blocks that would not break, close enough to be what is in the way here. One that it passed long ago, sixty levels up, is none. */
	private boolean haunted() { BlockPos me = j.feet(); return j.pr().oldHands ? !ghosts.isEmpty() : ghosts.stream().anyMatch(g -> g.distManhattan(me) <= 8); }
	private String ghostly() { BlockPos me = j.feet(); return ghosts.stream().min(Comparator.comparingInt(g -> g.distManhattan(me))).map(BlockPos::toShortString).orElse("?"); }
	private void ghost(BlockPos p) { if (pick.ghostAt(p)) { ghosts.add(p.immutable()); Dug.refuse(j, p); pick.clearGhost(); j.say("ghost", "blocked at " + p.toShortString() + ": keeping away from it"); } }

	// ---- the whole trip ----
	String runFor(Ore ore, int count) {
        Ore previousTarget = target;
        int previousAmount = amount;
        try {
            target = ore;
            amount = count; enough = 0;
            return run();
        } finally {
            target = previousTarget;
            amount = previousAmount;
        }
    }

    String run() {
		var p = j.mc.player; if (p.getAbilities().instabuild) return "Survival mode required"; on = true; last = this; homing = false; rows = length = 0; /* a job may send the miner off more than once */ j.gather.ashore(); home = j.home = j.feet(); barred = Dug.barred(j); trail.clear(); lastOre = null; wayAt = -9999; count0(); plan = plan0 != null ? plan0 : MinePlan.of(target, pickaxe()); if (plan0 == null && !"lab".equals(plan.from())) plan = plan.at(!j.pr().oldHands && target == Ore.IRON && j.feet().getY() < Game.band(target).best() - 20 ? Game.band(target).best() : Game.level(target, surface()), "the game's ore heights"); /* from far below: up to where there is most of it, that is the way home as well */ plan=Tasks.plan(plan);
        rowPitch=trapdoor()>=0 && !(Tasks.active!=null && Tasks.active.kind==Tasks.Kind.MINE && Tasks.gap>0)
            ? CRAWL_GAP : Math.max(1,plan.between()+1);
        String end; boolean relog = false, there = false; Mind.Run timed = null;
		try { handling = true; try { ready(); } finally { handling = false; } /* nothing is mined yet: Fight and Perils look after it as everywhere on the surface */ count0(); /* what was fetched, put away or used for the kit is not what it mines */ j.filling.begin(); timed = Mind.begin("mine", Recall.id(target.drop), j.age); lastHome = home; if (!j.pr().oldHands && sculk()) leave(); if (aside > 0) away(aside); startOres(); aim = method == Way.CAVE ? null : pickChunk(); if (method == Way.CAVE) { boolean all = cave(); end = all ? "nothing more to see in this cave" : "left the cave"; } else { down(); end = rows(p.getDirection()); } } catch (Home h) { end = h.getMessage(); } catch (Relog r) { end = r.getMessage(); relog = true; } catch (Alarm a) { end = "a " + a.mob.getType().toShortString() + " is in the way"; } catch (Hot h) { cool(h.at); end = "lava came close at " + h.at.toShortString(); } catch (Falling f) { clutch(); end = "fell, and used the water bucket"; }
		if (back && !relog && !j.dead) { homing = true; j.say("go home", end); there = back(home); if (!there) end += "; could not get home, at " + j.feet().toShortString() + " " + pick.why; else end += "; home again"; }
		on = false; if (timed != null) timed.end(got(target) > 0, got(target), 0, j.age); String told = summary() + ": " + end; if (there) putAway(); return told;
	}
	/** From here on it counts what it mines, and which rock is its own. */
	private void count0() { since = j.age; for (Ore o : Ore.values()) had.put(o, j.count(o.drop)); rock0.clear(); for (Item it : RUBBLE) rock0.put(it, j.count(it)); }
	/** Only at home, where the marked chests are, never from below: what it dug up on the way and nobody needs stays in the nearest one. What the trip was for stays in the bag. */
	private void putAway() { if (j.supply.dropOff(24, Set.of(target.drop)) && !j.feet().equals(home)) j.reach(home); }
	int got(Ore o) { return j.count(o.drop) - had.getOrDefault(o, 0); }
	double perHour(Ore o) { return got(o) * 72000.0 / Math.max(1, j.age - since); }
	String summary() { StringBuilder b = new StringBuilder("Mined"); boolean any = false; for (Ore o : Ore.values()) if (got(o) > 0) { b.append(any ? ", " : " ").append(got(o)).append(' ').append(new ItemStack(o.drop).getHoverName().getString().toLowerCase(Locale.ROOT)); any = true; } return any ? b.toString() : "Nothing found"; }
	/** The height of the ground over its head, or of its feet when they are higher. */
	private int surface() { BlockPos f = j.feet(); return Math.max(f.getY(), j.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, f.getX(), f.getZ())); }
	private String pickaxe() { int i = pick.tool(Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState()); if (i < 0) i = pick.tool(Blocks.DEEPSLATE_IRON_ORE.defaultBlockState()); if (i < 0) return "none"; ItemStack t = j.bag().get(i); String n = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(t.getItem()).getPath().replace("_pickaxe", ""); int e = Pick.level(t, net.minecraft.world.item.enchantment.Enchantments.EFFICIENCY); return e > 0 ? n + "_e" + e : n; }
	private void ready() {
		ore = target.blocks.stream().filter(b -> Printer.name(b.defaultBlockState()).toLowerCase(Locale.ROOT).contains("deepslate")).findFirst().orElse(target.blocks.iterator().next()).defaultBlockState();
		if (quick) { j.eat(); if (pick.tool(ore) < 0) newPick(); if (pick.tool(ore) < 0) throw new Home("no pickaxe for " + target.key()); return; }
		if (!Ready.off) {
			j.survival.tendIfDue(); Map<String, Integer> along = new HashMap<>(); // what a new pickaxe is made of down there, and the trapdoor for the crawled tunnels, are not left in a chest
			for (ItemStack t : j.bag()) if (t.is(net.minecraft.tags.ItemTags.PLANKS) || t.is(Items.STICK) || t.is(Items.CRAFTING_TABLE)) along.merge(BlueprintAccounting.id(t.getItem()), Math.min(8, t.getCount()), Math::max);
			int door = trapdoor(); if (door >= 0) along.put(BlueprintAccounting.id(j.bag().get(door).getItem()), 1);
			if (j.count(target.drop) > 0) along.put(BlueprintAccounting.id(target.drop), j.count(target.drop)); // an earlier trip brought these: a task counts them in the bag
			Mind.reserve.hold("mine", along);
			try { j.survival.prepareOnce(Loadout.Trip.UNDERGROUND, Rations.Work.MINE, Ready.seconds(Ready.Trip.UNDERGROUND, target), Ready.WAY); } finally { Mind.reserve.drop("mine"); }
		}
		String before = ""; int stuck = 0;
		for (int pass = 0; !j.dead; pass++) {
			if (free() < 4) empty();
			if (pick.tool(ore) < 0) newPick();
			j.eat(); if (j.piece() != null) j.armour();
			if (j.mc.player.getHealth() < 16) { j.say("recover", "health low before mining: waiting to heal"); j.until(() -> j.mc.player.getHealth() >= 16, 200); }
			List<String> miss = Ready.off ? List.<String>of() : Ready.missing(j, Ready.Trip.UNDERGROUND, target, null, false);
			if (miss.isEmpty()) { if (pick.tool(ore) < 0) return; return; }
			recoverReady(miss);
			miss = Ready.off ? List.<String>of() : Ready.missing(j, Ready.Trip.UNDERGROUND, target, null, false);
			if (miss.isEmpty() && pick.tool(ore) >= 0) return;
			String now = String.join(", ", miss); stuck = now.equals(before) ? stuck + 1 : 0; before = now; j.say("recover", "assembling mining kit, missing: " + now);
			if (stuck >= 1 && pick.tool(ore) >= 0 && miss.stream().allMatch(this::spare)) { j.say("ready enough", "going without: " + now); return; } // tried to get it, and it is not to be had here
			if (stuck == 1) Ready.tell(j, "Still missing: " + now);
			if (stuck >= 4 || pass >= 40) throw new Home("not ready to go mining, still missing: " + now); // nothing it can do here brings it any further
			j.ticks(10);
		}
	}
	/** Better with it, but no reason to stay at home. Food only while there is some, or the stomach is nearly full; the way home is watched all the time below. */
	private boolean spare(String what) {
		return what.startsWith("armour") || what.startsWith("cobblestone") && pick.plugCount() >= 8 || what.startsWith("a pickaxe with more use left") && pick.left() >= 40
			|| what.startsWith("food") && (!j.survival.foods().isEmpty() || j.mc.player.getFoodData().getFoodLevel() >= 16);
	}
	/** Made only from iron that is there: nobody looks for 24 iron before the first trip. */
	private void piece(net.minecraft.world.entity.EquipmentSlot slot, Item what, int iron) {
		int has = j.count(Items.IRON_INGOT) + j.count(Items.RAW_IRON) + j.supply.stock(Items.IRON_INGOT) + j.supply.stock(Items.RAW_IRON);
		if (j.mc.player.getItemBySlot(slot).isEmpty() && (has >= iron || j.supply.knows(what))) j.survival.supply(what, 1);
	}
	/** All the pieces that the iron there is will do for, smelted and made in one go; the most useful one first when it is short. */
	private void suit() {
		int iron = j.count(Items.IRON_INGOT) + j.count(Items.RAW_IRON); Map<Item, Integer> all = new LinkedHashMap<>();
		for (var e : List.of(Map.entry(net.minecraft.world.entity.EquipmentSlot.CHEST, Items.IRON_CHESTPLATE), Map.entry(net.minecraft.world.entity.EquipmentSlot.LEGS, Items.IRON_LEGGINGS), Map.entry(net.minecraft.world.entity.EquipmentSlot.HEAD, Items.IRON_HELMET), Map.entry(net.minecraft.world.entity.EquipmentSlot.FEET, Items.IRON_BOOTS))) {
			int n = switch (e.getKey()) { case CHEST -> 8; case LEGS -> 7; case HEAD -> 5; default -> 4; }; if (!j.mc.player.getItemBySlot(e.getKey()).isEmpty() || j.count(e.getValue()) > 0 || iron < n) continue; iron -= n; all.put(e.getValue(), 1);
		}
		if (all.size() > 1) j.survival.make(all);
	}
	/** Iron for the pieces of armour that are neither worn nor in the bag. */
	int bare() {
		int n = 0; for (var e : Map.of(net.minecraft.world.entity.EquipmentSlot.CHEST, 8, net.minecraft.world.entity.EquipmentSlot.LEGS, 7, net.minecraft.world.entity.EquipmentSlot.HEAD, 5, net.minecraft.world.entity.EquipmentSlot.FEET, 4).entrySet()) if (j.mc.player.getItemBySlot(e.getKey()).isEmpty()) n += e.getValue();
		for (var e : Map.of(Items.IRON_CHESTPLATE, 8, Items.IRON_LEGGINGS, 7, Items.IRON_HELMET, 5, Items.IRON_BOOTS, 4).entrySet()) if (j.count(e.getKey()) > 0) n -= e.getValue(); return Math.max(0, n);
	}
	/** Whatever the iron in the bag will do for, made in one go and put on. */
	void dress() { boolean was = j.survival.active; j.survival.active = true; try { j.armour(); suit(); piece(net.minecraft.world.entity.EquipmentSlot.CHEST, Items.IRON_CHESTPLATE, 8); piece(net.minecraft.world.entity.EquipmentSlot.LEGS, Items.IRON_LEGGINGS, 7); piece(net.minecraft.world.entity.EquipmentSlot.HEAD, Items.IRON_HELMET, 5); piece(net.minecraft.world.entity.EquipmentSlot.FEET, Items.IRON_BOOTS, 4); j.armour(); } finally { j.survival.active = was; } }
	private void recoverReady(List<String> miss) {
		boolean was = j.survival.active; j.survival.active = true;
		try {
			String all = String.join(" ", miss).toLowerCase(Locale.ROOT);
			if (all.contains("pickaxe") || pick.tool(ore) < 0) { if (pick.tool(Blocks.STONE.defaultBlockState()) < 0) j.survival.tools(); /* first of all: with it comes everything else */ if (pick.tool(ore) < 0) j.survival.fresh(Items.IRON_PICKAXE); if (pick.tool(ore) < 0 || pick.left() < 120) j.survival.fresh(Items.STONE_PICKAXE, 120); pick.forget(); }
			if (all.contains("food")) { if (!j.survival.huntFood()) { j.survival.supply(Items.BREAD, 6); } }
			if (all.contains("cobblestone")) { j.survival.supply(Items.COBBLESTONE, 16); if (pick.plugCount() < 8) j.survival.supply(Items.DIRT, j.count(Items.DIRT) + 8 - pick.plugCount()); /* soil shuts a hole as well */ }
			if (all.contains("armour")) { j.armour(); suit(); piece(net.minecraft.world.entity.EquipmentSlot.CHEST, Items.IRON_CHESTPLATE, 8); piece(net.minecraft.world.entity.EquipmentSlot.LEGS, Items.IRON_LEGGINGS, 7); piece(net.minecraft.world.entity.EquipmentSlot.HEAD, Items.IRON_HELMET, 5); piece(net.minecraft.world.entity.EquipmentSlot.FEET, Items.IRON_BOOTS, 4); j.armour(); }
			if (all.contains("free slots")) { empty(); }
		} catch (Printer.Stopped | Printer.Halt | Alarm | Hot | Falling stop) { throw stop; } catch (Throwable t) { BlueprintMod.LOG.warn("recoverReady", t); }
		finally { j.survival.active = was; }
	}

	/** Back up the way it came down, before it looks for anything that grows under the sky. False: it knows no way, or did not get there. */
	boolean up() {
		BlockPos to = home != null ? home : lastHome; if (to == null || to.getY() < j.feet().getY() + 4 || flat(to, j.feet()) > 160) return false;
		boolean was = on, went = homing; on = homing = true; j.say("up first", "to " + to.toShortString() + ", there is none of that down here");
		try { return back(to); } finally { on = was; homing = went; if (!j.dead) j.halt(); }
	}
	/** What it just broke out here, back into the bag: through the rock if need be. */
	boolean fetch(BlockPos p, Item it) {
		boolean was = on, went = homing; on = homing = true; int had = j.count(it);
		try { calmly(() -> { pickUp(p, it); return true; }); return j.count(it) > had; } finally { on = was; homing = went; if (!j.dead) j.halt(); }
	}
	/** The way a player gets up out of the ground: a few blocks out over the head, and one in under the feet at each jump. Half the work of stairs, which take three blocks out for every level. True: it got higher. */
	boolean lift(int toY) {
		int from = j.feet().getY(); if (j.pr().oldHands || toY - from < 3 || filler() == null) return false; var o = j.mc.options; j.say("pillar up", "to " + toY + " from " + from); int bare = 0, beside = 0; boolean renewed = false;
		try {
			while (j.feet().getY() < toY && !j.dead) {
				if (!renewed && pick.left() < 30) { renewed = true; renew(); } if (pick.left() == 0 && pick.tool(Blocks.STONE.defaultBlockState()) < 0) { j.say("by hand", "no pickaxe left and none to be made"); pick.bare(true); } // while there is still one to cut the place for the table with
				chores(); unbury(); BlockPos me = j.feet(); if (!j.mc.player.onGround() || j.mc.player.isInWater()) break;
				for (int n = 0; n < 12; n++) { double x = me.getX() + .5 - j.mc.player.getX(), z = me.getZ() + .5 - j.mc.player.getZ(); if (Math.max(Math.abs(x), Math.abs(z)) < .16) break; j.steer(x, z, false); j.tick(); } j.halt(); // in the middle, or the head knocks on the rock beside the hole
				int room = 0;
				for (int k = 2; k <= 5 && me.getY() + k - 1 <= toY; k++, room++) { // as far as the arm reaches, with one look up
					BlockPos c = me.above(k); if (!shaft.open(c) && s.get(c) == null) glance(c); if (shaft.open(c)) continue; BlockState x = s.get(c);
					if (x == null || keepOut(c) || ghosts.contains(c) || !x.getFluidState().isEmpty() || pick.ticks(x) >= 1 << 20 || s.falls(c) || s.falls(c.above())) { pick.why = Printer.name(x) + " overhead at " + c.toShortString(); break; }
					boolean ok; pick.rising = true; try { ok = pick.cut(c); } finally { pick.rising = false; } if (!ok) { ghost(c); break; } if (pick.leak(c) != null) { leaks++; pick.calm(c); break; }
				}
				bare = Direction.Plane.HORIZONTAL.stream().allMatch(d -> shaft.open(me.relative(d))) ? bare + room : 0; if (bare > 12) break; // so high in the open one push is a deep fall
				if (room == 0 || !pile(room)) { if (++beside > 8 || !beside(me)) break; continue; } step(); // gravel, water, somebody's chest: on in the column next to it
			}
		} finally { pick.bare(false); if (!j.dead) { j.release(o.keyJump); j.halt(); } }
		if (j.feet().getY() < toY) j.say("pillar up", "ends at " + j.feet().getY() + ": " + pick.why); return j.feet().getY() > from + 1;
	}
	/** The last pickaxe is nearly through and it is not up yet: a stone one out of what is in the bag, also on the way home. */
	private void renew() {
		BlockState was = ore; boolean going = homing; BlockPos start = home; ore = Blocks.DEEPSLATE.defaultBlockState(); homing = false; if (home == null) home = j.feet();
		try { if (!newPick()) j.say("make", "no new pickaxe for the way up: " + pick.why); } finally { ore = was; homing = going; home = start; pick.forget(); }
	}
	/** One block to the side, where nothing is known to be in the way further up. */
	private boolean beside(BlockPos me) {
		if (!j.feet().equals(me)) return j.mc.player.onGround(); // it moved by itself
		for (Direction d : new Direction[]{heading, heading.getClockWise(), heading.getCounterClockWise(), heading.getOpposite()}) {
			BlockPos q = me.relative(d); boolean ok = shaft.cost(me, q, true) >= 0 && !ghosts.contains(q) && !ghosts.contains(q.above()); for (int k = 0; k <= 4 && ok; k++) ok = !s.falls(q.above(k)) && !s.wet(q.above(k)) && !keepOut(q.above(k)) && !ghosts.contains(q.above(k));
			if (ok && follow(List.of(me, q))) return true;
		}
		return false;
	}
	/** What there is most of in the bag and nobody misses. */
	private Item filler() { Item best = null; for (Item it : Pick.PLUGS) if (j.count(it) > 0 && (best == null || j.count(it) > j.count(best))) best = it; return best; }
	/** So many blocks in under its own feet. */
	private boolean pile(int n) {
		var p = j.mc.player; var o = j.mc.options;
		for (int i = 0; i < n; i++) {
			Item it = filler(); if (it == null || !j.select(it)) { pick.why = "no block to stand on"; return false; } BlockPos c = j.feet(); if (p.getXRot() < 80) j.turn(p.getYRot(), 88, 45, 2);
			if (!(j.mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult h) || !h.getBlockPos().equals(c.below())) { j.tick(); if (!(j.mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult h2) || !h2.getBlockPos().equals(c.below())) { pick.why = "the block underfoot is not in the crosshair"; return false; } }
			j.hold(o.keyJump); for (int t = 0; t < 12 && p.getY() < c.getY() + 1.0; t++) j.tick(); j.release(o.keyJump);
			if (p.getY() >= c.getY() + 1.0) { j.pr().clicks++; j.click(o.keyUse); j.settle(c); } for (int t = 0; t < 20 && !p.onGround(); t++) j.tick();
			if (j.level.getBlockState(c).getCollisionShape(j.level, c).isEmpty()) { pick.why = "the block did not go in at " + c.toShortString(); return false; }
		}
		return true;
	}
	/** Shut in, with nothing to walk on to: stairs dug up to where the sky shows. */
	boolean out() {
		if (j.pr().oldHands || !j.mc.player.onGround()) return false; boolean was = on, went = homing; on = homing = true; BlockPos from = j.feet(); j.say("dig out", "up from " + from.toShortString() + ", there is no way to walk from here");
		try {
			for (int n = 0, bad = 0; n < 40 && bad < 3 && !j.dead; n++) {
				BlockPos me = j.feet(); int top = j.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, me.getX(), me.getZ()); if (me.getY() >= top) return true; if (calmly(() -> lift(top))) continue; int to = Math.min(top, me.getY() + 6);
				List<BlockPos> p = shaft.find(me, c -> c.getY() >= to || c.getY() > me.getY() && s.knows(c) && j.level.canSeeSky(c) && !c.closerThan(from, 3), shaft.toLevel(to), true, 8000, 1 << 20); if (p == null || !calmly(() -> follow(p)) && j.feet().equals(me)) bad++; else bad = 0;
			}
			return j.feet().getY() > from.getY() + 3;
		} finally { on = was; homing = went; if (!j.dead) j.halt(); }
	}
	private static double flat(BlockPos a, BlockPos b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
	/** Where the last trip began, for the way back after a stop. */ static BlockPos lastHome;
	String goHome() { on = homing = true; since = j.age; for (Ore o : Ore.values()) had.put(o, j.count(o.drop)); boolean ok = back(lastHome); on = false; return ok ? "home again" : "could not get home, at " + j.feet().toShortString() + ": " + pick.why; }
	/** For the panel. */
	List<String> lines() { List<String> l = new ArrayList<>(); String n = new ItemStack(target.drop).getHoverName().getString(); l.add(String.format(Locale.ROOT, "Level %d, tunnel %d, %d blocks long", j.feet().getY(), rows + 1, length)); l.add(String.format(Locale.ROOT, "%s: %d of %d, %.0f an hour", n, got(target), amount, j.age - since < 1200 ? 0 : perHour(target))); if (plan != null && plan.perHour() > 0) l.add(String.format(Locale.ROOT, "The lab expects about %.0f an hour", plan.perHour())); StringBuilder b = new StringBuilder(); for (Ore o : Ore.values()) if (o != target && got(o) > 0) b.append(b.isEmpty() ? "Also " : ", ").append(got(o)).append(' ').append(o.key()); if (!b.isEmpty()) l.add(b.toString()); return l; }

	// ---- looking after itself ----
	/** Between two pieces of work: light, food, tool, bag. Says when it is time to go home. */
	void chores() {
		if (busy) return; busy = true; try {
			if (!j.meal.soon()) j.eat(); var p = j.mc.player; if (homing) return; if (got(target) >= amount && rest() == 0 || enough > 0 && got(target) >= enough && beside() == 0) { int more = j.pr().oldHands || !quick || enough > 0 || target != Ore.IRON || amount > 3 ? 0 : Math.min(3, beside()); if (more == 0) throw new Home("enough " + target.key()); enough = amount; amount += more; j.say("more", more + " raw iron right here: enough for a second pickaxe, smelted in one go"); }
			if (j.filling.tight(pick.broken, pick.left()) && !empty() && (free()==0 || free()==1 && j.filling.over(RUBBLE))) throw new Home("inventory full after consolidation");
			if (Pick.spare > 0 && j.age > cheapAt && (blunt() || dull())) { cheapAt = j.age + 1200; boolean was = j.survival.active; j.survival.active = true; try { if (j.pr().oldHands) j.survival.make(Map.of(Items.STONE_PICKAXE, 1)); else { /* worn out ones in the bag do not count; several at one stay at the table */ if (j.count(Items.STICK) >= (target == Ore.DIAMOND ? 4 : 2) && j.count(Items.RAW_IRON) + j.count(Items.IRON_INGOT) >= 3 && j.survival.make(Map.of(Items.IRON_PICKAXE, j.count(Items.IRON_PICKAXE) + 1))) { j.say("better", "a second iron pickaxe: three ticks in ten less for every block"); j.survival.fold(); } else if (blunt()) { int left = j.count(Items.STICK) - (target == Ore.DIAMOND ? 2 : 0), more = Math.clamp(left / 2, 1, 3); if (left < 2 && j.survival.wood() < 2) { j.say("save", "the last sticks are for the diamond pickaxe: the iron one digs"); Pick.spare = Math.min(Pick.spare, 12); } else if (j.survival.make(Map.of(Items.STONE_PICKAXE, j.count(Items.STONE_PICKAXE) + more)) || j.survival.fresh(Items.STONE_PICKAXE)) j.survival.fold(); } } } finally { j.survival.active = was; pick.forget(); } if (pick.tool(Blocks.DEEPSLATE.defaultBlockState()) < 0) Pick.spare = 0; } // the good one is for the ore, plain rock goes with a cheap one
			if (pick.left() < 30 + home.distManhattan(j.feet()) / 2 || ore != null && pick.tool(ore) < 0) newPick(); // from the bag, before it is asked whether the tools still do
			String turn = turnBack(); if (turn != null) throw new Home(turn); // hungry with nothing left to eat goes home too: there is no hunting down here
			if (!j.unhealed() && !perils.before(Danger.LOW_HEALTH) && p.getHealth() <= 7) { j.say("recover", "health low: resting"); j.rest(); j.releaseAll(); /* it rests crouched */ }
			if (j.unhealed()) throw new Home("health " + (int) Math.ceil(p.getHealth()) + " and it does not come back");
			if (ore != null && pick.tool(ore) < 0) { j.say("recover", "pickaxe gone: making another"); BlockPos at = j.feet(); recoverPick(); if (pick.tool(ore) < 0) throw new Home("no pickaxe left for " + target.key()); if (!j.pr().oldHands && j.feet().getY() > at.getY() + 12) throw new Home("it went up for a new pickaxe"); }
		} finally { busy = false; }
	}
	/** Nothing but wood left for plain rock: that takes twice as long as stone. */
	private boolean blunt() { int t = pick.tool(Blocks.DEEPSLATE.defaultBlockState()); return t < 0 || j.bag().get(t).is(Items.WOODEN_PICKAXE); }
	private long cheapAt = -1;
	/** Plain rock goes with stone while the iron for a second good pickaxe is in the bag: eight ticks more for every block, for nothing. */
	private boolean dull() { int t = pick.tool(Blocks.DEEPSLATE.defaultBlockState()); return !j.pr().oldHands && t >= 0 && j.bag().get(t).is(Items.STONE_PICKAXE) && j.count(Items.RAW_IRON) + j.count(Items.IRON_INGOT) >= 3 && j.count(Items.STICK) >= (target == Ore.DIAMOND ? 4 : 2) && j.count(Items.COAL) + j.count(Items.CHARCOAL) > 0; }
	/** What it came for at first, when it stays for a little more that lies right here. */ private int enough;
	/** How many of the ore asked for it sees within a few steps. */
	private int beside() { int n = 0; BlockPos me = j.feet(); for (var e : s.ores.entrySet()) if (Ore.of(e.getValue()) == target && e.getKey().distManhattan(me) <= 6 && !failed.contains(e.getKey()) && !keepOut(e.getKey())) n++; return n; }
	/** The ore of the kind asked for that it broke last. */ private BlockPos lastOre;
	/** This belongs to the vein it is at: nobody walks off and leaves it in the wall. */
	private boolean sameVein(BlockPos p) { return !quick && lastOre != null && Math.max(Math.abs(p.getX() - lastOre.getX()), Math.max(Math.abs(p.getY() - lastOre.getY()), Math.abs(p.getZ() - lastOre.getZ()))) <= 2; }
	/** How much of that vein it still sees. */
	private int rest() { if (quick || lastOre == null) return 0; int n = 0; for (var e : s.ores.entrySet()) if (Ore.of(e.getValue()) == target && sameVein(e.getKey()) && !failed.contains(e.getKey()) && !keepOut(e.getKey())) n++; return n; }
	/** So far to the side before it goes down again: the last place was no good. */ static int aside;
	private boolean away(int far) {
		List<Direction> ways = new ArrayList<>(List.of(heading, heading.getClockWise(), heading.getCounterClockWise(), heading.getOpposite())); if (sculk() && !sculk.isEmpty()) ways.sort(Comparator.comparingDouble(d -> -sculk.stream().mapToDouble(p -> p.distSqr(j.feet().relative(d, far))).min().orElse(0)));
		for (int lift = 0; !j.pr().oldHands && lift < 3; lift++) { // one straight tunnel to the side where the least is hollow: a search does not get that far through rock
			Map<Direction, Integer> open = new HashMap<>(); for (Direction d : ways) open.put(d, hollows(d, far)); ways.sort(Comparator.comparingInt(open::get));
			for (Direction d : ways) {
				List<BlockPos> p = ahead(d, far); if (p.size() <= far / 2) continue; BlockPos from = j.feet(); j.say("another place", (p.size() - 1) + " blocks " + d.getName() + ", straight; hollow on that side: " + open.get(d));
				if (j.pr().oldHands) calmly(() -> follow(p)); else tunnel(d, p.size() - 1); /* what it came for and sees on the way is taken, not walked away from */ if (!j.feet().closerThan(from, far / 2.0)) return true;
			}
			BlockPos me = j.feet(); List<BlockPos> up = shaft.find(me, c -> c.getY() >= me.getY() + 5, shaft.toLevel(me.getY() + 5), true, 8000, 1 << 20); // hollow on all sides at this height: over it there is rock again
			if (up == null) break; j.say("another place", "hollow all round: up five levels first"); if (!calmly(() -> follow(up)) && j.feet().equals(me)) break;
		}
		for (Direction d : ways) { BlockPos g = j.feet().relative(d, far); j.say("another place", far + " blocks " + d.getName()); List<BlockPos> p = shaft.find(j.feet(), c -> c.closerThan(g, 4), Shaft.to(g), true, 8000, 1 << 20); BlockPos from = j.feet(); if (p != null && calmly(() -> follow(p)) || !j.feet().closerThan(from, far / 2.0)) return true; }
		return false;
	}
	/** Where it stood when it set off away from the sculk: from there only outwards. */ private BlockPos leaving;
	private double nearSculk(BlockPos c) { double d = 1e9; for (BlockPos q : sculk) d = Math.min(d, q.distSqr(c)); return Math.sqrt(d); }
	/** Out of the warden's land, the way that costs least, mostly back along its own tunnel: from there it looks elsewhere. */
	private boolean leave() {
		BlockPos me = j.feet(); double was = nearSculk(me); List<BlockPos> p = null; leaving = me;
		try {
			for (int far : new int[]{40, 24}) if (p == null && was < far) p = shaft.find(me, c -> nearSculk(c) >= far, c -> (int) (4 * Math.max(0, far - nearSculk(c))), true, 20000, 1 << 20);
			if (p == null) return false; List<BlockPos> w = p; j.say("leave", "sculk " + (int) was + " blocks away, the warden lives there: on to " + w.getLast().toShortString() + ", " + w.size() + " steps"); calmly(() -> follow(w)); return nearSculk(j.feet()) > was + 4;
		} finally { leaving = null; }
	}
	/** How much of what it has seen on that side, at its own height and below, is open or lava. */
	private int hollows(Direction d, int far) {
		int n = 0; BlockPos me = j.feet(); Direction side = d.getClockWise(); for (int k = 4; k <= far; k += 2) for (int w = -4; w <= 4; w += 2) for (int y = -16; y <= 1; y++) { BlockPos q = me.relative(d, k).relative(side, w).above(y); if (s.lava(q)) n += 3; else if (s.open(q) && !pick.dug.contains(q)) n++; } return n;
	}
	/** Level cells straight on, as far as nothing that is known stands against it. follow() looks at every floor before it steps on it. */
	private List<BlockPos> ahead(Direction d, int far) {
		List<BlockPos> l = new ArrayList<>(List.of(j.feet())); BlockPos a = j.feet(); for (int i = 0; i < far; i++) { BlockPos b = a.relative(d); if (shaft.cost(a, b, true) < 0 || s.lava(b.below(2))) break; l.add(b); a = b; } return l;
	}
	/** Sand or gravel came down over the head: it costs half a heart twice a second, so out of it before anything else. Whatever the eyes are in is what the hand breaks. */
	void unbury() {
		if (freeing) return; freeing = true; try { unbury1(); if (!j.pr().oldHands) onTop(); } finally { freeing = false; }
	}
	private boolean freeing;
	/** More of it is on the way down. */
	private boolean coming() { var p = j.mc.player; BlockPos e = BlockPos.containing(p.getEyePosition()); return !j.pr().oldHands && (j.level.getBlockState(e.above()).getBlock() instanceof net.minecraft.world.level.block.FallingBlock || !j.level.getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class, new net.minecraft.world.phys.AABB(e).inflate(.3, 0, .3).expandTowards(0, 8, 0)).isEmpty()); }
	/** Up to the hips in it: with one jump it stands on top. */
	private void onTop() {
		var p = j.mc.player; BlockPos c = j.feet(); if (j.dead || !(j.level.getBlockState(c).getBlock() instanceof net.minecraft.world.level.block.FallingBlock) || !free(c.above()) || !free(c.above(2))) return;
		j.hold(j.mc.options.keyJump); for (int n = 0; n < 12 && !j.dead && p.getY() < c.getY() + 1; n++) j.tick(); if (!j.dead) j.release(j.mc.options.keyJump); for (int n = 0; n < 12 && !j.dead && !p.onGround(); n++) j.tick();
	}
	private boolean free(BlockPos c) { return j.level.getBlockState(c).getCollisionShape(j.level, c).isEmpty(); }
	/** What the head is stuck in: its own cell, or the one beside that it only touches with the ear. Lying down, that one is the rule. */
	private BlockPos choke() {
		var p = j.mc.player; Vec3 e = p.getEyePosition(); double r = p.getBbWidth() * .4 + .001; var box = new net.minecraft.world.phys.AABB(e.x - r, e.y - .001, e.z - r, e.x + r, e.y + .001, e.z + r); BlockPos best = null; double least = 1e9;
		for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
			BlockState b = j.level.getBlockState(q); if (b.isAir() || !b.isSuffocating(j.level, q)) continue; double d = q.equals(BlockPos.containing(e)) ? 0 : Vec3.atCenterOf(q).distanceToSqr(e); if (d < least) { least = d; best = q.immutable(); }
		}
		return best;
	}
	private void unbury2() {
		var p = j.mc.player; if (!p.isInWall()) return; pick.breakChain(); j.halt(); BlockPos last = null; j.releaseAll(); int back = 0;
		try {
			for (int n = 0; n < 600 && !j.dead && (p.isInWall() || coming()); n++) {
				BlockPos c = p.isInWall() ? choke() : null; if (c == null) { j.halt(); j.release(j.mc.options.keyAttack); last = null; j.tick(); continue; } BlockState b = j.level.getBlockState(c);
				if (!c.equals(last)) { j.say("dig free", Printer.name(b) + " at " + c.toShortString()); last = c; int t = pick.tool(b); if (t >= 0 && t < 9 && t != p.getInventory().getSelectedSlot()) pick.take(t); }
				BlockPos in = BlockPos.containing(p.getEyePosition()); // only the ear touches it: back to the middle of its own cell is a step, digging it out takes ten times as long and hurts all the while
				if (!c.equals(in) && back < 12) { back++; j.release(j.mc.options.keyAttack); j.steer(in.getX() + .5 - p.getX(), in.getZ() + .5 - p.getZ(), false); j.tick(); last = null; continue; } j.halt();
				if (!c.equals(in)) { Pick.Aim a = pick.see(c); if (a != null) j.look(a.yaw(), a.pitch()); else { Vec3 d = Vec3.atCenterOf(c).subtract(p.getEyePosition()); j.look((float) Printer.Job.yaw(d.x, d.z), (float) Printer.Job.pitch(d)); } }
				j.hold(j.mc.options.keyAttack); j.tick();
			}
		} finally { if (!j.dead) j.release(j.mc.options.keyAttack); s.touch(j.feet()); s.touch(j.feet().above()); }
	}
	private void unbury1() {
		if (!j.pr().oldHands) { unbury2(); return; }
		var p = j.mc.player; if (!p.isInWall()) return; BlockState b = j.level.getBlockState(BlockPos.containing(p.getEyePosition())); j.say("dig free", Printer.name(b)); int t = pick.tool(b); if (t >= 0 && t < 9 && b.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL)) pick.take(t);
		try { for (int n = 0; n < 600 && !j.dead && (p.isInWall() || coming()); n++) { if (p.isInWall()) j.hold(j.mc.options.keyAttack); else j.release(j.mc.options.keyAttack); j.tick(); } } finally { if (!j.dead) j.release(j.mc.options.keyAttack); }
	}
	/** Reason to go home before something runs out, or null. */
	private String turnBack() {
		if (quick) return j.mc.player.getFoodData().getFoodLevel() <= 2 && j.survival.foods().isEmpty() ? "hungry, and nothing to eat" : null;
		if (Ready.off || home == null) return null;
		if (j.age - wayAt > 200 || wayFrom.distManhattan(j.feet()) > 16) measureWay();
		return Ready.turnBack(j, waySeconds, wayDig, wayDig / 16, 10, Rations.Work.MINE);
	}
	private long wayAt = -9999; private BlockPos wayFrom = BlockPos.ZERO; /** The way home as it was last measured: seconds, and blocks to break on it. */ double waySeconds; int wayDig;
	/**
	 * The way home as back() goes it: along the trail, from each place to the earliest one that lies close by, on foot or through the rock, whichever is quicker. Only a tunnel it crawled through has to be dug.
	 * The trail is sorted into boxes of 8 blocks, so that a long one costs no more than one look at each cell.
	 */
	private void measureWay() {
		wayAt = j.age; wayFrom = j.feet(); int dig = 0, rock = Math.min(200, shaft.rock(wayFrom.getY())); double ticks = 0; Map<BlockPos, Integer> first = new HashMap<>();
		for (int i = 0; i < trail.size(); i++) { BlockPos t = trail.get(i); first.putIfAbsent(new BlockPos(t.getX() >> 3, t.getY() >> 3, t.getZ() >> 3), i); }
		int at = trail.size() - 1; BlockPos here = j.feet();
		while (at > 0) {
			BlockPos b = new BlockPos(here.getX() >> 3, here.getY() >> 3, here.getZ() >> 3); int to = at - 1;
			for (BlockPos q : BlockPos.betweenClosed(b.offset(-1, -1, -1), b.offset(1, 1, 1))) to = Math.min(to, first.getOrDefault(q, to));
			BlockPos t = trail.get(to); int far = here.distManhattan(t), along = at - to;
			int low = 0; for (int k = to; k < at; k += 4) if (!shaft.open(trail.get(k).above())) low += Math.min(4, at - k); // too low to stand in: every fourth cell is looked at
			low = Math.min(low, 2 * far); dig += low; ticks += Math.min(Math.max(far, along) * Shaft.WALK + low * rock, far * (Shaft.WALK + 2 * rock));
			at = to; here = t;
		}
		int rest = here.distManhattan(home); if (rest > 1) { dig += 2 * rest; ticks += rest * (Shaft.WALK + 2 * rock); } // the oldest part of a very long trail is forgotten
		wayDig = dig; waySeconds = ticks / 20;
	}
	private void recoverPick() {
		boolean was = j.survival.active; j.survival.active = true;
		try { if (pick.tool(ore) < 0) { j.survival.fresh(Items.IRON_PICKAXE); if (pick.tool(ore) < 0) j.survival.fresh(Items.STONE_PICKAXE); pick.forget(); } }
		catch (Printer.Stopped | Printer.Halt | Alarm | Hot | Falling stop) { throw stop; } catch (Throwable t) { BlueprintMod.LOG.warn("pick recovery", t); }
		finally { j.survival.active = was; }
	}
	/** Rock that piles up in the bag while it digs. */
	static final List<Item> RUBBLE = new ArrayList<>(Pick.PLUGS); static { RUBBLE.add(Items.GRAVEL); }
	/** How much of each the player had when the trip began: that much always stays. */ private final Map<Item, Integer> rock0 = new HashMap<>(); private BlockState ore;
	int free() { return (int) j.bag().stream().filter(ItemStack::isEmpty).count(); }
	/** Makes room: joins half stacks, throws out what the player marked as junk and the rock it dug up itself on this trip. What the player brought stays, and one stack to shut holes with. */
	private boolean empty() {
		var c = BlueprintMod.care; int keep = pick.plug(); List<Integer> out = new ArrayList<>(); var l = j.bag(); Map<Item, Integer> left = new HashMap<>();
		for (int i = 0; i < l.size(); i++) { ItemStack t = l.get(i); if (i == keep || t.isEmpty()) continue; Integer mine = rock0.get(t.getItem()); int now = left.computeIfAbsent(t.getItem(), j::count); if (c.isJunk(t)) out.add(i); else if (mine != null && now - t.getCount() >= mine) { out.add(i); left.put(t.getItem(), now - t.getCount()); } }
		if (out.isEmpty() && j.halves() == 0) return false; if (!out.isEmpty()) j.turn(heading.getOpposite().toYRot(), -30, 40, 3); // thrown back the way it came, not into the tunnel ahead
		if (!j.openBag("make room: half stacks joined, junk and dug rock out")) return false;
		for (int i : out) j.bagClick(Printer.Job.place(i), 1, net.minecraft.world.inventory.ContainerInput.THROW);
		for (int i = l.size() - 1; i > 0; i--) for (int k = 0; k < i; k++) { ItemStack a = l.get(i), b = l.get(k); if (a.isEmpty() || a.getCount() >= a.getMaxStackSize()) break; if (b.isEmpty() || b.getCount() >= b.getMaxStackSize() || !ItemStack.isSameItemSameComponents(a, b)) continue; j.bagClick(Printer.Job.place(i), 0, net.minecraft.world.inventory.ContainerInput.PICKUP); j.bagClick(Printer.Job.place(k), 0, net.minecraft.world.inventory.ContainerInput.PICKUP); if (!j.mc.player.inventoryMenu.getCarried().isEmpty()) j.bagClick(Printer.Job.place(i), 0, net.minecraft.world.inventory.ContainerInput.PICKUP); }
		j.closeBag(); j.filling.thrown(); j.say("made room", out.size() + " stacks out, " + free() + " slots free"); return free() >= 2;
	}
	/** Worn plain pickaxes joined, when that is a better deal than the one that could be made (null: none can). True when no new one is needed now. */
	private boolean joinPicks(Item made, double seconds) {
		boolean ok = Mend.instead(j, t -> t.is(net.minecraft.tags.ItemTags.PICKAXES) && Tasks.allowed(t) && t.isCorrectToolForDrops(ore), 30 + home.distManhattan(j.feet()) / 2, made, made == null ? Double.POSITIVE_INFINITY : seconds);
		pick.forget(); return ok && pick.tool(ore) >= 0;
	}
	/** A new pickaxe made where it stands, only from what is in the bag: sticks, planks or logs, and three cobblestone or cobbled deepslate (iron ingots only when the ore needs iron). Never a trip for wood or iron from down here. True when the bag then holds a pickaxe for the ore. */
	private boolean newPick() {
		if (ore == null || homing) return false; Item head = null, made = null;
		for (Item h : new Item[]{Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.IRON_INGOT}) { /* stone when stone will do: the player's iron only for ore that needs it */ Item r = h == Items.IRON_INGOT ? Items.IRON_PICKAXE : Items.STONE_PICKAXE; if (j.count(h) >= 3 && new ItemStack(r).isCorrectToolForDrops(ore)) { head = h; made = r; break; } }
		double takes = made == null ? 0 : Mind.meter.seconds("craft", BlueprintAccounting.id(made), 1, 8) + (head == Items.IRON_INGOT ? 3 * Mind.meter.seconds("gather", "minecraft:raw_iron", 1, 60) : 0);
		if (head == null) return joinPicks(null, 0); if (joinPicks(made, takes)) return true; BlockPos f = j.feet(); boolean table = false; for (BlockPos q : BlockPos.betweenClosed(f.offset(-4, -2, -4), f.offset(4, 2, 4))) if (j.level.getBlockState(q).is(Blocks.CRAFTING_TABLE)) { table = true; break; }
		int need = (table || j.count(Items.CRAFTING_TABLE) > 0 ? 0 : 4) + (j.count(Items.STICK) >= 2 ? 0 : 2); Item planks = null; for (ItemStack t : j.bag()) if (t.is(net.minecraft.tags.ItemTags.PLANKS) && (planks == null || j.count(t.getItem()) > j.count(planks))) planks = t.getItem();
		if (need > 0 && (planks == null || j.count(planks) < need)) { int i = j.find(x -> x.is(net.minecraft.tags.ItemTags.LOGS)); Item log = i < 0 ? null : j.bag().get(i).getItem(), pl = log == null ? null : j.gather.planks(log); for (int n = 0; pl != null && n < 2 && j.count(pl) < need; n++) if (!j.gather.craft(log, pl, new int[]{1})) break; if (pl != null && j.count(pl) >= need) planks = pl; }
		if (need > 0 && (planks == null || j.count(planks) < need)) return joinPicks(null, 0); j.releaseAll(); j.say("make", "a new " + new ItemStack(made).getHoverName().getString() + " here, from what is in the bag");
		if (j.count(Items.STICK) < 2 && !j.gather.craft(planks, Items.STICK, new int[]{1, 3})) return false;
		if (!table && j.count(Items.CRAFTING_TABLE) == 0 && !j.gather.craft(planks, Items.CRAFTING_TABLE, new int[]{1, 2, 3, 4})) return false;
		if (!table && home.distManhattan(f) > 8 && j.pr().oldHands) pick.table(heading); // in a niche in the wall, out of the tunnel's way; otherwise Survival sets it down itself
		boolean ok = j.survival.recipe(made, head, head, head, null, Items.STICK, null, null, Items.STICK); pick.forget(); if (!ok) pick.no("could not make a new pickaxe"); else if (!j.pr().oldHands) j.survival.fold(); return pick.tool(ore) >= 0;
	}
	int light(BlockPos p) { return Math.max(j.level.getBrightness(LightLayer.BLOCK, p), j.level.getBrightness(LightLayer.SKY, p) - (j.level.isDarkOutside() ? 11 : 0)); }
	private Direction heading = Direction.NORTH;
	/** No torches: he does not want them placed, and the trip does not need them (Sight sees a few blocks round the eyes in the dark). */
	void light() { }
	/** Every few ticks while it mines. Switched to fighting, the Printer's own defence does this. */
	void watch() {
		if (j.mc.player == null) return; perils.tick(); if (perils.acting()) return; onWay.tick(); stroll(); pace(); Recall.survey(j); if (j.age % 5 == 0) glimpse();
		if (on && !handling && !j.inventory && j.mc.gui.screen() == null && !j.mc.player.onGround() && !j.mc.player.isInWater() && !j.mc.player.onClimbable() && j.mc.player.fallDistance > 4 && j.count(Items.WATER_BUCKET) > 0) throw new Falling();
		if (on && j.mc.player.onGround()) step();
		if (on && !handling && !homing0()) { BlockPos f = j.feet(); for (BlockPos c : List.of(f, f.above())) for (Direction d : Direction.values()) { BlockPos q = c.relative(d); if (s.lava(q) || s.lava(c)) throw new Hot(s.lava(c) ? c : q); } }
		if (!on || handling || j.age % 4 != 0 || j.inventory || j.mc.gui.screen() != null || !j.mc.player.onGround()) return; var p = j.mc.player; if (p.isOnFire() && p.isInLava()) throw new Printer.Halt("in lava");
		if (BlueprintMod.care.fighting()) return; Mob near = null; for (Mob m : j.level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(12), m -> m instanceof Enemy && m.isAlive() && !m.getType().toShortString().equals("enderman"))) { double d = m.distanceTo(p); if (!m.hasLineOfSight(p) || d > 5 && !Sight.onScreen(j.mc, m.getEyePosition().subtract(p.getEyePosition()))) continue; if (near == null || d < near.distanceTo(p)) near = m; }
		if (near != null) throw new Alarm(near);
	}
	private Vec3 stood; private float turnedYaw, turnedPitch; private int paced, idle, turned, moved, holding; private double walkedNow;
	/** What the hands, the feet and the view did in the last ticks, summed up in the decision log: so that a run can be set against a recording of the player. */
	private void pace() {
		var p = j.mc.player; Vec3 at = p.position(); float yaw = p.getYRot(), pitch = p.getXRot(); if (stood == null) { stood = at; turnedYaw = yaw; turnedPitch = pitch; return; }
		double way = Math.hypot(at.x - stood.x, at.z - stood.z); boolean go = way > .02, look = Stance.angle(turnedYaw, turnedPitch, yaw, pitch) > .3, held = j.held.contains(j.mc.options.keyAttack) || j.held.contains(j.mc.options.keyUse);
		paced++; if (go) moved++; if (look) turned++; if (held) holding++; if (!go && !look && !held && !j.inventory) idle++; if (way < 5) walkedNow += way; stood = at; turnedYaw = yaw; turnedPitch = pitch;
		if (paced < 200) return; com.google.gson.JsonObject o = new com.google.gson.JsonObject(); o.addProperty("pace", paced); o.addProperty("idle", idle); o.addProperty("turned", turned); o.addProperty("moved", moved); o.addProperty("held", holding); o.addProperty("blocks", Math.round(walkedNow * 100) / 100.0); j.chose(o); paced = idle = turned = moved = holding = 0; walkedNow = 0;
	}
	/** On errands that do not look round by themselves (fetching from a chest, walking to the site): what comes into view on the way is remembered. */
	private void glimpse() { if (on || j.survival.active || j.gather.busy || Gather.auto || j.mc.gui.screen() != null || j.mc.player.getDeltaMovement().horizontalDistance() < .08) return; s.look(j.mc); }
	boolean handling; private final Map<BlockPos, Long> danger = new HashMap<>(); private List<BlockPos> sculk = List.of(); private int sculkAt = -1;
	private boolean keepOut(BlockPos p) {
		if (ghosts.contains(p) || ghosts.contains(p.above())) return true;
		if (homing) return false; if (barred.contains(p) || barred.contains(p.above())) return true; for (var e : danger.entrySet()) if (e.getValue() > j.age && e.getKey().distSqr(p) < 16) return true; if (closed.contains(p) || closed.contains(p.above())) return true;
		for (BlockPos q : sculk) { double d = q.distSqr(p); if (d < 144 && (leaving == null || d < q.distSqr(leaving) - 1)) return true; } return false;
	}
	private static final Set<Block> SCULK = Set.of(Blocks.SCULK, Blocks.SCULK_VEIN, Blocks.SCULK_SENSOR, Blocks.SCULK_SHRIEKER, Blocks.SCULK_CATALYST);
	/** Sculk means the warden. The list is made again only when a sculk block was seen or went away (the index's stamp for those kinds), not after every change anywhere. */
	private boolean sculk() { if (leaving != null) return false; int st = s.stamp(SCULK::contains); if (sculkAt != st) { sculkAt = st; sculk = s.all(SCULK::contains, b -> true); if (sculk.size() > 40) { List<BlockPos> few = new ArrayList<>(); for (BlockPos q : sculk) if (few.stream().noneMatch(f -> f.distSqr(q) < 9)) few.add(q); sculk = few; } } for (BlockPos q : sculk) if (q.distSqr(j.feet()) < 196) return true; return false; }
	/** A wall between the character and the mob, then the work goes on elsewhere. */
	private void handle(Alarm a) {
		handling = true; alarms++; j.releaseAll(); var p = j.mc.player; String what = a.mob.getType().toShortString(); j.say("shut out", what); log.add("alarm: " + what + " at " + a.mob.blockPosition().toShortString());
		try {
			danger.put(a.mob.blockPosition(), j.age + 1200); for (int n = 0; n < 3; n++) {
				Vec3 d = a.mob.position().subtract(p.position()); Direction w = Direction.getNearest((int) Math.round(d.x * 8), 0, (int) Math.round(d.z * 8), heading); BlockPos c = j.feet().relative(w); boolean ok = true;
				for (BlockPos q : List.of(c, c.above())) if (j.level.getBlockState(q).getCollisionShape(j.level, q).isEmpty()) { if (pick.put(q)) closed.add(q); else ok = false; }
				if (!a.mob.isAlive() || !a.mob.hasLineOfSight(p)) return; if (!ok) break;
			}
			// open ground: back into its own tunnel, and the tunnel shut behind it
			for (int n = 0; n < 3 && a.mob.isAlive() && a.mob.hasLineOfSight(p); n++) {
				int at = trail.lastIndexOf(j.feet()); if (at < 0) at = trail.size() - 1; int k = at; while (k > 0 && (trail.get(k).distManhattan(j.feet()) < 3 || !narrow(trail.get(k)))) k--; if (k <= 0) break;
				BlockPos t = trail.get(k), ahead = trail.get(Math.min(trail.size() - 1, k + 1)); j.say("back into the tunnel", what); walk(t); if (!j.feet().equals(t)) break;
				for (BlockPos q : List.of(ahead.above(), ahead)) if (j.level.getBlockState(q).getCollisionShape(j.level, q).isEmpty() && pick.put(q)) closed.add(q);
			}
			if (!a.mob.isAlive() || !a.mob.hasLineOfSight(p)) return;
			if (a.mob.distanceTo(p) < 6) throw new Printer.Halt("a " + what + " has seen the character and fighting is switched off: take control");
		} finally { handling = false; }
	}
	/** One cell wide and two high, as its own tunnels are: shut with two blocks. */
	private boolean narrow(BlockPos c) { int open = 0; for (Direction d : Direction.Plane.HORIZONTAL) if (j.level.getBlockState(c.relative(d)).getCollisionShape(j.level, c.relative(d)).isEmpty()) open++; return open <= 2 && !j.level.getBlockState(c.above(2)).getCollisionShape(j.level, c.above(2)).isEmpty(); }
	/** Work that goes on after a mob was shut out. */
	private boolean calmly(BooleanSupplier work) { for (int n = 0; n < 6; n++) try { return work.getAsBoolean(); } catch (Alarm a) { handle(a); } catch (Hot h) { cool(h.at); } catch (Falling f) { clutch(); } return false; }
	private boolean homing0() { return false; }
	/** Lava that had to be shut out lately, and when. */ private final Map<BlockPos, Long> plugged = new LinkedHashMap<>();
	void hot(BlockPos at) { if (!j.pr().oldHands) plugged.put(at.immutable(), j.age); }
	/** The third time close together within half a minute: a lake lies along here, and the next block may let it in over the head. Nobody tunnels along that: all of it is kept away from. */
	private boolean lake() {
		if (homing || plugged.size() < 3) return false; plugged.values().removeIf(t -> j.age - t > 600); BlockPos me = j.feet(); List<BlockPos> l = plugged.keySet().stream().filter(q -> q.closerThan(me, 8)).toList(); if (l.size() < 3) return false;
		for (BlockPos q : l) danger.put(q, j.age + 12000); plugged.clear(); j.say("lava lake", "shut out " + l.size() + " times here: away from it"); flee(l.getLast()); pick.why = "a lava lake along here"; return true;
	}
	/** Lava beside the character: a block into it at once, or away from it. */
	private void cool(BlockPos at) { handling = true; try { j.releaseAll(); j.say("lava beside", at.toShortString()); leaks++; hot(at); if (!pick.put(at)) flee(at); else log.add("shut lava at " + at.toShortString()); } finally { handling = false; } }

	/** Water under the feet before the ground comes: the bucket aimed straight down and used as soon as the ground is in reach, then the water taken back up. */
	void clutch() {
		handling = true; var p = j.mc.player; try {
			j.releaseAll(); if (!j.select(Items.WATER_BUCKET)) return; j.say("water bucket", "falling, " + (int) p.fallDistance + " blocks so far"); boolean poured = false;
			for (int n = 0; n < 80 && !p.onGround() && !p.isInWater(); n++) { j.look(p.getYRot(), 90); if (!poured && p.getXRot()>82 && j.mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && h.getDirection()==Direction.UP && h.getBlockPos().getX()==p.getBlockX() && h.getBlockPos().getZ()==p.getBlockZ() && h.getLocation().distanceTo(p.getEyePosition()) < 4.4) { j.click(j.mc.options.keyUse); poured = true; } else j.tick(); }
			if (!poured) return; for (int n = 0; n < 20 && !p.onGround() && !p.isInWater(); n++) j.tick(); log.add("water bucket used while falling at " + j.feet().toShortString());
			if (p.isInWater() && j.select(Items.BUCKET)) { int had = j.count(Items.WATER_BUCKET); j.turn(p.getYRot(), 90, 10, 3); j.click(j.mc.options.keyUse); for (int n = 0; n < 10 && j.count(Items.WATER_BUCKET) == had; n++) j.tick(); }
		} finally { handling = false; }
	}

	// ---- moving ----
	/** Goes this way, digging what is in it. False: something turned out different; what was learned is remembered, the next way is planned with it. */
	boolean follow(List<BlockPos> path) {
		int i = 0; if (!j.edgeHeld) j.release(j.mc.options.keyShift); unbury();
		for (int guard = 0; i < path.size() - 1 && guard < path.size() * 3; guard++) {
			if (lake()) return false;
			BlockPos me = j.feet(); int at = path.indexOf(me); if (at < 0) return off("off the way at " + me.toShortString()); i = at; if (i == path.size() - 1) break; int k = i; while (k + 1 < path.size() && k - i < 20 && shaft.walks(path.get(k), path.get(k + 1))) k++;
			int from = i; if (k > i && straight(path, i, k)) i = k; // on the level it goes on digging from here, and the feet come after by themselves
			else if (k > i) { heading = Shaft.way(path.get(k - 1), path.get(k)); boolean ok = walk(path.get(k), next(path, k)); BlockPos begun = onWay.held(); if (begun != null) finishCut(begun); step(); if (!ok) return false; i = k; if (!homing || light(j.feet().above()) <= 1) light(); chores(); continue; }
			Direction d = Shaft.way(path.get(i), path.get(i + 1)); heading = d; int dy = path.get(i + 1).getY() - path.get(i).getY(), far = 1, most = dy == 0 ? 4 : 3; light();
			while (far < most && i + far + 1 < path.size() && Shaft.way(path.get(i + far), path.get(i + far + 1)) == d && path.get(i + far + 1).getY() - path.get(i + far).getY() == dy) far++;
			LinkedHashSet<BlockPos> need = new LinkedHashSet<>(); for (int m = i; m < i + far; m++) { need.addAll(Shaft.cells(path.get(m), path.get(m + 1))); if (m + 2 < path.size() && path.get(m + 2).getY() > path.get(m + 1).getY()) need.add(path.get(m + 1).above(2)); }
			lane = dy == 0 && !homing && !j.pr().oldHands ? List.copyOf(path.subList(from, i + far + 1)) : null; try { if (!clear(need, Shaft.cells(path.get(i), path.get(i + 1)))) return false; } finally { lane = null; if (!j.dead) j.halt(); } if (from != i) chores(); BlockPos b = path.get(i + 1);
			if (!shaft.floor(b)) { if (s.get(b.below()) == null) glance(b.below()); if (!shaft.floor(b) && s.get(b.below()) != null && (!pick.put(b.below()) || !shaft.floor(b))) { shaft.noFill.add(b.below()); return off("no floor at " + b.toShortString()); } }
			if (!shaft.walks(path.get(i), b)) { if (s.get(b.below()) == null) { glance(b.below()); if (s.get(b.below()) == null) { j.tick(); glance(b.below()); } if (s.get(b.below()) == null) return off("too dark to see the floor at " + b.below().toShortString() + ", light " + light(b.below()) + " " + light(b)); } for (BlockPos c : Shaft.cells(path.get(i), b)) if (!s.knows(c)) glance(c); if (!shaft.walks(path.get(i), b)) return off("cannot step to " + b.toShortString()); }
			// on the move, on the way down: it walks on into the next stair while it already breaks the one after, as a player does, instead of clear, stop, step
			if (dy < 0 && !homing && i + 2 < path.size() && Shaft.way(b, path.get(i + 2)) == d && path.get(i + 2).getY() < b.getY() && shaft.walks(path.get(i), b)) {
				List<BlockPos> ahead = Shaft.cells(b, path.get(i + 2)); j.hold(j.mc.options.keyUp); try { clear(ahead, List.of()); } finally { j.release(j.mc.options.keyUp); }
			}
		}
		return j.feet().equals(path.getLast());
	}
	/** Open and level from here to there, not further than the arm still reaches past it, and straight on behind it there is something to dig. */
	private boolean straight(List<BlockPos> path, int i, int k) {
		if (homing || j.pr().oldHands || k - i > 3 || k + 1 >= path.size()) return false; Direction d = Shaft.way(path.get(k), path.get(k + 1));
		for (int m = i; m <= k; m++) if (Shaft.way(path.get(m), path.get(m + 1)) != d || path.get(m + 1).getY() != path.get(m).getY()) return false;
		return true;
	}
	/** The cells the feet may follow into while the hands dig further on; null: they stay where they are. */
	private List<BlockPos> lane;
	/** In every tick of the digging: one step on, when the next column is open and its floor was seen and carries. */
	private void stroll() {
		List<BlockPos> l = lane; if (l == null || j.dead || handling || j.fight.busy() || perils.acting() || j.inventory || j.mc.gui.screen() != null || j.mc.player.isUsingItem() || !j.mc.player.onGround()) return;
		BlockPos me = j.feet(); int at = l.indexOf(me); if (at < 0) { j.halt(); return; } step(); int to = at;
		if (at + 1 < l.size()) { BlockPos n = l.get(at + 1); if ((crawling() ? shaft.open(n) : shaft.walks(me, n)) && shaft.floor(n) && s.get(n.below()) != null && pick.leak(n) == null && !keepOut(n) && !hangs(n)) to = at + 1; }
		double x = l.get(to).getX() + .5 - j.mc.player.getX(), z = l.get(to).getZ() + .5 - j.mc.player.getZ(); if (to == at && Math.hypot(x, z) < .2) { j.halt(); return; } j.steer(x, z, false);
	}
	/** Sand or gravel is on its way into this cell, or hangs loose right over it: nobody walks in under that. */
	private boolean hangs(BlockPos n) { return !j.pr().oldHands && (pick.falling(n) || s.falls(n.above()) || s.falls(n.above(2)) && s.open(n.above())); }
	/** What stands in the next two steps behind this cell: it may be begun while the feet are still walking up to it. */
	private List<BlockPos> next(List<BlockPos> path, int k) {
		List<BlockPos> l = new ArrayList<>(); if (homing) return l;
		for (int m = k; m + 1 < path.size() && m < k + 2; m++) for (BlockPos c : Shaft.cells(path.get(m), path.get(m + 1))) if (!shaft.open(c) && s.knows(c) && !l.contains(c)) l.add(c);
		return l;
	}
	/** The same checks as before a cut from a stand, and stricter: nothing that could fall or run in, and something to shut a hole with when it is not known what lies behind. */
	private boolean mayOnTheWay(BlockPos p) {
		BlockState b = j.level.getBlockState(p); if (b.isAir() || !b.getFluidState().isEmpty() || j.want.containsKey(p) || j.level.getBlockEntity(p) != null || pick.ticks(b) >= 1 << 20 || s.falls(p) || s.falls(p.above()) || keepOut(p) || ghosts.contains(p)) return false;
		BlockPos me = j.feet(); if (p.getX() == me.getX() && p.getZ() == me.getZ()) return false; boolean known = true;
		for (Direction d : Direction.values()) { BlockPos q = p.relative(d); if (s.wet(q)) return false; known &= s.knows(q); }
		return known || pick.plugCount() > 0;
	}
	/** The walk is over and the block it had begun is still there: the button stays down until it is gone. */
	private void finishCut(BlockPos p) { if (!pick.cut(p)) { ghost(p); return; } if (pick.leak(p) != null) { leaks++; pick.calm(p); } }
	/** Notes why a way was given up. */
	private boolean off(String why) { pick.no(why); return false; }
	private void glance(BlockPos c) { pick.breakChain(); Vec3 d = Vec3.atCenterOf(c).subtract(j.mc.player.getEyePosition()); j.turn((float) Printer.Job.yaw(d.x, d.z), (float) Printer.Job.pitch(d), 30, 3); j.tick(); s.into(j.mc, c); }
	/** Opens these cells as far as they can be reached from here, the next one always the one that needs the least turning. True when those that matter now are open and dry. */
	boolean clear(Collection<BlockPos> cells, Collection<BlockPos> must) {
		if (!clear1(cells, must)) return false; if (j.pr().oldHands) return true;
		for (int again = 0; again < 16 && !j.dead; again++) { // what comes down after the digging is dug from here too, not over the head
			boolean fell = false; for (BlockPos c : must) { for (int n = 0; n < 20 && !j.dead && pick.falling(c); n++) { fell = true; j.halt(); j.tick(); } s.touch(c); fell |= !shaft.open(c); }
			if (!fell) return true; if (!clear1(cells, must)) return false;
		}
		return true;
	}
	private boolean clear1(Collection<BlockPos> cells, Collection<BlockPos> must) {
		List<BlockPos> left = new ArrayList<>(cells); boolean dry = true;
		int need = 0; for (BlockPos c : cells) if (!shaft.open(c)) need++;
		boolean chain = need > 2; if (chain) pick.beginChain();
		try {
			while (dry) { left.removeIf(shaft::open); BlockPos best = null; double turn = 1e9; for (BlockPos c : left) { BlockState b = j.level.getBlockState(c); if (b.isAir()) { glance(c); continue; } Pick.Aim a = pick.see(c); if (a == null) continue; double v = a.turn() + 8 * c.distManhattan(j.feet()) - (must.contains(c) ? 30 : 0); if (v < turn) { turn = v; best = c; } } if (best == null) break; BlockState was = j.level.getBlockState(best); if (!pick.cut(best)) { ghost(best); if (must.contains(best)) return false; left.remove(best); continue; } left.remove(best); if (!j.level.getBlockState(best).isAir() && j.level.getBlockState(best).getBlock() == was.getBlock()) { ghosts.add(best.immutable()); Dug.refuse(j, best); pick.why = "ghost block at " + best.toShortString(); j.say("ghost", "blocked at " + best.toShortString() + ": keeping away from it"); continue; } if (pick.leak(best) != null) { leaks++; dry = pick.calm(best); if (dry && lake()) return false; if (!dry) { log.add("shut " + best.toShortString() + ": " + pick.why); if (j.level.getBlockState(best).getCollisionShape(j.level, best).isEmpty() && (s.lava(best) || pick.leak(best) != null && s.lava(pick.leak(best)))) flee(best); } } }
			for (BlockPos c : must) if (!shaft.open(c)) { ghosts.add(c.immutable()); pick.why = "could not open " + c.toShortString() + (pick.why.isEmpty() ? "" : " (" + pick.why + ")"); return false; } return dry;
		} finally { if (chain) pick.endChain(); }
	}
	boolean walk(BlockPos to) { return walk(to, List.of()); }
	private boolean walk(BlockPos to, List<BlockPos> ahead) { Mind.Run timed = Mind.begin("walk", "", j.age); BlockPos from = j.feet(); boolean ok = walk1(to, ahead); if (from.distManhattan(to) > 3) timed.end(ok, ok ? from.distManhattan(to) : 0, 0, j.age); return ok; }
	private boolean walk1(BlockPos to, List<BlockPos> ahead) { for (int n = 0; n < 2; n++) { if (j.feet().equals(to)) return true; var f = Planner.flood(j.level, j.feet(), j.feet(), 26, null, 1, j::breathe); if (!f.contains(to)) return off("no way to walk to " + to.toShortString()); boolean ok = onWay.walk(to, f, ahead, this::mayOnTheWay, pick::went); if (ok && j.feet().equals(to)) return true; } if (!j.dead) j.release(j.mc.options.keyAttack); pick.why = "did not arrive at " + to.toShortString(); return false; }
	/** To this cell, on known ways when there are any, through the rock when that is shorter. */
	boolean go(BlockPos to) { return go(to::equals, Shaft.to(to), 1 << 20); }
	boolean go(Predicate<BlockPos> goal, ToIntFunction<BlockPos> far, int limit) {
		BlockPos tried = null; for (int n = 0; n < 40; n++) {
			if (goal.test(j.feet())) return true; List<BlockPos> path = j.feet().equals(tried) ? null : still(goal); // the last plan while nothing it relied on changed; a new search only when it did, or when it failed without a move
			if (path == null) { List<BlockPos> walk = shaft.find(j.feet(), goal, far, false, 20000, limit); int w = walk == null ? limit : shaft.found; List<BlockPos> dig = w < 60 ? null : shaft.find(j.feet(), goal, far, true, walk == null ? 60000 : 6000, walk == null ? limit : w * 9 / 10); path = dig != null ? dig : walk; }
			if (path == null) { pick.why = "no way"; Mind.events.fire(Events.Type.PATH_BLOCKED, j.age, "mining", Recall.at(j.feet()), 0); if (!homing && haunted()) throw new Relog("relog needed: no way around ghost block at " + ghostly()); return false; } lastWay = path; tried = j.feet(); List<BlockPos> way = path; int before = s.changes; BlockPos was = j.feet(); if (calmly(() -> follow(way)) && goal.test(j.feet())) return true; if (before == s.changes && was.equals(j.feet())) { if (n > 2 && !homing) return false; j.moved(5); if (n > 8) return false; }
		}
		return false;
	}

	/** The last way planned, kept to be used again. */ private List<BlockPos> lastWay;
	/** The rest of the last way from where the feet are now, if it still ends at the goal and every step of it still costs what a step may: nothing it was planned from has changed (no new lava, water, hole or mob in the way). */
	private List<BlockPos> still(Predicate<BlockPos> goal) {
		if (lastWay == null || !goal.test(lastWay.getLast())) return null; int i = lastWay.indexOf(j.feet()); if (i < 0 || i >= lastWay.size() - 1) return null; List<BlockPos> rest = new ArrayList<>(lastWay.subList(i, lastWay.size()));
		for (int k = 0; k + 1 < rest.size(); k++) if (shaft.cost(rest.get(k), rest.get(k + 1), true) < 0) return null; return rest;
	}
	/** Every cell it stood on since it set out, in order: the way back is the way it came, in short hops, with shortcuts where it knows them. */
	final List<BlockPos> trail = new ArrayList<>();
	private void step() { BlockPos f = j.feet(); if (trail.isEmpty() || !trail.getLast().equals(f)) trail.add(f); if (trail.size() > 20000) trail.subList(0, 5000).clear(); }
	/** Lava that could not be shut: back the way it came, a few steps away from it, at once. */
	private void flee(BlockPos from) {
		j.say("get away", "lava at " + from.toShortString()); danger.put(from, j.age + 6000); for (int i = trail.size() - 1; i >= 0; i--) { BlockPos t = trail.get(i); if (t.distManhattan(from) >= 5) { walk(t); return; } }
	}
	boolean back(BlockPos to) { pick.spend = true; try { return back1(to); } finally { pick.spend = false; } }
	private boolean back1(BlockPos to) {
		for (int n = 0; n < 400; n++) {
			BlockPos me = j.feet(); if (me.equals(to)) return true; if (to.distManhattan(me) < 24 && go(to::equals, Shaft.to(to), 1 << 16)) return true;
			int near = -1; for (int i = trail.size() - 1; i >= 0; i--) if (near < 0 || trail.get(i).distManhattan(me) < trail.get(near).distManhattan(me)) near = i; if (near < 0) return go(to);
			int k = near; for (int i = 0; i < near; i++) if (trail.get(i).distManhattan(me) <= 12) { k = i; break; } if (k == near && k > 0) k--; /* the earliest point of the trail close by: loops are cut short */ BlockPos t = k == 0 ? to : trail.get(k); BlockPos was = me;
			List<BlockPos> seg = new ArrayList<>(); for (int i = near; i >= k && near - k < 40; i--) if (seg.isEmpty() || !seg.getLast().equals(trail.get(i))) seg.add(trail.get(i)); boolean steps = seg.size() > 1 && seg.getFirst().equals(me); for (int i = 0; steps && i + 1 < seg.size(); i++) { BlockPos a = seg.get(i), b = seg.get(i + 1); steps = Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1 && Math.abs(a.getY() - b.getY()) <= 1; }
			if (steps && calmly(() -> follow(seg))) continue;
			if (!go(t::equals, Shaft.to(t), 1 << 16)) { if (!go(t::equals, Shaft.to(t), 1 << 18) && j.feet().equals(was)) { trail.subList(Math.max(0, k), trail.size()).clear(); if (trail.isEmpty()) return go(to); } }
		}
		return j.feet().equals(to);
	}

	// ---- ores ----
	/** How many ticks one ore of this kind is worth: about what it takes to find the next one. */
	int worth(Ore o) { int w = worth0(o); if (w <= 0) return 0; return start && w < (o == target ? 1500 : 400) ? (o == target ? 1500 : 400) : w; }
	int worth0(Ore o) { if (o == target) return plan == null ? 800 : plan.followTicks();
		if (!others) { // on the way to diamonds: iron for a second pickaxe and the armour, and coal to melt it, when it lies close to the way
			if (j.pr().oldHands || !quick || target != Ore.DIAMOND && (target != Ore.IRON || o != Ore.COAL)) return 0; return o == Ore.IRON && j.count(Items.RAW_IRON) + j.count(Items.IRON_INGOT) < 24 ? 200 : o == Ore.COAL && j.count(Items.COAL) < 8 ? 120 : 0;
		} if (o == Ore.COAL && j.count(Items.COAL) < 16 && j.count(Items.STICK) > 0) return 200; return switch (o) { case DIAMOND -> 1500; case EMERALD -> 600; case GOLD, LAPIS -> 160; case IRON -> 140; case REDSTONE -> 100; case COAL -> 60; case COPPER -> 40; }; }
	/** From this cell the block can be got at, and its drop lands within reach. */
	private static boolean beside(BlockPos c, BlockPos p) { int side = Math.abs(c.getX() - p.getX()) + Math.abs(c.getZ() - p.getZ()), y = p.getY() - c.getY(); return side == 1 && y >= -1 && y <= 2; }
	/** Takes every ore that was seen and is worth the way, also what shows up behind it, round corners too. */
	void veins() {
		if (homing) return; for (int n = 0; n < 200; n++) {
			chores(); BlockPos me = j.feet(), best = null; List<BlockPos> way = null; int cost = 1 << 20; List<BlockPos> l = new ArrayList<>(); Map<BlockPos, Integer> most = new HashMap<>(); for (var e : s.ores.entrySet()) { BlockPos p = e.getKey(); int w = worth(Ore.of(e.getValue())); if (w > 0 && !failed.contains(p) && !keepOut(p) && 4 * p.distManhattan(me) < 3 * w && 4 * p.distManhattan(me) < limit(p, Ore.of(e.getValue()), w, most) && (!start || p.distManhattan(me) <= 24) && pick.ticks(e.getValue()) < 1 << 20) l.add(p); }
			l.sort(Comparator.comparingInt(p -> p.distManhattan(me))); int tried = 0; for (BlockPos p : l) { if (4 * (p.distManhattan(me) - 3) > cost || ++tried > 8) break; int limit = Math.min(cost, limit(p, Ore.of(s.get(p)), worth(Ore.of(s.get(p))), most)); if (beside(me, p)) { best = p; way = List.of(me); break; } List<BlockPos> q = shaft.find(me, c -> beside(c, p), c -> Math.max(0, 4 * (c.distManhattan(p) - 3)), true, 3000, limit); if (q != null && shaft.found < cost) { cost = shaft.found; best = p; way = q; } else if (q == null && tried > 1 && limit < cost) failed.add(p); /* only too dear for now, beside a nearer one: it is looked at again */ }
			if (best == null) { lastOre = null; /* the rest of that vein cannot be had */ return; } List<BlockPos> w = way; BlockPos p = best; j.say("go for", Printer.name(s.get(p)) + " at " + p.toShortString()); int changes = s.changes; if (w.size() > 1 && !calmly(() -> follow(w)) && !beside(j.feet(), p)) { if (changes == s.changes || n > 150) failed.add(p); tries.merge(p, 1, Integer::sum); if (tries.get(p) > 4) failed.add(p); continue; }
			if (calmly(() -> take(p))) veins++; else failed.add(p);
		}
	}
	/** Most ticks the way to this ore may cost: how much of the vein is seen, how much is still wanted, what the pickaxe is good for, the longer way home and the room in the bag (SideVein). seen: worked out once per look. */
	private int limit(BlockPos p, Ore o, int worth, Map<BlockPos, Integer> seen) {
		Integer had = seen.get(p); if (had != null) return had; boolean wanted = o == target; List<BlockPos> vein = new ArrayList<>(List.of(p)); // the ores of this kind that touch each other
		for (int i = 0; i < vein.size() && vein.size() < 12; i++) for (BlockPos q : BlockPos.betweenClosed(vein.get(i).offset(-1, -1, -1), vein.get(i).offset(1, 1, 1))) { BlockState b = s.ores.get(q); if (b != null && Ore.of(b) == o && !vein.contains(q)) vein.add(q.immutable()); }
		int room = free() * 64; for (ItemStack t : j.bag()) if (t.is(o.drop)) room += t.getMaxStackSize() - t.getCount(); BlockPos h = home == null ? j.feet() : home;
		SideVein.Choice c = SideVein.judge(worth, wanted, vein.size(), wanted ? Math.max(amount - got(o), sameVein(p) ? 1 : 0) : 64, pick.left(), 8 + wayDig * 6 / 5 /* as turnBack counts it: what it still mines for, it also takes */, shaft.rock(p.getY()), Shaft.WALK * (p.distManhattan(h) - j.feet().distManhattan(h)), room);
		if (!c.go()) j.note("vein left", p, Printer.name(s.ores.get(p)) + ": " + c.why()); for (BlockPos q : vein) seen.put(q, c.limit()); return c.limit();
	}
	private final Map<BlockPos, Integer> tries = new HashMap<>();
	/** Breaks the ore, first what is in front of it, and picks up what falls out. */
	private boolean take(BlockPos p) {
		for (int n = 0; n < 6; n++) {
			if (pick.see(p) != null) { Item drop = Ore.of(j.level.getBlockState(p)) == null ? null : Ore.of(j.level.getBlockState(p)).drop; if (!pick.cut(p)) { ghost(p); return false; } if (drop == target.drop) lastOre = p.immutable(); if (pick.leak(p) != null) { leaks++; if (!pick.calm(p)) return true; } if (drop != null) {
     pickUp(p, drop);
     // A diagonal ore can be hidden by the block we just broke. Inspect the
     // exposed faces from the pickup position before leaving the vein.
     if (!homing && (got(target)<amount || !quick) && p.distSqr(j.feet())<16) {
      glance(p);
      // A foot-height ore can have a cap hiding diagonal neighbours.
      BlockPos cap=p.above();
      if(!start && method!=Way.CAVE && drop==target.drop && p.getY()==j.feet().getY()
         && s.solid(cap) && s.get(cap).is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
         && !s.falls(cap.above()) && !keepOut(cap) && !j.want.containsKey(cap)
         && pick.see(cap)!=null && !clear(List.of(cap),List.of(cap)))return true;
      for (Direction side : Direction.values()) {
       BlockPos q=p.relative(side);
       if (s.open(q) && q.distSqr(j.feet())<12) s.into(j.mc,q);
      }
     }
    }
    return true; }
			Vec3 eye = j.mc.player.getEyePosition(); if (!(j.level.clip(new net.minecraft.world.level.ClipContext(eye, Vec3.atCenterOf(p), net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, j.mc.player)) instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK) return false;
			BlockPos q = h.getBlockPos(); if (q.equals(p)) return false; if (!pick.cut(q)) { ghost(q); return false; } if (pick.leak(q) != null) { leaks++; if (!pick.calm(q)) return false; }
		}
		return false;
	}
	private List<ItemEntity> lying(BlockPos p, Item it) { return j.level.getEntitiesOfClass(ItemEntity.class, new AABB(p).inflate(3, 4, 3), e -> e.isAlive() && e.getItem().is(it)); }
	private void pickUp(BlockPos p, Item it) { int had = j.count(it); pickUp1(p, it); int now = j.count(it); if (now > had) Mind.events.fire(Events.Type.DROP_TAKEN, j.age, Recall.id(it), Recall.at(j.feet()), now - had); }
	private void pickUp1(BlockPos p, Item it) {
		for (int n = 0; n < 12 && lying(p, it).isEmpty(); n++) j.tick(); int have = j.count(it);
		for (int n = 0; n < 4; n++) {
			for (int t = 0; t < 14 && !lying(p, it).isEmpty() && lying(p, it).getFirst().distanceTo(j.mc.player) < 2; t++) j.tick(); var l = lying(p, it); /* a drop out of reach: walk to it at once, no standing about */ if (l.isEmpty()) return; ItemEntity e = l.getFirst(); BlockPos at = e.blockPosition(); int near = n > 1 ? 0 : 1;
			List<BlockPos> way = shaft.find(j.feet(), c -> Math.abs(c.getX() - at.getX()) + Math.abs(c.getZ() - at.getZ()) <= near && at.getY() - c.getY() >= 0 && at.getY() - c.getY() <= 2, Shaft.to(at), true, 1500, 250); if (way == null) return; if (way.size() > 1 && !follow(way)) return; j.until(() -> lying(p, it).isEmpty() || j.count(it) > have, 4); // until it is picked up, not a fixed wait
		}
	}

	// ---- down, and the tunnels ----
	/** First steps on the way down that failed without a move: the search goes round them. */
	private final Set<BlockPos> stuck = new HashSet<>();
	void down() {
		var avoid0 = shaft.avoid; stuck.clear(); shaft.avoid = avoid0.or(stuck::contains); if (j.count(Items.WATER_BUCKET) > 0) j.hotbar(Items.WATER_BUCKET); // ready in the hand row in case of a fall
		try { down1(); } finally { shaft.avoid = avoid0; stuck.clear(); }
	}
	private void down1() {
		int y = plan.level(); j.say("go down", "to level " + y); int tries = 0, asides = 0, best = Integer.MAX_VALUE; long deeper = j.age; int deepest = Integer.MAX_VALUE;
		while (j.feet().getY() != y) {
			if (quick && y - j.feet().getY() > 3) { int from = j.feet().getY(); calmly(() -> lift(y)); if (j.feet().getY() > from) { veins(); continue; } }
			int still = Math.abs(j.feet().getY() - y); if (still < deepest) { deepest = still; deeper = j.age; } else if (quick && j.age - deeper > 900) throw new Home("not a level deeper in 45 s"); // to and fro in a cave or round water: another place is quicker
			if (quick && !j.pr().oldHands && j.feet().getY() - y >= 3) { int from = j.feet().getY(); ceiling = false; calmly(() -> plunge(y)); if (j.feet().getY() < from) { veins(); continue; } if (ceiling && asides++ < 5) { ceiling = false; j.say("over a cave", "to the side, not round its own feet"); if (away(10)) { veins(); continue; } } }
			chores(); BlockPos me = j.feet(); if (Math.abs(me.getY() - y) < best) { best = Math.abs(me.getY() - y); tries = 0; } /* failures count from the last new depth: a long way down may have many small ones */ List<BlockPos> path = tries == 0 ? twoWide(me, Math.max(y, me.getY() - (quick && !j.pr().oldHands ? 4 : 16))) : null; /* straight down first; the search only where that stops or failed */ if (path != null) j.say("straight down", "two wide, " + (path.size() - 1) + " levels planned"); if (path == null) for (int part : new int[]{16, 6, 2}) { int h = me.getY() > y ? Math.max(y, me.getY() - part) : Math.min(y, me.getY() + part); if ((path = shaft.find(me, c -> c.getY() == h, toward(shaft.toLevel(h)), true, 6000, 1 << 20)) != null) break; }
			if (path == null) { int dir = me.getY() > y ? -1 : 1; path = shaft.find(me, c -> (c.getY() - me.getY()) * dir > 0 && (y - c.getY()) * dir >= 0, shaft.toLevel(y), true, 30000, 1 << 20); if (path == null) pick.why = "no way down found from " + me.toShortString() + " (" + shaft.noFill.size() + " holes it will not fill)"; } /* any cell lower, with more searching, before it walks aside */ // in pieces: further down nothing is known yet
			List<BlockPos> way = path; if (path == null || !calmly(() -> follow(way))) { if (path != null && path.size() > 1 && j.feet().equals(me)) { stuck.add(path.get(1)); pick.no("not that way again: " + path.get(1).toShortString() + ", " + pick.why); } /* the same first step fails again without a move: another way */ if (++tries % 10 == 0) pick.no("way down, try " + tries + ": " + pick.why); if (tries > 40) { if (ghosts.stream().anyMatch(q -> j.pr().oldHands || q.closerThan(j.feet(), 6))) throw new Relog("relog needed: no way down around ghost block at " + ghosts.iterator().next().toShortString()); throw new Home("no safe way down from " + j.feet().toShortString() + ": " + pick.why); } if (path == null) { side(tries); } }
			if (sculk()) throw new Home("sculk seen: this is where the warden lives"); veins();
		}
	}
	/**
	 * The way down a player takes: straight down, two blocks wide. Standing beside the hole it breaks the block under the other column, sees what lies under that before it drops in,
	 * and next time the other way round: two blocks a level instead of three for stairs, no walking aside, and never the block it stands on.
	 * Planned straight out, without a search, from what was seen; it stops before lava, water or a drop under the next floor (follow() looks at each floor before stepping on it),
	 * and the search takes over from there. The column pair lies towards the chosen chunk.
	 */
	private List<BlockPos> twoWide(BlockPos me, int toY) {
		if (toY >= me.getY()) return null; Direction first = heading; if (aim != null && (aim.getX() != me.getX() || aim.getZ() != me.getZ())) first = Direction.getNearest(aim.getX() - me.getX(), 0, aim.getZ() - me.getZ(), heading);
		List<BlockPos> best = null; for (Direction w0 : new Direction[]{first, first.getClockWise(), first.getCounterClockWise(), first.getOpposite()}) {
			List<BlockPos> path = new ArrayList<>(List.of(me)); BlockPos a = me; Direction w = w0;
			while (a.getY() > toY) { BlockPos b = a.relative(w).below(); if (shaft.cost(a, b, true) < 0 || under(b.below()) || s.lava(b.below(2))) break; path.add(b); a = b; w = w.getOpposite(); }
			if (best == null || path.size() > best.size()) best = path; if (a.getY() <= toY) break;
		}
		return best.size() > 1 ? best : null;
	}
	/**
	 * The same two columns, but three levels at a time, which is as deep as one can drop unhurt: five blocks for three levels instead of six, and one step instead of three. The floor is seen before the drop, as always.
	 * There is no way back up without a pillar, so only on a trip that does not come back. True: it got further down. It ends where something else than plain rock comes, and the careful way goes on from there.
	 */
	private boolean over(String why, boolean went) { j.say("one at a time", why); if (!j.dead) j.release(j.mc.options.keyShift); return went; }
	private boolean plunge(int toY) {
		boolean went = false; Direction side = null; BlockPos stood = null; int turned = 0; pick.why = ""; j.release(j.mc.options.keyShift); // still down from setting something up: crouched, the feet stop at the edge
		for (int guard = 0; guard < 60; guard++) {
			unbury(); chores(); if (sculk()) return went; if (!j.pr().oldHands && !firm()) return over("no firm ground", went); BlockPos a = j.feet(); if (a.getY() - toY < 3 || !j.mc.player.onGround()) return went; if (!j.pr().oldHands && s.loose(a.below(), false)) return over("on loose gravel", went); if (!a.equals(stood)) side = null;
			List<Direction> ways = side != null ? List.of(side) : List.of(heading, heading.getClockWise(), heading.getCounterClockWise(), heading.getOpposite()); BlockPos b = null; String no = "";
			for (Direction d : ways) { BlockPos q = a.relative(d); boolean ok = true; for (int k = 1; k >= -3 && ok; k--) { BlockPos c = q.above(k); BlockState x = s.get(c); ok = !keepOut(c) && !ghosts.contains(c) && !loose(c, a) && (x == null || shaft.open(c) || x.getFluidState().isEmpty() && pick.ticks(x) < 1 << 20 && !s.falls(c)); if (!ok) no = (x == null ? "?" : Printer.name(x)) + " at " + c.toShortString() + (keepOut(c) ? ", kept away from" : loose(c, a) ? ", loose beside it" : ""); } if (ok && !s.falls(q.above(2)) && !s.wet(q.above(2))) { b = q; side = d; break; } }
			if (b == null) { if (side != null && !j.pr().oldHands) { side = null; stood = null; if (went && turned++ < 6) continue; } return over("in the way: " + no, went); } // the other three sides before it goes on the slow way
			if (!j.pr().oldHands) brink(b, .86);
			for (int k = 1; k >= -3; k--) {
				BlockPos c = b.above(k); if (s.get(c) == null) glance(c); if (shaft.open(c)) continue; BlockState x = s.get(c); if (x == null || !x.getFluidState().isEmpty() || pick.ticks(x) >= 1 << 20 || s.falls(c)) return over((x == null ? "not seen" : Printer.name(x)) + " at " + c.toShortString(), went);
				if (!pick.cut(c)) { ghost(c); return over("would not break: " + c.toShortString(), went); } if (pick.leak(c) != null) { leaks++; pick.calm(c); return over("leak", went); }
			}
			int drop = 3; if (!j.pr().oldHands && (s.get(b.below(4)) == null || shaft.open(b.below(4)))) brink(b, .7); /* leaning over: from there the bottom shows */ if (!j.pr().oldHands) while (drop < 6 && (s.get(b.below(drop + 1)) != null || see(b.below(drop + 1))) && shaft.open(b.below(drop + 1))) drop++; // a small hollow below: down to its floor
			if (drop > (j.mc.player.getHealth() >= 14 ? 5 : 3)) { ceiling = true; return over("a cave below, too deep to drop into", went); }
			BlockPos f = b.below(drop + 1); if (s.get(f) == null) glance(f); if (drop > 3) for (Direction d : Direction.Plane.HORIZONTAL) if (s.lava(f.relative(d)) || s.lava(f.above().relative(d))) return over("lava beside the floor at " + f.toShortString(), went);
			if (!s.solid(f) || under(f) || s.lava(f.below()) || !j.pr().oldHands && s.loose(f, false)) return over("no good floor at " + f.toShortString(), went);
			if (guard % 8 == 0) j.say("three at a time", "down to " + toY); j.release(j.mc.options.keyAttack); j.release(j.mc.options.keyShift); j.pr().track.fall = drop + .1;
			try { for (int n = 0; n < 40 && !(j.mc.player.onGround() && j.feet().getY() <= b.getY() - drop); n++) { double x = b.getX() + .5 - j.mc.player.getX(), z = b.getZ() + .5 - j.mc.player.getZ(); if (Math.hypot(x, z) < .12) j.halt(); else j.steer(x, z, false); j.tick(); } } finally { j.pr().track.fall = 2.9; if (!j.dead) j.halt(); }
			stood = b.below(drop); if (!j.feet().equals(stood)) return j.feet().getY() < a.getY() || went; went = true; step(); side = side.getOpposite();
			if (s.ores.keySet().stream().anyMatch(p -> Ore.of(s.get(p)) == target && p.distManhattan(j.feet()) < 8)) return true; // what it came for: taken on the way
		}
		return went;
	}
	/** Up to the edge of the hole: from the middle of its own block only a narrow strip of the third block down can be seen. */
	private void brink(BlockPos b, double near) {
		j.hold(j.mc.options.keyShift); j.crouched(true, 2); // crouched the feet stop at the edge, whatever is behind it
		for (int n = 0; n < 8; n++) { double x = b.getX() + .5 - j.mc.player.getX(), z = b.getZ() + .5 - j.mc.player.getZ(); if (Math.max(Math.abs(x), Math.abs(z)) < near) break; j.steer(Math.abs(x) > Math.abs(z) ? x : 0, Math.abs(z) >= Math.abs(x) ? z : 0, false); j.tick(); }
		j.halt(); j.ticks(1);
	}
	private boolean see(BlockPos c) { glance(c); return s.get(c) != null; }
	/** The roof of a big cave: no way down here, and the next block beside it is no better. */ private boolean ceiling;
	/** Standing on the rim of a block with nothing under the middle of the feet: back onto the block, crouched. False: there is none. */
	private boolean firm() {
		BlockPos a = j.feet(); if (!j.mc.player.onGround() || !j.level.getBlockState(a.below()).getCollisionShape(j.level, a.below()).isEmpty()) return true; BlockPos to = null; double least = 9;
		for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) { BlockPos c = a.offset(x, 0, z); if (!Planner.standable(j.level, c)) continue; double d = Math.hypot(c.getX() + .5 - j.mc.player.getX(), c.getZ() + .5 - j.mc.player.getZ()); if (d < least) { least = d; to = c; } }
		if (to == null) return false; j.say("back from the edge", "to " + to.toShortString()); j.hold(j.mc.options.keyShift); j.crouched(true, 2);
		for (int n = 0; n < 30; n++) { double x = to.getX() + .5 - j.mc.player.getX(), z = to.getZ() + .5 - j.mc.player.getZ(); if (Math.hypot(x, z) < .2) break; j.steer(x, z, false); j.tick(); } j.halt(); j.release(j.mc.options.keyShift); return j.feet().equals(to);
	}
	/** Is there sand or gravel beside this cell with nothing under it? One block broken next to it and it all comes down. */
	private boolean loose(BlockPos c, BlockPos from) { for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos q = c.relative(d); if (!q.equals(from) && s.falls(q) && s.open(q.below())) return true; } return false; }
	/** What lies under a floor it is about to stand on: lava, water, or nothing with more nothing below. */
	private boolean under(BlockPos f) { BlockState b = s.get(f); return b != null && (!b.getFluidState().isEmpty() || b.isAir() && s.open(f.below())); }
	/** Nothing goes on here: some blocks to the side, then again. */
	private void side(int n) { for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos g = j.feet().relative(Direction.from2DDataValue(d.get2DDataValue() + n), 4 + n % 8); List<BlockPos> p = shaft.find(j.feet(), g::equals, Shaft.to(g), true, 2000, 2000); if (p != null && calmly(() -> follow(p))) return; } }

	int rows, length;
	/** True while it takes the ore it can already see where it was started. */ private boolean start; /** The middle of the chunk chosen for this trip, at the plan's level; null: where it stands. */ BlockPos aim;
	/** Ore already seen within 24 blocks at the start is taken first; no look-around spin at the surface. */
	private void startOres() {
		if (homing) return;
		BlockPos h = j.feet().above();
		long n = s.ores.entrySet().stream().filter(e -> e.getKey().distManhattan(h) <= 24).map(e -> Ore.of(e.getValue())).filter(o -> o != null && worth(o) > 0).count();
		if (n == 0) return;
		start = true;
		try { j.say("ore in sight", n + " blocks within 24, taken first"); veins(); }
		finally { start = false; }
	}
	/** Of the 4 chunks it can walk to (its own and the three nearest), the one that suits this trip best: ore of the kind asked for already seen there counts most,
	 *  other ore that is worth taking next, lava near the tunnel level and chunks finished before count against, and so does the way there. Every score is logged. */
	BlockPos pickChunk() {
		BlockPos me = j.feet(); int cx = chunk(me.getX()), cz = chunk(me.getZ()), ox = spot(me.getX()) >= 8 ? 1 : -1, oz = spot(me.getZ()) >= 8 ? 1 : -1, y = plan.level();
		BlockPos best = null; double top = -1e18; StringBuilder log = new StringBuilder();
		for (int[] c : new int[][]{{cx, cz}, {cx + ox, cz}, {cx, cz + oz}, {cx + ox, cz + oz}}) {
			BlockPos mid = new BlockPos(c[0] * 16 + 8, y, c[1] * 16 + 8); double v = 0; int want = 0, lava = 0;
			for (var e : s.ores.entrySet()) { BlockPos p = e.getKey(); if (chunk(p.getX()) != c[0] || chunk(p.getZ()) != c[1]) continue; Ore o = Ore.of(e.getValue()); if (o == null) continue; if (o == target) { want++; v += 400 - 4 * Math.abs(p.getY() - y); } else v += worth0(o) / 4.0; }
			for (BlockPos q : BlockPos.betweenClosed(c[0] * 16, y - 2, c[1] * 16, c[0] * 16 + 15, y + 3, c[1] * 16 + 15)) if (s.lava(q)) lava++;
			v -= 60 * lava + 40 * perils.feared(mid); if (finished(new BlockPos(c[0] * 16, y, c[1] * 16))) v -= 1e9; else if (begun(mid)) v += 150; /* on where it stopped, unless ore is seen elsewhere */ v -= 2 * (Math.abs(mid.getX() - me.getX()) + Math.abs(mid.getZ() - me.getZ())); // the way across
			log.append(String.format(Locale.ROOT, " [%d,%d] %s %.0f (%d %s seen, %d lava)", c[0], c[1], finished(new BlockPos(c[0] * 16, y, c[1] * 16)) ? "done" : "", v, want, target.key(), lava));
			if (v > top) { top = v; best = mid; }
		}
		j.say("chunk chosen", (best == null ? "none" : best.toShortString()) + " of" + log); return best;
	}
	/** The way down leans towards the chosen chunk, so the staircase runs straight there instead of turning about. */
	private ToIntFunction<BlockPos> toward(ToIntFunction<BlockPos> level) { BlockPos a = aim; if (a == null) return level; return p -> level.applyAsInt(p) + Math.min(60, (Math.abs(p.getX() - a.getX()) + Math.abs(p.getZ() - a.getZ())) / 2); }
	// ---- chunks: every block shown once, every chunk once ----
	/** The chunk a block is in. floorDiv, not plain division: block -1 is in chunk -1 at spot 15. */
	static int chunk(int v) { return Math.floorDiv(v, 16); }
	/** The spot inside the chunk (0 to 15). */
	static int spot(int v) { return v & 15; }
	/** A tunnel row on every world Z that is a multiple of the plan's spacing (rock between plus one), so the rows of neighbouring chunks line up. */
	static boolean tunnelRow(int z, int gap) { return Math.floorMod(z, Math.max(1, gap)) == 0; }
	/** Chunk offsets of a spiral: legs of 1, 1, 2, 2, 3, 3..., turning east, south, west, north. Each lands on a chunk that touches the last. */
	static List<int[]> spiral(int rings) {
		List<int[]> out = new ArrayList<>(List.of(new int[]{0, 0}));
		int[][] dir = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
		int x = 0, z = 0, d = 0, total = (2 * rings + 1) * (2 * rings + 1);
		for (int leg = 1; out.size() < total; leg++)
			for (int rep = 0; rep < 2; rep++, d = (d + 1) % 4)
				for (int i = 0; i < leg && out.size() < total; i++) {
					x += dir[d][0]; z += dir[d][1];
					if (Math.max(Math.abs(x), Math.abs(z)) <= rings) out.add(new int[]{x, z});
				}
		return out;
	}
	/** Chunks already finished, by world, dimension, Y and chunk X and Z. */
	// The game tests rebuild the same coordinates between independent scenarios.
 // Only those disposable worlds set a scope. Real worlds retain persistent history.
 static String fixtureScope="";
 private static Set<String> done; private static java.nio.file.Path doneFile;
	private String chunkKey(BlockPos p) { return fixtureScope + j.place + "|" + j.level.dimension().identifier() + "|" + p.getY() + "|" + chunk(p.getX()) + "|" + chunk(p.getZ()) + "|pitch=" + rowPitch; }
	private static void readDone() {
		if (done != null) return; done = new HashSet<>(); doneFile = BlueprintMod.dir.resolve("mined-chunks.json");
		try { if (java.nio.file.Files.exists(doneFile)) for (var e : com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(doneFile)).getAsJsonObject().getAsJsonArray("done")) done.add(e.getAsString()); }
		catch (Exception e) { BlueprintMod.LOG.warn("Could not read {}: every chunk is mined again", doneFile, e); done.clear(); }
	}
	private static void writeDone() {
		var o = new com.google.gson.JsonObject(); var a = new com.google.gson.JsonArray(); done.stream().sorted().forEach(a::add); o.add("done", a);
		try { java.nio.file.Files.createDirectories(doneFile.getParent()); var t = doneFile.resolveSibling(doneFile.getFileName() + ".tmp"); java.nio.file.Files.writeString(t, o.toString()); java.nio.file.Files.move(t, doneFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
		catch (java.io.IOException e) { BlueprintMod.LOG.warn("Could not save {}", doneFile, e); }
	}
	private boolean finished(BlockPos p) { readDone(); return done.contains(chunkKey(p)); }
	/** Rows of this chunk are partly dug, in this session or an earlier one. */
	private boolean begun(BlockPos p) { int x = chunk(p.getX()) * 16; return Dug.book.get().begun(Dug.where(j), p.getY(), x, x + 15, zs(chunk(p.getZ()) * 16, rowPitch)); }
	private static List<Integer> zs(int z0, int gap) { List<Integer> l = new ArrayList<>(); for (int z = z0; z < z0 + 16; z++) if (tunnelRow(z, gap)) l.add(z); return l; }
	private void finish(BlockPos p) { readDone(); if (done.add(chunkKey(p))) writeDone(); }

	/** At most this many tunnels in one trip, as before the chunks came. Enough ore ends it sooner: chores() goes home then. */
	static final int MOST_ROWS = 400;
	/**
	 * Strips of whole chunks in a spiral round the start. The plan sets the shape: its tunnel length, rounded to whole chunks, is the width of a strip
	 * (each tunnel runs the full width), and its rock between tunnels sets the row spacing. Rows are snaked from the corner nearest to the character.
	 * It goes on ring after ring until it has the ore it came for (chores() says so), the tunnels run out, or something sends it home.
	 */
	private String rows(Direction d) {
		int wide = Math.max(1, Math.round(plan.length() / 16f)), gap = rowPitch;
		BlockPos here = new BlockPos(j.feet().getX(), plan.level(), j.feet().getZ()), start = aim != null && (finished(j.feet()) || begun(aim) && !begun(here)) ? aim : j.feet(); int sx = Math.floorDiv(chunk(start.getX()), wide) * wide, sz = chunk(start.getZ());
		j.say("tunnels", (wide * 16) + " long (plan " + plan.length() + "), " + (gap-1) + " blocks of rock between, chunks in a spiral, level " + plan.level() + " (" + plan.from() + ")");
		// Orient the spiral once at the first exit. Starting on the west
  // edge should not require traversing the entire strip again.
  int signX=0,signZ=0;
  for (int[] off : spiral(RINGS)) {
   if(signX==0 && (off[0]!=0||off[1]!=0)){
    signX=j.feet().getX()<sx*16+wide*8?-1:1;
    signZ=j.feet().getZ()<sz*16+8?-1:1;
   }
   BlockPos corner = new BlockPos((sx + signX*off[0] * wide) * 16, plan.level(), (sz + signZ*off[1]) * 16);
			if (finished(corner, wide)) { j.say("chunks done before", corner.toShortString()); continue; }
			String end = strip(corner, wide, gap);
			
   if(end.equals("no rows")||end.equals("out of reach"))continue; // what is left there stays open for another trip
   if (!end.equals("done")) return end;
			for (int k = 0; k < wide; k++) finish(corner.east(16 * k));
		}
		return "every chunk near here is mined at this level";
	}
	/** Rings of the spiral: far more than one trip needs, so the ore asked for or the row limit ends it first. */
	static final int RINGS = 12;
	private boolean finished(BlockPos corner, int wide) { for (int k = 0; k < wide; k++) if (!finished(corner.east(16 * k))) return false; return true; }
	/** One strip of chunks at this level: a row on every gap-th Z, each the full width of the strip, snaked, from the corner nearest to the character. */
	private String strip(BlockPos corner, int wide, int gap) {
		BlockPos me = j.feet(); int x0 = corner.getX(), z0 = corner.getZ(), x1 = x0 + 16 * wide - 1, len = 16 * wide;
		boolean crawl = trapdoor() >= 0 && (j.pr().oldHands || plan.level() < 0 && Game.crawlPays(pick.ticks(Game.rock(plan.level())))); // in plain stone, and with a quick pickaxe, digging two high is faster than crawling
		List<Integer> zs = zs(z0, gap);
		if(zs.isEmpty())return "no rows";
        boolean north = me.getZ() <= z0 + 7, west = me.getX() <= (x0 + x1) / 2;
		if (!north) java.util.Collections.reverse(zs);
		j.say("chunk", corner.toShortString() + " (" + wide + " wide): " + zs.size() + " tunnels, " + (north ? "from the north" : "from the south") + ", " + (west ? "from the west" : "from the east") + ", I am at " + me.toShortString() + " spot " + spot(me.getX()) + "," + spot(me.getZ()));
        // A strip begun earlier goes on at its nearest open end; a new one is snaked from the corner.
        var book=Dug.book.get();
        String in=Dug.where(j);
        int y=plan.level();
        Set<BlockPos> before=Set.copyOf(pick.dug);
        boolean looked=!book.begun(in,y,x0,x1,zs);
        int px=looked?(west?x0:x1):me.getX(),pz=looked?zs.getFirst():me.getZ();
        if(!looked){
            stands(x0,x1,zs,before);
            j.say("strip resumed",book.open(in,y,x0,x1,zs,System.currentTimeMillis()).stream().mapToInt(Strips.Piece::length).sum()+" of "+zs.size()*len+" blocks still to dig");
        }
        BlockPos edge=null;
        Set<blueprint.mod.core.Cell> shut=new HashSet<>(); // ends that lava or a cave keeps it from: the other end or another row is next, a few times
        while(true){
            var piece=book.next(in,y,x0,x1,zs,px,pz,System.currentTimeMillis(),shut::contains);
            if(piece==null)break;
            int z=piece.z();len=piece.length();
            BlockPos from=new BlockPos(piece.from(),y,z);
            chores();
            // Resume at the previous endpoint after following a vein. Cut the connector
            // straight across the end, never diagonally through the next branch.
            if(edge!=null&&edge.getX()==from.getX()&&Math.abs(z-edge.getZ())==gap){
                if(!j.feet().equals(edge)&&!go(edge::equals,Shaft.to(edge),1500))return "cannot resume at "+edge.toShortString();
                int steps=Math.abs(z-edge.getZ());
                int linked=tunnel(z>edge.getZ()?Direction.SOUTH:Direction.NORTH,steps);
                length+=linked;
                if(linked<steps&&haunted())throw new Relog("relog needed: ghost block blocked the connector at "+j.feet().toShortString());
                // lava or a cave right at the end of the row: another way to the next one below, or its other end
            }
            if(!j.feet().equals(from)&&!go(from::equals,Shaft.to(from),6000)){
                Dug.refuse(j,from);shut.add(Recall.cell(from));
                if(shut.size()>=MOST_SHUT)return "could not reach tunnel at "+from.toShortString();
                edge=null;px=j.feet().getX();pz=j.feet().getZ();
                continue;
            }
            if(!looked){
                looked=true;
                if(stands(x0,x1,zs,before)>0){px=from.getX();pz=z;continue;} // filled since: what it had to dig on the way here shows it
            }
            Dug.mark(j,from,from);
            Direction way=piece.to()>=piece.from()?Direction.EAST:Direction.WEST;
            int n=crawl&&trapdoor()>=0?crawlRow(way,len-1):-1;
            n=Math.max(0,n);
            // It got up for ore over or under the tunnel: that first, then down again with the next trapdoor.
            while(saw&&n<len-1&&!sculk()){
                saw=false;veins();chores();
                BlockPos on=from.relative(way,n);
                if(trapdoor()<0||len-1-n<8||!j.feet().equals(on)&&!go(on::equals,Shaft.to(on),1500))break;
                n+=Math.max(0,crawlRow(way,len-1-n));
            }
            if(n<len-1){
                // standUp may retreat several cells. Resume at the last cleared cell.
                BlockPos resume=from.relative(way,n);
                if(!j.feet().equals(resume)&&!go(resume::equals,Shaft.to(resume),1500))return "cannot resume row at "+resume.toShortString();
                n+=tunnel(way,len-1-n);
            }
            length+=n;rows++;
            if(sculk())return "sculk seen: this is where the warden lives";
            if(n<len-1){ Dug.refuse(j,from.relative(way,n+1)); if(haunted()) throw new Relog("relog needed: no way around ghost block at "+ghostly()+" (blocked row at "+j.feet().toShortString()+")");
                shut.add(Recall.cell(from.relative(way,n+1)));
                if(shut.size()>=MOST_SHUT||rows>=MOST_ROWS)return "blocked row at "+j.feet().toShortString();
                j.say("row blocked","at "+from.relative(way,n+1).toShortString()+", on elsewhere");
                edge=null;px=j.feet().getX();pz=j.feet().getZ();
                veins();
                continue;
            }
            edge=from.relative(way,len-1);px=edge.getX();pz=z;
            Dug.mark(j,from,edge);
            veins();chores();
            if (rows >= MOST_ROWS) return MOST_ROWS + " tunnels dug";
		}
		return shut.isEmpty()||book.open(in,y,x0,x1,zs,System.currentTimeMillis()).isEmpty()?"done":"out of reach";
	}
	/** So many ends of tunnels in one strip may be shut before the trip ends. */
	private static final int MOST_SHUT = 6;

	/** Holds the marks of this strip against what was seen. before: what was broken before it came to this strip; the rest it had to break on the way there. How many blocks have to be dug again. */
	private int stands(int x0, int x1, List<Integer> zs, Set<BlockPos> before) {
		int n = Dug.book.get().check(Dug.where(j), plan.level(), x0, x1, zs, c -> { BlockPos p = Recall.pos(c); return pick.dug.contains(p) && !before.contains(p) ? Boolean.FALSE : s.knows(p) ? (Boolean) !s.solid(p) : null; });
		if (n > 0) j.say("strip was filled", n + " blocks are dug again"); return n;
	}

	/** Rows of crawl tunnels: 2 blocks of rock between them, so every block between two rows is seen from one of them. */
	static final int CRAWL_GAP = 3;
	/** A trapdoor in the bag that opens by hand (iron ones do not), or -1. */
	int trapdoor() { return j.find(x -> x.getItem() instanceof BlockItem bi && bi.getBlock().defaultBlockState().is(net.minecraft.tags.BlockTags.WOODEN_TRAPDOORS)); }
	boolean crawling() { return j.mc.player.getBoundingBox().getYsize() < 1; }
	/**
	 * A tunnel one block high, crawled through. To lie down it hangs a trapdoor at head height on the wall ahead, opens it, steps under it and shuts it: the game then lets the character only crawl.
	 * Every block broken then shows four new ones (above, below and both sides) against three for a tunnel two high, and crawling costs no hunger.
	 * Ore at the sides is taken on the way; ore above and below is remembered and taken after the row, standing. At the end of the row it breaks the block over its head and stands up.
	 * -1: it could not lie down here (no wall for the trapdoor, it would not shut), and the row is dug two high instead.
	 */
	int crawlRow(Direction d, int len) {
		int slot = trapdoor(); BlockPos f = j.feet().relative(d), t = f.above(), w = t.relative(d); if (slot < 0 || len < 3) return -1; heading = d; j.releaseAll();
		if (!clear(List.of(t, f), List.of(t, f))) return -1; if (!s.knows(w)) glance(w); if (!s.solid(w) || s.falls(w) || !shaft.floor(f)) return -1; // the wall the trapdoor hangs on stays as the tunnel's roof
		if (!j.pr().oldHands && (slot = trapdoor()) < 0) return -1; // the digging may have put another tool in its place
		BlockState door = Block.byItem(j.bag().get(slot).getItem()).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d.getOpposite()).setValue(BlockStateProperties.HALF, Half.BOTTOM);
		j.say("crawl tunnel", "trapdoor at " + t.toShortString()); if (!pick.place(t, slot, door)) return -1; Gather.ours.add(t.immutable()); /* its own: nobody lives here */ if (!toggle(t, true)) return -1;
		if (!inch(f) || !toggle(t, false)) return -1; for (int n = 0; n < 10 && !crawling(); n++) j.tick(); if (!crawling()) { toggle(t, true); pick.no("did not lie down under the trapdoor"); return -1; }
		int done = 1; saw = false; boolean chain = !j.pr().oldHands; if (chain) pick.beginChain(); try {
            while(done<len&&!saw){
                BlockPos at=f.relative(d,done-1);
                boolean more=done+1<len;
                if(!calmly(()->chain?crawl2(d,at,more):crawl1(d,at)) || !j.feet().equals(at.relative(d)))break;
                done++;Dug.mark(j,f,at.relative(d));
            }
        } finally { if (chain) pick.endChain(); if (!j.dead) standUp(d); }
		return done;
	}
	/** One cell on, crawling: the block ahead broken (never with lava beside it), a floor under it, a step in, ore at the sides taken. */
	private boolean crawl1(Direction d, BlockPos expected) {
		chores(); if(!j.feet().equals(expected))return false; BlockPos next = expected.relative(d); for (Direction e : Direction.values()) if (s.lava(next.relative(e))) return off("lava beside " + next.toShortString());
		if (!s.open(next)) { if (!s.knows(next)) glance(next); if (s.wet(next) || !pick.cut(next)) { ghost(next); return false; } if (pick.leak(next) != null && !pick.calm(next)) return false; }
		if (!shaft.floor(next)) { if (s.get(next.below()) == null) glance(next.below()); if (!shaft.floor(next) && !(pick.put(next.below()) && shaft.floor(next))) return off("no floor at " + next.toShortString()); }
		if (!inch(next)) return false; step();
		for (Direction e : new Direction[]{d.getClockWise(), d.getCounterClockWise()}) { BlockPos q = j.feet().relative(e); BlockState b = s.get(q); Ore o = b == null ? null : Ore.of(b); if (o != null && worth(o) > 0 && !keepOut(q) && pick.cut(q)) { veins++; if (pick.leak(q) != null) pick.calm(q); } }
		return true;
	}
	/** It got up because it saw ore that it can only take standing. */ private boolean saw;
	/** Something it does at a table or in the bag, better standing than lying down. */
	private boolean service() { return Pick.spare > 0 && j.age > cheapAt && (blunt() || dull()) || ore != null && pick.tool(ore) < 0 || pick.left() < 30 + home.distManhattan(j.feet()) / 2 || free() < 2 || j.mc.player.getHealth() <= 8; }
	/** This cell of the tunnel is open, dry and has a floor. */
	private boolean bore(BlockPos c) {
		for (Direction e : Direction.values()) if (s.lava(c.relative(e))) return off("lava beside " + c.toShortString());
		if (!s.open(c)) { if (!s.knows(c)) glance(c); if (s.wet(c) || !pick.cut(c)) { ghost(c); return false; } }
		if (pick.leak(c) != null && !pick.calm(c)) return false;
		if (!shaft.floor(c)) { if (s.get(c.below()) == null) glance(c.below()); if (!shaft.floor(c) && !(pick.put(c.below()) && shaft.floor(c))) return off("no floor at " + c.toShortString()); }
		return true;
	}
	/** One cell on, crawling: while the body follows into the open cell, the hands are already at the one behind it. Crawling takes 15 ticks a block and deepslate 20, so the way costs nothing. */
	private boolean crawl2(Direction d, BlockPos at, boolean more) {
		if (service()) return off("something to do that it stands up for"); chores(); if (!j.feet().equals(at)) return false; BlockPos a = at.relative(d), b = a.relative(d); if (!bore(a)) return false;
		if (more && s.knows(b) && !s.open(b) && mayOnTheWay(b)) {
			for (Direction e : Direction.values()) if (s.lava(b.relative(e))) more = false;
			if (more) { boolean cut; lane = List.of(at, a); try { cut = pick.cut(b); } finally { lane = null; if (!j.dead) j.halt(); } if (cut && pick.leak(b) != null && !pick.calm(b)) return false; }
		}
		if (!j.feet().equals(a) || Math.hypot(a.getX() + .5 - j.mc.player.getX(), a.getZ() + .5 - j.mc.player.getZ()) > .3) { pick.breakChain(); boolean there = inch(a); pick.beginChain(); if (!there) return false; } step();
		for (Direction e : new Direction[]{d.getClockWise(), d.getCounterClockWise()}) { BlockPos q = j.feet().relative(e); BlockState k = s.get(q); Ore o = k == null ? null : Ore.of(k); if (o != null && worth(o) > 0 && !keepOut(q) && pick.cut(q)) { veins++; if (pick.leak(q) != null) pick.calm(q); } }
		for (var e : s.ores.entrySet()) { BlockPos q = e.getKey(); if (q.distManhattan(a) <= 4 && worth(Ore.of(e.getValue())) > 0 && !failed.contains(q) && !keepOut(q) && !(q.getY() == a.getY() && Shaft.way(a, q) == d && (d.getAxis() == Direction.Axis.X ? q.getZ() == a.getZ() : q.getX() == a.getX()))) saw = true; }
		return true;
	}
	/** Up from crawling: the block over the head is broken and the character stands as soon as there is room. Where that block would fall in (sand, gravel), a few cells back. */
	private void standUp(Direction d) {
		for (int k = 0; k < 4 && crawling(); k++) { BlockPos up = j.feet().above(); if (!s.knows(up)) glance(up); if (!s.falls(up) && !s.falls(up.above()) && pick.cut(up)) { for (int n = 0; n < 10 && crawling(); n++) j.tick(); } if (crawling() && !inch(j.feet().relative(d.getOpposite()))) break; }
		if (crawling()) pick.no("still crawling at " + j.feet().toShortString());
	}
	/** A step into the next cell by holding forward with the eyes on its middle: crawling, and the first cell under the trapdoor, where the walking planner sees no room. */
	private boolean inch(BlockPos to) {
		var p = j.mc.player; var fwd = j.mc.options.keyUp;
		try { for (int n = 0; n < 60; n++) { double dx = to.getX() + .5 - p.getX(), dz = to.getZ() + .5 - p.getZ(); if (j.feet().equals(to) && dx * dx + dz * dz < .05) return true; j.look(Printer.Job.yaw(dx, dz), crawling() ? 15 : 30); j.set(fwd, dx * dx + dz * dz > .01); j.tick(); } }
		finally { if (!j.dead) j.release(fwd); }
		return j.feet().equals(to);
	}
	/** Opens or shuts the trapdoor in this cell by hand, as a player does. */
	private boolean toggle(BlockPos c, boolean open) {
		for (int n = 0; n < 3; n++) {
			BlockState b = j.level.getBlockState(c); if (!b.hasProperty(BlockStateProperties.OPEN)) return false; if (b.getValue(BlockStateProperties.OPEN) == open) return true;
			Pick.Aim a = pick.see(c); if (a == null) return off("the trapdoor is out of sight"); j.release(j.mc.options.keyShift); j.turn(a.yaw(), a.pitch(), 30, 3); for (int k = 0; k < 4 && !pick.hit(c); k++) { j.look(a.yaw(), a.pitch()); j.tick(); } /* the crosshair is where the head was a tick ago */ if (!pick.hit(c)) continue; j.click(j.mc.options.keyUse);
			for (int k = 0; k < 10 && j.level.getBlockState(c).hasProperty(BlockStateProperties.OPEN) && j.level.getBlockState(c).getValue(BlockStateProperties.OPEN) != open; k++) j.tick();
		}
		BlockState b = j.level.getBlockState(c); return b.hasProperty(BlockStateProperties.OPEN) && b.getValue(BlockStateProperties.OPEN) == open || off("the trapdoor would not " + (open ? "open" : "shut"));
	}
	/** Straight on at this level as far as it goes. Small things in the way are passed, caves and lava are shut off. Returns how many blocks it got. */
	int tunnel(Direction d, int len) {
		BlockPos from = j.feet(); int done = 0, fails = 0;
		while (done < len) {
			chores(); BlockPos at = from.relative(d, done); if (!j.feet().equals(at) && !go(at::equals, Shaft.to(at), 1500)) return done; heading = d;
			if (!j.pr().oldHands && !sculk.isEmpty() && nearSculk(at.relative(d, 4)) < 22 && nearSculk(at.relative(d, 4)) < nearSculk(at)) { pick.no("sculk that way"); return done; } List<BlockPos> path = new ArrayList<>(List.of(at)); for (int k = 1; k <= 4 && done + k <= len; k++) { BlockPos a = path.getLast(), b = from.relative(d, done + k); if (shaft.cost(a, b, true) < 0) break; path.add(b); }
			if (path.size() == 1) { // round it, back to the line behind it
				Set<BlockPos> line = new HashSet<>(); for (int k = 2; k <= 12 && done + k <= len; k++) line.add(from.relative(d, done + k)); BlockPos end = from.relative(d, Math.min(len, done + 12)); if (++fails > 4 || line.isEmpty()) return done; List<BlockPos> round = shaft.find(at, line::contains, p -> 0, true, 6000, 900); if (round == null) return done; calmly(() -> follow(round)); BlockPos me = j.feet(); if (!line.contains(me)) { if (!go(at::equals, Shaft.to(at), 1500)) return done; continue; } done = me.distManhattan(from); Dug.mark(j, from, me); fails=0; veins(); continue;
			}
			calmly(() -> follow(path)); int now = -1; for (int k = 0; k <= 4 && done + k <= len; k++) if (j.feet().equals(from.relative(d, done + k))) now = done + k; if (now > done) { done = now; Dug.mark(j, from, from.relative(d, done)); fails=0; } else if (++fails > 6) return done; veins(); if (sculk()) return done; openings();
		}
		return done;
	}

	// ---- caves ----
	/** Known open cells from here on that the character did not dig. */
	private Set<BlockPos> hollow(BlockPos from, int most) { Set<BlockPos> l = new LinkedHashSet<>(List.of(from)); ArrayDeque<BlockPos> q = new ArrayDeque<>(l); while (!q.isEmpty() && l.size() < most) { BlockPos c = q.poll(); for (Direction d : Direction.values()) { BlockPos n = c.relative(d); if (s.open(n) && !pick.dug.contains(n) && l.add(n)) q.add(n); } } return l; }
	/** The tunnel has broken into something hollow: a pocket is left open, a cave is looked at or shut off. True: there was a cave. */
	boolean openings() {
		boolean cave = false; BlockPos me = j.feet(); for (int n = 0; n < 12; n++) {
			BlockPos hole = null; for (BlockPos c : pick.recent) { if (c.distManhattan(me) > 7) continue; /* the latest blocks it broke, not every one of the trip */ for (Direction d : Direction.values()) { BlockPos q = c.relative(d); if (s.open(q) && !pick.dug.contains(q) && !pocket.contains(q) && !closed.contains(q) && (hole == null || q.distManhattan(me) < hole.distManhattan(me))) hole = q; } } if (hole == null) return cave;
			Set<BlockPos> in = hollow(hole, 60); if (in.size() < 40) { pocket.addAll(in); continue; } if (!cave) { cave = true; caves++; log.add("cave at " + hole.toShortString()); if (method == Way.CAVE || method == Way.BEST && caveOre()) cave(); }
			BlockPos h = hole; j.say("shut off", "the cave at " + h.toShortString()); if (calmly(() -> pick.put(h))) closed.add(h); else pocket.add(h);
		}
		return cave;
	}
	/** For these it pays to look through caves: the lab found only one diamond ore in fifty open to air, but much of the iron and coal. */
	private boolean caveOre() { return Game.caves(target); } // ore the game leaves out where it touches air (diamond, gold, lapis) is looked for in rock, the rest also in caves
	/** One turn on the spot, as far as something around is still unknown. */
	private void around() { BlockPos h = j.feet().above(); float yaw = heading.toYRot(); for (int i = 0; i < 4; i++) { Direction d = Direction.fromYRot(yaw + 90 * i); boolean news = false; for (int k = 1; k < 9 && !news; k++) { BlockPos q = h.relative(d, k); if (s.solid(q)) break; news = !s.knows(q) || !s.knows(q.relative(d.getClockWise(), k / 2)) || !s.knows(q.relative(d.getCounterClockWise(), k / 2)) || !s.knows(q.below(2)); } if (news) { j.turn(yaw + 90 * i, 18, 40, 3); j.tick(); } } }
	/** The edge of what is known: open ground here, unknown beside it. */
	private boolean edge(BlockPos c) { if (spent.contains(c) || pick.dug.contains(c) || !shaft.open(c) || !shaft.open(c.above()) || !shaft.floor(c)) return false; for (Direction d : Direction.Plane.HORIZONTAL) if (!s.knows(c.relative(d)) || s.open(c.relative(d)) && !s.knows(c.relative(d).above())) return true; return false; }
	private final Set<BlockPos> spent = new HashSet<>(); int explored;
	/** Looks through a cave on foot, from the edge of what it knows to the next one, and takes what it sees. Comes back to where it went in. False: it had to leave. */
	boolean cave() {
		BlockPos in = j.feet(); long until = j.age + 12000; j.say("look through the cave", "from " + in.toShortString()); boolean ok = true;
		try { for (int n = 0; n < 400 && j.age < until; n++) {
			chores(); light(); around(); veins(); if (sculk()) { ok = false; break; } BlockPos me = j.feet(); for (BlockPos c : BlockPos.betweenClosed(me.offset(-1, -1, -1), me.offset(1, 1, 1))) spent.add(c.immutable());
			List<BlockPos> way = shaft.find(me, this::edge, c -> 0, true, 12000, 600); if (way == null) break; explored++; if (way.size() > 1 && !follow(way)) spent.add(way.getLast());
		} } catch (Alarm a) { ok = false; leave(in, a); } catch (Hot h) { ok = false; cool(h.at); } catch (Falling f) { ok = false; clutch(); }
		if (!j.feet().equals(in)) go(in); return ok;
	}
	/** Back to the tunnel ahead of the mob, then the hole is shut behind. */
	private void leave(BlockPos in, Alarm a) {
		if (a.mob.distanceTo(j.mc.player) < 4) { handle(a); return; } alarms++; String what = a.mob.getType().toShortString(); j.releaseAll(); j.say("leave the cave", what); log.add("left a cave: " + what); danger.put(a.mob.blockPosition(), j.age + 2400); handling = true; homing = true;
		try { go(in); } finally { handling = homing = false; }
	}
}
