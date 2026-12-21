package blueprint.mod.core.machine.sim;


import java.util.List;

/**
 * Rail blocks (Java's BaseRailBlock, RailBlock, PoweredRailBlock, DetectorRailBlock). Mechanic "rails".
 * <ul>
 * <li>Plain rail: picks its shape from the neighbouring rails (RailState), can curve and slope; at a T junction it
 * switches curve when a redstone source next to it changes.</li>
 * <li>Powered and activator rail: powered by a redstone signal or by a powered rail of the same kind in line with it,
 * up to 8 rails away (PoweredRailBlock.findPoweredRailSignal). Not quasi-connected.</li>
 * <li>Detector rail: powered while a minecart's box touches its inner area (0.2-0.8 across, 0-0.8 up), re-checked
 * every 20 gt; weak power 15 to all sides, strong power 15 down into the block below; comparators read a container
 * cart's fill level.</li>
 * </ul>
 * All rails break (and drop) when the block below no longer has a sturdy top, or, for a slope, the block on the high
 * side no longer has one.
 */
public final class Rails {
	private Rails() {}

	public static boolean isRail(BlockState s) {
		String n = s.name();
		return n.equals("minecraft:rail") || n.equals("minecraft:powered_rail") || n.equals("minecraft:detector_rail") || n.equals("minecraft:activator_rail");
	}

	/** Powered, detector and activator rails never curve. */
	static boolean isStraight(BlockState s) { return !s.name().equals("minecraft:rail"); }

	/** Java's Block.canSupportRigidBlock for the block at {@code p} (top face sturdy; hoppers count, their rim is full). */
	static boolean supportsRail(TickWorld w, Pos p) {
		BlockState s = w.get(p);
		if (s.isAir()) return false;
		if (s.name().equals("minecraft:hopper")) return true;
		return w.behavior(s).sturdyTop(s);
	}

	static boolean shouldBeRemoved(TickWorld w, Pos pos, RailShape shape) {
		if (!supportsRail(w, pos.down())) return true;
		return switch (shape) {
			case ASCENDING_EAST -> !supportsRail(w, pos.add(1, 0, 0));
			case ASCENDING_WEST -> !supportsRail(w, pos.add(-1, 0, 0));
			case ASCENDING_NORTH -> !supportsRail(w, pos.add(0, 0, -1));
			case ASCENDING_SOUTH -> !supportsRail(w, pos.add(0, 0, 1));
			default -> false;
		};
	}

	/** Recomputes a rail's shape from its neighbours (Java's BaseRailBlock.updateDir). */
	static BlockState updateDir(TickWorld w, Pos pos, BlockState s, boolean alwaysPlace) {
		return new RailState(w, pos, s).place(w.hasNeighborSignal(pos), alwaysPlace, RailShape.of(s)).state();
	}

	// ------------------------------------------------------------------------------------------- behaviours

	/** BaseRailBlock: no collision, not a conductor, pushable, breaks without support. */
	abstract static class Base implements BlockBehavior {
		final String id;
		final boolean straight;
		Base(String id) { this.id = id; this.straight = !id.equals("minecraft:rail"); }

		@Override public boolean blocksMotion(BlockState s) { return false; }
		@Override public double[] collisionY(BlockState s) { return null; }
		@Override public boolean sturdyTop(BlockState s) { return false; }
		@Override public float blastResistance(BlockState s) { return 0.7f; }
		@Override public int lightBlock(BlockState s) { return 0; }
		@Override public boolean spawnableOn(BlockState s) { return false; }
		@Override public PistonMove pistonMove(BlockState s) { return PistonMove.NORMAL; }

		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
			if (old.name().equals(s.name())) return;
			placed(w, pos, s, moved);
		}

		void placed(TickWorld w, Pos pos, BlockState s, boolean moved) {
			BlockState ns = updateDir(w, pos, s, true);
			if (straight && w.get(pos).name().equals(id)) w.neighborChanged(pos, pos);
		}

