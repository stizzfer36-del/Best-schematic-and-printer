package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;

/** Loading and moving a blueprint. Refused while something is being built. */
public interface BlueprintEdits extends BlueprintReads {
	/** A name from files(). origin null: a few steps in front of the character. */
	Result load(String file, Position origin);
	/** A pattern from recordings(), this many times side by side: 1, 2, 4 or 8. */
	Result loadRecording(String name, int repeats, Position origin);
	Result moveTo(Position origin);
	/** Puts it where BlueprintApi.compareSites found a place. */
	Result useSite(SiteView site);
	Result rotate(int quarterTurns);
	/** none, x or z. */
	Result mirror(String axis);
	/** all, up_to or only; layer 0 is the lowest. */
	Result layers(String mode, int layer);
	/** Only what lies between these two, height ignored. Two nulls: everything. */
	Result area(Position first, Position second);
}
