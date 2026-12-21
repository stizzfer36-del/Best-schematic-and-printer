package blueprint.mod.api;

import java.util.List;
import java.util.Map;

/** The bag, with the clicks a player makes in it. Not in creative mode. */
public interface BagApi extends BagReads {
	/** Into the hand, also from the bag. */
	boolean select(String id);
	/** 0 to 8. */
	boolean selectSlot(int hotbar);
	/** Swaps two slots, or moves a stack to an empty one. */
	boolean move(int from, int to);
	/** Part of a stack to an empty slot or onto the same item, 1 to 64. */
	boolean moveSome(int from, int to, int amount);
	/** Joins half stacks. Returns how many slots that freed. */
	int merge();
	/** Brings these to the hotbar, at most 9, in this order as far as they are in the bag. */
	int hotbar(List<String> ids);
	/** Throws out what the player put on the junk list, and nothing else. Returns the stacks thrown. */
	int dropJunk();
	/** Puts on what protects best on every empty or worn-out place. True when something changed. */
	boolean wearArmour();
	/** A totem into the other hand. */
	boolean holdTotem();
	/** Swaps this slot with the other hand, a shield for instance. */
	boolean offhand(int slot);
	/** Sets these aside for this plugin in place of what it set aside before; others then leave them alone. An empty map lets go. Gone when the plugin stops. */
	void reserve(Map<String, Integer> items);
}
