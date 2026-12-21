package blueprint.mod.api;

@FunctionalInterface
public interface WorkflowErrand {
	/** Runs on the Printer worker thread; return a short result line. */
	String run(WorkflowActions actions) throws Exception;
}
