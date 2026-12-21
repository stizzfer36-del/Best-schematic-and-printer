package blueprint.mod.core.machine.sim;


import java.util.*;

import static blueprint.mod.core.machine.sim.Dir.*;

/** Redstone dust, torches, the redstone block, levers and buttons, following Java Edition's block classes. */
final class Redstone {
	private Redstone() {}

	/** Whether a block's face toward {@code side} can hold an attached component (simplified: full top/side faces). */
	static boolean supports(TickWorld w, Pos p, Dir face) {
		BlockState s = w.get(p);
		BlockBehavior b = w.behavior(s);
		if (face == UP) return b.sturdyTop(s);
		double[] c = b.collisionY(s);
		return c != null && c[0] <= 0 && c[1] >= 1 && b.isConductor(s) || S.is(s, "observer") || S.is(s, "piston") || S.is(s, "sticky_piston")
				|| S.is(s, "redstone_block") || S.is(s, "glass") || s.shortName().endsWith("_glass") || S.is(s, "hopper") && face != DOWN;
	}

	/**
	 * Iteration order of a java.util.HashSet holding these positions (Java's BlockPos hash, table of 16), which is
	 * the "locational" order redstone dust updates its neighbours in (mechanic redstone_dust).
	 */
	static List<Pos> hashSetOrder(List<Pos> in) {
		LinkedHashSet<Pos> unique = new LinkedHashSet<>(in);
		int cap = 16;
		while (unique.size() > cap * 3 / 4) cap *= 2;
		final int mask = cap - 1;
		List<Pos> out = new ArrayList<>(unique);
		out.sort(Comparator.comparingInt(p -> { int h = (p.y() + p.z() * 31) * 31 + p.x(); return (h ^ (h >>> 16)) & mask; }));
		return out;
	}

	// ------------------------------------------------------------------------------------------ dust

	/** RedStoneWireBlock with Java's default (non-experimental) wire evaluator. Mechanic redstone_dust. */
	static final class Wire extends Basic {
		Wire(String n, Basic.Props p) { super(n, p); }

		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return w.wireSignals; }

		static String side(BlockState s, Dir d) { String v = s.get(d.id()); return v == null ? "none" : v; }
		static boolean connected(BlockState s, Dir d) { return !"none".equals(side(s, d)); }
		static boolean isDot(BlockState s) { for (Dir d : HORIZONTAL) if (connected(s, d)) return false; return true; }

		static boolean shouldConnectTo(BlockState s, Dir dir, TickWorld w) {
			if (S.is(s, "redstone_wire")) return true;
			if (S.is(s, "repeater")) { Dir f = S.facing(s); return f == dir || f.opposite() == dir; }
			if (S.is(s, "observer")) return dir == S.facing(s);
			return dir != null && w.behavior(s).isSignalSource(w, s);
		}

		static boolean canSurviveOn(TickWorld w, Pos below) { BlockState b = w.get(below); return w.behavior(b).sturdyTop(b) || S.is(b, "hopper"); }

		String connectingSide(TickWorld w, Pos pos, Dir dir, boolean nonNormalCubeAbove) {
			Pos bp = pos.offset(dir);
			BlockState bs = w.get(bp);
			if (nonNormalCubeAbove) {
				boolean flag = bs.shortName().endsWith("_trapdoor") || w.behavior(bs).sturdyTop(bs) || S.is(bs, "hopper");
				if (flag && shouldConnectTo(w.get(bp.up()), null, w)) {
					double[] c = w.behavior(bs).collisionY(bs);
					return c != null && c[0] <= 0 && c[1] >= 1 ? "up" : "side";
				}
			}
			return !shouldConnectTo(bs, dir, w) && (w.behavior(bs).isConductor(bs) || !shouldConnectTo(w.get(bp.down()), null, w)) ? "none" : "side";
		}

