package blueprint.mod.core.machine.sim;

/**
 * BasePressurePlateBlock: pressed while something stands on it, looked at again every 20 gt (weighted ones every 10 gt).
 * Wooden plates feel everything, stone ones only mobs and players, weighted ones count entities: light 1 each up to 15, heavy 1 per ten.
 */
final class PressurePlate extends MachineBlock {
	enum Kind { EVERYTHING, MOBS, LIGHT, HEAVY }
	private final Kind kind;
	PressurePlate(String id, Kind kind) { super(id); this.kind = kind; }

	private boolean weighted() { return kind == Kind.LIGHT || kind == Kind.HEAVY; }
	private int now(BlockState s) { return weighted() ? S.num(s, "power", 0) : S.bool(s, "powered") ? 15 : 0; }
	@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
	@Override public int weakPower(TickWorld w, Pos p, BlockState s, Dir side) { return now(s); }
	@Override public int strongPower(TickWorld w, Pos p, BlockState s, Dir side) { return side == Dir.UP ? now(s) : 0; }
	@Override public BlockState updateShape(TickWorld w, Pos p, BlockState s, Dir to, BlockState n, Pos np) { return to == Dir.DOWN && !w.behavior(n).sturdyTop(n) && !S.is(n, "hopper") ? BlockState.AIR : s; }

	private int feels(TickWorld w, Pos p) {
		double[] b = {p.x() + .0625, p.y(), p.z() + .0625, p.x() + .9375, p.y() + .25, p.z() + .9375};
		int n = Triggers.count(w, b, kind != Kind.MOBS, kind == Kind.MOBS);
		int most = kind == Kind.LIGHT ? 15 : 150;
		return n == 0 ? 0 : !weighted() ? 15 : (int) Math.ceil(Math.min(n, most) / (float) most * 15);
	}
	void inside(TickWorld w, Pos p, BlockState s) { if (now(s) == 0) check(w, p, s, 0); }
	@Override public void onScheduledTick(TickWorld w, Pos p, BlockState s) { if (now(s) > 0) check(w, p, s, now(s)); }
	private void check(TickWorld w, Pos p, BlockState s, int was) {
		int is = feels(w, p);
		if (is != was) {
			w.setBlock(p, weighted() ? S.with(s, "power", is) : S.with(s, "powered", is > 0), TickWorld.UPDATE_CLIENTS);
			w.updateNeighborsAt(p); w.updateNeighborsAt(p.down());
			w.event(SimEvent.Type.COMPONENT_CHANGED, p, shortName + " " + is);
		}
		if (is > 0) w.scheduleTick(p, s.name(), weighted() ? 10 : 20);
	}
	@Override public void onRemove(TickWorld w, Pos p, BlockState s, BlockState repl, boolean moved) { if (!moved && now(s) > 0 && !repl.name().equals(s.name())) { w.updateNeighborsAt(p); w.updateNeighborsAt(p.down()); } }
}
