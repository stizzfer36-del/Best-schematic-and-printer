package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.*;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Where a blueprint could stand, and which way round: looks at the ground in the loaded chunks and lets Origins compare.
 * Only proposes. The player's own placement moves when apply() is called, and never otherwise. Also counts what digging the site gives.
 */
final class Plot {
	/** One proposal. why and warning are for the screen. present: how it lies now, for comparison. numbers: what it is made of. */
	record Option(BlockPos origin, Rotation rotation, Mirror mirror, double seconds, String why, String warning, boolean present, Origins.Choice numbers) {
		/** "at 10 64 -3, turned 90, 34 s: nothing to dig, ..." */
		String line() {
			return (present ? "as it is now, " : "") + "at " + origin.toShortString() + (rotation == Rotation.NONE ? "" : ", turned " + turned(rotation)) + (mirror == Mirror.NONE ? "" : ", mirrored") + ", " + Math.round(seconds) + " s: " + why + (warning.isEmpty() ? "" : ". Careful: " + warning);
		}
	}
	/** How far round the present place it looks when nothing else is said, and how far down for the ground. */
	static final int RADIUS = 32, DEEP = 24;
	private Plot() {}

	static String turned(Rotation r) { return switch (r) { case CLOCKWISE_90 -> "90 to the right"; case CLOCKWISE_180 -> "half round"; case COUNTERCLOCKWISE_90 -> "90 to the left"; default -> "not"; }; }
	private static String name(Rotation r, Mirror m) { return r.name() + "/" + m.name(); }

	/** The whole comparison inside a job of the Printer, a slice at a time. Empty when there is nothing to compare. Best first, the present place among them. */
	static List<Option> options(Printer.Job j, Placement p, int radius, int most) {
		Survey s = new Survey(j.mc, p, radius);
		while (!s.step(j.pr().slice)) j.half();
		return s.options(most);
	}

	/** The last answer, for the menu and the command inbox, and the blueprint it belongs to. */
	private static List<Option> found = List.of();
	private static Placement foundFor;
	/** Looks for the best place in an errand; the answer is in found() and in the menu afterwards. False: it does not start, Printer.status says why. */
	static boolean compare(Placement p, int radius) {
		return p != null && BlueprintMod.printer.compareSites(p, radius, 8, l -> {
			found = l;
			foundFor = p;
			MenuScreen.say(lines());
			CommandInbox.log("site: " + String.join(" | ", lines()));
		});
	}
	/** Best first. Empty when nothing was compared for the blueprint that is loaded now. */
	static List<Option> found() { return foundFor != null && foundFor == BlueprintMod.placement ? found : List.of(); }
	static List<String> lines() {
		List<String> l = new ArrayList<>();
		for (Option o : found()) l.add((l.size() + 1) + ". " + o.line());
		return l.isEmpty() ? List.of("No place to compare") : l;
	}
	/** Puts the loaded blueprint at the place of this number (1: the best). What came of it, in words. */
	static String use(int number) {
		if (found().isEmpty()) return "Not moved: compare places first";
		if (number < 1 || number > found.size()) return "Not moved: there are " + found.size() + " places";
		String no = apply(foundFor, found.get(number - 1));
		return no == null ? "Moved to " + foundFor.origin.toShortString() : "Not moved: " + no;
	}

	/** Puts the blueprint there. Null when done, else why not. Only on the game thread, and only on the player's word. */
	static String apply(Placement p, Option o) {
		if (BlueprintMod.printer.building(p)) return "it is being built right now: stop first";
		if (Workflow.active() && p == BlueprintMod.placement) return "the market workflow is building it: stop that first";
		if (p.partA != null && p.partB != null) return "only a part of it is chosen, and that part is fixed in the world: take the choice off first";
		p.origin = o.origin;
		p.rotation = o.rotation;
		p.mirror = o.mirror;
		p.update();
		if (p == BlueprintMod.placement) BlueprintMod.saveWork();
		return null;
	}

