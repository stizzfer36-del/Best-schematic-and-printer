package blueprint.mod.core.machine.sim;


/**
 * Minecart with TNT (Java's MinecartTNT). A powered activator rail primes it with an 80 gt fuse. Fire, lava,
 * explosions, or being broken while moving at 0.1+ b/gt prime it with a random 0-38 gt fuse. It explodes at once
 * when it lands after a fall of 3+ blocks (speed term = (fall/10)^2) or when its move hits a block while it still
 * has 0.1+ b/gt of horizontal speed. Explosion power = 4 + random(0..1) x 1.5 x min(5, speed) (explosion_power 4,
 * explosion_speed_factor 1), so at most 4.6 at rail top speed 0.4 b/gt. Explodes through
 * {@link Explosions#explode} and is removed.
 */
public final class TntMinecart extends Minecart {
	public static final int RAIL_FUSE = 80;
	public int fuse = -1;
	public float explosionPower = 4.0f, explosionSpeedFactor = 1.0f;

	public TntMinecart(TickWorld w, double x, double y, double z) { super(w, x, y, z); }
	@Override public String type() { return "minecraft:tnt_minecart"; }
	@Override protected String dropItem() { return "minecraft:tnt_minecart"; }

	public boolean isPrimed() { return fuse > -1; }

	public void prime(TickWorld w, int ticks) {
		if (fuse >= 0) return;
		fuse = ticks;
		w.event(SimEvent.Type.OTHER, blockPos(), "tnt_minecart primed fuse=" + ticks);
	}

	@Override protected void activate(TickWorld w, boolean powered) { if (powered && fuse < 0) prime(w, RAIL_FUSE); }

	@Override protected void afterTick(TickWorld w) {
		if (removed) return;
		if (fuse > 0) fuse--;
		else if (fuse == 0) { explode(w, vx * vx + vz * vz); return; }
		if (horizontalCollision) {
			double d = vx * vx + vz * vz;
			if (d >= 0.01F) explode(w, d);
		}
	}

	@Override protected void landed(TickWorld w, double distance) {
		if (distance >= 3) { double f = distance / 10; explode(w, f * f); }
	}

	@Override protected void destroy(TickWorld w, String source) {
		double d = vx * vx + vz * vz;
		boolean ignites = source.equals("explosion") || source.equals("fire") || source.equals("in_fire") || source.equals("on_fire") || source.equals("lava");
		if (!ignites && d < 0.01) { super.destroy(w, source); return; }
		if (fuse < 0) prime(w, w.random().nextInt(20) + w.random().nextInt(20));
	}

	/** Explosion with power 4 + rnd x 1.5 x min(5, sqrt(speedSqr)); returns the power used. */
	public float explode(TickWorld w, double speedSqr) {
		if (removed) return 0;
		double d = Math.min(Math.sqrt(speedSqr), 5.0);
		float power = (float) (explosionPower + explosionSpeedFactor * w.random().nextDouble() * 1.5 * d);
		discard();
		CartSystem.of(w).explosions.add(new CartSystem.Blast(w.gameTime(), x, y, z, power));
		w.event(SimEvent.Type.OTHER, blockPos(), String.format("tnt_minecart explodes power=%.3f", power));
		Explosions.explode(w, x, y, z, power, false, this);
		return power;
	}
}
