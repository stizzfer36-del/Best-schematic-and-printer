package blueprint.mod.core.machine.sim;


/**
 * Java's ObserverBlock (mechanic observer): a shape update from the watched block (the block its {@code facing} points
 * at) schedules a tick 2 gt later; that tick turns it on (strong power 15 out of its back) and schedules the off tick
 * 2 gt later. A moved observer pulses because the moving block's arrival runs updateFromNeighbourShapes on it.
 */
final class Observer extends Basic {
	Observer(String n, Basic.Props p) { super(n, p); }

	@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
	@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return S.bool(s, "powered") && S.facing(s) == side ? 15 : 0; }
	@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return weakPower(w, pos, s, side); }

	@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
		if (S.facing(s) == to && !S.bool(s, "powered")) startSignal(w, pos, s);
		return s;
	}

	private void startSignal(TickWorld w, Pos pos, BlockState s) {
		if (!w.hasScheduledTick(pos, s.name())) w.scheduleTick(pos, s.name(), 2);
	}

	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		if (S.bool(s, "powered")) {
			w.setBlock(pos, S.with(s, "powered", false), TickWorld.UPDATE_CLIENTS);
		} else {
			w.setBlock(pos, S.with(s, "powered", true), TickWorld.UPDATE_CLIENTS);
			w.scheduleTick(pos, s.name(), 2);
			w.event(SimEvent.Type.OBSERVER_PULSE, pos, "saw " + pos.offset(S.facing(s)) + ", output to " + pos.offset(S.facing(s).opposite()));
		}
		updateNeighborsInFront(w, pos, s);
	}

	void updateNeighborsInFront(TickWorld w, Pos pos, BlockState s) {
		Dir d = S.facing(s);
		Pos back = pos.offset(d.opposite());
		w.neighborChanged(back, pos);
		w.updateNeighborsAtExceptFromFacing(back, d);
	}

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
		if (old.name().equals(s.name())) return;
		if (S.bool(s, "powered") && !w.hasScheduledTick(pos, s.name())) {
			BlockState off = S.with(s, "powered", false);
			w.setBlock(pos, off, TickWorld.UPDATE_CLIENTS | TickWorld.UPDATE_KNOWN_SHAPE);
			updateNeighborsInFront(w, pos, off);
		}
	}

	@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
		if (repl.name().equals(s.name())) return;
		if (S.bool(s, "powered") && w.hasScheduledTick(pos, s.name())) updateNeighborsInFront(w, pos, S.with(s, "powered", false));
	}
}
