package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/** Small sure answers about one block: what a composter, a crop, a furnace, a crafter or a dispenser will do. Items by their plain names. */
public final class Forecasts {
	private Forecasts() {}
	public record Output(String kind, int ticks, String result, int count) {}

	// ---- composter, bone meal ----
	public static double compostable(String item) { return Composter.chance(item); }
	/** Chance that a composter at this level is full (7) after n items. The first layer always succeeds. */
	public static double compost(int level, int n, double chance) {
		double[] prob = new double[8]; prob[Math.clamp(level, 0, 7)] = 1;
		for (int i = 0; i < Math.min(n, 4096); i++) for (int k = 6; k >= 0; k--) { double moved = prob[k] * (k == 0 && chance > 0 ? 1 : Math.clamp(chance, 0, 1)); prob[k] -= moved; prob[k + 1] += moved; }
		return prob[7];
	}
	/** How far one bone meal takes a crop: chances of 0, 1, 2... steps; null for a plant that bone meal does not age step by step. */
	static double[] steps(String crop) {
		return switch (crop) {
			case "wheat", "carrots", "potatoes", "melon_stem", "pumpkin_stem" -> new double[]{0, 0, .25, .25, .25, .25};
			case "beetroots" -> new double[]{.25, .75}; // the draw of 2 to 5 divided by three
			case "torchflower_crop", "pitcher_crop", "sweet_berry_bush", "cocoa" -> new double[]{0, 1};
			default -> null;
		};
	}
	public static int oldest(String crop) { return switch (crop) { case "wheat", "carrots", "potatoes", "melon_stem", "pumpkin_stem" -> 7; case "beetroots", "sweet_berry_bush" -> 3; case "torchflower_crop", "cocoa" -> 2; case "pitcher_crop" -> 4; default -> 0; }; }
	/** Chance that the crop is ripe after so many bone meals; -1 when bone meal does nothing step by step here. */
	public static double ripe(String crop, int age, int uses) { double[] by = steps(crop); return by == null ? -1 : ripe(age, oldest(crop), uses, by); }
	public static double ripe(int age, int max, int uses, double[] by) {
		double[] prob = new double[max + 1]; prob[Math.clamp(age, 0, max)] = 1;
		for (int n = 0; n < Math.min(uses, 64 * 9); n++) for (int i = max - 1; i >= 0; i--) { double p = prob[i]; prob[i] = 0; for (int k = 0; k < by.length; k++) prob[Math.min(max, i + k)] += p * by[k]; }
		return prob[max];
	}

	// ---- furnace ----
	/**
	 * type: furnace, smoker or blast_furnace. burning: ticks the present fire still lasts, progress: ticks this piece has cooked; both 0 when they cannot be seen, then the answer is for fresh fuel.
	 * result count 0 with a name: it could be made, but nothing comes now (no fuel, no room). The burning times are the ones up to 26.2. 26.3 moved them into item data; that they stayed the same is not checked.
	 */
	public static Output furnace(String type, String input, int inputs, String fuel, int fuels, int burning, int progress, String result, int results) {
		MachineRecipes.Output o = MachineRecipes.get().cook(type.equals("smoker") ? "smoking" : type.equals("blast_furnace") ? "blasting" : "smelting", input);
		if (o == null) return new Output(type, 0, input.isEmpty() ? "nothing to smelt" : "unknown", 0);
		String name = plain(o.id()); if (results > 0 && !plain(result).equals(name)) return new Output(type, 0, "output blocked by " + plain(result), 0);
		int each = type.equals("furnace") ? 200 : 100, per = Fuel.burnTicks(fuel) / (type.equals("furnace") ? 1 : 2), room = (SimContainer.maxStack(o.id()) - results) / o.count(); long heat = burning + (long) per * (plain(fuel).equals("lava_bucket") ? Math.min(1, fuels) : fuels);
		int n = (int) Math.max(0, Math.min(Math.min(room, inputs), (heat + progress) / each)); return new Output(type, Math.max(0, n * each - progress), name, n * o.count());
	}

	// ---- crafter ----
	/** grid: nine plain names, "" for an empty slot; planks and other groups may be mixed where the recipe takes any of them. */
	public static Output crafter(List<String> grid) {
		if (grid.size() != 9) throw new IllegalArgumentException("3x3 grid required");
		String[] g = new String[9]; for (int i = 0; i < 9; i++) g[i] = grid.get(i).isEmpty() ? null : grid.get(i);
		MachineRecipes.Found f = MachineRecipes.get().find(g); return f.recipe() == null ? new Output("crafter", 4, "unknown", 0) : new Output("crafter", 4, plain(f.recipe().out()), f.recipe().count());
	}
	/** Why a grid makes nothing that is known, or "". */
	public static String crafterSays(List<String> grid) { String[] g = new String[9]; for (int i = 0; i < 9; i++) g[i] = grid.get(i).isEmpty() ? null : grid.get(i); var f = MachineRecipes.get().find(g); return f.recipe() == null ? f.why() : f.shape() ? "" : "if the items lie as the recipe wants them"; }

