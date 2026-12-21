package blueprint.mod.core.market;

import blueprint.mod.core.run.Meter;
import java.util.*;

/**
 * How long it takes to get things by hand. What was measured counts; the table is only for what the character never did. Trips there and back and putting things away are part of it.
 * Skills in the meter: "gather" + item (work at the place), "trip" + "gather" (there and back), "stow" (putting a load into the chests), "buy" (one purchase), "sell" (one visit to the sell screen).
 */
public final class Times {
	private static final Set<String> GATHERED = Set.of("dirt", "coarse_dirt", "grass_block", "cobblestone", "cobbled_deepslate", "stone", "deepslate", "smooth_stone", "stone_bricks", "sand", "red_sand", "sandstone", "gravel", "glass", "stick", "andesite", "diorite", "granite", "tuff");
	private static final List<String> WOODS = List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak"), ROCKS = List.of("stone", "cobblestone", "stone_brick", "cobbled_deepslate", "sandstone"),
		OF_WOOD = List.of("log", "wood", "planks", "slab", "stairs", "fence", "fence_gate", "trapdoor", "door", "button", "pressure_plate", "sign"), OF_ROCK = List.of("slab", "stairs", "wall");
	/** Rough seconds for one piece, finding it included. Only rare things are far off from the 5 seconds that count for everything else. */
	private static final Map<String, Double> ROUGH = Map.ofEntries(Map.entry("raw_iron", 8.0), Map.entry("raw_copper", 4.0), Map.entry("raw_gold", 14.0), Map.entry("coal", 3.0), Map.entry("redstone", 3.0), Map.entry("lapis_lazuli", 3.0),
		Map.entry("diamond", 60.0), Map.entry("emerald", 120.0), Map.entry("quartz", 3.0), Map.entry("netherrack", .4), Map.entry("clay_ball", .5), Map.entry("clay", 2.0), Map.entry("flint", 6.0), Map.entry("obsidian", 14.0),
		Map.entry("andesite", .7), Map.entry("diorite", .7), Map.entry("granite", .7), Map.entry("tuff", .9), Map.entry("string", 10.0), Map.entry("slime_ball", 20.0), Map.entry("gunpowder", 20.0), Map.entry("wheat", 2.0), Map.entry("sugar_cane", 1.5), Map.entry("bone", 10.0),
		Map.entry("stone", .6 + 10), Map.entry("deepslate", .9 + 10), Map.entry("smooth_stone", .6 + 20), Map.entry("stone_bricks", .6 + 10.1), Map.entry("glass", .7 + 10), Map.entry("sandstone", 2.9));
	/** One set in the crafting grid; one piece in one furnace. */
	public static final double CRAFT = .4, SMELT = 10;

	private final Meter meter;
	private double trip, stow;
	private int load = 27 * 64;
	private final Map<String, Meter.Stat> stats;
	/** Seconds for one piece, kept, for a plan asks for the same things thousands of times. */
	private final Map<String, Double> per = new HashMap<>();
	/** meter may be null: then only the table counts. What is measured later is seen by the next Times. */
	public Times(Meter meter) { this.meter = meter; stats = meter == null ? Map.of() : meter.all(); }
	/** Counts the way as well: trip is the time there and back, stow the time to put one load away, load how many pieces fit into the bag. The times are for as long as nothing was measured. */
	public Times withTrips(double trip, double stow, int load) {
		this.trip = meter == null ? trip : meter.seconds("trip", "gather", 1, trip);
		this.stow = meter == null ? stow : meter.seconds("stow", "", 1, stow);
		this.load = Math.max(64, load);
		return this;
	}
	static String bare(String id) { return id.startsWith("minecraft:") ? id.substring(10) : id; }

