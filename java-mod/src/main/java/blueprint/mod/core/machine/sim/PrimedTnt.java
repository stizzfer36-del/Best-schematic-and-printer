package blueprint.mod.core.machine.sim;


/**
 * Java's PrimedTnt (0.98 x 0.98, mechanic tnt). When primed it gets 0.2 blocks/gt upward and 0.02 blocks/gt in a
 * random horizontal direction ({@link #prime}); {@link #exact} places one with no motion, as a cannon design that
 * positions its TNT precisely intends. Each tick, as in Java: gravity -0.04, move with block collision (slime bounce
 * 0.8 for non-living entities, soul sand / honey speed factor 0.4), drag 0.98, on ground x0.7 / y-0.5 / x0.7, fuse -1;
 * at fuse 0 it is removed and explodes with power 4 at y + 0.06125 (6.25% of its height); otherwise water (0.014)
 * and lava (0.0023) currents push it. Pistons push it ({@link PistonEntityPush}), explosions push it but do not hurt it.
 */
public final class PrimedTnt extends Entity {
	public static final double SIZE = 0.98;
	public static final int DEFAULT_FUSE = 80;
	public int fuse = DEFAULT_FUSE;
	public float power = 4.0f;
	/** What lit it: "redstone", "fire", "explosion", "dispenser", "test", or {@link TntSource#LABEL} for a design source. */
	public final String cause;

	private PrimedTnt(TickWorld w, double x, double y, double z, String cause) { super(w, x, y, z); this.cause = cause; }

	/** As {@code new PrimedTnt(level, x, y, z, owner)}: the standard hop and random push. Does not add it to the world. */
	public static PrimedTnt create(TickWorld w, double x, double y, double z, String cause) {
		PrimedTnt t = new PrimedTnt(w, x, y, z, cause);
		double d = w.random().nextDouble() * (float) (Math.PI * 2);
		t.vx = -Math.sin(d) * 0.02;
		t.vy = 0.2F;
		t.vz = -Math.cos(d) * 0.02;
		return t;
	}

	/** Primes TNT at a block (centre of the bottom face) with Java's motion and adds it to the world. */
	public static PrimedTnt prime(TickWorld w, Pos p, String cause) {
		return w.addEntity(create(w, p.x() + 0.5, p.y(), p.z() + 0.5, cause));
	}

	/** Adds primed TNT at an exact spot with no motion ("no random push", for cannon designs) and the given fuse. */
	public static PrimedTnt exact(TickWorld w, double x, double y, double z, int fuse, String cause) {
		PrimedTnt t = new PrimedTnt(w, x, y, z, cause);
		t.fuse = fuse;
		return w.addEntity(t);
	}

	@Override public String type() { return "minecraft:tnt"; }
	@Override public double width() { return SIZE; }
	@Override public double height() { return SIZE; }

	@Override public void tick(TickWorld w) {
		vy -= 0.04;											// applyGravity
		move(w);
		vx *= 0.98; vy *= 0.98; vz *= 0.98;
		if (onGround) { vx *= 0.7; vy *= -0.5; vz *= 0.7; }
		if (--fuse <= 0) {
			discard();
			Explosions.explode(w, x, y + height() * 0.0625, z, power, false, this);
		} else {
			double[] v = {vx, vy, vz};
			FluidPush.push(w, box(), v, FluidState.WATER, FluidPush.WATER);
			FluidPush.push(w, box(), v, FluidState.LAVA, FluidPush.LAVA_OVERWORLD);
			vx = v[0]; vy = v[1]; vz = v[2];
		}
	}

	/** Entity.move(SELF): collision, then the landing reaction of the block below, then the block speed factor. */
	private void move(TickWorld w) {
		double vyBefore = vy;
		double[] d = Collide.move(w, box(), vx, vy, vz);
		x += d[0]; y += d[1]; z += d[2];
		boolean hitY = d[1] != vy;
		onGround = hitY && vy < 0;
		if (d[0] != vx) vx = 0;
		if (d[2] != vz) vz = 0;
		if (hitY) {
			BlockState on = w.get(onPos());
			if (onGround && on.shortName().equals("slime_block") && vyBefore < 0) vy = -vyBefore * 0.8; // SlimeBlock.bounceUp, non-living
			else vy = 0;
		}
		double f = speedFactor(w);
		vx *= f; vz *= f;
	}

	private Pos onPos() { return new Pos((int) Math.floor(x), (int) Math.floor(y - 0.2), (int) Math.floor(z)); }

	/** Entity.getBlockSpeedFactor: soul sand and honey 0.4, checked at the feet, else 0.5 below. */
	private double speedFactor(TickWorld w) {
		BlockState at = w.get(blockPos());
		if (at.isWater() || at.shortName().equals("bubble_column")) return 1.0;
		double f = factor(at);
		if (f != 1.0) return f;
		return factor(w.get(new Pos((int) Math.floor(x), (int) Math.floor(y - 0.5000001), (int) Math.floor(z))));
	}

	private static double factor(BlockState s) {
		String n = s.shortName();
		return n.equals("soul_sand") || n.equals("honey_block") ? 0.4 : 1.0;
	}

	@Override public String toString() { return String.format("PrimedTnt#%d fuse %d @%.3f,%.3f,%.3f v(%.4f,%.4f,%.4f)", id, fuse, x, y, z, vx, vy, vz); }
}
