package blueprint.mod.core.machine.sim;


/** Minecart with Chest: a 27-slot container on wheels. Hoppers fill it (hopper pointing into it) and empty it (hopper under the rail). */
public final class ChestMinecart extends ContainerMinecart {
	public ChestMinecart(TickWorld w, double x, double y, double z) { super(w, x, y, z, 27); }
	@Override public String type() { return "minecraft:chest_minecart"; }
	@Override protected String dropItem() { return "minecraft:chest_minecart"; }
}
