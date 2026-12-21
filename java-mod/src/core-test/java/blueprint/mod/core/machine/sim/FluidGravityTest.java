package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

public final class FluidGravityTest {
	public static void main(String[] a) {
		run("waterSpreadsSevenBlocksOnFlatGround", FluidGravityTest::waterSpreadsSevenBlocksOnFlatGround);
		run("twoDiagonalSourcesMakeANewSource", FluidGravityTest::twoDiagonalSourcesMakeANewSource);
		run("sandFallsFiveBlocks", FluidGravityTest::sandFallsFiveBlocks);
		run("concretePowderHardensInWater", FluidGravityTest::concretePowderHardensInWater);
		run("basaltGeneration", FluidGravityTest::basaltGeneration);
		run("obsidianGeneration", FluidGravityTest::obsidianGeneration);
		run("cobblestoneGeneration", FluidGravityTest::cobblestoneGeneration);
		run("lavaSpreadsEveryThirtyTicks", FluidGravityTest::lavaSpreadsEveryThirtyTicks);
		run("itemFollowsWaterCurrent", FluidGravityTest::itemFollowsWaterCurrent);
		run("itemDespawnsAfter6000Ticks", FluidGravityTest::itemDespawnsAfter6000Ticks);
		run("waterloggedSlabIsASource", FluidGravityTest::waterloggedSlabIsASource);
		blueprint.mod.core.Check.done(FluidGravityTest.class);
	}

	/** (g) mechanic water_flow: a source on flat ground reaches 7 blocks (level 1..7), 5 gt per block. */
	static void waterSpreadsSevenBlocksOnFlatGround() {
		TickWorld w = new TickWorld(1);
		fill(w, -14, 0, -14, 14, 0, 14, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:water[level=0]");
		w.step(5 * 7 - 1);
		yes(w.get(p(7, 1, 0)).isAir(), "not there before 35 gt");
		w.step(1);
		for (int x = 1; x <= 7; x++) {
			FluidState fs = w.fluidState(p(x, 1, 0));
			yes(fs.isWater(), "x=" + x);
			same(8 - x, fs.amount(), "amount at x=" + x);
			same(String.valueOf(x), w.get(p(x, 1, 0)).get("level"));
		}
		w.step(100);
		yes(w.get(p(8, 1, 0)).isAir(), "8th block stays dry");
		yes(w.fluidState(p(4, 1, 3)).isWater(), "taxicab distance 7");
		yes(w.get(p(4, 1, 4)).isAir(), "taxicab distance 8");
		no(w.events(SimEvent.Type.FLUID_SPREAD).isEmpty());
	}

	/** (g) mechanic water_flow: two horizontal sources over a solid block make a new source. */
	static void twoDiagonalSourcesMakeANewSource() {
		TickWorld w = new TickWorld(1);
		fill(w, -10, 0, -10, 10, 0, 10, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:water[level=0]");
		w.set(1, 1, 1, "minecraft:water[level=0]");
		w.step(40);
		yes(w.fluidState(p(1, 1, 0)).isSource());
		yes(w.fluidState(p(0, 1, 1)).isSource());
		no(w.fluidState(p(2, 1, 0)).isSource(), "a cell with one source neighbour stays flowing");
	}

	/** (h) mechanic gravity_blocks: sand placed 5 blocks above the ground falls and lands 5 blocks lower. */
	static void sandFallsFiveBlocks() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 0, 0, "minecraft:stone");
		w.set(0, 6, 0, "minecraft:sand");
		yes(w.stepUntil(() -> S.is(w.get(p(0, 1, 0)), "sand"), 100) > 0);
		yes(w.get(p(0, 6, 0)).isAir());
		same(1, w.events(SimEvent.Type.BLOCK_FELL).size());
		SimEvent landed = w.events(SimEvent.Type.BLOCK_LANDED).get(0);
		yes(landed.detail().contains("after falling 5 blocks"), landed.detail());
		yes(w.fallingBlocks().isEmpty());
	}

	/** Mechanic concrete_powder: hardens next to water, also when it falls into water. */
	static void concretePowderHardensInWater() {
		TickWorld w = new TickWorld(1);
		fill(w, -3, 0, -3, 3, 0, 3, "minecraft:stone");
		put(w, 0, 1, 0, "minecraft:water[level=0]");
		w.set(1, 1, 0, "minecraft:white_concrete_powder");
		same("white_concrete", name(w, 1, 1, 0));
		w.set(0, 5, 0, "minecraft:red_concrete_powder");
		w.step(60);
		same("red_concrete", name(w, 0, 1, 0), "falls into the water block and hardens there");
	}

