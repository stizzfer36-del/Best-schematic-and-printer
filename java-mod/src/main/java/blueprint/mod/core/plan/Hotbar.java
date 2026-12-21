package blueprint.mod.core.plan;

import java.util.*;

/**
 * Which stacks belong in the nine quick slots for what comes next, so that the bag is opened as rarely as possible.
 * Each opening brings everything for the longest possible stretch of work; what is swapped out is what is needed last.
 */
public final class Hotbar {
	private Hotbar() {}
	public static final int BAR = 9;
	/** item null: empty. */
	public record Slot(String item, int count) { public static final Slot EMPTY = new Slot(null, 0); }
	/** From a place in the bag (9 and up) to a quick slot (0 to 8); what was there goes the other way. */
	public record Swap(int from, int to) {}
	/** swaps: all for one opening. covered: how many of the coming uses then work without another. reach: how many work right now, without any opening. */
	public record Plan(List<Swap> swaps, int covered, int reach) {}

	/**
	 * bag: the 36 places, the quick slots first. next: the coming uses in order, a tool or a block each. keep: what stays in the quick slots whatever comes (tools and food the player has there).
	 * lasting: what is not used up by using it. A use for which there is no stack at all is passed over.
	 */
	public static Plan plan(List<Slot> bag, List<String> next, Set<String> keep, Set<String> lasting) {
		int[] stop = {0};
		Set<Integer> stays = new HashSet<>();
		for (int i = 0; i < BAR; i++) if (at(bag, i).item() != null && keep.contains(at(bag, i).item())) stays.add(i);
		Set<Integer> chosen = stacks(bag, next, stays, lasting, stop);
		List<Integer> bring = new ArrayList<>(), out = new ArrayList<>();
		for (int i : chosen) if (i >= BAR) bring.add(i);
		for (int i = 0; i < BAR; i++) if (!chosen.contains(i) && !stays.contains(i)) out.add(i);
		Map<String, Integer> first = new HashMap<>();
		for (int i = stop[0]; i < next.size(); i++) first.putIfAbsent(next.get(i), i);
		out.sort(Comparator.comparingInt((Integer i) -> at(bag, i).item() == null ? Integer.MIN_VALUE : -first.getOrDefault(at(bag, i).item(), Integer.MAX_VALUE)).thenComparingInt(i -> i));
		List<Swap> swaps = new ArrayList<>();
		for (int i = 0; i < bring.size(); i++) swaps.add(new Swap(bring.get(i), out.get(i)));
		return new Plan(swaps, stop[0], reach(bag, next, lasting));
	}
	private static Slot at(List<Slot> bag, int i) { return i < bag.size() && bag.get(i) != null ? bag.get(i) : Slot.EMPTY; }

	/** The stacks that serve the longest run of coming uses with the slots there are; stop[0] becomes the length of that run. */
	private static Set<Integer> stacks(List<Slot> bag, List<String> next, Set<Integer> stays, Set<String> lasting, int[] stop) {
		Set<Integer> chosen = new LinkedHashSet<>();
		Map<String, Integer> left = new HashMap<>();
		int room = BAR - stays.size(), used = 0;
		for (stop[0] = 0; stop[0] < next.size(); stop[0]++) {
			String u = next.get(stop[0]);
			int n = left.getOrDefault(u, 0);
			if (n == 0) {
				int from = -1;
				for (int i = 0; i < bag.size() && from < 0; i++) if (u.equals(at(bag, i).item()) && !chosen.contains(i)) from = i;
				if (from < 0) continue; // none left anywhere: nothing the slots can help with
				if (!stays.contains(from) && used == room) return chosen;
				if (!stays.contains(from)) used++;
				chosen.add(from);
				n = lasting.contains(u) ? Integer.MAX_VALUE : at(bag, from).count();
			}
			left.put(u, n == Integer.MAX_VALUE ? n : n - 1);
		}
		return chosen;
	}
	/** Uses that work with the quick slots as they are. */
	static int reach(List<Slot> bag, List<String> next, Set<String> lasting) {
		Map<String, Integer> bar = new HashMap<>(), all = new HashMap<>();
		for (int i = 0; i < bag.size(); i++) {
			Slot s = at(bag, i);
			if (s.item() == null) continue;
			int n = lasting.contains(s.item()) ? 1 << 20 : s.count();
			all.merge(s.item(), n, Integer::sum);
			if (i < BAR) bar.merge(s.item(), n, Integer::sum);
		}
		for (int i = 0; i < next.size(); i++) {
			String u = next.get(i);
			if (all.getOrDefault(u, 0) <= 0) continue;
			if (bar.getOrDefault(u, 0) <= 0) return i;
			bar.merge(u, -1, Integer::sum);
			all.merge(u, -1, Integer::sum);
		}
		return next.size();
	}
	/** How often the bag is opened for all of this work when each opening is planned like this. */
	public static int openings(List<Slot> bag, List<String> next, Set<String> keep, Set<String> lasting) {
		List<Slot> now = new ArrayList<>(bag);
		while (now.size() < 36) now.add(Slot.EMPTY);
		int n = 0;
		List<String> rest = next;
		while (!rest.isEmpty()) {
			int go = reach(now, rest, lasting);
			for (String u : rest.subList(0, go)) take(now, u, lasting);
			rest = rest.subList(go, rest.size());
			if (rest.isEmpty()) break;
			Plan p = plan(now, rest, keep, lasting);
			if (p.swaps().isEmpty()) return Integer.MAX_VALUE; // every slot is kept: there is no room to work with
			for (Swap s : p.swaps()) Collections.swap(now, s.from(), s.to());
			n++;
		}
		return n;
	}
	private static void take(List<Slot> bag, String u, Set<String> lasting) {
		if (lasting.contains(u)) return;
		for (int i = 0; i < BAR; i++) {
			Slot s = at(bag, i);
			if (!u.equals(s.item())) continue;
			bag.set(i, s.count() <= 1 ? Slot.EMPTY : new Slot(u, s.count() - 1));
			return;
		}
	}
}
