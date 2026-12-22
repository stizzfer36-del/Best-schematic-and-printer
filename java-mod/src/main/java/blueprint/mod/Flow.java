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
		Predicate<ItemStack> log = x -> x.is(ItemTags.LOGS), plank = x -> x.is(ItemTags.PLANKS), cobble = x -> x.is(ItemTags.STONE_TOOL_MATERIALS), raw = x -> x.is(Items.RAW_IRON);
		if (!pick(Items.WOODEN_PICKAXE, Items.STONE_PICKAXE)) {
			boolean far = g.candidates(Items.RAW_IRON, false).isEmpty(); // nothing in view: one table more (after that it comes along) and sticks for five pickaxes, because down there is no wood
			int planks = (far ? j.pr().oldHands ? 28 : 40 /* 12 for four trapdoors, to crawl by the diamonds */ : 14) - (have(x -> x.is(Items.CRAFTING_TABLE)) > 0 ? 4 : 0) - Math.min(4, have(x -> x.is(Items.STICK)) / 2), lack = planks - have(plank); // table 4, pickaxe 3, sticks for three pickaxes 4, to burn 3
			int logs = Math.max(0, (lack + 3) / 4);
			if (have(log) < logs) {
				if (g.candidates(null, true).isEmpty()) { g.lookAround(null, true); scout(() -> g.candidates(null, true), true); }
				if (!get("log", () -> g.candidates(null, true), log, logs)) return;
			}
			mark("wood"); meat();
			Map<Item, Integer> kit = new LinkedHashMap<>(); kit.put(Items.CRAFTING_TABLE, 1); kit.put(Items.STICK, far ? 24 : 6);
			if (!s.make(kit)) return; // in the bag, where it stands; the table is set down at the stone
			BlockPos stone = nearest(g.candidates(Items.COBBLESTONE, false));
			if (stone == null) { g.lookAround(Items.COBBLESTONE, false); stone = nearest(g.candidates(Items.COBBLESTONE, false)); }
			for (int n = 0; stone != null && n < 4 && near(stone, false) == 1; n++) { BlockPos s1 = nearest(g.candidates(Items.COBBLESTONE, false)); if (s1 != null) stone = s1; }
			if (stone == null || aim(stone, false) == null) g.stair(Items.COBBLESTONE, 0, 12); // under the grass there is stone everywhere: down with bare hands, and the table is set up there
			if (!s.bench() || !s.fresh(Items.WOODEN_PICKAXE)) return;
			mark("wooden pickaxe");
		}
		if (!pick(Items.STONE_PICKAXE)) {
			boolean more = have(x -> x.is(Items.STICK)) >= 8; // the first one lasts 131 blocks, and down to the iron and along there it takes about 200
			boolean spade = !j.pr().oldHands && have(x -> x.is(Items.STICK)) >= 14 && have(x -> x.is(ItemTags.SHOVELS)) == 0; // earth and gravel go four times as fast, and out of a fall of gravel as well
			boolean blade = !j.pr().oldHands && have(x -> x.is(Items.STICK)) >= 10 && have(x -> x.is(ItemTags.SWORDS)) == 0; // down there something always comes, and a pickaxe hits half as fast
			if (!stone(more ? (spade ? 7 : 6) + (blade ? 2 : 0) : 3) && have(cobble) < 3 || !s.sticks(2)) return;
			if (more && have(cobble) >= 6) { Map<Item, Integer> two = new LinkedHashMap<>(); two.put(Items.STONE_PICKAXE, 2); if (spade && have(cobble) >= 7) two.put(Items.STONE_SHOVEL, 1); if (blade && have(cobble) >= 9) two.put(Items.STONE_SWORD, 1); doors(two); if (!s.make(two)) return; } else if (!s.fresh(Items.STONE_PICKAXE)) return;
			mark("stone pickaxe"); s.fold();
		}
		int iron = 3 - have(x -> x.is(Items.IRON_INGOT));
		if (have(raw) < iron && g.candidates(Items.RAW_IRON, false).isEmpty() && !g.lookAround(Items.RAW_IRON, false)) { if (!g.deep(Ore.IRON, iron - have(raw))) return; mark("raw iron"); }
		if (iron > 0) {
			Supplier<List<BlockPos>> stones = this::rock, ores = () -> g.candidates(Items.RAW_IRON, false);
			if (have(raw) < iron && (!stone(8) || !get("iron", ores, raw, 1)) && !g.deep(Ore.IRON, iron - have(raw)) || have(cobble) < 8 && s.station(Blocks.FURNACE) == null && !stone(8)) return;
			if (iron == 3 && have(raw) < 3 && s.startSmelt(Items.RAW_IRON, Items.IRON_INGOT, 1)) { // it burns while the rest is dug
				mark("first iron melts");
				if (!get("iron", ores, raw, 2)) return;
				mark("raw iron"); boolean two = get("stone", stones, cobble, 8);
				if (!s.take() || !s.startSmelt(Items.RAW_IRON, Items.IRON_INGOT, two ? 2 : 3)) return;
				if (two && !s.ovens.beside(Items.RAW_IRON, Items.IRON_INGOT, 1)) j.say("flow", "no second furnace");
				mark("all of it melts"); s.take();
			} else if (have(raw) < iron && !get("iron", ores, raw, iron)) return;
			// nothing else to do until the pickaxe is made: one piece in each of three furnaces takes 10 s instead of 30
			int each = !j.pr().oldHands && have(raw) >= 6 && have(x -> x.is(Items.STICK)) >= 6 ? 2 : 1; // iron for two pickaxes: the second one digs 250 blocks a third faster than stone
			if (have(raw) >= 3 && have(x -> x.is(Items.IRON_INGOT)) == 0 && have(cobble) >= 24 && s.make(Map.of(Items.FURNACE, 3)) && s.startSmelt(Items.RAW_IRON, Items.IRON_INGOT, each)) { for (int n = 0; n < 2 && s.ovens.beside(Items.RAW_IRON, Items.IRON_INGOT, each); n++) {} mark("all of it melts"); s.take(); }
			if (!s.smelt(3)) return;
		}
		if (s.fresh(Items.IRON_PICKAXE)) { mark("iron pickaxe"); if (!j.pr().oldHands && have(x -> x.is(Items.IRON_INGOT)) >= 3 && have(x -> x.is(Items.STICK)) >= 4) s.make(Map.of(Items.IRON_PICKAXE, 2)); s.fold(); }
	}
	/** Trapdoors out of the wood that is left over: under one it lies down, and a tunnel one block high shows four new blocks for each one dug instead of three. */
	private void doors(Map<Item, Integer> kit) {
		if (j.pr().oldHands || j.miner.trapdoor() >= 0) return; Map<Item, Integer> kinds = new HashMap<>();
		for (ItemStack x : j.bag()) if (x.is(ItemTags.PLANKS)) kinds.merge(x.getItem(), x.getCount(), Integer::sum); else if (x.is(ItemTags.LOGS)) { Item p = g.planks(x.getItem()); if (p != null) kinds.merge(p, 4 * x.getCount(), Integer::sum); }
		if (kinds.isEmpty()) return; var most = Collections.max(kinds.entrySet(), Map.Entry.comparingByValue()); int n = Math.min(2, Math.min(most.getValue(), s.wood() - 8) / 6); if (n <= 0) return;
		var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(most.getKey()); Item door = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(key.withPath(p -> p.replace("_planks", "_trapdoor")));
		if (door != Items.AIR && door != most.getKey()) kit.put(door, 2 * n);
	}
	/** Nothing of it in view: on over the ground it can see, to the far end of the green first, away from where it was, and a look round there. True when it came into view. */
	private boolean scout(Supplier<List<BlockPos>> seen, boolean wood) {
		var land = Recall.terrain(); String w = Recall.world(j); g.scouted.add(j.feet());
		for (int leg = 0; leg < 16 && !j.dead; leg++) {
			if (j.mc.player.getFoodData().getFoodLevel() <= 14 && s.foods().isEmpty()) s.huntFood(true); j.eat(); // what walks about here is taken along on a long way
			if (!seen.get().isEmpty()) return true; BlockPos me = j.feet(), best = null; double top = 0; long now = System.currentTimeMillis(); int most = 0;
			Map<Long, Integer> fresh = new HashMap<>(); j.breathe();
			for (boolean sea : new boolean[]{false, true}) { if (sea && best != null) break; // over the water only when no ground leads to anything new
			for (BlockPos p : j.sight.all(b -> sea ? b == Blocks.WATER : GROUND.contains(b), b -> true)) {
				BlockPos q = p.above(); double way = Math.hypot(q.getX() - me.getX(), q.getZ() - me.getZ()); if (way < 14 || way > 96 || !j.sight.open(q) || !sea && !j.sight.open(q.above())) continue;
				int cx = q.getX() >> 4, cz = q.getZ() >> 4, n = fresh.computeIfAbsent((long) cx << 32 | cz & 0xffffffffL, k -> j.sight.unseen(cx, cz, (x, z) -> land.known(w, new blueprint.mod.core.Cell((x << 4) + 8, me.getY(), (z << 4) + 8), now) > .5)); if (n < 6) continue;
				boolean green = !sea && (j.level.getBlockState(p).is(Blocks.GRASS_BLOCK) || j.level.getBlockState(p).is(Blocks.PODZOL));
				// what it looks for shows from far off: a long straight way uncovers the most for each second, short ones to and fro the least
				double turn = g.onward == null ? 0 : Math.cos(Math.toRadians(Printer.Job.yaw(q.getX() - me.getX(), q.getZ() - me.getZ()) - g.onward));
				double v = Math.min(n, 24) * (green ? 1.3 : 1) * (j.pr().oldHands ? 1 + .5 * turn : (1 + .85 * turn) * fresh(g.scouted, q)) * Math.min(way, 64) / (way / (sea ? 2.2 : 5) + Math.abs(q.getY() - me.getY()) * .3 + 4);
				if (v <= top || near(g.scouted, q, 12) || near(g.barred, q, 16)) continue; top = v; best = q; most = n;
			} }
			BlockPos wood1 = wood && !j.pr().oldHands ? tree() : null; // a crown further off than it can go for at once, or with its trunk out of sight
			if (wood1 != null) {
				BlockPos by = null; double least = 1e9; for (BlockPos p : j.sight.all(GROUND::contains, b -> true)) { BlockPos q = p.above(); double d = flat(q, wood1) + .15 * flat(q, me) + .5 * Math.abs(q.getY() - me.getY()) * .3; if (d < least && flat(q, me) >= 6 && j.sight.open(q) && j.sight.open(q.above())) { least = d; by = q; } }
				if (by != null && flat(by, wood1) < flat(me, wood1) - 4) { j.say("flow", "trees over there, at " + wood1.toShortString() + ", " + (int) flat(me, wood1) + " blocks"); best = by; if (flat(by, wood1) < 8) g.barred.add(wood1); } // been there once: whatever can be cut there shows by then
			}
			if (best == null) { j.say("flow", "no new ground to be seen from here"); return false; } if (wood1 == null) j.say("flow", "nothing in view, on to " + best.toShortString() + ", " + most + " chunks there are new"); BlockPos goal = best; g.onward = (double) Printer.Job.yaw(goal.getX() - me.getX(), goal.getZ() - me.getZ());
			var was = g.enough; g.enough = () -> seen.get().isEmpty() ? null : "in view"; String no; try { no = g.journey(goal, 10, 24); } finally { g.enough = was; }
			if (!no.isEmpty() && !no.equals("in view")) g.barred.add(goal); g.scouted.add(j.feet()); if (seen.get().isEmpty()) g.lookAround(null, wood);
		}
		return !seen.get().isEmpty();
	}
	private static double flat(BlockPos a, BlockPos b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
	/** The nearest crown it has seen and not been to. Single leaves do not count. */
	private BlockPos tree() {
		BlockPos me = j.feet(), best = null; double least = 1e9; Map<Long, List<BlockPos>> by = new HashMap<>();
		for (BlockPos p : j.sight.all(b -> b instanceof net.minecraft.world.level.block.LeavesBlock || b.defaultBlockState().is(net.minecraft.tags.BlockTags.LOGS), b -> true)) by.computeIfAbsent((long) (p.getX() >> 3) << 32 | (p.getZ() >> 3) & 0xffffffffL, k -> new ArrayList<>()).add(p);
		for (var l : by.values()) { BlockPos p = l.get(l.size() / 2); double d = flat(p, me); if (l.size() < 3 || d < 12 || d >= least || near(g.barred, p, 10)) continue; least = d; best = p; }
		return best;
	}
	/** 1 a good way off from everywhere it has looked round already, down to a quarter close to one of those places: on over new land, not to and fro. */
	private static double fresh(List<BlockPos> l, BlockPos q) { double d = 80; for (BlockPos p : l) d = Math.min(d, Math.hypot(p.getX() - q.getX(), p.getZ() - q.getZ())); return .25 + .75 * d / 80; }
	private static boolean near(List<BlockPos> l, BlockPos q, double d) { for (BlockPos p : l) if (Math.hypot(p.getX() - q.getX(), p.getZ() - q.getZ()) < d) return true; return false; }
	private static final Set<net.minecraft.world.level.block.Block> GROUND = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.PODZOL, Blocks.COARSE_DIRT, Blocks.SAND, Blocks.STONE, Blocks.GRAVEL, Blocks.SNOW_BLOCK, Blocks.MUD, Blocks.MYCELIUM, Blocks.TERRACOTTA, Blocks.RED_SAND);
	/** On from the iron pickaxe, further down from where it stands, to three diamonds and the pickaxe made of them. */
	void diamonds() {
		if (!pick(Items.IRON_PICKAXE) || pick(Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE)) return;
		int lack = 3 - have(x -> x.is(Items.DIAMOND));
		if (lack > 0 && !j.pr().oldHands && g.lit() && (have(x -> x.is(Items.CRAFTING_TABLE)) == 0 || have(x -> x.is(Items.STICK)) < 2)) { j.say("flow", "a table and two sticks first: down there is no wood"); if (s.make(Map.of(Items.CRAFTING_TABLE, 1))) s.sticks(2); }
		if (lack > 0 && !g.deep(Ore.DIAMOND, lack)) return; mark("diamonds");
		if (s.bench() && s.fresh(Items.DIAMOND_PICKAXE)) mark("diamond pickaxe");
	}
	/** Still down there with a good pickaxe: the iron for the armour comes along on the way up, instead of a second trip later. */
	void armour() {
		int need = j.miner.bare(); if (j.pr().oldHands || need == 0 || g.lit() || !pick(Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE) || j.mc.player.getHealth() <= 8 || j.mc.player.getFoodData().getFoodLevel() <= 6 && s.foods().isEmpty()) return;
		int lack = need - have(x -> x.is(Items.IRON_INGOT)) - have(x -> x.is(Items.RAW_IRON)); if (lack > 0) { j.say("flow", "iron for the armour while it is down here: " + lack); g.deep(Ore.IRON, lack); }
		// all of it melts in one go, and for that there has to be enough to burn: first what lies in the bag, then coal in view, then wood, which is on the way home anyway
		Predicate<ItemStack> coal = x -> x.is(Items.COAL) || x.is(Items.CHARCOAL); int raw = Math.min(need, have(x -> x.is(Items.RAW_IRON))); double burns = 8 * have(coal) + 1.5 * have(x -> x.is(ItemTags.PLANKS)) + 6 * have(x -> x.is(ItemTags.LOGS)) - 10;
		if (raw >= 4 && burns < raw) {
			j.say("flow", "to burn: enough for " + Math.max(0, (int) burns) + " of " + raw); Supplier<List<BlockPos>> seen = () -> g.candidates(Items.COAL, false);
			if ((seen.get().isEmpty() || !get("coal", seen, coal, have(coal) + (int) Math.ceil((raw - burns) / 8))) && (g.lit() || j.miner.out())) { if (g.candidates(null, true).isEmpty()) scout(() -> g.candidates(null, true), true); get("log", () -> g.candidates(null, true), x -> x.is(ItemTags.LOGS), have(x -> x.is(ItemTags.LOGS)) + (int) Math.ceil((raw - burns) / 6)); }
		}
		int iron = Math.min(need, have(x -> x.is(Items.RAW_IRON)) + have(x -> x.is(Items.IRON_INGOT))); if (iron >= 4) s.smelt(iron);
		j.miner.dress(); s.fold(); if (j.miner.bare() < need) mark(j.miner.bare() == 0 ? "full armour" : "some armour");
	}
	/** Meat for the way down, from what walks about in plain sight. Without any, nothing that is lost down there comes back: it needs 18 of 20 food to heal, and two are gone soon. */
	private void meat() {
		for (int n = 0; n < 3 && !j.pr().oldHands && !j.dead && meals() < 4; n++) {
			boolean near = j.level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, j.mc.player.getBoundingBox().inflate(14, 5, 14), a -> s.wild(a) && j.mc.player.hasLineOfSight(a)).stream().anyMatch(a -> !(a instanceof net.minecraft.world.entity.animal.chicken.Chicken));
			if (!near) return; if (n == 0) j.say("flow", "meat for the way down, there is some right here"); if (!s.huntFood(true)) return;
		}
	}
	private int meals() { int n = 0; for (var f : s.foods()) n += f.have(); return n; }
	/** Hurt or hungry and nothing left to eat: up, on to where animals are, and it eats before it goes on. False: none were found. */
	boolean meal() {
		boolean was = g.busy; g.busy = j.foodFirst = true; j.say("flow", "food first: health " + (int) Math.ceil(j.mc.player.getHealth()) + ", food " + j.mc.player.getFoodData().getFoodLevel() + ", and nothing to eat");
		try {
			if (!g.lit() && !j.miner.out() && !g.lit()) return false;
			for (int n = 0; n < 5 && !j.dead && meals() < 4; n++) if (!s.huntFood(true) && !(herd() && s.huntFood(true))) break;
			if (s.foods().isEmpty()) return false;
		} finally { g.busy = was; j.foodFirst = false; }
		j.eat(); if (j.mc.player.getHealth() < 14) j.rest(); j.releaseAll(); return true;
	}
	/** Everything is there but food: far over new ground until an animal comes into view, not fifteen blocks here and fifteen there. */
	boolean herd() {
		boolean was = g.busy; g.busy = true; j.say("flow", "looking for animals");
		try { return scout(() -> j.level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, j.mc.player.getBoundingBox().inflate(40, 14, 40), a -> s.wild(a) && j.mc.player.hasLineOfSight(a)).stream().map(net.minecraft.world.entity.Entity::blockPosition).toList(), false); } finally { g.busy = was; }
	}
	/** What lies open is taken as it comes; standing in a hole of its own, or with none in reach, the stair goes on. */
	private boolean stone(int n) {
		Predicate<ItemStack> cobble = x -> x.is(ItemTags.STONE_TOOL_MATERIALS); if (have(cobble) >= n) return true;
		boolean pit = j.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, j.feet().getX(), j.feet().getZ()) > j.feet().getY() || g.onStair();
		if (!pit && get("stone", this::rock, cobble, n)) return true;
		g.anyStone = true; try { if (g.stair(Items.COBBLESTONE, n, 24)) return true; } finally { g.anyStone = false; }
		return pit && get("stone", this::rock, cobble, n);
	}
	/** Stone where there is some, deepslate where there is only that: a pickaxe and a furnace can be made of either. */
	private List<BlockPos> rock() { List<BlockPos> l = g.candidates(Items.COBBLESTONE, false); return l.isEmpty() ? g.candidates(Items.COBBLED_DEEPSLATE, false) : l; }
	private BlockPos nearest(List<BlockPos> l) { BlockPos at = j.feet(); return l.stream().min(Comparator.comparingDouble(p -> p.distSqr(at))).orElse(null); }

	// ---- the engine ----
	/** So far down it just walks off: no harm is done, and up again it digs or jumps. */ private static final int DOWN = 2;
	/** Until the bag holds this many. The three tracks run in one loop, one pass per tick. False: it got nowhere for a while, or it is hurt. */
	boolean get(String what, Supplier<List<BlockPos>> seen, Predicate<ItemStack> item, int amount) {
		var o = j.mc.options; BlockPos target = null; List<BlockPos> all = List.of(); long listed = -99, last = j.age, tried = -99; int top = have(item), far = 0, stock = 0; long moved = j.age; Vec3 where = j.mc.player.position(); long broke = -99;
		BlockPos cut = null; long begun = j.age, nearer = j.age; int goal = -1; double least = 99;
		boolean wood = what.equals("log"); Item hand = null; aside.clear(); ground = null;
		try {
			while (have(item) < amount) {
				var p = j.mc.player; int n = have(item);
				if (n > top) { top = n; last = j.age; }
				if (j.age - last > 260 || p.getHealth() <= 8) { j.say("flow", "no progress with " + what + ", the old way goes on"); return false; }
				// what lies about is as good as in the bag: nothing more is dug than is needed
				List<ItemEntity> drops = j.level.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(7, 6, 7), e -> item.test(e.getItem()) && !aside.contains(e.blockPosition()));
				int lying = 0; for (ItemEntity e : drops) lying += e.getItem().getCount();
				if (target != null && !still(target, wood)) { target = null; last = broke = j.age; stock = n + lying; }
				boolean falling = j.age - broke < 14 && n + lying <= stock; // broken, but what it gives does not lie there yet
				if (n + lying + (falling ? 1 : 0) >= amount) target = null;
				else if (target == null) {
					if (j.age - listed > 6) { all = seen.get(); listed = j.age; }
					target = choose(all, wood);
					if (target == null) { // nothing in reach from here: go to where the cheapest one is in reach
						j.halt(); j.release(o.keyAttack); all = seen.get(); listed = j.age;
						BlockPos next = nearest(all.stream().filter(q -> !aside.contains(q)).toList());
						if (next == null) { if (drops.isEmpty() && !falling) { j.say("flow", "nothing left to take for " + what + ", " + all.size() + " seen, " + aside.size() + " put aside"); return have(item) >= amount; } }
						else if ((falling || !drops.isEmpty()) && next.distSqr(j.feet()) > 25) {} // first what fell here
						else {
							int went = ++far > 40 ? 0 : near(next, wood); listed = -99; // 2: it is in reach now, 1: closer, with more to see from here
							if (went == 0 || went == 2 && choose(seen.get(), wood) == null) { j.say("flow", "old way for " + next.toShortString()); if (!g.dig(next, false)) aside.add(next); }
							else last = Math.max(last, j.age - 160);
							continue;
						}
					}
				}
				if (!Objects.equals(target, cut)) { cut = target; begun = nearer = j.age; least = 99; }
				// the hand has been at it several times as long as it takes: whatever the reason, not this one
				if (target != null && j.age - begun > 60 + 4 * Game.ticks(p, tool(target), j.level.getBlockState(target), j.level)) { j.say("flow", target.toShortString() + " will not break, another one"); aside.add(target); j.release(o.keyAttack); target = null; listed = -99; moved = j.age; continue; }
				// neither the body nor the bag got any further for a second and a half: that one is put aside, the next one is taken
				if (p.position().distanceTo(where) > .3 || broke > moved || target != null && j.level.getBlockState(target).getDestroySpeed(j.level, target) > 0 && on(target, all, wood)) { where = p.position(); moved = j.age; }
				else if (j.age - moved > 30) {
					StringBuilder why = new StringBuilder("stuck with " + what + " " + n + "+" + lying + " of " + amount + ", target " + target + ", hit " + (j.mc.hitResult instanceof BlockHitResult h ? h.getBlockPos().toShortString() : "-"));
					boolean got = false; for (ItemEntity e : drops) if (!got && target == null) got = g.take(e);
					if (got) { moved = j.age; continue; }
					for (ItemEntity e : drops) { why.append(String.format(Locale.ROOT, ", drop %.2f %.2f %.2f", e.getX(), e.getY(), e.getZ())); aside.add(e.blockPosition()); }
					j.say("flow", why.toString()); if (target != null) { aside.add(target); target = null; } moved = j.age; listed = -99; continue;
				}
				// eyes and hand
				if (target != null) {
					float[] c = aim(target, wood);
					if (c == null) target = null;
					else {
						BlockState b = j.level.getBlockState(target); int slot = j.miner.pick.tool(b); Item best = slot < 0 ? null : j.bag().get(slot).getItem();
						if (b.requiresCorrectToolForDrops() && best == null) { aside.add(target); target = null; }
						else {
							// the crosshair is on it: the head stays as it is. Every slip to another block starts the breaking over again
							boolean rests = on(target, List.of(), wood) && target.equals(j.digging); if (!rests) j.look(c[0], c[1]);
							if (!rests && on(target, all, wood) && !on(target, List.of(), wood)) { BlockPos q = ((BlockHitResult) j.mc.hitResult).getBlockPos(); if (j.age - begun < 3) { target = cut = q.immutable(); } }
							if (best != null && best != hand && j.bag().get(slot).isDamageableItem() && !p.getMainHandItem().is(best)) { j.release(o.keyAttack); if (!j.select(best)) aside.add(target); }
							hand = best;
							if (on(target, List.of(), wood)) { j.say("flow", "dig " + target.toShortString()); j.digging = ((BlockHitResult) j.mc.hitResult).getBlockPos(); j.hold(o.keyAttack); } else j.release(o.keyAttack);
						}
					}
				}
				if (target == null) j.release(o.keyAttack);
				// feet: to what fell, as long as the block that is dug stays in reach
				Vec3 to = null; double d = 99; ItemEntity go = null;
				for (ItemEntity e : drops) { double x = Math.hypot(e.getX() - p.getX(), e.getZ() - p.getZ()), y = p.getY() - e.getY(); if (x < 1.1 && y < .4 && y > -2) continue; if (x < d) { d = x; to = e.position(); go = e; } }
				// it cannot get any closer to what fell while it digs here: the feet rest, so that the hand can finish
				if (go != null && go.getId() != goal) { goal = go.getId(); least = 99; nearer = j.age; } if (d < least - .1) { least = d; nearer = j.age; } if (target != null && j.age - nearer > 12) to = null;
				if (to != null && (target == null || Vec3.atCenterOf(target).distanceTo(new Vec3(to.x, p.getEyeY(), to.z)) < 4.2)) {
					if (!step(to) && target == null) { BlockPos at = BlockPos.containing(to); j.halt(); if (!g.take(go) && go.onGround()) aside.add(at); moved = j.age; }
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
			float[] c = aim(q, wood); if (c == null) continue;
			double turn = Math.hypot(net.minecraft.util.Mth.wrapDegrees(c[0] - p.getYRot()), c[1] - p.getXRot());
			double cost = Next.cost(turn, away, Game.ticks(p, tool(q), j.level.getBlockState(q), j.level), q.getY() - p.getBlockY(), wood) + 11 * c[2];
			if (cost < least) { least = cost; best = q; }
		}
		return best;
	}
	private ItemStack tool(BlockPos q) { int i = j.miner.pick.tool(j.level.getBlockState(q)); return i < 0 ? ItemStack.EMPTY : j.bag().get(i); }

	/** Yaw, pitch and how many leaves are in the way (only for wood: the hand takes them on the way), or null: something else is, or it is too far. */
	private float[] aim(BlockPos q, boolean wood) {
		var p = j.mc.player; Vec3 eye = p.getEyePosition(); Planner.Click c = Planner.line(j.level, p, q, j.feet(), eye);
		if (c != null) return new float[]{c.yaw(), c.pitch(), 0};
		List<BlockPos> leaves = wood ? g.leavesTo(eye, q, Planner.PLAN_REACH - .1) : null; if (leaves == null || leaves.size() > 3) return null;
		Vec3 to = Vec3.atCenterOf(q).subtract(eye); return new float[]{(float) Printer.Job.yaw(to.x, to.z), (float) Printer.Job.pitch(to), leaves.size()};
	}
	/** Towards a block. 2: it is in reach, 1: closer, so that what lies round it can be seen, 0: no way. The way itself is walked by the walker the mod has: it knows jumps, water, ladders and drops. */
	private int near(BlockPos p, boolean wood) {
		if (aim(p, wood) != null) return 2;
		BlockPos me = j.feet(), best = null; ground = null; int radius = Math.min(96, Math.max(24, me.distManhattan(p) + 8)); double least = 1e9;
		var f = Planner.flood(j.level, me, me, radius, null, DOWN, j::breathe);
		for (BlockPos q : f.prev.keySet()) {
			if (q.equals(me) || q.distSqr(p) > 26 || q.below().equals(p) || !g.ground(q)) continue; Vec3 eye = Vec3.atBottomCenterOf(q).add(0, 1.62, 0); double c = f.cost.get(q); if (c >= least) continue;
			if (Planner.line(j.level, j.mc.player, p, q, eye) == null) { List<BlockPos> l = wood ? g.leavesTo(eye, p, Planner.PLAN_REACH - .35) : null; if (l == null || l.size() > 3) continue; c += 11 * l.size(); }
			if (c < least) { least = c; best = q; }
		}
		if (best != null) return j.walk(best, f) ? 2 : 0;
		double now = Math.sqrt(me.distSqr(p)); least = now - 2;
		for (BlockPos q : f.prev.keySet()) { double d = Math.sqrt(q.distSqr(p)); if (d < least && g.ground(q)) { least = d; best = q; } }
		return best != null && j.walk(best, f) ? 1 : travel(p, wood);
	}
	/** Where plain steps do not lead: the same way as on a journey, swimming, climbing and dropping where it has to. */
	private int travel(BlockPos p, boolean wood) {
		if (++trips > 12) return 0; BlockPos me = j.feet(); var was = g.enough; g.enough = () -> aim(p, wood) != null ? "in reach" : null;
		try { j.halt(); j.release(j.mc.options.keyAttack); String end = g.journey(p, 3); j.say("flow", "travelled for " + p.toShortString() + ": " + (end.isEmpty() ? "there" : end)); } finally { g.enough = was; }
		return aim(p, wood) != null ? 2 : Math.sqrt(j.feet().distSqr(p)) < Math.sqrt(me.distSqr(p)) - 2 ? 1 : 0;
	}
	private int trips;
	/** One tick towards a point close by, without letting go of anything else. False: there is no floor that way. */
	private boolean step(Vec3 to) {
		var p = j.mc.player; BlockPos feet = j.feet(), cell = BlockPos.containing(to.x, to.y + .1, to.z);
		if (p.onGround() && (ground == null || j.age - groundAt > 8 || !feet.equals(groundFrom))) { ground = Planner.flood(j.level, feet, feet, 7, null, DOWN, () -> {}); groundAt = j.age; groundFrom = feet; }
		if (ground == null) return false;
		List<BlockPos> path = ground.path(cell); if (path == null) { j.halt(); return false; }
		BlockPos next = path.isEmpty() ? cell : path.getFirst(); if (path.size() > 1) for (BlockPos q : path) { if (!j.straight(q, ground)) break; next = q; }
		boolean end = next.equals(cell); double dx = (end ? to.x : next.getX() + .5) - p.getX(), dz = (end ? to.z : next.getZ() + .5) - p.getZ();
		if (end && next.getY() < feet.getY()) { dx = next.getX() + .5 - p.getX(); dz = next.getZ() + .5 - p.getZ(); } // down into a hole: over its middle
		if (Math.hypot(dx, dz) < .12) { j.halt(); return true; }
		j.steer(dx, dz, path.size() > 3); j.set(j.mc.options.keyJump, next.getY() > feet.getY() && p.onGround()); return true;
	}
}
