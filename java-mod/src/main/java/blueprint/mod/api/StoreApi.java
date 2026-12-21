package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.Map;

/** Walking to the marked chests and moving whole stacks. */
public interface StoreApi extends StoreReads {
	/** Goes there and looks inside. Null when it could not be opened. */
	ChestView read(Position chest);
	/** All of them, a double chest once. count: how many could be read. */
	Result readAll();
	/** All ordinary stacks of this item into this chest. */
	Result deposit(Position chest, String id);
	/** Until the bag holds this many (1 to 2304) of it. */
	Result withdraw(String id, int total);
	Result withdraw(Map<String, Integer> totals);
	/** Marks a chest or barrel that a plugin put down itself, so that it is used for supplies. Others are for the player to mark. */
	Result mark(Position chest);
}
