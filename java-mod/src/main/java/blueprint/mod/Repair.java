package blueprint.mod;

import blueprint.mod.core.plan.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Compares a damaged building with its blueprint and says what to do about each difference (Restore decides). Changes nothing.
 * The job is Printer.repair(): it takes out what this bill says and then builds what is missing, with every rule of a normal build.
 */
final class Repair {
	/** cells: by what is to be done, in no order. left: why something is left alone, with how often. needs: what has to be there to do it, counted like the materials of a blueprint. back: what comes out of the building itself. */
	record Bill(EnumMap<Restore.Fix, List<BlockPos>> cells, Map<String, Integer> left, Map<Item, Integer> needs, Map<Item, Integer> back) {
		int count(Restore.Fix f) { return cells.getOrDefault(f, List.of()).size(); }
		/** Anything to do at all? */
		boolean work() { return count(Restore.Fix.PLACE) + count(Restore.Fix.SET) + count(Restore.Fix.REPLACE) + count(Restore.Fix.CLEAR) > 0; }
		String line() { Map<Restore.Fix, Integer> n = new EnumMap<>(Restore.Fix.class); cells.forEach((f, l) -> n.put(f, l.size())); return Restore.line(n); }
		/** What has to come from elsewhere: the needs without what the building gives back and what is in this stock. */
		Map<Item, Integer> toGet(Map<Item, Integer> stock) {
			Map<Item, Integer> m = new LinkedHashMap<>();
			needs.forEach((i, n) -> { int k = n - back.getOrDefault(i, 0) - stock.getOrDefault(i, 0); if (k > 0) m.put(i, k); });
			return m;
		}
	}
	private Repair() {}

	/** The tool question is asked by the job, which knows the bag. */
	interface Tools { boolean breaks(BlockState s); }

	/** extras: the player asked for what stands in the blueprint's own air to be removed too. tools: null when it does not matter yet. breathe: called often, for long ones. */
	static Bill bill(Level l, Placement p, boolean extras, Tools tools, Runnable breathe) {
		EnumMap<Restore.Fix, List<BlockPos>> cells = new EnumMap<>(Restore.Fix.class);
		Map<String, Integer> left = new TreeMap<>();
		Map<Item, Integer> needs = new LinkedHashMap<>(), back = new LinkedHashMap<>();
		Set<Block> kinds = new HashSet<>();
		int n = 0;
		for (BlockState s : p.world.values()) { if ((++n & 4095) == 0) breathe.run(); kinds.add(s.getBlock()); }
		for (var e : p.visible.entrySet()) {
			if ((++n & 255) == 0) breathe.run();
			BlockPos b = e.getKey();
			BlockState w = Placement.buildable(e.getValue());
			if (w == null || Placement.secondHalf(w)) continue; // comes by itself
			if (!l.hasChunkAt(b)) { add(cells, Restore.Fix.UNSEEN, b); continue; }
			BlockState s = l.getBlockState(b);
			if (s.equals(e.getValue()) || w.getBlock() instanceof LiquidBlock && !Steps.source(w)) continue; // flowing water is made by its source
			Restore.Do d = Restore.decide(found(l, p, b, s, w, kinds, tools), extras);
			if (d.fix() == Restore.Fix.NOTHING) continue;
			add(cells, d.fix(), b);
			if (d.fix() == Restore.Fix.LEAVE) { left.merge(d.why(), 1, Integer::sum); continue; }
			boolean out = d.fix() == Restore.Fix.REPLACE;
			if (out) gives(back, s, kinds);
			needs(needs, out ? Blocks.AIR.defaultBlockState() : s, w);
		}
		for (BlockPos b : p.air) {
			if ((++n & 255) == 0) breathe.run();
			if (p.visible.containsKey(b) || !l.hasChunkAt(b)) continue;
			BlockState s = l.getBlockState(b);
			if (s.isAir() || s.canBeReplaced() || !s.getFluidState().isEmpty()) continue; // grass and water that ran in are no damage
			Restore.Do d = Restore.decide(found(l, p, b, s, null, kinds, tools), extras);
			add(cells, d.fix(), b);
			if (d.fix() == Restore.Fix.LEAVE) left.merge(d.why(), 1, Integer::sum);
			if (d.fix() == Restore.Fix.CLEAR) gives(back, s, kinds);
		}
		return new Bill(cells, left, needs, back);
	}
	static Bill bill(Level l, Placement p, boolean extras) { return bill(l, p, extras, null, () -> { }); }

