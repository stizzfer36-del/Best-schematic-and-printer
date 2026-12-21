package blueprint.mod.core.machine.sim;


/**
 * Minecart with Furnace (Java's MinecartFurnace): while it has fuel (coal/charcoal 3600 gt each, up to 32000) it
 * pushes itself along its rail: velocity x0.8 plus the unit push each tick, then the normal slowdown. Top speed
 * 0.2 b/gt (4 b/s, 0.15 in water). The push follows the rail as the cart turns; fuel burns down 1 per tick.
 */
public final class FurnaceMinecart extends Minecart {
	public int fuel;
	public double pushX, pushZ;

	public FurnaceMinecart(TickWorld w, double x, double y, double z) { super(w, x, y, z); }
	@Override public String type() { return "minecraft:furnace_minecart"; }
	@Override protected String dropItem() { return "minecraft:furnace_minecart"; }
	@Override public double maxSpeed() { return inWater ? 0.15 : 0.2; }

	/** A player feeding it coal: +3600 gt of fuel (max 32000) and a push in the given horizontal direction. */
	public void addFuel(int ticks, double dirX, double dirZ) {
		fuel = Math.min(32000, fuel + ticks);
		pushX = dirX; pushZ = dirZ;
	}

	@Override protected void moveAlongTrack(TickWorld w, Pos pos, BlockState st) {
		super.moveAlongTrack(w, pos, st);
		double p = pushX * pushX + pushZ * pushZ, m = vx * vx + vz * vz;
		if (p > 1.0E-4 && m > 0.001) {
			double pl = Math.sqrt(p), ml = Math.sqrt(m);
			pushX = vx / ml * pl; pushZ = vz / ml * pl;
		}
	}

	@Override protected void applyNaturalSlowdown() {
		double p = pushX * pushX + pushZ * pushZ;
		if (p > 1.0E-7) {
			p = Math.sqrt(p);
			pushX /= p; pushZ /= p;
			vx = vx * 0.8 + pushX; vz = vz * 0.8 + pushZ;
		} else { vx *= 0.98; vz *= 0.98; }
		super.applyNaturalSlowdown();
	}

	@Override protected void afterTick(TickWorld w) {
		if (fuel > 0) fuel--;
		if (fuel <= 0) { pushX = 0; pushZ = 0; }
	}
}