	/** The comparison in small pieces: call step() each tick (or in a job) until it says true, then options(). It only reads. */
	static final class Survey {
		private enum Stage { FILE, AIR, DONE_ALREADY, SHAPES, LAND, COMPARE, READY }
		private final Minecraft mc; private final Level level; private final Placement p; private final int radius, version; private Stage stage = Stage.FILE;
		private Iterator<Map.Entry<BlockPos, Blueprint.Cell>> file; private Iterator<BlockPos> air; private Iterator<Map.Entry<BlockPos, BlockState>> now;
		/** x, z to low, high, base of the column in the file. */
		private final Map<Long, int[]> columns = new HashMap<>(); private final Map<Item, Integer> items = new HashMap<>(); private int x0 = Integer.MAX_VALUE, z0 = x0, done;
		private BlockPos door; private boolean delicate, floating; private final Deque<Object[]> ways = new ArrayDeque<>(); private final List<Origins.Shape> shapes = new ArrayList<>(); private Origins.Shape own;
		private Origins.Terrain land; private int at, from, to; private final BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
		private Origins.Search search;

		Survey(Minecraft mc, Placement p, int radius) {
			this.mc = mc;
			this.p = p;
			this.radius = Math.clamp(radius, 0, 96);
			version = p == null ? 0 : p.version;
			level = mc.level;
			if (level == null || mc.player == null || p == null || p.bp.cells.isEmpty()) { stage = Stage.READY; return; }
			file = p.bp.cells.entrySet().iterator();
			air = p.bp.air.iterator();
			now = p.world.entrySet().iterator();
		}
		/** Works for about this many nanoseconds. True: finished. When the blueprint is moved meanwhile, it ends without an answer. */
		boolean step(long nanos) {
			long until = System.nanoTime() + nanos;
			while (stage != Stage.READY) {
				if (p.version != version || mc.level != level || mc.player == null) { search = null; stage = Stage.READY; break; }
				piece(until);
				if (System.nanoTime() - until > 0) break;
			}
			return stage == Stage.READY;
		}
		private void piece(long until) {
			switch (stage) {
				case FILE -> { for (int n = 0; n < 256; n++) { if (!file.hasNext()) { stage = Stage.AIR; return; } var e = file.next(); block(e.getKey(), e.getValue()); } }
				case AIR -> { for (int n = 0; n < 512; n++) { if (!air.hasNext()) { stage = Stage.DONE_ALREADY; return; } column(air.next(), false); } }
				case DONE_ALREADY -> { for (int n = 0; n < 256; n++) { if (!now.hasNext()) { orientations(); stage = Stage.SHAPES; return; } var e = now.next(); if (level.hasChunkAt(e.getKey()) && ours(level.getBlockState(e.getKey()), e.getValue())) done++; } }
				case SHAPES -> { if (ways.isEmpty()) { ground(); stage = Stage.LAND; return; } Object[] o = ways.poll(); shape((Rotation) o[0], (Mirror) o[1]); }
				case LAND -> { for (int n = 0; n < 32; n++) { if (at >= land.width * land.depth) { compare(); stage = Stage.COMPARE; return; } look(land.x0 + at % land.width, land.z0 + at / land.width); at++; } }
				case COMPARE -> { if (search.step(until)) stage = Stage.READY; }
				case READY -> { }
			}
		}
		// ---- the blueprint, seen from above ----
		private void block(BlockPos b, Blueprint.Cell c) {
			x0 = Math.min(x0, b.getX());
			z0 = Math.min(z0, b.getZ());
			if (p.hidden.contains(c.region())) return;
			column(b, true);
			BlockState s = c.state();
			if (Things.machine(s) || s.getBlock() instanceof LiquidBlock) delicate = true;
			if (s.getBlock() instanceof DoorBlock && !Placement.secondHalf(s) && (door == null || b.getY() < door.getY())) door = b.immutable();
			if (!Placement.secondHalf(s) && !Steps.unsupported(s)) items.merge(Steps.item(s), Placement.count(s), Integer::sum);
		}
		private void column(BlockPos b, boolean block) {
			x0 = Math.min(x0, b.getX());
			z0 = Math.min(z0, b.getZ());
			int[] c = columns.computeIfAbsent(BlockPos.asLong(b.getX(), 0, b.getZ()), k -> new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE, Origins.Column.NO_BLOCK});
			c[0] = Math.min(c[0], b.getY());
			c[1] = Math.max(c[1], b.getY());
			if (block && (c[2] == Origins.Column.NO_BLOCK || b.getY() < c[2])) c[2] = b.getY();
		}
		/** All eight ways it can lie: four turns, each also mirrored. */
		private void orientations() {
			Mirror other = p.mirror == Mirror.FRONT_BACK ? Mirror.FRONT_BACK : Mirror.LEFT_RIGHT; // the two mirrors differ only by half a turn
			for (Mirror m : List.of(Mirror.NONE, other)) for (Rotation r : Rotation.values()) ways.add(new Object[]{r, m});
		}
		private void shape(Rotation r, Mirror m) {
			int lx = Integer.MAX_VALUE, lz = lx;
			List<int[]> l = new ArrayList<>(columns.size());
			for (var e : columns.entrySet()) {
				BlockPos b = BlockPos.of(e.getKey());
				BlockPos t = StructureTemplate.transform(new BlockPos(b.getX(), 0, b.getZ()), m, r, BlockPos.ZERO);
				int[] c = e.getValue();
				lx = Math.min(lx, t.getX());
				lz = Math.min(lz, t.getZ());
				l.add(new int[]{t.getX(), t.getZ(), c[0], c[1], c[2]});
			}
			if (l.isEmpty()) return;
			List<Origins.Column> all = new ArrayList<>(l.size());
			for (int[] c : l) all.add(new Origins.Column(c[0] - lx, c[1] - lz, c[2], c[3], c[4]));
			Cell in = null;
			if (door != null) { BlockPos d = StructureTemplate.transform(new BlockPos(door.getX(), 0, door.getZ()), m, r, BlockPos.ZERO); in = new Cell(d.getX() - lx, door.getY(), d.getZ() - lz); }
			String careful = m != Mirror.NONE && delicate ? "redstone, rails and water can work differently when they are mirrored" : "";
			Origins.Shape s = new Origins.Shape(name(r, m), all, in, careful);
			shapes.add(s);
			if (r == p.rotation && m == p.mirror) own = s;
		}

