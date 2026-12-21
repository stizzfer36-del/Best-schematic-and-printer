package blueprint.mod.core.plan;

import java.util.*;

/** The hotbar for the blocks that come next. T: an item. */
public final class Coming {
	private Coming() {}
	/** What should lie in the hotbar for this work, the most urgent first. order: one entry for each block, in the order they are built. What comes soon counts more than what comes late. */
	public static <T> List<T> first(List<T> order, int most) {
		Map<T, Double> v = new LinkedHashMap<>(); int i = 0; for (T t : order) v.merge(t, 1 / (1 + i++ / 32.0), Double::sum);
		List<T> l = new ArrayList<>(v.keySet()); l.sort(Comparator.comparingDouble((T t) -> -v.get(t))); return l.size() > most ? new ArrayList<>(l.subList(0, Math.max(0, most))) : l;
	}
	/** One place in the hotbar. block: something to build with; tools, food and the like stay where the player keeps them. */
	public record Slot<T>(T item, boolean empty, boolean block) {}
	/** The place to give up for something else: an empty one, else a block the coming work does not use, else one it uses only after this many blocks. -1: every block there is needed soon. keep: never this. */
	public static <T> int giveUp(List<Slot<T>> bar, List<T> order, int soon, Set<T> keep) {
		for (int i = 0; i < bar.size(); i++) if (bar.get(i).empty) return i;
		Map<T, Integer> use = new HashMap<>(); int n = 0; for (T t : order) use.putIfAbsent(t, n++); int best = -1, late = soon - 1;
		for (int i = bar.size() - 1; i >= 0; i--) { Slot<T> s = bar.get(i); if (!s.block || keep.contains(s.item)) continue; int u = use.getOrDefault(s.item, Integer.MAX_VALUE); if (u > late) { late = u; best = i; } }
		return best;
	}
}
