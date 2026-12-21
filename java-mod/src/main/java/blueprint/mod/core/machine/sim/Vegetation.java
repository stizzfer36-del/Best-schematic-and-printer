package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Plants added by the machine module: their survival (they pop when their support goes) and their bone meal
 * reactions (BonemealableBlock), plus random-tick growth where the plant grows by itself. Light is not simulated, so
 * light-dependent growth acts as if the light level were 15 (SIMPLIFICATIONS.md).
 */
final class Vegetation {
	private Vegetation() {}

	static final List<String> SMALL_FLOWERS = List.of("dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip",
			"orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose", "torchflower",
			"open_eyeblossom", "closed_eyeblossom");
	static final List<String> TALL_FLOWERS = List.of("sunflower", "lilac", "rose_bush", "peony");

	/** Registers every plant behaviour of this module. */
	static void register() {
		java.util.function.BiConsumer<String, java.util.function.Function<String, BlockBehavior>> reg =
				(id, f) -> BlockBehaviors.register("minecraft:" + id, f);
		for (String s : SMALL_FLOWERS) reg.accept(s, id -> new Plant(id, Plant.Soil.DIRT, false));
		for (String s : List.of("short_grass", "fern")) reg.accept(s, id -> new Plant(id, Plant.Soil.DIRT, false));
		for (String s : TALL_FLOWERS) reg.accept(s, id -> new Plant(id, Plant.Soil.DIRT, true));
		for (String s : List.of("tall_grass", "large_fern")) reg.accept(s, id -> new Plant(id, Plant.Soil.DIRT, true));
		for (String s : List.of("moss_carpet", "pale_moss_carpet")) reg.accept(s, id -> new Plant(id, Plant.Soil.ANY, false));
		for (String s : List.of("crimson_roots", "warped_roots", "nether_sprouts", "crimson_fungus", "warped_fungus"))
			reg.accept(s, id -> new Plant(id, Plant.Soil.NETHER, false));
		for (String sp : Trees.SPECIES) reg.accept(sp + "_sapling", id -> new Sapling(id, sp));
		reg.accept("bamboo_sapling", BambooSapling::new);
		reg.accept("sweet_berry_bush", SweetBerryBush::new);
		reg.accept("cocoa", Cocoa::new);
		reg.accept("sea_pickle", SeaPickle::new);
		reg.accept("seagrass", Seagrass::new);
		reg.accept("grass_block", GrassBlock::new);
		reg.accept("moss_block", id -> new Moss(id, false));
		reg.accept("pale_moss_block", id -> new Moss(id, true));
		reg.accept("crimson_nylium", Nylium::new);
		reg.accept("warped_nylium", Nylium::new);
		reg.accept("netherrack", Netherrack::new);
		reg.accept("azalea", Azalea::new);
		reg.accept("flowering_azalea", Azalea::new);
		reg.accept("glow_lichen", GlowLichen::new);
		reg.accept("pink_petals", FlowerBed::new);
		reg.accept("wildflowers", FlowerBed::new);
	}

	// ------------------------------------------------------------------------------------------------ generic plant

	/** A bush on soil (BushBlock / DoublePlantBlock): pops when the soil (or the other half) goes. */
	static class Plant extends MachineBlock {
		enum Soil { DIRT, NETHER, ANY }
		final Soil soil; final boolean dbl;
		Plant(String id, Soil soil, boolean dbl) { super(id); this.soil = soil; this.dbl = dbl; }

