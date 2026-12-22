package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.run.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** What the character saw of this world, also in earlier sessions: written down while it does something else, and asked when something is needed that is not in view. Only what Sight has really seen goes in. */
final class Recall {
	private Recall() {}
	private static WorldMemory memory = new WorldMemory(null);
	private static Path at;
	/** The memory of the world the character is in now. */
	static WorldMemory memory() {
		Path here = Mind.here;
		if (Objects.equals(here, at)) return memory;
		save();
		at = here;
		dark = false;
		dawn = 0;
		memory = new WorldMemory(here == null ? null : here.resolve("world-memory.json"));
		sawAt = -1;
		return memory;
	}
	static void save() {
		try { memory.save(); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("world memory not saved: {}", e.getMessage()); }
	}
	static String world(Printer.Job j) { return j.level.dimension().identifier().toString(); }
	static Cell cell(BlockPos p) { return new Cell(p.getX(), p.getY(), p.getZ()); }
	/** A place as events and files have it: "x y z". */
	static String at(BlockPos p) { return cell(p).toString(); }
	static BlockPos pos(Cell c) { return new BlockPos(c.x(), c.y(), c.z()); }
	static String id(Item i) { return BuiltInRegistries.ITEM.getKey(i).toString(); }
	static String id(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString(); }

	/** Besides ores and logs. What lies everywhere (stone, dirt) is not worth remembering. */
	private static final Set<Block> OTHERS = Set.of(Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.CLAY, Blocks.OBSIDIAN, Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.WATER, Blocks.LAVA, Blocks.GLOWSTONE);
	private static boolean worth(Block b) { return OTHERS.contains(b) || b instanceof SugarCaneBlock || Ore.of(b.defaultBlockState()) != null || b.defaultBlockState().is(BlockTags.LOGS); }
	/** Under which name a block is remembered: the item it gives, so that a need finds it. Water and lava under their own. */
	static String kind(BlockState s) { return s.is(Blocks.WATER) || s.is(Blocks.LAVA) ? id(s) : id(Gather.drop(s)); }

