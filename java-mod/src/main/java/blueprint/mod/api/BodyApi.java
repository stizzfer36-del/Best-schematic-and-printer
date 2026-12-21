package blueprint.mod.api;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Set;

/**
 * Walking, looking and the movement keys. Every method comes back when it is done.
 * Attack and use are not here: breaking, clicking and fighting go through blocks(), bag() and survive(), which keep the rules about what may be touched.
 */
public interface BodyApi {
	enum Input { FORWARD, BACK, LEFT, RIGHT, JUMP, SNEAK, SPRINT }
	/** What the crosshair is on. */
	record Target(Position at, String face, double away) {}

	/** Anywhere it can get to: walking, jumps over gaps, ladders, water. */
	boolean walkTo(Position to);
	/** Any place on foot that is at most this far from there (1 to 32 blocks), the quickest to reach. */
	boolean walkNear(Position to, double within);
	/** One place after the other, at most 256. count: how many were reached. */
	Result follow(List<Position> path);
	/** As walkTo, and where nothing else works it bridges and pillars with dirt from the bag. The dirt is remembered: blocks().removeTemporary() takes it away. */
	boolean buildWayTo(Position to);
	/** Down the pillar of temporary blocks it stands on. */
	boolean climbDown();
	/** Out of a hole without a way out, on a pillar if it must. */
	boolean escape();
	/** Walks this far away from here (8 to 500 blocks) over ground it can see, and looks around on the way. */
	boolean explore(int blocks);
	/** What the last way was, or why there was none. */
	String lastWay();

	/** Turns to a block in view, without walking. False when it is hidden or out of reach. */
	boolean lookAt(Position block);
	/** The same with the crosshair on this side: up, down, north, south, west, east. */
	boolean lookAt(Position block, String face);
	boolean lookAt(Point point);
	boolean face(double yaw, double pitch);
	boolean turnBy(double yaw, double pitch);
	/** Keeps looking at something alive for at most this many ticks (1 to 200). False when it was lost from sight. */
	boolean track(int entityId, int ticks);
	/** Null: nothing in reach. */
	Target target();

	/** The key stays down until release, until another method moves the character, or until the errand ends. Time passes with run().ticks(n). */
	void hold(Input input);
	void release(Input input);
	void releaseAll();
	Set<Input> held();
	void jump();
	/** Lets go of all movement keys and waits until the body lies still. */
	void stop();
}
