package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;

/** Crafting and smelting. What is held for others is not used up. To get what is missing as well: WorkflowActions.supply and obtain. */
public interface MakeApi extends MakeReads {
	/** Makes this many more (1 to 2304) from what is in the bag, at a table near by or one it puts down. */
	Result craft(String id, int additional);
	/** Until the bag holds this many, waiting at the furnace. Gets raw material and fuel when they are missing. 1 to 4096. */
	Result smelt(String id, int total);
	/** Loads the furnace for up to 64 more and goes on; the rest of the errand is free for other work. total: what the bag should hold in the end. */
	Result startSmelting(String id, int total);
	/** Back to the furnace of startSmelting, in the same errand: waits for what is left and empties it. */
	boolean collectSmelted();
	/** A crafting table or furnace near by, or one put down from the bag. Null when there is neither. */
	Position station(String id);
}