	/** Ticks of daylight in one day, as isDarkOutside has it, and what is assumed while no dawn was seen yet. */
	private static final double DAY = 13000, UNKNOWN = 6000;
	private static boolean dark;
	private static long dawn;
	private static Object skyOf;
	private static long skyAt;
	/** The sky now. Dawn counts only when the dark before it was watched to its end, and not when a thunderstorm in the middle of the day is over. */
	private static void sky(Printer.Job j) {
		boolean night = j.level.isDarkOutside();
		long now = System.nanoTime();
		if (dark && !night && (dawn == 0 || (now - dawn) / 5e7 > 12000)) dawn = skyOf == j.level && now - skyAt < 5_000_000_000L ? now : 0;
		dark = night;
		skyOf = j.level;
		skyAt = now;
	}
	/** Seconds until it gets dark, from the last dawn that was seen. 0: it is dark. */
	static double daylight(Printer.Job j) {
		if (j.level.isDarkOutside()) return 0;
		double past = (System.nanoTime() - dawn) / 5e7;
		return (dawn == 0 || past > DAY + 1200 ? UNKNOWN : Math.max(0, DAY - past)) / 20; // light again long after that day: another one began while nobody looked
	}
	/** Which ground was looked at in this world and what it gave. */
	private static final Mind.Local<Terrain> terrain = new Mind.Local<>("terrain.json", Terrain::new, (t, f) -> t.save());
	static Terrain terrain() { return terrain.get(); }
	/** What lies open and is looked for by walking over the land: logs and soil that is remembered. */
	private static final Set<Block> SOIL = Set.of(Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.CLAY);
	private static boolean open(BlockState s) { return SOIL.contains(s.getBlock()) || s.is(BlockTags.LOGS); }
	static boolean open(Item i) { return new ItemStack(i).is(net.minecraft.tags.ItemTags.LOGS) || SOIL.stream().anyMatch(b -> Gather.drop(b.defaultBlockState()) == i); }
	/** The ground round about of which more than a corner was seen goes into the book, with its biome. Only under the open sky: a cave says nothing about the land over it. True: there was new ground. */
	private static boolean ground(Printer.Job j) {
		BlockPos me = j.feet();
		if (!j.level.canSeeSky(me)) return false;
		String w = world(j);
		long now = System.currentTimeMillis();
		boolean fresh = false;
		for (int x = (me.getX() >> 5) - 1; x <= (me.getX() >> 5) + 1; x++) for (int z = (me.getZ() >> 5) - 1; z <= (me.getZ() >> 5) + 1; z++) {
			int seen = 0; // of the four chunks of this square
			for (int c = 0; c < 4; c++) {
				int cells = 0;
				for (int dy = -16; dy <= 16; dy += 16) cells += j.sight.stamp(new BlockPos((x << 5) + (c & 1) * 16, me.getY() + dy, (z << 5) + (c >> 1) * 16));
				if (cells >= 40) seen++;
			}
			BlockPos mid = new BlockPos((x << 5) + 16, me.getY(), (z << 5) + 16);
			if (seen >= 3 && j.level.hasChunkAt(mid)) fresh |= terrain().looked(w, cell(mid), j.level.getBiome(mid).getRegisteredName(), now);
		}
		return fresh;
	}
	private static int sawAt = -1;
	private static Object sawLevel;
	/** Every few ticks of any job: what is new since the last time goes into the memory. Costs nothing while nothing new was seen. */
	static void survey(Printer.Job j) { survey(j, false); }
	static void survey(Printer.Job j, boolean atOnce) {
		sky(j);
		if (!atOnce && j.age % 100 != 0) return;
		animals(j);
		boolean fresh = ground(j);
		if (!atOnce) memory().pass(world(j), 5, c -> pos(c).distManhattan(j.feet()) <= 64); // the 100 ticks since the last time
		int stamp = j.sight.stamp(Recall::worth);
		if (!fresh && sawLevel == j.level && stamp == sawAt && Objects.equals(at, Mind.here)) return;
		WorldMemory m = memory();
		sawAt = stamp;
		sawLevel = j.level;
		String w = world(j);
		long now = System.currentTimeMillis();
		Map<String, List<Cell>> some = new HashMap<>();
		Map<String, Integer> count = new HashMap<>();
		Map<String, Integer> lies = new HashMap<>();
		Map<String, Cell> where = new HashMap<>();
		j.sight.sections(Recall::worth, 6, (b, l, n) -> {
			if (b instanceof CropBlock crop) { // only ripe ones are worth a way
				int all = l.size();
				l.removeIf(p -> j.sight.get(p) == null || !crop.isMaxAge(j.sight.get(p)));
				if (l.isEmpty()) return;
				n = Math.max(l.size(), n * l.size() / all);
			}
			BlockPos f = l.getFirst();
			String kind = kind(b.defaultBlockState()), k = kind + "|" + (f.getX() >> 4) + "|" + (f.getY() >> 4) + "|" + (f.getZ() >> 4); // two blocks can give the same (ore in stone and in deepslate)
			List<Cell> to = some.computeIfAbsent(k, q -> new ArrayList<>());
			for (BlockPos p : l) to.add(cell(p));
			count.merge(k, n, Integer::sum);
			if (!open(b.defaultBlockState())) return;
			String t = kind + "|" + (f.getX() >> 5) + "|" + (f.getZ() >> 5);
			lies.merge(t, n, Integer::sum);
			where.putIfAbsent(t, cell(f));
		});
		lies.forEach((k, n) -> terrain().found(w, where.get(k), k.substring(0, k.indexOf('|')), n));
		some.forEach((k, l) -> {
			String kind = k.substring(0, k.indexOf('|'));
			for (Cell c : m.places(w, kind, l.getFirst())) { // what was remembered here and is now seen to be something else was taken by somebody
				BlockState b = j.sight.get(pos(c));
				if (b != null && !kind(b).equals(kind)) m.gone(w, kind, c, false);
			}
			m.see(w, kind, l, count.get(k), now);
		});
	}
	/** Animals that are hunted for meat. */
	static final List<String> HERDS = List.of("animal:cow", "animal:pig", "animal:sheep", "animal:rabbit");
	private static void animals(Printer.Job j) {
		var p = j.mc.player;
		Map<String, List<Cell>> l = new HashMap<>();
		for (Animal a : j.level.getEntitiesOfClass(Animal.class, p.getBoundingBox().inflate(32, 12, 32), Survival::safeFoodAnimal)) {
			if (!p.hasLineOfSight(a)) continue;
			BlockPos at = a.blockPosition();
			l.computeIfAbsent("animal:" + BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath() + "|" + (at.getX() >> 4) + "|" + (at.getY() >> 4) + "|" + (at.getZ() >> 4), k -> new ArrayList<>()).add(cell(at));
		}
		// right where some stood and none is in view: gone from here, or only a few steps on
		for (String kind : HERDS) for (WorldMemory.Place q : memory().near(world(j), kind, cell(j.feet()), 12, 4)) {
			if (System.currentTimeMillis() - q.seen() < 60_000) continue;
			if (l.keySet().stream().anyMatch(k -> k.startsWith(kind + "|"))) memory().drop(world(j), kind, q.where());
			else memory().empty(world(j), kind, q.where());
		}
		l.forEach((k, c) -> memory().see(world(j), k.substring(0, k.indexOf('|')), c, c.size(), System.currentTimeMillis()));
	}
	/** One block was taken by the character. */
	static void took(Printer.Job j, BlockPos p, BlockState was) { if (worth(was.getBlock())) memory().gone(world(j), kind(was), cell(p), true); }
	/** A sapling or a seed was put where this stood. */
	static void planted(Printer.Job j, BlockPos p, BlockState was) { memory().planted(world(j), kind(was), cell(p), System.currentTimeMillis()); }
	/** Was it there where it was remembered? Called after arriving: what is in view now and is something else is struck out. True: some of it is still known there. */
	static boolean still(Printer.Job j, WorldMemory.Place place) {
		String w = world(j);
		BlockPos c = pos(place.where());
		boolean any = false;
		for (BlockPos q : j.sight.near(c, 12, b -> worth(b) && kind(b.defaultBlockState()).equals(place.kind()))) any |= j.level.hasChunkAt(q) && j.level.getBlockState(q).getBlock() == j.sight.get(q).getBlock();
		if (!any && j.sight.knows(c)) memory().empty(w, place.kind(), place.where());
		return any;
	}
}
