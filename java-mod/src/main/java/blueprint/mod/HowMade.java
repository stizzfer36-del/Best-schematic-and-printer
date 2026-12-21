package blueprint.mod;

import blueprint.mod.core.market.Making;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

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
		Item it = BlueprintAccounting.item(id);
		if (it == null || it == Items.AIR) return List.of();
		Item raw = Tasks.raw.get(it);
		if (raw != null) return List.of(new Way(How.SMELT, 1, Map.of(BlueprintAccounting.id(raw), 1)));
		if (it == Items.STICK) return List.of(new Way(How.CRAFT, 4, Map.of("minecraft:oak_planks", 2)));
		Item[] grid = j.survival.book(it);
		Recipes.Pattern own = Recipes.book.get(it);
		if (grid == null && own != null) return List.of(new Way(How.CRAFT, own.yield(), names(own.grid())));
		if (grid == null) return List.of();
		Map<String, Integer> in = names(grid);
		return in.isEmpty() ? List.of() : List.of(new Way(How.CRAFT, own != null ? own.yield() : Making.yield(id), in));
	}
	private static Map<String, Integer> names(Item[] grid) { Map<String, Integer> m = new TreeMap<>(); for (Item i : grid) if (i != null) m.merge(BlueprintAccounting.id(i), 1, Integer::sum); return m; }
}
