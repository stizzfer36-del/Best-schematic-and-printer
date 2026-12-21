package blueprint.mod;

import blueprint.mod.core.market.Making;
import blueprint.mod.core.plan.Cookbook;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** The recipes as the market decisions see them: the same ways Survival really goes, read once per item in the Printer's thread and kept until another world is entered. */
final class HowMade implements Making {
	private static final int DEEP = 6, MOST = 400;
	private final Map<String, List<Way>> known = new ConcurrentHashMap<>();
	private Object level;

	@Override public List<Way> ways(String id) { return known.getOrDefault(id, List.of()); }

	/** Reads the recipes of these things and of everything they are made from. */
	void learn(Printer.Job j, Collection<String> ids) {
		if (level != j.level) { known.clear(); level = j.level; }
		Deque<Map.Entry<String, Integer>> todo = new ArrayDeque<>();
		for (String id : ids) todo.add(Map.entry(id, 0));
		while (!todo.isEmpty() && known.size() < MOST) {
			var e = todo.poll();
			if (known.containsKey(e.getKey())) continue;
			List<Way> l = read(j, e.getKey());
			// a server's recipe book grows while playing: what is not in it now may be there at the next look
			if (!l.isEmpty()) known.put(e.getKey(), l);
			if (e.getValue() < DEEP) for (Way w : l) for (String in : w.in().keySet()) todo.add(Map.entry(in, e.getValue() + 1));
			j.breathe();
		}
	}
	private static List<Way> read(Printer.Job j, String id) {
		List<Way> l = new ArrayList<>();
		for (var r : GameBook.of(j).ways(id)) {
			Map<String, Integer> in = new TreeMap<>();
			r.parts().forEach((any, n) -> in.merge(any.getFirst(), n, Integer::sum));
			if (!in.isEmpty() && !in.containsKey(id)) l.add(new Way(r.at() == Cookbook.At.FURNACE ? How.SMELT : How.CRAFT, r.yield(), in));
			if (l.size() == 4) break;
		}
		return l;
	}
}
