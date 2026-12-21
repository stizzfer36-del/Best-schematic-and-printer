package blueprint.mod.core.plan;

import java.util.*;

/** What to take on a trip and what to leave in the chests, so that there is room for what the trip is for. */
public final class Loadout {
	private Loadout() {}
	public enum Trip { SURFACE, UNDERGROUND, BUILD, FARM }
	/** What a thing is good for. SAFE: named, enchanted or otherwise not ordinary; it is never left anywhere. PLUG: rock or dirt to shut holes with. */
	public enum Use { PICKAXE, AXE, SHOVEL, HOE, WEAPON, SHIELD, ARMOUR, TOTEM, FOOD, BUCKET, PLUG, STATION, SEED, OTHER, SAFE }
	public record Thing(String id, Use use, int count, int stack) { int slots() { return (count + stack - 1) / stack; } }
	/** bring: how many more of each to fetch. leave: how many to put away. free: empty slots afterwards. lacking: uses that the trip should have and that are nowhere. */
	public record Pack(Map<String, Integer> bring, Map<String, Integer> leave, int free, Set<Use> lacking) {}

	/** How many of each use this trip wants along. */
	static Map<Use, Integer> wants(Trip t) {
		Map<Use, Integer> m = new EnumMap<>(Use.class);
		switch (t) {
			case SURFACE -> m.putAll(Map.of(Use.AXE, 1, Use.SHOVEL, 1, Use.PICKAXE, 1, Use.WEAPON, 1, Use.PLUG, 32));
			case UNDERGROUND -> m.putAll(Map.of(Use.PICKAXE, 2, Use.WEAPON, 1, Use.SHIELD, 1, Use.PLUG, 64, Use.BUCKET, 1));
			case BUILD -> m.putAll(Map.of(Use.PLUG, 64, Use.PICKAXE, 1, Use.AXE, 1, Use.SHOVEL, 1, Use.BUCKET, 2));
			case FARM -> m.putAll(Map.of(Use.HOE, 1, Use.BUCKET, 2, Use.SHOVEL, 1, Use.SEED, 64));
		}
		return m;
	}
	/** Empty slots the trip should start with. */
	public static int room(Trip t) { return switch (t) { case UNDERGROUND -> 16; case SURFACE -> 12; case FARM -> 8; case BUILD -> 2; }; }
	/** Without these the trip makes no sense. */
	private static Set<Use> must(Trip t) { return switch (t) { case SURFACE, BUILD -> Set.of(); case UNDERGROUND -> Set.of(Use.PICKAXE); case FARM -> Set.of(Use.HOE); }; }

	/**
	 * keep: how many of an item stay in the bag whatever happens (the food for the trip, what is being built with). stored: what the chests hold, with its use.
	 * empty: empty slots now. Things are only put away while there is less room than the trip wants, the ones that free the most first; a tool is put away only when there are more of its kind than wanted.
	 */
	public static Pack choose(Trip trip, List<Thing> bag, List<Thing> stored, Map<String, Integer> keep, int empty) {
		Map<Use, Integer> wants = wants(trip), have = new EnumMap<>(Use.class);
		Map<String, Integer> bring = new LinkedHashMap<>(), leave = new LinkedHashMap<>();
		Set<Use> lacking = EnumSet.noneOf(Use.class);
		for (Thing t : bag) have.merge(t.use(), t.count(), Integer::sum);
		int free = empty;
		for (var w : wants.entrySet()) {
			int lack = w.getValue() - have.getOrDefault(w.getKey(), 0);
			for (Thing s : stored) {
				if (lack <= 0) break;
				if (s.use() != w.getKey() || s.count() <= 0) continue;
				int n = Math.min(lack, s.count());
				bring.merge(s.id(), n, Integer::sum);
				lack -= n;
				free -= (n + s.stack() - 1) / s.stack();
			}
			if (lack > 0 && must(trip).contains(w.getKey()) && have.getOrDefault(w.getKey(), 0) == 0 && lack == w.getValue()) lacking.add(w.getKey());
		}
		List<Thing> out = new ArrayList<>(bag);
		out.sort(Comparator.comparingInt((Thing t) -> t.use() == Use.OTHER || t.use() == Use.SEED ? 0 : 1).thenComparingInt(t -> -t.slots()).thenComparing(Thing::id));
		for (Thing t : out) {
			if (free >= room(trip)) break;
			if (!moves(t.use())) continue;
			int spare = t.count() - keep.getOrDefault(t.id(), 0);
			if (wants.containsKey(t.use())) spare = Math.min(spare, have.getOrDefault(t.use(), 0) - wants.get(t.use()));
			int stays = (Math.max(0, t.count() - spare) + t.stack() - 1) / t.stack(), slots = t.slots() - stays;
			if (spare <= 0 || slots <= 0) continue; // a part of a stack frees nothing
			int n = t.count() - stays * t.stack();
			if (stays > 0 && n > spare) continue;
			leave.put(t.id(), Math.min(spare, Math.max(n, 0)));
			have.merge(t.use(), -leave.get(t.id()), Integer::sum);
			free += slots;
		}
		return new Pack(bring, leave, free, lacking);
	}
	/** Only ordinary things are put away. */
	private static boolean moves(Use u) { return switch (u) { case OTHER, PLUG, SEED, STATION -> true; default -> false; }; }
}
