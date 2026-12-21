package blueprint.mod.core.machine.sim;


import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static blueprint.mod.core.machine.sim.BlockBehavior.PistonMove.*;

/**
 * Registry: block id -> {@link BlockBehavior}. Special blocks get their own class; every other block gets a
 * {@link Basic} whose physical properties are worked out here. Piston behaviour comes first from the "movable" field
 * of the owner's block list ({@link GameData}) (mechanic {@code piston_push}), then from the name lists below.
 */
final class BlockBehaviors {
	private BlockBehaviors() {}

	private static final Map<String, BlockBehavior> CACHE = new ConcurrentHashMap<>();
	private static volatile Map<String, String> movable;

	private static volatile int version;
	static BlockBehavior of(BlockState s) {
		if (s.behaviorAt == version) return s.behavior;
		int v = version; BlockBehavior b = CACHE.computeIfAbsent(s.name(), BlockBehaviors::create);
		s.behavior = b; s.behaviorAt = v;
		return b;
	}

	private static final Map<String, java.util.function.Function<String, BlockBehavior>> REGISTERED = new ConcurrentHashMap<>();
	/** Lets a module (mob, tnt, cart, machine) supply the behaviour for a block id ({@code minecraft:...}); wins over the built-ins. */
	public static void register(String id, java.util.function.Function<String, BlockBehavior> make) {
		REGISTERED.put(id.contains(":") ? id : "minecraft:" + id, make);
		CACHE.remove(id.contains(":") ? id : "minecraft:" + id); version++;
	}
	static boolean special(String id) { return REGISTERED.containsKey(id); }
	/** The built-in behaviour for an id, ignoring registrations (for modules that wrap a built-in). */
	public static BlockBehavior builtin(String id) { return create(id.contains(":") ? id : "minecraft:" + id, true); }

	private static BlockBehavior create(String id) { return create(id, false); }

	private static BlockBehavior create(String id, boolean builtinOnly) {
		if (!builtinOnly && REGISTERED.containsKey(id)) return REGISTERED.get(id).apply(id);
		String n = id.startsWith("minecraft:") ? id.substring(10) : id;
		Basic.Props p = TOLD.containsKey(id) ? TOLD.get(id) : basic(n);
		switch (n) {
			case "redstone_wire": return new Redstone.Wire(n, p);
			case "redstone_torch": return new Redstone.Torch(n, p, false);
			case "redstone_wall_torch": return new Redstone.Torch(n, p, true);
			case "redstone_block": return new Redstone.Block(n, p);
			case "lever": return new Redstone.Lever(n, p);
			case "repeater": return new Diode.Repeater(n, p);
			case "comparator": return new Diode.Comparator(n, p);
			case "observer": return new Observer(n, p);
			case "piston": return new Pistons.Base(n, p, false);
			case "sticky_piston": return new Pistons.Base(n, p, true);
			case "piston_head": return new Pistons.Head(n, p);
			case "moving_piston": return new Pistons.Moving(n, p);
			case "sugar_cane": return new Plants.SugarCane(n, p);
			case "cactus": return new Plants.Cactus(n, p);
			case "kelp": return new Plants.Kelp(n, p);
			case "kelp_plant": return new Plants.KelpPlant(n, p);
			case "bamboo": return new Plants.Bamboo(n, p);
			case "wheat": case "carrots": case "potatoes": return new Plants.Crop(n, p, 7);
			case "beetroots": return new Plants.Crop(n, p, 3);
			case "melon_stem": return new Plants.Stem(n, p, "minecraft:melon", "minecraft:attached_melon_stem");
			case "pumpkin_stem": return new Plants.Stem(n, p, "minecraft:pumpkin", "minecraft:attached_pumpkin_stem");
			case "attached_melon_stem": return new Plants.AttachedStem(n, p, "minecraft:melon", "minecraft:melon_stem");
			case "attached_pumpkin_stem": return new Plants.AttachedStem(n, p, "minecraft:pumpkin", "minecraft:pumpkin_stem");
			case "water": case "lava": return new Liquid(n, p);
			case "hopper": return new ContainerBlock.Hopper(n, p);
			case "dropper": return new ContainerBlock.Dropper(n, p);
			case "dispenser": return new ContainerBlock.Dropper(n, p);
			case "chest": case "trapped_chest": case "barrel": return new ContainerBlock(n, p);
			case "sand": case "red_sand": case "gravel": case "suspicious_sand": case "suspicious_gravel":
			case "anvil": case "chipped_anvil": case "damaged_anvil": case "dragon_egg":
				return new Gravity(n, p);
			default:
				if (n.endsWith("_concrete_powder")) return new Gravity(n, p);
				if (n.endsWith("_button")) return new Redstone.Button(n, p, n.equals("stone_button") || n.equals("polished_blackstone_button") ? 20 : 30);
				if (n.endsWith("shulker_box")) return new ContainerBlock(n, p);
				return new Basic(n, p);
		}
	}

