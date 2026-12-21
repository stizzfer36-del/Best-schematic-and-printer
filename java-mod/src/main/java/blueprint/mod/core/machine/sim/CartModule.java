package blueprint.mod.core.machine.sim;


/**
 * Module entry point: registers the rail block behaviours once and installs the per-world minecart system.
 * Models Java Edition's default minecart physics (OldMinecartBehavior); the "Minecart Improvements" experiment
 * (NewMinecartBehavior, 1.21.2+) is not modelled. See SIMPLIFICATIONS.md in this folder.
 */
public final class CartModule {
	private CartModule() {}

	public static void registerBlocks() {
		BlockBehaviors.register("minecraft:rail", Rails.Plain::new);
		BlockBehaviors.register("minecraft:powered_rail", Rails.Powered::new);
		BlockBehaviors.register("minecraft:activator_rail", Rails.Powered::new);
		BlockBehaviors.register("minecraft:detector_rail", Rails.Detector::new);
	}

	public static void install(TickWorld w) { CartSystem.of(w).install(w); }

	/** Spawns a minecart entity of a Java entity id at a position (blueprint entities, commands); null for other ids. */
	public static Minecart spawn(TickWorld w, String id, double x, double y, double z) {
		String n = id.contains(":") ? id : "minecraft:" + id;
		Minecart c = switch (n) {
			case "minecraft:minecart" -> new RideableMinecart(w, x, y, z);
			case "minecraft:hopper_minecart" -> new HopperMinecart(w, x, y, z);
			case "minecraft:chest_minecart" -> new ChestMinecart(w, x, y, z);
			case "minecraft:tnt_minecart" -> new TntMinecart(w, x, y, z);
			case "minecraft:furnace_minecart" -> new FurnaceMinecart(w, x, y, z);
			default -> null;
		};
		return c;
	}

	/** The minecart an entity rides, or null (mob module: skip own movement while riding). */
	public static Minecart vehicleOf(TickWorld w, Entity e) { return CartSystem.of(w).vehicleOf(e); }
}
