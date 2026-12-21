package blueprint.mod.core.machine.sim;


import java.util.Set;

/**
 * Block facts the mob code needs and the core simulator does not keep: light emission and opacity (mechanic
 * {@code light}), which blocks mobs may spawn on (mechanic {@code mob_spawning}), Java's "solid render" (full opaque
 * cube), signal sources, rails, burning/dangerous blocks, friction and fall-damage multipliers. Collision itself comes
 * from {@link BlockBehavior#collisionY}, so it matches item and falling-block collision.
 */
public final class MobBlocks {
	private MobBlocks() {}

	static String n(BlockState s) { return s.shortName(); }
	static boolean bool(BlockState s, String k) { return "true".equals(s.get(k)); }
	static int num(BlockState s, String k, int def) {
		String v = s.get(k);
		if (v == null) return def;
		try { return Integer.parseInt(v); } catch (NumberFormatException e) { return def; }
	}

	// ------------------------------------------------------------------------------------------------ light

	/** Light emitted (0-15), Java values (mechanic light; knowledge for most). */
	public static int emission(BlockState s) {
		String n = n(s);
		switch (n) {
			case "torch": case "wall_torch": case "end_rod": return 14;
			case "soul_torch": case "soul_wall_torch": case "soul_lantern": case "crying_obsidian": case "soul_fire": return 10;
			case "glowstone": case "sea_lantern": case "lantern": case "jack_o_lantern": case "shroomlight": case "beacon": case "conduit":
			case "ochre_froglight": case "verdant_froglight": case "pearlescent_froglight": case "lava": case "fire": case "end_portal":
			case "end_gateway": case "lava_cauldron":
				return 15;
			case "redstone_lamp": return bool(s, "lit") ? 15 : 0;
			case "campfire": return bool(s, "lit") ? 15 : 0;
			case "soul_campfire": return bool(s, "lit") ? 10 : 0;
			case "redstone_torch": case "redstone_wall_torch": return "false".equals(s.get("lit")) ? 0 : 7;
			case "redstone_ore": case "deepslate_redstone_ore": return bool(s, "lit") ? 9 : 0;
			case "furnace": case "smoker": case "blast_furnace": return bool(s, "lit") ? 13 : 0;
			case "magma_block": return 3;
			case "nether_portal": return 11;
			case "glow_lichen": return 7;
			case "ender_chest": return 7;
			case "amethyst_cluster": return 5;
			case "large_amethyst_bud": return 4;
			case "medium_amethyst_bud": return 2;
			case "small_amethyst_bud": case "brewing_stand": case "dragon_egg": case "brown_mushroom": case "sculk_sensor":
			case "calibrated_sculk_sensor": case "end_portal_frame":
				return 1;
			case "respawn_anchor": { int c = num(s, "charges", 0); return c == 0 ? 0 : 3 + 4 * (c - 1); }
			case "light": return num(s, "level", 15);
			case "sea_pickle": return bool(s, "waterlogged") ? 3 + 3 * num(s, "pickles", 1) : 0;
			case "cave_vines": case "cave_vines_plant": return bool(s, "berries") ? 14 : 0;
			case "copper_bulb": case "exposed_copper_bulb": case "weathered_copper_bulb": case "oxidized_copper_bulb":
			case "waxed_copper_bulb": case "waxed_exposed_copper_bulb": case "waxed_weathered_copper_bulb": case "waxed_oxidized_copper_bulb":
				return bool(s, "lit") ? (n.contains("oxidized") ? 4 : n.contains("weathered") ? 8 : n.contains("exposed") ? 12 : 15) : 0;
			default:
				if (n.endsWith("candle")) return bool(s, "lit") ? 3 * num(s, "candles", 1) : 0;
				return 0;
		}
	}

	private static final Set<String> FILTER_ONE = Set.of("water", "lava", "ice", "frosted_ice", "cobweb", "slime_block", "honey_block",
			"beacon", "bubble_column", "kelp", "kelp_plant", "seagrass", "tall_seagrass", "spawner");

	/** Java's getLightBlock: 15 for full opaque cubes, 1 for filtering blocks (water, leaves, ice...), else 0. */
	public static int opacity(TickWorld w, BlockState s) {
		if (s.isAir()) return 0;
		String n = n(s);
		if (FILTER_ONE.contains(n) || n.endsWith("_leaves") || n.endsWith("shulker_box") || bool(s, "waterlogged")) return 1;
		if (n.equals("tinted_glass")) return 15;
		return solidRender(w, s) ? 15 : 0;
	}