	private static void add(EnumMap<Restore.Fix, List<BlockPos>> cells, Restore.Fix f, BlockPos b) { cells.computeIfAbsent(f, k -> new ArrayList<>()).add(b); }
	/** The facts about one cell. want null: the blueprint has air here. */
	private static Restore.Found found(Level l, Placement p, BlockPos b, BlockState s, BlockState want, Set<Block> kinds, Tools tools) {
		boolean settable = want != null && (Steps.till(s, want) || Steps.canGrow(s, want) || Steps.fills(s, want) || Steps.same(s, want) && Steps.tune(s, want) != null);
		boolean byHand = want == null || !Steps.unsupported(want) || Steps.source(want);
		Restore.State state;
		if (want == null) state = Restore.State.EXTRA;
		else if (Placement.done(s, want) || Steps.same(s, want) && !settable) state = Restore.State.RIGHT; // what still differs is set by its neighbours or by time
		else if (settable) state = Restore.State.TURNED;
		else switch (Placement.diff(s, want)) { case MISSING -> state = Restore.State.MISSING; case STATE -> state = Restore.State.TURNED; default -> state = Restore.State.WRONG; }
		boolean asks = state == Restore.State.WRONG || state == Restore.State.EXTRA || state == Restore.State.TURNED && !settable;
		String risk = asks ? risk(l, p, b, s, tools) : "";
		return new Restore.Found(state, settable, byHand, Excavate.natural(s) && !Gather.madeBlock(s), kinds.contains(s.getBlock()), asks && l.getBlockEntity(b) != null, !asks || s.getDestroySpeed(l, b) >= 0, risk);
	}
	/** Why this block had better not be broken: what it holds back, or no tool for it. */
	private static String risk(Level l, Placement p, BlockPos b, BlockState s, Tools tools) {
		if (!s.getFluidState().isEmpty()) return "water or lava in it";
		for (Direction d : Direction.values()) {
			BlockPos q = b.relative(d);
			if (!l.hasChunkAt(q)) return "next to unloaded ground";
			BlockState n = l.getBlockState(q);
			if (n.getFluidState().is(FluidTags.LAVA)) return "lava beside it";
			if (d != Direction.DOWN && !n.getFluidState().isEmpty() && n.getBlock() instanceof LiquidBlock) return "water beside it";
			if (d == Direction.UP && n.getBlock() instanceof FallingBlock) return "sand or gravel above it would fall in";
		}
		if (tools != null && !tools.breaks(s)) return "no tool for it in the bag: " + Printer.name(s);
		return "";
	}
	private static void gives(Map<Item, Integer> back, BlockState s, Set<Block> kinds) {
		if (kinds.contains(s.getBlock()) && !Excavate.natural(s) && Salvage.itself(BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString())) { if (Steps.item(s) != Items.AIR) back.merge(Steps.item(s), Placement.count(s), Integer::sum); return; }
		Salvage.Drop d = Salvage.of(BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString());
		if (d.item() != null && d.each() >= 1) back.merge(BlueprintAccounting.item(d.item()), (int) d.each(), Integer::sum);
	}
	/** Like Placement.materials, for one cell: now is what will stand there when its turn comes. */
	private static void needs(Map<Item, Integer> m, BlockState now, BlockState want) {
		if (Steps.source(want)) { m.merge(Steps.bucket(want), 1, Integer::sum); return; }
		int lack = Steps.till(now, want) || Steps.same(now, want) && !Steps.canGrow(now, want) ? 0 : Math.max(1, Placement.lacking(now, want));
		Item i = Steps.item(want);
		if (lack > 0 && i != Items.AIR && !Steps.fills(now, want)) m.merge(i, lack, Integer::sum);
		if (Steps.wet(want) && !Steps.wet(now)) m.merge(Items.WATER_BUCKET, 1, Integer::sum);
		if (Steps.filled(want)) m.merge(Steps.fillBucket(want), 1, Integer::sum);
		if (want.is(Blocks.FARMLAND) && !now.is(Blocks.FARMLAND)) m.put(Items.IRON_HOE, 1); // any hoe or shovel will do
		if (want.is(Blocks.DIRT_PATH) && !now.is(Blocks.DIRT_PATH)) m.put(Items.IRON_SHOVEL, 1);
	}
}
