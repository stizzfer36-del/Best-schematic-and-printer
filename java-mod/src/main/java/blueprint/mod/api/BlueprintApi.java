package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;

/** Building. Only in an errand that was started with WorkflowHost.runBuildErrand; in any other build() says so. */
public interface BlueprintApi extends BlueprintEdits {
	boolean canBuild();
	/** Builds, sets right what stands wrong, and goes on where an earlier run stopped. gather: gets tools, food and missing material by itself (survival only); a blueprint of wheat beds is planted. ok: complete. */
	Result build(boolean gather);
	/** Digs away natural ground where the blueprint wants something else. */
	Result prepareGround();
}
