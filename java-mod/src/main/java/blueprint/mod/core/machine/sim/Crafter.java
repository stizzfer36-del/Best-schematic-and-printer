package blueprint.mod.core.machine.sim;


import java.util.function.Predicate;

/**
 * Crafter (Java 1.21, CrafterBlock / CrafterBlockEntity; mechanic crafter). A rising redstone edge (not
 * quasi-connected) sets triggered=true and schedules a tick 4 gt later; that tick crafts once from the 3x3 grid
 * (recipes.json, matched shapelessly by counts), takes one item from every filled slot and ejects the result from the
 * front: into the inventory it faces if there is one, else thrown as an item. Remainders (buckets, bottles) are
 * ejected after it. crafting=true for 6 gt after a craft; it is only visual and does not block the next craft, so the
 * fastest rate is one craft per 4 gt (a pending scheduled tick swallows extra pulses). Comparators read the number of
 * slots that are disabled or hold an item.
 */
public final class Crafter extends MachineBlock {
	Crafter(String id) { super(id); }

	/** One crafter's block entity. */
	public static final class State {
		final String[] ids = new String[9];
		final int[] counts = new int[9];
		final boolean[] disabled = new boolean[9];
		int craftingTicks;
		/** Successful crafts since the crafter was created. */
		public long crafts;

		public String id(int slot) { return ids[slot]; }
		public int count(int slot) { return counts[slot]; }
		public boolean disabled(int slot) { return disabled[slot]; }
		public void setDisabled(TickWorld w, Pos p, int slot, boolean d) { if (counts[slot] == 0) disabled[slot] = d; MachineIO.comparators(w, p); }
		public void set(TickWorld w, Pos p, int slot, String id, int count) {
			ids[slot] = count > 0 ? S.ns(id) : null; counts[slot] = Math.max(0, count); MachineIO.comparators(w, p);
		}

		/** CrafterBlockEntity.canPlaceItem: enabled slot, not full, and no later enabled slot is empty or holds fewer of this item. */
		boolean canPlace(int slot, String id) {
			if (disabled[slot]) return false;
			int c = counts[slot];
			if (c > 0 && c >= SimContainer.maxStack(ids[slot])) return false;
			if (c == 0) return true;
			for (int i = slot + 1; i < 9; i++) {
				if (disabled[i]) continue;
				if (counts[i] == 0 || counts[i] < c && ids[i].equals(ids[slot])) return false;
			}
			return true;
		}

		/** HopperBlockEntity.addItem into a plain container: the first slot (in order) that takes the item. */
		boolean insert(TickWorld w, Pos p, String id) {
			for (int i = 0; i < 9; i++) {
				if (!canPlace(i, id)) continue;
				if (counts[i] == 0) { ids[i] = id; counts[i] = 1; MachineIO.comparators(w, p); return true; }
				if (ids[i].equals(id) && counts[i] < SimContainer.maxStack(id)) { counts[i]++; MachineIO.comparators(w, p); return true; }
			}
			return false;
		}

		String extractAny(TickWorld w, Pos p, Predicate<String> fits) {
			for (int i = 0; i < 9; i++) {
				if (counts[i] == 0 || !fits.test(ids[i])) continue;
				String id = ids[i];
				if (--counts[i] == 0) ids[i] = null;
				MachineIO.comparators(w, p);
				return id;
			}
			return null;
		}

		int signal() { int n = 0; for (int i = 0; i < 9; i++) if (disabled[i] || counts[i] > 0) n++; return n; }
	}

	static Dir front(BlockState s) {
		String o = s.get("orientation");
		if (o == null) return Dir.NORTH;
		try { return Dir.byId(o.substring(0, o.indexOf('_'))); } catch (RuntimeException e) { return Dir.NORTH; }
	}

	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
		boolean powered = w.hasNeighborSignal(pos);
		boolean triggered = S.bool(s, "triggered");
		if (powered && !triggered) {
			w.scheduleTick(pos, s.name(), 4);
			w.setBlock(pos, S.with(s, "triggered", true), TickWorld.UPDATE_CLIENTS);
		} else if (!powered && triggered) {
			w.setBlock(pos, S.with(s, "triggered", false), TickWorld.UPDATE_CLIENTS);
		}
	}

	/** CrafterBlock.dispenseFrom. */
	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		State c = MachineWorld.of(w).crafter(w, pos);
		if (c == null) return;
		MachineRecipes.Crafting r = MachineRecipes.get().craft(c.ids);
		if (r == null) { w.event(SimEvent.Type.OTHER, pos, "crafter failed: no recipe"); return; }
		c.craftingTicks = 6;
		w.setBlock(pos, S.with(s, "crafting", true), TickWorld.UPDATE_CLIENTS);
		Dir front = front(s);
		dispense(w, pos, front, r.out(), r.count());
		for (int i = 0; i < 9; i++) if (c.counts[i] > 0) {
			String rem = MachineRecipes.remainder(c.ids[i]);
			if (rem != null) dispense(w, pos, front, rem, 1);
		}
		for (int i = 0; i < 9; i++) if (c.counts[i] > 0 && --c.counts[i] == 0) c.ids[i] = null;
		c.crafts++;
		MachineIO.comparators(w, pos);
		w.event(SimEvent.Type.CRAFTED, pos, r.count() + "x " + r.out());
	}

	/** CrafterBlock.dispenseItem: into the inventory in front, the rest thrown out of the front face. */
	static void dispense(TickWorld w, Pos pos, Dir front, String id, int n) {
		Pos target = pos.offset(front);
		if (MachineIO.hasInventory(w, target)) {
			n = MachineIO.insertStack(w, target, front.opposite(), id, n);
			if (n == 0) return;
		}
		double x = pos.x() + 0.5 + 0.7 * front.dx, y = pos.y() + 0.5 + 0.7 * front.dy, z = pos.z() + 0.5 + 0.7 * front.dz;
		y -= front.dy != 0 ? 0.125 : 0.15625;
		double speed = w.random().nextDouble() * 0.1 + 0.2;
		ItemEntity e = w.spawnItem(id, n, x, y, z,
				front.dx * speed + w.random().nextGaussian() * 0.0172275 * 6, 0.2 + w.random().nextGaussian() * 0.0172275 * 6,
				front.dz * speed + w.random().nextGaussian() * 0.0172275 * 6);
		e.pickupDelay = 10;
	}

	static void serverTick(TickWorld w, Pos pos, State c) {
		if (c.craftingTicks <= 0) return;
		if (--c.craftingTicks == 0) {
			BlockState s = w.get(pos);
			if (S.bool(s, "crafting")) w.setBlock(pos, S.with(s, "crafting", false), TickWorld.UPDATE_ALL);
		}
	}

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) { MachineWorld.of(w).track(pos, s); }
	@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
		if (repl.name().equals(s.name())) return;
		State c = MachineWorld.of(w).crafters.remove(pos);
		if (c != null && !moved) for (int i = 0; i < 9; i++) if (c.counts[i] > 0) w.popResource(pos, c.ids[i], c.counts[i]);
	}
	@Override public boolean hasComparatorOutput(BlockState s) { return true; }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { State c = MachineWorld.of(w).crafter(w, pos); return c == null ? 0 : c.signal(); }
}
