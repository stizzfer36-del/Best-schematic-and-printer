package blueprint.mod.core.machine.sim;


/**
 * A dropped item stack (Java's ItemEntity, 0.25 x 0.25). Each tick: water current push (0.014 per tick along the
 * flow), then gravity (-0.04) or buoyancy in water, then movement with collision, then drag (0.98 in air,
 * 0.6*0.98 sliding on ground), and it despawns after 6000 ticks. Simplified: no item merging, and lava or fire
 * takes it at once.
 */
public final class ItemEntity {
	public static final double SIZE = 0.25;
	public final int id;
	public String item;
	public int count;
	public double x, y, z, vx, vy, vz;
	public int age, pickupDelay;
	public boolean onGround, removed;
	int tickCount;

	ItemEntity(int id, String item, int count, double x, double y, double z) {
		this.id = id; this.item = item; this.count = count; this.x = x; this.y = y; this.z = z;
	}

	public Pos blockPos() { return new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)); }
	double[] box() { return new double[]{x - SIZE / 2, y, z - SIZE / 2, x + SIZE / 2, y + SIZE, z + SIZE / 2}; }

	void tick(TickWorld w) {
		tickCount++;
		if (w.outside(blockPos()) && y < w.lowest()) { removed = true; w.spilled = true; w.event(SimEvent.Type.ITEM_DESPAWNED, blockPos(), count + "x " + item + " fell out below"); return; }
		double[] v = {vx, vy, vz};
		boolean inWater = FluidPush.push(w, box(), v, FluidState.WATER, FluidPush.WATER);
		vx = v[0]; vy = v[1]; vz = v[2];
		Pos at = blockPos(); BlockState in = w.get(at);
		if (in.isLava() || S.is(in, "fire") || S.is(in, "soul_fire")) { if (!item.startsWith("minecraft:netherite_") && !item.equals("minecraft:ancient_debris")) { removed = true; w.event(SimEvent.Type.ITEM_DESPAWNED, at, count + "x " + item + " burned"); return; } }
		int up = Bubbles.at(w, at);
		if (up != 0) vy = up > 0 ? Math.min(.7, vy + .06) : Math.max(-.3, vy - .03);
		double fluidHeight = inWater ? at.y() + FluidPush.height(w, at, w.fluidState(at)) - y : 0;
		if (pickupDelay > 0) pickupDelay--;
		if (inWater && fluidHeight > 0.1014) { vx *= 0.99; vz *= 0.99; if (vy < 0.06) vy += 5.0E-4; }
		else vy -= 0.04;
		boolean horizontal = vx * vx + vz * vz > 1.0E-5;
		if (!onGround || horizontal || (tickCount + id) % 4 == 0) {
			double[] m = Collide.move(w, box(), vx, vy, vz);
			boolean hitX = m[0] != vx, hitZ = m[2] != vz;
			boolean hitY = m[1] != vy;
			onGround = hitY && vy < 0;
			x += m[0]; y += m[1]; z += m[2];
			if (hitX) vx = 0;
			if (hitZ) vz = 0;
			if (hitY) vy = 0;
			double f = onGround ? MobBlocks.friction(w.get(new Pos((int) Math.floor(x), (int) Math.floor(y - 0.999999), (int) Math.floor(z)))) * 0.98 : 0.98;
			vx *= f; vy *= 0.98; vz *= f;
			if (onGround && vy < 0) vy *= -0.5;
		}
		age++;
		if (age >= 6000) { removed = true; w.event(SimEvent.Type.ITEM_DESPAWNED, blockPos(), count + "x " + item); }
	}

	@Override public String toString() { return count + "x " + item + String.format(" @%.2f,%.2f,%.2f", x, y, z); }
}
