package blueprint.mod.core.machine.sim;


import static blueprint.mod.core.machine.sim.Dir.*;

/**
 * Java's LiquidBlock for water and lava blocks: schedules fluid ticks ({@link FluidLogic} does the flowing) and turns
 * lava into obsidian, cobblestone or basalt when it touches water or blue ice (mechanic fluid_mixing).
 */
final class Liquid extends Basic {
	/** LiquidBlock.POSSIBLE_FLOW_DIRECTIONS; the neighbour checked is the opposite side of each. */
	private static final Dir[] FLOW_DIRS = {DOWN, SOUTH, NORTH, EAST, WEST};

	Liquid(String n, Basic.Props p) { super(n, p); }

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) { scheduleIfSpreading(w, pos, s); }
	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) { scheduleIfSpreading(w, pos, s); }

	@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
		FluidState fs = FluidState.of(s);
		if (fs.isSource() || FluidState.of(n).isSource()) w.scheduleFluidTick(pos, fs.key(), w.fluids.tickDelay(fs.type()));
		return s;
	}

	private void scheduleIfSpreading(TickWorld w, Pos pos, BlockState s) {
		if (!shouldSpreadLiquid(w, pos, s)) return;
		FluidState fs = FluidState.of(s);
		w.scheduleFluidTick(pos, fs.key(), w.fluids.tickDelay(fs.type()));
	}

	/** LiquidBlock.shouldSpreadLiquid: lava next to water (not below it) or over soul soil next to blue ice solidifies. */
	static boolean shouldSpreadLiquid(TickWorld w, Pos pos, BlockState s) {
		if (!s.isLava()) return true;
		boolean soulSoil = S.is(w.get(pos.down()), "soul_soil");
		for (Dir d : FLOW_DIRS) {
			Pos bp = pos.offset(d.opposite());
			if (w.fluidState(bp).isWater()) {
				boolean source = FluidState.of(s).isSource();
				BlockState made = BlockState.of(source ? "minecraft:obsidian" : "minecraft:cobblestone");
				w.setBlock(pos, made, TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_CREATED, pos, made + (source ? " (water touched a lava source)" : " (flowing lava touched water)"));
				return false;
			}
			if (soulSoil && S.is(w.get(bp), "blue_ice")) {
				w.setBlock(pos, BlockState.of("minecraft:basalt"), TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_CREATED, pos, "minecraft:basalt (lava over soul soil next to blue ice)");
				return false;
			}
		}
		return true;
	}
}