	// ------------------------------------------------------------------------------------------- properties

	static final double[] NONE = null;
	private static final Set<String> NO_COLLISION = Set.of(
			"air", "cave_air", "void_air", "water", "lava", "bubble_column", "sugar_cane", "kelp", "kelp_plant", "seagrass", "tall_seagrass",
			"short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "wheat", "carrots", "potatoes", "beetroots", "melon_stem",
			"pumpkin_stem", "attached_melon_stem", "attached_pumpkin_stem", "nether_wart", "sweet_berry_bush", "bamboo_sapling", "bamboo",
			"torch", "wall_torch", "soul_torch", "soul_wall_torch", "redstone_torch", "redstone_wall_torch", "redstone_wire", "lever",
			"tripwire", "tripwire_hook", "fire", "soul_fire", "vine", "glow_lichen", "cobweb", "ladder", "moving_piston", "structure_void",
			"light", "brown_mushroom", "red_mushroom", "crimson_fungus", "warped_fungus", "crimson_roots", "warped_roots", "nether_sprouts",
			"dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip",
			"oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose", "sunflower", "lilac", "rose_bush", "peony", "torchflower",
			"pitcher_plant", "rail", "powered_rail", "detector_rail", "activator_rail", "hanging_roots", "spore_blossom", "cave_vines",
			"cave_vines_plant", "weeping_vines", "weeping_vines_plant", "twisting_vines", "twisting_vines_plant", "pink_petals", "end_portal",
			"nether_portal", "end_gateway", "small_dripleaf", "pale_hanging_moss", "torchflower_crop", "pitcher_crop", "open_eyeblossom", "closed_eyeblossom", "bush",
			"firefly_bush", "short_dry_grass", "tall_dry_grass", "leaf_litter", "wildflowers", "cactus_flower", "resin_clump", "copper_torch", "copper_wall_torch", "cocoa", "sculk_vein");
	private static final Set<String> NEVER_CONDUCTOR = Set.of(
			"glass", "tinted_glass", "glowstone", "observer", "piston", "sticky_piston", "piston_head", "moving_piston", "redstone_block",
			"beacon", "sea_lantern", "barrier", "spawner", "hopper");
	private static final Set<String> REPLACEABLE = Set.of(
			"air", "cave_air", "void_air", "water", "lava", "short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "seagrass",
			"tall_seagrass", "fire", "soul_fire", "vine", "glow_lichen", "structure_void", "light", "bubble_column", "crimson_roots",
			"warped_roots", "nether_sprouts", "hanging_roots");
	private static final Set<String> BLOCK_ENTITY = Set.of(
			"chest", "trapped_chest", "ender_chest", "barrel", "hopper", "dropper", "dispenser", "furnace", "blast_furnace", "smoker",
			"spawner", "trial_spawner", "vault", "beacon", "enchanting_table", "brewing_stand", "jukebox", "lectern", "crafter",
			"beehive", "bee_nest", "daylight_detector", "comparator", "conduit", "bell", "chiseled_bookshelf", "end_gateway",
			"command_block", "chain_command_block", "repeating_command_block", "structure_block", "jigsaw", "sculk_sensor",
			"calibrated_sculk_sensor", "sculk_catalyst", "sculk_shrieker", "decorated_pot", "campfire", "soul_campfire", "creaking_heart",
			"moving_piston");
	/** Immovable in Java (obsidian family, destroy speed -1, extended pistons are handled by the piston code). Mechanic piston_push. */
	private static final Set<String> IMMOVABLE = Set.of(
			"obsidian", "crying_obsidian", "respawn_anchor", "reinforced_deepslate", "bedrock", "barrier", "command_block",
			"chain_command_block", "repeating_command_block", "structure_block", "jigsaw", "end_portal_frame", "end_portal", "end_gateway",
			"piston_head", "moving_piston", "ender_chest", "enchanting_table", "beacon", "light", "test_block", "test_instance_block");
	/** Destroyed (dropped) when pushed. Mechanic piston_push; the block list adds more. */
	private static final Set<String> DESTROY_NAMES = Set.of(
			"sugar_cane", "cactus", "kelp", "kelp_plant", "bamboo", "bamboo_sapling", "wheat", "carrots", "potatoes", "beetroots",
			"melon_stem", "pumpkin_stem", "attached_melon_stem", "attached_pumpkin_stem", "nether_wart", "sweet_berry_bush", "cocoa",
			"torch", "wall_torch", "soul_torch", "soul_wall_torch", "redstone_torch", "redstone_wall_torch", "redstone_wire", "repeater",
			"comparator", "lever", "cobweb", "flower_pot", "lantern", "soul_lantern", "campfire", "soul_campfire", "ladder", "vine",
			"short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "seagrass", "tall_seagrass", "sea_pickle", "snow", "fire",
			"soul_fire", "tripwire", "tripwire_hook", "lily_pad", "dragon_egg", "water", "lava", "bubble_column", "glow_lichen",
			"decorated_pot", "chorus_flower", "chorus_plant", "brown_mushroom", "red_mushroom", "crimson_fungus", "warped_fungus",
			"spore_blossom", "small_dripleaf", "big_dripleaf", "big_dripleaf_stem", "azalea", "flowering_azalea", "turtle_egg",
			"frogspawn", "pink_petals");

