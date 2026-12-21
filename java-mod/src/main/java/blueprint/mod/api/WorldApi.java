package blueprint.mod.api;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The world as far as the character has seen it. A block nobody looked at yet is unknown, also when the game has it loaded: block() gives null for it.
 * Radii are 1 to 64, lists at most 4096 long. An empty set of ids means any block but air.
 */
public interface WorldApi {
	enum Sighting { CLEAR, BLOCKED, UNKNOWN }
	record Light(int block, int sky, boolean openSky) {}

	/** Null when this block was never seen. */
	BlockView block(Position p);
	boolean seen(Position p);
	/** Seen blocks in the box this far around the feet, nearest first. */
	List<BlockView> nearby(int radius, Set<String> ids, int most);
	/** How many of each block were seen in that box. */
	Map<String, Integer> tally(int radius);
	/** Seen blocks in clear view that can be clicked from here, nearest first. */
	List<BlockView> reachable(Set<String> ids, int most);
	/** Sides of a block with nothing solid in front, as far as seen: up, down, north, south, west, east. */
	Set<String> exposedFaces(Position p);
	/** Every seen block of this kind, nearest first, however far. */
	List<BlockView> find(String id, int most);
	/** Null when none was seen. */
	BlockView nearest(String id);
	/** Goes up whenever anything seen changes. */
	int changes();

	/** Living things in sight, nearest first. radius up to 64. */
	List<EntityView> entities(double radius);
	List<EntityView> drops(double radius);
	/** Those that are or would be after the character. */
	List<EntityView> threats(double radius);
	List<EntityView> animals(double radius);

	/** Null when the place was never seen. */
	Light light(Position p);
	/** 0 to 23999: 0 is sunrise, 13000 about nightfall. */
	int timeOfDay();
	boolean dark();
	boolean raining();
	boolean thundering();
	/** "minecraft:overworld" */
	String dimension();
	int lowest();
	boolean loaded(Position p);
	/** Top of the highest solid block seen in this column between 48 below and 48 above the feet, or null. */
	Integer groundHeight(int x, int z);
	/** Between the middles of two blocks, at most 64 apart. */
	Sighting lineOfSight(Position from, Position to);
	/** Places on foot from here that are dry, flat enough to stand on, and without fire, lava or a drop beside them; the nearest first. radius up to 24. */
	List<Position> safePlaces(int radius, int most);
	/** Seen lava, fire, cactus, magma and the like around. */
	List<BlockView> hazards(int radius, int most);
}
