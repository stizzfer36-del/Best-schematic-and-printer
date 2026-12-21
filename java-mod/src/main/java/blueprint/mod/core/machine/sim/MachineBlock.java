package blueprint.mod.core.machine.sim;


/**
 * Base for the machine module's block behaviours. Physical properties (collision, conductor, piston reaction, block
 * entity) come from the simulator's built-in behaviour for the same id, so registering a behaviour only adds logic.
 */
abstract class MachineBlock implements BlockBehavior {
	final String id, shortName;
	final BlockBehavior base;

	MachineBlock(String id) {
		this.id = S.ns(id);
		this.shortName = S.shortId(this.id);
		this.base = BlockBehaviors.builtin(this.id);
	}

	@Override public boolean isConductor(BlockState s) { return base.isConductor(s); }
	@Override public boolean blocksMotion(BlockState s) { return collisionY(s) != null; }
	@Override public double[] collisionY(BlockState s) { return base.collisionY(s); }
	@Override public boolean sturdyTop(BlockState s) { return base.sturdyTop(s); }
	@Override public PistonMove pistonMove(BlockState s) { return base.pistonMove(s); }
	@Override public boolean hasBlockEntity(BlockState s) { return base.hasBlockEntity(s); }
	@Override public float blastResistance(BlockState s) { return base.blastResistance(s); }
	@Override public boolean spawnableOn(BlockState s) { return base.spawnableOn(s); }
	@Override public int lightBlock(BlockState s) { return base.lightBlock(s); }
	@Override public boolean replaceable(BlockState s) { return base.replaceable(s); }
	@Override public int lightEmission(BlockState s) { return base.lightEmission(s); }
}
