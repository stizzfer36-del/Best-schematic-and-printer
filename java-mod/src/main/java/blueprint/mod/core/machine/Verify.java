package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/** Does a finished machine move as it should: what each part was expected to do in a stretch of time against what was seen. */
public final class Verify {
	private Verify() {}
	/** expected: how often it should have switched on in the time watched. */
	public record Odd(Pos at, String block, double expected, int seen, String says) {}
	/** ok: null when it cannot be told. checked: parts with an answer. */
	public record Result(Boolean ok, int checked, int right, List<Odd> odd, String says) {}

	/**
	 * expected: moves of each part in a simulated run of simTicks. seen: the same parts watched for real over seenTicks. A part is only called wrong when chance does
	 * not explain it: farms move at random, so a part expected 5 times may well be seen 3 times, but not never.
	 */
	public static Result compare(Grid g, Map<Pos, Integer> expected, long simTicks, Map<Pos, Integer> seen, long seenTicks) {
		if (simTicks <= 0 || seenTicks <= 0) return new Result(null, 0, 0, List.of(), "nothing was watched");
		int checked = 0, right = 0, moved = 0, compared = 0; List<Odd> odd = new ArrayList<>(), restless = new ArrayList<>(); double share = seenTicks / (double) (seenTicks + simTicks);
		for (var e : expected.entrySet()) if (seen.containsKey(e.getKey()) && e.getValue() > 0) compared++;
		for (var e : expected.entrySet()) {
			Integer s = seen.get(e.getKey()); if (s == null) continue;
			double x = e.getValue() * (double) seenTicks / simTicks; String n = g.at(e.getKey()).shortName();
			if (x < 4 && s == 0) continue; // too rare to miss it
			checked++;
			boolean few = s < x / 4 && chance(e.getValue() + s, share, s) * compared < .01; // with hundreds of parts some are quiet by chance alone
			if (few) odd.add(new Odd(e.getKey(), n, x, s, s == 0 ? "never moved, about " + Math.round(x) + " times expected" : "moved " + s + " times, about " + Math.round(x) + " expected"));
			else if (x < .5 && s > 20 && s > 20 * x) restless.add(new Odd(e.getKey(), n, x, s, "keeps moving (" + s + " times) where it should rest"));
			else { right++; if (x >= 4) moved++; }
		}
		if (checked == 0) return new Result(null, 0, 0, List.of(), "no part was expected to move in the time watched");
		// Parts that move although the simulator leaves them at rest: a fault only when it clearly plays the rest of the machine; else it does not know what drives them.
		if (moved >= 2 * restless.size()) odd.addAll(restless);
		else if (odd.isEmpty()) return new Result(null, checked, right, List.copyOf(restless), restless.size() + " parts move that rest in the simulator, first " + name(restless.getFirst().block) + " at " + Grid.say(restless.getFirst().at) + "; what drives them is not known");
		odd.sort(Comparator.comparingDouble((Odd o) -> -Math.abs(o.expected - o.seen)));
		return new Result(odd.isEmpty(), checked, right, List.copyOf(odd), odd.isEmpty() ? "all " + checked + " parts that should have moved did" : odd.size() + " of " + checked + " parts do not move as expected, first " + name(odd.getFirst().block) + " at " + Grid.say(odd.getFirst().at) + ": " + odd.getFirst().says);
	}
	/** What else than the machine itself decides when it moves, or "": then a difference from the simulated run is no proof of a fault. mobs: how many came by themselves in that run. */
	public static String outside(Grid g, int mobs) {
		if (mobs > 0) return "mobs set it off, and whether they come depends on what is round it";
		if (!Yield.perHour(g).isEmpty()) return "plants set it off, and they grow by chance";
		for (BlockState s : g.cells.values()) switch (s.shortName()) { case "daylight_detector" -> { return "it goes by the light of the day"; } case "sculk_sensor", "calibrated_sculk_sensor" -> { return "it goes by sounds"; } default -> { } }
		return "";
	}
	/** Chance that at most k of n moves fall into the share p of the time, when both stretches are alike. */
	static double chance(int n, double p, int k) {
		double term = n * Math.log1p(-p), all = 0;
		for (int i = 0; i <= k; i++) { all += Math.exp(term); term += Math.log((n - i) / (i + 1.0)) + Math.log(p) - Math.log1p(-p); }
		return Math.min(1, all);
	}

