package blueprint.mod.core.machine.sim;


/**
 * Constructing a cart adds it to the world (it ticks from the next entity phase).
 *
 * <p>Java's AbstractMinecart with the default ("old", non-experimental) rail physics of OldMinecartBehavior, which is
 * what Java Edition 26.x runs unless the "Minecart Improvements" experiment is switched on. Box 0.98 x 0.7.
 *
 * <p>Each tick: gravity (-0.04); find the rail at the cart's block or the block below it; on a rail, move along it
 * (slope pull 0.0078125/gt, speed re-aimed along the rail, unpowered powered rail halves speed and stops it under
 * 0.03, move clamped to 0.4 b/gt per axis (0.2 in water) and 0.75x with a rider, natural slowdown, height-change
 * speed correction, powered rail +0.06/gt boost or 0.02 kick-off from a solid block at a standstill); off a rail,
 * clamp, halve on the ground and 0.95 drag in the air. Then detector rails it touches, activator rail effects, and
 * cart-cart pushing. Velocity itself is not clamped to 0.4 (only each tick's move is), so a long powered line
 * stores up to 2.0 b/gt of "momentum", as in Java.
 */
public abstract class Minecart extends Entity {
	public static final double WIDTH = 0.98, HEIGHT = 0.7;
	public boolean onRails, horizontalCollision, inWater;
	public float damage;
	public int hurtTime;
	public double fallDistance;
	/** The entity riding this cart (rideable carts only), or null. */
	public Entity passenger;

	protected Minecart(TickWorld w, double x, double y, double z) {
		super(w, x, y, z);
		CartSystem.of(w).register(this);
		w.addEntity(this);
	}

	@Override public double width() { return WIDTH; }
	@Override public double height() { return HEIGHT; }

	public boolean isVehicle() { return passenger != null && !passenger.removed; }
	/** Java getMaxSpeed: 0.4 b/gt (8 b/s), 0.2 in water. */
	public double maxSpeed() { return inWater ? 0.2 : 0.4; }
	public double horizontalSpeed() { return Math.sqrt(vx * vx + vz * vz); }

	/** The item this cart drops when broken. */
	protected abstract String dropItem();

	@Override public void tick(TickWorld w) {
		if (hurtTime > 0) hurtTime--;
		if (damage > 0) damage--;
		vy -= 0.04;
		int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
		if (Rails.isRail(w.get(new Pos(bx, by - 1, bz)))) by--;
		Pos pos = new Pos(bx, by, bz);
		BlockState st = w.get(pos);
		inWater = w.fluidState(blockPos()).isWater();
		onRails = Rails.isRail(st);
		horizontalCollision = false;
		preMoveSpeedSqr = vx * vx + vz * vz;
		if (onRails) {
			moveAlongTrack(w, pos, st);
			if (st.name().equals("minecraft:activator_rail")) activate(w, "true".equals(st.get("powered")));
		} else comeOffTrack(w);
		if (removed) return;
		applyEffectsFromBlocks(w);
		if (removed) return;
		pushAndPickUp(w);
		if (passenger != null) {
			if (passenger.removed) passenger = null;
			else { passenger.x = x; passenger.y = y; passenger.z = z; passenger.vx = vx; passenger.vy = 0; passenger.vz = vz; }
		}
		afterTick(w);
	}

	/** Horizontal speed squared at the start of this tick's move (before a collision stopped it). */
	protected double preMoveSpeedSqr;

	/** Subclass work after the movement (hopper suction, TNT fuse, furnace fuel). */
	protected void afterTick(TickWorld w) {}

	/** Java activateMinecart: what a (powered or not) activator rail does to this cart. Base cart: eject the rider. */
	protected void activate(TickWorld w, boolean powered) {
		if (powered && passenger != null) {
			w.event(SimEvent.Type.OTHER, blockPos(), type() + " ejected " + passenger.type());
			CartSystem.of(w).dismount(passenger);
			passenger = null;
		}
		if (powered && hurtTime == 0) { hurtTime = 10; damage = 50; }
	}

	// ------------------------------------------------------------------------------------------- rail movement

