package blueprint.mod.core.plan;

import java.util.*;

/** What digging natural ground gives, on average and with plain tools (no Silk Touch, no Fortune), and what is left to be got elsewhere after that. */
public final class Salvage {
	/** item: null when nothing useful comes. each: how many on average. */
	public record Drop(String item, double each) {}
	private static final Drop NONE = new Drop(null, 0); private static final Map<String, Drop> OTHER = new HashMap<>();
	private static void put(String block, String item, double n) { OTHER.put("minecraft:" + block, item == null ? NONE : new Drop("minecraft:" + item, n)); }
	static {
		put("stone", "cobblestone", 1); put("deepslate", "cobbled_deepslate", 1); for (String s : List.of("grass_block", "podzol", "mycelium", "dirt_path", "farmland")) put(s, "dirt", 1);
		put("clay", "clay_ball", 4); put("glowstone", "glowstone_dust", 3); put("snow_block", "snowball", 4); put("gravel", "gravel", .9); put("crimson_nylium", "netherrack", 1); put("warped_nylium", "netherrack", 1); put("melon", "melon_slice", 5);
		for (String d : List.of("", "deepslate_")) { put(d + "coal_ore", "coal", 1); put(d + "iron_ore", "raw_iron", 1); put(d + "gold_ore", "raw_gold", 1); put(d + "copper_ore", "raw_copper", 3.5); put(d + "redstone_ore", "redstone", 4.5); put(d + "lapis_ore", "lapis_lazuli", 6.5); put(d + "diamond_ore", "diamond", 1); put(d + "emerald_ore", "emerald", 1); }
		put("nether_quartz_ore", "quartz", 1); put("nether_gold_ore", "gold_nugget", 4);
		for (String s : List.of("ice", "packed_ice", "blue_ice", "glass", "snow", "short_grass", "tall_grass", "fern", "large_fern", "vine", "glow_lichen", "dead_bush", "seagrass", "tall_seagrass", "cobweb", "bedrock", "spawner", "fire", "short_dry_grass", "tall_dry_grass", "leaf_litter", "bush",
			"glass_pane", "frosted_ice", "chiseled_bookshelf", "bee_nest", "cake", "budding_amethyst", "small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud", "sculk", "sculk_vein", "sculk_sensor", "calibrated_sculk_sensor", "sculk_catalyst", "sculk_shrieker", "brown_mushroom_block", "red_mushroom_block", "mushroom_stem", "turtle_egg", "sniffer_egg", "reinforced_deepslate")) put(s, null, 0);
		put("sea_lantern", "prismarine_crystals", 2); put("bookshelf", "book", 3); put("ender_chest", "obsidian", 8); put("amethyst_cluster", "amethyst_shard", 4); put("campfire", "charcoal", 2); put("soul_campfire", "soul_soil", 1);
	}
	private Salvage() {}
	/** Most blocks drop themselves. */
	public static Drop of(String block) { return block.endsWith("_leaves") || block.endsWith("_stained_glass") || block.endsWith("_stained_glass_pane") || block.startsWith("minecraft:infested_") ? NONE : OTHER.getOrDefault(block, new Drop(block, 1)); }
	/** False for glass, ice, bookshelves and the like: a placed one is lost, or comes apart, when it is taken out. */
	public static boolean itself(String block) { return block.equals(of(block).item); }
	/** What so many of these blocks give, rounded down, a tenth taken off for what falls where nobody gets it. */
	public static Map<String, Integer> yield(Map<String, Integer> blocks) {
		Map<String, Double> sum = new TreeMap<>(); blocks.forEach((b, n) -> { Drop d = of(b); if (d.item != null && n > 0) sum.merge(d.item, n * d.each, Double::sum); });
		Map<String, Integer> m = new TreeMap<>(); sum.forEach((i, v) -> { int n = (int) Math.floor(v * .9 + 1e-9); if (n > 0) m.put(i, n); }); return m;
	}
	/** The bill that is left when this much comes out of the ground first. */
	public static Map<String, Integer> rest(Map<String, Integer> bill, Map<String, Integer> gives) { Map<String, Integer> m = new LinkedHashMap<>(); bill.forEach((i, n) -> { int k = n - gives.getOrDefault(i, 0); if (k > 0) m.put(i, k); }); return m; }
}
