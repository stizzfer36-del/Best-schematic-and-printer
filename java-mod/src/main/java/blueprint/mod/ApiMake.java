package blueprint.mod;

import blueprint.mod.api.MakeApi;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.plan.Kitchen;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;

/** Recipes from the player's own book where there is a job to ask it, else from the mod's list; crafting and smelting with Survival. */
final class ApiMake implements MakeApi {
	private final ApiContext c;
	ApiMake(ApiContext c) { this.c = c; }

	private GameBook book() { return c.j != null ? GameBook.of(c.j) : GameBook.known(); }
	private Item[] grid(Item it) {
		var r = book().craft(ApiKit.id(it));
		return r == null ? null : GameBook.nine(r, id -> free(BlueprintAccounting.item(id))).stream().map(id -> id == null ? null : BlueprintAccounting.item(id)).toArray(Item[]::new);
	}
	/** 0: not known. */
	private int made(Item it) { var r = book().craft(ApiKit.id(it)); return r == null ? 0 : r.yield(); }
	private static Map<Item, Integer> parts(Item[] grid) {
		Map<Item, Integer> m = new LinkedHashMap<>();
		for (Item i : grid) if (i != null) m.merge(i, 1, Integer::sum);
		return m;
	}
	private int free(Item it) { return Mind.reserve.free(c.owner(), ApiKit.id(it), BlueprintAccounting.count(c.mc, it)); }

	@Override public RecipeView recipe(String id) {
		c.player();
		Item it = ApiKit.item(id);
		Item[] g = grid(it);
		if (g == null) return null;
		List<String> cells = new ArrayList<>();
		for (int i = 0; i < 9; i++) cells.add(i < g.length && g[i] != null ? ApiKit.id(g[i]) : "");
		Map<String, Integer> in = new LinkedHashMap<>();
		parts(g).forEach((k, n) -> in.put(ApiKit.id(k), n));
		return new RecipeView(ApiKit.id(it), made(it), cells, in);
	}
	@Override public Map<String, Integer> expand(Map<String, Integer> wanted) {
		var p = c.player();
		if (wanted == null) throw new IllegalArgumentException("nothing to expand");
		ApiKit.in(wanted.size(), 0, 256, "the number of items");
		Map<String, Integer> bill = new LinkedHashMap<>(), have = new LinkedHashMap<>();
		wanted.forEach((id, n) -> bill.merge(ApiKit.id(ApiKit.item(id)), ApiKit.in(n == null ? 0 : n, 0, 100_000, "an amount"), Integer::sum));
		bill.values().removeIf(n -> n == 0);
		for (ItemStack s : p.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) have.merge(ApiKit.id(s.getItem()), s.getCount(), Integer::sum);
		GameBook book = book();
		return Collections.unmodifiableMap(new LinkedHashMap<>(Kitchen.plan(bill, have, have, book, id -> book.basic(id) ? 5 : Double.POSITIVE_INFINITY, c::breathe).raw()));
	}
	@Override public int craftable(String id) {
		c.player();
		Item it = ApiKit.item(id);
		Item[] g = grid(it);
		if (g == null) return 0;
		int sets = Integer.MAX_VALUE;
		for (var e : parts(g).entrySet()) sets = Math.min(sets, free(e.getKey()) / e.getValue());
		return sets == Integer.MAX_VALUE ? 0 : sets * Math.max(1, made(it));
	}
	@Override public String smeltedFrom(String id) { c.check(); Item raw = Tasks.raw.get(ApiKit.item(id)); return raw == null ? null : ApiKit.id(raw); }
	@Override public int coalFor(int items) { return (ApiKit.in(items, 0, 1_000_000, "items") + 7) / 8; }
	@Override public int smeltTicks(int items) { return ApiKit.in(items, 0, 1_000_000, "items") * 200; }

	// ---- at the table ----
	@Override public Result craft(String id, int additional) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(id);
		ApiKit.in(additional, 1, 2304, "additional");
		Item[] g = grid(it);
		if (g == null) return ApiKit.no("no recipe is known for " + ApiKit.id(it));
		int each = Math.max(1, made(it)), sets = (additional + each - 1) / each;
		for (var e : parts(g).entrySet()) {
			int need = e.getValue() * sets, have = j.count(e.getKey()), may = free(e.getKey());
			if (need > may) return ApiKit.no("needs " + need + " " + ApiKit.id(e.getKey()) + ", there " + (have == may ? "are " : "are " + have + ", not held for others ") + may);
		}
		if (j.home == null) j.home = j.feet();
		int before = j.count(it);
		for (int n = 0; n < 40 && j.count(it) - before < additional; n++) {
			int had = j.count(it), left = additional - (had - before);
			if (!j.survival.recipe(it, Math.min(64, (left + each - 1) / each), g) || j.count(it) <= had) break;
			int done = Math.max(1, (j.count(it) - had) / each);
			parts(g).forEach((k, q) -> Mind.reserve.used(c.owner(), ApiKit.id(k), q * done));
		}
		int made = j.count(it) - before;
		return new Result(made >= additional, made, made >= additional ? "" : "the table gave only " + made);
	}
	@Override public Position station(String id) {
		Printer.Job j = c.act();
		Block b = ApiKit.block(id);
		if (b != Blocks.CRAFTING_TABLE && b != Blocks.FURNACE) throw new IllegalArgumentException("crafting_table or furnace, not " + id);
		j.home = j.feet();
		BlockPos p = j.survival.station(b);
		j.releaseAll();
		if (p != null && Gather.ours.contains(p)) ApiBlocks.own(j.level).add(p); // put down by the mod, not somebody else's
		return ApiKit.pos(p);
	}

	// ---- at the furnace ----
	/** Null when it may start. */
	private String no(Item raw, Item out, int total) {
		if (raw == null) return ApiKit.id(out) + " is not something the mod smelts";
		int need = total - c.j.count(out), others = Mind.reserve.byOthers(c.owner(), ApiKit.id(raw));
		return need > 0 && others > 0 && c.j.count(raw) - others < need ? "the " + ApiKit.id(raw) + " in the bag is held for another job" : null;
	}
	@Override public Result smelt(String id, int total) {
		Printer.Job j = c.act();
		Item out = ApiKit.item(id), raw = Tasks.raw.get(out);
		ApiKit.in(total, 1, 4096, "total");
		String no = no(raw, out, total);
		if (no != null) return ApiKit.no(no);
		int before = j.count(out);
		boolean ok = c.knowing(true, () -> j.survival.as(c.owner(), () -> j.survival.smelt(raw, out, total)));
		return new Result(ok, Math.max(0, j.count(out) - before), ok ? "" : j.pr().doing);
	}
	@Override public Result startSmelting(String id, int total) {
		Printer.Job j = c.act();
		Item out = ApiKit.item(id), raw = Tasks.raw.get(out);
		ApiKit.in(total, 1, 2304, "total");
		String no = no(raw, out, total);
		if (no != null) return ApiKit.no(no);
		int need = total - j.count(out);
		if (need <= 0) return ApiKit.ok(0, "the bag holds enough");
		if (need > 64) return ApiKit.no("one load is 64 at most, " + need + " are missing");
		boolean ok = c.knowing(true, () -> j.survival.as(c.owner(), () -> j.survival.startSmelt(raw, out, total)));
		return ok ? ApiKit.ok(need, "back in " + need * 10 + " s") : j.count(out) >= total ? ApiKit.ok(0, "the bag holds enough now") : ApiKit.no(j.pr().doing);
	}
	@Override public boolean collectSmelted() { return c.knowing(true, () -> c.j.survival.take()); }
}
