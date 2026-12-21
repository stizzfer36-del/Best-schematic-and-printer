package blueprint.mod;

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
	private List<BlockPos> order; private boolean full, noDirt, noFood;
	// the one screen that may be open: what came of our own click on a marked chest
	private BlockPos opening, at; private int rows; private ContainerScreen open; private boolean vanished;

	Supply(Printer printer, Printer.Job j) { this.printer = printer; this.j = j; mc = j.mc; marks = printer.supplies; own = counts(); }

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
			ScreenKeyboardEvents.allowKeyPress(screen).register((s, k) -> !p.interrupt(s, BlueprintMod.stopKey.matches(k) ? "Stop key" : "a key was pressed while a chest or the backpack was open"));
			ScreenMouseEvents.allowMouseClick(screen).register((s, k) -> !p.interrupt(s, "the mouse was clicked while a chest or the backpack was open"));
		});
	}

	// ---- what is there, what is needed ----
	boolean any() { return !marks.isEmpty(); }
	private Map<Item, Integer> counts() { Map<Item, Integer> m = new HashMap<>(); if (mc.player != null) for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum); return m; }
	int free() { int n = 0; for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (s.isEmpty()) n++; return n; }
	private static int max(Item i) { return new ItemStack(i).getMaxStackSize(); }
	private boolean has(Set<Item> ask) { for (Item i : ask) if (j.count(i) > 0) return true; return false; }
	private int sum(Set<Item> ask) { int n = 0; for (Item i : ask) n += j.count(i); return n; }
	private boolean usable(BlockPos c) { return !trouble.containsKey(c); }
	private boolean unseen() { for (BlockPos c : marks) if (usable(c) && !seen.containsKey(c)) return true; return false; }
	private int stock(Item i) { int n = 0; for (var e : seen.entrySet()) if (usable(e.getKey())) n += e.getValue().getOrDefault(i, 0); return n; }
	private boolean mayHave(Set<Item> ask) { if (unseen()) return true; for (Item i : ask) if (stock(i) > 0) return true; return false; }
	private static String name(Item i) { return new ItemStack(i).getHoverName().getString(); }

	private interface Need { void at(BlockPos p, Item i, int n); }
	/** When its turn comes in the order of work: thing by thing, each from the lowest layer up. Loose lava is poured after all blocks. */
	private long turn(BlockPos p) { return (Steps.source(j.want.get(p)) && Steps.bucket(j.want.get(p)) == Items.LAVA_BUCKET ? 1L << 62 : j.things == null || !j.things.of.containsKey(p) ? 0 : (long) j.things.of.get(p).number << 32) + p.getY() - (Printer.Job.upward(j.want.get(p)) ? 1 : 0); }
	/** Everything still missing, in the order it gets built. Water counts as one water bucket. */
	private void needs(Need f) {
		if (order == null) { order = new ArrayList<>(j.want.keySet()); order.removeIf(p -> Steps.unsupported(j.want.get(p)) && !Steps.source(j.want.get(p))); order.sort(Comparator.comparingLong(this::turn)); } int k = 0;
		for (BlockPos p : order) {
			if ((++k & 255) == 0) j.breathe(); BlockState w = j.want.get(p), s = j.level.getBlockState(p); if (Placement.done(s, w) || Placement.secondHalf(w) || Steps.unsupported(w) && !Steps.source(w) || j.sent.containsKey(p) || j.tries.getOrDefault(p, 0) >= 12) continue;
			boolean grow = Steps.canGrow(s, w);
			if (Steps.source(w)) { if (!Steps.source(s)) f.at(p, Steps.bucket(w), 1); continue; }
			if (!Steps.same(s, w) && (s.canBeReplaced() || grow)) f.at(p, Steps.item(w), Placement.count(w) - (grow ? Placement.count(s) : 0));
			if (Steps.wet(w) && !Steps.wet(s)) f.at(p, Items.WATER_BUCKET, 1);
		}
	}

	/** Slots handed out to items, one per stack. */
	private final class Load {
		final LinkedHashMap<Item, Integer> goal = new LinkedHashMap<>(); final Map<Item, Integer> cover = counts(), left = new HashMap<>(), need = new HashMap<>(); int room = free(); final boolean unknown = unseen();
		void to(Item i, int want, int keep) {
			while (cover.getOrDefault(i, 0) < want) { int have = left.computeIfAbsent(i, Supply.this::stock); if (room <= keep || have <= 0 && !unknown) return; room--; cover.merge(i, max(i), Integer::sum); left.put(i, have - max(i)); }
			goal.merge(i, want, Math::max);
		}
	}
	/** What to bring, most urgent first, as the number to have afterwards. Each stack taken is a slot; two stay free (one when there is little room), and more where buckets will be filled. */
	private LinkedHashMap<Item, Integer> plan(Set<Item> ask, int least) {
		Load l = new Load(); final int keep = l.room > 8 ? 2 : 1; long[] dry = {0, Long.MAX_VALUE}; needs((p, i, n) -> { if (i == Items.WATER_BUCKET) { long y = turn(p); if (y < dry[1]) { dry[1] = y; dry[0] = 0; } if (y == dry[1]) dry[0]++; } });
		if (!has(ask) || least > 1) for (Item i : ask) if (stock(i) > 0 || l.unknown && ask.size() == 1) { l.to(i, Math.max(least, 1), 0); break; }
		Item dirt = Printer.HELPER.asItem(); if (j.count(dirt) < 24) l.to(dirt, 40, keep);
		int full = j.count(Items.WATER_BUCKET), many = (int) Math.min(dry[0], 20); if (j.count(Items.BUCKET) + full < Math.min(dry[0], 8)) l.to(Items.BUCKET, many - full, keep);
		if (sum(Printer.Job.FOOD) < 8) for (Item i : Printer.Job.FOOD) if (stock(i) > 0) { l.to(i, 32, keep); break; }
		boolean[] past = {false};
		needs((p, i, n) -> {
			if (i == Items.WATER_BUCKET) return;
			if (!past[0] && turn(p) > dry[1]) { // what is still in the backpack when the buckets get filled
				past[0] = true; int held = 0; for (var e : l.cover.entrySet()) if (e.getKey() != Items.WATER_BUCKET) held += Mth.positiveCeilDiv(Math.max(0, e.getValue() - l.need.getOrDefault(e.getKey(), 0)), max(e.getKey())); l.room = Math.min(l.room, Math.max(2, 36 - held - Math.min(many, 18)));
			}
			l.to(i, l.need.merge(i, n, Integer::sum), keep);
		});
		return l.goal;
	}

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
	Set<Item> known() { Set<Item> r = new LinkedHashSet<>(); for (var e : seen.entrySet()) if (usable(e.getKey()) && marks.contains(e.getKey())) r.addAll(e.getValue().keySet()); return r; }
	boolean knows(Item i) { return stock(i) > 0; }
	/** Opens the chests nobody looked into yet, to see whether there is one more of it. */
	void look(Item i) { if (any() && unseen()) bring(i, j.count(i) + 1); }
	private final Set<Item> keep = new HashSet<>();

	private boolean trip(Set<Item> ask, int least, boolean must) {
		j.settleSent(); j.releaseAll(); long began = j.age; int opened = printer.chestsOpened, was = sum(ask); looked.clear(); trouble.clear(); full = false; printer.supplyTrips++; Map<Item, Integer> before = counts(); String what = ask.size() == 1 ? name(ask.iterator().next()) : ask.contains(Items.BUCKET) ? "buckets" : "food";
		if (j.deck != null) { BlueprintMod.LOG.info("Printer supply: down from the platform at {}", j.feet().toShortString()); j.decked.remove(j.deck); j.comeDown(); } // up on a platform: down first, and up again later
		for (int n = 0; n < 4 && way(j.feet(), j.home, 2, q -> q.contains(j.home)) == null && !j.escape(); n++) j.moved(5);
		for (int n = 0; n <= marks.size(); n++) { BlockPos c = choose(ask, least, must, was); if (c == null) break; j.say("fetch", what + " and what comes next, from the chest at " + c.toShortString()); looked.add(c); visit(c, ask, least); }
		boolean back = back(); Map<Item, Integer> got = counts(); before.forEach((i, n) -> got.merge(i, -n, Integer::sum)); got.values().removeIf(n -> n == 0);
		printer.supplyTicks += j.age - began; BlueprintMod.LOG.info("Printer supply: trip {} for {}, {} chests opened, {} s, brought {}{}{}", printer.supplyTrips, what, printer.chestsOpened - opened, (j.age - began) / 20.0, got, trouble.isEmpty() ? "" : ", trouble " + trouble, back ? "" : ", no way back");
		if (!back) printer.problems.add("no way back from the chests to the build");
		return back && sum(ask) > was;
	}
	/** The next chest worth opening on this trip: one known to have it, then one never seen, then, rather than stop, the others again. */
	private BlockPos choose(Set<Item> ask, int least, boolean must, int was) {
		boolean still = sum(ask) <= was; if (full && still) return null;
		Set<BlockPos> all = new LinkedHashSet<>(marks); all.removeAll(looked); all.removeIf(c -> !usable(c)); if (all.isEmpty()) return null; List<Set<BlockPos>> tiers = new ArrayList<>();
		if (still) { tiers.add(holding(all, ask)); tiers.add(fresh(all)); if (must) { Set<BlockPos> old = new LinkedHashSet<>(all); old.removeIf(c -> j.age - when.getOrDefault(c, -999L) < 200); tiers.add(old); } }
		else {
			Set<Item> more = new HashSet<>(); boolean unknown = false;
			for (var e : plan(ask, least).entrySet()) { int lack = e.getValue() - j.count(e.getKey()); if (lack <= 0) continue; more.add(e.getKey()); for (BlockPos c : all) lack -= seen.getOrDefault(c, Map.of()).getOrDefault(e.getKey(), 0); unknown |= lack > 0; }
			tiers.add(holding(all, more)); if (unknown) tiers.add(fresh(all));
		}
		for (Set<BlockPos> t : tiers) { BlockPos best = null; for (BlockPos c : t) if (best == null || c.distSqr(j.feet()) < best.distSqr(j.feet())) best = c; if (best != null) return best; }
		return null;
	}
	private Set<BlockPos> holding(Set<BlockPos> all, Set<Item> ask) { Set<BlockPos> r = new LinkedHashSet<>(); for (BlockPos c : all) for (Item i : ask) if (seen.getOrDefault(c, Map.of()).getOrDefault(i, 0) > 0) r.add(c); return r; }
	private Set<BlockPos> fresh(Set<BlockPos> all) { Set<BlockPos> r = new LinkedHashSet<>(all); r.removeAll(seen.keySet()); return r; }

	private void visit(BlockPos c, Set<Item> ask, int least) {
		String bad = goOpen(c); if (bad != null) { trouble.put(c, bad); seen.remove(c); return; }
		printer.chestsOpened++; when.put(c, j.age); j.say("chest", "take what the coming layers need"); ChestMenu menu = open.getMenu(); int size = rows * 9; seen.put(c, contents(menu, size)); int pace = Math.max(3, printer.feel.bag()); j.ticks(pace);
		boolean lacking = !has(ask); tidy(menu, size, ask, pace);
		for (var e : plan(ask, least).entrySet()) {
			Item i = e.getKey(); int stuck = 0;
			while (open != null && j.count(i) < e.getValue() && stuck < 2) {
				int slot = -1; for (int k = 0; k < size; k++) { ItemStack s = menu.getSlot(k).getItem(); if (s.is(i) && (slot < 0 || s.getCount() > menu.getSlot(slot).getItem().getCount())) slot = k; } if (slot < 0) break;
				int had = j.count(i); shift(menu, slot); j.ticks(pace); j.countChanged(i, had, 6); int got = j.count(i) - had; if (got > 0) taken.merge(i, got, Integer::sum); else if (free() == 0) break; else stuck++;
			}
		}
		int id = menu.getStateId(); j.until(() -> menu.getStateId() != id, 3); // the server corrects anything it saw differently: its next answer, or three ticks
		if (open != null) { var now = contents(menu, size); seen.put(c, now); if (lacking && !has(ask) && free() == 0) for (Item i : ask) full |= now.containsKey(i); close(); }
		if (vanished) { vanished = false; trouble.put(c, "was taken away"); seen.remove(c); }
	}
	private static Map<Item, Integer> contents(ChestMenu m, int size) { Map<Item, Integer> r = new HashMap<>(); for (int k = 0; k < size; k++) { ItemStack s = m.getSlot(k).getItem(); if (!s.isEmpty()) r.merge(s.getItem(), s.getCount(), Integer::sum); } return r; }
	/** The same request the game sends for a shift-click. */
	Map<Item,Integer> inspectStock(BlockPos c){
        if(!marks.contains(c)||goOpen(c)!=null)return null;
        try{
            if(open==null||vanished||open.getMenu().getStateId()==0)return null;
            return contents(open.getMenu(),rows*9);
        }finally{if(open!=null)close();}
    }
    boolean deposit(BlockPos c,Item i){
  if(!marks.contains(c)||goOpen(c)!=null)return false;
  try{
   var m=open.getMenu();
   for(int slot=rows*9;slot<m.slots.size()&&open!=null;slot++){
    var stack=m.getSlot(slot).getItem();
    if(!stack.is(i)||!ItemStack.isSameItemSameComponents(stack,new ItemStack(i)))continue;
    int had=j.count(i);shift(m,slot);j.countChanged(i,had,6);
   }
   seen.remove(c);
   return j.count(i)==0;
  }finally{if(open!=null)close();}
 }
 private void shift(ChestMenu m, int slot) { j.input(); j.later(() -> { if (open != null && mc.gui.screen() == open && mc.player.containerMenu == m) mc.gameMode.handleContainerInput(m.containerId, slot, 0, ContainerInput.QUICK_MOVE, mc.player); }); j.half(); }
	private void close() { Screen was = open; j.later(() -> { Screen s = open; open = null; if (s != null && mc.gui.screen() == s) mc.player.closeContainer(); }); j.until(() -> was == null || mc.gui.screen() != was, 2); }

	/** Short of room: only what the Printer itself brought goes back, first what is not needed any more, then what is needed last. Never the player's own things. */
	private void tidy(ChestMenu m, int size, Set<Item> ask, int pace) {
		if (free() >= 4) return; Map<Item, Integer> need = new HashMap<>(), first = new HashMap<>(); int[] k = {0}; needs((p, i, n) -> { need.merge(i, n, Integer::sum); first.putIfAbsent(i, k[0]++); });
		need.merge(Printer.HELPER.asItem(), 64, Integer::sum); if (need.containsKey(Items.WATER_BUCKET)) need.put(Items.BUCKET, 64); for (Item i : Printer.Job.FOOD) need.put(i, 64); // these stay
		for (boolean spare : new boolean[]{true, false}) for (int n = 0; n < 36 && open != null && free() < (spare ? 4 : 1); n++) {
			int slot = -1, late = -1;
			for (int q = size; q < size + 36; q++) {
				ItemStack s = m.getSlot(q).getItem(); Item i = s.getItem(); if (s.isEmpty() || ask.contains(i) || keep.contains(i) || taken.getOrDefault(i, 0) < s.getCount() || j.count(i) - s.getCount() < own.getOrDefault(i, 0)) continue;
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
			for (int i = 0; i < 60 && open == null && !vanished; i++) j.tick(); opening = null; if (open == null) { if (vanished) { vanished = false; return "was taken away"; } last = "does not open"; continue; }
			for (int i = 0; i < 30 && open != null && (open.getMenu().getStateId() == 0 || !lid(c)); i++) j.tick();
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
			Planner.Flood f; Planner.travel = true;
			try { f = Planner.flood(j.level, from, Math.min(Math.min(from.getX(), to.getX()), j.x0) - m, Math.max(Math.max(from.getX(), to.getX()), j.x1) + m, Math.min(Math.min(from.getZ(), to.getZ()), j.z0) - m, Math.max(Math.max(from.getZ(), to.getZ()), j.z1) + m, null, drop, j::breathe); } finally { Planner.travel = false; }
			if (good.test(f)) return f;
		}
		return null;
	}
	private boolean back() {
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
