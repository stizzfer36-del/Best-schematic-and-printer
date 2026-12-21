package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * What a block drops when it is broken without a tool enchantment (a small loot table for farm blocks).
 * Simplified: no Fortune/Silk Touch. A ripe crop gives up to 3 more seeds, carrots or potatoes, each with 4 chances in 7; melons 3-7 slices.
 */
final class Drops {
	record Stack(String id, int count) {}
	private Drops() {}
	private static int bonus(Random r) { int n = 0; for (int i = 0; i < 3; i++) if (r.nextFloat() < .5714286F) n++; return n; }

	static List<Stack> of(BlockState s, Random r) {
		String n = s.shortName();
		if (s.isAir() || s.isFluid()) return List.of();
		switch (n) {
			case "sugar_cane": case "cactus": case "bamboo": case "pumpkin": case "redstone_torch": case "lever": case "repeater": case "comparator":
			case "torch": case "hopper": case "chest": case "barrel":
				return List.of(new Stack("minecraft:" + n, 1));
			case "kelp": case "kelp_plant": return List.of(new Stack("minecraft:kelp", 1));
			case "redstone_wire": return List.of(new Stack("minecraft:redstone", 1));
			case "redstone_wall_torch": return List.of(new Stack("minecraft:redstone_torch", 1));
			case "wall_torch": return List.of(new Stack("minecraft:torch", 1));
			case "melon": return List.of(new Stack("minecraft:melon_slice", 3 + r.nextInt(5)));
			case "wheat": return S.num(s, "age", 0) >= 7 ? List.of(new Stack("minecraft:wheat", 1), new Stack("minecraft:wheat_seeds", 1 + bonus(r))) : List.of(new Stack("minecraft:wheat_seeds", 1));
			case "carrots": return List.of(new Stack("minecraft:carrot", S.num(s, "age", 0) >= 7 ? 2 + bonus(r) : 1));
			case "potatoes": return List.of(new Stack("minecraft:potato", S.num(s, "age", 0) >= 7 ? 2 + bonus(r) : 1));
			case "beetroots": return S.num(s, "age", 0) >= 3 ? List.of(new Stack("minecraft:beetroot", 1), new Stack("minecraft:beetroot_seeds", 1 + bonus(r))) : List.of(new Stack("minecraft:beetroot_seeds", 1));
			case "nether_wart": return List.of(new Stack("minecraft:nether_wart", S.num(s, "age", 0) >= 3 ? 2 + r.nextInt(3) : 1));
			case "cocoa": return List.of(new Stack("minecraft:cocoa_beans", S.num(s, "age", 0) >= 2 ? 3 : 1));
			case "sweet_berry_bush": { int age = S.num(s, "age", 0); return age < 2 ? List.of() : List.of(new Stack("minecraft:sweet_berries", age - 1 + r.nextInt(2))); }
			case "melon_stem": case "attached_melon_stem": return List.of(new Stack("minecraft:melon_seeds", 1));
			case "pumpkin_stem": case "attached_pumpkin_stem": return List.of(new Stack("minecraft:pumpkin_seeds", 1));
			case "short_grass": case "tall_grass": case "fern": case "seagrass": case "tall_seagrass": case "piston_head": case "moving_piston": case "fire":
			case "glass": case "bubble_column":
				return List.of();
			case "stone": return List.of(new Stack("minecraft:cobblestone", 1));
			case "grass_block": return List.of(new Stack("minecraft:dirt", 1));
			default:
				if (n.endsWith("_leaves") || n.endsWith("glass_pane") || n.endsWith("_glass")) return List.of();
				if (n.endsWith("_wall_torch")) return List.of(new Stack(s.name().replace("_wall_torch", "_torch"), 1));
				if (n.endsWith("_slab") && "double".equals(s.get("type"))) return List.of(new Stack(s.name(), 2));
				return List.of(new Stack(s.name(), 1));
		}
	}
}