	// ---- dispenser ----
	/** What is in front of the dispenser. block: its state as text. fluid: "water", "lava" or "", source: a whole block of it. room: it can be replaced. below: the state under it. living: mobs of these kinds stand in it. */
	public record Front(BlockState block, String fluid, boolean source, boolean room, BlockState below, Set<String> living) {}
	/** 4 ticks after power arrives, once for every time it does; the power may also reach only the block above it. count 0: nothing happens and the item stays. */
	public static Output dispenser(String item, Front f) {
		String b = f.block.shortName(); boolean air = f.block.isAir(), dry = f.fluid.isEmpty(), hive = (b.equals("beehive") || b.equals("bee_nest")) && "5".equals(f.block.get("honey_level")); String n = plain(item);
		boolean soaks = "false".equals(f.block.get("waterlogged")), soaked = "true".equals(f.block.get("waterlogged"));
		if (n.equals("tnt")) return done("primed TNT (80 tick fuse)");
		if (n.equals("water_bucket") || n.equals("lava_bucket") || n.equals("powder_snow_bucket")) { String w = n.substring(0, n.length() - 7); boolean ok = n.equals("powder_snow_bucket") ? air : f.room || n.equals("water_bucket") && soaks; return ok ? done(soaks && n.equals("water_bucket") ? "water into the " + b.replace('_', ' ') : w) : done("eject " + n.replace('_', ' ')); } // with no room the full bucket is thrown out
		if (n.equals("bucket")) return done(f.source && (b.equals("water") || b.equals("lava")) ? "collect " + b : soaked ? "collect water" : b.equals("powder_snow") ? "collect powder snow" : "eject bucket");
		if (n.equals("glass_bottle")) return done(hive ? "honey bottle" : f.fluid.equals("water") ? "water bottle" : "eject glass bottle");
		if (n.equals("bone_meal")) return fertile(f) ? done("fertilize " + b.replace('_', ' ')) : no("nothing to fertilize");
		if (n.equals("shears")) return hive ? new Output("dispenser", 4, "honeycomb", 3) : f.living.stream().anyMatch(Set.of("sheep", "mooshroom", "snow_golem", "bogged")::contains) ? done("shear it") : no("nothing to shear");
		if (n.equals("brush")) return f.living.contains("armadillo") ? done("armadillo_scute") : no("nothing to brush");
		if (n.equals("flint_and_steel")) return b.equals("tnt") ? done("light the TNT") : (b.endsWith("campfire") || b.endsWith("candle")) && "false".equals(f.block.get("lit")) && !soaked ? done("light the " + b.replace('_', ' ')) : air && !f.below.isAir() ? done("fire") : no("nothing to light");
		if (n.equals("honeycomb")) return b.contains("copper") && !b.startsWith("waxed_") ? done("wax the " + b.replace('_', ' ')) : done("eject honeycomb");
		if (n.endsWith("shulker_box")) return f.room ? done("place " + n.replace('_', ' ')) : no("no room for the box");
		if (n.equals("carved_pumpkin") || n.endsWith("_skull")) return air ? done("place or wear " + n.replace('_', ' ')) : f.living.isEmpty() ? no("no room") : done("wear " + n.replace('_', ' '));
		if (n.endsWith("minecart")) return b.endsWith("rail") || air && f.below.shortName().endsWith("rail") ? done("put the cart on the rail") : done("eject " + n.replace('_', ' '));
		if (n.endsWith("_boat") || n.endsWith("_raft")) return f.fluid.equals("water") || air && f.below.isWater() ? done("launch the boat") : done("eject " + n.replace('_', ' '));
		if (n.endsWith("_spawn_egg")) return done("spawn " + n.substring(0, n.length() - 10).replace('_', ' ')); if (n.endsWith("glowstone") && b.equals("respawn_anchor")) return "4".equals(f.block.get("charges")) ? no("the anchor is full") : done("charge the anchor");
		if (Set.of("arrow", "tipped_arrow", "spectral_arrow", "snowball", "egg", "blue_egg", "brown_egg", "fire_charge", "wind_charge", "experience_bottle", "splash_potion", "lingering_potion", "firework_rocket").contains(n)) return done("launch " + n);
		if (n.equals("potion")) return Set.of("dirt", "coarse_dirt", "rooted_dirt").contains(b) ? done("mud, if it is water") : done("eject potion");
		if (n.endsWith("_helmet") || n.endsWith("_chestplate") || n.endsWith("_leggings") || n.endsWith("_boots") || n.equals("elytra") || n.equals("shield") || n.endsWith("_harness") || n.endsWith("_horse_armor") || n.equals("wolf_armor") || n.equals("saddle")) return f.living.isEmpty() ? done("eject " + n.replace('_', ' ')) : done("put it on whoever stands there and can wear it");
		if (n.isEmpty()) return no("empty"); return done("eject " + n.replace('_', ' '));
	}
	private static Output done(String what) { return new Output("dispenser", 4, what, 1); }
	private static Output no(String why) { return new Output("dispenser", 4, why, 0); }
	/** Would bone meal be used on it (BonemealableBlock.isValidBonemealTarget, as far as one block and the one above it tell)? */
	static boolean fertile(Front f) {
		String n = f.block.shortName(), a = f.block.get("age"); int age = a == null ? 0 : Integer.parseInt(a);
		if (steps(n) != null) return age < oldest(n);
		if (n.equals("water")) return f.source;
		return n.endsWith("_sapling") || Set.of("grass_block", "moss_block", "pale_moss_block", "crimson_nylium", "warped_nylium", "netherrack", "kelp", "kelp_plant", "bamboo", "bamboo_sapling", "short_grass", "fern", "seagrass", "azalea", "flowering_azalea", "mangrove_propagule", "crimson_fungus", "warped_fungus", "brown_mushroom", "red_mushroom", "rose_bush", "peony", "lilac", "sunflower", "glow_lichen", "cave_vines", "cave_vines_plant", "weeping_vines", "twisting_vines", "weeping_vines_plant", "twisting_vines_plant", "big_dripleaf", "big_dripleaf_stem", "small_dripleaf", "sea_pickle", "pink_petals", "wildflowers", "rooted_dirt", "mangrove_leaves", "bush", "firefly_bush", "short_dry_grass", "pale_moss_carpet", "pale_hanging_moss").contains(n);
	}

