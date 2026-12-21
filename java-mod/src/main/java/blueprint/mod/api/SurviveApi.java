package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;

/**
 * Food, health and safety. When a mob attacks, the mod itself fights, holds a shield or runs, in the middle of any errand, if the player switched that on (fights()).
 * Animals are only hunted for food, and only wild ones; players are never attacked.
 */
public interface SurviveApi {
	/** Eats what the bag has as long as it is hungry. True when it ate. */
	boolean eat();
	/** One piece of this plain food. */
	boolean eat(String id);
	/** Meat from a wild animal near by, or a ripe crop of the marked area. */
	boolean huntFood();
	/** This wild animal, for food. The id is from world().animals. */
	Result hunt(int entityId);
	/** Stands still, eats and waits until health is back to what the player set. */
	void rest();
	/** Has the player allowed it to fight? */
	boolean fights();
	/** Stays here for this long (1 to 24000 ticks) and answers whoever comes. */
	Result guard(int ticks);
	/** What is missing for a trip; empty: ready. underground: with a pickaxe, armour and blocks. want: what it goes for, may be empty. */
	List<String> missingFor(boolean underground, String want);
	/** The nearest place that is safe to stand, roofed over when wanted, up to 24 blocks away. Null when none is seen. */
	Position shelter(boolean roofed);
	/** While falling with a water bucket: water under the feet before the ground comes, then the water back up. ok: it landed without the blow. */
	Result catchFall();
}
