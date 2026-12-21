package blueprint.mod.core.plan;

import java.util.*;
import java.util.function.ToIntFunction;

/**
 * Fills the bag for the next part of a build: slot by slot in the order the blocks are placed, whole stacks, and nothing for a later section that would take room from an earlier one.
 * T is an item, or its id.
 */
public final class Delivery<T> {
	private final Map<T, Integer> cover, left = new HashMap<>(), need = new HashMap<>();
	private final LinkedHashMap<T, Integer> goal = new LinkedHashMap<>();
	private final ToIntFunction<T> stock, stack;
	private final boolean unknown;
	private int room, section = Integer.MIN_VALUE, whole = Integer.MIN_VALUE;
	private boolean open = true;

	/** bag: what is carried now. room: empty slots. stock: what the chests are known to hold. unknown: some chest was never opened, so there may be more. */
	public Delivery(Map<T, Integer> bag, int room, ToIntFunction<T> stock, boolean unknown, ToIntFunction<T> stack) {
		cover = new HashMap<>(bag);
		this.room = room;
		this.stock = stock;
		this.unknown = unknown;
		this.stack = stack;
	}
	/** Wants "want" of it in the bag, as long as "keep" slots stay empty. False when there is no room or no stock for all of it; the goal is then what can be had. */
	public boolean to(T i, int want, int keep) {
		while (cover.getOrDefault(i, 0) < want) {
			int have = left.computeIfAbsent(i, stock::applyAsInt), max = Math.max(1, stack.applyAsInt(i));
			if (room <= keep || have <= 0 && !unknown) {
				if (cover.getOrDefault(i, 0) > 0) goal.merge(i, cover.get(i), Math::max);
				return false;
			}
			room--;
			cover.merge(i, unknown ? max : Math.min(max, have), Integer::sum);
			left.put(i, have - max);
		}
		goal.merge(i, want, Math::max);
		return true;
	}
	/** The next blocks of the build: n more of it. number: of the section they belong to, counting up. */
	public boolean next(int number, T i, int n, int keep) {
		if (number != section) {
			if (open && section != Integer.MIN_VALUE) whole = section;
			section = number;
		}
		boolean ok = to(i, need.merge(i, n, Integer::sum), keep);
		if (!ok) open = false;
		return ok;
	}
	/** All that is needed so far, in the order of work. */
	public int needed(T i) { return need.getOrDefault(i, 0); }
	/** The number to have of each afterwards, the most urgent first. */
	public LinkedHashMap<T, Integer> goal() { return goal; }
	public Map<T, Integer> cover() { return cover; }
	public int room() { return room; }
	public void room(int n) { room = n; }
	/** The last section that can be built to the end with this load; the smallest int when not even the first can. */
	public int whole() { return open && section != Integer.MIN_VALUE ? section : whole; }
}