	// ---- carts ----
	/** speed: blocks a tick at the end. path: the rails it touched, in order. detectors: how many detector rails it switched on. end: horizon, stopped, off rail, unloaded. */
	public record Ride(List<Pos> path, int ticks, double speed, int detectors, String end) {}
	/**
	 * Lets an empty cart run over a copy of the track with the game's default cart rules. The "Minecart Improvements" experiment (and its speed rule) plays differently, and a client
	 * cannot see whether a server has it on, so the answer holds for worlds without it. The states of the rails stay as they are now, except the detector rails it runs over.
	 */
	public static Ride ride(Grid g, Pos start, Dir travel, double speed, int horizon) {
		if (g.unseen.contains(start)) return new Ride(List.of(), 0, 0, 0, "unloaded"); if (!Rails.isRail(g.at(start))) return new Ride(List.of(), 0, 0, 0, "off rail");
		TickWorld w = TickWorld.of(g.cells, 1); w.setRandomTickSpeed(0); Minecart c = CartModule.spawn(w, "minecart", start.x() + .5, start.y() + .0625, start.z() + .5); c.vx = travel.dx * Math.clamp(speed, 0, .4); c.vz = travel.dz * Math.clamp(speed, 0, .4);
		List<Pos> path = new ArrayList<>(List.of(start)); Set<Pos> on = new HashSet<>(); String end = "horizon"; int t = 0; if (g.at(start).shortName().equals("detector_rail")) on.add(start);
		while (t < horizon && path.size() < 128) {
			w.step(1); t++; Pos p = c.blockPos(); if (!Rails.isRail(w.get(p)) && Rails.isRail(w.get(p.down()))) p = p.down();
			if (g.unseen.contains(p)) { end = "unloaded"; break; } if (!Rails.isRail(w.get(p))) { end = "off rail"; break; }
			if (!p.equals(path.getLast())) { path.add(p); if (w.get(p).shortName().equals("detector_rail")) on.add(p); }
			if (c.horizontalSpeed() < .005) { end = "stopped"; break; }
		}
		return new Ride(List.copyOf(path), t, Math.min(c.horizontalSpeed(), c.maxSpeed()), on.size(), end);
	}
	static String plain(String id) { return id == null ? "" : id.startsWith("minecraft:") ? id.substring(10) : id; }
}