	/**
	 * Things the character gets by itself with plain tools, or makes from those: dirt, rock, sand, wood and what is cut from them.
	 * By whole name, so that redstone, glowstone, lodestone or a grindstone never count as stone.
	 */
	public static boolean gathered(String id) {
		String n = bare(id);
		if (GATHERED.contains(n)) return true;
		for (String w : WOODS) if (n.startsWith(w + "_") && OF_WOOD.contains(n.substring(w.length() + 1))) return true;
		for (String r : ROCKS) if (n.startsWith(r + "_") && OF_ROCK.contains(n.substring(r.length() + 1))) return true;
		return false;
	}
	/** Also what can be made from nothing but such things: a chest, a furnace, a ladder. By the recipes, not by the name. */
	public static boolean gathered(String id, Making making) { return gathered(id, making, new HashSet<>()); }
	private static boolean gathered(String id, Making making, Set<String> path) {
		if (gathered(id)) return true;
		if (path.size() >= 6 || !path.add(id)) return false;
		try {
			for (Making.Way w : making.ways(id)) {
				boolean all = !w.in().isEmpty();
				for (String in : w.in().keySet()) all = all && gathered(in, making, path);
				if (all) return true;
			}
			return false;
		} finally { path.remove(id); }
	}

	/** Rough seconds for one, from the table. */
	public static double rough(String id) {
		String n = bare(id);
		Double t = ROUGH.get(n);
		if (t != null) return t;
		if (gathered(id)) {
			if (n.contains("dirt") || n.equals("grass_block")) return .8;
			if (n.endsWith("_log") || n.endsWith("_wood")) return 2;
			if (n.contains("planks") || n.equals("stick")) return .5;
			for (String w : WOODS) if (n.startsWith(w + "_")) return n.endsWith("_slab") ? .4 : n.endsWith("_button") ? .6 : 1;
			if (n.contains("sand")) return n.startsWith("sandstone_") ? 3 : .7;
			if (n.equals("gravel")) return .7;
			if (n.startsWith("cobble")) return .7;
			return n.startsWith("stone_") ? 10.7 : .7;
		}
		return 5;
	}
	/** Something is known about how long it takes: it is in the table or was measured. For the rest nobody can say whether it can be had at all. */
	public boolean known(String id) { return gathered(id) || ROUGH.containsKey(bare(id)) || measured(id); }
	/** The character really got this by itself before, more than once, and it mostly worked. */
	public boolean measured(String id) {
		Meter.Stat s = stats.get("gather|" + id);
		return s != null && s.runs >= 2 && s.perPiece > 0 && s.worked >= .5;
	}
	/** The work alone, without the way. */
	public double work(String id, int n) {
		return n * per.computeIfAbsent(id, k -> {
			// the average over all kinds of things says nothing about this one: only its own measurement counts
			Meter.Stat s = stats.get("gather|" + k);
			return s == null || s.perPiece <= 0 ? rough(k) : meter.seconds("gather", k, 1, rough(k));
		});
	}
	/** Going there, coming back and putting it away, as often as the bag gets full. */
	public double ways(int n) { return n <= 0 ? 0 : (trip + stow) * ((n + load - 1) / load); }
	public double gather(String id, int n) { return n <= 0 ? 0 : work(id, n) + ways(n); }
	/** One purchase of this many lots, with putting it away. */
	public double buy(int lots) { double t = meter == null ? 0 : meter.seconds("buy", "", 1, 6); return lots <= 0 ? 0 : t * lots + stow; }
	/** Pickaxe work in getting one of these: how many blocks of rock are broken for it. */
	public static double rock(String id) {
		String n = bare(id);
		return switch (n) {
			case "cobblestone", "cobbled_deepslate", "stone", "deepslate", "smooth_stone", "stone_bricks", "sandstone", "andesite", "diorite", "granite", "tuff", "netherrack" -> 1;
			case "raw_iron", "raw_gold", "raw_copper", "coal", "lapis_lazuli", "quartz", "redstone" -> 6; // the ore and the way to it
			case "diamond", "emerald" -> 60;
			default -> !gathered(id) || WOODS.stream().anyMatch(w -> n.startsWith(w + "_")) ? 0 : n.endsWith("_slab") ? .5 : n.endsWith("_stairs") ? 1.5 : n.endsWith("_wall") ? 1 : 0;
		};
	}
}
