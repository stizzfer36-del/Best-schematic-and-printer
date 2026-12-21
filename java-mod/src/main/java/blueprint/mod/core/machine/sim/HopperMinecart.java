package blueprint.mod.core.machine.sim;


/**
 * Minecart with Hopper (Java's MinecartHopper), 5 slots. After moving, every tick while enabled it makes at most one
 * transfer, with no cooldown (mechanic hopper_minecart: 20 items/s): pull one item from the container whose cell
 * holds the point 1.5 above its bottom centre (block container first, else a container cart there); else take item
 * entities touching the hopper suction box (x-0.5..x+0.5, y+0.6875..y+2, z-0.5..z+0.5, which reaches items lying on
 * the block above the track, through it); else item entities touching its own box grown 0.25 sideways. A whole
 * item entity has to fit to count as the tick's transfer (HopperBlockEntity.addItem). Never pushes items out; a
 * powered activator rail disables it, an unpowered one enables it again.
 */
public final class HopperMinecart extends ContainerMinecart {
	public boolean enabled = true;
	/** Items taken from item entities and containers since spawn. */
	public long collected;

	public HopperMinecart(TickWorld w, double x, double y, double z) { super(w, x, y, z, 5); }
	@Override public String type() { return "minecraft:hopper_minecart"; }
	@Override protected String dropItem() { return "minecraft:hopper_minecart"; }

	@Override protected void activate(TickWorld w, boolean powered) {
		if (powered == enabled) {
			enabled = !powered;
			w.event(SimEvent.Type.COMPONENT_CHANGED, blockPos(), "hopper_minecart " + (enabled ? "unlocked" : "locked"));
		}
	}

	@Override protected void afterTick(TickWorld w) {
		if (!removed && enabled) suckInItems(w);
	}

	boolean suckInItems(TickWorld w) {
		Pos above = new Pos((int) Math.floor(x), (int) Math.floor(y + 0.5 + 1.0), (int) Math.floor(z));
		SimContainer block = w.containerAt(above);
		if (block != null) {
			String id = w.takeAt(above, this::canFit);
			return id != null && took(w, id, above);
		}
		if (MachineIO.accepts(w, above)) {
			String id = MachineIO.extractDown(w, above, this::canFit);
			return id != null && took(w, id, above);
		}
		ContainerMinecart cart = CartSystem.of(w).containerCartAt(w, above, this);
		if (cart != null) {
			String id = cart.inventory.takeOne(this::canFit);
			if (id != null) { inventory.add(id, 1); collected++; return true; }
			return false;
		}
		double[] suck = {x - 0.5, y + 11 / 16.0, z - 0.5, x + 0.5, y + 2.0, z + 0.5};
		if (takeItems(w, suck)) return true;
		double[] own = box();
		own[0] -= 0.25; own[2] -= 0.25; own[3] += 0.25; own[5] += 0.25;
		return takeItems(w, own);
	}

	private boolean took(TickWorld w, String id, Pos from) {
		inventory.add(id, 1); collected++;
		w.event(SimEvent.Type.ITEM_TRANSFERRED, blockPos(), "1x " + id + " from " + from + " into hopper_minecart");
		return true;
	}

	private boolean canFit(String id) {
		for (int i = 0; i < inventory.size(); i++) {
			if (inventory.count(i) == 0) return true;
			if (inventory.id(i).equals(CartInventory.norm(id)) && inventory.count(i) < SimContainer.maxStack(id)) return true;
		}
		return false;
	}

	private boolean takeItems(TickWorld w, double[] area) {
		for (ItemEntity e : w.items()) {
			if (e.removed) continue;
			double[] b = {e.x - ItemEntity.SIZE / 2, e.y, e.z - ItemEntity.SIZE / 2, e.x + ItemEntity.SIZE / 2, e.y + ItemEntity.SIZE, e.z + ItemEntity.SIZE / 2};
			if (!Collide.overlaps(b, area)) continue;
			int before = e.count, left = inventory.add(e.item, e.count);
			if (left < before) {
				collected += before - left;
				w.event(SimEvent.Type.ITEM_COLLECTED, blockPos(), (before - left) + "x " + e.item + " by hopper_minecart");
			}
			if (left == 0) { e.count = 0; e.removed = true; return true; }
			e.count = left;
		}
		return false;
	}

}
