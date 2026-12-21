package blueprint.mod.core.plan;

import blueprint.mod.core.Cell;
import java.util.*;

/** What comes along on a way that is walked anyway: drops beside it, and surplus for the chest at its end. */
public final class Haul {
	private Haul() {}
	public record Drop(Cell at, String item, int n) {}

	/** What the bag holds beyond what stays: need is wanted for work, own was the player's before, held is reserved by anybody. The largest of these counts, they are not added up. */
	public static Map<String, Integer> surplus(Map<String, Integer> bag, Map<String, Integer> need, Map<String, Integer> own, Reserve held) {
		Map<String, Integer> m = new TreeMap<>();
		bag.forEach((i, n) -> {
			int stays = Math.max(need.getOrDefault(i, 0), Math.max(own.getOrDefault(i, 0), held == null ? 0 : held.byOthers(null, i)));
			if (n > stays) m.put(i, n - stays);
		});
		return m;
	}

	/**
	 * The drops worth picking up between here and there, in walking order. room: how many more of an item fit in the bag; an item that is not in it is not wanted.
	 * detour: blocks that may be walked in all beyond the straight way. perStep: pieces that one more block of walking must bring.
	 */
	public static List<Drop> along(Cell from, Cell to, Collection<Drop> drops, Map<String, Integer> room, double detour, double perStep) {
		List<Drop> way = new ArrayList<>(), rest = new ArrayList<>(drops);
		Map<String, Integer> fits = new HashMap<>(room);
		while (true) {
			Drop best = null;
			int where = 0;
			double top = 0, costs = 0;
			for (Drop d : rest) {
				int n = Math.min(d.n(), fits.getOrDefault(d.item(), 0));
				if (n <= 0) continue;
				for (int i = 0; i <= way.size(); i++) {
					Cell a = i == 0 ? from : way.get(i - 1).at(), b = i == way.size() ? to : way.get(i).at();
					double more = Math.max(0, a.far(d.at()) + d.at().far(b) - a.far(b));
					if (more > detour || more * perStep > n) continue;
					double v = n / (more + 1);
					if (v > top) {
						top = v;
						best = d;
						where = i;
						costs = more;
					}
				}
			}
			if (best == null) return way;
			way.add(where, best);
			rest.remove(best);
			fits.merge(best.item(), -best.n(), Integer::sum);
			detour -= costs;
		}
	}
}
