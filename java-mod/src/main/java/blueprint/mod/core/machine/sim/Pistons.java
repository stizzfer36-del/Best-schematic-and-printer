package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Java's PistonBaseBlock, PistonHeadBlock, MovingPistonBlock and PistonStructureResolver (mechanics piston_push,
 * piston_pull, slime_honey_sticky, quasi_connectivity). Pistons act through block events: id 0 extends, id 1 retracts,
 * id 2 retracts after a short pulse (the sticky piston then drops, "spits", the block it was pushing).
 */
final class Pistons {
	private Pistons() {}

	static final int MAX_PUSH = 12; // mechanic piston_push: push_limit 12

	static boolean isPiston(BlockState s) { return S.is(s, "piston") || S.is(s, "sticky_piston"); }

	/** PistonBaseBlock.isPushable. {@code moveDir} is where the block would go; {@code pistonFacing} the piston's facing. */
	static boolean isPushable(TickWorld w, BlockState s, Pos pos, Dir moveDir, boolean allowDestroy, Dir pistonFacing) {
		if (s.isAir()) return true;
		String n = s.shortName();
		if (n.equals("obsidian") || n.equals("crying_obsidian") || n.equals("respawn_anchor") || n.equals("reinforced_deepslate")) return false;
		if (isPiston(s)) return !S.bool(s, "extended");
		BlockBehavior b = w.behavior(s);
		switch (b.pistonMove(s)) {
			case BLOCK: return false;
			case DESTROY: return allowDestroy;
			case PUSH_ONLY: return moveDir == pistonFacing;
			default: break;
		}
		return !b.hasBlockEntity(s);
	}

	// ------------------------------------------------------------------------------------------------ resolver

	/** PistonStructureResolver: which blocks move and which are destroyed. */
	static final class Structure {
		final TickWorld w;
		final Pos pistonPos, startPos;
		final Dir pistonDirection, pushDirection;
		final boolean extending;
		final List<Pos> toPush = new ArrayList<>(), toDestroy = new ArrayList<>();

		Structure(TickWorld w, Pos pistonPos, Dir pistonDirection, boolean extending) {
			this.w = w; this.pistonPos = pistonPos; this.pistonDirection = pistonDirection; this.extending = extending;
			if (extending) { pushDirection = pistonDirection; startPos = pistonPos.offset(pistonDirection); }
			else { pushDirection = pistonDirection.opposite(); startPos = pistonPos.offset(pistonDirection).offset(pistonDirection); }
		}

		static boolean isSticky(BlockState s) { return S.is(s, "slime_block") || S.is(s, "honey_block"); }
		static boolean canStickToEachOther(BlockState a, BlockState b) {
			if (S.is(a, "honey_block") && S.is(b, "slime_block")) return false;
			if (S.is(a, "slime_block") && S.is(b, "honey_block")) return false;
			return isSticky(a) || isSticky(b);
		}

		boolean resolve() {
			toPush.clear(); toDestroy.clear();
			BlockState s = w.get(startPos);
			if (!isPushable(w, s, startPos, pushDirection, false, pistonDirection)) {
				if (extending && w.behavior(s).pistonMove(s) == BlockBehavior.PistonMove.DESTROY) { toDestroy.add(startPos); return true; }
				return false;
			}
			if (!addBlockLine(startPos, pushDirection)) return false;
			for (int i = 0; i < toPush.size(); i++) {
				Pos p = toPush.get(i);
				if (isSticky(w.get(p)) && !addBranchingBlocks(p)) return false;
			}
			return true;
		}

