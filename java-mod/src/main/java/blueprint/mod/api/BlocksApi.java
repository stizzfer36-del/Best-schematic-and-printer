package blueprint.mod.api;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Set;

/**
 * Breaking, placing and clicking. Only natural ground, ore and trees are broken, and blocks this mod's plugins put down themselves. Never chests and other containers,
 * what looks made by a player, a block of the loaded blueprint that stands as it should, or a block that holds back water or lava.
 * A block that is not in the bag, or that is held for another job (bag().reserve), is not placed.
 */
public interface BlocksApi {
	/** state: "minecraft:oak_log[axis=y]"; properties that are left out have their usual value. */
	record Placed(Position at, String state) {}

	/** Null when it may be broken, otherwise why not. */
	String mayBreak(Position p);
	/** Walks there when it has to. The drop is left lying: collectDrops. */
	Result breakBlock(Position p);
	/** Up to 4096 blocks, top down, from as few places as it can, drops picked up. */
	Result breakAll(List<Position> cells);
	/** What can be broken without walking far: the kinds in ids (empty: anything natural), at most 256. */
	Result breakReachable(Set<String> ids, int most);
	/** The box between two corners, at most 32 a side, everything natural in it. */
	Result excavate(Position first, Position second);
	/** The box the player marked with A and B in the menu. */
	Result quarryMarked();
	/** The ore here and all of the same kind that shows beside it as it goes, at most 128. */
	Result mineVein(Position ore, int most);
	/** The trunk this log belongs to. Only real trees. */
	Result chopTree(Position log);
	/** Where seen, free-standing natural blocks give this item. "logs" stands for any wood. Nearest first, at most 256. */
	List<Position> sources(String item, int most);
	/** Drops that lie within about two blocks of here. */
	boolean collectDrops(Position near);
	/** The best tool in the bag for this block, or null. */
	ItemView bestTool(Position p);
	/** Ticks with that tool, or -1. */
	int breakTicks(Position p);

	Result place(Position p, String state);
	/** In this order, what did not work once more at the end. At most 512. */
	Result placeAll(List<Placed> blocks);
	/** One block of dirt that is written down as temporary. */
	Result placeTemporary(Position p);
	/** All temporary blocks that are written down, also those of earlier jobs. */
	Result removeTemporary();
	/** A right-click on a lever, button, door, gate, trapdoor, repeater, comparator or note block. ok: it changed. */
	Result interact(Position p);
	/** Right-clicks until a placed block has these settings (delay, mode, open, note). */
	Result tune(Position p, String state);
	/** water or lava, only where it stays in place and does not run out. */
	Result pour(Position p, String fluid);
	/** Fills empty buckets at a pool of at least 2x2. */
	boolean fillBuckets();
	/** water, lava or powder_snow into an empty cauldron. */
	Result fillCauldron(Position p, String content);
	/** Dirt or grass to farmland (hoe) or to a path (shovel). */
	Result till(Position ground, boolean path);
	/** seed: wheat_seeds, beetroot_seeds, carrot, potato... p: the cell above the farmland. */
	Result plant(Position p, String seed);
	/** A ripe crop inside the area the player marked, and a seed back into the ground. */
	Result harvest(Position crop);
	/** Shuts a hole with the cheapest stone or dirt in the bag, from where it stands. */
	Result plug(Position hole);
	/** Shuts out lava and water beside a cell that was just opened. */
	Result sealLeaks(Position opened);
}
