package blueprint.mod.core.machine.sim;


import java.util.function.Predicate;

/**
 * Item transfer into and out of the machine module's sided inventories (Java's WorldlyContainer rules):
 * furnaces take input from above, fuel from the sides and give results (and empty buckets) downwards; composters take
 * compostables from above and give bone meal downwards; crafters take ingredients from any side into the slot order of
 * CrafterBlockEntity.canPlaceItem and give ingredients back from any side.
 */
public final class MachineIO {
	private MachineIO() {}

	/** Whether the block at {@code p} is a machine inventory handled here (not a plain SimContainer). */
	public static boolean accepts(TickWorld w, Pos p) {
		BlockState s = w.get(p);
		return MachineWorld.isFurnace(s) || S.is(s, "crafter") || S.is(s, "composter");
	}

	/** Moves one item into the machine at {@code p} through its {@code face} (the side the item enters by); false if refused. */
	public static boolean insert(TickWorld w, Pos p, Dir face, String id) {
		id = S.ns(id);
		BlockState s = w.get(p);
		MachineWorld m = MachineWorld.of(w);
		if (MachineWorld.isFurnace(s)) return m.furnace(w, p).insert(w, p, face, id);
		if (S.is(s, "crafter")) return m.crafter(w, p).insert(w, p, id);
		if (S.is(s, "composter")) return face == Dir.UP && Composter.insert(w, p, s, id);
		return false;
	}

	/** Puts up to {@code n} items into whatever inventory is at {@code p} (chest or machine); returns how many did not fit. */
	static int insertStack(TickWorld w, Pos p, Dir face, String id, int n) {
		if (w.containerAt(p) != null) return w.insertAll(p, id, n);
		if (!accepts(w, p)) return n;
		while (n > 0 && insert(w, p, face, id)) n--;
		return n;
	}

	static boolean hasInventory(TickWorld w, Pos p) { return w.containerAt(p) != null || accepts(w, p); }

	/** Takes one item out of the machine at {@code p} through its bottom face, the first one {@code fits} accepts; returns its id or null. */
	static String extractDown(TickWorld w, Pos p, Predicate<String> fits) {
		BlockState s = w.get(p);
		MachineWorld m = MachineWorld.of(w);
		if (MachineWorld.isFurnace(s)) return m.furnace(w, p).extractDown(w, p, fits);
		if (S.is(s, "crafter")) return m.crafter(w, p).extractAny(w, p, fits);
		if (S.is(s, "composter")) return Composter.extract(w, p, s, fits);
		return null;
	}

	static void comparators(TickWorld w, Pos p) { w.updateNeighbourForOutputSignal(p); }

	/** Comparator signal of slots (AbstractContainerMenu.getRedstoneSignalFromContainer). */
	static int signal(String[] ids, int[] counts) {
		float f = 0; boolean any = false;
		for (int i = 0; i < ids.length; i++) if (counts[i] > 0) { f += counts[i] / (float) Math.min(64, SimContainer.maxStack(ids[i])); any = true; }
		if (!any) return 0;
		f /= ids.length;
		return (int) Math.floor(f * 14.0F) + 1;
	}
}
