package blueprint.mod.core.machine.sim;

/** Forwards every hook to another behaviour; a subclass changes only what it adds. */
class Delegating implements BlockBehavior {
	final BlockBehavior base;
	Delegating(BlockBehavior base) { this.base = base; }

	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState state, Pos from) { base.onNeighborUpdate(w, pos, state, from); }
	@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState state, Dir to, BlockState n, Pos np) { return base.updateShape(w, pos, state, to, n, np); }
	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState state) { base.onScheduledTick(w, pos, state); }
	@Override public void onRandomTick(TickWorld w, Pos pos, BlockState state) { base.onRandomTick(w, pos, state); }
	@Override public boolean randomlyTicks(BlockState s) { return base.randomlyTicks(s); }
	@Override public void onPlace(TickWorld w, Pos pos, BlockState state, BlockState old, boolean moved) { base.onPlace(w, pos, state, old, moved); }
	@Override public void onRemove(TickWorld w, Pos pos, BlockState state, BlockState repl, boolean moved) { base.onRemove(w, pos, state, repl, moved); }
	@Override public boolean onBlockEvent(TickWorld w, Pos pos, BlockState state, int id, int param) { return base.onBlockEvent(w, pos, state, id, param); }
	@Override public void use(TickWorld w, Pos pos, BlockState state) { base.use(w, pos, state); }
	@Override public boolean isSignalSource(TickWorld w, BlockState s) { return base.isSignalSource(w, s); }
	@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return base.weakPower(w, pos, s, side); }
	@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return base.strongPower(w, pos, s, side); }
	@Override public boolean isConductor(BlockState s) { return base.isConductor(s); }
	@Override public boolean hasComparatorOutput(BlockState s) { return base.hasComparatorOutput(s); }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { return base.comparatorOutput(w, pos, s); }
	@Override public PistonMove pistonMove(BlockState s) { return base.pistonMove(s); }
	@Override public boolean hasBlockEntity(BlockState s) { return base.hasBlockEntity(s); }
	@Override public boolean blocksMotion(BlockState s) { return base.blocksMotion(s); }
	@Override public double[] collisionY(BlockState s) { return base.collisionY(s); }
	@Override public boolean sturdyTop(BlockState s) { return base.sturdyTop(s); }
	@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState state) { return base.boneMeal(w, pos, state); }
	@Override public float blastResistance(BlockState s) { return base.blastResistance(s); }
	@Override public boolean spawnableOn(BlockState s) { return base.spawnableOn(s); }
	@Override public int lightEmission(BlockState s) { return base.lightEmission(s); }
	@Override public int lightBlock(BlockState s) { return base.lightBlock(s); }
	@Override public boolean replaceable(BlockState s) { return base.replaceable(s); }
}