		// ---- the ground ----
		/** How large the land is that has to be known, and at which heights the ground is looked for. */
		private void ground() {
			if (own == null) { land = new Origins.Terrain(0, 0, 0, 0); return; }
			int foot = p.origin.getY() + own.foot, high = p.maxY, seen = 0, hangs = 0, n = 0;
			for (var e : p.world.entrySet()) { // hanging in the air on purpose? A sample of its lowest blocks
				BlockPos b = e.getKey();
				if (b.getY() > foot + 1) continue;
				if (n++ > 400) break;
				if (!level.hasChunkAt(b)) continue;
				seen++;
				boolean free = true;
				for (int k = 1; k <= 5 && free; k++) free = passes(level.getBlockState(b.below(k)));
				if (free) hangs++;
			}
			floating = seen > 0 && hangs > seen * .7;
			int most = Math.max(own.width, own.depth) + radius + 6;
			int mx = p.origin.getX() + own.width / 2, mz = p.origin.getZ() + own.depth / 2;
			land = new Origins.Terrain(mx - most, mz - most, 2 * most + 1, 2 * most + 1);
			BlockPos me = mc.player.blockPosition();
			int head = 1;
			while (head < 32 && level.getBlockState(me.above(head + 1)).getCollisionShape(level, me.above(head + 1)).isEmpty()) head++; // under a roof or in the Nether not from above the ceiling
			from = floating ? high + 1 : Math.max(me.getY() + head, foot);
			to = floating ? foot - 2 : Math.min(me.getY(), foot) - DEEP;
		}
		private static boolean passes(BlockState s) { return s.isAir() || s.canBeReplaced() && s.getFluidState().isEmpty(); }
		/** Down this column to the first thing that is not a plant. */
		private void look(int x, int z) {
			q.set(x, from, z);
			if (!level.hasChunkAt(q)) return;
			int tall = 0, top = Integer.MIN_VALUE;
			boolean mine = false;
			for (int y = from; y >= to; y--) {
				q.set(x, y, z);
				BlockState s = level.getBlockState(q);
				if (passes(s)) continue;
				if (!s.getFluidState().isEmpty() && (s.getBlock() instanceof LiquidBlock || s.canBeReplaced() || s.is(Blocks.BUBBLE_COLUMN))) { land.set(x, z, s.getFluidState().is(FluidTags.LAVA) ? Origins.Kind.LAVA : Origins.Kind.WATER, y, tall, top); return; }
				BlockState w = p.world.get(q);
				if (w != null && ours(s, w)) { mine = true; top = Math.max(top, y); continue; }
				if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.getBlock() instanceof VegetationBlock) { tall++; top = Math.max(top, y); continue; }
				boolean made = Gather.madeBlock(s) || !Excavate.natural(s) || level.getBlockEntity(q) != null;
				land.set(x, z, made ? Origins.Kind.MADE : mine ? Origins.Kind.OWN : Origins.Kind.GROUND, y, tall, top);
				return;
			}
			land.set(x, z, mine ? Origins.Kind.OWN : Origins.Kind.GROUND, to - 1, tall, top); // deeper than it matters
		}
		/** How deep its foot lies in even ground now: on purpose, so it does so elsewhere too. */
		private int sink() {
			if (floating) return 0;
			Map<Integer, Integer> deep = new HashMap<>();
			int n = 0;
			for (var e : columns.entrySet()) {
				int[] c = e.getValue();
				if (c[2] == Origins.Column.NO_BLOCK || c[2] > own.foot + 1 || n > 2000) continue;
				BlockPos b = BlockPos.of(e.getKey());
				BlockPos t = StructureTemplate.transform(new BlockPos(b.getX(), 0, b.getZ()), p.mirror, p.rotation, BlockPos.ZERO);
				int x = t.getX() + p.origin.getX() - low[0], z = t.getZ() + p.origin.getZ() - low[1];
				if (land.kind(x, z) != Origins.Kind.GROUND) continue;
				n++;
				deep.merge(land.ground(x, z) + 1 - p.origin.getY() - own.foot, 1, Integer::sum);
			}
			for (var e : deep.entrySet()) if (e.getKey() > 0 && e.getKey() <= p.maxY - p.minY + 1 && e.getValue() > n * .7) return e.getKey();
			return 0;
		}
		private int[] low;
		private int[] lowest() { int lx = Integer.MAX_VALUE, lz = lx; for (long k : columns.keySet()) { BlockPos b = BlockPos.of(k), t = StructureTemplate.transform(new BlockPos(b.getX(), 0, b.getZ()), p.mirror, p.rotation, BlockPos.ZERO); lx = Math.min(lx, t.getX()); lz = Math.min(lz, t.getZ()); } return new int[]{lx, lz}; }

		private void compare() {
			if (own == null) { search = new Origins.Search(new Origins.Ask(land, List.of(), "", new Cell(0, 0, 0), new Cell(0, 0, 0), List.of(), 0, 0, false, 0, 0, Origins.Rates.USUAL)); return; }
			low = lowest();
			double place = Mind.meter.seconds("place", "full", 1, .5), dig = Mind.meter.seconds("dig", "ground", 1, Origins.Rates.USUAL.dig());
			Origins.Rates r = new Origins.Rates(dig, Math.max(.2, place), Origins.Rates.USUAL.step(), Origins.Rates.USUAL.water(), Origins.Rates.USUAL.unknown());
			double stacks = 0;
			for (var e : items.entrySet()) if (e.getKey() != Items.AIR) stacks += Math.ceil(e.getValue() / (double) Math.max(1, new ItemStack(e.getKey()).getMaxStackSize()));
			List<Cell> chests = new ArrayList<>();
			for (BlockPos c : BlueprintMod.printer.supplies) chests.add(cell(c));
			search = new Origins.Search(new Origins.Ask(land, shapes, own.name, cell(p.origin), cell(mc.player.blockPosition()), chests, (int) Math.ceil(stacks / 27), radius, floating, sink(), done * place, r));
		}
		/** After step() said true: the best ones first, with the present place among them. */
		List<Option> options(int most) {
			if (search == null || stage != Stage.READY) return List.of();
			List<Option> l = new ArrayList<>();
			for (Origins.Choice c : search.best(Math.max(1, most))) {
				String[] n = c.shape().split("/");
				l.add(new Option(new BlockPos(c.origin().x(), c.origin().y(), c.origin().z()), Rotation.valueOf(n[0]), Mirror.valueOf(n[1]), c.seconds(), c.why(), c.warning(), c.present(), c));
			}
			return List.copyOf(l);
		}
	}
	static Cell cell(BlockPos p) { return new Cell(p.getX(), p.getY(), p.getZ()); }
	static BlockPos pos(Cell c) { return new BlockPos(c.x(), c.y(), c.z()); }
	static String id(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString(); }

	/** Something of the blueprint that stands here already and did not grow here by itself. */
	static boolean ours(BlockState s, BlockState want) { return !s.isAir() && s.getBlock() == want.getBlock() && !Excavate.natural(s) && s.getFluidState().isEmpty(); }

	// ---- what the site itself gives ----
	/** Does natural ground stand here where the blueprint wants another block (want) or air (null)? The same question Excavate asks before it digs. */
	static boolean inTheWay(Level l, BlockPos p, BlockState s, BlockState want) {
		if (s.isAir() || !s.getFluidState().isEmpty() || !Excavate.natural(s) || Gather.madeBlock(s) || l.getBlockEntity(p) != null || s.getDestroySpeed(l, p) < 0) return false;
		return want == null || !Placement.done(s, want) && !Steps.same(s, want) && !Steps.till(s, want) && !s.canBeReplaced() && !Steps.canGrow(s, want);
	}
	/** What digging the ground out of the way of this blueprint gives, as numbers: only loaded ground, only what "can" says may be broken with its drop (null: anything). Rounded down. Digs nothing. */
	static Map<Item, Integer> recoverable(Level l, Placement p, Predicate<BlockState> can, Runnable breathe) {
		Map<String, Integer> blocks = new HashMap<>();
		int n = 0;
		for (var e : p.visible.entrySet()) {
			if ((++n & 1023) == 0) breathe.run();
			if (l.hasChunkAt(e.getKey())) count(l, e.getKey(), e.getValue(), can, blocks);
		}
		for (BlockPos b : p.air) {
			if ((++n & 1023) == 0) breathe.run();
			if (!p.visible.containsKey(b) && l.hasChunkAt(b)) count(l, b, null, can, blocks);
		}
		return drops(blocks);
	}
	private static Map<Item, Integer> drops(Map<String, Integer> blocks) {
		Map<Item, Integer> m = new LinkedHashMap<>();
		Salvage.yield(blocks).forEach((i, k) -> m.merge(BlueprintAccounting.item(i), k, Integer::sum));
		return m;
	}
	/** What digging out this box gives: for a box of the size Excavate takes. */
	static Map<Item, Integer> recoverable(Level l, BlockPos a, BlockPos b) {
		Map<String, Integer> blocks = new HashMap<>();
		for (BlockPos p : BlockPos.betweenClosed(BlockPos.min(a, b), BlockPos.max(a, b))) if (l.hasChunkAt(p)) count(l, p, null, null, blocks);
		return drops(blocks);
	}
	/** The same with nothing left out, in one go: for the game thread and a small blueprint. */
	static Map<Item, Integer> recoverable(Level l, Placement p) { return recoverable(l, p, null, () -> { }); }
	private static void count(Level l, BlockPos b, BlockState want, Predicate<BlockState> can, Map<String, Integer> blocks) {
		BlockState s = l.getBlockState(b);
		if (inTheWay(l, b, s, want) && (can == null || can.test(s))) blocks.merge(id(s), 1, Integer::sum);
	}
	/** Materials by item id that have to come from elsewhere when the site is dug first (Printer.digFirst). */
	static Map<String, Integer> afterDigging(Minecraft mc, Placement p) {
		Map<String, Integer> gives = new HashMap<>();
		recoverable(mc.level, p).forEach((i, n) -> gives.put(BlueprintAccounting.id(i), n));
		return Salvage.rest(BlueprintAccounting.need(mc, p), gives);
	}
}
