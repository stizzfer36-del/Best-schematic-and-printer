package blueprint.mod.core.machine.sim;


/**
 * Java's PistonMovingBlockEntity: a block in motion. Progress goes 0 -> 0.5 -> 1 over two block-entity ticks and the
 * moved block is placed on the third (so a pushed block arrives 2 gt after the piston event). finalTick places it
 * at once (used when a piston retracts before its head or pushed block arrived). Simplified: entities in the way are
 * not pushed or carried.
 */
final class MovingPistonEntity implements TickWorld.Ticker {
	final Pos pos;
	final BlockState moved;
	final Dir direction;
	final boolean extending, source;
	float progress, progressO;
	long lastTicked;
	boolean removed;

	MovingPistonEntity(Pos pos, BlockState moved, Dir direction, boolean extending, boolean source) {
		this.pos = pos; this.moved = moved; this.direction = direction; this.extending = extending; this.source = source;
	}

	@Override public boolean isRemoved() { return removed; }

	/** getProgress(0): the progress as of the start of this tick. */
	float progress0() { return progressO; }

	@Override public void tick(TickWorld w) {
		lastTicked = w.gameTime();
		progressO = progress;
		if (progressO >= 1.0F) {
			w.removeMoving(pos, this);
			if (S.is(w.get(pos), "moving_piston")) {
				BlockState bs = w.updateFromNeighbourShapes(moved, pos);
				if (bs.isAir()) {
					w.setBlock(pos, moved, 84);
					w.updateOrDestroy(moved, bs, pos, TickWorld.UPDATE_ALL);
				} else {
					if (S.waterlogged(bs)) bs = S.with(bs, "waterlogged", false);
					w.setBlock(pos, bs, 67);
					w.neighborChanged(pos, pos);
				}
			}
		} else {
			progress = Math.min(1.0F, progress + 0.5F);
		}
	}

	void finalTick(TickWorld w) {
		if (progressO < 1.0F) {
			progress = 1.0F; progressO = 1.0F;
			w.removeMoving(pos, this);
			if (S.is(w.get(pos), "moving_piston")) {
				BlockState bs = source ? BlockState.AIR : w.updateFromNeighbourShapes(moved, pos);
				w.setBlock(pos, bs, TickWorld.UPDATE_ALL);
				w.neighborChanged(pos, pos);
			}
		}
	}
}
