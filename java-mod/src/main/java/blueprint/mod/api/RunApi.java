package blueprint.mod.api;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;

/**
 * Events and the player's task queue. Event types: BLOCK_BROKEN, BLOCK_PLACED, BLOCK_CHANGED, BAG_CHANGED, DROP_SEEN, DROP_TAKEN, HURT, DIED, RESPAWNED, HUNGRY, THREAT, PATH_BLOCKED, SCREEN_OPENED, SCREEN_CLOSED,
 * MESSAGE, TASK_STARTED, TASK_DONE, TASK_FAILED, STAGE_DONE, CROP_RIPE, FURNACE_DONE, TRADE, NIGHT, DAY, WORLD_CHANGED.
 */
public interface RunApi {
	/** Game ticks since the game started, the clock of all events. */
	long tick();
	/** The latest events, oldest first, at most 512. */
	List<EventView> recent(int most);
	/** What the character does now, and why. */
	String doing();

	/** The queue in its order. */
	List<TaskView> tasks();
	/** Null when none is at work or waits. */
	TaskView currentTask();
	TaskView nextTask();
	/** kind: gather, mine, craft, smelt, food, excavate, explore, upgrade, build, home, deposit. amount 1 to 4096, priority 0 to 2, repeats 1 to 99. chest: only for deposit. excavate uses the corners the player marked, build the loaded blueprint. */
	Result addTask(String kind, String item, int amount, int priority, int repeats, Position chest);
	/** Not while the queue runs. */
	Result removeTask(int number);
	Result setPriority(int number, int priority);
	/** The queue works while the plugin runs no errand of its own. It pauses when the plugin stops. */
	Result startTasks();
	void pauseTasks();
	/** What the top planner does now, what comes after it and why. Only the player starts it. */
	PlanView plan();
	/** Go on with the queue after a death and respawn in the same world. */
	boolean retriesAfterDeath();
	void retryAfterDeath(boolean on);
}