		private boolean addBlockLine(Pos origin, Dir direction) {
			BlockState s = w.get(origin);
			if (s.isAir()) return true;
			if (!isPushable(w, s, origin, pushDirection, false, direction)) return true;
			if (origin.equals(pistonPos)) return true;
			if (toPush.contains(origin)) return true;
			int i = 1;
			if (i + toPush.size() > MAX_PUSH) return false;
			Dir back = pushDirection.opposite();
			while (isSticky(s)) {
				Pos p = offset(origin, back, i);
				BlockState prev = s;
				s = w.get(p);
				if (s.isAir() || !canStickToEachOther(prev, s) || !isPushable(w, s, p, pushDirection, false, back) || p.equals(pistonPos)) break;
				if (++i + toPush.size() > MAX_PUSH) return false;
			}
			int l = 0;
			for (int j = i - 1; j >= 0; j--) { toPush.add(offset(origin, back, j)); l++; }
			int i1 = 1;
			while (true) {
				Pos p1 = offset(origin, pushDirection, i1);
				int k = toPush.indexOf(p1);
				if (k > -1) {
					reorderListAtCollision(l, k);
					for (int l1 = 0; l1 <= k + l; l1++) {
						Pos p2 = toPush.get(l1);
						if (isSticky(w.get(p2)) && !addBranchingBlocks(p2)) return false;
					}
					return true;
				}
				s = w.get(p1);
				if (s.isAir()) return true;
				if (!isPushable(w, s, p1, pushDirection, true, pushDirection) || p1.equals(pistonPos)) return false;
				if (w.behavior(s).pistonMove(s) == BlockBehavior.PistonMove.DESTROY) { toDestroy.add(p1); return true; }
				if (toPush.size() >= MAX_PUSH) return false;
				toPush.add(p1);
				l++;
				i1++;
			}
		}

		private void reorderListAtCollision(int offsets, int index) {
			List<Pos> a = new ArrayList<>(toPush.subList(0, index));
			List<Pos> b = new ArrayList<>(toPush.subList(toPush.size() - offsets, toPush.size()));
			List<Pos> c = new ArrayList<>(toPush.subList(index, toPush.size() - offsets));
			toPush.clear(); toPush.addAll(a); toPush.addAll(b); toPush.addAll(c);
		}

		private boolean addBranchingBlocks(Pos from) {
			BlockState s = w.get(from);
			for (Dir d : Dir.values()) {
				if (d.axis().equals(pushDirection.axis())) continue;
				Pos p = from.offset(d);
				BlockState s1 = w.get(p);
				if (canStickToEachOther(s1, s) && !addBlockLine(p, d)) return false;
			}
			return true;
		}

		private static Pos offset(Pos p, Dir d, int n) { return p.add(d.dx * n, d.dy * n, d.dz * n); }
	}

	// ------------------------------------------------------------------------------------------------ base

