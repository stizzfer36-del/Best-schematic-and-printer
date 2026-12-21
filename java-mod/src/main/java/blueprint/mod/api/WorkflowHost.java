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
}
