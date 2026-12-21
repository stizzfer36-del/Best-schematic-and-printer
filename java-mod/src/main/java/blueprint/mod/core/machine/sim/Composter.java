package blueprint.mod.core.machine.sim;


import java.util.*;
import java.util.function.Predicate;

/**
 * Composter (ComposterBlock; mechanic composter). Its fill level 0-8 is the block state, so it has no block entity
 * and pistons move it. A compostable item raises the level with its chance (the first item into an empty composter
 * always does) and is used up either way. Reaching 7 schedules a 20 gt tick to 8 (ready); a hopper below then takes
 * one bone meal and the composter empties to 0. Hoppers insert only from above; comparators read the level.
 */
public final class Composter extends MachineBlock {
	Composter(String id) { super(id); }

	private static final Map<String, Float> CHANCES = new HashMap<>();
	private static void put(float c, String... ids) { for (String i : ids) CHANCES.put("minecraft:" + i, c); }
	static {
		put(0.3F, "jungle_leaves", "oak_leaves", "spruce_leaves", "dark_oak_leaves", "pale_oak_leaves", "acacia_leaves", "cherry_leaves",
				"birch_leaves", "azalea_leaves", "mangrove_leaves", "oak_sapling", "spruce_sapling", "birch_sapling", "jungle_sapling",
				"acacia_sapling", "cherry_sapling", "dark_oak_sapling", "pale_oak_sapling", "mangrove_propagule", "beetroot_seeds", "dried_kelp",
				"short_grass", "kelp", "melon_seeds", "pumpkin_seeds", "torchflower_seeds", "pitcher_pod", "wheat_seeds", "sweet_berries",
				"glow_berries", "seagrass", "small_dripleaf", "hanging_roots", "mangrove_roots", "moss_carpet", "pale_moss_carpet",
				"pale_hanging_moss", "pink_petals", "wildflowers", "leaf_litter", "bush", "short_dry_grass", "cactus_flower", "firefly_bush", "tall_dry_grass",
				"poplar_leaves", "orange_poplar_leaves", "red_poplar_leaves", "yellow_poplar_leaves", "poplar_sapling", "red_shrub"); // the last six: names of the newest blocks as a wiki copy lists them, ids not checked in the game
		put(0.5F, "dried_kelp_block", "tall_grass", "flowering_azalea_leaves", "cactus", "sugar_cane", "vine", "nether_sprouts",
				"weeping_vines", "twisting_vines", "melon_slice", "glow_lichen");
		put(0.65F, "sea_pickle", "lily_pad", "pumpkin", "carved_pumpkin", "melon", "apple", "beetroot", "carrot", "cocoa_beans", "potato",
				"wheat", "brown_mushroom", "red_mushroom", "mushroom_stem", "crimson_fungus", "warped_fungus", "nether_wart", "crimson_roots",
				"warped_roots", "shroomlight", "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip",
				"white_tulip", "pink_tulip", "oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose", "open_eyeblossom",
				"closed_eyeblossom", "fern", "sunflower", "lilac", "rose_bush", "peony", "large_fern", "spore_blossom", "azalea", "moss_block",
				"pale_moss_block", "big_dripleaf", "shelf_mushroom");
		put(0.85F, "hay_block", "brown_mushroom_block", "red_mushroom_block", "nether_wart_block", "warped_wart_block", "flowering_azalea",
				"bread", "baked_potato", "cookie", "straw_bed", "torchflower", "pitcher_plant");
		put(1.0F, "cake", "pumpkin_pie");
	}

	/** Chance that one item raises the level, or 0 if it is not compostable. */
	public static float chance(String id) { return id == null ? 0 : CHANCES.getOrDefault(S.ns(id), 0F); }

	/** ComposterBlock.insertItem: returns whether the item was taken (it is taken whether or not the level rose). */
	static boolean insert(TickWorld w, Pos pos, BlockState s, String id) {
		int level = S.num(s, "level", 0);
		float f = chance(id);
		if (level >= 7 || f <= 0) return false;
		if ((level != 0 || !(f > 0)) && w.random().nextDouble() >= f) {
			w.event(SimEvent.Type.COMPOSTED, pos, "1x " + id + " level stays " + level);
			return true;
		}
		int nl = level + 1;
		w.setBlock(pos, S.with(s, "level", nl), TickWorld.UPDATE_ALL);
		w.event(SimEvent.Type.COMPOSTED, pos, "1x " + id + " level " + nl);
		if (nl == 7) w.scheduleTick(pos, s.name(), 20);
		return true;
	}

	/** Takes the bone meal out of a ready composter (OutputContainer.removeItem empties it). */
	static String extract(TickWorld w, Pos pos, BlockState s, Predicate<String> fits) {
		if (S.num(s, "level", 0) != 8 || !fits.test("minecraft:bone_meal")) return null;
		w.setBlock(pos, S.with(s, "level", 0), TickWorld.UPDATE_ALL);
		w.event(SimEvent.Type.COMPOSTED, pos, "bone meal taken, level 0");
		return "minecraft:bone_meal";
	}

	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		if (S.num(s, "level", 0) == 7) {
			w.setBlock(pos, S.with(s, "level", 8), TickWorld.UPDATE_ALL);
			w.event(SimEvent.Type.COMPOSTED, pos, "ready (level 8)");
		}
	}

	/** ComposterBlock.onPlace: a composter placed at level 7 schedules its tick. */
	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) {
		MachineWorld.of(w).track(pos, s);
		if (S.num(s, "level", 0) == 7 && !old.name().equals(s.name())) w.scheduleTick(pos, s.name(), 20);
	}

	/** A player using a ready composter: the bone meal pops out above it and the composter empties. */
	public static void use(TickWorld w, Pos pos) {
		BlockState s = w.get(pos);
		if (S.num(s, "level", 0) == 8) {
			w.setBlock(pos, S.with(s, "level", 0), TickWorld.UPDATE_ALL);
			w.popResource(pos.up(), "minecraft:bone_meal", 1);
		}
	}

	@Override public boolean hasComparatorOutput(BlockState s) { return true; }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { return S.num(s, "level", 0); }
}
