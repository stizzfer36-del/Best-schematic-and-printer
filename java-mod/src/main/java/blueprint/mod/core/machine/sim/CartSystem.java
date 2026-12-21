package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Per-world minecart bookkeeping: the list of carts (for detector rails and cart-cart pushes), who rides what, a log
 * of TNT minecart blasts.
 */
public final class CartSystem {
	public record Blast(long tick, double x, double y, double z, float power) {}

	private final List<Minecart> carts = new ArrayList<>();
	private final Map<Entity, Minecart> vehicles = new IdentityHashMap<>();
	/** TNT minecart explosions, in order. */
	public final List<Blast> explosions = new ArrayList<>();
	/** Items moved by hoppers out of carts / into carts since the world started. */
	public long hopperPulledFromCarts, hopperPushedIntoCarts;

	public static CartSystem of(TickWorld w) { return w.attachment("cart.system", CartSystem::new); }

	void install(TickWorld w) {
		w.addSystem(new WorldSystem() {
			public When phase() { return When.END; }
			public void tick(TickWorld ww) { carts.removeIf(c -> c.removed); vehicles.values().removeIf(c -> c.removed); }
		});
	}

	void register(Minecart c) { carts.add(c); }
	public List<Minecart> carts() { return Collections.unmodifiableList(carts); }

	/** Carts whose box overlaps {@code area} ({minX,minY,minZ,maxX,maxY,maxZ}). */
	public List<Minecart> cartsIn(double[] area) {
		List<Minecart> l = new ArrayList<>();
		for (Minecart c : carts) if (!c.removed && Collide.overlaps(c.box(), area)) l.add(c);
		return l;
	}

	List<Entity> entitiesIn(TickWorld w, double[] area, Entity except) {
		List<Entity> l = new ArrayList<>();
		for (Entity e : w.entities()) if (e != except && !e.removed && Collide.overlaps(e.box(), area)) l.add(e);
		return l;
	}

	/** Container carts in the cell {@code p} (Java picks one at random when there are several). */
	ContainerMinecart containerCartAt(TickWorld w, Pos p, Minecart except) {
		double[] cell = {p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1};
		List<ContainerMinecart> l = new ArrayList<>();
		for (Minecart c : carts) if (c != except && !c.removed && c instanceof ContainerMinecart cc && Collide.overlaps(c.box(), cell)) l.add(cc);
		if (l.isEmpty()) return null;
		return l.size() == 1 ? l.get(0) : l.get(w.random().nextInt(l.size()));
	}

	// ------------------------------------------------------------------------------------------- riding

	private static final Set<String> NO_RIDE = Set.of("minecraft:player", "minecraft:iron_golem", "minecraft:tnt", "minecraft:falling_block",
			"minecraft:item", "minecraft:experience_orb", "minecraft:arrow", "minecraft:spectral_arrow", "minecraft:trident", "minecraft:snowball",
			"minecraft:egg", "minecraft:ender_pearl", "minecraft:fireball", "minecraft:small_fireball", "minecraft:wither_skull", "minecraft:armor_stand",
			"minecraft:item_frame", "minecraft:glow_item_frame", "minecraft:painting", "minecraft:end_crystal", "minecraft:lightning_bolt",
			"minecraft:area_effect_cloud", "minecraft:ender_dragon", "minecraft:wither", "minecraft:boat", "minecraft:chest_boat", "minecraft:potion",
			"minecraft:experience_bottle", "minecraft:firework_rocket", "minecraft:fishing_bobber", "minecraft:llama_spit", "minecraft:shulker_bullet",
			"minecraft:evoker_fangs", "minecraft:eye_of_ender", "minecraft:leash_knot", "minecraft:marker", "minecraft:interaction", "minecraft:block_display",
			"minecraft:item_display", "minecraft:text_display", "minecraft:wind_charge", "minecraft:breeze_wind_charge", "minecraft:ominous_item_spawner");

	boolean canRide(Entity e) { return !(e instanceof Minecart) && !NO_RIDE.contains(e.type()) && !e.type().endsWith("_boat") && !e.type().endsWith("_raft"); }
	void mount(Entity e, Minecart c) { vehicles.put(e, c); }
	void dismount(Entity e) { vehicles.remove(e); }
	/** The cart an entity rides, or null. */
	public Minecart vehicleOf(Entity e) { Minecart c = vehicles.get(e); return c == null || c.removed ? null : c; }

	/** Puts {@code e} into the rideable cart (as a player or a lead would); returns false if it is taken. */
	public boolean ride(Entity e, RideableMinecart c) {
		if (c.isVehicle() || vehicleOf(e) != null) return false;
		c.passenger = e; mount(e, c);
		return true;
	}
}
