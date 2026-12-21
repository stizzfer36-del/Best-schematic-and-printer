package blueprint.mod.api;

import java.util.List;
import java.util.Map;

/** Everything a workflow plugin can ask the mod to do, without depending on mod internals. */
public interface WorkflowHost {
	String pluginId();
	/** Blueprint file + fixed origin + rotation + mirror. Stable key for saved plugin state. */
	String placementKey();
	int[] placementOrigin();
	String playerName();

	boolean printerOn();
	String printerStatus();
	/** Runs the real blueprint build with the Printer. */
	boolean startPrinter();
	/** Runs a background errand with a job; use WorkflowActions inside the body. */
	boolean runErrand(String kind, WorkflowErrand body);
	String lastErrandResult();

	void log(String message);
	void reply(String message);
	/** Sets the HUD/menu status line. */
	void status(String text);
	/** Marks the workflow done and logs the final line. */
	void complete(String text);
	/** Requests a stop at the end of the current tick. */
	void stop(String why);

	String loadState();
	void saveState(String json);

	List<String> commandTree();
	void sendCommand(String command);
	void chat(String text);
	int messageCount();
	List<String> messagesSince(int count);

	Map<String, Integer> bag();
	Map<String, Integer> blueprintNeed();
	int count(String itemId);

	/** The same as runErrand, and it is stopped after this many ticks (20 to 1728000, a day of play). lastErrandResult then begins with "stopped: ". */
	default boolean runErrand(String kind, int maxTicks, WorkflowErrand body) { throw new UnsupportedOperationException(); }
	/** An errand with the loaded blueprint at hand: only in this one can blueprint().build build. */
	default boolean runBuildErrand(String kind, int maxTicks, WorkflowErrand body) { throw new UnsupportedOperationException(); }
	/** Ends the errand or build this plugin started, with all keys let go. The plugin goes on and may start another. */
	default void stopErrand(String why) { throw new UnsupportedOperationException(); }
	/** Ends this plugin and starts another one, "ocean-build" for instance. False when there is none of that id. */
	default boolean handOver(String pluginId) { throw new UnsupportedOperationException(); }

	// ---- the subjects of WorkflowActions that can be read between errands. Only on the game's own thread: in start, tick, stop and event listeners. ----
	default MeApi me() { throw new UnsupportedOperationException(); }
	default WorldApi world() { throw new UnsupportedOperationException(); }
	default BagReads backpack() { throw new UnsupportedOperationException(); }
	default MakeReads recipes() { throw new UnsupportedOperationException(); }
	default StoreReads stores() { throw new UnsupportedOperationException(); }
	default TradeApi trade() { throw new UnsupportedOperationException(); }
	default BlueprintEdits blueprints() { throw new UnsupportedOperationException(); }
	default PredictApi predict() { throw new UnsupportedOperationException(); }
	default MemoryApi memory() { throw new UnsupportedOperationException(); }
	default FarmReads farms() { throw new UnsupportedOperationException(); }
	default RunControl control() { throw new UnsupportedOperationException(); }
}