	static Basic.Props basic(String n) {
		double[] col;
		if (NO_COLLISION.contains(n) || n.endsWith("_sapling") || n.endsWith("_sign") || n.endsWith("_banner") || n.endsWith("_pressure_plate")
				|| n.endsWith("_button") || n.endsWith("_coral") || n.endsWith("_coral_fan") || n.endsWith("_wall_fan") || n.startsWith("potted_")
				|| n.endsWith("_tulip")) col = NONE;
		else if (n.equals("repeater") || n.equals("comparator")) col = new double[]{0, 2 / 16.0};
		else if (n.equals("daylight_detector")) col = new double[]{0, 6 / 16.0};
		else if (n.equals("mud") || n.equals("soul_sand")) col = new double[]{0, 14 / 16.0};
		else if (n.equals("farmland") || n.equals("dirt_path") || n.equals("honey_block")) col = new double[]{0, 15 / 16.0};
		else if (n.equals("chest") || n.equals("trapped_chest") || n.equals("ender_chest")) col = new double[]{0, 14 / 16.0};
		else if (n.endsWith("_carpet")) col = new double[]{0, 1 / 16.0};
		else if (n.endsWith("_fence") || n.endsWith("_wall") || n.endsWith("_fence_gate")) col = new double[]{0, 1.5};
		else col = BlockBehavior.FULL;

		boolean full = col == BlockBehavior.FULL;
		boolean nonFullShape = n.endsWith("_slab") || n.endsWith("_stairs") || n.endsWith("_trapdoor") || n.endsWith("_door") || n.endsWith("_pane")
				|| n.equals("iron_bars") || n.endsWith("chain") || n.equals("snow") || n.equals("scaffolding") || n.endsWith("_bed")
				|| n.endsWith("_head") || n.endsWith("_skull") || n.equals("lantern") || n.equals("soul_lantern") || n.equals("end_rod")
				|| n.equals("lightning_rod") || n.equals("cake") || n.endsWith("_candle") || n.equals("candle") || n.equals("cauldron")
				|| n.endsWith("cauldron") || n.equals("anvil") || n.endsWith("_anvil") || n.equals("brewing_stand") || n.equals("enchanting_table")
				|| n.equals("stonecutter") || n.equals("grindstone") || n.equals("bell") || n.equals("lectern") || n.equals("composter")
				|| n.equals("piston_head") || n.equals("sea_pickle") || n.equals("conduit") || n.equals("dragon_egg") || n.equals("cactus")
				|| n.equals("flower_pot") || n.equals("campfire") || n.equals("soul_campfire") || n.equals("decorated_pot") || n.equals("hopper")
				|| n.equals("pointed_dripstone") || n.equals("amethyst_cluster") || n.endsWith("_bud") || n.equals("big_dripleaf")
				|| n.equals("chorus_plant") || n.equals("chorus_flower") || n.equals("turtle_egg") || n.equals("frogspawn") || n.equals("lily_pad");
		// Java's default isRedstoneConductor is "collision shape is a full block"; some blocks opt out (glass, leaves...).
		boolean conductor = (full && !nonFullShape && !NEVER_CONDUCTOR.contains(n) && !n.endsWith("_glass") && !n.endsWith("_leaves")
				&& !n.endsWith("shulker_box")) || n.equals("mud") || n.equals("soul_sand");
		boolean sturdyTop = (full && !n.endsWith("_slab") && !n.endsWith("_trapdoor") && !n.endsWith("_door") && !n.endsWith("_pane")
				&& !n.equals("iron_bars") && !n.equals("piston_head") && !n.equals("lantern") && !n.equals("cactus") && !n.equals("hopper")
				&& !n.endsWith("chain") && !n.equals("end_rod") && !n.equals("lightning_rod") && !n.equals("bell") && !n.equals("cake")
				&& !n.equals("scaffolding") && !n.endsWith("_bed") && !n.equals("conduit") && !n.equals("dragon_egg") && !n.equals("pointed_dripstone"))
				|| n.equals("mud") || n.equals("soul_sand") || n.endsWith("_fence") || n.endsWith("_wall");
		boolean replaceable = REPLACEABLE.contains(n);
		boolean be = BLOCK_ENTITY.contains(n) || n.endsWith("shulker_box") || n.endsWith("_sign") || n.endsWith("_banner") || n.endsWith("_bed")
				|| n.endsWith("_skull") || n.endsWith("_head") && !n.equals("piston_head");
		return new Basic.Props(conductor, col, sturdyTop, replaceable, move(n, be), be);
	}

