package blueprint.mod.core.machine.sim;


import java.util.*;

import static blueprint.mod.core.machine.sim.Dir.*;

/**
 * Java's FlowingFluid algorithm for water (5 gt, drop-off 1, slope search 4, infinite sources) and overworld lava
 * (30 gt, often 4x slower when rising, drop-off 2, slope search 2). Simplified: face shapes of partial blocks are not
 * checked (canPassThroughWall is always true); waterloggable blocks act as walls to flowing fluid as in Java.
 */
final class FluidLogic {
	private final TickWorld w;
	FluidLogic(TickWorld w) { this.w = w; }

	int tickDelay(String type) { return FluidState.LAVA.equals(type) ? 30 : 5; }
	int dropOff(String type) { return FluidState.LAVA.equals(type) ? 2 : 1; }
	int slopeFindDistance(String type) { return FluidState.LAVA.equals(type) ? 2 : 4; }
	boolean canConvertToSource(String type) { return FluidState.WATER.equals(type); }

	void tick(Pos pos, FluidState fs) {
		String type = fs.type();
		if (!fs.isSource()) {
			FluidState ns = getNewLiquid(type, pos, w.get(pos));
			int delay = spreadDelay(type, pos, fs, ns);
			if (ns.isEmpty()) {
				fs = ns;
				w.setBlock(pos, BlockState.AIR, TickWorld.UPDATE_ALL);
			} else if (!ns.equals(fs)) {
				fs = ns;
				BlockState bs = ns.legacy();
				w.setBlock(pos, bs, TickWorld.UPDATE_CLIENTS);
				w.scheduleFluidTick(pos, ns.key(), delay);
				w.updateNeighborsAt(pos);
			}
		}
		spread(type, pos, fs);
	}

	private int spreadDelay(String type, Pos pos, FluidState cur, FluidState ns) {
		int i = tickDelay(type);
		if (FluidState.LAVA.equals(type) && !cur.isEmpty() && !ns.isEmpty() && !cur.falling() && !ns.falling()
				&& height(ns, pos) > height(cur, pos) && w.random.nextInt(4) != 0) i *= 4;
		return i;
	}

	float height(FluidState fs, Pos pos) {
		if (fs.isEmpty()) return 0;
		return w.fluidState(pos.up()).is(fs.type()) ? 1.0F : fs.ownHeight();
	}

	FluidState getNewLiquid(String type, Pos pos, BlockState bs) {
		int max = 0, sources = 0;
		for (Dir d : HORIZONTAL) {
			FluidState fs = w.fluidState(pos.offset(d));
			if (fs.is(type)) { if (fs.isSource()) sources++; max = Math.max(max, fs.amount()); }
		}
		if (canConvertToSource(type) && sources >= 2) {
			BlockState below = w.get(pos.down());
			FluidState fb = FluidState.of(below);
			if (w.behavior(below).blocksMotion(below) && !below.isFluid() || (fb.is(type) && fb.isSource())) return FluidState.sourceOf(type);
		}
		if (w.fluidState(pos.up()).is(type)) return FluidState.flowing(type, 8, true);
		int k = max - dropOff(type);
		return k <= 0 ? FluidState.EMPTY : FluidState.flowing(type, k, false);
	}

	private void spread(String type, Pos pos, FluidState fs) {
		if (fs.isEmpty()) return;
		BlockState bs = w.get(pos);
		Pos below = pos.down();
		BlockState bbs = w.get(below);
		FluidState nf = getNewLiquid(type, below, bbs);
		if (canSpreadTo(below, bbs, DOWN, nf)) {
			spreadTo(type, below, bbs, DOWN, nf);
			if (sourceNeighborCount(type, pos) >= 3) spreadToSides(type, pos, fs, bs);
		} else if (fs.isSource() || !isWaterHole(type, FluidState.flowing(type, 1, false), below, bbs)) {
			spreadToSides(type, pos, fs, bs);
		}
	}

	private int sourceNeighborCount(String type, Pos pos) {
		int n = 0;
		for (Dir d : HORIZONTAL) { FluidState f = w.fluidState(pos.offset(d)); if (f.is(type) && f.isSource()) n++; }
		return n;
	}

	private void spreadToSides(String type, Pos pos, FluidState fs, BlockState bs) {
		int i = fs.amount() - dropOff(type);
		if (fs.falling()) i = 7;
		if (i <= 0) return;
		for (var e : getSpread(type, pos).entrySet()) {
			Pos bp = pos.offset(e.getKey());
			BlockState b1 = w.get(bp);
			if (canSpreadTo(bp, b1, e.getKey(), e.getValue())) spreadTo(type, bp, b1, e.getKey(), e.getValue());
		}
	}

	private Map<Dir, FluidState> getSpread(String type, Pos pos) {
		int best = 1000;
		EnumMap<Dir, FluidState> map = new EnumMap<>(Dir.class);
		FluidState flowing = FluidState.flowing(type, 1, false);
		for (Dir d : HORIZONTAL) {
			Pos bp = pos.offset(d);
			BlockState b1 = w.get(bp);
			FluidState nf = getNewLiquid(type, bp, b1);
			if (canPassThrough(type, nf.isEmpty() ? flowing : nf, b1)) {
				boolean hole = isWaterHole(type, flowing, bp.down(), w.get(bp.down()));
				int j = hole ? 0 : slopeDistance(type, bp, 1, d.opposite());
				if (j < best) map.clear();
				if (j <= best) { map.put(d, nf); best = j; }
			}
		}
		return map;
	}

