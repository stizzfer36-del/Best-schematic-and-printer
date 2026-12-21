package blueprint.mod.api;

import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Map;

/** The supply chests the player marked. No other container is ever opened. */
public interface StoreReads {
	/** readAt: when a plugin last looked inside, in milliseconds since 1970, 0 for never. holds: what was in it then. */
	record ChestView(Position at, long readAt, Map<String, Integer> holds) { public ChestView { holds = Map.copyOf(holds); } }
	List<ChestView> chests();
	/** Bag and chests together, as last read. */
	Map<String, Integer> totalStock();
	int total(String id);
	/** The marked chests that held it, nearest first. */
	List<Position> where(String id);
}
