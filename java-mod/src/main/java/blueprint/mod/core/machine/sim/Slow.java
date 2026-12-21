package blueprint.mod.core.machine.sim;

/** More that happens on random ticks: farmland getting wet and dry, nether wart, torchflowers, dripstone filling a cauldron. */
final class Slow {
	private Slow() {}

	static void register() {
		BlockBehaviors.register("farmland", Farmland::new);
		BlockBehaviors.register("nether_wart", NetherWart::new);
		BlockBehaviors.register("torchflower_crop", Torchflower::new);
		BlockBehaviors.register("pointed_dripstone", Dripstone::new);
	}

	/** FarmlandBlock: water within 4 blocks at its height or one higher keeps it at 7; else it loses 1 per random tick and turns to dirt when dry and bare. Trampling is left out. */
	static final class Farmland extends MachineBlock {
		Farmland(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return true; }
		static boolean nearWater(TickWorld w, Pos p) {
			for (int y = 0; y <= 1; y++) for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) if (w.fluidState(p.add(x, y, z)).isWater()) return true;
			return false;
		}
		@Override public void onRandomTick(TickWorld w, Pos p, BlockState s) {
			int wet = S.num(s, "moisture", 0);
			if (nearWater(w, p)) { if (wet < 7) w.setBlock(p, S.with(s, "moisture", 7), TickWorld.UPDATE_CLIENTS); return; }
			if (wet > 0) { w.setBlock(p, S.with(s, "moisture", wet - 1), TickWorld.UPDATE_CLIENTS); return; }
			String up = w.get(p.up()).shortName();
			boolean crop = up.equals("wheat") || up.equals("carrots") || up.equals("potatoes") || up.equals("beetroots") || up.endsWith("_stem") || up.equals("torchflower_crop") || up.equals("pitcher_crop");
			if (!crop) { w.setBlock(p, BlockState.of("minecraft:dirt"), TickWorld.UPDATE_ALL); w.event(SimEvent.Type.BLOCK_CREATED, p, "farmland dried to dirt"); }
		}
		/** A solid block on it turns it to dirt. */
		@Override public BlockState updateShape(TickWorld w, Pos p, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == Dir.UP && w.behavior(n).blocksMotion(n) && !n.shortName().endsWith("_fence_gate") && !S.is(n, "moving_piston") && w.behavior(n).isConductor(n)) return BlockState.of("minecraft:dirt");
			return s;
		}
	}

	/** NetherWartBlock: ages 0-3, one in ten random ticks; no bone meal. */
	static final class NetherWart extends MachineBlock {
		NetherWart(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "age", 0) < 3; }
		@Override public void onRandomTick(TickWorld w, Pos p, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age < 3 && w.random().nextInt(10) == 0) { w.setBlock(p, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS); w.event(SimEvent.Type.BLOCK_GROWN, p, "nether_wart age " + (age + 1)); }
		}
		@Override public BlockState updateShape(TickWorld w, Pos p, BlockState s, Dir to, BlockState n, Pos np) { return to == Dir.DOWN && !S.is(n, "soul_sand") ? BlockState.AIR : s; }
	}

	/** TorchflowerCropBlock: age 0, 1, then the flower; two of three random ticks count; bone meal always gives exactly one step. */
	static final class Torchflower extends MachineBlock {
		Torchflower(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return true; }
		@Override public void onRandomTick(TickWorld w, Pos p, BlockState s) { if (w.random().nextInt(3) != 0 && w.random().nextInt((int) (25 / Plants.growthSpeed(w, p, s.name())) + 1) == 0) step(w, p, s); }
		@Override public boolean boneMeal(TickWorld w, Pos p, BlockState s) { step(w, p, s); return true; }
		private static void step(TickWorld w, Pos p, BlockState s) {
			int age = S.num(s, "age", 0) + 1;
			w.setBlock(p, age >= 2 ? BlockState.of("minecraft:torchflower") : S.with(s, "age", age), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, p, "torchflower age " + age);
		}
		@Override public BlockState updateShape(TickWorld w, Pos p, BlockState s, Dir to, BlockState n, Pos np) { return to == Dir.DOWN && !S.is(n, "farmland") ? BlockState.AIR : s; }
	}

	/** PointedDripstoneBlock.maybeTransferFluid: the topmost stalactite block with a source over the block it hangs on fills a cauldron up to 11 below its tip. Growing is left out. */
	static final class Dripstone extends MachineBlock {
		Dripstone(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return "down".equals(s.get("vertical_direction")); }
		@Override public void onRandomTick(TickWorld w, Pos p, BlockState s) {
			if (S.is(w.get(p.up()), "pointed_dripstone")) return;
			FluidState f = w.fluidState(p.up().up());
			if (!f.isSource() || w.random().nextFloat() > (f.isLava() ? .05859375f : .17578125f)) return;
			Pos tip = p; for (int i = 0; i < 11 && S.is(w.get(tip.down()), "pointed_dripstone") && "down".equals(w.get(tip.down()).get("vertical_direction")); i++) tip = tip.down();
			Pos q = tip;
			for (int i = 0; i < 11; i++) {
				q = q.down(); BlockState c = w.get(q);
				if (c.isAir()) continue;
				if (S.is(c, "cauldron")) fill(w, q, f.isLava() ? BlockState.of("minecraft:lava_cauldron") : BlockState.parse("minecraft:water_cauldron[level=1]"));
				else if (S.is(c, "water_cauldron") && f.isWater() && S.num(c, "level", 1) < 3) fill(w, q, S.with(c, "level", S.num(c, "level", 1) + 1));
				return;
			}
		}
		private static void fill(TickWorld w, Pos p, BlockState s) { w.setBlock(p, s, TickWorld.UPDATE_ALL); w.event(SimEvent.Type.BLOCK_CREATED, p, s + " (dripstone)"); }
	}
}
