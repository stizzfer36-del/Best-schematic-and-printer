package blueprint.mod.core.machine.sim;


/**
 * AbstractMinecartContainer: a cart with an inventory that hoppers can fill and empty. Its slowdown depends on how
 * full it is: 0.98 + 0.001 x (15 - comparator signal) per tick (0.995 empty, 0.98 full), x0.95 in water.
 */
public abstract class ContainerMinecart extends Minecart {
	public final CartInventory inventory;

	protected ContainerMinecart(TickWorld w, double x, double y, double z, int slots) {
		super(w, x, y, z);
		inventory = new CartInventory(slots);
	}

	@Override protected void applyNaturalSlowdown() {
		float f = 0.98F + (15 - inventory.signal()) * 0.001F;
		if (inWater) f *= 0.95F;
		vx *= f; vy = 0; vz *= f;
	}

	@Override protected void destroy(TickWorld w, String source) {
		super.destroy(w, source);
		Pos p = blockPos();
		for (int i = 0; i < inventory.size(); i++) if (inventory.count(i) > 0) w.popResource(p, inventory.id(i), inventory.count(i));
		inventory.clear();
	}
}
