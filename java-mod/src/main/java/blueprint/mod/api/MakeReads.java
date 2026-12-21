package blueprint.mod.api;

import blueprint.mod.api.PluginValues.RecipeView;
import java.util.Map;

/** Recipes and what they take. */
public interface MakeReads {
	/** Null when no recipe is known. Inside an errand the player's own recipe book is asked, elsewhere only the mod's list. */
	RecipeView recipe(String id);
	/** What is still missing for this many when the bag is used first and every part that has a recipe is made: raw materials only. */
	Map<String, Integer> expand(Map<String, Integer> wanted);
	/** How many could be made in one step from what is free in the bag. */
	int craftable(String id);
	/** What goes into a furnace to give this, or null when the mod does not smelt it. */
	String smeltedFrom(String id);
	/** Coal for so many items. */
	int coalFor(int items);
	/** Ticks one furnace needs for so many items. */
	int smeltTicks(int items);
}
