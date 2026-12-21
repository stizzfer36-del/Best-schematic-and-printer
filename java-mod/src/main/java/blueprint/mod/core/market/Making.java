package blueprint.mod.core.market;

import java.util.*;

/** How things are made from others. The game side knows the recipes; the decisions only see this. */
@FunctionalInterface
public interface Making {
	enum How { CRAFT, SMELT }
	/** One craft (or one smelt) gives yield pieces and takes these. */
	record Way(How how, int yield, Map<String, Integer> in) { public Way { in = Map.copyOf(in); if (yield < 1) throw new IllegalArgumentException("yield " + yield); } }
	/** Every way that is known, the one the character would use first. Empty: not made, or not known how. */
	List<Way> ways(String id);
	Making NONE = id -> List.of();

	/** How many a craft gives, where the game's recipe was read without that number. By the name; 1 when it is not one of these, which only makes crafting look dearer than it is. */
	static int yield(String id) {
		String n = id.startsWith("minecraft:") ? id.substring(10) : id;
		return switch (n) {
			case "stick", "torch", "soul_torch", "stone_bricks", "end_stone_bricks", "polished_andesite", "polished_diorite", "polished_granite", "polished_blackstone", "polished_deepslate", "deepslate_bricks", "deepslate_tiles", "polished_basalt" -> 4;
			case "ladder", "paper", "bone_meal" -> 3;
			case "rail", "glass_pane", "iron_bars" -> 16;
			case "powered_rail", "detector_rail", "activator_rail" -> 6;
			case "iron_nugget", "gold_nugget" -> 9;
			case "scaffolding" -> 6;
			case "glass_bottle" -> 3;
			default -> n.endsWith("_planks") || n.endsWith("_stairs") ? 4 : n.endsWith("_slab") || n.endsWith("_wall") ? 6 : n.endsWith("_door") || n.endsWith("_sign") && !n.endsWith("_hanging_sign") || n.endsWith("_fence") || n.endsWith("_carpet") || n.endsWith("_wood") || n.endsWith("_hyphae") ? 3
				: n.endsWith("_trapdoor") ? (n.equals("iron_trapdoor") ? 1 : 2) : n.endsWith("_concrete_powder") || n.endsWith("_stained_glass") || n.endsWith("_terracotta") && !n.endsWith("_glazed_terracotta") ? 8 : n.endsWith("_stained_glass_pane") ? 16 : 1;
		};
	}
}
