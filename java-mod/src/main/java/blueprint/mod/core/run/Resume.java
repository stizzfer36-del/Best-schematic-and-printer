package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;

/** After an interruption (a fight, a meal, getting out of water): what has to be put right before exactly the same work goes on. */
public final class Resume {
	private Resume() {}
	/** What was being done. state: the block as it was. tool: what was in the hand, empty for none. feet: where it stood. */
	public record Work(Cell block, String state, String tool, Cell feet) {}
	/** How it is now. reaches: the block can be reached and seen from here. safe: every check that allowed the work before still allows it. walkable: the old place can be reached. */
	public record Now(String state, String tool, boolean toolThere, Cell feet, boolean reaches, boolean safe, boolean walkable) {}
	public enum Step { WALK_BACK, TAKE_TOOL, AIM, GONE, GIVE_UP }

	/**
	 * In this order. GONE: the block is not there any more, so the work is finished. GIVE_UP: it must be planned anew.
	 * AIM is always the last step: only then the button goes down again.
	 */
	public static List<Step> steps(Work was, Now now, boolean emptied) {
		if (emptied) return List.of(Step.GONE);
		if (!was.state.equals(now.state)) return List.of(Step.GIVE_UP); // something else stands there now
		if (!now.safe) return List.of(Step.GIVE_UP);
		List<Step> l = new ArrayList<>();
		if (!now.reaches) {
			if (!now.walkable || now.feet.equals(was.feet)) return List.of(Step.GIVE_UP);
			l.add(Step.WALK_BACK);
		}
		if (!was.tool.equals(now.tool)) {
			if (!was.tool.isEmpty() && !now.toolThere) return List.of(Step.GIVE_UP);
			l.add(Step.TAKE_TOOL);
		}
		l.add(Step.AIM);
		return l;
	}
}