	static final class Base extends Basic {
		final boolean sticky;
		Base(String n, Basic.Props p, boolean sticky) { super(n, p); this.sticky = sticky; }

		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
			if (!old.name().equals(s.name()) && w.movingAt(pos) == null) checkIfExtend(w, pos, s);
		}
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) { checkIfExtend(w, pos, s); }

		/** Mechanic quasi_connectivity: also powered if the space above would be (but only notices on an update). */
		static boolean getNeighborSignal(TickWorld w, Pos pos, Dir facing) {
			for (Dir d : Dir.values()) if (d != facing && w.hasSignal(pos.offset(d), d)) return true;
			if (w.hasSignal(pos, Dir.DOWN)) return true;
			Pos above = pos.up();
			for (Dir d : Dir.values()) if (d != Dir.DOWN && w.hasSignal(above.offset(d), d)) return true;
			return false;
		}

		void checkIfExtend(TickWorld w, Pos pos, BlockState s) {
			Dir dir = S.facing(s);
			boolean powered = getNeighborSignal(w, pos, dir);
			boolean extended = S.bool(s, "extended");
			if (powered && !extended) {
				if (new Structure(w, pos, dir, true).resolve()) w.blockEvent(pos, s.name(), 0, dir.ordinal());
			} else if (!powered && extended) {
				Pos p2 = pos.offset(dir).offset(dir);
				BlockState s2 = w.get(p2);
				int id = 1;
				if (S.is(s2, "moving_piston") && S.facing(s2) == dir) {
					MovingPistonEntity m = w.movingAt(p2);
					if (m != null && m.extending && (m.progress0() < 0.5F || w.gameTime() == m.lastTicked || w.isHandlingTick())) id = 2;
				}
				w.blockEvent(pos, s.name(), id, dir.ordinal());
			}
		}

		@Override public boolean onBlockEvent(TickWorld w, Pos pos, BlockState s, int id, int param) {
			Dir dir = S.facing(s);
			BlockState extendedState = S.with(s, "extended", true);
			boolean powered = getNeighborSignal(w, pos, dir);
			if (powered && (id == 1 || id == 2)) { w.setBlock(pos, extendedState, TickWorld.UPDATE_CLIENTS); return false; }
			if (!powered && id == 0) return false;
			if (id == 0) {
				if (!moveBlocks(w, pos, dir, true)) return false;
				w.setBlock(pos, extendedState, TickWorld.UPDATE_MOVE_BY_PISTON | TickWorld.UPDATE_ALL);
				return true;
			}
			if (id == 1 || id == 2) {
				w.event(SimEvent.Type.PISTON_RETRACT, pos, shortName + " facing " + dir.id() + (id == 2 ? " (short pulse)" : ""));
				MovingPistonEntity head = w.movingAt(pos.offset(dir));
				if (head != null) head.finalTick(w);
				BlockState mp = new BlockState("minecraft:moving_piston", Map.of("facing", dir.id(), "type", sticky ? "sticky" : "normal"));
				w.setBlock(pos, mp, TickWorld.UPDATE_INVISIBLE | TickWorld.UPDATE_KNOWN_SHAPE);
				BlockState baseMoved = new BlockState(s.name(), Map.of("facing", S.byOrdinal(param).id(), "extended", "false"));
				w.setMoving(pos, new MovingPistonEntity(pos, baseMoved, dir, false, true));
				w.updateNeighborsAt(pos);
				w.updateNeighbourShapes(pos, mp, TickWorld.UPDATE_CLIENTS);
				if (sticky) {
					Pos p2 = pos.offset(dir).offset(dir);
					BlockState s2 = w.get(p2);
					boolean spat = false;
					if (S.is(s2, "moving_piston")) {
						MovingPistonEntity m = w.movingAt(p2);
						if (m != null && m.direction == dir && m.extending) { m.finalTick(w); spat = true; }
					}
					if (!spat) {
						if (id != 1 || s2.isAir() || !isPushable(w, s2, p2, dir.opposite(), false, dir)
								|| w.behavior(s2).pistonMove(s2) != BlockBehavior.PistonMove.NORMAL && !isPiston(s2)) {
							w.removeBlock(pos.offset(dir));
						} else {
							moveBlocks(w, pos, dir, false);
						}
					}
				} else {
					w.removeBlock(pos.offset(dir));
				}
				return true;
			}
			return false;
		}

		boolean moveBlocks(TickWorld w, Pos pos, Dir facing, boolean extending) {
			Pos headPos = pos.offset(facing);
			if (!extending && S.is(w.get(headPos), "piston_head"))
				w.setBlock(headPos, BlockState.AIR, TickWorld.UPDATE_INVISIBLE | TickWorld.UPDATE_KNOWN_SHAPE);
			Structure st = new Structure(w, pos, facing, extending);
			if (!st.resolve()) return false;
			if (extending) w.event(SimEvent.Type.PISTON_EXTEND, pos, shortName + " facing " + facing.id() + ", moving " + st.toPush.size()
					+ (st.toDestroy.isEmpty() ? "" : ", breaking " + st.toDestroy.size()));
			LinkedHashMap<Pos, BlockState> map = new LinkedHashMap<>();
			List<Pos> list = st.toPush;
			List<BlockState> states = new ArrayList<>();
			for (Pos p : list) { BlockState bs = w.get(p); states.add(bs); map.put(p, bs); }
			List<Pos> destroy = st.toDestroy;
			BlockState[] removed = new BlockState[list.size() + destroy.size()];
			Dir moveDir = extending ? facing : facing.opposite();
			int i = 0;
			for (int j = destroy.size() - 1; j >= 0; j--) {
				Pos p = destroy.get(j);
				BlockState bs = w.get(p);
				if (!bs.isFluid()) w.event(SimEvent.Type.BLOCK_BROKEN, p, bs + " (pushed by piston at " + pos + ")");
				w.dropResources(bs, p);
				w.setBlock(p, BlockState.AIR, TickWorld.UPDATE_CLIENTS | TickWorld.UPDATE_KNOWN_SHAPE);
				removed[i++] = bs;
			}
			for (int k = list.size() - 1; k >= 0; k--) {
				Pos from = list.get(k);
				BlockState bs = w.get(from);
				Pos to = from.offset(moveDir);
				map.remove(to);
				BlockState mp = new BlockState("minecraft:moving_piston", Map.of("facing", facing.id(), "type", "normal"));
				w.setBlock(to, mp, TickWorld.UPDATE_MOVE_BY_PISTON | TickWorld.UPDATE_INVISIBLE);
				w.setMoving(to, new MovingPistonEntity(to, states.get(k), facing, extending, false));
				w.event(SimEvent.Type.BLOCK_MOVED, to, states.get(k) + " from " + from);
				removed[i++] = bs;
			}
			if (extending) {
				BlockState head = new BlockState("minecraft:piston_head", Map.of("facing", facing.id(), "type", sticky ? "sticky" : "normal", "short", "false"));
				BlockState mp = new BlockState("minecraft:moving_piston", Map.of("facing", facing.id(), "type", sticky ? "sticky" : "normal"));
				map.remove(headPos);
				w.setBlock(headPos, mp, TickWorld.UPDATE_MOVE_BY_PISTON | TickWorld.UPDATE_INVISIBLE);
				w.setMoving(headPos, new MovingPistonEntity(headPos, head, facing, true, true));
			}
			for (Pos p : map.keySet()) w.setBlock(p, BlockState.AIR, TickWorld.UPDATE_MOVE_BY_PISTON | TickWorld.UPDATE_KNOWN_SHAPE | TickWorld.UPDATE_CLIENTS);
			for (Pos p : map.keySet()) w.updateNeighbourShapes(p, BlockState.AIR, TickWorld.UPDATE_CLIENTS);
			i = 0;
			for (int l = destroy.size() - 1; l >= 0; l--) { i++; w.updateNeighborsAt(destroy.get(l)); }
			for (int l = list.size() - 1; l >= 0; l--) w.updateNeighborsAt(list.get(l));
			if (extending) w.updateNeighborsAt(headPos);
			return true;
		}
	}

	// ------------------------------------------------------------------------------------------------ head and moving block

	static final class Head extends Basic {
		Head(String n, Basic.Props p) { super(n, p); }

		static boolean isFittingBase(BlockState head, BlockState base) {
			String want = "sticky".equals(head.get("type")) ? "sticky_piston" : "piston";
			return S.is(base, want) && S.bool(base, "extended") && S.facing(base) == S.facing(head);
		}

		boolean canSurvive(TickWorld w, Pos pos, BlockState s) {
			BlockState base = w.get(pos.offset(S.facing(s).opposite()));
			return isFittingBase(s, base) || S.is(base, "moving_piston") && S.facing(base) == S.facing(s);
		}

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			return to.opposite() == S.facing(s) && !canSurvive(w, pos, s) ? BlockState.AIR : s;
		}

		@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
			if (repl.name().equals(s.name())) return;
			Pos bp = pos.offset(S.facing(s).opposite());
			if (isFittingBase(s, w.get(bp))) w.destroyBlock(bp, true);
		}
	}

	/** The placeholder block of a block in motion; its MovingPistonEntity does the work. */
	static final class Moving extends Basic {
		Moving(String n, Basic.Props p) { super(n, p); }
	}
}