	/** OldMinecartBehavior.getPos: the point on the rail (y included) for a horizontal position, or null off a rail. */
	static double[] railPoint(TickWorld w, double px, double py, double pz) {
		int i = (int) Math.floor(px), j = (int) Math.floor(py), k = (int) Math.floor(pz);
		if (Rails.isRail(w.get(new Pos(i, j - 1, k)))) j--;
		BlockState st = w.get(new Pos(i, j, k));
		if (!Rails.isRail(st)) return null;
		RailShape s = RailShape.of(st);
		double ax = i + 0.5 + s.a[0] * 0.5, ay = j + 0.0625 + s.a[1] * 0.5, az = k + 0.5 + s.a[2] * 0.5;
		double bx = i + 0.5 + s.b[0] * 0.5, by = j + 0.0625 + s.b[1] * 0.5, bz = k + 0.5 + s.b[2] * 0.5;
		double dx = bx - ax, dy = (by - ay) * 2.0, dz = bz - az;
		double t;
		if (dx == 0) t = pz - k;
		else if (dz == 0) t = px - i;
		else t = ((px - ax) * dx + (pz - az) * dz) * 2.0;
		double rx = ax + dx * t, ry = ay + dy * t, rz = az + dz * t;
		if (dy < 0) ry += 1; else if (dy > 0) ry += 0.5;
		return new double[]{rx, ry, rz};
	}

	protected void moveAlongTrack(TickWorld w, Pos pos, BlockState st) {
		fallDistance = 0;
		double[] before = railPoint(w, x, y, z);
		double ny = pos.y();
		boolean powered = false, halt = false;
		if (st.name().equals("minecraft:powered_rail")) { powered = "true".equals(st.get("powered")); halt = !powered; }
		double slope = 0.0078125;
		if (inWater) slope *= 0.2;
		RailShape shape = RailShape.of(st);
		switch (shape) {
			case ASCENDING_EAST -> { vx -= slope; ny++; }
			case ASCENDING_WEST -> { vx += slope; ny++; }
			case ASCENDING_NORTH -> { vz += slope; ny++; }
			case ASCENDING_SOUTH -> { vz -= slope; ny++; }
			default -> {}
		}
		int[] a = shape.a, b = shape.b;
		double ex = b[0] - a[0], ez = b[2] - a[2];
		double len = Math.sqrt(ex * ex + ez * ez);
		if (vx * ex + vz * ez < 0) { ex = -ex; ez = -ez; }
		double h = Math.min(2.0, Math.sqrt(vx * vx + vz * vz));
		vx = h * ex / len; vz = h * ez / len;
		if (halt) {
			double hh = Math.sqrt(vx * vx + vz * vz);
			if (hh < 0.03) { vx = 0; vy = 0; vz = 0; }
			else { vx *= 0.5; vy = 0; vz *= 0.5; }
		}
		double ax = pos.x() + 0.5 + a[0] * 0.5, az = pos.z() + 0.5 + a[2] * 0.5;
		double bx = pos.x() + 0.5 + b[0] * 0.5, bz = pos.z() + 0.5 + b[2] * 0.5;
		ex = bx - ax; ez = bz - az;
		double t;
		if (ex == 0) t = z - pos.z();
		else if (ez == 0) t = x - pos.x();
		else t = ((x - ax) * ex + (z - az) * ez) * 2.0;
		x = ax + ex * t; z = az + ez * t; y = ny;
		double m = isVehicle() ? 0.75 : 1.0, max = maxSpeed();
		move(w, clamp(m * vx, -max, max), 0, clamp(m * vz, -max, max));
		if (a[1] != 0 && (int) Math.floor(x) - pos.x() == a[0] && (int) Math.floor(z) - pos.z() == a[2]) y += a[1];
		else if (b[1] != 0 && (int) Math.floor(x) - pos.x() == b[0] && (int) Math.floor(z) - pos.z() == b[2]) y += b[1];
		applyNaturalSlowdown();
		double[] after = railPoint(w, x, y, z);
		if (after != null && before != null) {
			double dy = (before[1] - after[1]) * 0.05;
			double hh = Math.sqrt(vx * vx + vz * vz);
			if (hh > 0) { vx *= (hh + dy) / hh; vz *= (hh + dy) / hh; }
			y = after[1];
		}
		int fx = (int) Math.floor(x), fz = (int) Math.floor(z);
		if (fx != pos.x() || fz != pos.z()) {
			double hh = Math.sqrt(vx * vx + vz * vz);
			vx = hh * (fx - pos.x()); vz = hh * (fz - pos.z());
		}
		if (powered) {
			double hh = Math.sqrt(vx * vx + vz * vz);
			if (hh > 0.01) { vx += vx / hh * 0.06; vz += vz / hh * 0.06; }
			else if (shape == RailShape.EAST_WEST) {
				if (w.isConductor(pos.add(-1, 0, 0))) vx = 0.02; else if (w.isConductor(pos.add(1, 0, 0))) vx = -0.02;
			} else if (shape == RailShape.NORTH_SOUTH) {
				if (w.isConductor(pos.add(0, 0, -1))) vz = 0.02; else if (w.isConductor(pos.add(0, 0, 1))) vz = -0.02;
			}
		}
	}

