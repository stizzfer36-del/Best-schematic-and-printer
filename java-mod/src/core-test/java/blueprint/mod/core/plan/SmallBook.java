package blueprint.mod.core.plan;

import java.util.*;

/** A small recipe book for the tests, with the numbers of the real game. */
final class SmallBook implements Cookbook {
	static final List<String> PLANKS = List.of("oak_planks", "birch_planks", "spruce_planks");
	private final Map<String, List<Recipe>> all = new HashMap<>();
	private static final Map<String, List<String>> TAGS = Map.of("#planks", PLANKS, "#coal", List.of("coal", "charcoal"), "#slab", List.of("oak_slab", "birch_slab"), "#oak", List.of("oak_log", "oak_wood"));

	SmallBook() {
		for (String w : List.of("birch", "spruce")) add(w + "_planks", 4, At.BAG, w + "_log");
		add("oak_planks", 4, At.BAG, "#oak");
		add("oak_wood", 3, At.BAG, "oak_log oak_log oak_log oak_log");
		add("stick", 4, At.BAG, "#planks . #planks .");
		add("crafting_table", 1, At.BAG, "#planks #planks #planks #planks");
		add("chest", 1, At.TABLE, "#planks #planks #planks #planks . #planks #planks #planks #planks");
		add("torch", 4, At.BAG, "#coal . stick .");
		add("oak_slab", 6, At.TABLE, "oak_planks oak_planks oak_planks . . . . . .");
		add("birch_slab", 6, At.TABLE, "birch_planks birch_planks birch_planks . . . . . .");
		add("barrel", 1, At.TABLE, "#planks #slab #planks #planks . #planks #planks #slab #planks");
		add("iron_block", 1, At.TABLE, "iron_ingot iron_ingot iron_ingot iron_ingot iron_ingot iron_ingot iron_ingot iron_ingot iron_ingot");
		add("iron_ingot", 9, At.BAG, "iron_block");
		add("iron_ingot", 1, At.TABLE, "iron_nugget iron_nugget iron_nugget iron_nugget iron_nugget iron_nugget iron_nugget iron_nugget iron_nugget");
		add("iron_nugget", 9, At.BAG, "iron_ingot");
		add("iron_ingot", 1, At.FURNACE, "raw_iron");
		add("hopper", 1, At.TABLE, "iron_ingot . iron_ingot iron_ingot chest iron_ingot . iron_ingot .");
		add("bucket", 1, At.TABLE, "iron_ingot . iron_ingot . iron_ingot . . . .");
		add("piston", 1, At.TABLE, "#planks #planks #planks cobblestone iron_ingot cobblestone cobblestone redstone cobblestone");
		add("stone", 1, At.FURNACE, "cobblestone");
		add("smooth_stone", 1, At.FURNACE, "stone");
		add("charcoal", 1, At.FURNACE, "#oak");
		add("cake", 1, At.TABLE, "milk_bucket milk_bucket milk_bucket sugar egg sugar wheat wheat wheat");
		add("template", 2, At.TABLE, "diamond template diamond diamond netherrack diamond diamond diamond diamond");
		add("wooden_pickaxe", 1, At.TABLE, "#planks #planks #planks . stick . . stick .");
	}
	void add(String out, int yield, At at, String cells) {
		List<List<String>> l = new ArrayList<>();
		for (String c : cells.split(" ")) l.add(c.equals(".") ? List.of() : TAGS.containsKey(c) ? ids(TAGS.get(c)) : List.of(id(c)));
		all.computeIfAbsent(id(out), k -> new ArrayList<>()).add(new Recipe(id(out), yield, at, l));
	}
	static String id(String s) { return "minecraft:" + s; }
	static List<String> ids(List<String> l) { return l.stream().map(SmallBook::id).toList(); }
	/** "oak_log 3 stick 2" */
	static Map<String, Integer> of(String s) {
		Map<String, Integer> m = new LinkedHashMap<>();
		if (s.isBlank()) return m;
		String[] p = s.trim().split(" ");
		for (int i = 0; i < p.length; i += 2) m.put(id(p[i]), Integer.parseInt(p[i + 1]));
		return m;
	}
	@Override public List<Recipe> ways(String item) { return all.getOrDefault(item, List.of()); }
	@Override public int stack(String item) { return item.endsWith("milk_bucket") ? 1 : item.endsWith("bucket") || item.endsWith("egg") ? 16 : 64; }
	Set<String> makes() { return new TreeSet<>(all.keySet()); }

	/** Logs, cobblestone and raw iron can be got; oak is the nearest. */
	static double effort(String i) {
		return switch (i.substring(10)) {
			case "oak_log" -> 4;
			case "birch_log" -> 6;
			case "spruce_log" -> 9;
			case "cobblestone" -> 2;
			case "raw_iron", "coal", "redstone" -> 30;
			case "milk_bucket", "egg", "sugar", "wheat", "diamond", "netherrack" -> 60;
			default -> Double.POSITIVE_INFINITY;
		};
	}

	/** Does the plan step by step with a real bag: nothing may be used before it is there. Returns the bag afterwards. */
	static Map<String, Integer> cook(Kitchen.Plan p, Map<String, Integer> have) {
		Map<String, Integer> bag = new HashMap<>(have);
		p.raw().forEach((i, n) -> bag.merge(i, n, Integer::sum));
		for (Kitchen.Step s : p.steps()) {
			s.uses().forEach((i, n) -> { if (bag.merge(i, -n, Integer::sum) < 0) throw new AssertionError("used before it was there: " + i + " in " + s + " of " + p.steps()); });
			bag.merge(s.out(), s.makes(), Integer::sum);
		}
		return bag;
	}
	/** The same along the list of acts, the furnace included. */
	static Map<String, Integer> act(Kitchen.Plan p, Map<String, Integer> have) {
		Map<String, Integer> bag = new HashMap<>(have);
		Kitchen.Step in = null;
		for (Kitchen.Act a : Kitchen.acts(p)) switch (a.what()) {
			case GET -> bag.merge(a.item(), a.n(), Integer::sum);
			case TAKE -> {
				if (in == null || a.step() != in) throw new AssertionError("nothing in the furnace");
				bag.merge(in.out(), in.makes(), Integer::sum);
				in = null;
			}
			default -> {
				a.step().uses().forEach((i, n) -> { if (bag.merge(i, -n, Integer::sum) < 0) throw new AssertionError("used before it was there: " + i + " in " + Kitchen.acts(p)); });
				if (a.what() == Kitchen.Do.CRAFT) bag.merge(a.item(), a.n(), Integer::sum);
				else if (in != null) throw new AssertionError("furnace is busy"); else in = a.step();
			}
		}
		if (in != null) throw new AssertionError("left in the furnace");
		return bag;
	}
}
