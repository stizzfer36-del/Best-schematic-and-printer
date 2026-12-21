package blueprint.mod.core.machine.sim;


/**
 * How one kind of block reacts to the world, mirroring the hooks Java Edition's Block class has.
 * Directions follow Java Edition conventions: in {@link #weakPower}/{@link #strongPower} the {@code side} is the
 * direction from the block asking toward this block (so a repeater with facing=north answers side=north,
 * which is asked by the block south of it, where its output goes).
 */
public interface BlockBehavior {
	/** Java's PushReaction: how a piston treats the block. */
	enum PistonMove { NORMAL, DESTROY, BLOCK, PUSH_ONLY, IGNORE }

	double[] FULL = {0, 1};

	/** Block update ("neighborChanged"): a neighbour at {@code from} changed. */
	default void onNeighborUpdate(TickWorld w, Pos pos, BlockState state, Pos from) {}

	/** Shape update ("updateShape"): the neighbour in direction {@code toNeighbor} is now {@code neighbor}. Returns the new state. */
	default BlockState updateShape(TickWorld w, Pos pos, BlockState state, Dir toNeighbor, BlockState neighbor, Pos neighborPos) { return state; }

	default void onScheduledTick(TickWorld w, Pos pos, BlockState state) {}
	default void onRandomTick(TickWorld w, Pos pos, BlockState state) {}
	default boolean randomlyTicks(BlockState s) { return false; }

	/** Called when the state at {@code pos} becomes {@code state} (any change, like Java's onPlace). */
	default void onPlace(TickWorld w, Pos pos, BlockState state, BlockState old, boolean movedByPiston) {}
	/** Called when the state at {@code pos} stops being {@code state} (any change, like Java's onRemove). */
	default void onRemove(TickWorld w, Pos pos, BlockState state, BlockState replacement, boolean movedByPiston) {}

	/** Block event (pistons, note blocks); returns whether it did something. */
	default boolean onBlockEvent(TickWorld w, Pos pos, BlockState state, int id, int param) { return false; }

	/** A player right-click (levers, buttons, repeater delay, comparator mode). */
	default void use(TickWorld w, Pos pos, BlockState state) {}

	default boolean isSignalSource(TickWorld w, BlockState s) { return false; }
	/** Weak ("indirect") power this block gives the neighbour that sits opposite {@code side}. */
	default int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return 0; }
	/** Strong ("direct") power: power that also passes through the solid block it goes into. */
	default int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return 0; }
	/** Java's isRedstoneConductor: solid opaque full blocks carry power from strong sources. */
	default boolean isConductor(BlockState s) { return false; }

	default boolean hasComparatorOutput(BlockState s) { return false; }
	default int comparatorOutput(TickWorld w, Pos pos, BlockState s) { return 0; }

	default PistonMove pistonMove(BlockState s) { return PistonMove.NORMAL; }
	/** Blocks with block entities (chests, hoppers, furnaces, ...) can't be moved by pistons. */
	default boolean hasBlockEntity(BlockState s) { return false; }

	/** Whether entities and fluids are stopped by this block (Java blocksMotion). */
	default boolean blocksMotion(BlockState s) { return true; }
	/** Vertical extent {minY, maxY} of the block's collision box over the whole cell, or null for none. */
	default double[] collisionY(BlockState s) { return blocksMotion(s) ? FULL : null; }
	/** Whether the top face is sturdy (dust, torches, sugar-cane soil checks). */
	default boolean sturdyTop(BlockState s) { double[] c = collisionY(s); return c != null && c[1] >= 1.0 && c[0] <= 0; }
	/** Bone meal used on this block (player or dispenser); returns whether it was used up. */
	default boolean boneMeal(TickWorld w, Pos pos, BlockState state) { return false; }
	/** Blast resistance (Java's explosion resistance) for explosions. */
	default float blastResistance(BlockState s) { return blocksMotion(s) ? 6.0f : 0.0f; }
	/** Whether a mob can spawn standing on top of this block (Java's isValidSpawn for the common case). */
	default boolean spawnableOn(BlockState s) { return sturdyTop(s); }
	/** Light this block emits (0-15). */
	default int lightEmission(BlockState s) { return 0; }
	/** Whether this block lets light through (0 = transparent, 15 = opaque). */
	default int lightBlock(BlockState s) { return blocksMotion(s) ? 15 : 0; }

	/** Whether a falling block or fluid may replace this block. */
	default boolean replaceable(BlockState s) { return false; }
}
