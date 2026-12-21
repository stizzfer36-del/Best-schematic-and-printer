package blueprint.mod;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.StoreApi;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;

/** The marked supply chests. What was in them is remembered for the session, so that it can be asked between errands. */
final class ApiStore implements StoreApi {
	private record Seen(long at, Map<String, Integer> holds) {}
	private static final Map<BlockPos, Seen> seen = new HashMap<>();
	private static Object seenIn;
	private final ApiContext c;
	ApiStore(ApiContext c) { this.c = c; }

	private Map<BlockPos, Seen> seen() { c.player(); if (seenIn != c.mc.level) { seenIn = c.mc.level; seen.clear(); } return seen; }
	private Set<BlockPos> marks() { return BlueprintMod.printer.supplies; }
	private ChestView view(BlockPos p) { Seen s = seen().get(p); return new ChestView(ApiKit.pos(p), s == null ? 0 : s.at, s == null ? Map.of() : s.holds); }

	@Override public List<ChestView> chests() { return List.copyOf(marks()).stream().map(this::view).toList(); }
	@Override public Map<String, Integer> totalStock() {
		c.player();
		Map<String, Integer> m = new TreeMap<>(BlueprintAccounting.bag(c.mc));
		for (ChestView v : chests()) v.holds().forEach((k, n) -> m.merge(k, n, Integer::sum));
		return Collections.unmodifiableMap(m);
	}
	@Override public int total(String id) { return totalStock().getOrDefault(ApiKit.id(ApiKit.item(id)), 0); }
	@Override public List<Position> where(String id) {
		String k = ApiKit.id(ApiKit.item(id));
		BlockPos f = c.feet();
		List<BlockPos> l = new ArrayList<>();
		for (BlockPos p : marks()) if (seen().containsKey(p) && seen().get(p).holds.getOrDefault(k, 0) > 0) l.add(p);
		l.sort(Comparator.comparingDouble(p -> p.distSqr(f)));
		return ApiKit.pos(l);
	}

	// ---- going there ----
	/** Null when no marked chest is there. */
	private BlockPos marked(Position chest) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(chest);
		if (j.home == null) j.home = j.feet();
		return marks().contains(p) ? p : j.level.hasChunkAt(p) ? Supply.marked(j.mc, marks(), p) : null;
	}
	private Map<Item, Integer> look(BlockPos p) {
		var in = c.act().supply.inspectStock(p);
		if (in == null) return null;
		Map<String, Integer> m = new TreeMap<>();
		in.forEach((i, n) -> m.merge(ApiKit.id(i), n, Integer::sum));
		seen().put(p.immutable(), new Seen(System.currentTimeMillis(), Map.copyOf(m)));
		return in;
	}
	@Override public ChestView read(Position chest) { BlockPos p = marked(chest); return p == null || look(p) == null ? null : view(p); }
	@Override public Result readAll() {
		Printer.Job j = c.act();
		if (j.home == null) j.home = j.feet();
		Set<BlockPos> done = new HashSet<>();
		int n = 0, bad = 0;
		for (BlockPos p : List.copyOf(marks())) {
			if (!done.add(p)) continue;
			if (look(p) == null) { bad++; continue; }
			n++;
			BlockPos other = Supply.half(p, j.level.getBlockState(p));
			if (!other.equals(p)) { done.add(other); if (marks().contains(other)) seen().put(other.immutable(), new Seen(System.currentTimeMillis(), Map.of())); } // the same chest: counted once
		}
		return new Result(bad == 0, n, bad == 0 ? "" : bad + " could not be read");
	}
	@Override public Result deposit(Position chest, String id) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(id);
		BlockPos p = marked(chest);
		if (p == null) return ApiKit.no("no marked supply chest there");
		int before = j.count(it);
		if (before == 0) return ApiKit.ok(0, "none in the bag");
		boolean ok = j.supply.deposit(p, it);
		int moved = Math.max(0, before - j.count(it));
		Seen s = seen().get(p);
		if (s != null && moved > 0) { Map<String, Integer> m = new TreeMap<>(s.holds); m.merge(ApiKit.id(it), moved, Integer::sum); seen().put(p, new Seen(s.at, Map.copyOf(m))); }
		return new Result(ok, moved, ok ? "" : j.count(it) + " are left in the bag: the chest is full, out of reach, or they are not ordinary ones");
	}
	@Override public Result withdraw(String id, int total) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(id);
		ApiKit.in(total, 1, 2304, "total");
		if (j.home == null) j.home = j.feet();
		int before = j.count(it);
		if (before >= total) return ApiKit.ok(0, "the bag holds enough");
		if (marks().isEmpty()) return ApiKit.no("the player has marked no supply chest");
		boolean ok = j.supply.bring(it, total);
		int got = Math.max(0, j.count(it) - before), left = got;
		for (BlockPos p : List.copyOf(marks())) { // which chest it came from is not told: taken off the first ones that had it, until they are read again
			Seen s = seen().get(p);
			int had = s == null ? 0 : s.holds.getOrDefault(ApiKit.id(it), 0), off = Math.min(had, left);
			if (off <= 0) continue;
			Map<String, Integer> m = new TreeMap<>(s.holds);
			if (had == off) m.remove(ApiKit.id(it)); else m.put(ApiKit.id(it), had - off);
			seen().put(p, new Seen(s.at, Map.copyOf(m)));
			left -= off;
		}
		return new Result(ok, got, ok ? "" : "the chests gave " + got + " of " + (total - before));
	}
	@Override public Result withdraw(Map<String, Integer> totals) {
		if (totals == null) throw new IllegalArgumentException("nothing to withdraw");
		ApiKit.in(totals.size(), 0, 36, "the number of items");
		int n = 0;
		StringJoiner why = new StringJoiner(", ");
		for (var e : totals.entrySet()) {
			if (e.getValue() == null || e.getValue() == 0) continue;
			Result r = withdraw(e.getKey(), e.getValue());
			n += r.count();
			if (!r.ok()) why.add(e.getKey() + ": " + r.why());
		}
		return new Result(why.length() == 0, n, why.toString());
	}
	@Override public Result mark(Position chest) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(chest);
		if (!j.level.hasChunkAt(p) || !Supply.chest(j.level.getBlockState(p))) return ApiKit.no("no chest or barrel there");
		if (!ApiBlocks.own(j.level).contains(p)) return ApiKit.no("only the player may mark a chest that a plugin did not put down itself");
		if (Supply.marked(j.mc, marks(), p) == null) { marks().add(p.immutable()); BlueprintMod.saveWork(); }
		return ApiKit.ok(1, "");
	}
}