		@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
			if (moved || repl.name().equals(s.name())) return;
			if (RailShape.of(s).isAscending()) w.updateNeighborsAt(pos.up());
			if (straight) { w.updateNeighborsAt(pos); w.updateNeighborsAt(pos.down()); }
		}

		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			if (!w.get(pos).name().equals(id)) return;
			if (shouldBeRemoved(w, pos, RailShape.of(s))) {
				w.event(SimEvent.Type.BLOCK_BROKEN, pos, s + " (no support)");
				w.destroyBlock(pos, true);
				return;
			}
			updateState(w, pos, s, from);
		}

		/** Java's BaseRailBlock.updateState(state, level, pos, block): what a block update does to this rail. */
		void updateState(TickWorld w, Pos pos, BlockState s, Pos from) {}
	}

	/** RailBlock: re-picks its curve at a T junction when a redstone source next to it updates it. */
	static final class Plain extends Base {
		Plain(String id) { super(id); }
		@Override void updateState(TickWorld w, Pos pos, BlockState s, Pos from) {
			BlockState src = w.get(from);
			if (w.behavior(src).isSignalSource(w, src) && new RailState(w, pos, s).countPotentialConnections() == 3)
				updateDir(w, pos, s, false);
		}
	}

	/** PoweredRailBlock (powered rail and activator rail): power from redstone or from a powered rail in line, 8 deep. */
	static final class Powered extends Base {
		Powered(String id) { super(id); }

		@Override void updateState(TickWorld w, Pos pos, BlockState s, Pos from) {
			boolean was = "true".equals(s.get("powered"));
			boolean now = w.hasNeighborSignal(pos) || findPoweredRailSignal(w, pos, s, true, 0) || findPoweredRailSignal(w, pos, s, false, 0);
			if (now != was) {
				w.setBlock(pos, s.with("powered", String.valueOf(now)), TickWorld.UPDATE_ALL);
				w.updateNeighborsAt(pos.down());
				if (RailShape.of(s).isAscending()) w.updateNeighborsAt(pos.up());
				w.event(SimEvent.Type.COMPONENT_CHANGED, pos, s.shortName() + (now ? " powered" : " unpowered"));
			}
		}

		boolean findPoweredRailSignal(TickWorld w, Pos pos, BlockState s, boolean fwd, int depth) {
			if (depth >= 8) return false;
			int x = pos.x(), y = pos.y(), z = pos.z();
			boolean below = true;
			RailShape shape = RailShape.of(s);
			switch (shape) {
				case NORTH_SOUTH -> { if (fwd) z++; else z--; }
				case EAST_WEST -> { if (fwd) x--; else x++; }
				case ASCENDING_EAST -> { if (fwd) x--; else { x++; y++; below = false; } shape = RailShape.EAST_WEST; }
				case ASCENDING_WEST -> { if (fwd) { x--; y++; below = false; } else x++; shape = RailShape.EAST_WEST; }
				case ASCENDING_NORTH -> { if (fwd) z++; else { z--; y++; below = false; } shape = RailShape.NORTH_SOUTH; }
				case ASCENDING_SOUTH -> { if (fwd) { z++; y++; below = false; } else z--; shape = RailShape.NORTH_SOUTH; }
				default -> { return false; }
			}
			if (isSameRailWithPower(w, new Pos(x, y, z), fwd, depth, shape)) return true;
			return below && isSameRailWithPower(w, new Pos(x, y - 1, z), fwd, depth, shape);
		}

		private boolean isSameRailWithPower(TickWorld w, Pos p, boolean fwd, int depth, RailShape shape) {
			BlockState s = w.get(p);
			if (!s.name().equals(id)) return false;
			RailShape o = RailShape.of(s);
			if (shape == RailShape.EAST_WEST && (o == RailShape.NORTH_SOUTH || o == RailShape.ASCENDING_NORTH || o == RailShape.ASCENDING_SOUTH)) return false;
			if (shape == RailShape.NORTH_SOUTH && (o == RailShape.EAST_WEST || o == RailShape.ASCENDING_EAST || o == RailShape.ASCENDING_WEST)) return false;
			if (!"true".equals(s.get("powered"))) return false;
			return w.hasNeighborSignal(p) || findPoweredRailSignal(w, p, s, fwd, depth + 1);
		}
	}

	/** DetectorRailBlock. */
	static final class Detector extends Base {
		Detector(String id) { super(id); }

		@Override void placed(TickWorld w, Pos pos, BlockState s, boolean moved) {
			super.placed(w, pos, s, moved);
			BlockState now = w.get(pos);
			if (now.name().equals(id)) checkPressed(w, pos, now);
		}

		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return "true".equals(s.get("powered")) ? 15 : 0; }
		@Override public int strongPower(TickWorld w, Pos pos, BlockState s, Dir side) {
			return "true".equals(s.get("powered")) && side == Dir.UP ? 15 : 0;
		}
		@Override public boolean hasComparatorOutput(BlockState s) { return true; }
		@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) {
			if (!"true".equals(s.get("powered"))) return 0;
			for (Minecart c : cartsOn(w, pos)) if (c instanceof ContainerMinecart cc) return cc.inventory.signal();
			return 0;
		}

		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			if ("true".equals(s.get("powered"))) checkPressed(w, pos, s);
		}

		/** Called by a minecart whose box is in this block (Java's entityInside). */
		void entityInside(TickWorld w, Pos pos, BlockState s) { if (!"true".equals(s.get("powered"))) checkPressed(w, pos, s); }

		static List<Minecart> cartsOn(TickWorld w, Pos pos) {
			double[] area = {pos.x() + 0.2, pos.y(), pos.z() + 0.2, pos.x() + 0.8, pos.y() + 0.8, pos.z() + 0.8};
			return CartSystem.of(w).cartsIn(area);
		}

		void checkPressed(TickWorld w, Pos pos, BlockState s) {
			boolean was = "true".equals(s.get("powered"));
			boolean now = !cartsOn(w, pos).isEmpty();
			if (now != was) {
				BlockState ns = s.with("powered", String.valueOf(now));
				w.setBlock(pos, ns, TickWorld.UPDATE_ALL);
				for (Pos c : new RailState(w, pos, ns).connections) w.neighborChanged(c, pos);
				w.updateNeighborsAt(pos);
				w.updateNeighborsAt(pos.down());
				w.event(SimEvent.Type.COMPONENT_CHANGED, pos, "detector_rail " + (now ? "on" : "off"));
			}
			if (now) w.scheduleTick(pos, id, 20);
			updateComparators(w, pos);
		}
	}

	/** TickWorld.updateNeighbourForOutputSignal (package-private there): comparators beside it, or behind one conductor, re-read. */
	static void updateComparators(TickWorld w, Pos pos) {
		for (Dir d : Dir.HORIZONTAL) {
			Pos n = pos.offset(d);
			BlockState s = w.get(n);
			if (s.name().equals("minecraft:comparator")) w.neighborChanged(n, pos);
			else if (w.behavior(s).isConductor(s)) {
				Pos n2 = n.offset(d);
				if (w.get(n2).name().equals("minecraft:comparator")) w.neighborChanged(n2, pos);
			}
		}
	}
}
