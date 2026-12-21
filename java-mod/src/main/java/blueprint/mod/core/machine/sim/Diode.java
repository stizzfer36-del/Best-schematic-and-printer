package blueprint.mod.core.machine.sim;


import static blueprint.mod.core.machine.sim.Dir.DOWN;

/**
 * Java's DiodeBlock (repeater and comparator). The {@code facing} property points toward the input; the output goes
 * out of the opposite side.
 */
abstract class Diode extends Basic {
	Diode(String n, Basic.Props p) { super(n, p); }

	static boolean isDiode(BlockState s) { return S.is(s, "repeater") || S.is(s, "comparator"); }

	abstract int delay(BlockState s);
	abstract int outputSignal(TickWorld w, Pos pos, BlockState s);
	abstract boolean sideInputDiodesOnly();
	boolean isLocked(TickWorld w, Pos pos, BlockState s) { return false; }

	@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
	@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) {
		if (!S.bool(s, "powered")) return 0;
		return S.facing(s) == side ? outputSignal(w, pos, s) : 0;
	}
	@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return weakPower(w, pos, s, side); }

	boolean shouldTurnOn(TickWorld w, Pos pos, BlockState s) { return inputSignal(w, pos, s) > 0; }

	int inputSignal(TickWorld w, Pos pos, BlockState s) {
		Dir d = S.facing(s);
		Pos bp = pos.offset(d);
		int i = w.getSignal(bp, d);
		if (i >= 15) return i;
		BlockState bs = w.get(bp);
		return Math.max(i, S.is(bs, "redstone_wire") ? S.num(bs, "power", 0) : 0);
	}

	int alternateSignal(TickWorld w, Pos pos, BlockState s) {
		Dir d = S.facing(s), d1 = S.clockwise(d), d2 = S.counterClockwise(d);
		boolean only = sideInputDiodesOnly();
		return Math.max(w.getControlInputSignal(pos.offset(d1), d1, only), w.getControlInputSignal(pos.offset(d2), d2, only));
	}

	boolean shouldPrioritize(TickWorld w, Pos pos, BlockState s) {
		Dir d = S.facing(s).opposite();
		BlockState bs = w.get(pos.offset(d));
		return isDiode(bs) && S.facing(bs) != d;
	}

	void updateNeighborsInFront(TickWorld w, Pos pos, BlockState s) {
		Dir d = S.facing(s);
		Pos front = pos.offset(d.opposite());
		w.neighborChanged(front, pos);
		w.updateNeighborsAtExceptFromFacing(front, d);
	}

	boolean canSurvive(TickWorld w, Pos pos) { return Redstone.supports(w, pos.down(), Dir.UP); }

	void checkTickOnNeighbor(TickWorld w, Pos pos, BlockState s) {
		if (isLocked(w, pos, s)) return;
		boolean on = S.bool(s, "powered");
		boolean should = shouldTurnOn(w, pos, s);
		if (on != should && !w.hasScheduledTick(pos, s.name())) {
			int prio = TickWorld.PRIORITY_HIGH;
			if (shouldPrioritize(w, pos, s)) prio = TickWorld.PRIORITY_EXTREMELY_HIGH;
			else if (on) prio = TickWorld.PRIORITY_VERY_HIGH;
			w.scheduleTick(pos, s.name(), delay(s), prio);
		}
	}

	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		if (isLocked(w, pos, s)) return;
		boolean on = S.bool(s, "powered");
		boolean should = shouldTurnOn(w, pos, s);
		if (on && !should) {
			w.setBlock(pos, S.with(s, "powered", false), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + " off");
		} else if (!on) {
			w.setBlock(pos, S.with(s, "powered", true), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + " on");
			if (!should) w.scheduleTick(pos, s.name(), delay(s), TickWorld.PRIORITY_VERY_HIGH);
		}
	}

	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
		if (!canSurvive(w, pos)) { w.destroyBlock(pos, true); return; }
		checkTickOnNeighbor(w, pos, s);
	}

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
		updateNeighborsInFront(w, pos, s);
		// DiodeBlock.setPlacedBy (a player placing it): a 1 gt tick if it should already be on.
		if (!moved && !old.name().equals(s.name()) && !S.bool(s, "powered") && shouldTurnOn(w, pos, s)) w.scheduleTick(pos, s.name(), 1);
	}

	@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
		if (!moved && !repl.name().equals(s.name())) updateNeighborsInFront(w, pos, s);
	}

	@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
		if (to == DOWN && !canSurvive(w, pos)) return BlockState.AIR;
		return s;
	}

	// ------------------------------------------------------------------------------------------------ repeater

	/** RepeaterBlock: delay 1-4 redstone ticks (2-8 gt), output 15, locked by a powered diode at its side. Mechanic repeater. */
	static final class Repeater extends Diode {
		Repeater(String n, Basic.Props p) { super(n, p); }
		@Override int delay(BlockState s) { return Math.max(1, Math.min(4, S.num(s, "delay", 1))) * 2; }
		@Override int outputSignal(TickWorld w, Pos pos, BlockState s) { return 15; }
		@Override boolean sideInputDiodesOnly() { return true; }
		@Override boolean isLocked(TickWorld w, Pos pos, BlockState s) { return alternateSignal(w, pos, s) > 0; }

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == DOWN && !canSurvive(w, pos)) return BlockState.AIR;
			if (to.horizontal() && !to.axis().equals(S.facing(s).axis())) return S.with(s, "locked", isLocked(w, pos, s));
			return s;
		}

		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			int d = Math.max(1, Math.min(4, S.num(s, "delay", 1)));
			w.setBlock(pos, S.with(s, "delay", d % 4 + 1), TickWorld.UPDATE_ALL);
		}
	}

	// ------------------------------------------------------------------------------------------------ comparator

	/** ComparatorBlock: compare / subtract, reads containers through one conductor, 2 gt delay. Mechanic comparator. */
	static final class Comparator extends Diode {
		Comparator(String n, Basic.Props p) { super(n, p); }
		@Override int delay(BlockState s) { return 2; }
		@Override int outputSignal(TickWorld w, Pos pos, BlockState s) { return w.comparatorOutput(pos); }
		@Override boolean sideInputDiodesOnly() { return false; }
		boolean subtract(BlockState s) { return "subtract".equals(s.get("mode")); }

		@Override int inputSignal(TickWorld w, Pos pos, BlockState s) {
			int i = super.inputSignal(w, pos, s);
			Dir d = S.facing(s);
			Pos bp = pos.offset(d);
			BlockState bs = w.get(bp);
			BlockBehavior b = w.behavior(bs);
			if (b.hasComparatorOutput(bs)) i = b.comparatorOutput(w, bp, bs);
			else if (i < 15 && b.isConductor(bs)) {
				Pos bp2 = bp.offset(d);
				BlockState bs2 = w.get(bp2);
				BlockBehavior b2 = w.behavior(bs2);
				if (b2.hasComparatorOutput(bs2)) i = b2.comparatorOutput(w, bp2, bs2);
			}
			return i;
		}

		int calculateOutputSignal(TickWorld w, Pos pos, BlockState s) {
			int i = inputSignal(w, pos, s);
			if (i == 0) return 0;
			int j = alternateSignal(w, pos, s);
			if (j > i) return 0;
			return subtract(s) ? i - j : i;
		}

		@Override boolean shouldTurnOn(TickWorld w, Pos pos, BlockState s) {
			int i = inputSignal(w, pos, s);
			if (i == 0) return false;
			int j = alternateSignal(w, pos, s);
			return i > j || i == j && !subtract(s);
		}

		@Override void checkTickOnNeighbor(TickWorld w, Pos pos, BlockState s) {
			if (w.hasScheduledTick(pos, s.name())) return;
			int i = calculateOutputSignal(w, pos, s);
			int j = w.comparatorOutput(pos);
			if (i != j || S.bool(s, "powered") != shouldTurnOn(w, pos, s)) {
				w.scheduleTick(pos, s.name(), 2, shouldPrioritize(w, pos, s) ? TickWorld.PRIORITY_HIGH : TickWorld.PRIORITY_NORMAL);
			}
		}

		void refreshOutputState(TickWorld w, Pos pos, BlockState s) {
			int i = calculateOutputSignal(w, pos, s);
			int j = w.comparatorOutput(pos);
			w.setComparatorOutput(pos, i);
			if (j != i || !subtract(s)) {
				boolean should = shouldTurnOn(w, pos, s), on = S.bool(s, "powered");
				if (on && !should) w.setBlock(pos, S.with(s, "powered", false), TickWorld.UPDATE_CLIENTS);
				else if (!on && should) w.setBlock(pos, S.with(s, "powered", true), TickWorld.UPDATE_CLIENTS);
				if (j != i) w.event(SimEvent.Type.COMPONENT_CHANGED, pos, "comparator " + j + " -> " + i);
				updateNeighborsInFront(w, pos, s);
			}
		}

		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) { refreshOutputState(w, pos, s); }

		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
			updateNeighborsInFront(w, pos, s);
			if (!moved && !old.name().equals(s.name()) && shouldTurnOn(w, pos, s)) w.scheduleTick(pos, s.name(), 1);
		}

		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			BlockState ns = S.with(s, "mode", subtract(s) ? "compare" : "subtract");
			w.setBlock(pos, ns, TickWorld.UPDATE_CLIENTS);
			refreshOutputState(w, pos, ns);
		}
	}
}
