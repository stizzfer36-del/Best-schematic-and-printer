package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.PerDimension;
import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.Latency;
import java.util.*;
import net.fabricmc.fabric.api.client.screen.v1.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.*;

/**
 * Fetches material from the chests the player marked, and finds the way to the build.
 * Opens nothing but marked chests, with a real right-click, and moves whole stacks with shift-clicks, so nothing is ever on the cursor.
 */
final class Supply {
	private final Printer printer; private final Printer.Job j; private final Minecraft mc; private final Set<BlockPos> marks;
	/** What each chest held when it was last open, during this run. */
	private final Map<BlockPos, Map<Item, Integer>> seen = new LinkedHashMap<>();
	/** When each was last open, in ticks of this run. */
	private final Map<BlockPos, Long> when = new HashMap<>();
	private final Map<BlockPos, String> trouble = new LinkedHashMap<>(); private final Set<BlockPos> looked = new LinkedHashSet<>();
	private final Map<Item, Integer> own, taken = new HashMap<>();
	private List<BlockPos> order; private Things orderFor; private boolean full, noDirt, noFood;
	// the one screen that may be open: what came of our own click on a marked chest
	private BlockPos opening, at; private int rows; private ContainerScreen open; private boolean vanished;

	Supply(Printer printer, Printer.Job j) { this.printer = printer; this.j = j; mc = j.mc; marks = printer.supplies; own = counts(); for (var o : Journal.open(Journal.CHEST)) { var c = Projects.pos(o.about()); if (c != null) book().doubt(Survival.cell(c)); Journal.done(o.id(), "it is opened again before anything is reckoned with it"); } }

	// ---- marks ----
	/** Chest, double chest or barrel. Trapped chests give power when opened, so they are left out. */
	static boolean chest(BlockState s) { return s.getBlock() instanceof ChestBlock && !(s.getBlock() instanceof TrappedChestBlock) || s.getBlock() instanceof BarrelBlock; }
	static BlockPos half(BlockPos p, BlockState s) { return s.getBlock() instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE ? ChestBlock.getConnectedBlockPos(p, s) : p; }
	private static int rows(BlockState s) { return !chest(s) ? 0 : s.getBlock() instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE ? 6 : 3; }
	/** The chest under the crosshair, or null. */
	static BlockPos inView(Minecraft mc) { return mc.player != null && mc.player.raycastHitResult(1, mc.player) instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && chest(mc.level.getBlockState(h.getBlockPos())) ? h.getBlockPos().immutable() : null; }
	/** The mark on this chest, on whichever half it is. */
	static BlockPos marked(Minecraft mc, Set<BlockPos> marks, BlockPos p) { if (p == null) return null; BlockPos q = half(p, mc.level.getBlockState(p)); return marks.contains(p) ? p : marks.contains(q) ? q : null; }

