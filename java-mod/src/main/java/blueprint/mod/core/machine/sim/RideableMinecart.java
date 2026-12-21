package blueprint.mod.core.machine.sim;


/** The plain minecart: picks up mobs it runs into while moving faster than 0.1 b/gt; a powered activator rail ejects them. */
public final class RideableMinecart extends Minecart {
	public RideableMinecart(TickWorld w, double x, double y, double z) { super(w, x, y, z); }
	@Override public String type() { return "minecraft:minecart"; }
	@Override protected String dropItem() { return "minecraft:minecart"; }
	@Override protected boolean canBeRidden() { return true; }
}
