package blueprint.mod.core.machine.sim;


import java.util.Set;

import static blueprint.mod.core.machine.sim.Dir.*;

/** Plants that grow on random ticks and break when their support goes. */
final class Plants {
	private Plants() {}

	static final Set<String> CANE_SOIL = Set.of("grass_block", "dirt", "coarse_dirt", "rooted_dirt", "podzol", "mycelium", "sand", "red_sand",
			"suspicious_sand", "moss_block", "pale_moss_block", "mud", "muddy_mangrove_roots");
	static final Set<String> BAMBOO_SOIL = Set.of("moss_block", "pale_moss_block", "grass_block", "dirt", "coarse_dirt", "rooted_dirt", "gravel",
			"mycelium", "podzol", "sand", "red_sand", "suspicious_sand", "suspicious_gravel", "mud", "muddy_mangrove_roots");
	static final Set<String> DIRT_TAG = Set.of("dirt", "grass_block", "podzol", "coarse_dirt", "mycelium", "rooted_dirt", "moss_block",
			"pale_moss_block", "mud", "muddy_mangrove_roots");

	/** Shared by sugar cane and cactus: survival checked by a 1 gt scheduled tick after a shape update. */
	abstract static class Stack extends Basic {
		Stack(String n, Basic.Props p) { super(n, p); }
		abstract boolean canSurvive(TickWorld w, Pos pos);
		@Override public boolean randomlyTicks(BlockState s) { return true; }

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (!canSurvive(w, pos)) w.scheduleTick(pos, s.name(), 1);
			return s;
		}
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			if (!canSurvive(w, pos)) w.destroyBlock(pos, true);
		}

		/** SugarCaneBlock/CactusBlock.randomTick: age 0-15 on the top block, a new block at 15, at most 3 tall. */
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			Pos above = pos.up();
			if (!w.get(above).isAir()) return;
			int i = 1;
			while (S.is(w.get(below(pos, i)), shortName)) i++;
			if (i >= 3) return; // mechanic sugar_cane_growth / cactus_growth: max_height 3
			int age = S.num(s, "age", 0);
			if (age == 15) {
				w.setBlock(above, new BlockState(s.name(), java.util.Map.of("age", "0")), TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_GROWN, above, shortName + " grew to height " + (i + 1));
				w.setBlock(pos, S.with(s, "age", 0), TickWorld.UPDATE_INVISIBLE);
			} else {
				w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_INVISIBLE);
			}
		}
	}

	private static Pos below(Pos p, int n) { return p.add(0, -n, 0); }

	/** Mechanic sugar_cane_growth. */
	static final class SugarCane extends Stack {
		SugarCane(String n, Basic.Props p) { super(n, p); }
		@Override boolean canSurvive(TickWorld w, Pos pos) {
			BlockState below = w.get(pos.down());
			if (S.is(below, "sugar_cane")) return true;
			if (!CANE_SOIL.contains(below.shortName())) return false;
			for (Dir d : HORIZONTAL) {
				Pos p = pos.down().offset(d);
				if (w.fluidState(p).isWater() || S.is(w.get(p), "frosted_ice")) return true;
			}
			return false;
		}
	}

	/** Mechanic cactus_growth (without the 1.21.5 cactus flower). */
	static final class Cactus extends Stack {
		Cactus(String n, Basic.Props p) { super(n, p); }
		@Override boolean canSurvive(TickWorld w, Pos pos) {
			for (Dir d : HORIZONTAL) {
				BlockState s = w.get(pos.offset(d));
				if (s.isLava() || w.behavior(s).blocksMotion(s) && !S.is(s, "cactus")) return false;
			}
			BlockState below = w.get(pos.down());
			return (S.is(below, "cactus") || S.is(below, "sand") || S.is(below, "red_sand") || S.is(below, "suspicious_sand")) && !w.get(pos.up()).isLava();
		}
	}

	// ------------------------------------------------------------------------------------------------ kelp

	static boolean kelpCanSurvive(TickWorld w, Pos pos) {
		Pos bp = pos.down();
		BlockState bs = w.get(bp);
		if (S.is(bs, "magma_block")) return false;
		return S.is(bs, "kelp") || S.is(bs, "kelp_plant") || w.behavior(bs).sturdyTop(bs);
	}

	/** KelpBlock (GrowingPlantHeadBlock): 14% chance per random tick while age < 25. Mechanic kelp_growth. */
	static final class Kelp extends Basic {
		static final double GROW_CHANCE = 0.14; // kelp_growth: chance 0.14
		Kelp(String n, Basic.Props p) { super(n, p); }

		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "age", 0) < 25; }

		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age < 25 && w.random.nextDouble() < GROW_CHANCE) {
				Pos above = pos.up();
				BlockState a = w.get(above);
				if (a.isWater()) { // KelpBlock.canGrowInto: any water, a current turns into a source
					w.setBlock(above, S.with(s, "age", age + 1), TickWorld.UPDATE_ALL);
					w.event(SimEvent.Type.BLOCK_GROWN, above, "kelp age " + (age + 1));
				}
			}
		}

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == DOWN && !kelpCanSurvive(w, pos)) w.scheduleTick(pos, s.name(), 1);
			if (to == UP && (S.is(n, "kelp") || S.is(n, "kelp_plant"))) return BlockState.of("minecraft:kelp_plant");
			return s;
		}

		/**
		 * GrowingPlantHeadBlock.performBonemeal for kelp (mechanic bone_meal: kelp +1 block): valid while the block above is
		 * water; grows exactly one block (KelpBlock.getBlocksToGrowWhenBonemealed = 1) with age min(age+1, 25), at any age.
		 */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			Pos above = pos.up();
			if (!w.get(above).isWater()) return false;
			int age = Math.min(S.num(s, "age", 0) + 1, 25);
			w.setBlock(above, S.with(s, "age", age), TickWorld.UPDATE_ALL);
			w.event(SimEvent.Type.BLOCK_GROWN, above, "kelp age " + age + " (bone meal)");
			return true;
		}
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) { if (!kelpCanSurvive(w, pos)) w.destroyBlock(pos, true); }
	}

	/** KelpPlantBlock (GrowingPlantBodyBlock): becomes a head with a random age 0-24 when the block above stops being kelp. */
	static final class KelpPlant extends Basic {
		KelpPlant(String n, Basic.Props p) { super(n, p); }
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == DOWN && !kelpCanSurvive(w, pos)) w.scheduleTick(pos, s.name(), 1);
			if (to == UP && !S.is(n, "kelp") && !S.is(n, "kelp_plant")) return BlockState.of("minecraft:kelp[age=" + w.random.nextInt(25) + "]");
			return s;
		}
		/** GrowingPlantBodyBlock: bone meal on a body block goes to the head at the top of the plant. */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			Pos p = pos.up();
			while (S.is(w.get(p), "kelp_plant")) p = p.up();
			BlockState head = w.get(p);
			return S.is(head, "kelp") && w.behavior(head).boneMeal(w, p, head);
		}
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) { if (!kelpCanSurvive(w, pos)) w.destroyBlock(pos, true); }
	}

	// ------------------------------------------------------------------------------------------------ bamboo

	/** BambooStalkBlock: 1/3 chance per random tick while stage 0, up to 16 tall. Mechanic bamboo_growth. Light is assumed 15. */
	static final class Bamboo extends Basic {
		Bamboo(String n, Basic.Props p) { super(n, p); }
		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "stage", 0) == 0; }

		boolean canSurvive(TickWorld w, Pos pos) {
			BlockState b = w.get(pos.down());
			return S.is(b, "bamboo") || S.is(b, "bamboo_sapling") || BAMBOO_SOIL.contains(b.shortName());
		}

		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			if (S.num(s, "stage", 0) != 0) return;
			if (w.random.nextInt(3) == 0 && w.get(pos.up()).isAir()) {
				int below = 0;
				while (below < 16 && S.is(w.get(below(pos, below + 1)), "bamboo")) below++;
				int i = below + 1;
				if (i < 16) grow(w, pos, s, i);
			}
		}

		/** BambooStalkBlock.growBamboo. */
		private void grow(TickWorld w, Pos pos, BlockState s, int age) {
			BlockState b1 = w.get(pos.down());
			Pos p2 = below(pos, 2);
			BlockState b2 = w.get(p2);
			String leaves = "none";
			if (age >= 1) {
				if (!S.is(b1, "bamboo") || "none".equals(b1.get("leaves"))) leaves = "small";
				else {
					leaves = "large";
					if (S.is(b2, "bamboo")) {
						w.setBlock(pos.down(), S.with(b1, "leaves", "small"), TickWorld.UPDATE_ALL);
						w.setBlock(p2, S.with(b2, "leaves", "none"), TickWorld.UPDATE_ALL);
					}
				}
			}
			int thick = S.num(s, "age", 0) != 1 && !S.is(b2, "bamboo") ? 0 : 1;
			int stage = (age < 11 || !(w.random.nextFloat() < 0.25F)) && age != 15 ? 0 : 1;
			BlockState grown = new BlockState(s.name(), java.util.Map.of("age", String.valueOf(thick), "leaves", leaves, "stage", String.valueOf(stage)));
			w.setBlock(pos.up(), grown, TickWorld.UPDATE_ALL);
			w.event(SimEvent.Type.BLOCK_GROWN, pos.up(), "bamboo height " + (age + 1));
		}

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (!canSurvive(w, pos)) w.scheduleTick(pos, s.name(), 1);
			return s;
		}
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) { if (!canSurvive(w, pos)) w.destroyBlock(pos, true); }

		private int heightAbove(TickWorld w, Pos pos) { int i = 0; while (i < 16 && S.is(w.get(pos.add(0, i + 1, 0)), "bamboo")) i++; return i; }
		private int heightBelow(TickWorld w, Pos pos) { int i = 0; while (i < 16 && S.is(w.get(below(pos, i + 1)), "bamboo")) i++; return i; }

		/** BambooStalkBlock.performBonemeal (mechanic bone_meal: bamboo +1-2): grows the top 1-2 blocks, stopping at 16 tall or stage 1. */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int i = heightAbove(w, pos), j = heightBelow(w, pos);
			Pos top0 = pos.add(0, i, 0);
			if (i + j + 1 >= 16 || S.num(w.get(top0), "stage", 0) == 1 || !w.get(top0.up()).isAir()) return false; // isValidBonemealTarget
			int k = i + j + 1;
			int l = 1 + w.random.nextInt(2);
			for (int m = 0; m < l; m++) {
				Pos top = pos.add(0, i, 0);
				BlockState ts = w.get(top);
				if (k >= 16 || S.num(ts, "stage", 0) == 1 || !w.get(top.up()).isAir()) break;
				grow(w, top, ts, k);
				i++; k++;
			}
			return true;
		}
	}

	// ------------------------------------------------------------------------------------------------ crops and stems

	/** CropBlock.getGrowthSpeed: farmland under and around the crop, halved for crowded rows. Mechanic crop_growth. */
	static float growthSpeed(TickWorld w, Pos pos, String block) {
		float f = 1.0F;
		Pos below = pos.down();
		for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
			float f1 = 0;
			BlockState bs = w.get(below.add(i, 0, j));
			if (S.is(bs, "farmland")) { f1 = 1; if (S.num(bs, "moisture", 0) > 0) f1 = 3; }
			if (i != 0 || j != 0) f1 /= 4.0F;
			f += f1;
		}
		Pos n = pos.offset(NORTH), s = pos.offset(SOUTH), we = pos.offset(WEST), e = pos.offset(EAST);
		boolean ew = w.get(we).name().equals(block) || w.get(e).name().equals(block);
		boolean ns = w.get(n).name().equals(block) || w.get(s).name().equals(block);
		if (ew && ns) f /= 2.0F;
		else if (w.get(we.offset(NORTH)).name().equals(block) || w.get(e.offset(NORTH)).name().equals(block)
				|| w.get(e.offset(SOUTH)).name().equals(block) || w.get(we.offset(SOUTH)).name().equals(block)) f /= 2.0F;
		return f;
	}

	static final class Crop extends Basic {
		final int maxAge;
		Crop(String n, Basic.Props p, int maxAge) { super(n, p); this.maxAge = maxAge; }
		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "age", 0) < maxAge; }

		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age >= maxAge) return;
			float f = growthSpeed(w, pos, s.name());
			if (w.random.nextInt((int) (25.0F / f) + 1) == 0) {
				w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS);
				w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + " age " + (age + 1));
			}
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			return to == DOWN && !S.is(n, "farmland") ? BlockState.AIR : s;
		}

		/** CropBlock.growCrops (mechanic bone_meal): +2-5 stages; beetroots use (2-5)/3, so +1 with 75%. Used up whenever not fully grown. */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age >= maxAge) return false;
			int inc = 2 + w.random.nextInt(4);
			if (shortName.equals("beetroots")) inc /= 3;
			int na = Math.min(maxAge, age + inc);
			if (na != age) {
				w.setBlock(pos, S.with(s, "age", na), TickWorld.UPDATE_CLIENTS);
				w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + " age " + na + " (bone meal)");
			}
			return true;
		}
	}

	/** StemBlock: ages 0-7, then places its fruit on a random side (dirt or farmland below). Mechanic stem_growth. */
	static final class Stem extends Basic {
		final String fruit, attached;
		Stem(String n, Basic.Props p, String fruit, String attached) { super(n, p); this.fruit = fruit; this.attached = attached; }
		@Override public boolean randomlyTicks(BlockState s) { return true; }

		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			float f = growthSpeed(w, pos, s.name());
			if (w.random.nextInt((int) (25.0F / f) + 1) != 0) return;
			int age = S.num(s, "age", 0);
			if (age < 7) { w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS); return; }
			Dir d = HORIZONTAL[w.random.nextInt(4)];
			Pos bp = pos.offset(d);
			BlockState under = w.get(bp.down());
			if (w.get(bp).isAir() && (S.is(under, "farmland") || DIRT_TAG.contains(under.shortName()))) {
				w.setBlock(bp, BlockState.of(fruit), TickWorld.UPDATE_ALL);
				w.event(SimEvent.Type.BLOCK_GROWN, bp, BlockState.of(fruit).shortName() + " from stem at " + pos);
				w.setBlock(pos, new BlockState(attached, java.util.Map.of("facing", d.id())), TickWorld.UPDATE_ALL);
			}
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			return to == DOWN && !S.is(n, "farmland") ? BlockState.AIR : s;
		}

		/** StemBlock.performBonemeal: +2-5 stages up to 7; reaching 7 runs a random tick at once (which may place the fruit). */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age >= 7) return false;
			int na = Math.min(7, age + 2 + w.random.nextInt(4));
			BlockState ns = S.with(s, "age", na);
			w.setBlock(pos, ns, TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + " age " + na + " (bone meal)");
			if (na == 7) onRandomTick(w, pos, ns);
			return true;
		}
	}

	/** AttachedStemBlock: turns back into a grown stem (age 7) when its fruit is removed. */
	static final class AttachedStem extends Basic {
		final String fruit, stem;
		AttachedStem(String n, Basic.Props p, String fruit, String stem) { super(n, p); this.fruit = fruit; this.stem = stem; }
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == S.facing(s) && !n.name().equals(fruit)) return new BlockState(stem, java.util.Map.of("age", "7"));
			if (to == DOWN && !S.is(n, "farmland")) return BlockState.AIR;
			return s;
		}
	}
}
