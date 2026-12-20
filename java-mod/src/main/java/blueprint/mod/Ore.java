package blueprint.mod;

import java.util.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** The ores and what falls out of them, the most wanted first. */
enum Ore {
	DIAMOND(Items.DIAMOND, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE), EMERALD(Items.EMERALD, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE), GOLD(Items.RAW_GOLD, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE),
	IRON(Items.RAW_IRON, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.RAW_IRON_BLOCK), LAPIS(Items.LAPIS_LAZULI, Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE), REDSTONE(Items.REDSTONE, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE),
	COAL(Items.COAL, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE), COPPER(Items.RAW_COPPER, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE, Blocks.RAW_COPPER_BLOCK);
	final Item drop; final Set<Block> blocks;
	Ore(Item drop, Block... b) { this.drop = drop; blocks = Set.of(b); }
	String key() { return name().toLowerCase(Locale.ROOT); }
	private static final Map<Block, Ore> OF = new IdentityHashMap<>(); static { for (Ore o : values()) for (Block b : o.blocks) OF.put(b, o); }
	static Ore of(BlockState s) { return OF.get(s.getBlock()); }
	static Ore of(Item i) { for (Ore o : values()) if (o.drop == i) return o; return null; }
}
