package blueprint.mod.core.machine.sim;

/**
 * A block with an inventory (chest, barrel, shulker box); comparators read its fill level (mechanic comparator).
 */
public class ContainerBlock extends Basic {
	ContainerBlock(String n, Basic.Props p) { super(n, p); }

	@Override public boolean hasComparatorOutput(BlockState s) { return true; }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) {
		return SimContainer.signal(w.partsAt(pos));
	}

	/** HopperBlock: disabled ("enabled=false") while it receives redstone power (mechanic hopper); HopperTicker moves items. */
	static final class Hopper extends ContainerBlock {
		Hopper(String n, Basic.Props p) { super(n, p); }
		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) { if (!old.name().equals(s.name())) check(w, pos, s); }
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) { check(w, pos, s); }
		private void check(TickWorld w, Pos pos, BlockState s) {
			boolean enabled = !w.hasNeighborSignal(pos);
			if (enabled != S.bool(s, "enabled", true)) w.setBlock(pos, S.with(s, "enabled", enabled), TickWorld.UPDATE_CLIENTS);
		}
	}

	/**
	 * DropperBlock (dispensers are treated as droppers): 4 gt after a rising edge (quasi-connected, like pistons) it moves
	 * one item from a random non-empty slot into the container it faces, or throws it out as an item entity.
	 * Mechanics dropper, quasi_connectivity.
	 */
	static final class Dropper extends ContainerBlock {
		Dropper(String n, Basic.Props p) { super(n, p); }

		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			boolean powered = w.hasNeighborSignal(pos) || w.hasNeighborSignal(pos.up());
			boolean triggered = S.bool(s, "triggered");
			if (powered && !triggered) {
				w.scheduleTick(pos, s.name(), 4);
				w.setBlock(pos, S.with(s, "triggered", true), TickWorld.UPDATE_CLIENTS);
			} else if (!powered && triggered) {
				w.setBlock(pos, S.with(s, "triggered", false), TickWorld.UPDATE_CLIENTS);
			}
		}

		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			SimContainer c = w.containerAt(pos);
			if (c == null) return;
			int slot = -1, seen = 1;
			for (int k = 0; k < c.size(); k++) if (c.counts[k] > 0 && w.random.nextInt(seen++) == 0) slot = k;
			if (slot < 0) return;
			Dir facing = S.facing(s);
			Pos front = pos.offset(facing);
			String id = c.ids[slot];
			if (w.containerAt(front) != null) {
				boolean empty = w.containerAt(front).isEmpty();
				if (w.insertAt(front, id)) { w.filled(front, empty); c.removeOne(slot); w.event(SimEvent.Type.DISPENSED, pos, "1x " + id + " into " + front); }
				return;
			}
			// furnaces, crafters and composters keep their slots in the machine module (sided inventories)
			if (MachineIO.accepts(w, front)) {
				if (MachineIO.insert(w, front, facing.opposite(), id)) {
					c.removeOne(slot); w.event(SimEvent.Type.DISPENSED, pos, "1x " + id + " into " + front);
				}
				return;
			}
			c.removeOne(slot);
			double x = pos.x() + 0.5 + 0.7 * facing.dx, y = pos.y() + 0.5 + 0.7 * facing.dy, z = pos.z() + 0.5 + 0.7 * facing.dz;
			y -= facing.dy != 0 ? 0.125 : 0.15625;
			double speed = w.random.nextDouble() * 0.1 + 0.2;
			ItemEntity e = w.spawnItem(id, 1, x, y, z,
					facing.dx * speed + w.random.nextGaussian() * 0.0172275 * 6, 0.2 + w.random.nextGaussian() * 0.0172275 * 6,
					facing.dz * speed + w.random.nextGaussian() * 0.0172275 * 6);
			e.pickupDelay = 10;
			w.event(SimEvent.Type.DISPENSED, pos, "1x " + id + " thrown " + facing.id());
		}
	}
}
