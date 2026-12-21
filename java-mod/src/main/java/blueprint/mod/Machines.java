package blueprint.mod;

import blueprint.mod.core.machine.*;
import blueprint.mod.core.machine.sim.Pos;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Carries a blueprint or a piece of the loaded world over to core.machine as names and properties, and lets the simulator run beside the game. Only reads. */
final class Machines {
	private Machines() {}
	/** Largest number of cells copied; a build beyond that is not played, and says so. */
	static final int MOST = 400_000;
	private static final Map<BlockState, String> TEXT = new IdentityHashMap<>();

	static Pos pos(BlockPos p) { return new Pos(p.getX(), p.getY(), p.getZ()); }
	static BlockPos pos(Pos p) { return new BlockPos(p.x(), p.y(), p.z()); }

	/** "minecraft:hopper[enabled=true,facing=down]": the id from the registry, the properties as the game writes them behind the block's name. */
	static synchronized String text(BlockState s) {
		return TEXT.computeIfAbsent(s, k -> { String t = k.toString(); int i = t.lastIndexOf('['); return BuiltInRegistries.BLOCK.getKey(k.getBlock()) + (i < 0 ? "" : t.substring(i)); });
	}
	private static void add(Grid g, BlockPos p, BlockState s, Set<BlockState> told) {
		if (s.isAir()) return;
		String t = text(s); g.put(pos(p), t);
		if (!told.add(s)) return;
		var box = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO); boolean full = s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		int i = t.indexOf('['); g.fact(i < 0 ? t : t.substring(0, i), s.isSolidRender(), 0, box.isEmpty() ? -1 : box.max(Direction.Axis.Y), s.isSignalSource());
	}
	/** The blueprint as it was designed. breathe may be null. */
	static Grid of(Placement p, Runnable breathe) {
		Grid g = new Grid(); Set<BlockState> told = Collections.newSetFromMap(new IdentityHashMap<>()); int n = 0;
		for (var e : p.world.entrySet()) { if ((++n & 511) == 0 && breathe != null) breathe.run(); add(g, e.getKey(), e.getValue(), told); }
		return g;
	}
	/** The same place in the world as it stands now, one block wider all round, with the carts in it. Chunks that are not loaded are named, never taken for air. */
	static Grid now(Level l, Placement p, Runnable breathe) {
		BlockPos lo = null, hi = null;
		for (BlockPos q : p.world.keySet()) { lo = lo == null ? q : BlockPos.min(lo, q); hi = hi == null ? q : BlockPos.max(hi, q); }
		return lo == null ? new Grid() : box(l, lo.offset(-1, -1, -1), hi.offset(1, 1, 1), breathe);
	}
	static Grid box(Level l, BlockPos lo, BlockPos hi, Runnable breathe) {
		long size = (hi.getX() - lo.getX() + 1L) * (hi.getY() - lo.getY() + 1L) * (hi.getZ() - lo.getZ() + 1L); if (size > 8_000_000) throw new IllegalArgumentException("too big to copy: " + size + " cells");
		Grid g = new Grid(); Set<BlockState> told = Collections.newSetFromMap(new IdentityHashMap<>()); int n = 0;
		for (BlockPos q : BlockPos.betweenClosed(lo, hi)) {
			if ((++n & 1023) == 0 && breathe != null) breathe.run();
			if (!l.hasChunkAt(q)) { g.unseen.add(pos(q)); if (g.unseen.size() > MOST) throw new IllegalArgumentException("most of it is not loaded; stand closer"); continue; }
			add(g, q, l.getBlockState(q), told); if (g.cells.size() > MOST) throw new IllegalArgumentException("more than " + MOST + " blocks");
		}
		for (Entity e : l.getEntitiesOfClass(Entity.class, new AABB(lo.getX(), lo.getY(), lo.getZ(), hi.getX() + 1, hi.getY() + 1, hi.getZ() + 1))) {
			String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(); if (id.endsWith("minecart")) g.carts.add(new Grid.Cart(id, e.getX(), e.getY(), e.getZ())); else g.lives(id);
		}
		return g;
	}
	/** A run of the simulator that can be called off. */
	record Running(CompletableFuture<SimRun.Report> report, AtomicBoolean stop) { void off() { stop.set(true); } }
	/** Starts the run on a thread of its own; the grid belongs to it from here on. */
	static Running simulate(Grid g, SimRun.Want want) { AtomicBoolean stop = new AtomicBoolean(); return new Running(CompletableFuture.supplyAsync(() -> SimRun.run(g, want, stop::get)), stop); }
}