	/**
	 * Whether light may cross the face between this cell and the one above (up=true) or below (up=false).
	 * Single slabs and stairs cover one horizontal face (Java's useShapeForLightOcclusion), daylight detectors and
	 * farmland etc. are ignored.
	 */
	public static boolean passesVertically(BlockState s, boolean up) {
		String n = n(s);
		if (n.endsWith("_slab")) {
			String t = s.get("type");
			if ("double".equals(t)) return false;
			return "top".equals(t) ? !up : up;
		}
		if (n.endsWith("_stairs")) return "top".equals(s.get("half")) ? !up : up;
		return true;
	}

	// ------------------------------------------------------------------------------------------------ shapes

	private static boolean transparentFull(String n) {
		return n.equals("glass") || n.endsWith("_glass") || n.endsWith("_leaves") || n.equals("ice") || n.equals("frosted_ice")
				|| n.equals("slime_block") || n.equals("honey_block") || n.equals("barrier") || n.equals("spawner") || n.equals("beacon")
				|| n.endsWith("_pane") || n.equals("iron_bars") || n.equals("hopper") || n.endsWith("chain") || n.endsWith("shulker_box")
				|| n.equals("cobweb") || n.equals("scaffolding") || n.equals("conduit") || n.equals("lightning_rod") || n.equals("end_rod")
				|| n.equals("bell") || n.equals("lantern") || n.equals("soul_lantern") || n.equals("cactus") || n.equals("piston_head")
				|| n.equals("moving_piston") || n.equals("mangrove_roots") || n.equals("vault") || n.equals("trial_spawner")
				|| n.equals("powder_snow") || n.endsWith("_bed") || n.endsWith("_door") || n.endsWith("_trapdoor") || n.endsWith("_slab")
				|| n.endsWith("_stairs") || n.endsWith("_wall") || n.endsWith("_fence") || n.endsWith("_fence_gate") || n.endsWith("_carpet")
				|| n.equals("snow") || n.equals("dragon_egg") || n.equals("pointed_dripstone") || n.equals("big_dripleaf");
	}

	/** Java's isSolidRender: a full, opaque cube (stone, bricks, dirt...); not glass, leaves, slabs, hoppers, spawners... */
	public static boolean solidRender(TickWorld w, BlockState s) {
		if (s.isAir() || s.isFluid()) return false;
		String n = n(s);
		if (n.endsWith("_slab")) return "double".equals(s.get("type"));
		if (transparentFull(n)) return false;
		return fullCollision(w, s);
	}

	/** Collision box is the whole cell (Java isCollisionShapeFullBlock). */
	public static boolean fullCollision(TickWorld w, BlockState s) {
		if (s.isAir()) return false;
		String n = n(s);
		if (n.endsWith("_pane") || n.equals("iron_bars") || n.endsWith("chain") || n.equals("hopper") || n.endsWith("_bed")
				|| n.endsWith("_trapdoor") || n.endsWith("_door") || n.equals("cactus") || n.equals("conduit") || n.equals("lantern")
				|| n.equals("soul_lantern") || n.equals("bell") || n.equals("end_rod") || n.equals("lightning_rod") || n.equals("scaffolding")
				|| n.equals("dragon_egg") || n.equals("pointed_dripstone") || n.equals("piston_head")) return false;
		double[] c = w.behavior(s).collisionY(s);
		return c != null && c[0] <= 0 && c[1] == 1.0;
	}

	/** Collision extent {minY,maxY} of the cell, or null. */
	public static double[] collision(TickWorld w, BlockState s) { return s.isAir() ? null : w.behavior(s).collisionY(s); }

	/** Java's isFaceSturdy(UP) as far as mob spawning needs it. */
	public static boolean sturdyTop(TickWorld w, BlockState s) {
		String n = n(s);
		if (n.endsWith("_trapdoor")) return "top".equals(s.get("half")) && !bool(s, "open");
		if (n.endsWith("_stairs")) return "top".equals(s.get("half"));
		if (n.endsWith("_slab")) return !"bottom".equals(s.get("type")) && s.get("type") != null;
		if (n.equals("snow")) return num(s, "layers", 1) == 8;
		if (n.equals("hopper") || n.endsWith("_bed") || n.equals("chest") || n.equals("trapped_chest") || n.equals("ender_chest")
				|| n.endsWith("_carpet") || n.equals("cactus") || n.endsWith("_pane") || n.equals("iron_bars") || n.endsWith("_fence_gate")
				|| n.equals("scaffolding") || n.endsWith("_door")) return false;
		return w.behavior(s).sturdyTop(s);
	}

