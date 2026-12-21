package blueprint.mod.api;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.List;
import java.util.Map;

/** The loaded blueprint and how far it is built. */
public interface BlueprintReads {
	/** rotation: quarter turns to the right, 0 to 3. mirror: none, x or z. blocks: those that are shown and built. low and high: the corners in the world. */
	record BlueprintView(String file, String name, String format, Position origin, int rotation, String mirror, String layers, int layer, int blocks, Position low, Position high, List<String> regions, List<String> warnings) { public BlueprintView { regions = List.copyOf(regions); warnings = List.copyOf(warnings); } }
	/** missing: nothing there yet. wrong: another block. settings: the right block, turned or set otherwise. unseen: not loaded. extra: something where the blueprint has air. */
	record ProgressView(int all, int right, int missing, int wrong, int settings, int extra, int unseen) { public double part() { return all == 0 ? 1 : right / (double) all; } }
	/** A block of the blueprint and what stands there now. */
	record CellView(Position at, String wanted, String now) {}

	/** A place and a turn for the blueprint. rotation and mirror as in BlueprintView. seconds: digging, filling and walking there. present: where it lies now. */
	record SiteView(Position origin, int rotation, String mirror, double seconds, String why, String warning, boolean present) {}
	/** What a repair would do. set: turned or set otherwise by a click. replace: wrong blocks to take out. clear: extra ones. left: what stays, by the reason. needs: by item, what has to be there for it. */
	record DamageView(int missing, int set, int replace, int clear, int unseen, Map<String, Integer> left, Map<String, Integer> needs) { public DamageView { left = Map.copyOf(left); needs = Map.copyOf(needs); } }

	/** Files in the blueprints folder. */
	List<String> files();
	/** Null when none is loaded. */
	BlueprintView loaded();
	/** Everything still to be placed, water buckets as the number of fills. */
	Map<String, Integer> materials();
	/** The same less what the bag holds. */
	Map<String, Integer> lacking();
	/** At most a second old. */
	ProgressView progress();
	List<CellView> missing(int most);
	List<CellView> wrong(int most);
	/** The state the blueprint wants here, or null. */
	String wantedAt(Position p);
	/** Seconds of placing for what is missing, from measured builds when there were any. Walking for supplies is not in it. */
	double estimateSeconds();
	/** The checks of the built-in ocean workflow: height above referenceY, loaded, standable. */
	Result checkSite(int referenceY);
	/** Building patterns in the player's latest recording. The first call reads it in the background and may give an empty list. */
	List<String> recordings();
}
