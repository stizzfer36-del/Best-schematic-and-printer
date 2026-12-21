package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;

/** Trying out the loaded blueprint when it stands. Only looks and waits, and opens marked chests. A duper is built to design and not judged: then ok is false and why says so. */
public interface FarmApi extends FarmReads {
	/** Compares, watches from where the character stands (45 seconds to 15 minutes) and counts what comes into marked chests. ok: it works. count: pieces an hour. why: the verdict, or what is missing. */
	Result check();
	/** Whether every part moves as in the simulator. seconds: 20 to 900. */
	Result parts(int seconds);
	/** Where items that start here get stuck. from: a hopper, chest, water or floor. to: the chest they should reach, or null for any. */
	Result trace(Position from, Position to);
}
