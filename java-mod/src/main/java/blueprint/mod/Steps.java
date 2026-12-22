package blueprint.mod;

import java.util.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/** What one click should produce, separate from what neighbours or later clicks will change. */
final class Steps {
	/** Set by neighbours or by power, never by the click itself. */
	private static final Set<String> DERIVED = Set.of("north", "south", "east", "west", "up", "powered", "power", "lit", "triggered", "distance", "snowy", "instrument", "in_wall", "locked", "attached", "extended", "enabled", "occupied", "has_book", "age", "stage", "moisture", "persistent",
		"thickness", "tip", "leaves", "berries", "honey_level", "bottom", "down", "disarmed", "unstable", "tilt", "bites", "eye", "charges", "hatch", "cracked", "signal_fire", "has_record", "has_bottle_0", "has_bottle_1", "has_bottle_2",
		"slot_0_occupied", "slot_1_occupied", "slot_2_occupied", "slot_3_occupied", "slot_4_occupied", "slot_5_occupied", "bloom", "shrieking", "can_summon", "sculk_sensor_phase", "crafting", "dusted", "hydration", "side_chain");
	private static final Set<String> TUNED = Set.of("delay", "mode", "open", "note", "inverted");

	private static boolean skip(BlockState s, Property<?> p) {
		String n = p.getName(); if (s.getBlock() instanceof MultifaceBlock || s.getBlock() instanceof VineBlock) return false;
		if (n.equals("shape") && s.getBlock() instanceof StairBlock) return true;
		if (n.equals("level") && s.getBlock() instanceof ComposterBlock) return true; // filled by use, never by placing it
		return DERIVED.contains(n) || TUNED.contains(n);
	}
	static boolean wet(BlockState s) { return s.hasProperty(BlockStateProperties.WATERLOGGED) && s.getValue(BlockStateProperties.WATERLOGGED); }
	/** Curves and slopes: the game bends a rail when its neighbours are there, never at the click. */
	static boolean bent(BlockState w) { if (!(w.getBlock() instanceof BaseRailBlock b)) return false; RailShape s = w.getValue(b.getShapeProperty()); return s != RailShape.NORTH_SOUTH && s != RailShape.EAST_WEST; }
	private static boolean pair(BlockState w) { return w.getBlock() instanceof ChestBlock && w.getValue(ChestBlock.TYPE) != ChestType.SINGLE; }
	/** Ground worked with a tool: dirt is placed, then a hoe or a shovel does the rest. */
	static boolean worked(BlockState w) { return w.is(Blocks.FARMLAND) || w.is(Blocks.DIRT_PATH); }
	static boolean till(BlockState now, BlockState want) { return worked(want) && (now.is(Blocks.DIRT) || now.is(Blocks.GRASS_BLOCK)); }
	/** Plants that change their block while they grow: the young one is what a hand can place. */
	private static final Map<Block, Block> YOUNG = Map.of(Blocks.ATTACHED_MELON_STEM, Blocks.MELON_STEM, Blocks.ATTACHED_PUMPKIN_STEM, Blocks.PUMPKIN_STEM, Blocks.BAMBOO_SAPLING, Blocks.BAMBOO, Blocks.TWISTING_VINES_PLANT, Blocks.TWISTING_VINES, Blocks.WEEPING_VINES_PLANT, Blocks.WEEPING_VINES, Blocks.CAVE_VINES_PLANT, Blocks.CAVE_VINES, Blocks.KELP_PLANT, Blocks.KELP, Blocks.BIG_DRIPLEAF_STEM, Blocks.BIG_DRIPLEAF);
	static boolean kin(Block a, Block b) { return a == b || YOUNG.getOrDefault(a, a) == YOUNG.getOrDefault(b, b) || a == Blocks.CAULDRON && FILLED.contains(b) || b == Blocks.CAULDRON && FILLED.contains(a); }
	static net.minecraft.world.item.Item item(BlockState w) { return worked(w) ? net.minecraft.world.item.Items.DIRT : filled(w) ? net.minecraft.world.item.Items.CAULDRON : w.is(Blocks.POWDER_SNOW) ? net.minecraft.world.item.Items.POWDER_SNOW_BUCKET : YOUNG.getOrDefault(w.getBlock(), w.getBlock()).asItem(); }
	/** A full cauldron is an empty one first, then its bucket: lava, water or powder snow. */
	private static final Set<Block> FILLED = Set.of(Blocks.LAVA_CAULDRON, Blocks.WATER_CAULDRON, Blocks.POWDER_SNOW_CAULDRON);
	static boolean filled(BlockState w) { return FILLED.contains(w.getBlock()); }
	/** The empty cauldron stands where a full one is wanted: the bucket still has to go in. */
	static boolean fills(BlockState now, BlockState want) { return filled(want) && now.is(Blocks.CAULDRON); }
	static net.minecraft.world.item.Item fillBucket(BlockState w) { return w.is(Blocks.LAVA_CAULDRON) ? net.minecraft.world.item.Items.LAVA_BUCKET : w.is(Blocks.POWDER_SNOW_CAULDRON) ? net.minecraft.world.item.Items.POWDER_SNOW_BUCKET : net.minecraft.world.item.Items.WATER_BUCKET; }
	private static boolean grows(Block b) { return YOUNG.containsKey(b) || YOUNG.containsValue(b) || b instanceof CropBlock || b instanceof StemBlock || b instanceof NetherWartBlock || b instanceof SweetBerryBushBlock || b instanceof CocoaBlock || b instanceof SaplingBlock || b instanceof BeehiveBlock || b instanceof FarmlandBlock || b instanceof SugarCaneBlock || b instanceof CactusBlock; }
	private static final Set<String> GROWTH = Set.of("age", "moisture", "stage", "honey_level", "leaves");
	/** The same but for what only time sets (age, moisture, honey): no hand can set it, so it is not a mistake. */
	static boolean grown(BlockState a, BlockState b) {
		if (!grows(b.getBlock()) || !kin(a.getBlock(), b.getBlock())) return false; if (a.getBlock() != b.getBlock()) return true;
		for (Property<?> p : b.getProperties()) if (!GROWTH.contains(p.getName()) && !a.getValue(p).equals(b.getValue(p))) return false; return true;
	}
	/** What a click must give right now at this place: the first half of a double chest is still a single one. */
	static BlockState next(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState now, BlockState want) {
		if (pair(want)) { BlockState o = l.getBlockState(p.relative(ChestBlock.getConnectedDirection(want))); if (o.getBlock() != want.getBlock()) return want.setValue(ChestBlock.TYPE, ChestType.SINGLE); }
		if (worked(want)) return Blocks.DIRT.defaultBlockState();
		if (filled(want) && !now.is(want.getBlock())) return Blocks.CAULDRON.defaultBlockState(); // the cauldron first, its bucket after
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
		if (a == null || b == null) return false; if (a.getBlock() != b.getBlock()) return kin(a.getBlock(), b.getBlock());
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
		if (fills(now, want)) return BlockStateProperties.LEVEL_CAULDRON; // stands for "the bucket goes in"; Printer.tune fills it
		if (now.getBlock() != want.getBlock()) return null;
		if (wet(want) && !wet(now)) return BlockStateProperties.WATERLOGGED;
		for (Property<?> p : want.getProperties()) if (TUNED.contains(p.getName()) && !now.getValue(p).equals(want.getValue(p))) {
			if (p.getName().equals("open") && (want.is(Blocks.IRON_DOOR) || want.is(Blocks.IRON_TRAPDOOR) || want.getBlock() instanceof BarrelBlock)) continue;
			return p;
		}
		return null;
	}
	static boolean unsupported(BlockState s) { return item(s) == net.minecraft.world.item.Items.AIR || s.getBlock() instanceof LiquidBlock || wet(s) && !pours(s); }
	/** A loose source: poured from a bucket. Flowing cells are never placed, the game makes them. */
	static boolean source(BlockState s) { return s != null && (s.getBlock() instanceof LiquidBlock || s.is(Blocks.BUBBLE_COLUMN)) && s.getFluidState().isSource(); }
	static net.minecraft.world.item.Item bucket(BlockState s) { return s.is(Blocks.LAVA) ? net.minecraft.world.item.Items.LAVA_BUCKET : net.minecraft.world.item.Items.WATER_BUCKET; }
	private static final java.lang.reflect.Method HOLDS, PASSES, DROP, FIND;
	static {
		try {
			Class<?> f = net.minecraft.world.level.material.FlowingFluid.class, g = net.minecraft.world.level.BlockGetter.class, p = net.minecraft.core.BlockPos.class, r = net.minecraft.world.level.LevelReader.class;
			// canHoldFluid asks for any fluid and for this one: a sign never takes lava
			HOLDS = f.getDeclaredMethod("canHoldFluid", g, p, BlockState.class, Mc.FLUID); PASSES = f.getDeclaredMethod("canPassThroughWall", net.minecraft.core.Direction.class, g, p, BlockState.class, p, BlockState.class); DROP = f.getDeclaredMethod("getDropOff", r); FIND = f.getDeclaredMethod("getSlopeFindDistance", r);
			for (var m : List.of(HOLDS, PASSES, DROP, FIND)) m.setAccessible(true);
		} catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}
	/** The cells a source at p would run into now, with the game's own rules for walls and drops. leak: the first of them the blueprint does not want as this fluid, or null. */
	record Run(Set<net.minecraft.core.BlockPos> cells, net.minecraft.core.BlockPos leak) {}
	static Run run(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos p, BlockState w, java.util.Map<net.minecraft.core.BlockPos, BlockState> want) {
		var fluid = (net.minecraft.world.level.material.FlowingFluid) w.getFluidState().getType(); Map<net.minecraft.core.BlockPos, Integer> best = new HashMap<>(Map.of(p, 8)); ArrayDeque<net.minecraft.core.BlockPos> todo = new ArrayDeque<>(List.of(p)); int drop, find;
		try { drop = (int) DROP.invoke(fluid, l); find = (int) FIND.invoke(fluid, l); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
		while (!todo.isEmpty() && best.size() < 4000) {
			var c = todo.poll(); int have = best.get(c); Map<net.minecraft.core.BlockPos, Integer> to = new HashMap<>(); boolean falls = goes(l, c, net.minecraft.core.Direction.DOWN, p, w, fluid); if (falls) to.put(c.below(), 8);
			if ((!falls || c.equals(p) || source(l.getBlockState(c))) && have > drop) { // sideways only towards the nearest way down, when there is one close by
				int near = 1000; Map<net.minecraft.core.BlockPos, Integer> sides = new HashMap<>();
				for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) if (goes(l, c, d, p, w, fluid)) { int n = slope(l, c.relative(d), 1, d.getOpposite(), p, w, fluid, find); sides.put(c.relative(d), n); near = Math.min(near, n); }
				for (var e : sides.entrySet()) if (e.getValue() == near) to.put(e.getKey(), have - drop);
			}
			for (var e : to.entrySet()) { var q = e.getKey(); if (best.getOrDefault(q, 0) >= e.getValue()) continue; best.put(q, e.getValue()); if (want.get(q) == null || want.get(q).getBlock() != w.getBlock()) return new Run(best.keySet(), q); todo.add(q); }
		}
		return new Run(best.keySet(), null);
	}
	private static boolean like(net.minecraft.world.level.material.FluidState s, net.minecraft.world.level.material.FlowingFluid f) { return Mc.same(s.getType(), f); }
	private static boolean goes(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos c, net.minecraft.core.Direction d, net.minecraft.core.BlockPos from, BlockState w, net.minecraft.world.level.material.FlowingFluid fluid) {
		var q = c.relative(d); BlockState a = l.getBlockState(c), b = l.getBlockState(q); if (q.equals(from) || b.getFluidState().isSource() && like(b.getFluidState(), fluid)) return false; if (c.equals(from)) a = w;
		try { return (boolean) HOLDS.invoke(null, l, q, b, Mc.flowing(fluid)) && (boolean) PASSES.invoke(null, d, l, c, a, q, b); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	private static int slope(net.minecraft.world.level.Level l, net.minecraft.core.BlockPos c, int far, net.minecraft.core.Direction back, net.minecraft.core.BlockPos from, BlockState w, net.minecraft.world.level.material.FlowingFluid fluid, int find) {
		var under = l.getFluidState(c.below()); if (goes(l, c, net.minecraft.core.Direction.DOWN, from, w, fluid) || like(under, fluid)) return far - 1; if (far > find) return 1000; int best = 1000;
		for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) if (d != back && goes(l, c, d, from, w, fluid)) best = Math.min(best, slope(l, c.relative(d), far + 1, d.getOpposite(), from, w, fluid, find));
		return best;
	}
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
			if (w != null && w.is(Blocks.WATER) && run(l, q, Blocks.WATER.defaultBlockState(), want).leak() == null) continue;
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
