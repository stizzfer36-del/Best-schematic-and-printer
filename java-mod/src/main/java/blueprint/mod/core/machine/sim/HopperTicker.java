package blueprint.mod.core.machine.sim;

/**
 * Java's HopperBlockEntity.pushItemsTick: the cooldown counts down every tick; when it reaches 0 and the hopper is enabled (not powered)
 * it first pushes one item into what it faces, then pulls one item out of what is above it, or picks up item entities in the space above
 * (unless a full solid block covers it). Any success sets an 8 gt cooldown, which gives the 2.5 items/s rate. Moving into an empty hopper
 * gives that hopper a 7-8 gt cooldown. "What" is a container block, a furnace, crafter or composter, or else a container minecart in that cell.
 */
final class HopperTicker implements TickWorld.Ticker {
	final Pos pos;
	int cooldown = -1;
	long tickedGameTime;
	boolean removed;

	HopperTicker(Pos pos) { this.pos = pos; }

	@Override public boolean isRemoved() { return removed; }

	@Override public void tick(TickWorld w) {
		cooldown--;
		tickedGameTime = w.gameTime();
		if (cooldown > 0) return;
		cooldown = 0;
		BlockState s = w.get(pos);
		SimContainer self = w.containerAt(pos);
		if (self == null || !S.bool(s, "enabled", true)) return;
		boolean moved = false;
		if (!self.isEmpty()) moved = eject(w, s, self);
		if (!self.isFull()) moved |= suck(w, self);
		if (moved) cooldown = 8;
	}

	private boolean eject(TickWorld w, BlockState s, SimContainer self) {
		Dir facing = S.dir(s, "facing", Dir.DOWN);
		Pos target = pos.offset(facing);
		boolean block = w.containerAt(target) != null, machine = !block && MachineIO.accepts(w, target);
		ContainerMinecart cart = block || machine ? null : CartSystem.of(w).containerCartAt(w, target, null);
		if (!block && !machine && cart == null) return false;
		HopperTicker next = w.hopperAt(target);
		boolean wasEmpty = next != null && w.containerAt(target).isEmpty();
		for (int i = 0; i < self.size(); i++) {
			if (self.counts[i] == 0) continue;
			String id = self.ids[i];
			boolean ok = block ? w.insertAt(target, id) : machine ? MachineIO.insert(w, target, facing.opposite(), id) : cart.inventory.add(id, 1) == 0;
			if (!ok) continue;
			self.removeOne(i);
			if (wasEmpty && next.cooldown <= 8) next.cooldown = 8 - (next.tickedGameTime >= tickedGameTime ? 1 : 0);
			if (cart != null) CartSystem.of(w).hopperPushedIntoCarts++;
			w.event(SimEvent.Type.ITEM_TRANSFERRED, target, "1x " + id + " from hopper " + pos + (cart == null ? "" : " into " + cart.type()));
			return true;
		}
		return false;
	}

	private boolean suck(TickWorld w, SimContainer self) {
		Pos above = pos.up();
		if (w.containerAt(above) != null) {
			String id = w.takeAt(above, self::fits);
			if (id == null) return false;
			self.insertOne(id);
			w.event(SimEvent.Type.ITEM_TRANSFERRED, pos, "1x " + id + " from " + above);
			return true;
		}
		if (MachineIO.accepts(w, above)) {
			String id = MachineIO.extractDown(w, above, self::fits);
			if (id == null) return false;
			self.insertOne(id);
			w.event(SimEvent.Type.ITEM_TRANSFERRED, pos, "1x " + id + " from " + above);
			return true;
		}
		ContainerMinecart cart = CartSystem.of(w).containerCartAt(w, above, null);
		if (cart != null) {
			String id = cart.inventory.takeOne(self::fits);
			if (id == null) return false;
			self.insertOne(id);
			CartSystem.of(w).hopperPulledFromCarts++;
			w.event(SimEvent.Type.ITEM_TRANSFERRED, pos, "1x " + id + " from " + cart.type() + " into hopper " + pos);
			return true;
		}
		BlockState a = w.get(above);
		double[] c = w.behavior(a).collisionY(a);
		if (c != null && c[0] <= 0 && c[1] >= 1) return false; // a full block covers the hopper
		double[] area = {pos.x(), pos.y() + 11 / 16.0, pos.z(), pos.x() + 1, pos.y() + 2, pos.z() + 1};
		boolean any = false;
		for (ItemEntity e : w.itemsNear(pos)) {
			if (e.removed || !Collide.overlaps(e.box(), area)) continue;
			int before = e.count, left = self.add(e.item, e.count);
			if (left < before) {
				any = true;
				w.event(SimEvent.Type.ITEM_COLLECTED, pos, (before - left) + "x " + e.item);
				if (left == 0) e.removed = true; else e.count = left;
			}
			if (left == 0 || self.isFull()) break; // HopperBlockEntity.suckInItems stops at the first stack that went in whole
		}
		return any;
	}
}
