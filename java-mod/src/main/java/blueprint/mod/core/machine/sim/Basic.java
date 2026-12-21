package blueprint.mod.core.machine.sim;


/**
 * A block with no behaviour of its own: only its physical properties (collision, whether it conducts redstone,
 * whether a falling block or fluid may replace it, how pistons treat it). Every special block extends this, so the
 * properties come from one place ({@link BlockBehaviors#basic}).
 */
class Basic implements BlockBehavior {
	/** Physical properties of a block kind. {@code collision} is {minY, maxY} or null for none. */
	record Props(boolean conductor, double[] collision, boolean sturdyTop, boolean replaceable, PistonMove move, boolean blockEntity) {}

	final String shortName;
	final Props props;

	Basic(String shortName, Props props) { this.shortName = shortName; this.props = props; }

	@Override public boolean isConductor(BlockState s) { return props.conductor; }
	@Override public boolean blocksMotion(BlockState s) { return collisionY(s) != null; }
	@Override public double[] collisionY(BlockState s) {
		if (shortName.endsWith("_slab")) {
			String t = s.get("type");
			if ("top".equals(t)) return new double[]{0.5, 1};
			if ("double".equals(t)) return FULL;
			return new double[]{0, 0.5};
		}
		if (shortName.equals("snow")) {
			int layers = S.num(s, "layers", 1);
			return layers <= 1 ? null : new double[]{0, (layers - 1) / 8.0};
		}
		if (shortName.endsWith("_trapdoor")) {
			if (S.bool(s, "open")) return null;
			return "top".equals(s.get("half")) ? new double[]{13 / 16.0, 1} : new double[]{0, 3 / 16.0};
		}
		if (shortName.endsWith("_fence_gate") && S.bool(s, "open")) return null;
		return props.collision;
	}
	@Override public boolean sturdyTop(BlockState s) {
		if (shortName.endsWith("_slab")) return !"bottom".equals(s.get("type")) && s.get("type") != null;
		return props.sturdyTop;
	}
	@Override public boolean replaceable(BlockState s) {
		if (shortName.equals("snow")) return S.num(s, "layers", 1) == 1;
		return props.replaceable;
	}
	@Override public PistonMove pistonMove(BlockState s) { return props.move; }
	@Override public boolean hasBlockEntity(BlockState s) { return props.blockEntity; }
}