	// ---- permission: game thread ----
	/** Null when the screen that is open (or none) is what the Printer itself brought about; otherwise the reason to stop. */
	String check(Screen s) {
		if (open != null) {
			if (s == open) return null;
			open = null; if (s == null) { if (rows(j.level.getBlockState(at)) != rows) { vanished = true; return null; } return "the chest was closed"; }
		}
		if (s == null) return null;
		if (opening != null && s instanceof ContainerScreen c && c.getMenu().getRowCount() == rows && mc.player.containerMenu == c.getMenu()) { open = c; opening = null; return null; }
		return "a menu opened (" + s.getTitle().getString() + ")";
	}
	boolean owns(Screen s) { return s != null && s == open; }
	/** The Printer stopped: the chest it had opened is shut again. */
	void abandon() { Screen s = open; open = null; opening = null; if (s != null && mc.isSameThread() && mc.player != null && mc.level == j.level && mc.gui.screen() == s) mc.player.closeContainer(); }
	/** The game sends keys to an open screen instead of to the key bindings, the Stop key too. So with our own screen open, any key or click of the player stops the Printer. */
	static void listen(Printer p) {
		ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
			if (!(screen instanceof ContainerScreen) && !(screen instanceof InventoryScreen)) return;
			ScreenKeyboardEvents.allowKeyPress(screen).register((s, k) -> !Talk.uses(k) && !p.interrupt(s, BlueprintMod.stopKey.matches(k) ? "Stop key" : "a key was pressed while a chest or the backpack was open"));
			ScreenMouseEvents.allowMouseClick(screen).register((s, k) -> !p.interrupt(s, "the mouse was clicked while a chest or the backpack was open"));
		});
	}

	// ---- what is there, what is needed ----
	boolean any() { return !marks.isEmpty(); }
	private Map<Item, Integer> counts() { Map<Item, Integer> m = new HashMap<>(); if (mc.player != null) for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum); return m; }
	/** How many of it the player had when this run began. */
	int brought(Item i) { return own.getOrDefault(i, 0); }
	int free() { int n = 0; for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (s.isEmpty()) n++; return n; }
	private static int max(Item i) { return new ItemStack(i).getMaxStackSize(); }
	private boolean has(Set<Item> ask) { for (Item i : ask) if (j.count(i) > 0) return true; return false; }
	private int sum(Set<Item> ask) { int n = 0; for (Item i : ask) n += j.count(i); return n; }
	private boolean usable(BlockPos c) { return !trouble.containsKey(c); }
	private boolean unseen() { for (BlockPos c : marks) if (usable(c) && !fresh(c)) return true; return false; }
	/** So long the count of the last look is good enough, also from an earlier job: the chest is not opened again just to see what is in it. */
	private static final long GOOD = 10 * 60_000;
	/** Open in this run, or a short time ago in another one. */
	private boolean fresh(BlockPos c) { return seen.containsKey(c) || System.currentTimeMillis() - book().at(Survival.cell(c)) < GOOD; }
	/** How many the marked chests hold, as far as is known. */
	int stock(Item i) { int n = 0; for (BlockPos c : marks) if (usable(c)) n += holds(c).getOrDefault(i, 0); return n; }

	// ---- what was seen, also on earlier days ----
	private static final PerDimension<StoreBook> book = new PerDimension<>("chests", StoreBook::new);
	/** The chests of this dimension of this world as they were last seen. */
	static StoreBook book() { return book.in(Mind.here, Survival.dimension()); }
	private final Map<BlockPos, Map<Item, Integer>> before = new HashMap<>();
	/** From this run, else from the last time somebody looked; empty when nobody ever did. */
	private Map<Item, Integer> holds(BlockPos c) {
		Map<Item, Integer> now = seen.get(c);
		return now != null ? now : before.computeIfAbsent(c, k -> {
			Map<Item, Integer> m = new HashMap<>(); Map<String, Integer> was = book().in(Survival.cell(k));
			if (was != null) was.forEach((i, n) -> { Item it = BlueprintAccounting.item(i); if (it != null && it != Items.AIR) m.put(it, n); });
			return m;
		});
	}
	private void saw(BlockPos c, Map<Item, Integer> now) { seen.put(c, now); book().saw(Survival.cell(c), ids(now), System.currentTimeMillis()); if (c.equals(movingAt)) { Journal.done(moving, ""); movingAt = null; } }
	/** Since the first piece that is moved at a chest and until its contents are read again, in the Journal. */ private String moving = ""; private BlockPos movingAt;
	private void lost(BlockPos c, String why) { trouble.put(c, why); seen.remove(c); before.remove(c); if (why.contains("gone") || why.contains("taken away")) { book().gone(Survival.cell(c)); before.put(c, Map.of()); } }
	private static Map<String, Integer> ids(Map<Item, Integer> m) { Map<String, Integer> r = new LinkedHashMap<>(); m.forEach((i, n) -> r.put(BlueprintAccounting.id(i), n)); return r; }
	private boolean mayHave(Set<Item> ask) { if (unseen()) return true; for (Item i : ask) if (stock(i) > 0) return true; return false; }
	private static String name(Item i) { return new ItemStack(i).getHoverName().getString(); }

	private interface Need { void at(BlockPos p, Item i, int n); }
	/** When its turn comes in the order of work: thing by thing, each from the lowest layer up. Loose lava is poured after all blocks. */
	private long turn(BlockPos p) { return (Steps.source(j.want.get(p)) && Steps.bucket(j.want.get(p)) == Items.LAVA_BUCKET ? 1L << 62 : j.things == null || !j.things.of.containsKey(p) ? 0 : (long) j.things.of.get(p).number << 32) + p.getY() - (Printer.Job.upward(j.want.get(p)) ? 1 : 0); }
	/** Everything still missing, in the order it gets built. Water counts as one water bucket. */
	private void needs(Need f) {
		if (order == null || orderFor != j.things) { orderFor = j.things; order = new ArrayList<>(j.want.keySet()); order.removeIf(p -> Steps.unsupported(j.want.get(p)) && !Steps.source(j.want.get(p))); order.sort(Comparator.comparingLong(this::turn)); } int k = 0;
		for (BlockPos p : order) {
			if ((++k & 255) == 0) j.breathe(); BlockState w = j.want.get(p), s = j.level.getBlockState(p); if (Placement.done(s, w) || Placement.secondHalf(w) || Steps.unsupported(w) && !Steps.source(w) || j.sent.containsKey(p) || j.tries.getOrDefault(p, 0) >= 12) continue;
			boolean grow = Steps.canGrow(s, w);
			if (Steps.source(w)) { if (!Steps.source(s)) f.at(p, Steps.bucket(w), 1); continue; }
			if (!Steps.same(s, w) && (s.canBeReplaced() || grow)) f.at(p, Steps.item(w), Placement.count(w) - (grow ? Placement.count(s) : 0));
			if (Steps.wet(w) && !Steps.wet(s)) f.at(p, Items.WATER_BUCKET, 1);
		}
	}

	/** Everything the build still needs, together; water as the buckets that are carried for it. */
	Map<Item, Integer> stillNeeded() {
		Map<Item, Integer> m = new LinkedHashMap<>();
		needs((p, i, n) -> m.merge(i, n, Integer::sum));
		if (m.computeIfPresent(Items.WATER_BUCKET, (i, n) -> Math.min(n, Tasks.WATER_BUCKETS)) != null) m.merge(Items.BUCKET, Tasks.WATER_BUCKETS, Math::max);
		return m;
	}
	/** Asked for by bringAll, on top of what the build needs. */ private final LinkedHashMap<Item, Integer> extra = new LinkedHashMap<>();
	/** The part of the build this block belongs to: the thing, or the layer when there are no things. */
	private int section(BlockPos p) { return j.things == null || !j.things.of.containsKey(p) ? p.getY() : j.things.of.get(p).number; }

	/** What to bring, most urgent first, as the number to have afterwards. Each stack taken is a slot; two stay free (one when there is little room), and more where buckets will be filled. */
	private LinkedHashMap<Item, Integer> plan(Set<Item> ask, int least) {
		boolean unknown = unseen(), build = !j.want.isEmpty(); Delivery<Item> l = new Delivery<>(counts(), free(), this::stock, unknown, Supply::max); final int keep = l.room() > 8 ? 2 : 1; long[] dry = {0, Long.MAX_VALUE}; int[] rest = {0};
		needs((p, i, n) -> { rest[0] += n; if (i == Items.WATER_BUCKET) { long y = turn(p); if (y < dry[1]) { dry[1] = y; dry[0] = 0; } if (y == dry[1]) dry[0]++; } });
		if (!has(ask) || least > 1) for (Item i : ask) if (stock(i) > 0 || unknown && ask.size() == 1) { l.to(i, Math.max(least, 1), 0); break; }
		extra.forEach((i, n) -> l.to(i, n, 1));
		Item dirt = Printer.HELPER.asItem(); if (build && j.count(dirt) < 24) l.to(dirt, 40, keep);
		int full = j.count(Items.WATER_BUCKET), many = (int) Math.min(dry[0], 20); if (j.count(Items.BUCKET) + full < Math.min(dry[0], 8)) l.to(Items.BUCKET, many - full, keep);
		if (build && sum(Printer.Job.FOOD) < 8) for (Item i : Printer.Job.FOOD) if (stock(i) > 0) { l.to(i, meals(i, rest[0]), keep); break; }
		boolean[] past = {false};
		needs((p, i, n) -> {
			if (i == Items.WATER_BUCKET) return;
			if (!past[0] && turn(p) > dry[1]) { // what is still in the backpack when the buckets get filled
				past[0] = true; int held = 0; for (var e : l.cover().entrySet()) if (e.getKey() != Items.WATER_BUCKET) held += Mth.positiveCeilDiv(Math.max(0, e.getValue() - l.needed(e.getKey())), max(e.getKey())); l.room(Math.min(l.room(), Math.max(2, 36 - held - Math.min(many, 18))));
			}
			l.next(section(p), i, n, keep);
		});
		whole = l.whole();
		return l.goal();
	}
	/** The last thing (or layer) that can be finished with what the last plan brings. */ private int whole = Integer.MIN_VALUE;
	/** Pieces of this food for the blocks that are left, eight at least and a stack at most. */
	private int meals(Item food, int blocks) { double points = Rations.need(Rations.Work.BUILD, j.survival.buildSeconds(blocks), 60, 0); return Math.clamp((int) Math.ceil(points / Math.max(1, Survival.food(food, 1).worth())), Math.min(8, max(food)), max(food)); }

	// ---- the trip ----
	/** For the build loop, which set shortOf: true when there is some now. */
	boolean fetch() {
		Item i = j.shortOf; int least = Math.max(1, j.shortBy); if (i == null || !any()) return false;
		Set<Item> ask = i != Items.WATER_BUCKET ? Set.of(i) : j.count(Items.BUCKET) == 0 ? Set.of(Items.BUCKET, Items.WATER_BUCKET) : Set.of(Items.WATER_BUCKET);
		if (!trip(ask, least, true)) return false;
		j.shortOf = null; j.shortBy = 0; printer.problems.removeIf(s -> s.startsWith("stairs need")); return true;
	}
	/** Dirt for temporary blocks, before it runs out. Not worth stopping for. */
	void topUp() { Set<Item> d = Set.of(Printer.HELPER.asItem()); if (any() && !noDirt && sum(d) < 8 && printer.temporary.isEmpty() && mayHave(d)) noDirt = !trip(d, 24, false); }
	boolean food() { if (!any() || noFood || !mayHave(Printer.Job.FOOD)) return false; boolean ok = trip(Printer.Job.FOOD, 1, false); noFood = !ok; return ok; }

	/** For other parts of the Printer (a totem, armour, better food): walk to a marked chest and come back with at least "amount" of it in the backpack. Worker thread, between two blocks, not on a pillar. False at once when no marked chest can have it. It is never put back as surplus. */
	boolean bring(Item i, int amount) { if (j.count(i) >= amount) return true; Set<Item> one = Set.of(i); if (!any() || !mayHave(one)) return false; keep.add(i); trip(one, amount, false); return j.count(i) >= amount; }
	/** What was seen in the marked chests that can still be reached. */
	Set<Item> known() { Set<Item> r = new LinkedHashSet<>(); for (BlockPos c : marks) if (usable(c)) r.addAll(holds(c).keySet()); return r; }
	boolean knows(Item i) { return stock(i) > 0; }
	/** Opens the chests nobody looked into yet, to see whether there is one more of it. */
	void look(Item i) { if (any() && unseen()) bring(i, j.count(i) + 1); }
	private final Set<Item> keep = new HashSet<>();
	/** Several things in as few trips as possible, each up to this many in the backpack. True when all of them are there. */
	boolean bringAll(Map<Item, Integer> want) {
		Set<Item> gaveUp = new HashSet<>(); extra.clear(); extra.putAll(want); keep.addAll(want.keySet());
		try {
			while (any()) {
				Item first = null;
				for (var e : want.entrySet()) if (j.count(e.getKey()) < e.getValue() && !gaveUp.contains(e.getKey()) && mayHave(Set.of(e.getKey()))) { first = e.getKey(); break; }
				if (first == null) break;
				int had = j.count(first); trip(Set.of(first), want.get(first), false); if (j.count(first) <= had) gaveUp.add(first); // a second trip only for what did not fit into the first
			}
		} finally { extra.clear(); }
		for (var e : want.entrySet()) if (j.count(e.getKey()) < e.getValue()) return false;
		return true;
	}

	private boolean trip(Set<Item> ask, int least, boolean must) {
		j.settleSent(); j.releaseAll(); long began = j.age; int opened = printer.chestsOpened, was = sum(ask); looked.clear(); trouble.clear(); full = false; printer.supplyTrips++; Mind.Run run = Mind.begin("fetch", "", j.age); Map<Item, Integer> before = counts(); String what = ask.size() == 1 ? name(ask.iterator().next()) : ask.contains(Items.BUCKET) ? "buckets" : "food";
		if (j.deck != null) { BlueprintMod.LOG.info("Printer supply: down from the platform at {}", j.feet().toShortString()); j.decked.remove(j.deck); j.comeDown(); } // up on a platform: down first, and up again later
		for (int n = 0; n < 4 && way(j.feet(), j.home, 2, q -> q.contains(j.home)) == null && !j.escape(); n++) j.moved(5);
		for (int n = 0; n <= marks.size(); n++) { BlockPos c = choose(ask, least, must, was); if (c == null) break; j.say("fetch", what + " and what comes next, from the chest at " + c.toShortString()); looked.add(c); visit(c, ask, least); }
		onTheWay(); boolean back = back(); Map<Item, Integer> got = counts(); before.forEach((i, n) -> got.merge(i, -n, Integer::sum)); got.values().removeIf(n -> n == 0); Sorting.fetched(j.home, got);
		run.end(sum(ask) > was, got.values().stream().mapToInt(n -> Math.max(0, n)).sum(), 0, j.age); if (whole != Integer.MIN_VALUE && j.things != null) BlueprintMod.LOG.info("Printer supply: enough on board up to thing {} of {}", whole + 1, j.things.order.size());
		printer.supplyTicks += j.age - began; BlueprintMod.LOG.info("Printer supply: trip {} for {}, {} chests opened, {} s, brought {}{}{}", printer.supplyTrips, what, printer.chestsOpened - opened, (j.age - began) / 20.0, got, trouble.isEmpty() ? "" : ", trouble " + trouble, back ? "" : ", no way back");
		if (!back) printer.problems.add("no way back from the chests to the build");
		return back && sum(ask) > was;
	}
	/** The next chest worth opening on this trip: the first stop of the shortest round that brings what is missing, then one never seen, then, rather than stop, the others again. */
	private BlockPos choose(Set<Item> ask, int least, boolean must, int was) {
		boolean still = sum(ask) <= was; if (full && still) return null;
		Set<BlockPos> all = new LinkedHashSet<>(marks); all.removeAll(looked); all.removeIf(c -> !usable(c)); if (all.isEmpty()) return null;
		Map<String, Integer> lack = new LinkedHashMap<>(); Map<String, Item> of = new HashMap<>();
		for (var e : plan(ask, least).entrySet()) { int n = e.getValue() - j.count(e.getKey()); if (n > 0) { String i = BlueprintAccounting.id(e.getKey()); lack.put(i, n); of.put(i, e.getKey()); } }
		List<ChestRoute.Chest> chests = new ArrayList<>(); boolean known = false; Cell at = Survival.cell(j.feet());
		for (BlockPos c : all) {
			Map<Item, Integer> has = holds(c); Map<String, Integer> m = null;
			if (seen.containsKey(c) || book().in(Survival.cell(c)) != null) { m = new HashMap<>(); for (var e : of.entrySet()) if (has.getOrDefault(e.getValue(), 0) > 0) m.put(e.getKey(), has.get(e.getValue())); }
			for (Item i : ask) known |= has.getOrDefault(i, 0) > 0;
			chests.add(new ChestRoute.Chest(Survival.cell(c), m));
		}
		ChestRoute.Route r = ChestRoute.plan(at, j.home == null ? null : Survival.cell(j.home), chests, lack);
		if (!r.stops().isEmpty() && (known || !still)) return Survival.pos(r.stops().getFirst().at());
		if (still || !r.missing().isEmpty()) { // nobody knows of any more: into the ones never opened, then those not opened in this run, where somebody may have put some since
			if (!r.unknown().isEmpty()) return Survival.pos(r.unknown().getFirst());
			BlockPos c = nearest(unseen(all)); if (c != null) return c;
		}
		if (!still || !must) return null;
		all.removeIf(c -> j.age - when.getOrDefault(c, -999L) < 200); return nearest(all);
	}
	private BlockPos nearest(Collection<BlockPos> l) { BlockPos f = j.feet(), best = null; for (BlockPos c : l) if (best == null || c.distSqr(f) < best.distSqr(f)) best = c; return best; }
	private Set<BlockPos> unseen(Set<BlockPos> all) { Set<BlockPos> r = new LinkedHashSet<>(all); r.removeIf(this::fresh); return r; }

	private void visit(BlockPos c, Set<Item> ask, int least) {
		String bad = goOpen(c); if (bad != null) { lost(c, bad); return; }
		printer.chestsOpened++; when.put(c, j.age); j.say("chest", "take what the coming layers need"); ChestMenu menu = open.getMenu(); int size = rows * 9; saw(c, contents(menu, size)); int pace = Math.max(3, printer.feel.bag()); j.ticks(pace);
		boolean lacking = !has(ask); tidy(menu, size, ask, pace);
		for (var e : plan(ask, least).entrySet()) {
			Item i = e.getKey(); int stuck = 0;
			while (open != null && j.count(i) < e.getValue() && stuck < 2) {
				int slot = -1; for (int k = 0; k < size; k++) { ItemStack s = menu.getSlot(k).getItem(); if (s.is(i) && Care.ordinary(s) && (slot < 0 || s.getCount() > menu.getSlot(slot).getItem().getCount())) slot = k; } if (slot < 0) break;
				int had = j.count(i); shift(menu, slot); j.ticks(pace); j.countChanged(i, had, 6); int got = j.count(i) - had; if (got > 0) taken.merge(i, got, Integer::sum); else if (free() == 0) break; else stuck++;
			}
		}
		stash(menu, size, ask, pace);
		int id = menu.getStateId(); j.until(() -> menu.getStateId() != id, 3); // the server corrects anything it saw differently: its next answer, or three ticks
		if (open != null) { var now = contents(menu, size); saw(c, now); if (lacking && !has(ask) && free() == 0) for (Item i : ask) full |= now.containsKey(i); close(); }
		if (vanished) { vanished = false; lost(c, "was taken away"); }
	}
	private static Map<Item, Integer> contents(ChestMenu m, int size) { Map<Item, Integer> r = new HashMap<>(); for (int k = 0; k < size; k++) { ItemStack s = m.getSlot(k).getItem(); if (!s.isEmpty() && Care.ordinary(s)) r.merge(s.getItem(), s.getCount(), Integer::sum); } return r; }
	/** What this marked chest holds, or null when it could not be looked into. */
	Map<Item,Integer> inspectStock(BlockPos c){
        if(!marks.contains(c)||goOpen(c)!=null)return null;
        try{
            if(open==null||vanished||open.getMenu().getStateId()==0)return null;
            Map<Item,Integer> now=contents(open.getMenu(),rows*9);
            saw(c,now);
            return now;
        }finally{if(open!=null)close();}
    }
	/** The same from memory when it was open a short time ago (what this mod puts in and takes out is counted at once); only else it is opened. For chests nobody else is at work in. */
	Map<Item, Integer> inspectOwn(BlockPos c) {
		if (!marks.contains(c)) return null;
		return usable(c) && fresh(c) && j.level.hasChunkAt(c) && chest(j.level.getBlockState(c)) ? Map.copyOf(holds(c)) : inspectStock(c);
	}
	/** items: all these chests together, a double chest once. unread: could not be looked into, so items may be too little. */
	record Stores(Map<String, Integer> items, List<BlockPos> unread) {}
	/** Counts what these marked chests hold, the nearest first. Those that were open a short time ago are not opened again. */
	Stores reconcile(Collection<BlockPos> chests) {
		Map<String, Integer> items = new LinkedHashMap<>(); List<BlockPos> unread = new ArrayList<>(); Set<BlockPos> left = new LinkedHashSet<>(chests), done = new HashSet<>();
		while (!left.isEmpty()) {
			BlockPos c = nearest(left); left.remove(c); if (done.contains(c)) continue;
			if (!j.level.hasChunkAt(c)) { unread.add(c); continue; }
			done.add(c); done.add(half(c, j.level.getBlockState(c)));
			Map<Item, Integer> now = inspectOwn(c); if (now == null) unread.add(c); else ids(now).forEach((i, n) -> items.merge(i, n, Integer::sum));
		}
		return new Stores(items, unread);
	}
	boolean deposit(BlockPos c, Item i) { put(c, Map.of(i, 0)); return j.count(i) == 0; }
	/** Puts whole ordinary stacks away until the backpack holds no more of each than this. All in the nearest chest, the next one only when it is full. Returns the number of pieces. */
	int store(Map<Item, Integer> stays) { return store(stays, marks); }
	int store(Map<Item, Integer> stays, Collection<BlockPos> chests) {
		Mind.Run run = Mind.begin("deposit", "", j.age); Set<BlockPos> left = new LinkedHashSet<>(chests); left.retainAll(marks); int moved = 0;
		while (!left.isEmpty() && over(stays)) { BlockPos c = nearest(left); left.remove(c); moved += put(c, stays); }
		if (moved > 0 || !over(stays)) run.end(true, moved, 0, j.age); else run.end(false, 0, 0, j.age);
		return moved;
	}
	/** Is there a stack that may go? */
	boolean over(Map<Item, Integer> stays) { for (ItemStack s : j.bag()) if (goes(s, stays)) return true; return false; }
	private boolean goes(ItemStack s, Map<Item, Integer> stays) { return !s.isEmpty() && stays.containsKey(s.getItem()) && ItemStack.isSameItemSameComponents(s, new ItemStack(s.getItem())) && j.count(s.getItem()) - s.getCount() >= stays.get(s.getItem()); }
	/** For sorting: into this chest alone. The bigger stacks first, so that a stack that was in the backpack before and was not full stays. */
	int stow(BlockPos c, Map<Item, Integer> stays) { return put(c, stays, true); }
	/** For sorting: whole ordinary stacks out of this marked chest, no more of each than this, as long as more than so many slots are free. Returns what came. */
	Map<Item, Integer> take(BlockPos c, Map<Item, Integer> most, int spare) {
		Map<Item, Integer> got = new LinkedHashMap<>(); if (!marks.contains(c)) return got;
		String bad = goOpen(c); if (bad != null) { lost(c, bad); return got; }
		try {
			ChestMenu m = open.getMenu(); int size = rows * 9;
			for (int k = 0; k < size && open != null && free() > spare; k++) {
				ItemStack s = m.getSlot(k).getItem(); Item i = s.getItem();
				if (s.isEmpty() || got.getOrDefault(i, 0) + s.getCount() > most.getOrDefault(i, 0) || !ItemStack.isSameItemSameComponents(s, new ItemStack(i))) continue;
				int had = j.count(i); shift(m, k); j.countChanged(i, had, 6); int n = j.count(i) - had; if (n <= 0) break;
				got.merge(i, n, Integer::sum);
			}
			if (open != null) saw(c, contents(m, size));
		} finally { if (open != null) close(); }
		return got;
	}
	private int put(BlockPos c, Map<Item, Integer> stays) { return put(c, stays, false); }
	private int put(BlockPos c, Map<Item, Integer> stays, boolean big) {
		if (!marks.contains(c)) return 0; String bad = goOpen(c); if (bad != null) { lost(c, bad); return 0; } int moved = 0;
		try {
			ChestMenu m = open.getMenu(); int size = rows * 9; Set<Item> no = new HashSet<>();
			// the smaller stacks first: of 64 and 36 with 64 to stay it is the 36 that go
			List<Integer> slots = new ArrayList<>(); for (int k = size; k < m.slots.size(); k++) slots.add(k); slots.sort(Comparator.comparingInt(k -> (big ? -1 : 1) * m.getSlot(k).getItem().getCount()));
			for (int slot : slots) {
				if (open == null) break; ItemStack s = m.getSlot(slot).getItem(); if (!goes(s, stays) || no.contains(s.getItem())) continue;
				Item i = s.getItem(); int had = j.count(i); shift(m, slot); j.countChanged(i, had, 6); int n = had - j.count(i); if (n <= 0) no.add(i); else moved += n;
			}
			if (open != null) saw(c, contents(m, size));
		} finally { if (open != null) close(); }
		return moved;
	}
	/** Never put away as surplus below this: what crafts and holes on the way need. */
	private static int basic(ItemStack s) { Item i = s.getItem(); return Pick.PLUGS.contains(i) || i == Items.STICK || i == Items.COAL || i == Items.CHARCOAL || s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(net.minecraft.tags.ItemTags.LOGS) ? 64 : 0; }
	/** What was gathered in this run and nobody needs: not the player's own, not what the build or any plan wants, no tools and no food. */
	private Map<Item, Integer> surplus(Set<Item> ask) {
		Map<Item, Integer> bag = new LinkedHashMap<>(), r = new LinkedHashMap<>(); Map<String, Integer> need = ids(stillNeeded());
		for (ItemStack s : j.bag()) if (!s.isEmpty() && !Care.keeps(s) && !ask.contains(s.getItem()) && !keep.contains(s.getItem()) && !extra.containsKey(s.getItem()) && taken.getOrDefault(s.getItem(), 0) <= 0) { bag.merge(s.getItem(), s.getCount(), Integer::sum); need.merge(BlueprintAccounting.id(s.getItem()), basic(s), Math::max); }
		Map<String, Integer> over = Haul.surplus(ids(bag), need, ids(own), Mind.reserve);
		for (Item i : bag.keySet()) { int n = over.getOrDefault(BlueprintAccounting.id(i), 0); if (n > 0) r.put(i, n); }
		return r;
	}
	/** At a chest anyway, in a run that gathers for itself: the surplus stays here. */
	private void stash(ChestMenu m, int size, Set<Item> ask, int pace) {
		if (!j.survival.active || open == null) return; Map<Item, Integer> over = surplus(ask);
		for (int q = size; q < size + 36 && open != null && !over.isEmpty(); q++) {
			ItemStack s = m.getSlot(q).getItem(); Item i = s.getItem(); if (s.isEmpty() || Care.keeps(s) || over.getOrDefault(i, 0) < s.getCount()) continue;
			int had = j.count(i); shift(m, q); j.ticks(pace); j.countChanged(i, had, 6); int n = had - j.count(i); if (n <= 0) return; // the chest is full
			over.merge(i, -n, Integer::sum);
		}
	}
	/** On the way back from gathering: the surplus goes into the nearest marked chest when that is no more than this many blocks away. True when something was put away. Does not walk back. */
	boolean dropOff(int most) { return dropOff(most, Set.of()); }
	/** hold: these stay in the bag all the same. */
	boolean dropOff(int most, Set<Item> hold) {
		if (!any()) return false; Map<Item, Integer> stays = new LinkedHashMap<>(); surplus(hold).forEach((i, n) -> stays.put(i, j.count(i) - n)); if (stays.isEmpty() || !over(stays)) return false;
		List<BlockPos> near = new ArrayList<>(marks); near.removeIf(c -> !usable(c) || c.distManhattan(j.feet()) > most); return !near.isEmpty() && store(stays, near) > 0;
	}
	/** Would dropOff put something away here, as far as is known? */
	boolean takes(BlockPos home, int most, Set<Item> hold) {
		if (!any()) return false; Map<Item, Integer> stays = new LinkedHashMap<>(); surplus(hold).forEach((i, n) -> stays.put(i, j.count(i) - n));
		return !stays.isEmpty() && over(stays) && marks.stream().anyMatch(c -> usable(c) && c.distManhattan(home) <= most);
	}
	/** Drops beside the way back that the build or a plan can use are picked up. */
	private void onTheWay() {
		if (!j.survival.active || j.home == null || free() == 0) return; Map<Item, Integer> need = stillNeeded(); List<Haul.Drop> l = new ArrayList<>(); Map<String, Integer> room = new HashMap<>();
		for (var e : j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, mc.player.getBoundingBox().inflate(16))) {
			ItemStack s = e.getItem(); if (!e.isAlive() || s.isEmpty()) continue; Item i = s.getItem(); String id = BlueprintAccounting.id(i);
			if (need.getOrDefault(i, 0) <= j.count(i) && Mind.reserve.byOthers(null, id) <= j.count(i)) continue;
			l.add(new Haul.Drop(Survival.cell(e.blockPosition()), id, s.getCount())); room.computeIfAbsent(id, k -> room(i));
		}
		if (l.isEmpty()) return;
		for (Haul.Drop d : Haul.along(Survival.cell(j.feet()), Survival.cell(j.home), l, room, 16, .25)) { j.say("pick up", d.item() + " on the way back"); j.gather.collect(Survival.pos(d.at())); }
	}
	private int room(Item i) { int n = free() * max(i); for (ItemStack s : j.bag()) if (s.is(i)) n += Math.max(0, max(i) - s.getCount()); return n; }
	/** The same request the game sends for a shift-click. */
	private void shift(ChestMenu m, int slot) { if (at != null && !at.equals(movingAt)) moving = Journal.chest(movingAt = at); j.input(); j.later(() -> { if (open != null && mc.gui.screen() == open && mc.player.containerMenu == m) mc.gameMode.handleContainerInput(m.containerId, slot, 0, ContainerInput.QUICK_MOVE, mc.player); }); j.half(); }
	private void close() { Screen was = open; j.later(() -> { Screen s = open; open = null; if (s != null && mc.gui.screen() == s) mc.player.closeContainer(); }); j.until(() -> was == null || mc.gui.screen() != was, 2); }

	/** Short of room: only what the Printer itself brought goes back, first what is not needed any more, then what is needed last. Never the player's own things. */
	private void tidy(ChestMenu m, int size, Set<Item> ask, int pace) {
		if (free() >= 4) return; Map<Item, Integer> need = new HashMap<>(), first = new HashMap<>(); int[] k = {0}; needs((p, i, n) -> { need.merge(i, n, Integer::sum); first.putIfAbsent(i, k[0]++); });
		need.merge(Printer.HELPER.asItem(), 64, Integer::sum); if (need.containsKey(Items.WATER_BUCKET)) need.put(Items.BUCKET, 64); for (Item i : Printer.Job.FOOD) need.put(i, 64); // these stay
		for (boolean spare : new boolean[]{true, false}) for (int n = 0; n < 36 && open != null && free() < (spare ? 4 : 1); n++) {
			int slot = -1, late = -1;
			for (int q = size; q < size + 36; q++) {
				ItemStack s = m.getSlot(q).getItem(); Item i = s.getItem(); if (s.isEmpty() || !Care.ordinary(s) || ask.contains(i) || keep.contains(i) || taken.getOrDefault(i, 0) < s.getCount() || j.count(i) - s.getCount() < own.getOrDefault(i, 0)) continue;
				if (spare ? j.count(i) - s.getCount() < need.getOrDefault(i, 0) : !first.containsKey(i)) continue; int v = spare ? 0 : first.get(i); if (v > late) { late = v; slot = q; }
			}
			if (slot < 0) break; Item i = m.getSlot(slot).getItem().getItem(); int had = j.count(i); j.say("put back", name(i) + (spare ? ": not needed any more" : ": needed last")); shift(m, slot); j.ticks(pace); j.countChanged(i, had, 6); if (j.count(i) >= had) return; taken.merge(i, j.count(i) - had, Integer::sum);
		}
	}

	/** Walks to the chest and opens it as a player does. Null when it is open, else what went wrong. */
	private String goOpen(BlockPos c) {
		Set<BlockPos> no = new HashSet<>(); String last = "cannot be reached";
		for (int n = 0; n < 3; n++) {
			if (j.level.hasChunkAt(c) && !chest(j.level.getBlockState(c))) return "is gone";
			Planner.Click[] k = {null}; Planner.Flood way = way(j.feet(), c, 1, f -> (k[0] = Planner.reach(j.level, mc.player, c, f, no)) != null); if (way == null) return last; no.add(k[0].stance());
			if (!j.walk(k[0].stance(), way)) { last = "could not be reached on foot"; continue; }
			if (!chest(j.level.getBlockState(c))) return "is gone"; j.release(mc.options.keyShift); j.crouched(false, 2); // crouched, a click would place the block in hand
			Planner.Click a = Planner.line(j.level, mc.player, c, j.feet(), mc.player.getEyePosition()); if (a == null) { last = "is hidden behind something"; continue; }
			j.turn(a.yaw(), a.pitch(), 60, .5); j.aimed(c, 3); if (!(mc.hitResult instanceof BlockHitResult h) || !h.getBlockPos().equals(c) || mc.player.isCrouching()) { last = "is hidden behind something"; continue; }
			at = c; rows = rows(j.level.getBlockState(c)); j.releaseAll(); vanished = false; opening = c; printer.clicks++; j.click(mc.options.keyUse);
			j.answer(Latency.Kind.SCREEN, () -> open != null || vanished, 60, 30); opening = null; if (open == null) { if (vanished) { vanished = false; return "was taken away"; } last = "does not open"; continue; }
			for (int i = 0, most = Mind.patience(Latency.Kind.SCREEN, 30); i < most && open != null && (open.getMenu().getStateId() == 0 || !lid(c)); i++) j.tick();
			if (open == null) { vanished = false; return "was taken away"; }
			if (!lid(c)) { close(); return "did not open its lid"; } return null;
		}
		return last;
	}
	/** Seen to be open in the world: the screen really belongs to this chest, not to some server menu. */
	private boolean lid(BlockPos c) { BlockState s = j.level.getBlockState(c); return s.getBlock() instanceof BarrelBlock ? s.getValue(BarrelBlock.OPEN) : j.level.getBlockEntity(c) instanceof ChestBlockEntity e && e.getOpenNess(1) > 0; }

	/** For the message at the end: where it looked, and what was wrong there. */
	String note() {
		if (!any()) return ""; if (full) return ". Your backpack is full: make room for it first"; StringBuilder s = new StringBuilder(); List<String> l = new ArrayList<>(); for (BlockPos c : marks) if (usable(c) && when.containsKey(c)) l.add(c.toShortString());
		if (!l.isEmpty()) s.append(". Looked in the marked chests at ").append(String.join(" / ", l)); trouble.forEach((c, w) -> s.append(". The chest at ").append(c.toShortString()).append(" ").append(w)); return s.toString();
	}

	// ---- walking further than the build itself ----
	/** A way over open country. With a drop of one it also works in the other direction; two only when the caller allows it and there is no other. */
	private Planner.Flood way(BlockPos from, BlockPos to, int drops, java.util.function.Predicate<Planner.Flood> good) {
		for (int drop = 1; drop <= drops; drop++) for (int m : new int[]{6, 24, 48}) {
			Planner.Flood f; boolean travel = Planner.travel; Planner.travel = true; var known = Planner.seen; Planner.seen = null; // gathering and mining only count ground they have seen; the player marked the chest, so the way to it need not be explored
			try { f = Planner.flood(j.level, from, Math.min(Math.min(from.getX(), to.getX()), j.x0) - m, Math.max(Math.max(from.getX(), to.getX()), j.x1) + m, Math.min(Math.min(from.getZ(), to.getZ()), j.z0) - m, Math.max(Math.max(from.getZ(), to.getZ()), j.z1) + m, null, drop, j::breathe); } finally { Planner.travel = travel; if (!j.dead) Planner.seen = known; }
			if (good.test(f)) return f;
		}
		return null;
	}
	boolean back() {
		for (int n = 0; n < 3; n++) { if (j.around(j.feet(), null, j.home).contains(j.home)) return true; Planner.Flood f = way(j.feet(), j.home, 2, q -> q.contains(j.home)); if (f == null) return false; j.say("walk back", "to the build"); j.walk(j.home, f); }
		return j.around(j.feet(), null, j.home).contains(j.home);
	}
	boolean near(BlockPos p) { return p.getX() >= j.x0 - 6 && p.getX() <= j.x1 + 6 && p.getZ() >= j.z0 - 6 && p.getZ() <= j.z1 + 6; }
	/** From far away: to the old spot if that still works, else to open ground a few steps beside the build, at the height of its lowest layer. Null: no way. */
	BlockPos goToStart(BlockPos old) {
		int low = Integer.MAX_VALUE; for (BlockPos p : j.want.keySet()) low = Math.min(low, p.getY()); final int y = low, lx = j.x1 - j.x0, lz = j.z1 - j.z0; BlockPos middle = new BlockPos((j.x0 + j.x1) / 2, y, (j.z0 + j.z1) / 2); Set<BlockPos> no = new HashSet<>();
		for (int n = 0; n < 4; n++) {
			BlockPos[] best = {null};
			Planner.Flood f = way(j.feet(), middle, 2, q -> {
				if (old != null && q.contains(old)) { best[0] = old; return true; } double top = 1e9;
				for (BlockPos c : q.prev.keySet()) {
					int dx = Math.max(Math.max(j.x0 - c.getX(), c.getX() - j.x1), 0), dz = Math.max(Math.max(j.z0 - c.getZ(), c.getZ() - j.z1), 0), d = Math.max(dx, dz); if (d < 3 || d > 5 || no.contains(c) || !Planner.standable(j.level, c) || Planner.low(j.level, c)) continue;
					double v = q.cost.get(c) + 20 * Math.abs(c.getY() - y) + .5 * ((dx > 0 ? lx : lz) - Math.min(lx, lz)); if (v < top) { top = v; best[0] = c; }
				}
				return best[0] != null;
			});
			if (f == null) return null; j.home = best[0]; j.say("walk", "to the build, " + f.cost.get(best[0]) + " steps"); if (j.walk(best[0], f)) return best[0]; if (n > 1) no.add(best[0]);
		}
		return null;
	}
}
