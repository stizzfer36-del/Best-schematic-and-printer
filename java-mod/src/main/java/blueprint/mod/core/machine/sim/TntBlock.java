package blueprint.mod.core.machine.sim;


/**
 * Java's TntBlock (mechanic tnt). The block primes when it is placed on, or gets a block update at, a position that
 * {@code hasNeighborSignal} (any of its six neighbours gives it power; TNT does not use quasi-connectivity), when it
 * is lit by flint and steel, a fire charge or a burning projectile ({@link TntModule#ignite}), and when an explosion
 * destroys it (then the fuse is 10-29 gt). Priming removes the block and adds a {@link PrimedTnt} at the block centre.
 * Blast resistance 0.
 */
final class TntBlock extends Delegating {
	TntBlock(BlockBehavior base) { super(base); }

	@Override public void onPlace(TickWorld w, Pos pos, BlockState state, BlockState old, boolean moved) {
		base.onPlace(w, pos, state, old, moved);
		if (!old.name().equals(state.name()) && w.hasNeighborSignal(pos)) primeAndRemove(w, pos, "redstone");
	}

	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState state, Pos from) {
		base.onNeighborUpdate(w, pos, state, from);
		if (w.hasNeighborSignal(pos)) primeAndRemove(w, pos, "redstone");
	}

	@Override public float blastResistance(BlockState s) { return 0f; }

	static void primeAndRemove(TickWorld w, Pos pos, String cause) {
		PrimedTnt t = PrimedTnt.prime(w, pos, cause);
		w.event(SimEvent.Type.ENTITY_SPAWNED, pos, "primed tnt #" + t.id + " (" + cause + ")");
		// Level.removeBlock(pos, false): flags 3, keeps the fluid of a waterlogged block (TNT has none)
		w.setBlock(pos, BlockState.AIR, TickWorld.UPDATE_ALL);
	}
}
