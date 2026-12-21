package blueprint.mod.core.machine.sim;

/** Bubble columns. The blueprint holds plain water over soul sand or magma, as the game makes the bubbles itself, so they are worked out here. */
final class Bubbles {
	private Bubbles() {}
	/** 1: this cell pushes up (soul sand under an unbroken column of water sources), -1: it pulls down (magma), 0: none. */
	static int at(TickWorld w, Pos p) {
		if (!w.hasBubbles) return 0;
		for (int i = 0; i < 320; i++, p = p.down()) {
			BlockState s = w.get(p);
			if (s.isWater() && S.num(s, "level", 0) == 0 || S.is(s, "bubble_column")) continue;
			return i == 0 ? 0 : S.is(s, "soul_sand") ? 1 : S.is(s, "magma_block") ? -1 : 0;
		}
		return 0;
	}
}
