package blueprint.mod;

import blueprint.mod.core.plan.Pressure;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;

/** How long the bag still holds for what is being done now, from what the work has brought so far (core Pressure). Knows nothing at first: then the old rules decide. */
final class Filling {
	private final Printer.Job j;
	private final Pressure.Flow blocks = new Pressure.Flow(24, 96), seconds = new Pressure.Flow(30, 180);
	private int chests; private long thrown = -9999;
	/** The chests at home took nothing: no more trips for that. */ private boolean shut, came;
	Filling(Printer.Job j) { this.j = j; }

	private Map<String, Integer> counts() {
		Map<String, Integer> m = new HashMap<>();
		for (ItemStack s : j.bag()) if (!s.isEmpty()) m.merge(Recall.id(s.getItem()), s.getCount(), Integer::sum);
		return m;
	}
	private List<Pressure.Stack> stacks() {
		List<Pressure.Stack> l = new ArrayList<>();
		for (ItemStack s : j.bag()) if (!s.isEmpty()) l.add(new Pressure.Stack(Recall.id(s.getItem()), s.getCount(), s.getMaxStackSize()));
		return l;
	}
	private static int most(String id) { return new ItemStack(BlueprintAccounting.item(id)).getMaxStackSize(); }
	private int empty() { return (int) j.bag().stream().filter(ItemStack::isEmpty).count(); }
	/** Something else than the work changed the bag. */
	private void changed() { blocks.skip(); seconds.skip(); }
	private void look(Pressure.Flow f, double done) {
		int c = j.pr().chestsOpened;
		if (c != chests) { chests = c; changed(); }
		f.look(counts(), done);
	}
	private double lasts(Pressure.Flow f, Predicate<String> counts, double tools) {
		Map<String, Double> each = f.each();
		if (each == null) return Double.NaN;
		each.keySet().removeIf(counts.negate());
		return Pressure.lasts(stacks(), empty(), each, Filling::most, tools);
	}

	// ---- under ground, by blocks ----
	/** Blocks it breaks at most before it asks again. */ private static final int NEXT = 12;
	/** Time to throw out rock and join stacks? Before the next blocks do not fit, and not while they do: the bag is opened less often. */
	boolean tight(int broken, int tools) {
		look(blocks, broken);
		int free = empty();
		double n = lasts(blocks, i -> true, tools);
		if (Double.isNaN(n)) return free < 2;
		if (free >= 2 && j.age - thrown < 400) return false; // it was made as empty as it gets
		return free == 0 || n < NEXT;
	}
	/** Down there now: what came into the bag before was not mined. */
	void begin() { blocks.forget(); }
	/** Rock was thrown out. */
	void thrown() { thrown = j.age; changed(); }
	/** What it is down there for will not all fit any more, rock not counted. */
	boolean over(Collection<Item> rock) {
		Set<String> no = new HashSet<>();
		for (Item i : rock) no.add(Recall.id(i));
		return lasts(blocks, i -> !no.contains(i), Double.POSITIVE_INFINITY) < NEXT;
	}

	// ---- on the surface, by time ----
	/** Will the bag be full before so many seconds of this work are over? No when it is not known. */
	boolean before(double s) { return lasts(seconds, i -> true, Double.POSITIVE_INFINITY) < s; }
	/** Reason to take the drops home now, while there is still room for what lies on the way: only when the chests there take something. hold: stays in the bag. */
	String goHome(BlockPos home, double next, Set<Item> hold) {
		look(seconds, j.age / 20.0);
		came = !shut && before(next) && j.supply.takes(home, 24, hold);
		return came ? "the bag is nearly full" : null;
	}
	/** At home, before it goes out again: put away what would fill the bag on the next round. */
	boolean unload(Set<Item> hold) {
		boolean full = came || before(180);
		came = false;
		if (shut || !full) return false;
		if (j.supply.dropOff(24, hold)) return true;
		shut = true;
		return false;
	}

	/** Do all these drops go into the bag? */
	boolean fits(Map<String, Double> drops) { return Pressure.fits(stacks(), empty(), drops, Filling::most); }
}