	private static BlockBehavior.PistonMove move(String n, boolean blockEntity) {
		if (IMMOVABLE.contains(n)) return BLOCK;
		String m = movable().get(n);
		if ("destroyed".equals(m)) return DESTROY;
		if ("pull_no".equals(m)) return PUSH_ONLY;
		if (DESTROY_NAMES.contains(n) || n.endsWith("_sapling") || n.endsWith("_sign") || n.endsWith("_banner") || n.endsWith("_bed")
				|| n.endsWith("_door") || n.endsWith("_carpet") || n.endsWith("_button") || n.endsWith("_pressure_plate") || n.endsWith("_head")
				&& !n.equals("piston_head") || n.endsWith("_skull") || n.endsWith("shulker_box") || n.endsWith("_coral") || n.endsWith("_coral_fan")
				|| n.endsWith("_wall_fan") || n.startsWith("potted_") || n.endsWith("_tulip") || n.endsWith("candle") || NO_COLLISION.contains(n)
				&& !n.startsWith("air") && !n.endsWith("_air") && !n.endsWith("rail") && !n.equals("moving_piston") && !n.equals("structure_void")
				&& !n.equals("end_portal") && !n.equals("end_gateway") && !n.equals("nether_portal") && !n.equals("light"))
			return DESTROY;
		if (n.endsWith("_glazed_terracotta")) return PUSH_ONLY;
		if ("no".equals(m)) return BLOCK;
		return NORMAL; // blocks with block entities are refused by Pistons.isPushable, as in Java
	}

	/** Listed piston reactions by short name (no / destroyed / pull_no). */
	private static Map<String, String> movable() {
		Map<String, String> m = movable;
		if (m != null) return m;
		HashMap<String, String> out = new HashMap<>();
		for (String l : GameData.PISTON.split("\n")) { int i = l.indexOf('='); if (i > 0) for (String s : l.substring(i + 1).trim().split(" ")) out.put(s, l.substring(0, i)); }
		movable = m = Collections.unmodifiableMap(out);
		return m;
	}

	private static final Map<String, Basic.Props> TOLD = new ConcurrentHashMap<>();
	/**
	 * What the real game says about a block these lists do not know: does it carry power, how high does its box reach (null: nothing to bump into).
	 * It then stands in the simulation as a plain block. Blocks the simulator plays itself keep their own rules.
	 */
	static void tell(String id, boolean conductor, double[] collision, boolean sturdyTop, boolean blockEntity) {
		if (Known.of(id) != Known.Kind.UNKNOWN) return;
		TOLD.put(id, new Basic.Props(conductor, collision, sturdyTop, false, blockEntity ? BLOCK : NORMAL, blockEntity)); CACHE.remove(id); version++;
	}
}