		/** Java getConnectionState: recomputes all four sides, then extends a single line to both ends. */
		BlockState connectionState(TickWorld w, BlockState state, Pos pos) {
			boolean wasDot = isDot(state);
			BlockState s = state;
			boolean aboveConductor = w.isConductor(pos.up());
			for (Dir d : HORIZONTAL) s = s.with(d.id(), connectingSide(w, pos, d, !aboveConductor));
			if (!wasDot || !isDot(s)) {
				boolean west = connected(s, WEST), east = connected(s, EAST), north = connected(s, NORTH), south = connected(s, SOUTH);
				boolean noEW = !east && !west, noNS = !south && !north;
				if (!west && noNS) s = s.with("west", "side");
				if (!east && noNS) s = s.with("east", "side");
				if (!north && noEW) s = s.with("north", "side");
				if (!south && noEW) s = s.with("south", "side");
			}
			return s;
		}

		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) {
			if (!w.wireSignals || side == DOWN) return 0;
			int p = S.num(s, "power", 0);
			if (p == 0) return 0;
			return side != UP && !connected(connectionState(w, s, pos), side.opposite()) ? 0 : p;
		}
		@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return w.wireSignals ? weakPower(w, pos, s, side) : 0; }

		int calculateTargetStrength(TickWorld w, Pos pos) {
			w.wireSignals = false;
			int i = w.getBestNeighborSignal(pos);
			w.wireSignals = true;
			int j = 0;
			if (i < 15) {
				boolean aboveConductor = w.isConductor(pos.up());
				for (Dir d : HORIZONTAL) {
					Pos bp = pos.offset(d);
					BlockState bs = w.get(bp);
					j = Math.max(j, wirePower(bs));
					if (w.behavior(bs).isConductor(bs) && !aboveConductor) j = Math.max(j, wirePower(w.get(bp.up())));
					else if (!w.behavior(bs).isConductor(bs)) j = Math.max(j, wirePower(w.get(bp.down())));
				}
			}
			return Math.max(i, j - 1);
		}
		static int wirePower(BlockState s) { return S.is(s, "redstone_wire") ? S.num(s, "power", 0) : 0; }

		void updatePowerStrength(TickWorld w, Pos pos, BlockState state) {
			int i = calculateTargetStrength(w, pos);
			if (S.num(state, "power", 0) != i) {
				if (w.get(pos).equals(state)) w.setBlock(pos, S.with(state, "power", i), TickWorld.UPDATE_CLIENTS);
				List<Pos> set = new ArrayList<>();
				set.add(pos);
				for (Dir d : Dir.values()) set.add(pos.offset(d));
				for (Pos p : hashSetOrder(set)) w.updateNeighborsAt(p);
			}
		}

		private void checkCornerChangeAt(TickWorld w, Pos p) {
			if (S.is(w.get(p), "redstone_wire")) {
				w.updateNeighborsAt(p);
				for (Dir d : Dir.values()) w.updateNeighborsAt(p.offset(d));
			}
		}

		private void updateNeighborsOfNeighboringWires(TickWorld w, Pos pos) {
			for (Dir d : HORIZONTAL_JAVA) checkCornerChangeAt(w, pos.offset(d));
			for (Dir d : HORIZONTAL_JAVA) {
				Pos bp = pos.offset(d);
				if (w.isConductor(bp)) checkCornerChangeAt(w, bp.up()); else checkCornerChangeAt(w, bp.down());
			}
		}

		@Override public void onPlace(TickWorld w, Pos pos, BlockState state, BlockState old, boolean moved) {
			if (S.is(old, "redstone_wire")) return;
			updatePowerStrength(w, pos, state);
			w.updateNeighborsAt(pos.up());
			w.updateNeighborsAt(pos.down());
			updateNeighborsOfNeighboringWires(w, pos);
		}

		@Override public void onRemove(TickWorld w, Pos pos, BlockState state, BlockState repl, boolean moved) {
			if (moved || S.is(repl, "redstone_wire")) return;
			for (Dir d : Dir.values()) w.updateNeighborsAt(pos.offset(d));
			updatePowerStrength(w, pos, state);
			updateNeighborsOfNeighboringWires(w, pos);
		}

		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState state, Pos from) {
			if (!canSurviveOn(w, pos.down())) { w.destroyBlock(pos, true); return; }
			updatePowerStrength(w, pos, state);
		}

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == DOWN) return canSurviveOn(w, np) ? s : BlockState.AIR;
			return connectionState(w, s, pos);
		}
	}

	/** Direction.Plane.HORIZONTAL in Java's iteration order. */
	static final Dir[] HORIZONTAL_JAVA = {NORTH, EAST, SOUTH, WEST};

	// ------------------------------------------------------------------------------------------ torch

	/** RedstoneTorchBlock / RedstoneWallTorchBlock: turns off 2 gt after its support is powered. Mechanic redstone_torch. */
	static final class Torch extends Basic {
		final boolean wall;
		Torch(String n, Basic.Props p, boolean wall) { super(n, p); this.wall = wall; }

		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) {
			if (!S.bool(s, "lit", true)) return 0;
			if (wall) return S.facing(s) != side ? 15 : 0;
			return side != UP ? 15 : 0;
		}
		@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return side == DOWN ? weakPower(w, pos, s, side) : 0; }

		Dir supportDir(BlockState s) { return wall ? S.facing(s).opposite() : DOWN; }
		boolean hasNeighborSignal(TickWorld w, Pos pos, BlockState s) { Dir d = supportDir(s); return w.hasSignal(pos.offset(d), d); }

		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
			for (Dir d : Dir.values()) w.updateNeighborsAt(pos.offset(d));
		}
		@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
			if (!moved) for (Dir d : Dir.values()) w.updateNeighborsAt(pos.offset(d));
		}
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			if (S.bool(s, "lit", true) == hasNeighborSignal(w, pos, s) && !w.willTickThisTick(pos, s.name())) w.scheduleTick(pos, s.name(), 2);
		}
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			boolean powered = hasNeighborSignal(w, pos, s);
			boolean lit = S.bool(s, "lit", true);
			if (lit && powered) { w.setBlock(pos, S.with(s, "lit", false), TickWorld.UPDATE_ALL); w.event(SimEvent.Type.COMPONENT_CHANGED, pos, "torch off"); }
			else if (!lit && !powered) { w.setBlock(pos, S.with(s, "lit", true), TickWorld.UPDATE_ALL); w.event(SimEvent.Type.COMPONENT_CHANGED, pos, "torch on"); }
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			Dir sd = supportDir(s);
			if (to == sd && !supports(w, np, sd.opposite())) return BlockState.AIR;
			return s;
		}
	}

	// ------------------------------------------------------------------------------------------ redstone block

	/** Block of redstone: weak power 15 to all six sides, no strong power, not a conductor. Mechanic redstone_block. */
	static final class Block extends Basic {
		Block(String n, Basic.Props p) { super(n, p); }
		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return 15; }
	}

	// ------------------------------------------------------------------------------------------ lever and button

	/** FaceAttachedHorizontalDirectionalBlock.getConnectedDirection: from the support block toward the component. */
	static Dir connectedDirection(BlockState s) {
		String face = s.get("face");
		if ("ceiling".equals(face)) return DOWN;
		if ("floor".equals(face)) return UP;
		return S.facing(s);
	}

	/** Lever (mechanic lever) and the shared parts of buttons. */
	static class Lever extends Basic {
		Lever(String n, Basic.Props p) { super(n, p); }

		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return S.bool(s, "powered") ? 15 : 0; }
		@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) { return S.bool(s, "powered") && connectedDirection(s) == side ? 15 : 0; }

		void updateNeighbours(TickWorld w, Pos pos, BlockState s) {
			w.updateNeighborsAt(pos);
			w.updateNeighborsAt(pos.offset(connectedDirection(s).opposite()));
		}

		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			BlockState ns = S.with(s, "powered", !S.bool(s, "powered"));
			w.setBlock(pos, ns, TickWorld.UPDATE_ALL);
			updateNeighbours(w, pos, ns);
			w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + (S.bool(ns, "powered") ? " on" : " off"));
		}

		@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
			if (!moved && !repl.name().equals(s.name()) && S.bool(s, "powered")) updateNeighbours(w, pos, s);
		}

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			Dir sd = connectedDirection(s).opposite();
			if (to == sd && !supports(w, np, sd.opposite())) return BlockState.AIR;
			return s;
		}
	}

	/** ButtonBlock: stone/polished blackstone 20 gt, wooden 30 gt (mechanic button). Arrows are not simulated. */
	static final class Button extends Lever {
		final int pressTicks;
		Button(String n, Basic.Props p, int pressTicks) { super(n, p); this.pressTicks = pressTicks; }

		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			if (S.bool(s, "powered")) return;
			BlockState ns = S.with(s, "powered", true);
			w.setBlock(pos, ns, TickWorld.UPDATE_ALL);
			updateNeighbours(w, pos, ns);
			w.scheduleTick(pos, s.name(), pressTicks);
			w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + " pressed");
		}

		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			if (!S.bool(s, "powered")) return;
			BlockState ns = S.with(s, "powered", false);
			w.setBlock(pos, ns, TickWorld.UPDATE_ALL);
			updateNeighbours(w, pos, ns);
			w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + " released");
		}
	}
}
