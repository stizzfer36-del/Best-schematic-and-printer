package blueprint.mod.api;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Host operations available inside a WorkflowErrand body. */
public interface WorkflowActions {
	record Position(int x, int y, int z) {}
    /** required has water as the buckets to carry ("minecraft:water_bucket", two at most); waterFills is how often one is emptied. An empty bucket counts for a missing water bucket. */
    record ProjectStock(Map<String,Integer> required, Map<String,Integer> carried,
                        Map<String,Integer> stored, Map<String,Integer> missing,
                        List<Position> unreadContainers, int waterFills) {
        public ProjectStock {
            required = Map.copyOf(required);
            carried = Map.copyOf(carried);
            stored = Map.copyOf(stored);
            missing = Map.copyOf(missing);
            unreadContainers = List.copyOf(unreadContainers);
        }
    }
    record PlayerState(Position feet, float health, int hunger, long jobTicks) {}

    int count(String itemId);

    default PlayerState playerState() { throw new UnsupportedOperationException(); }
    default boolean walkTo(Position target) { throw new UnsupportedOperationException(); }
    default boolean returnToStart() { throw new UnsupportedOperationException(); }
    default boolean aimAt(Position target) { throw new UnsupportedOperationException(); }
    default boolean survey() { throw new UnsupportedOperationException(); }
    default boolean collectDrops(Position near) { throw new UnsupportedOperationException(); }
    default boolean excavate(Position first, Position second) { throw new UnsupportedOperationException(); }
    default boolean smelt(String outputId, int targetCount) { throw new UnsupportedOperationException(); }
    /** Mines additional ore drops and returns the observed inventory gain. */
    default int mine(String dropItemId, int additional) { throw new UnsupportedOperationException(); }
    /** Counts materials for queued placements and visits each marked container once.
     *  When containers could not be read, missing is an upper bound. */
    default ProjectStock queuedBuildStock() { throw new UnsupportedOperationException(); }
    default boolean eat() { throw new UnsupportedOperationException(); }
    default boolean refillWater() { throw new UnsupportedOperationException(); }
	/** Uses crafting, smelting and gathering to raise the total held count to totalTarget in 64-item batches. */
	boolean supply(String itemId, int totalTarget);
	/** Gathers/crafts up to totalTarget with Gather directly (fast bulk gather for raw blocks). */
	boolean obtain(String itemId, int totalTarget);
	/** Deposits carried items into the given chest blocks as [x,y,z]; returns a short summary. */
	String depositAll(List<int[]> chests, Set<String> skipIds);
	/** Brings wanted items (item id -> count) from the marked supply chests into the backpack. */
	String withdraw(Map<String, Integer> wanted);

	// ---- by subject. Each is the same object for the whole errand; use it only on the errand's own thread. An older host has none of them. ----
	default BodyApi body() { throw new UnsupportedOperationException(); }
	default BlocksApi blocks() { throw new UnsupportedOperationException(); }
	default WorldApi world() { throw new UnsupportedOperationException(); }
	default MeApi me() { throw new UnsupportedOperationException(); }
	default BagApi bag() { throw new UnsupportedOperationException(); }
	default MakeApi make() { throw new UnsupportedOperationException(); }
	default StoreApi store() { throw new UnsupportedOperationException(); }
	default SurviveApi survive() { throw new UnsupportedOperationException(); }
	default MarketApi market() { throw new UnsupportedOperationException(); }
	default BlueprintApi blueprint() { throw new UnsupportedOperationException(); }
	default PredictApi predict() { throw new UnsupportedOperationException(); }
	default MemoryApi memory() { throw new UnsupportedOperationException(); }
	default FarmApi farms() { throw new UnsupportedOperationException(); }
	default RunActions run() { throw new UnsupportedOperationException(); }
}
