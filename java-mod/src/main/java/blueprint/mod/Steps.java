package blueprint.mod;

import java.util.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/** What one click should produce, separate from what neighbours or later clicks will change. */
final class Steps {
	/** Set by neighbours or by power, never by the click itself. */
	private static final Set<String> DERIVED = Set.of("north", "south", "east", "west", "up", "powered", "power", "lit", "triggered", "distance", "snowy", "instrument", "in_wall", "locked", "attached", "extended", "enabled", "occupied", "has_book", "age", "stage", "moisture", "persistent");
	private static final Set<String> TUNED = Set.of("delay", "mode", "open", "note");

	private static boolean skip(BlockState s, Property<?> p) {
		String n = p.getName(); if (s.getBlock() instanceof MultifaceBlock || s.getBlock() instanceof VineBlock) return false;
		if (n.equals("shape") && s.getBlock() instanceof StairBlock) return true;
		return DERIVED.contains(n) || TUNED.contains(n);
	}
	static boolean wet(BlockState s) { return s.hasProperty(BlockStateProperties.WATERLOGGED) && s.getValue(BlockStateProperties.WATERLOGGED); }
	/** Curves and slopes: the game bends a rail when its neighbours are there, never at the click. */
	static boolean bent(BlockState w) { if (!(w.getBlock() instanceof BaseRailBlock b)) return false; RailShape s = w.getValue(b.getShapeProperty()); return s != RailShape.NORTH_SOUTH && s != RailShape.EAST_WEST; }
	private static boolean pair(BlockState w) { return w.getBlock() instanceof ChestBlock && w.getValue(ChestBlock.TYPE) != ChestType.SINGLE; }
	/** What a click must give right now at this place: the first half of a double chest is still a single one. */
	static BlockState next(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState now, BlockState want) {
		if (pair(want)) { BlockState o = l.getBlockState(p.relative(ChestBlock.getConnectedDirection(want))); if (o.getBlock() != want.getBlock()) return want.setValue(ChestBlock.TYPE, ChestType.SINGLE); }
		if (want.getBlock() instanceof MultifaceBlock) return side(l, p, now, want);
		return next(now, want);
	}
	/** Lichen and the like hold on to several sides, one click each. */
	private static BlockState side(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState now, BlockState want) {
		BlockState none = want, best = null; for (var d : net.minecraft.core.Direction.values()) if (MultifaceBlock.hasFace(want, d)) none = none.setValue(MultifaceBlock.getFaceProperty(d), false);
		if (now.getBlock() == want.getBlock()) none = now;
		for (var d : net.minecraft.core.Direction.values()) if (MultifaceBlock.hasFace(want, d) && !MultifaceBlock.hasFace(none, d)) { var q = p.relative(d); BlockState s = none.setValue(MultifaceBlock.getFaceProperty(d), true); if (best == null || MultifaceBlock.canAttachTo(l, d, q, l.getBlockState(q))) best = s; if (MultifaceBlock.canAttachTo(l, d, q, l.getBlockState(q))) break; }
		return best == null ? want : best;
	}
	private static boolean partOf(BlockState now, BlockState want) { for (var d : net.minecraft.core.Direction.values()) if (MultifaceBlock.hasFace(now, d) && !MultifaceBlock.hasFace(want, d)) return false; return true; }
	/** For a predicted click: like same, but a chest must join, or stay single, exactly as asked. */
	static boolean gives(BlockState a, BlockState b) { return same(a, b) && (!(b.getBlock() instanceof ChestBlock) || a.getValue(ChestBlock.TYPE) == b.getValue(ChestBlock.TYPE)); }
	/** Sand and gravel with nothing under them. */
	static boolean falls(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState w) { return w.getBlock() instanceof FallingBlock && FallingBlock.isFree(l.getBlockState(p.below())); }
	/** Same block and same click-decided properties (a = now or predicted, b = wanted). Water is added afterwards with a bucket. */
	static boolean same(BlockState a, BlockState b) {
		if (a == null || b == null || a.getBlock() != b.getBlock()) return false;
		for (Property<?> p : a.getProperties()) if (!(p == BlockStateProperties.WATERLOGGED && wet(b)) && !(p.getName().equals("shape") && bent(b)) && !(p == ChestBlock.TYPE && pair(b)) && !skip(a, p) && !a.getValue(p).equals(b.getValue(p))) return false;
		return true;
	}
	/** Next state to aim for: one slab before a double slab, one candle before two. */
	static BlockState next(BlockState now, BlockState want) {
		if (want.hasProperty(BlockStateProperties.SLAB_TYPE) && want.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE && now.getBlock() != want.getBlock()) return want.setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
		for (IntegerProperty p : Placement.COUNTED) if (want.hasProperty(p)) return want.setValue(p, Math.min(want.getValue(p), now.getBlock() == want.getBlock() ? now.getValue(p) + 1 : 1));
		return want;
	}
	static boolean canGrow(BlockState now, BlockState want) {
		if (now.getBlock() != want.getBlock()) return false;
		if (want.getBlock() instanceof MultifaceBlock) return !now.equals(want) && partOf(now, want);
		if (want.hasProperty(BlockStateProperties.SLAB_TYPE)) return want.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE && now.getValue(BlockStateProperties.SLAB_TYPE) != SlabType.DOUBLE;
		for (IntegerProperty p : Placement.COUNTED) if (want.hasProperty(p)) return now.getValue(p) < want.getValue(p);
		return false;
	}
	/** A right-click setting that still differs, or null. */
	static Property<?> tune(BlockState now, BlockState want) {
		if (now.getBlock() != want.getBlock()) return null;
		if (wet(want) && !wet(now)) return BlockStateProperties.WATERLOGGED;
		for (Property<?> p : want.getProperties()) if (TUNED.contains(p.getName()) && !now.getValue(p).equals(want.getValue(p))) {
			if (p.getName().equals("open") && (want.is(Blocks.IRON_DOOR) || want.is(Blocks.IRON_TRAPDOOR) || want.getBlock() instanceof BarrelBlock)) continue;
			return p;
		}
		return null;
	}
	static boolean unsupported(BlockState s) { return s.getBlock().asItem() == net.minecraft.world.item.Items.AIR || s.getBlock() instanceof LiquidBlock || wet(s) && !pours(s); }
	/** A bucket only goes in while standing, and then blocks with a right-click action of their own would react instead. */
	private static boolean pours(BlockState s) { Block b = s.getBlock(); return b instanceof SlabBlock || b instanceof StairBlock || b instanceof FenceBlock || b instanceof WallBlock || b instanceof CrossCollisionBlock || b instanceof LeavesBlock || b instanceof LadderBlock || b instanceof BaseRailBlock || b instanceof LanternBlock; }
	/** Would water put here stay here? Every side it can leave through must be closed, or be a block that waits for its own water. */
	static boolean sealed(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, java.util.Map<net.minecraft.core.BlockPos, BlockState> want) {
		BlockState s = l.getBlockState(p);
		for (var d : net.minecraft.core.Direction.values()) {
			if (d == net.minecraft.core.Direction.UP) continue;
			var q = p.relative(d); BlockState n = l.getBlockState(q), w = want.get(q);
			if (net.minecraft.world.phys.shapes.Shapes.mergedFaceOccludes(s.getCollisionShape(l, p), n.getCollisionShape(l, q), d)) continue;
			if (w != null && wet(w) && n.getBlock() == w.getBlock()) continue;
			return false;
		}
		return true;
	}
	/** A rail turns towards a neighbour that still has a free end. Beside such a rail, wait until that line has grown past. */
	static boolean railSafe(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState w, java.util.Map<net.minecraft.core.BlockPos, BlockState> want) {
		if (!(w.getBlock() instanceof BaseRailBlock b)) return true;
		RailShape sh = w.getValue(b.getShapeProperty()); if (sh != RailShape.NORTH_SOUTH && sh != RailShape.EAST_WEST) return true;
		var along = sh == RailShape.NORTH_SOUTH ? net.minecraft.core.Direction.NORTH : net.minecraft.core.Direction.EAST; boolean own = rail(l, p.relative(along)) || rail(l, p.relative(along.getOpposite()));
		// Lines that can bend all grow from the same end, so a line only ever waits for one that is further ahead.
		if (!b.isStraight() && want.get(p.relative(along)) instanceof BlockState before && before.getBlock() instanceof BaseRailBlock && !rail(l, p.relative(along))) return false;
		// A rail that ends in the open keeps a free end for good and would bend whatever comes beside it later: it goes in after its neighbours.
		if (loose(want, p, along)) for (var side : List.of(along.getClockWise(), along.getCounterClockWise())) { var q = p.relative(side); if (want.get(q) instanceof BlockState v && v.getBlock() instanceof BaseRailBlock o && !o.isStraight() && v.getValue(o.getShapeProperty()) == sh && !rail(l, q) && !loose(want, q, along)) return false; }
		for (var side : List.of(along.getClockWise(), along.getCounterClockWise())) {
			var q = p.relative(side); if (!rail(l, q)) continue;
			boolean full = rail(l, q.relative(along)) && rail(l, q.relative(along.getOpposite()));
			if (!full && !(b.isStraight() && own)) return false;
		}
		return true;
	}
	private static boolean loose(java.util.Map<net.minecraft.core.BlockPos, BlockState> want, net.minecraft.core.BlockPos p, net.minecraft.core.Direction along) { for (var d : List.of(along, along.getOpposite())) if (!(want.get(p.relative(d)) instanceof BlockState v && v.getBlock() instanceof BaseRailBlock)) return true; return false; }
	private static boolean rail(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p) { return l.getBlockState(p).getBlock() instanceof BaseRailBlock; }
	private static final Map<Block, Boolean> OPENS = new HashMap<>();
	/** Blocks that answer a right-click themselves: only clickable while crouched. */
	static boolean opens(BlockState s) {
		return OPENS.computeIfAbsent(s.getBlock(), b -> { for (Class<?> c = b.getClass(); c != null && c != net.minecraft.world.level.block.state.BlockBehaviour.class; c = c.getSuperclass()) for (var m : c.getDeclaredMethods()) if (m.getName().equals("useWithoutItem") || m.getName().equals("useItemOn")) return true; return false; });
	}
	/** Does the result depend on where the server thinks the character looks? Then it must hear about the turn first. */
	static boolean directional(BlockState s) { for (Property<?> p : s.getProperties()) if (Set.of("facing", "shape", "axis", "hinge", "rotation", "orientation", "type", "half").contains(p.getName())) return true; return false; }
}
