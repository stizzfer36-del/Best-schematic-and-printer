package blueprint.mod.core.market;

import java.util.*;

/** What nobody needs any more. Only this may be sold. */
public final class Surplus {
	private Surplus() {}
	/**
	 * have: everything owned. building: what the build at hand needs; nothing of such a kind is ever sold, however much there is. later: what each later job needs, their needs add up. held: what others keep for themselves.
	 */
	public static Map<String, Integer> of(Map<String, Integer> have, Map<String, Integer> building, Collection<Map<String, Integer>> later, java.util.function.ToIntFunction<String> held) {
		Map<String, Integer> out = new LinkedHashMap<>();
		have.forEach((id, n) -> {
			if (n == null || n <= 0 || building.getOrDefault(id, 0) > 0) return;
			long keep = Math.max(0, held.applyAsInt(id));
			for (Map<String, Integer> l : later) keep += Math.max(0, l.getOrDefault(id, 0));
			if (n > keep) out.put(id, (int) (n - keep));
		});
		return out;
	}
	/** Free for crafting something else: more than the build at hand and all others need of it. */
	public static Map<String, Integer> spare(Map<String, Integer> have, Map<String, Integer> building, java.util.function.ToIntFunction<String> held) {
		Map<String, Integer> out = new LinkedHashMap<>();
		have.forEach((id, n) -> { int free = n == null ? 0 : n - building.getOrDefault(id, 0) - Math.max(0, held.applyAsInt(id)); if (free > 0) out.put(id, free); });
		return out;
	}
}
