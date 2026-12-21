package blueprint.mod.api;

import blueprint.mod.api.WorkflowActions.Position;
import java.util.Map;

/** What is kept over errands and sessions: places in this world, how long skills take, and the books. A plugin's own state: WorkflowHost.saveState. */
public interface MemoryApi {
	record PlaceView(Position at, String dimension, String note, long savedAt) {}
	/** perPiece: seconds. worked: 0 to 1, how often. sure: 0 to 1, how far to trust it. */
	record SkillView(double perPiece, double worked, double cost, int runs, double sure) {}
	/** The books since then. */
	record BooksView(int lines, double earned, double spent, Map<String, Integer> pieces) { public BooksView { pieces = Map.copyOf(pieces); } }

	/** At most 256 places in a world; the same name replaces. */
	void remember(String name, Position at, String note);
	/** Null when there is none of that name. */
	PlaceView place(String name);
	Map<String, PlaceView> places();
	void forget(String name);
	/** Null when it was never measured. skill: mine, craft, walk, place... about: what of it, may be empty. */
	SkillView skill(String skill, String about);
	/** Keys "skill" and "skill|about". */
	Map<String, SkillView> skills();
	/** A measurement of the plugin's own, kept under its name so that it never mixes with the mod's. */
	void measured(String skill, String about, boolean ok, double pieces, double seconds, double cost);
	/** Seconds for n pieces: measured, or the given estimate, mixed by how sure the measurement is. */
	double seconds(String skill, String about, double n, double estimate);
	BooksView books(long sinceMillis);
}