	private int slopeDistance(String type, Pos pos, int depth, Dir from) {
		int i = 1000;
		FluidState flowing = FluidState.flowing(type, 1, false);
		for (Dir d : HORIZONTAL) {
			if (d == from) continue;
			Pos bp = pos.offset(d);
			BlockState bs = w.get(bp);
			if (canPassThrough(type, flowing, bs)) {
				if (isWaterHole(type, flowing, bp.down(), w.get(bp.down()))) return depth;
				if (depth < slopeFindDistance(type)) i = Math.min(i, slopeDistance(type, bp, depth + 1, d.opposite()));
			}
		}
		return i;
	}

	private boolean canPassThrough(String type, FluidState fluid, BlockState to) {
		FluidState tf = FluidState.of(to);
		return !(tf.is(type) && tf.isSource()) && canHoldFluid(to, fluid);
	}

	private boolean isWaterHole(String type, FluidState fluid, Pos below, BlockState belowState) {
		return FluidState.of(belowState).is(type) || canHoldFluid(belowState, fluid);
	}

	boolean canHoldFluid(BlockState s, FluidState fluid) {
		if (fluid.isEmpty()) return false;
		if (S.waterloggable(s)) return fluid.isWater() && fluid.isSource() && !S.waterlogged(s);
		String n = s.shortName();
		if (n.endsWith("_door") || n.endsWith("_sign") || n.equals("ladder") || n.equals("sugar_cane") || n.equals("bubble_column")
				|| n.equals("nether_portal") || n.equals("end_portal") || n.equals("end_gateway") || n.equals("structure_void")
				|| n.equals("kelp") || n.equals("kelp_plant") || n.equals("seagrass") || n.equals("tall_seagrass")) return false;
		return !w.behavior(s).blocksMotion(s);
	}

	private boolean canBeReplacedWith(FluidState target, BlockState targetState, Pos targetPos, FluidState incoming, Dir dir) {
		if (target.isEmpty()) return true;
		if (target.isWater()) return dir == DOWN && !incoming.isWater();
		if (target.isLava()) return height(target, targetPos) >= 0.44444445F && incoming.isWater();
		return false;
	}

	private boolean canSpreadTo(Pos to, BlockState toState, Dir dir, FluidState fluid) {
		if (fluid.isEmpty()) return false;
		if (w.outside(to)) { w.spilled = true; return false; }
		return canBeReplacedWith(FluidState.of(toState), toState, to, fluid, dir) && canHoldFluid(toState, fluid);
	}

	private void spreadTo(String type, Pos pos, BlockState bs, Dir dir, FluidState fs) {
		if (FluidState.LAVA.equals(type) && dir == DOWN && FluidState.of(bs).isWater()) {
			if (bs.isFluid()) {
				w.setBlock(pos, BlockState.of("minecraft:stone"), TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_CREATED, pos, "minecraft:stone (lava flowed down into water)");
			}
			return;
		}
		if (S.waterloggable(bs)) {
			if (fs.isWater() && fs.isSource() && !S.waterlogged(bs)) {
				w.setBlock(pos, S.with(bs, "waterlogged", true), TickWorld.UPDATE_ALL);
				w.scheduleFluidTick(pos, fs.key(), tickDelay(type));
			}
			return;
		}
		if (!bs.isAir() && !bs.isFluid()) {
			w.event(SimEvent.Type.BLOCK_BROKEN, pos, bs + " (washed away by " + type + ")");
			if (FluidState.WATER.equals(type)) w.dropResources(bs, pos);
		}
		boolean was = FluidState.of(bs).is(type);
		w.setBlock(pos, fs.legacy(), TickWorld.UPDATE_ALL);
		if (!was) w.event(SimEvent.Type.FLUID_SPREAD, pos, fs.legacy().toString());
	}

	/** Java's FlowingFluid.getFlow (without the falling-water wall check): the current direction items are pushed. */
	double[] flow(Pos pos, FluidState fs) {
		double dx = 0, dz = 0;
		for (Dir d : HORIZONTAL) {
			Pos bp = pos.offset(d);
			FluidState f = w.fluidState(bp);
			if (!(f.isEmpty() || f.is(fs.type()))) continue;
			float h = f.ownHeight(), diff = 0;
			if (h == 0) {
				BlockState bs = w.get(bp);
				if (!w.behavior(bs).blocksMotion(bs)) {
					FluidState fb = w.fluidState(bp.down());
					if (fb.is(fs.type()) && fb.ownHeight() > 0) diff = fs.ownHeight() - (fb.ownHeight() - 0.8888889F);
				}
			} else diff = fs.ownHeight() - h;
			dx += d.dx * diff; dz += d.dz * diff;
		}
		double len = Math.sqrt(dx * dx + dz * dz);
		return len < 1e-9 ? new double[]{0, 0, 0} : new double[]{dx / len, 0, dz / len};
	}
}
