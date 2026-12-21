package blueprint.mod;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Counts what blueprints still need, a slice at a time: one can have hundreds of thousands of blocks, and the game must not stand still for them.
 * Call step() again and again until it says true, in a job or once a tick. It only reads.
 */
final class Tally {
	/** What the queue does, in its order: a blueprint that is built for this owner, or the box a to b that is dug out before what comes after it. */
	record Part(String owner, Placement plan, BlockPos a, BlockPos b) {}
	private final Level level;
	private final List<Part> parts;
	private final int[] versions;
	/** What the parts before this one put there. Only kept while another part follows. */
	private final Map<BlockPos, BlockState> then = new HashMap<>();
	private final LinkedHashMap<String, Map<String, Integer>> out = new LinkedHashMap<>();
	private Iterator<Map.Entry<BlockPos, BlockState>> cells;
	private Map<Item, Integer> one;
	private int at;
	private boolean broken;

	Tally(Level level, List<Part> parts) {
		this.level = level;
		this.parts = List.copyOf(parts);
		versions = this.parts.stream().mapToInt(p -> p.plan == null ? 0 : p.plan.version).toArray();
	}
	/** Works for about this many nanoseconds. True: finished. */
	boolean step(long nanos) {
		long until = System.nanoTime() + nanos;
		while (at < parts.size() && !broken) {
			Part p = parts.get(at);
			if (p.plan == null) { box(p.a, p.b); at++; continue; }
			if (p.plan.version != versions[at]) { broken = true; break; } // moved meanwhile: its blocks are others now
			if (cells == null) { cells = p.plan.visible.entrySet().iterator(); one = new LinkedHashMap<>(); }
			boolean more = at + 1 < parts.size();
			for (int n = 0; n < 256 && cells.hasNext(); n++) {
				var e = cells.next();
				BlockPos b = e.getKey();
				boolean seen = level.hasChunkAt(b);
				BlockState now = then.get(b);
				if (now == null) now = seen ? level.getBlockState(b) : Blocks.AIR.defaultBlockState(); // out of sight counts as missing
				count(one, now, e.getValue());
				if (more && seen && Placement.buildable(e.getValue()) != null) then.put(b, e.getValue());
			}
			if (!cells.hasNext()) {
				var need = out.computeIfAbsent(p.owner, k -> new LinkedHashMap<>());
				one.forEach((i, n) -> { if (n > 0) { String id = BlueprintAccounting.id(i); need.merge(id, n, Tasks.TOOLS.contains(id) ? Math::max : Integer::sum); } });
				cells = null;
				at++;
			}
			if (System.nanoTime() - until > 0) break;
		}
		return broken || at >= parts.size();
	}
	/** After step() said true: a blueprint was moved while it was counted, so there is no answer. */
	boolean broken() { return broken; }
	/** By owner, water as the number of fills. */
	LinkedHashMap<String, Map<String, Integer>> result() { return out; }

	private void box(BlockPos a, BlockPos b) {
		BlockPos lo = BlockPos.min(a, b), hi = BlockPos.max(a, b);
		then.keySet().removeIf(p -> p.getX() >= lo.getX() && p.getX() <= hi.getX() && p.getY() >= lo.getY() && p.getY() <= hi.getY() && p.getZ() >= lo.getZ() && p.getZ() <= hi.getZ());
	}
	/** One block of a blueprint, by the rules of Placement.materials; but a hoe or a shovel only while there is something left to do with it. */
	static void count(Map<Item, Integer> m, BlockState now, BlockState want) {
		if (Placement.done(now, want)) return;
		if (!Placement.secondHalf(want) && Placement.buildable(want) != null) {
			int lack = Placement.lacking(now, want);
			if (Placement.diff(now, want) != Placement.Diff.STATE || lack > 0) {
				Item i = Steps.till(now, want) ? Items.AIR : Steps.item(want);
				if (i != Items.AIR) m.merge(i, Math.max(1, lack), Integer::sum);
			}
		}
		if (Steps.wet(want) && !Steps.wet(now)) m.merge(Items.WATER_BUCKET, 1, Integer::sum);
		if (Steps.source(want) && !Steps.source(now)) m.merge(Steps.bucket(want), 1, Integer::sum);
		if (Steps.filled(want)) m.merge(Steps.fillBucket(want), 1, Integer::sum);
		if (want.is(Blocks.FARMLAND) && !now.is(Blocks.FARMLAND)) m.put(Items.IRON_HOE, 1);
		if (want.is(Blocks.DIRT_PATH) && !now.is(Blocks.DIRT_PATH)) m.put(Items.IRON_SHOVEL, 1);
	}
	/** One blueprint in a job of the Printer. */
	static Map<String, Integer> of(Printer.Job j, Placement p) {
		for (int i = 0; i < 3; i++) {
			var t = new Tally(j.level, List.of(new Part("", p, null, null)));
			while (!t.step(j.pr().slice)) j.half();
			if (!t.broken) return t.out.getOrDefault("", Map.of());
		}
		throw new IllegalArgumentException("the blueprint is being moved");
	}

	/** The last count, kept for the game's thread, where nobody can wait for one. */
	static final class Kept {
		private Tally at;
		private String atFor = "", of;
		private long when;
		private LinkedHashMap<String, Map<String, Integer>> last;
		/** For exactly this (a text that names what is counted), however old it is. Null: not counted yet. */
		LinkedHashMap<String, Map<String, Integer>> get(String what) { return what.equals(of) ? last : null; }
		/** Ticks since it was counted. */
		long age() { return of == null ? Long.MAX_VALUE : Mind.now() - when; }
		void put(String what, LinkedHashMap<String, Map<String, Integer>> result) { of = what; last = result; when = Mind.now(); }
		void forget() { at = null; of = null; last = null; }
		/** A slice of work, when it is not counted or older than this many ticks. make: may say null when it cannot be begun yet. */
		void work(String what, long old, Supplier<Tally> make, long nanos) {
			if (at != null && !atFor.equals(what)) at = null;
			if (at == null) {
				if (what.equals(of) && age() < old) return;
				at = make.get();
				atFor = what;
				if (at == null) return;
			}
			if (!at.step(nanos)) return;
			if (!at.broken) put(what, at.out);
			at = null;
		}
	}
}