	/** AbstractMinecart.applyNaturalSlowdown: 0.96 (0.997 with a rider) per tick, 0.95 more in water; vertical speed zeroed. */
	protected void applyNaturalSlowdown() {
		double f = isVehicle() ? 0.997 : 0.96;
		if (inWater) f *= 0.95;
		vx *= f; vy = 0; vz *= f;
	}

	protected void comeOffTrack(TickWorld w) {
		double max = maxSpeed();
		vx = clamp(vx, -max, max); vz = clamp(vz, -max, max);
		if (onGround) { vx *= 0.5; vy *= 0.5; vz *= 0.5; }
		double oy = y;
		move(w, vx, vy, vz);
		if (!onGround) { vx *= 0.95; vy *= 0.95; vz *= 0.95; }
		if (onGround) {
			if (fallDistance > 0) { landed(w, fallDistance); fallDistance = 0; }
		} else if (y < oy) fallDistance += oy - y;
	}

	/** Fall damage hook (Entity.causeFallDamage); TNT minecarts explode after 3+ blocks. */
	protected void landed(TickWorld w, double distance) {}

	/** Entity.move with block collision; sets horizontalCollision/onGround and zeroes the blocked velocity axes. */
	protected void move(TickWorld w, double mx, double my, double mz) {
		double[] d = Collide.move(w, box(), mx, my, mz);
		x += d[0]; y += d[1]; z += d[2];
		boolean hx = Math.abs(d[0] - mx) > 1e-9, hz = Math.abs(d[2] - mz) > 1e-9, hy = Math.abs(d[1] - my) > 1e-9;
		horizontalCollision |= hx || hz;
		if (my != 0) onGround = hy && my < 0;
		if (hx) vx = 0;
		if (hz) vz = 0;
		if (hy) vy = 0;
	}

	static double clamp(double v, double lo, double hi) { return v < lo ? lo : Math.min(v, hi); }

	// ------------------------------------------------------------------------------------------- blocks and entities

	/** Entity.checkInsideBlocks: detector rails switch on, lava and fire hurt. */
	protected void applyEffectsFromBlocks(TickWorld w) {
		double[] b = box();
		int x0 = (int) Math.floor(b[0] + 1e-5), x1 = (int) Math.floor(b[3] - 1e-5);
		int y0 = (int) Math.floor(b[1] + 1e-5), y1 = (int) Math.floor(b[4] - 1e-5);
		int z0 = (int) Math.floor(b[2] + 1e-5), z1 = (int) Math.floor(b[5] - 1e-5);
		boolean lava = false, fire = false;
		for (int i = x0; i <= x1; i++) for (int j = y0; j <= y1; j++) for (int k = z0; k <= z1; k++) {
			Pos p = new Pos(i, j, k);
			BlockState s = w.get(p);
			if (s.name().equals("minecraft:detector_rail") && w.behavior(s) instanceof Rails.Detector d) d.entityInside(w, p, s);
			else if (s.isLava()) lava = true;
			else if (s.name().equals("minecraft:fire") || s.name().equals("minecraft:soul_fire")) fire = true;
		}
		if (lava) hurt(w, "lava", 4);
		else if (fire) hurt(w, "in_fire", 1);
	}

