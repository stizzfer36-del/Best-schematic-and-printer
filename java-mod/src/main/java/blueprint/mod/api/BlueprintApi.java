package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import java.util.List;

/** Building. Only in an errand that was started with WorkflowHost.runBuildErrand; in any other build() says so. */
public interface BlueprintApi extends BlueprintEdits {
	boolean canBuild();
	/** Builds, sets right what stands wrong, and goes on where an earlier run stopped. gather: gets tools, food and missing material by itself (survival only); a blueprint of wheat beds is planted. ok: complete. */
	Result build(boolean gather);
	/** The best places within so many blocks of where it lies now (0 to 96), best first, the present one among them; most: 1 to 32. Moves nothing. */
	List<SiteView> compareSites(int radius, int most);
	/** Compares the world with it. extras: count what stands in the blueprint's own air as something to remove. */
	DamageView damage(boolean extras);
	/** Like build(false), but first takes out wrong blocks: only ground, or kinds the blueprint uses itself. extras: also what stands in the blueprint's own air. */
	Result repair(boolean extras);
	/** Digs away natural ground where the blueprint wants something else. */
	Result prepareGround();
}
