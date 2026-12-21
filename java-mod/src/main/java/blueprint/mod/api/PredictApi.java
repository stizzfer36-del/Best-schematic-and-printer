package blueprint.mod.api;

import blueprint.mod.api.BodyApi.Input;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Set;

/** What would happen. Nothing here presses a key or changes the world. Machines and explosions are estimates. */
public interface PredictApi {
	record BlastView(int inTicks, Point center, double radius, int damageHere) {}
	/** result: "unknown" when the mod cannot tell. */
	record OutputView(String machine, int ticks, String result, int count) {}
	record CartView(List<Position> path, int ticks, double speed, int detectors, String end) { public CartView { path = List.copyOf(path); } }

	/** The body after each of the next ticks (1 to 100) with these keys held and this view. */
	List<MotionView> motion(Set<Input> keys, double yaw, double pitch, int ticks);
	/** Where it comes to rest when all keys are let go now. */
	MotionView rest();
	/** Ticks to walk there from here, or -1 when plain walking does not get there (up to 64 blocks away). */
	int walkTicks(Position to);
	/** Ticks to turn the view there from where it is now. */
	double turnTicks(double yaw, double pitch);
	double turnTicks(Position block);
	/** With the best tool in the bag, or -1. */
	int breakTicks(String block);
	/** Seconds for placing so many blocks, from measured builds when there were any. */
	double placeSeconds(int blocks);
	/** Lit TNT near by. */
	List<BlastView> blasts();
	/** raw, fuelTicks (coal is 1600), room in the output slot. */
	OutputView furnace(String raw, int input, int fuelTicks, int room);
	/** Nine ids, "" for empty. */
	OutputView crafter(List<String> grid);
	OutputView dispenser(String item, boolean airInFront, boolean sourceInFront);
	/** Chance that a composter at this level (0 to 7) is full after so many items that each count with this chance. */
	double composterFull(int level, int items, double chance);
	/** Chance that a crop is ripe after so much bone meal. */
	double ripe(int age, int maxAge, int boneMeal);
	/** A cart from this rail on. direction: north, south, west, east. speed up to 0.4 blocks per tick, ticks up to 2000. */
	CartView cart(Position rail, String direction, double speed, int ticks);
	/** What the mod can say about the machine, crop or rail at a block that was seen, in words. */
	List<String> machine(Position p);
}
