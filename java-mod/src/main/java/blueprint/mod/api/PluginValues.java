package blueprint.mod.api;

import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Map;

/** The plain values that go to and from a plugin. All of them are copies: changing or keeping one never touches the game. Ids are written "minecraft:stone"; without a namespace "minecraft:" is meant. */
public interface PluginValues {
	/** A place that is not a whole block, or a speed in blocks per tick. */
	record Point(double x, double y, double z) {}
	/** What came of a piece of work. count: how many pieces. why: the reason when it did not (all) work, or a short report. */
	record Result(boolean ok, int count, String why) {}
	/** One block as the character last saw it. state: "minecraft:oak_log[axis=y]". solid: the body cannot pass. */
	record BlockView(Position at, String id, String state, Map<String, String> properties, boolean air, boolean solid, boolean liquid) { public BlockView { properties = Map.copyOf(properties); } }
	/** One stack. slot: 0 to 8 is the hotbar, 9 to 35 the bag, -1 elsewhere. usesLeft and uses: -1 for what does not wear out. plain: nothing special about it (no enchantment, name or wear). */
	record ItemView(int slot, String id, String name, int count, int most, int usesLeft, int uses, Map<String, Integer> enchantments, boolean plain, boolean food, boolean junk) { public ItemView { enchantments = Map.copyOf(enchantments); } }
	/** kind: hostile, calm (fights only when provoked), food (a wild animal that may be hunted), player, drop, other. item and count: of a drop. id: only good while the thing is there. */
	record EntityView(int id, String type, String name, String kind, Point at, double away, double health, String item, int count) {}
	/** type: one of the names in RunApi. where: "x y z" or empty. */
	record EventView(String type, long tick, String what, String where, double n) {}
	/** The body after a tick of a forecast. */
	record MotionView(Point at, Point velocity, boolean onGround, boolean inWater, boolean climbing, boolean bumped) {}
	/** grid: nine ids, row by row, "" for empty. yield: how many one craft makes, 0 when that is not known. */
	record RecipeView(String output, int yield, List<String> grid, Map<String, Integer> ingredients) { public RecipeView { grid = List.copyOf(grid); ingredients = Map.copyOf(ingredients); } }
	/** The plan for whole blueprints that the player started. going: it starts its next step by itself. steps and notes: in plain words, as of the last look. limit: the player's own money it may take. */
	record PlanView(boolean on, boolean going, String step, List<String> steps, List<String> notes, String status, double limit, double earned, double spent) { public PlanView { steps = List.copyOf(steps); notes = List.copyOf(notes); } }
	/** A task of the player's queue. */
	record TaskView(int number, String kind, String item, int amount, int priority, int repeats, String label, boolean active) {}
}
