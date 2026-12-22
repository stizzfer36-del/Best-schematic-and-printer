package blueprint.mod;

import blueprint.mod.Printer.Job;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Smallest safe ocean platform, chest/stations layout, marked storage chests and bag<->chest transfer helpers. */
public final class WorkflowStorage {
	/** Full-block floor materials, preferred first. Floor cells double as the walkable path while building. */
	private static final List<Item> FLOOR = List.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.STONE_BRICKS, Items.TUFF, Items.BIRCH_PLANKS);
	private WorkflowStorage() {}

	public static final class Layout {
		public int w, h; public BlockPos origin, anchorFloor, anchorFeet;
		public final Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
		public final List<BlockPos> chests = new ArrayList<>();
		public final Map<String, Integer> items = new LinkedHashMap<>();
		public Item floor;
	}

	/**
	 * Deterministic layout: keep existing solid cells, reserve a connected full-block floor path around the anchor and
	 * put chests/crafting table/furnace only on free cells adjacent to that path. Existing chests count as storage.
	 * The grid starts at 4x4 and expands only until the stations and walkable path fit.
	 */
	public static Layout layout(Minecraft mc, Placement real, BlockPos anchorFloor) {
		Map<String, Integer> need = BlueprintAccounting.need(mc, real); int stacks = BlueprintAccounting.stacks(need);
		int doubles = Math.max(1, (stacks + 53) / 54), chestBlocks = doubles * 2 + 2;
		for (int area = 16; area <= 64; area++) {
			for (int w = 4; w <= 8; w++) {
				int h = area / w; if (h < 4 || h > 8 || w * h != area) continue;
				Layout l = tryLayout(mc, anchorFloor, w, h, chestBlocks);
				if (l != null) return l;
			}
		}
		throw new IllegalStateException("no room for workflow storage layout");
	}

	private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

	private static boolean solid(BlockState s) { return !s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced(); }

	private static Layout tryLayout(Minecraft mc, BlockPos anchorFloor, int w, int h, int chestBlocks) {
		int ax = w / 2, az = h / 2; BlockPos origin = anchorFloor.offset(-ax, 0, -az);
		int n = w * h;
		BlockState[] cur = new BlockState[n];
		boolean[] fixed = new boolean[n], fixedChest = new boolean[n];
		int existing = 0, existingChests = 0, existingTables = 0, existingFurnaces = 0, baseFloor = 0;
		int anchorIdx = az * w + ax;
		for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
			int i = z * w + x; BlockPos p = origin.offset(x, 0, z); BlockState s = mc.level.getBlockState(p);
			if (!solid(s) || s.getCollisionShape(mc.level, p).isEmpty()) continue;
			cur[i] = s; existing++; fixed[i] = true;
			if (s.is(Blocks.CHEST)) { fixedChest[i] = true; existingChests++; }
			else { baseFloor++; if (s.is(Blocks.CRAFTING_TABLE)) existingTables++; if (s.is(Blocks.FURNACE)) existingFurnaces++; }
		}
		// anchorFloor must count as a floor cell even if its state lookup missed (it is the block under the player)
		if (!fixed[anchorIdx] || fixedChest[anchorIdx]) return null;
		int newChests = Math.max(0, chestBlocks - existingChests), newTables = Math.max(0, 1 - existingTables), newFurnaces = Math.max(0, 1 - existingFurnaces);
		int stations = newChests + newTables + newFurnaces;
		int free = n - existing; if (stations > free) return null;
		int newFloor = free - stations;
		int targetFloor = baseFloor + newFloor;
		List<Integer> freeCells = new ArrayList<>(); for (int i = 0; i < n; i++) if (!fixed[i]) freeCells.add(i);

		// Fixed floor cells should be connected through anchor; if more arrive later only free floor may connect them.
		boolean[] chosen = null;
		Random rnd = new Random(0x5EEDL ^ (w * 73856093L) ^ (h * 19349663L) ^ (existing * 83492791L));
		for (int attempt = 0; attempt < 1200 && chosen == null; attempt++) {
			boolean[] fl = new boolean[n]; for (int i = 0; i < n; i++) fl[i] = fixed[i] && !fixedChest[i];
			int count = baseFloor; int guard = 0;
			while (count < targetFloor && guard++ < n * 3) {
				// frontier free cells cardinally adjacent to the current floor set
				List<Integer> front = new ArrayList<>();
				for (int i : freeCells) if (!fl[i]) {
					int x = i % w, z = i / w; boolean near = false;
					for (int d = 0; d < 4; d++) { int nx = x + DX[d], nz = z + DZ[d]; if (nx < 0 || nx >= w || nz < 0 || nz >= h) continue; if (fl[nz * w + nx]) { near = true; break; } }
					if (near) front.add(i);
				}
				if (front.isEmpty()) break;
				int best = -1; double bestScore = -1;
				for (int i : front) {
					int x = i % w, z = i / w, dom = 0;
					for (int d = 0; d < 4; d++) { int nx = x + DX[d], nz = z + DZ[d]; if (nx < 0 || nx >= w || nz < 0 || nz >= h) continue; int j = nz * w + nx; if (!fl[j] && (fixed[j] ? fixedChest[j] : true)) dom++; }
					// prefer cells that are close to the anchor and touch more not-yet covered cells
					double score = dom * 10.0 - Math.abs(x - ax) * 1.3 - Math.abs(z - az) * 1.3 + rnd.nextDouble() * (attempt == 0 ? 0.01 : 2.5);
					if (score > bestScore) { bestScore = score; best = i; }
				}
				if (best < 0) break;
				fl[best] = true; count++;
			}
			if (count != targetFloor) continue;
			// every floor cell must be connected to the anchor through floor cells
			boolean[] seen = new boolean[n]; ArrayDeque<Integer> q = new ArrayDeque<>(); q.add(anchorIdx); seen[anchorIdx] = true; int reached = 0;
			while (!q.isEmpty()) {
				int i = q.poll(); if (fl[i]) reached++;
				int x = i % w, z = i / w;
				for (int d = 0; d < 4; d++) { int nx = x + DX[d], nz = z + DZ[d]; if (nx < 0 || nx >= w || nz < 0 || nz >= h) continue; int j = nz * w + nx; if (seen[j] || !fl[j]) continue; seen[j] = true; q.add(j); }
			}
			if (reached != targetFloor) continue;
			// every station cell (existing chest or free cell not chosen as floor) must be cardinally adjacent to a floor cell
			boolean ok = true;
			for (int z = 0; z < h && ok; z++) for (int x = 0; x < w && ok; x++) {
				int i = z * w + x; if (fl[i] || fixed[i] && !fixedChest[i]) continue;
				boolean near = false;
				for (int d = 0; d < 4; d++) { int nx = x + DX[d], nz = z + DZ[d]; if (nx < 0 || nx >= w || nz < 0 || nz >= h) continue; if (fl[nz * w + nx]) { near = true; break; } }
				if (!near) ok = false;
			}
			if (ok) chosen = fl;
		}
		if (chosen == null) return null;

		Layout l = new Layout(); l.w = w; l.h = h; l.origin = origin; l.anchorFloor = anchorFloor.immutable(); l.anchorFeet = anchorFloor.above().immutable();
		List<Integer> stationCells = new ArrayList<>();
		for (int i = 0; i < n; i++) if (!chosen[i] && fixedChest[i]) l.chests.add(origin.offset(i % w, 0, i / w).immutable());
		for (int i = 0; i < n; i++) if (!chosen[i] && !fixed[i]) stationCells.add(i);
		stationCells.sort(Comparator.comparingInt((Integer i) -> Math.abs(i % w - ax) + Math.abs(i / w - az)).thenComparingInt(i -> i));
		Item floor = Items.COBBLESTONE; int floorNeed = newFloor;
		for (Item c : FLOOR) if (BlueprintAccounting.count(mc, c) >= Math.max(1, floorNeed)) { floor = c; break; }
		if (floor == Items.COBBLESTONE && BlueprintAccounting.count(mc, Items.COBBLESTONE) < Math.max(1, floorNeed)) {
			for (Item c : FLOOR) if (BlueprintAccounting.count(mc, c) > 0) { floor = c; if (BlueprintAccounting.count(mc, c) >= Math.max(1, floorNeed)) break; }
		}
		l.floor = floor; BlockState floorState = ((BlockItem) floor).getBlock().defaultBlockState();
		int tablesLeft = newTables, furnacesLeft = newFurnaces, chestsLeft = newChests;
		// put the crafting table and furnace on the station cells nearest the anchor
		if (furnacesLeft > 0 && !stationCells.isEmpty()) { int i = stationCells.remove(0); l.cells.put(origin.offset(i % w, 0, i / w).immutable(), Blocks.FURNACE.defaultBlockState()); furnacesLeft--; }
		if (tablesLeft > 0 && !stationCells.isEmpty()) { int i = stationCells.remove(0); l.cells.put(origin.offset(i % w, 0, i / w).immutable(), Blocks.CRAFTING_TABLE.defaultBlockState()); tablesLeft--; }
		for (int i : stationCells) {
			BlockPos p = origin.offset(i % w, 0, i / w).immutable();
			if (chestsLeft > 0) { l.cells.put(p, Blocks.CHEST.defaultBlockState()); l.chests.add(p); chestsLeft--; }
			else l.cells.put(p, floorState);
		}
		for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) {
			int i = z * w + x; if (l.cells.containsKey(origin.offset(x, 0, z))) continue;
			BlockPos p = origin.offset(x, 0, z).immutable();
			if (fixed[i]) l.cells.put(p, cur[i]);
			else l.cells.put(p, floorState);
		}
		l.items.merge(BlueprintAccounting.id(Items.CHEST), newChests, Integer::sum);
		l.items.merge(BlueprintAccounting.id(Items.CRAFTING_TABLE), newTables, Integer::sum);
		l.items.merge(BlueprintAccounting.id(Items.FURNACE), newFurnaces, Integer::sum);
		if (newFloor > 0) l.items.merge(BlueprintAccounting.id(floor), newFloor, Integer::sum);
		l.items.entrySet().removeIf(e -> e.getValue() <= 0);
		return l;
	}

	/** Writes this layout as a real .litematic in config/blueprintmod/generated and returns the Placement loaded from it. */
	public static Placement synthetic(Layout l) {
		BlockPos min = null;
		for (BlockPos p : l.cells.keySet()) { if (min == null) min = p; else min = new BlockPos(Math.min(min.getX(), p.getX()), Math.min(min.getY(), p.getY()), Math.min(min.getZ(), p.getZ())); }
		SortedMap<BlockPos, BlockState> rel = new TreeMap<>(); int sx = 1, sy = 1, sz = 1;
		for (var e : l.cells.entrySet()) {
			BlockPos q = e.getKey().subtract(min); rel.put(q.immutable(), e.getValue());
			sx = Math.max(sx, q.getX() + 1); sy = Math.max(sy, q.getY() + 1); sz = Math.max(sz, q.getZ() + 1);
		}
		try {
			Path dir = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("generated"); Files.createDirectories(dir);
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			for (var e : rel.entrySet()) { md.update((e.getKey().getX() + "," + e.getKey().getY() + "," + e.getKey().getZ() + "=" + e.getValue() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
			String hash = HexFormat.of().formatHex(md.digest()).substring(0, 10);
			String base = "workflow-platform-" + l.w + "x" + l.h + "-" + hash;
			Path file = dir.resolve(base + ".litematic");
			if (!Files.exists(file)) { Path made = Formats.write(dir, base, ".litematic", rel, new BlockPos(sx, sy, sz)); if (made != null) file = made; }
			Blueprint bp = Formats.read(file);
			return new Placement(bp, file, min.immutable());
		} catch (Exception e) { throw new IllegalStateException("could not create platform litematic: " + e.getMessage(), e); }
	}

	/** Items still missing from the bag for building the whole layout (excluding already existing world cells). */
	public static Map<String, Integer> missingItems(Minecraft mc, Layout l, Map<String, Integer> stored) {
		Map<String, Integer> bag = BlueprintAccounting.bag(mc), miss = new LinkedHashMap<>();
		for (var e : l.items.entrySet()) {
			int have = bag.getOrDefault(e.getKey(), 0) + stored.getOrDefault(e.getKey(), 0);
			int d = e.getValue() - have; if (d > 0) miss.put(e.getKey(), d);
		}
		return miss;
	}

	/** Marks every placed/existing platform chest as a supply chest so Printer's Supply can fetch from them. */
	public static int markChests(Minecraft mc, Layout l) {
		int n = 0;
		for (BlockPos p : l.chests) if (mc.level != null && Supply.chest(mc.level.getBlockState(p))) { BlueprintMod.printer.supplies.add(p); n++; }
		if (n > 0) BlueprintMod.saveWork(); return n;
	}

	/** Errand body: deposit plain inventory stacks into marked chests. Keeps tools, armor, food, buckets and skip ids on the player, and one stack of each of the things that crafting and smelting need. */
	public static String depositAll(Job j, List<BlockPos> chests, Set<String> skip, Map<String, Integer> stored) {
		Map<Item, Integer> stays = new LinkedHashMap<>(), before = new LinkedHashMap<>();
		for (ItemStack s : j.bag()) {
			if (s.isEmpty() || Care.keeps(s) || skip.contains(BlueprintAccounting.id(s.getItem()))) continue;
			stays.put(s.getItem(), basic(s) ? 64 : 0);
			before.put(s.getItem(), j.count(s.getItem()));
		}
		j.supply.store(stays, chests);
		StringBuilder out = new StringBuilder("deposit:");
		for (Item it : stays.keySet()) {
			int moved = before.get(it) - j.count(it);
			if (moved <= 0) continue;
			String id = BlueprintAccounting.id(it);
			stored.merge(id, moved, Integer::sum);
			out.append(' ').append(id.replace("minecraft:", "")).append('x').append(moved);
		}
		return out.toString().equals("deposit:") && j.supply.over(stays) ? blueprint.mod.core.run.ScriptPlugin.STUCK + ", the chests are full or out of reach" : out.toString();
	}
	/** So that a later craft does not need a trip to a chest first. */
	private static boolean basic(ItemStack s) {
		Item it = s.getItem();
		return s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(net.minecraft.tags.ItemTags.LOGS) || it == Items.STICK || it == Items.COBBLESTONE || it == Items.REDSTONE || it == Items.COAL || it == Items.CHARCOAL;
	}

	/** Errand body: bring wanted items from marked chests into the bag (withdraw for crafting/building). wanted: how many of each there should be in the bag. All in as few trips as possible. */
	public static String withdraw(Job j, Map<String, Integer> wanted, Map<String, Integer> stored) {
		StringBuilder out = new StringBuilder("withdraw:");
		Map<Item, Integer> want = new LinkedHashMap<>(), before = new LinkedHashMap<>();
		wanted.forEach((id, n) -> { Item it = BlueprintAccounting.item(id); if (it != null && it != Items.AIR) { want.put(it, n); before.put(it, j.count(it)); } });
		j.supply.bringAll(want);
		for (Item it : want.keySet()) {
			int got = j.count(it) - before.get(it);
			if (got <= 0) continue;
			String id = BlueprintAccounting.id(it);
			int left = Math.max(0, stored.getOrDefault(id, 0) - got);
			if (left == 0) stored.remove(id); else stored.put(id, left);
			out.append(' ').append(id.replace("minecraft:", "")).append('x').append(got);
		}
		return out.toString();
	}
}
