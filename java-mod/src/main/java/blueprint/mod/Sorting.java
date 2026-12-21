package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Fetches;
import blueprint.mod.core.plan.Rebalance;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Carries what is fetched often from far marked chests into nearer ones, when that saves more walking than it costs (Rebalance). Only marked chests, and nothing that a job or a plan holds. */
final class Sorting {
	/** The last trips to the chests of this world. */
	static final Mind.Local<Fetches> book = new Mind.Local<>("fetches.json", Fetches::load, Fetches::save);
	/** Chests further from the character than this are left alone. */
	private static final int REACH = 64;
	/** By itself only when it saves clearly more than it costs, and enough to be worth starting for. */
	private static final double MARGIN = 1.5, WORTH = 30;
	private static final String FINE = "the chests are fine as they are: no move would save more walking than it costs";
	/** The newest trip when the chests were last looked at by themselves. */
	private static long lookedAt;
	private Sorting() {}

	/** After a trip: what came from the chests. */
	static void fetched(BlockPos work, Map<Item, Integer> got) {
		if (work == null) return;
		Map<String, Integer> m = new LinkedHashMap<>();
		got.forEach((i, n) -> m.put(BlueprintAccounting.id(i), n));
		book.get().add(Survival.cell(work), m, System.currentTimeMillis());
	}
	/** The queue has nothing else to do. Game thread. */
	static void idle() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || !mc.player.isAlive() || !mc.player.onGround() || mc.player.isCreative() || !BlueprintMod.permission.allowed()) return;
		List<Fetches.Trip> trips = book.get().recent(System.currentTimeMillis());
		if (BlueprintMod.printer.supplies.size() < 2 || trips.size() < Rebalance.OFTEN || trips.getLast().at == lookedAt) return; // nothing was fetched since the last look: the answer would be the same
		lookedAt = trips.getLast().at;
		start(false);
	}
	/** asked: by the player, who also gets an answer when there is nothing to do. */
	static boolean start(boolean asked) {
		return BlueprintMod.printer.errand(null, j -> {
			j.shopping = false;
			j.caring = false;
			j.home = j.feet();
			String end = run(j, asked);
			j.later(() -> {
				if (asked) MenuScreen.say(List.of(end));
				if (asked || !end.equals(FINE)) CommandInbox.log("supply: " + end);
			});
			return end;
		});
	}

	private static String run(Printer.Job j, boolean asked) {
		long now = System.currentTimeMillis();
		int bag = j.supply.free() - 1; // one slot stays free
		if (bag < 1) return "no room in the backpack to carry anything";
		Set<BlockPos> marks = BlueprintMod.printer.supplies, had = new HashSet<>();
		List<Rebalance.Chest> chests = new ArrayList<>();
		for (BlockPos c : List.copyOf(marks)) {
			if (!j.level.hasChunkAt(c) || c.distManhattan(j.feet()) > REACH || !Supply.chest(j.level.getBlockState(c))) continue;
			if (!asked && Tasks.radius > 0 && Tasks.home != null && Tasks.dist(Tasks.home, c) > Tasks.radius) continue;
			BlockPos half = Supply.half(c, j.level.getBlockState(c));
			Map<String, Integer> in = Supply.book().in(Survival.cell(c));
			if (in == null || had.contains(half)) continue; // never opened: nobody knows what is in it or how full it is
			had.add(c);
			had.add(half);
			chests.add(new Rebalance.Chest(Survival.cell(c), in, half.equals(c) ? 27 : 54));
		}
		List<Fetches.Trip> trips = book.get().recent(now);
		Set<String> held = new HashSet<>();
		for (Fetches.Trip t : trips) for (String i : t.got.keySet()) if (held(i)) held.add(i);
		Rebalance.Plan plan = Rebalance.plan(Survival.cell(j.feet()), chests, trips, held, Sorting::stack, bag, asked ? 1 : MARGIN, now, j::breathe);
		if (plan.moves().isEmpty() || !asked && plan.saves() - plan.costs() < WORTH) return FINE;
		Mind.Run run = Mind.begin("sort chests", "", j.age);
		int moved = 0;
		Set<Cell> bad = new HashSet<>();
		try {
			for (Rebalance.Move m : plan.moves()) if (!bad.contains(m.from()) && !bad.contains(m.to())) moved += carry(j, m, bad);
			j.supply.back();
		} finally { run.end(moved > 0, moved, 0, j.age); }
		if (moved == 0) return "nothing could be moved between the chests" + j.supply.note();
		return moved + " pieces are nearer to the work now, about " + Math.round(plan.saves()) + " s less walking on the coming trips for " + Math.round(plan.costs()) + " s of carrying";
	}
	private static boolean held(String i) { return Mind.reserve.byOthers(null, i) > 0; }
	private static int stack(String id) {
		Item i = BlueprintAccounting.item(id);
		return i == null || i == Items.AIR ? 1 : new ItemStack(i).getMaxStackSize();
	}
	/** One move, in as many rounds as the backpack needs. What does not fit in goes back to where it was. Returns the pieces that arrived. */
	private static int carry(Printer.Job j, Rebalance.Move m, Set<Cell> bad) {
		BlockPos from = Survival.pos(m.from()), to = Survival.pos(m.to());
		Map<Item, Integer> left = new LinkedHashMap<>();
		m.items().forEach((id, n) -> {
			Item i = BlueprintAccounting.item(id);
			if (i != null && i != Items.AIR && !held(id)) left.put(i, n);
		});
		int moved = 0;
		while (!left.isEmpty()) {
			Map<Item, Integer> own = new HashMap<>();
			for (Item i : left.keySet()) own.put(i, j.count(i));
			j.say("sort", "from the chest at " + from.toShortString() + " to the one at " + to.toShortString() + ", nearer to the work");
			Map<Item, Integer> got = j.supply.take(from, left, 1);
			if (got.isEmpty()) {
				if (moved == 0) bad.add(m.from());
				break;
			}
			boolean more = j.supply.free() <= 1; // else all there was is out
			Map<Item, Integer> stays = new LinkedHashMap<>();
			for (Item i : got.keySet()) stays.put(i, own.get(i));
			moved += j.supply.stow(to, stays);
			if (j.supply.over(stays)) {
				bad.add(m.to());
				j.supply.stow(from, stays);
				if (j.supply.over(stays)) j.supply.store(stays);
				break;
			}
			got.forEach((i, n) -> left.computeIfPresent(i, (k, was) -> was > n ? was - n : null));
			if (!more) break;
		}
		return moved;
	}
}
