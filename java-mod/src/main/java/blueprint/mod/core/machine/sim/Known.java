package blueprint.mod.core.machine.sim;

import java.util.*;

/** Which blocks the simulator plays, which are just solid or empty, and which it does not know. Nothing is guessed: what is unknown is named in the result. */
public final class Known {
	private Known() {}
	public enum Kind { PLAYED, PLAIN, UNKNOWN }
	private static final Set<String> PLAYED = Set.of("redstone_wire", "redstone_torch", "redstone_wall_torch", "redstone_block", "lever", "repeater", "comparator", "observer", "piston", "sticky_piston", "piston_head", "moving_piston",
			"sugar_cane", "cactus", "kelp", "kelp_plant", "bamboo", "wheat", "carrots", "potatoes", "beetroots", "melon_stem", "pumpkin_stem", "attached_melon_stem", "attached_pumpkin_stem", "water", "lava", "hopper", "dropper", "chest", "trapped_chest",
			"barrel", "sand", "red_sand", "gravel", "anvil", "chipped_anvil", "damaged_anvil", "slime_block", "honey_block", "soul_sand", "magma_block", "spawner", "bubble_column", "fire", "soul_fire", "melon", "pumpkin", "air", "cave_air", "void_air", "seagrass", "tall_seagrass");
	/** Families of full or simple blocks that do nothing by themselves. */
	private static final String[] ENDS = {"_planks", "_log", "_wood", "_stem", "_hyphae", "_stairs", "_slab", "_wall", "_fence", "_wool", "_carpet", "_concrete", "_terracotta", "_glass", "_glass_pane", "_bricks", "_tiles", "_ore", "_leaves", "_pane", "_bars", "_sign", "_banner", "_head", "_skull", "_candle", "_coral", "_coral_block", "_coral_fan", "_wall_fan", "_froglight", "sandstone", "_nylium", "_bed", "_lantern", "chain", "_torch", "_block"};
	/** "_block" names that do something the simulator does not play. */
	private static final Set<String> NOT_PLAIN = Set.of("command_block", "chain_command_block", "repeating_command_block", "structure_block", "test_block", "test_instance_block");
	private static final Set<String> PLAIN = Set.of("stone", "cobblestone", "mossy_cobblestone", "granite", "diorite", "andesite", "polished_granite", "polished_diorite", "polished_andesite", "deepslate", "cobbled_deepslate", "polished_deepslate", "chiseled_deepslate", "tuff",
			"polished_tuff", "calcite", "smooth_stone", "smooth_basalt", "basalt", "polished_basalt", "blackstone", "polished_blackstone", "gilded_blackstone", "dirt", "coarse_dirt", "rooted_dirt", "podzol", "mycelium", "dirt_path", "mud", "packed_mud", "clay", "obsidian", "crying_obsidian",
			"bedrock", "netherrack", "soul_soil", "end_stone", "purpur_pillar", "quartz_pillar", "smooth_quartz", "prismarine", "dark_prismarine", "sea_lantern", "glowstone", "glass", "tinted_glass", "terracotta", "ice", "packed_ice", "blue_ice", "bookshelf", "crafting_table",
			"cartography_table", "fletching_table", "smithing_table", "loom", "stonecutter", "grindstone", "lodestone", "barrier", "structure_void", "cobweb", "ladder", "scaffolding", "torch", "wall_torch", "lantern", "end_rod", "iron_bars", "iron_chain", "chain", "snow", "sponge",
			"wet_sponge", "bricks", "carved_pumpkin", "jack_o_lantern", "shroomlight", "ancient_debris", "flower_pot", "dead_bush", "lily_pad", "vine", "nether_portal", "end_portal", "decorated_pot", "enchanting_table", "ender_chest", "reinforced_deepslate", "campfire", "soul_campfire", "bamboo_mosaic", "candle");
	/** Kinds of plain block by their whole name. */
	public static Kind of(String id) {
		String n = S.shortId(id);
		if (PLAYED.contains(n) || BlockBehaviors.special("minecraft:" + n) || n.endsWith("_button") || n.endsWith("shulker_box") || n.endsWith("_concrete_powder")) return Kind.PLAYED;
		if (PLAIN.contains(n) || n.startsWith("potted_") || n.startsWith("infested_")) return Kind.PLAIN;
		if (!NOT_PLAIN.contains(n)) for (String e : ENDS) if (n.endsWith(e)) return Kind.PLAIN;
		return Kind.UNKNOWN;
	}
	/** Blocks that do something by themselves which is not played here. */
	private static final Set<String> ACTIVE = Set.of("sculk_sensor", "calibrated_sculk_sensor", "sculk_shrieker", "sculk_catalyst", "brewing_stand", "beacon", "conduit", "lectern", "jukebox", "chiseled_bookshelf", "bell", "trial_spawner", "vault", "creaking_heart", "command_block", "chain_command_block", "repeating_command_block",
			"structure_block", "jigsaw", "big_dripleaf", "powder_snow", "turtle_egg", "sniffer_egg", "frogspawn", "budding_amethyst", "chorus_flower", "lightning_rod", "heavy_core", "end_gateway", "crimson_shelf", "test_block");
	public static boolean active(String id) { String n = S.shortId(id); return ACTIVE.contains(n) || n.endsWith("copper_chest") || n.endsWith("_shelf") || n.endsWith("golem_statue"); }
	/** The real shape of a block no list here has; see {@link BlockBehaviors#tell}. top under 0: nothing to bump into. */
	public static void tell(String id, boolean conductor, double bottom, double top, boolean blockEntity) {
		BlockBehaviors.tell(id, conductor, top < 0 ? null : bottom <= 0 && top == 1 ? BlockBehavior.FULL : new double[]{bottom, top}, top == 1, blockEntity);
	}
	/** Makes sure that the special blocks are signed in before the first question. */
	static { new TickWorld(0); }
}