	/** Java's minecart push and mob pickup (box grown 0.2 sideways). */
	protected void pushAndPickUp(TickWorld w) {
		double[] area = box();
		area[0] -= 0.2; area[2] -= 0.2; area[3] += 0.2; area[5] += 0.2;
		CartSystem cs = CartSystem.of(w);
		if (canBeRidden() && vx * vx + vz * vz > 0.01) {
			for (Entity e : cs.entitiesIn(w, area, this)) {
				if (e instanceof Minecart m) { if (!hasPassenger(m)) m.pushedBy(this); }
				else if (!isVehicle() && cs.canRide(e) && cs.vehicleOf(e) == null) {
					passenger = e; cs.mount(e, this);
					w.event(SimEvent.Type.OTHER, blockPos(), type() + " picked up " + e.type());
				}
			}
		} else {
			for (Minecart m : cs.cartsIn(area)) if (m != this && !hasPassenger(m)) m.pushedBy(this);
		}
	}

	protected boolean canBeRidden() { return false; }
	boolean hasPassenger(Entity e) { return passenger == e; }

	/** AbstractMinecart.push(Entity): {@code other} touches this cart. Carts must be roughly in line (|cos| >= 0.8). */
	void pushedBy(Minecart other) {
		if (hasPassenger(other) || removed || other.removed) return;
		double dx = other.x - x, dz = other.z - z;
		double d2 = dx * dx + dz * dz;
		if (d2 < 1.0E-4) return;
		d2 = Math.sqrt(d2); dx /= d2; dz /= d2;
		double d3 = Math.min(1.0, 1.0 / d2);
		dx *= d3 * 0.05; dz *= d3 * 0.05;
		double ex = other.x - x, ez = other.z - z, el = Math.sqrt(ex * ex + ez * ez);
		double[] dir = facing(other);
		double dot = el == 0 ? 1 : Math.abs((ex * dir[0] + ez * dir[1]) / el);
		if (dot < 0.8) return;
		boolean thisFurnace = this instanceof FurnaceMinecart, otherFurnace = other instanceof FurnaceMinecart;
		if (otherFurnace && !thisFurnace) {
			vx *= 0.2; vz *= 0.2;
			vx += other.vx - dx; vz += other.vz - dz;
			other.vx *= 0.95; other.vz *= 0.95;
		} else if (!otherFurnace && thisFurnace) {
			other.vx *= 0.2; other.vz *= 0.2;
			other.vx += vx + dx; other.vz += vz + dz;
			vx *= 0.95; vz *= 0.95;
		} else {
			double mx = (other.vx + vx) / 2, mz = (other.vz + vz) / 2;
			vx *= 0.2; vz *= 0.2; vx += mx - dx; vz += mz - dz;
			other.vx *= 0.2; other.vz *= 0.2; other.vx += mx + dx; other.vz += mz + dz;
		}
	}

	/** The cart's heading (unit x/z): its motion, else its rail's axis, else east. Stands in for Java's yRot. */
	private static double[] facing(Minecart c) {
		double h = Math.sqrt(c.vx * c.vx + c.vz * c.vz);
		if (h > 1e-6) return new double[]{c.vx / h, c.vz / h};
		return new double[]{1, 0};
	}

	// ------------------------------------------------------------------------------------------- damage

	/** VehicleEntity.hurt: damage += 10 x amount; over 40 the cart breaks (drops itself and its contents). */
	@Override public boolean hurt(TickWorld w, String source, float amount) {
		if (removed) return false;
		hurtTime = 10;
		damage += amount * 10;
		if (damage > 40) destroy(w, source);
		return true;
	}

	protected void destroy(TickWorld w, String source) {
		discard();
		if (passenger != null) { CartSystem.of(w).dismount(passenger); passenger = null; }
		w.event(SimEvent.Type.ENTITY_DIED, blockPos(), type() + " broken by " + source);
		w.popResource(blockPos(), dropItem(), 1);
	}

	@Override public void discard() {
		super.discard();
	}

	@Override public String toString() { return type() + String.format(" @%.3f,%.3f,%.3f v=%.3f,%.3f", x, y, z, vx, vz); }
}