	/** (i) mechanic fluid_mixing: lava flowing over soul soil next to blue ice makes basalt. */
	static void basaltGeneration() {
		TickWorld w = new TickWorld(1);
		fill(w, -5, 0, -5, 5, 0, 5, "minecraft:stone");
		put(w, 0, 0, 0, "minecraft:soul_soil");
		put(w, 1, 1, 0, "minecraft:blue_ice");
		w.set(-1, 1, 0, "minecraft:lava[level=0]");
		w.step(100);
		same("basalt", name(w, 0, 1, 0));
		yes(w.events(SimEvent.Type.BLOCK_CREATED).stream().anyMatch(e -> e.detail().contains("basalt")));
	}

	/** (i) mechanic fluid_mixing: water reaching a lava source makes obsidian. */
	static void obsidianGeneration() {
		TickWorld w = new TickWorld(1);
		fill(w, -1, 0, -1, 4, 0, 1, "minecraft:stone");
		fill(w, -1, 1, -1, 4, 1, -1, "minecraft:stone");
		fill(w, -1, 1, 1, 4, 1, 1, "minecraft:stone");
		put(w, -1, 1, 0, "minecraft:stone");
		put(w, 5, 1, 0, "minecraft:stone"); // closed channel: no drop for the water to prefer
		w.set(0, 1, 0, "minecraft:lava[level=0]");
		w.set(2, 1, 0, "minecraft:water[level=0]");
		w.step(20);
		same("obsidian", name(w, 0, 1, 0));
	}

	/** (i) mechanic fluid_mixing: flowing lava meeting water makes cobblestone. */
	static void cobblestoneGeneration() {
		TickWorld w = new TickWorld(1);
		fill(w, -1, 0, -1, 10, 0, 1, "minecraft:stone");
		fill(w, -1, 1, -1, 10, 1, -1, "minecraft:stone");
		fill(w, -1, 1, 1, 10, 1, 1, "minecraft:stone");
		put(w, -1, 1, 0, "minecraft:stone");
		put(w, 10, 1, 0, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:lava[level=0]");
		w.set(9, 1, 0, "minecraft:water[level=0]");
		w.step(80);
		same("cobblestone", name(w, 1, 1, 0));
		yes(w.get(p(0, 1, 0)).isLava(), "the lava source is untouched");
		yes(w.events(SimEvent.Type.BLOCK_CREATED).stream().anyMatch(e -> e.detail().contains("cobblestone")));
	}

	/** Mechanic lava_flow: overworld lava moves one block per 30 gt. */
	static void lavaSpreadsEveryThirtyTicks() {
		TickWorld w = new TickWorld(1);
		fill(w, -5, 0, -5, 5, 0, 5, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:lava[level=0]");
		w.step(29);
		yes(w.get(p(1, 1, 0)).isAir());
		w.step(1);
		yes(w.get(p(1, 1, 0)).isLava());
	}

	/** Mechanic item_entity: an item in flowing water is carried along the current. */
	static void itemFollowsWaterCurrent() {
		TickWorld w = new TickWorld(1);
		fill(w, -1, 0, -1, 12, 0, 1, "minecraft:stone");
		fill(w, -1, 1, -1, 12, 1, -1, "minecraft:stone");
		fill(w, -1, 1, 1, 12, 1, 1, "minecraft:stone");
		put(w, -1, 1, 0, "minecraft:stone"); // one-wide channel running east
		w.set(0, 1, 0, "minecraft:water[level=0]");
		w.step(60);
		ItemEntity e = w.spawnItem("minecraft:sugar_cane", 1, 1.5, 1.0, 0.5, 0, 0, 0);
		w.step(60);
		yes(e.x > 3.0, "carried east, now at " + e);
	}

	static void itemDespawnsAfter6000Ticks() {
		TickWorld w = new TickWorld(1);
		put(w, 0, 0, 0, "minecraft:stone");
		w.spawnItem("minecraft:stone", 1, 0.5, 1.0, 0.5, 0, 0, 0);
		w.step(5999);
		same(1, w.items().size());
		w.step(1);
		same(0, w.items().size());
		same(1, w.events(SimEvent.Type.ITEM_DESPAWNED).size());
	}

	/** Mechanic waterlogging: a waterlogged slab holds a water source that flows out like any source. */
	static void waterloggedSlabIsASource() {
		TickWorld w = new TickWorld(1);
		fill(w, -10, 0, -10, 10, 0, 10, "minecraft:stone");
		w.set(0, 1, 0, "minecraft:oak_slab[type=bottom,waterlogged=true]");
		w.step(12);
		yes(w.fluidState(p(1, 1, 0)).isWater());
		same(7, w.fluidState(p(1, 1, 0)).amount());
		yes(w.fluidState(p(0, 1, 0)).isSource());
	}

	static Pos pos(int x, int y, int z) { return new Pos(x, y, z); }
}
