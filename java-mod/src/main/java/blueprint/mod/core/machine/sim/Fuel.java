package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * Furnace fuel burn times in game ticks (Java's FuelValues.vanillaBurnTimes, one item smelts in 200 gt). Blast
 * furnaces and smokers burn fuel twice as fast (AbstractFurnaceBlockEntity.getBurnDuration / 2) and cook twice as
 * fast, so a fuel item smelts the same number of items in every furnace type.
 */
public final class Fuel {
	private Fuel() {}
	static final String[] BURNING_WOOD = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "bamboo", "poplar"};
	private static final Map<String, Integer> EXACT = new HashMap<>();
	static {
		put(20000, "lava_bucket");
		put(16000, "coal_block");
		put(2400, "blaze_rod");
		put(1600, "coal", "charcoal");
		put(4001, "dried_kelp_block");
		put(1200, "oak_boat", "spruce_boat", "birch_boat", "jungle_boat", "acacia_boat", "dark_oak_boat", "mangrove_boat", "cherry_boat",
				"pale_oak_boat", "bamboo_raft", "oak_chest_boat", "spruce_chest_boat", "birch_chest_boat", "jungle_chest_boat",
				"acacia_chest_boat", "dark_oak_chest_boat", "mangrove_chest_boat", "cherry_chest_boat", "pale_oak_chest_boat", "bamboo_chest_raft");
		put(800, "oak_hanging_sign", "spruce_hanging_sign", "birch_hanging_sign", "jungle_hanging_sign", "acacia_hanging_sign",
				"dark_oak_hanging_sign", "mangrove_hanging_sign", "cherry_hanging_sign", "pale_oak_hanging_sign", "bamboo_hanging_sign");
		put(300, "bamboo_block", "stripped_bamboo_block", "bamboo_mosaic", "bamboo_mosaic_stairs", "note_block", "bookshelf", "chiseled_bookshelf",
				"lectern", "jukebox", "chest", "trapped_chest", "crafting_table", "daylight_detector", "bow", "fishing_rod", "ladder", "crossbow",
				"mangrove_roots", "barrel", "composter", "loom", "cartography_table", "fletching_table", "smithing_table");
		put(200, "wooden_shovel", "wooden_sword", "wooden_hoe", "wooden_axe", "wooden_pickaxe");
		put(150, "bamboo_mosaic_slab");
		put(100, "stick", "bowl", "dead_bush", "azalea", "flowering_azalea", "short_dry_grass", "tall_dry_grass", "leaf_litter", "mangrove_propagule");
		put(50, "bamboo", "scaffolding");
	}
	private static void put(int t, String... ids) { for (String i : ids) EXACT.put("minecraft:" + i, t); }

	/** Furnace burn time of one item in game ticks, or 0 if it is not a fuel. */
	public static int burnTicks(String id) {
		if (id == null) return 0;
		id = S.ns(id);
		Integer e = EXACT.get(id);
		if (e != null) return e;
		String n = S.shortId(id);
		if (n.endsWith("_wool")) return 100;
		if (n.endsWith("_carpet") && !n.equals("moss_carpet") && !n.equals("pale_moss_carpet")) return 67;
		if (n.endsWith("_sapling")) return 100;
		if (n.endsWith("_banner")) return 300;
		for (String wood : BURNING_WOOD) {
			if (!n.startsWith(wood + "_") && !n.startsWith("stripped_" + wood + "_")) continue;
			String rest = n.substring(n.indexOf(wood + "_") + wood.length() + 1);
			switch (rest) {
				case "log", "wood", "planks", "stairs", "trapdoor", "pressure_plate", "fence", "fence_gate": return 300;
				case "slab": return 150;
				case "door", "sign": return 200;
				case "button": return 100;
				default: break;
			}
		}
		return 0;
	}
	public static boolean isFuel(String id) { return burnTicks(id) > 0; }
}
