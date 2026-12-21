package blueprint.mod.core.machine.sim;

/** Tripwire: string between two hooks at most 41 blocks apart. Anything inside the string powers it, and both hooks with it, for at least 10 gt. */
final class Tripwire {
	private Tripwire() {}

	static final class Wire extends MachineBlock {
		Wire(String id) { super(id); }
		void inside(TickWorld w, Pos p, BlockState s) { if (!S.bool(s, "powered")) check(w, p, s); }
		@Override public void onScheduledTick(TickWorld w, Pos p, BlockState s) { if (S.bool(s, "powered")) check(w, p, s); }
		private void check(TickWorld w, Pos p, BlockState s) {
			double[] b = {p.x(), p.y() + (S.bool(s, "attached") ? .0625 : 0), p.z(), p.x() + 1, p.y() + (S.bool(s, "attached") ? .15625 : .5), p.z() + 1};
			boolean on = Triggers.count(w, b, true, false) > 0;
			if (on != S.bool(s, "powered")) { w.setBlock(p, S.with(s, "powered", on), TickWorld.UPDATE_ALL); hooks(w, p); }
			if (on) w.scheduleTick(p, s.name(), 10);
		}
		/** The hooks this string hangs between are told (TripWireBlock.updateSource looks south and west, the hook looks along its line). */
		static void hooks(TickWorld w, Pos p) {
			for (Dir d : Dir.HORIZONTAL) { Pos q = p; for (int i = 0; i < 42; i++) { q = q.offset(d); BlockState s = w.get(q); if (S.is(s, "tripwire_hook")) { if (S.facing(s) == d.opposite()) Hook.look(w, q, s); break; } if (!S.is(s, "tripwire")) break; } }
		}
		@Override public void onPlace(TickWorld w, Pos p, BlockState s, BlockState old, boolean moved) { if (!old.name().equals(s.name())) hooks(w, p); }
		@Override public void onRemove(TickWorld w, Pos p, BlockState s, BlockState repl, boolean moved) { if (!moved && !repl.name().equals(s.name())) hooks(w, p); }
	}

	static final class Hook extends MachineBlock {
		Hook(String id) { super(id); }
		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos p, BlockState s, Dir side) { return S.bool(s, "powered") ? 15 : 0; }
		@Override public int strongPower(TickWorld w, Pos p, BlockState s, Dir side) { return S.bool(s, "powered") && S.facing(s) == side ? 15 : 0; }
		/** Is there a whole line to the other hook, and is something in it? Both ends are set alike. */
		static void look(TickWorld w, Pos p, BlockState s) {
			Dir f = S.facing(s); Pos q = p; boolean on = false; Pos other = null;
			for (int i = 1; i < 42; i++) {
				q = q.offset(f); BlockState t = w.get(q);
				if (S.is(t, "tripwire_hook")) { if (S.facing(t) == f.opposite() && i > 1) other = q; break; }
				if (!S.is(t, "tripwire")) break;
				on |= S.bool(t, "powered") && !S.bool(t, "disarmed");
			}
			set(w, p, s, other != null, on && other != null);
			if (other != null) set(w, other, w.get(other), true, on);
		}
		private static void set(TickWorld w, Pos p, BlockState s, boolean attached, boolean on) {
			if (S.bool(s, "attached") == attached && S.bool(s, "powered") == on) return;
			w.setBlock(p, S.with(S.with(s, "attached", attached), "powered", on), TickWorld.UPDATE_ALL);
			w.updateNeighborsAt(p); w.updateNeighborsAt(p.offset(S.facing(s).opposite()));
			w.event(SimEvent.Type.COMPONENT_CHANGED, p, "tripwire hook " + (on ? "on" : "off"));
		}
	}
}
