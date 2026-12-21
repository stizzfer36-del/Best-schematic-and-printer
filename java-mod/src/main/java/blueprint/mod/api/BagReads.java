package blueprint.mod.api;

import blueprint.mod.api.PluginValues.ItemView;
import java.util.List;
import java.util.Map;

/** What the character carries. Slots: 0 to 8 is the hotbar, 9 to 35 the bag. */
public interface BagReads {
	/** Every stack; empty slots are left out. */
	List<ItemView> stacks();
	/** Null when the slot is empty. */
	ItemView slot(int slot);
	Map<String, Integer> totals();
	int count(String id);
	/** Slots that hold it. */
	List<Integer> find(String id);
	int freeSlots();
	int selected();
	/** Stacks that could be joined with another one. */
	int halfStacks();
	/** Set aside for others than this plugin: a later craft, the next build, food kept back. */
	int heldByOthers(String id);
	/** How many of these this plugin may use up. */
	int free(String id);
	/** What nobody needs: only this may be sold or thrown away. */
	Map<String, Integer> spare();
	/** What this plugin set aside. */
	Map<String, Integer> reserved();
}
