package blueprint.mod.core.plan;

import java.util.*;

/** Every way to make a thing, as the planner sees it. The game side fills it from the game's own recipes; items are ids like "minecraft:oak_log". */
public interface Cookbook {
	/** BAG: the small grid of the backpack. */
	enum At { BAG, TABLE, FURNACE }

	/** cells: what may lie in each cell, row by row (9 at the table, 4 in the bag, 1 in the furnace). An empty list is an empty cell, several ids are a tag such as "any planks". */
	record Recipe(String out, int yield, At at, List<List<String>> cells) {
		public Recipe {
			if (yield < 1) throw new IllegalArgumentException("a recipe makes at least one");
			List<List<String>> copy = new ArrayList<>();
			for (List<String> c : cells) copy.add(List.copyOf(c));
			cells = List.copyOf(copy);
		}
		/** The different ingredients, each with the number of cells it fills in one set. */
		public Map<List<String>, Integer> parts() {
			Map<List<String>, Integer> m = new LinkedHashMap<>();
			for (List<String> c : cells) if (!c.isEmpty()) m.merge(c, 1, Integer::sum);
			return m;
		}
		/** Would exactly these ingredients do, in this order? null and empty cells are passed over on both sides, so a small grid compares with a large one. */
		public boolean takes(List<String> grid) {
			List<List<String>> want = cells.stream().filter(c -> !c.isEmpty()).toList();
			List<String> got = grid.stream().filter(Objects::nonNull).toList();
			if (want.size() != got.size()) return false;
			for (int i = 0; i < got.size(); i++) if (!want.get(i).contains(got.get(i))) return false;
			return true;
		}
	}

	/** The ways to make it, the most usual first. Empty: it can only be found, bought or fetched. */
	List<Recipe> ways(String item);
	/** Is one of the ingredients itself only another shape of the item, whichever kind is taken: ingots from their block, a black bed from a white one? */
	default boolean round(Recipe r) {
		for (List<String> any : r.parts().keySet())
			if (any.stream().allMatch(o -> ways(o).stream().anyMatch(b -> b.cells().stream().anyMatch(c -> c.contains(r.out()))))) return true;
		return false;
	}
	/** The way in the grid to name when only one can be named: the first that does not start from the thing in another shape. Null: there is none. */
	default Recipe craft(String item) {
		Recipe first = null;
		for (Recipe r : ways(item)) {
			if (r.at() == At.FURNACE) continue;
			if (!round(r)) return r;
			if (first == null) first = r;
		}
		return first;
	}
	/** Found, not made: there is no recipe, or only the one that takes a block of it apart again. */
	default boolean basic(String item) { return ways(item).stream().allMatch(r -> r.yield() > 1 && r.cells().stream().filter(c -> !c.isEmpty()).count() == 1 && round(r)); }
	default int stack(String item) { return 64; }
	/** Seconds one set takes, without getting the ingredients. */
	default double seconds(Recipe r) {
		return switch (r.at()) {
			case BAG -> .3;
			case TABLE -> .4;
			case FURNACE -> 10;
		};
	}

	/** What stays in the grid or comes back to the bag when these are used up in a craft. */
	Map<String, String> BACK = Map.of("minecraft:water_bucket", "minecraft:bucket", "minecraft:lava_bucket", "minecraft:bucket", "minecraft:milk_bucket", "minecraft:bucket",
		"minecraft:honey_bottle", "minecraft:glass_bottle", "minecraft:dragon_breath", "minecraft:glass_bottle");
}