		static boolean netherSoil(BlockState s) {
			String n = s.shortName();
			return n.endsWith("_nylium") || n.equals("soul_soil") || n.equals("mycelium") || Growth.dirtOrFarmland(s);
		}
		boolean onSoil(BlockState below) {
			return switch (soil) {
				case DIRT -> Growth.dirtOrFarmland(below);
				case NETHER -> netherSoil(below);
				case ANY -> !below.isAir();
			};
		}
		boolean upper(BlockState s) { return "upper".equals(s.get("half")); }

		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (!dbl) return to == Dir.DOWN && !onSoil(n) ? BlockState.AIR : s;
			if (upper(s)) {
				if (to == Dir.DOWN && !(n.name().equals(s.name()) && !upper(n))) { w.setBlock(pos, BlockState.AIR, TickWorld.UPDATE_ALL); return BlockState.AIR; }
				return s;
			}
			if (to == Dir.DOWN && !onSoil(n)) return BlockState.AIR;
			if (to == Dir.UP && !(n.name().equals(s.name()) && upper(n))) return BlockState.AIR;
			return s;
		}

		/** Short grass and ferns grow into their tall forms when there is room above; tall flowers drop a copy. */
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (shortName.equals("short_grass") || shortName.equals("fern")) {
				if (!w.get(pos.up()).isAir()) return false;
				toDouble(w, pos, shortName.equals("fern") ? "large_fern" : "tall_grass");
				return true;
			}
			if (dbl && TALL_FLOWERS.contains(shortName)) {
				w.popResource(pos, id, 1);
				w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + " dropped a copy (bone meal)");
				return true;
			}
			return false;
		}

		static void toDouble(TickWorld w, Pos pos, String tall) {
			if (!w.get(pos.up()).isAir()) return;
			w.setBlock(pos.up(), S.state(tall + "[half=upper]"), TickWorld.UPDATE_CLIENTS);
			w.setBlock(pos, S.state(tall + "[half=lower]"), TickWorld.UPDATE_ALL);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, tall);
		}
		static void placeDouble(TickWorld w, Pos pos, String tall) {
			w.setBlock(pos.up(), S.state(tall + "[half=upper]"), TickWorld.UPDATE_CLIENTS);
			w.setBlock(pos, S.state(tall + "[half=lower]"), TickWorld.UPDATE_CLIENTS);
		}
	}

	// ------------------------------------------------------------------------------------------------ saplings

	/** SaplingBlock: stage 0 -> 1 -> tree; 1/7 per random tick (light assumed >= 9); bone meal always used, 45% to advance. */
	static final class Sapling extends Plant {
		final String species;
		Sapling(String id, String species) { super(id, Soil.DIRT, false); this.species = species; }
		@Override public boolean randomlyTicks(BlockState s) { return true; }
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) { if (w.random().nextInt(7) == 0) advance(w, pos, s); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (w.random().nextFloat() < 0.45F) advance(w, pos, s);
			return true;
		}
		void advance(TickWorld w, Pos pos, BlockState s) {
			if (S.num(s, "stage", 0) == 0) { w.setBlock(pos, S.with(s, "stage", 1), TickWorld.UPDATE_INVISIBLE); return; }
			Trees.grow(w, pos, species);
		}
	}

	/** BambooSaplingBlock: grows a bamboo stalk above (1/3 per random tick, or bone meal) and turns into bamboo. */
	static final class BambooSapling extends MachineBlock {
		BambooSapling(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return true; }
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) { if (w.random().nextInt(3) == 0 && w.get(pos.up()).isAir()) grow(w, pos); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.get(pos.up()).isAir()) return false;
			grow(w, pos);
			return true;
		}
		private void grow(TickWorld w, Pos pos) {
			w.setBlock(pos.up(), S.state("bamboo[age=0,leaves=small,stage=0]"), TickWorld.UPDATE_ALL);
			w.event(SimEvent.Type.BLOCK_GROWN, pos.up(), "bamboo from sapling");
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == Dir.UP && S.is(n, "bamboo")) return S.state("bamboo[age=0,leaves=none,stage=0]");
			return s;
		}
	}

	/** SweetBerryBushBlock: ages 0-3, 1/5 per random tick; bone meal +1 while below 3. */
	static final class SweetBerryBush extends Plant {
		SweetBerryBush(String id) { super(id, Soil.DIRT, false); }
		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "age", 0) < 3; }
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age < 3 && w.random().nextInt(5) == 0) { w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS); w.event(SimEvent.Type.BLOCK_GROWN, pos, "sweet berry bush age " + (age + 1)); }
		}
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age >= 3) return false;
			w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, "sweet berry bush age " + (age + 1) + " (bone meal)");
			return true;
		}
	}

	/** CocoaBlock: on a jungle log in its facing direction; ages 0-2, 1/5 per random tick; bone meal +1. */
	static final class Cocoa extends MachineBlock {
		Cocoa(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return S.num(s, "age", 0) < 2; }
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (w.random().nextInt(5) == 0 && age < 2) { w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS); w.event(SimEvent.Type.BLOCK_GROWN, pos, "cocoa age " + (age + 1)); }
		}
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int age = S.num(s, "age", 0);
			if (age >= 2) return false;
			w.setBlock(pos, S.with(s, "age", age + 1), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, "cocoa age " + (age + 1) + " (bone meal)");
			return true;
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == S.facing(s)) {
				String nn = n.shortName();
				if (!(nn.equals("jungle_log") || nn.equals("jungle_wood") || nn.equals("stripped_jungle_log") || nn.equals("stripped_jungle_wood"))) return BlockState.AIR;
			}
			return s;
		}
	}

	/** SeaPickleBlock: bone meal on a living (waterlogged) pickle on a coral block makes it 4 and spreads pickles onto coral. */
	static final class SeaPickle extends MachineBlock {
		SeaPickle(String id) { super(id); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!S.bool(s, "waterlogged") || !Growth.isCoralBlock(w.get(pos.down()))) return false;
			int n = Growth.seaPickles(w, pos);
			w.setBlock(pos, S.with(s, "pickles", 4), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, "sea pickles 4, spread " + n);
			return true;
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			return to == Dir.DOWN && !w.behavior(n).sturdyTop(n) ? BlockState.AIR : s;
		}
	}

	/** SeagrassBlock: bone meal turns it into tall seagrass if water is above. */
	static final class Seagrass extends MachineBlock {
		Seagrass(String id) { super(id); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.get(pos.up()).isWater()) return false;
			grow(w, pos);
			return true;
		}
		static void grow(TickWorld w, Pos pos) {
			w.setBlock(pos, S.state("tall_seagrass[half=lower]"), TickWorld.UPDATE_CLIENTS);
			w.setBlock(pos.up(), S.state("tall_seagrass[half=upper]"), TickWorld.UPDATE_CLIENTS);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, "tall seagrass");
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			return to == Dir.DOWN && !Growth.seagrassCanSurvive(w, pos) ? BlockState.AIR : s; // destroyBlock leaves the water
		}
	}

	/** GrassBlock: bone meal grows short grass and flowers around; random ticks spread grass to dirt (3x5x3, 4 tries). */
	static final class GrassBlock extends MachineBlock {
		GrassBlock(String id) { super(id); }
		@Override public boolean randomlyTicks(BlockState s) { return true; }
		static boolean canBeGrass(TickWorld w, Pos pos) {
			BlockState a = w.get(pos.up());
			if (S.is(a, "snow") && S.num(a, "layers", 1) == 1) return true;
			if (w.fluidState(pos.up()).amount() == 8) return false;
			return w.behavior(a).lightBlock(a) < 15;
		}
		@Override public void onRandomTick(TickWorld w, Pos pos, BlockState s) {
			if (!canBeGrass(w, pos)) { w.setBlock(pos, BlockState.of("minecraft:dirt"), TickWorld.UPDATE_ALL); return; }
			Random r = w.random();
			for (int i = 0; i < 4; i++) {
				Pos p = pos.add(r.nextInt(3) - 1, r.nextInt(5) - 3, r.nextInt(3) - 1);
				if (S.is(w.get(p), "dirt") && canBeGrass(w, p) && !w.fluidState(p.up()).isWater()) {
					w.setBlock(p, BlockState.parse("minecraft:grass_block[snowy=false]"), TickWorld.UPDATE_ALL);
					w.event(SimEvent.Type.BLOCK_GROWN, p, "grass spread");
				}
			}
		}
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.get(pos.up()).isAir()) return false;
			Growth.grassBonemeal(w, pos);
			return true;
		}
	}

	/** MossBlock / PaleMossBlock: bone meal (air above) places a moss patch around it. */
	static final class Moss extends MachineBlock {
		final boolean pale;
		Moss(String id, boolean pale) { super(id); this.pale = pale; }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.get(pos.up()).isAir()) return false;
			Growth.mossPatch(w, pos.up(), pale);
			return true;
		}
	}

	/** NyliumBlock: bone meal (air above) places roots and fungi around (warped also nether sprouts, 1/8 twisting vines skipped). */
	static final class Nylium extends MachineBlock {
		Nylium(String id) { super(id); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.get(pos.up()).isAir()) return false;
			boolean warped = shortName.startsWith("warped");
			int n = Growth.netherVegetation(w, pos.up(), warped, false);
			if (warped) n += Growth.netherVegetation(w, pos.up(), true, true);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + " bone meal: " + n + " plants");
			return true;
		}
	}

	/** NetherrackBlock: bone meal turns it into a nylium found in the 3x3x3 around it. */
	static final class Netherrack extends MachineBlock {
		Netherrack(String id) { super(id); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			BlockState a = w.get(pos.up());
			if (w.behavior(a).lightBlock(a) >= 15) return false;
			boolean crimson = false, warped = false;
			for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
				BlockState b = w.get(pos.add(x, y, z));
				if (S.is(b, "crimson_nylium")) crimson = true;
				if (S.is(b, "warped_nylium")) warped = true;
			}
			if (!crimson && !warped) return false;
			String to = warped && crimson ? (w.random().nextBoolean() ? "warped_nylium" : "crimson_nylium") : warped ? "warped_nylium" : "crimson_nylium";
			w.setBlock(pos, S.state(to), TickWorld.UPDATE_ALL);
			return true;
		}
	}

	/** AzaleaBlock: bone meal (no fluid above) is always used and has a 45% chance to grow an azalea tree. */
	static final class Azalea extends Plant {
		Azalea(String id) { super(id, Soil.DIRT, false); }
		@Override boolean onSoil(BlockState below) { return Growth.dirtOrFarmland(below) || S.is(below, "clay"); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!w.fluidState(pos.up()).isEmpty()) return false;
			if (w.random().nextFloat() < 0.45F) Trees.azalea(w, pos, w.random());
			return true;
		}
	}

	/** GlowLichenBlock: bone meal spreads one face (MultifaceSpreader). */
	static final class GlowLichen extends MachineBlock {
		GlowLichen(String id) { super(id); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			if (!Growth.spreadLichen(w, pos, s, true)) return false;
			Growth.spreadLichen(w, pos, s, false);
			return true;
		}
	}

	/** FlowerBedBlock (pink petals, wildflowers): bone meal adds a flower up to 4, then drops a copy. */
	static final class FlowerBed extends Plant {
		FlowerBed(String id) { super(id, Soil.DIRT, false); }
		@Override public boolean boneMeal(TickWorld w, Pos pos, BlockState s) {
			int n = S.num(s, "flower_amount", 1);
			if (n < 4) w.setBlock(pos, S.with(s, "flower_amount", n + 1), TickWorld.UPDATE_CLIENTS);
			else w.popResource(pos, id, 1);
			w.event(SimEvent.Type.BLOCK_GROWN, pos, shortName + (n < 4 ? " " + (n + 1) : " dropped a copy"));
			return true;
		}
	}
}
