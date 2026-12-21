package blueprint.mod.core.machine.sim;


/**
 * Java's FallingBlock (sand, gravel, anvils, concrete powder...): 2 gt after it is placed or a neighbour changes, it
 * turns into a {@link FallingBlockEntity} if the block below is free (mechanic gravity_blocks). Concrete powder
 * hardens into concrete when water touches it (mechanic concrete_powder).
 */
final class Gravity extends Basic {
	Gravity(String n, Basic.Props p) { super(n, p); }

	static boolean isConcretePowder(BlockState s) { return s.shortName().endsWith("_concrete_powder"); }
	static BlockState hardened(BlockState s) { return isConcretePowder(s) ? BlockState.of(s.name().replace("_concrete_powder", "_concrete")) : s; }

	/** ConcretePowderBlock.touchesLiquid: water above or at a side (the check below the block never fires in Java). */
	static boolean touchesWater(TickWorld w, Pos pos) {
		for (Dir d : Dir.values()) if (d != Dir.DOWN && w.fluidState(pos.offset(d)).isWater()) return true;
		return false;
	}

	/** ConcretePowderBlock.onLand / shouldSolidify: lands in water or next to water. */
	static boolean shouldHarden(TickWorld w, Pos pos, BlockState state, BlockState replaced) {
		return isConcretePowder(state) && (FluidState.of(replaced).isWater() || touchesWater(w, pos));
	}

	static boolean isFree(TickWorld w, BlockState s) {
		String n = s.shortName();
		return s.isAir() || s.isFluid() || n.equals("fire") || n.equals("soul_fire") || w.behavior(s).replaceable(s);
	}

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
		if (isConcretePowder(s) && touchesWater(w, pos)) { harden(w, pos, s); return; }
		w.scheduleTick(pos, s.name(), 2);
	}

	@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
		if (isConcretePowder(s) && touchesWater(w, pos)) {
			w.event(SimEvent.Type.BLOCK_CREATED, pos, hardened(s) + " (concrete powder touched water)");
			return hardened(s);
		}
		w.scheduleTick(pos, s.name(), 2);
		return s;
	}

	private void harden(TickWorld w, Pos pos, BlockState s) {
		BlockState c = hardened(s);
		w.setBlock(pos, c, TickWorld.UPDATE_ALL);
		w.event(SimEvent.Type.BLOCK_CREATED, pos, c + " (concrete powder touched water)");
	}

	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		if (!isFree(w, w.get(pos.down()))) return;
		BlockState falling = S.waterloggable(s) ? S.with(s, "waterlogged", false) : s;
		FallingBlockEntity e = new FallingBlockEntity(falling, pos);
		w.setBlock(pos, w.fluidState(s).legacy(), TickWorld.UPDATE_ALL);
		w.addFallingBlock(e);
		w.event(SimEvent.Type.BLOCK_FELL, pos, s.toString());
	}
}
