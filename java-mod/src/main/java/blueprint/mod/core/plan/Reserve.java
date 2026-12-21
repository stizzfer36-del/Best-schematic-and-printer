package blueprint.mod.core.plan;

import java.util.*;

/** What of the stock is spoken for, and by whom: a later craft, the next build, the food kept back. Nobody sells, burns or crafts away what another owner holds. */
public final class Reserve {
	private final Map<String, Map<String, Integer>> held = new LinkedHashMap<>();
	/** Something that is not here yet: bought, ordered, in a furnace, being fetched. until: after this (milliseconds) nobody counts on it any more. */
	public record Expected(String owner, String item, int n, long until) {}
	private final Map<String, Expected> way = new LinkedHashMap<>();
	/** Sets what this owner holds, in place of what it held before. An empty map lets go. */
	public synchronized void hold(String owner, Map<String, Integer> what) { Map<String, Integer> m = new TreeMap<>(); what.forEach((k, v) -> { if (v != null && v > 0) m.put(k, v); }); if (m.isEmpty()) held.remove(owner); else held.put(owner, m); }
	public synchronized void drop(String owner) { held.remove(owner); }
	/** Part of it was used up for its purpose. */
	public synchronized void used(String owner, String item, int n) { Map<String, Integer> m = held.get(owner); if (m != null && m.computeIfPresent(item, (k, v) -> v > n ? v - n : null) == null && m.isEmpty()) held.remove(owner); }
	/** Held by everybody but this one (null: by anybody). */
	public synchronized int byOthers(String me, String item) { int n = 0; for (var e : held.entrySet()) if (!e.getKey().equals(me)) n += e.getValue().getOrDefault(item, 0); return n; }
	public synchronized int of(String owner, String item) { return held.getOrDefault(owner, Map.of()).getOrDefault(item, 0); }
	/** How many of these this owner may use, given how many there are in all. */
	public int free(String me, String item, int stock) { return Math.max(0, stock - byOthers(me, item)); }
	/** What is left over when everybody has theirs: only this may be sold or thrown away. */
	public Map<String, Integer> spare(Map<String, Integer> stock) { Map<String, Integer> m = new TreeMap<>(); stock.forEach((k, v) -> { int n = free(null, k, v); if (n > 0) m.put(k, n); }); return m; }
	/** So many of it are on their way to this owner. id: this one delivery; telling it again replaces what was said before, and nothing left ends it. It is not stock: nobody may use it yet, and nobody else may count on it. */
	public synchronized void expect(String id, String owner, String item, int n, long until) {
		if (n > 0) way.put(id, new Expected(owner, item, n, until));
		else way.remove(id);
	}
	/** It is here, or it will not come: from now on only what lies in the stock counts. */
	public synchronized void over(String id) { way.remove(id); }
	/** On its way to one of these owners. What comes for somebody else is never in it, so that two projects do not count the same stack. */
	public synchronized int coming(Collection<String> owners, String item, long now) {
		way.values().removeIf(e -> e.until < now);
		int n = 0;
		for (Expected e : way.values()) if (e.item.equals(item) && owners.contains(e.owner)) n += e.n;
		return n;
	}
	public synchronized Map<String, Map<String, Integer>> all() { Map<String, Map<String, Integer>> m = new LinkedHashMap<>(); held.forEach((k, v) -> m.put(k, Map.copyOf(v))); return m; }
	public synchronized void restore(Map<String, Map<String, Integer>> m) { held.clear(); if (m != null) m.forEach(this::hold); }
}
