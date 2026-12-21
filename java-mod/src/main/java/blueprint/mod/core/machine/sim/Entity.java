package blueprint.mod.core.machine.sim;


/**
 * Base for every non-item entity the simulator ticks (mobs, primed TNT, minecarts, villagers, golems...): position,
 * velocity, a box, health, and the hooks other systems need (explosions push and hurt entities; hoppers and hopper
 * minecarts look for items). Each package (mob, tnt, cart, machine) extends it. Ticked in the ENTITIES phase in the
 * order added, after item entities and falling blocks.
 */
public abstract class Entity {
	public final int id;
	public double x, y, z, vx, vy, vz;
	public boolean onGround, removed;
	public float health = 1;
	public int age;

	protected Entity(TickWorld w, double x, double y, double z) { this.id = w.nextEntityId++; this.x = x; this.y = y; this.z = z; }

	/** Entity type id, e.g. {@code minecraft:zombie}, {@code minecraft:tnt}, {@code minecraft:hopper_minecart}. */
	public abstract String type();
	public abstract double width();
	public abstract double height();
	public abstract void tick(TickWorld w);

	/** Damage from a source ("explosion", "fall", "magma", "lava", "cramming", "player", ...); returns whether it took damage. */
	public boolean hurt(TickWorld w, String source, float amount) { return false; }
	/** Whether explosions push it (Java: !ignoreExplosion). */
	public boolean pushedByExplosions() { return true; }
	public boolean isAlive() { return !removed; }

	public Pos blockPos() { return new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)); }
	public double[] box() { double h = width() / 2; return new double[]{x - h, y, z - h, x + h, y + height(), z + h}; }

	/** Moves by the velocity with block collision (Java's Entity.move), setting onGround; returns the movement done. */
	protected double[] moveWithCollision(TickWorld w) {
		double[] d = Collide.move(w, box(), vx, vy, vz);
		x += d[0]; y += d[1]; z += d[2];
		onGround = vy < 0 && d[1] != vy;
		if (d[0] != vx) vx = 0;
		if (d[1] != vy) vy = 0;
		if (d[2] != vz) vz = 0;
		return d;
	}

	public void discard() { removed = true; }
}
