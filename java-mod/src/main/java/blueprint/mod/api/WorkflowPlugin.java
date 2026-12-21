package blueprint.mod.api;

/**
 * An autonomous workflow plugin. Drop a jar with a META-INF/services/blueprint.mod.api.WorkflowPlugin entry into
 * config/blueprintmod/workflows/ and restart the game once; select it in config/blueprintmod/workflows.json
 * ("active": "&lt;id&gt;") or with the local command inbox (@workflow use &lt;id&gt;).
 */
public interface WorkflowPlugin {
	String id();
	default int priority() { return 0; }
	default String description() { return ""; }
	/** Called when Start print is pressed or a saved workflow is resumed. Return true when the plugin took over. */
	boolean start(WorkflowHost host);
	/** Called every client tick while the plugin is active. */
	void tick(WorkflowHost host);
	/** Called on Stop, world change or disconnect. Persist state before returning if the run can resume. */
	void stop(WorkflowHost host, String why);
}
