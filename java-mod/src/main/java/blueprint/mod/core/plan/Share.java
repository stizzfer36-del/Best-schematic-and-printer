package blueprint.mod.core.plan;

import java.util.*;

/**
 * What one piece of work may use of the bag while others hold a part of it. A hold only covers what was in the bag when the work began:
 * what the work gets itself is its own, so a big hold (a whole house of planks) never keeps a tool from being made.
 */
public final class Share {
	private final Map<String, Integer> start;
	private final Reserve reserve;
	private final String me;
	public Share(Map<String, Integer> start, Reserve reserve, String me) {
		this.start = Map.copyOf(start);
		this.reserve = reserve;
		this.me = me;
	}
	/** This many stay untouched. */
	public int held(String item) { return Math.min(reserve.byOthers(me, item), start.getOrDefault(item, 0)); }
	public int free(String item, int now) { return Math.max(0, now - held(item)); }
	/** How many the bag must hold so that n of them may be used. */
	public int target(String item, int n) { return n + held(item); }
	public Map<String, Integer> free(Map<String, Integer> now) {
		Map<String, Integer> m = new TreeMap<>();
		now.forEach((i, n) -> { int f = free(i, n); if (f > 0) m.put(i, f); });
		return m;
	}
	/** What a build can hold right now: never more than there is. */
	public static Map<String, Integer> there(Map<String, Integer> need, Map<String, Integer> bag) {
		Map<String, Integer> m = new TreeMap<>();
		need.forEach((i, n) -> { int h = Math.min(n, bag.getOrDefault(i, 0)); if (h > 0) m.put(i, h); });
		return m;
	}
}
