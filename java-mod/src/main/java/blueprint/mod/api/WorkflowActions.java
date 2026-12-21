package blueprint.mod.api;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Host operations available inside a WorkflowErrand body. */
public interface WorkflowActions {
	int count(String itemId);
	/** Uses crafting, smelting and gathering to raise the total held count to totalTarget in 64-item batches. */
	boolean supply(String itemId, int totalTarget);
	/** Gathers/crafts up to totalTarget with Gather directly (fast bulk gather for raw blocks). */
	boolean obtain(String itemId, int totalTarget);
	/** Deposits carried items into the given chest blocks as [x,y,z]; returns a short summary. */
	String depositAll(List<int[]> chests, Set<String> skipIds);
	/** Brings wanted items (item id -> count) from the marked supply chests into the backpack. */
	String withdraw(Map<String, Integer> wanted);
}