	/** Different block or state of a working part between the design and the world, leaving out what changes by itself while it runs. */
	public static List<String> differs(Grid design, Grid now) {
		List<String> r = new ArrayList<>(); boolean pushes = !design.all(s -> s.shortName().equals("piston") || s.shortName().equals("sticky_piston")).isEmpty();
		for (Pos p : design.all(s -> true)) {
			BlockState a = design.at(p), b = now.at(p); if (now.unseen.contains(p)) continue;
			if (!a.name().equals(b.name())) { if (!moves(design, p, a, b) && !aged(a).equals(aged(b)) && !(pushes && b.isAir() && pushed(design, now, p, a))) r.add(name(a.shortName()) + " at " + Grid.say(p) + " is " + (b.isAir() ? "missing" : name(b.shortName()))); continue; }
			for (var e : a.props().entrySet()) if (SET.contains(e.getKey()) && !e.getValue().equals(b.get(e.getKey())) && b.get(e.getKey()) != null) { r.add(name(a.shortName()) + " at " + Grid.say(p) + " has " + e.getKey() + " " + b.get(e.getKey()) + ", not " + e.getValue()); break; }
		}
		return r;
	}
	/** Copper goes green and coral dies by itself. */
	private static String aged(BlockState s) { String n = s.shortName(); for (String w : new String[]{"exposed_", "weathered_", "oxidized_", "dead_"}) n = n.replace(w, ""); return n.equals("copper") ? "copper_block" : n; }
	/** A piston has it one further on at the moment. */
	private static boolean pushed(Grid design, Grid now, Pos p, BlockState a) { for (Dir d : Dir.values()) { Pos q = p.offset(d); if (now.at(q).name().equals(a.name()) && !design.at(q).name().equals(a.name())) return true; } return false; }
	/** What a player set and the machine never changes itself. */
	private static final Set<String> SET = Set.of("facing", "delay", "mode", "orientation", "face", "half", "type", "axis", "note", "inverted", "hinge");
	private static final Set<String> LIVING = Set.of("water", "lava", "sugar_cane", "cactus", "bamboo", "bamboo_sapling", "kelp", "kelp_plant", "melon", "pumpkin", "melon_stem", "pumpkin_stem", "attached_melon_stem", "attached_pumpkin_stem", "piston_head", "moving_piston", "grass_block", "dirt", "farmland", "tnt", "cobblestone", "stone", "basalt", "obsidian", "ice", "bubble_column", "fire", "nether_portal", "cauldron", "water_cauldron", "lava_cauldron", "torchflower", "torchflower_crop", "seagrass", "tall_seagrass", "short_grass", "tall_grass", "wheat", "carrots", "potatoes", "beetroots", "nether_wart", "cocoa", "sweet_berry_bush", "pitcher_crop", "cave_vines", "cave_vines_plant", "weeping_vines", "weeping_vines_plant", "twisting_vines", "twisting_vines_plant", "vine", "snow", "mycelium", "podzol", "dirt_path", "crimson_nylium", "warped_nylium", "netherrack", "moss_block", "moss_carpet", "powder_snow_cauldron", "cactus_flower");
	/** Of these one may become another, but a hole in their place is one, unless a fluid beside it makes them (a generator). */
	private static final Set<String> GROUND = Set.of("grass_block", "dirt", "farmland", "mycelium", "podzol", "dirt_path", "crimson_nylium", "warped_nylium", "netherrack", "moss_block", "cauldron", "water_cauldron", "lava_cauldron", "powder_snow_cauldron", "cobblestone", "stone", "basalt", "obsidian");
	private static boolean wet(Grid g, Pos p) { for (Dir d : Dir.values()) if (!FluidState.of(g.at(p.offset(d))).isEmpty()) return true; return false; }
	private static boolean moves(Grid design, Pos p, BlockState a, BlockState b) { return LIVING.contains(a.shortName()) && (b.isAir() ? !GROUND.contains(a.shortName()) || wet(design, p) : LIVING.contains(b.shortName())) || b.shortName().equals("moving_piston") || b.shortName().equals("piston_head"); }
	static String name(String id) { return id.replace('_', ' '); }
}
