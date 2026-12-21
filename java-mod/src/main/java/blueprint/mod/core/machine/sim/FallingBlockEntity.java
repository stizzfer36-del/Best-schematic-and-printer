package blueprint.mod.core.machine.sim;


/**
 * Java's FallingBlockEntity (0.98 wide): gravity 0.04 per tick, drag 0.98, lands on the first block that stops it and
 * places itself there (or drops as an item if the cell can't take it). Concrete powder entering water lands at once
 * and hardens.
 */
public final class FallingBlockEntity {
	public final BlockState state;
	public double x, y, z, vy;
	public int time;
	public boolean removed;
	final Pos origin;

	FallingBlockEntity(BlockState state, Pos origin) {
		this.state = state; this.origin = origin;
		x = origin.x() + 0.5; y = origin.y(); z = origin.z() + 0.5;
	}

	public Pos blockPos() { return new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)); }

	void tick(TickWorld w) {
		time++;
		vy -= 0.04;
		double[] box = {x - 0.49, y, z - 0.49, x + 0.49, y + 0.98, z + 0.49};
		double[] m = Collide.move(w, box, 0, vy, 0);
		boolean onGround = m[1] != vy && vy < 0;
		y += m[1];
		Pos bp = blockPos();
		boolean concreteInWater = state.shortName().endsWith("_concrete_powder") && w.fluidState(bp).isWater();
		if (onGround || concreteInWater) {
			removed = true;
			BlockState there = w.get(bp);
			if (there.isAir() || there.isFluid() || w.behavior(there).replaceable(there)) {
				BlockState place = state;
				if (Gravity.shouldHarden(w, bp, state, there)) place = Gravity.hardened(state);
				w.setBlock(bp, place, TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_LANDED, bp, place + " after falling " + (origin.y() - bp.y()) + " blocks in " + time + " gt");
				if (place != state) w.event(SimEvent.Type.BLOCK_CREATED, bp, place + " (concrete powder touched water)");
			} else {
				w.popResource(bp, state.name(), 1);
			}
			return;
		}
		vy *= 0.98;
		if (time > 600) { removed = true; w.popResource(bp, state.name(), 1); }
	}
}
