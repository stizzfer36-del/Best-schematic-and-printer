package blueprint.mod.core.market;

import java.util.*;

/**
 * What must outlast a workflow that is begun anew, for each server by itself: a purchase whose end is not known, and what was paid for there and never came.
 * Without it a start on another server would forget money that may be gone. Saved with the workflow, so names stay.
 */
public final class Unsettled {
	public static final class Place {
		/** Null: every purchase there is settled. stoppedAt: the workflow had to stop over it. */
		public Delivery.Open open;
		public boolean stoppedAt;
		public Set<String> lost = new LinkedHashSet<>(), blocked = new LinkedHashSet<>();
	}
	public Map<String, Place> places = new TreeMap<>();

	/** The workflow that ran there is given up. done: it got everything it needed, so what went wrong on the way is of no use any more; an open purchase is kept all the same. */
	public void leave(String place, Delivery.Open open, boolean stoppedAt, Tries tries, boolean done) {
		boolean told = open != null && open.place != null && !open.place.isEmpty();
		Place p = new Place();
		if (tries != null && !done) {
			if (tries.lost != null) p.lost.addAll(tries.lost);
			if (tries.blocked != null) p.blocked.addAll(tries.blocked);
		}
		p.open = open;
		p.stoppedAt = stoppedAt;
		if (p.open != null || !p.lost.isEmpty() || !p.blocked.isEmpty()) places.put(told ? open.place : place == null ? "" : place, p);
	}
	/** Begins there again: what is known about this place, which from now on is the workflow's own to keep. Null: nothing. */
	public Place enter(String place) { return place == null || place.isEmpty() ? null : places.remove(place); }
}
