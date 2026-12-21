package blueprint.mod.core.machine;

import static blueprint.mod.core.Check.*;

import blueprint.mod.core.machine.Forecasts.*;
import blueprint.mod.core.machine.sim.*;
import java.util.*;

public final class ForecastsTest {
	private static Front front(String block, String fluid, boolean source, boolean room, String below, String... living) { return new Front(BlockState.parse(block), fluid, source, room, BlockState.parse(below), Set.of(living)); }
	private static final Front AIR = front("minecraft:air", "", false, true, "minecraft:stone"), WALL = front("minecraft:stone", "", false, false, "minecraft:stone"), WATER = front("minecraft:water[level=0]", "water", true, true, "minecraft:stone");
	private static List<String> grid(String... s) { List<String> l = new ArrayList<>(List.of(s)); while (l.size() < 9) l.add(""); return l; }
	private static void gives(String want, int n, String item, Front f) { Output o = Forecasts.dispenser(item, f); same(want + " x" + n, o.result() + " x" + o.count(), item); }

	public static void main(String[] a) {
		// composter
		near(1, Forecasts.compost(0, 7, 1), 1e-9, "seven sure layers"); near(0, Forecasts.compost(0, 6, 1), 1e-9, "six are not enough"); near(.5, Forecasts.compost(6, 1, .5), 1e-9, "one layer at half");
		near(1, Forecasts.compost(7, 0, 0), 1e-9, "full stays full"); near(0, Forecasts.compost(0, 64, 0), 1e-9, "not compostable");
		for (var e : Map.of("wheat_seeds", .3, "sugar_cane", .5, "wheat", .65, "torchflower", .85, "cake", 1.0, "cobblestone", 0.0, "oak_leaves", .3, "moss_block", .65).entrySet()) near(e.getValue(), Forecasts.compostable(e.getKey()), 1e-6, e.getKey());
		// bone meal
		near(.25, Forecasts.ripe("wheat", 2, 1), 1e-9, "wheat 2 to 7 needs the 5"); near(1, Forecasts.ripe("wheat", 5, 1), 1e-9, "wheat 5"); near(1, Forecasts.ripe("wheat", 0, 4), 1e-9, "four at most");
		near(0, Forecasts.ripe("torchflower_crop", 0, 1), 1e-9, "a torchflower goes one step"); near(1, Forecasts.ripe("torchflower_crop", 0, 2), 1e-9, "two make the flower"); near(1, Forecasts.ripe("torchflower_crop", 1, 1), 1e-9, "the last step");
		near(.75, Forecasts.ripe("beetroots", 2, 1), 1e-9, "beetroot fails one in four"); near(-1, Forecasts.ripe("nether_wart", 0, 1), 1e-9, "not for nether wart");
		// furnace
		same(new Output("furnace", 1600, "iron_ingot", 8), Forecasts.furnace("furnace", "raw_iron", 12, "coal", 1, 0, 0, "", 0), "a coal does eight"); same(new Output("blast_furnace", 800, "iron_ingot", 8), Forecasts.furnace("blast_furnace", "raw_iron", 12, "coal", 1, 0, 0, "", 0), "twice as fast, as many");
		same("unknown", Forecasts.furnace("smoker", "raw_iron", 12, "coal", 1, 0, 0, "", 0).result(), "no iron in a smoker"); same(8, Forecasts.furnace("smoker", "beef", 12, "coal", 1, 0, 0, "", 0).count(), "beef in a smoker");
		same(new Output("furnace", 12800, "stone", 64), Forecasts.furnace("furnace", "cobblestone", 100, "lava_bucket", 1, 0, 0, "", 0), "a stack is all that fits");
		same(0, Forecasts.furnace("furnace", "cobblestone", 9, "", 0, 0, 0, "", 0).count(), "no fuel, nothing"); same(1, Forecasts.furnace("furnace", "cobblestone", 9, "", 0, 60, 150, "", 0).count(), "the fire that burns finishes one");
		same("output blocked by glass", Forecasts.furnace("furnace", "cobblestone", 9, "coal", 1, 0, 0, "glass", 3).result(), "other output"); same(4, Forecasts.furnace("furnace", "cobblestone", 9, "coal", 1, 0, 0, "stone", 60).count(), "room for four");
		// crafter
		same(new Output("crafter", 4, "crafting_table", 1), Forecasts.crafter(grid("oak_planks", "birch_planks", "", "spruce_planks", "oak_planks")), "mixed planks");
		same("chest", Forecasts.crafter(List.of("oak_planks", "birch_planks", "oak_planks", "cherry_planks", "", "oak_planks", "oak_planks", "oak_planks", "bamboo_planks")).result(), "mixed chest"); same(9, Forecasts.crafter(grid("iron_block")).count(), "block to ingots");
		same("unknown", Forecasts.crafter(grid("dirt", "bone_meal", "egg")).result(), "no such recipe"); that(!Forecasts.crafterSays(grid("dirt", "bone_meal", "egg")).isEmpty(), "says why"); throwing(IllegalArgumentException.class, () -> Forecasts.crafter(List.of("dirt")), "nine slots");
		// dispenser
		gives("water", 1, "water_bucket", AIR); gives("eject water bucket", 1, "water_bucket", WALL); gives("water into the oak slab", 1, "water_bucket", front("minecraft:oak_slab[type=bottom,waterlogged=false]", "", false, false, "minecraft:stone")); gives("eject lava bucket", 1, "lava_bucket", front("minecraft:oak_slab[type=bottom,waterlogged=false]", "", false, false, "minecraft:stone"));
		gives("collect water", 1, "bucket", WATER); gives("eject bucket", 1, "bucket", AIR); gives("eject bucket", 1, "bucket", front("minecraft:water[level=3]", "water", false, true, "minecraft:stone")); gives("water bottle", 1, "glass_bottle", WATER);
		gives("fire", 1, "flint_and_steel", AIR); gives("light the TNT", 1, "flint_and_steel", front("minecraft:tnt[unstable=false]", "", false, false, "minecraft:stone")); gives("nothing to light", 0, "flint_and_steel", WALL);
		gives("fertilize wheat", 1, "bone_meal", front("minecraft:wheat[age=3]", "", false, false, "minecraft:farmland")); gives("nothing to fertilize", 0, "bone_meal", front("minecraft:wheat[age=7]", "", false, false, "minecraft:farmland")); gives("nothing to fertilize", 0, "bone_meal", AIR);
		gives("honeycomb", 3, "shears", front("minecraft:beehive[honey_level=5]", "", false, false, "minecraft:stone")); gives("nothing to shear", 0, "shears", AIR); gives("shear it", 1, "shears", front("minecraft:air", "", false, true, "minecraft:stone", "sheep"));
		gives("put the cart on the rail", 1, "tnt_minecart", front("minecraft:rail[shape=north_south]", "", false, false, "minecraft:stone")); gives("primed TNT (80 tick fuse)", 1, "tnt", WALL); gives("eject cobblestone", 1, "cobblestone", AIR);
		cart(); done(ForecastsTest.class);
	}
	private static void cart() {
		Grid g = new Grid(); for (int x = 0; x < 6; x++) g.put(x, 0, 0, "minecraft:stone").put(x, 1, 0, x == 2 ? "minecraft:detector_rail[powered=false,shape=east_west]" : "minecraft:rail[shape=east_west]");
		Ride r = Forecasts.ride(g, new Pos(0, 1, 0), Dir.EAST, .4, 200); same("off rail", r.end(), "it runs out over the end"); same(6, r.path().size(), "six rails"); same(1, r.detectors(), "one detector");
		same("horizon", Forecasts.ride(g, new Pos(0, 1, 0), Dir.EAST, .4, 5).end(), "short look"); same("off rail", Forecasts.ride(g, new Pos(0, 5, 0), Dir.EAST, .4, 5).end(), "no rail"); g.unseen.add(new Pos(0, 1, 0)); same("unloaded", Forecasts.ride(g, new Pos(0, 1, 0), Dir.EAST, .4, 5).end(), "not loaded");
		Grid b = new Grid(); for (int x = 0; x < 9; x++) b.put(x, 0, 0, "minecraft:stone").put(x, 1, 0, x == 3 ? "minecraft:powered_rail[powered=false,shape=east_west]" : "minecraft:rail[shape=east_west]"); r = Forecasts.ride(b, new Pos(0, 1, 0), Dir.EAST, .4, 200); same("stopped", r.end(), "an unpowered rail brakes"); same(new Pos(3, 1, 0), r.path().getLast(), "it stops there");
	}
}
