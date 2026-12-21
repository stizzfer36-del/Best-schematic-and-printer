package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * What the furnaces and the crafter make, from {@link GameData}. The table has the number of each ingredient but not how they lie, so where
 * two results take the same things ({@link #SHAPES}: planks give doors, stairs or trapdoors) the filled slots decide, and where that is not
 * enough the answer is "not known" instead of a guess.
 */
public final class MachineRecipes {
	public record Output(String id, int count) {}
	/** keys: item ids or #tags, with the number of slots each fills. */
	public record Crafting(String out, int count, List<String> keys, List<Integer> counts, int slots) {}
	/** What a grid makes. recipe null: nothing, or not known; why then says which. shape: the way the items lie was checked too. */
	public record Found(Crafting recipe, boolean shape, String why) {}

	private static MachineRecipes instance;
	private final Map<String, Set<String>> tags = new HashMap<>();
	private final Map<String, Map<String, Output>> cooking = new HashMap<>();
	private final Map<Integer, List<Crafting>> crafting = new HashMap<>();

	public static synchronized MachineRecipes get() { if (instance == null) instance = new MachineRecipes(); return instance; }

	/** Furnace recipes the research file leaves out: known game recipes. The same list serves smoker and blast furnace below. */
	private static final String FOOD = "cod=cooked_cod\nsalmon=cooked_salmon\nrabbit=cooked_rabbit";
	private static final String ORES = "nether_gold_ore=gold_ingot\nnether_quartz_ore=quartz\nancient_debris=netherite_scrap\nlapis_ore=lapis_lazuli\nredstone_ore=redstone\ndiamond_ore=diamond\n"
			+ "deepslate_diamond_ore=diamond\nemerald_ore=emerald\ndeepslate_emerald_ore=emerald\ndeepslate_coal_ore=coal\ndeepslate_copper_ore=copper_ingot";
	private static final String REST = "wet_sponge=sponge\nnether_bricks=cracked_nether_bricks\ndeepslate_bricks=cracked_deepslate_bricks\ndeepslate_tiles=cracked_deepslate_tiles\n"
			+ "red_sandstone=smooth_red_sandstone\nresin_clump=resin_brick";

	private MachineRecipes() {
		for (String l : GameData.TAGS.split("\n")) { int i = l.indexOf('='); if (i < 0) continue; Set<String> m = new LinkedHashSet<>(); for (String s : l.substring(i + 1).trim().split(" ")) m.add(S.ns(s)); tags.put(l.substring(0, i), m); }
		cooks("smelting", GameData.SMELTING, FOOD, ORES, REST); cooks("smoking", GameData.SMOKING, FOOD); cooks("blasting", GameData.BLASTING, ORES);
		for (String m : new String[]{"iron", "golden", "copper"}) for (String t : "sword shovel pickaxe axe hoe helmet chestplate leggings boots".split(" ")) {
			Output o = new Output(m.equals("golden") ? "minecraft:gold_nugget" : "minecraft:" + m + "_nugget", 1);
			cooking.get("smelting").putIfAbsent("minecraft:" + m + "_" + t, o); cooking.get("blasting").putIfAbsent("minecraft:" + m + "_" + t, o);
		}
		for (String l : GameData.CRAFTING.split("\n")) {
			int i = l.indexOf('='); if (i < 0) continue;
			List<String> keys = new ArrayList<>(); List<Integer> counts = new ArrayList<>(); int slots = 0;
			for (String s : l.substring(i + 1).trim().split(" ")) { String[] q = s.split("\\*"); keys.add(q[0].startsWith("#") ? q[0] : S.ns(q[0])); int n = q.length > 1 ? Integer.parseInt(q[1]) : 1; counts.add(n); slots += n; }
			Output o = output(l.substring(0, i)); crafting.computeIfAbsent(slots, k -> new ArrayList<>()).add(new Crafting(o.id, o.count, keys, counts, slots));
		}
	}
	private static Output output(String s) { String[] q = s.split("\\*"); return new Output(S.ns(q[0]), q.length > 1 ? Integer.parseInt(q[1]) : 1); }
	private void cooks(String type, String... lists) {
		Map<String, Output> m = cooking.computeIfAbsent(type, k -> new HashMap<>());
		for (String t : lists) for (String l : t.split("\n")) { int i = l.indexOf('='); if (i < 0) continue; String in = l.substring(0, i); Output o = output(l.substring(i + 1).trim()); for (String x : in.startsWith("#") ? tags.getOrDefault(in, Set.of()) : Set.of(S.ns(in))) m.putIfAbsent(x, o); }
	}
	private boolean matches(String key, String item) { return key.startsWith("#") ? tags.getOrDefault(key, Set.of()).contains(item) : key.equals(item); }

	/** What this furnace type (smelting, smoking, blasting) makes of it, or null: nothing that is known. */
	public Output cook(String type, String input) { Map<String, Output> m = cooking.get(type); return m == null || input == null ? null : m.get(S.ns(input)); }

	/** Shapes of the filled slots, by the end of the result's name; the first that fits the name counts. A shape may also lie mirrored. */
	private static final String[][] SHAPES = {
			{"iron_trapdoor", "XX/XX"}, {"copper_trapdoor", "XX/XX"}, {"_trapdoor", "XXX/XXX"}, {"_door", "XX/XX/XX"}, {"_stairs", "X__/XX_/XXX"}, {"_wall", "XXX/XXX"}, {"_bars", "XXX/XXX"},
			{"_slab", "XXX"}, {"_pressure_plate", "XX"}, {"stick", "X/X"}, {"bowl", "X_X/_X_"}, {"shears", "_X/X_"}, {"bucket", "X_X/_X_"}, {"cauldron", "X_X/X_X/XXX"}, {"_leggings", "XXX/X_X/X_X"},
			{"_boots", "X_X/X_X"}, {"_helmet", "XXX/X_X"}, {"_chestplate", "X_X/XXX/XXX"}, {"_pickaxe", "XXX/_X_/_X_"}, {"_axe", "XX/XX/_X"}, {"_hoe", "XX/_X/_X"}, {"_shovel", "X/X/X"}, {"_sword", "X/X/X"},
			{"crafting_table", "XX/XX"}, {"chest", "XXX/X_X/XXX"}, {"furnace", "XXX/X_X/XXX"}, {"minecart", "X_X/XXX"}, {"_boat", "X_X/XXX"}, {"_raft", "X_X/XXX"}, {"_carpet", "XX"}, {"paper", "XXX"}, {"bread", "XXX"}, {"rail", ""}};

	static String shape(String[] grid) {
		int x0 = 3, x1 = -1, y0 = 3, y1 = -1;
		for (int i = 0; i < 9; i++) if (grid[i] != null) { x0 = Math.min(x0, i % 3); x1 = Math.max(x1, i % 3); y0 = Math.min(y0, i / 3); y1 = Math.max(y1, i / 3); }
		StringBuilder b = new StringBuilder();
		for (int y = y0; y <= y1; y++) { if (y > y0) b.append('/'); for (int x = x0; x <= x1; x++) b.append(grid[y * 3 + x] == null ? '_' : 'X'); }
		return b.toString();
	}
	private static String mirrored(String s) { StringBuilder b = new StringBuilder(); for (String r : s.split("/")) { if (!b.isEmpty()) b.append('/'); b.append(new StringBuilder(r).reverse()); } return b.toString(); }
	private static String wanted(Crafting c) {
		if (c.out.contains("chest_") || c.out.endsWith("_minecart") || c.out.endsWith("_chest_boat")) return ""; // made of the thing and one more, anywhere in the grid
		for (String[] s : SHAPES) if (c.out.endsWith(s[0]) || c.out.equals("minecraft:" + s[0])) return s[1].replace("_", "").replace("/", "").length() == c.slots ? s[1] : "";
		return "";
	}

	/** grid: nine item ids, row by row, null for an empty slot. */
	public Found find(String[] grid) {
		List<String> items = new ArrayList<>(); for (String g : grid) if (g != null) items.add(S.ns(g));
		if (items.isEmpty()) return new Found(null, true, "the grid is empty");
		String is = shape(grid); List<Crafting> sure = new ArrayList<>(), open = new ArrayList<>(); boolean other = false;
		for (Crafting c : crafting.getOrDefault(items.size(), List.of())) {
			if (!assign(c, items, 0, new int[c.keys.size()])) continue;
			String want = wanted(c); if (want.isEmpty()) open.add(c); else if (want.equals(is) || mirrored(want).equals(is)) sure.add(c); else other = true;
		}
		// A recipe for just this wood comes before the one for any planks: two alike side by side are a pressure plate, a mixed pair is nothing.
		for (List<Crafting> l : List.of(sure, open)) if (l.size() > 1) { List<Crafting> own = l.stream().filter(c -> c.keys.stream().noneMatch(k -> k.startsWith("#"))).toList(); if (own.size() == 1) { l.clear(); l.addAll(own); } }
		if (sure.size() == 1) return new Found(sure.getFirst(), true, "");
		if (sure.isEmpty() && open.size() == 1) return new Found(open.getFirst(), false, "");
		if (sure.isEmpty() && open.isEmpty()) return new Found(null, true, other ? "these items do not lie as any recipe needs them" : "no recipe known for these items");
		return new Found(null, false, "more than one recipe takes these items");
	}
	/** The recipe this grid makes, or null. */
	public Crafting craft(String[] grid) { return find(grid).recipe; }

	private boolean assign(Crafting c, List<String> items, int i, int[] used) {
		if (i == items.size()) return true;
		for (int k = 0; k < used.length; k++) if (used[k] < c.counts.get(k) && matches(c.keys.get(k), items.get(i))) { used[k]++; if (assign(c, items, i + 1, used)) return true; used[k]--; }
		return false;
	}

	/** What an ingredient leaves behind (Item.getCraftingRemainder). */
	static String remainder(String id) {
		return switch (S.shortId(id)) {
			case "milk_bucket", "water_bucket", "lava_bucket", "powder_snow_bucket" -> "minecraft:bucket";
			case "honey_bottle", "dragon_breath" -> "minecraft:glass_bottle";
			default -> null;
		};
	}
}