	/**
	 * Java's BlockState.isValidSpawn for the block a mob would stand on (Block.Properties.isValidSpawn): default is a
	 * sturdy top face with light emission below 14; glass, leaves (ocelot/parrot only), ice (polar bear only), barrier,
	 * bedrock never; magma only for fire-immune mobs.
	 */
	public static boolean validSpawnOn(TickWorld w, BlockState s, MobType type) {
		if (s.isAir() || s.isFluid()) return false;
		String n = n(s);
		if (n.equals("glass") || n.endsWith("_glass") || n.equals("tinted_glass") || n.equals("barrier") || n.equals("bedrock")
				|| n.equals("light") || n.equals("spawner")) return false;
		if (n.endsWith("_leaves")) return type.id.equals("ocelot") || type.id.equals("parrot");
		if (n.equals("ice") || n.equals("frosted_ice")) return type.id.equals("polar_bear");
		if (n.equals("magma_block")) return type.fireImmune;
		if (n.equals("piston") || n.equals("sticky_piston") || n.equals("observer")) return false;
		if (!sturdyTop(w, s)) return false;
		return emission(s) < 14;
	}

	/** Java's isSignalSource (blocks a mob may not spawn inside). */
	public static boolean signalSource(BlockState s) {
		String n = n(s);
		return n.equals("redstone_wire") || n.equals("redstone_torch") || n.equals("redstone_wall_torch") || n.equals("lever")
				|| n.endsWith("_button") || n.endsWith("_pressure_plate") || n.equals("repeater") || n.equals("comparator")
				|| n.equals("observer") || n.equals("redstone_block") || n.equals("daylight_detector") || n.equals("tripwire_hook")
				|| n.equals("trapped_chest") || n.equals("target") || n.equals("lectern") || n.equals("sculk_sensor")
				|| n.equals("calibrated_sculk_sensor") || n.equals("detector_rail") || n.equals("lightning_rod");
	}

	public static boolean rail(BlockState s) { return n(s).endsWith("rail"); }

	/** NodeEvaluator.isBurningBlock: fire, lava, magma, lit campfires. */
	public static boolean burning(BlockState s) {
		String n = n(s);
		return n.equals("fire") || n.equals("soul_fire") || n.equals("lava") || n.equals("magma_block") || n.equals("lava_cauldron")
				|| ((n.equals("campfire") || n.equals("soul_campfire")) && bool(s, "lit"));
	}

	/** EntityType.isBlockDangerous. */
	public static boolean dangerous(BlockState s, MobType type) {
		String n = n(s);
		if (!type.fireImmune && burning(s)) return true;
		if (n.equals("wither_rose") && !type.id.equals("wither") && !type.id.equals("wither_skeleton")) return true;
		if (n.equals("sweet_berry_bush") || n.equals("cactus")) return !type.id.equals("fox") && !type.id.equals("bee");
		return n.equals("powder_snow") && !type.id.equals("stray") && !type.id.equals("polar_bear") && !type.id.equals("snow_golem");
	}

	/** NaturalSpawner.isValidEmptySpawnBlock. */
	public static boolean validEmpty(TickWorld w, BlockState s, MobType type) {
		if (fullCollision(w, s) || signalSource(s) || rail(s) || dangerous(s, type)) return false;
		return FluidState.of(s).isEmpty();
	}

	/** Block friction for movement (ice 0.98, packed ice 0.98, blue ice 0.989, slime 0.8, else 0.6). */
	public static float friction(BlockState s) {
		switch (n(s)) {
			case "ice": case "packed_ice": case "frosted_ice": return 0.98f;
			case "blue_ice": return 0.989f;
			case "slime_block": return 0.8f;
			default: return 0.6f;
		}
	}

	/** Speed factor of the block under (soul sand, honey 0.4; soul speed ignored). */
	public static float speedFactor(BlockState s) {
		String n = n(s);
		return n.equals("soul_sand") || n.equals("honey_block") ? 0.4f : 1f;
	}

	/** Block.fallOn damage multiplier (hay 0.2, honey 0.2, beds 0.5, slime 0 when not sneaking, powder snow 0). */
	public static float fallMultiplier(BlockState s) {
		String n = n(s);
		if (n.equals("hay_block") || n.equals("honey_block")) return 0.2f;
		if (n.endsWith("_bed")) return 0.5f;
		if (n.equals("slime_block") || n.equals("powder_snow") || n.equals("scaffolding")) return 0f;
		return 1f;
	}

	/** Blocks that cancel fall distance when an entity is inside them (cobweb, ladders, vines, scaffolding, berries, powder snow). */
	public static boolean resetsFall(BlockState s) {
		String n = n(s);
		return n.equals("cobweb") || n.equals("ladder") || n.equals("vine") || n.equals("scaffolding") || n.equals("sweet_berry_bush")
				|| n.equals("powder_snow") || n.equals("twisting_vines") || n.equals("twisting_vines_plant") || n.equals("weeping_vines")
				|| n.equals("weeping_vines_plant") || n.equals("cave_vines") || n.equals("cave_vines_plant") || n.equals("bubble_column");
	}

	public static boolean isWaterAt(TickWorld w, Pos p) { return w.fluidState(p).isWater(); }
}
