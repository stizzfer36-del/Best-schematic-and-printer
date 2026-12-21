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
		int checked = 0, right = 0; List<Odd> odd = new ArrayList<>();
		for (var e : expected.entrySet()) {
			Integer s = seen.get(e.getKey()); if (s == null) continue;
			double x = e.getValue() * (double) seenTicks / simTicks; String n = g.at(e.getKey()).shortName();
			if (x < 4 && s == 0) continue; // too rare to miss it
			checked++;
			if (s == 0) odd.add(new Odd(e.getKey(), n, x, s, "never moved, about " + Math.round(x) + " times expected"));
			else if (x > 0 && s < x / 4 && Math.exp(-(x - s) * (x - s) / (2 * x)) < .01) odd.add(new Odd(e.getKey(), n, x, s, "moved " + s + " times, about " + Math.round(x) + " expected"));
			else if (x < .5 && s > 20 && s > 20 * x) odd.add(new Odd(e.getKey(), n, x, s, "keeps moving (" + s + " times) where it should rest"));
			else right++;
		}
		if (checked == 0) return new Result(null, 0, 0, List.of(), "no part was expected to move in the time watched");
		odd.sort(Comparator.comparingDouble((Odd o) -> -Math.abs(o.expected - o.seen)));
		return new Result(odd.isEmpty(), checked, right, List.copyOf(odd), odd.isEmpty() ? "all " + checked + " parts that should have moved did" : odd.size() + " of " + checked + " parts do not move as expected, first " + name(odd.getFirst().block) + " at " + Grid.say(odd.getFirst().at) + ": " + odd.getFirst().says);
	}

	/** Different block or state of a working part between the design and the world, leaving out what changes by itself while it runs. */
	public static List<String> differs(Grid design, Grid now) {
		List<String> r = new ArrayList<>();
		for (Pos p : design.all(s -> true)) {
			BlockState a = design.at(p), b = now.at(p); if (now.unseen.contains(p)) continue;
			if (!a.name().equals(b.name())) { if (!moves(a, b)) r.add(name(a.shortName()) + " at " + Grid.say(p) + " is " + (b.isAir() ? "missing" : name(b.shortName()))); continue; }
			for (var e : a.props().entrySet()) if (SET.contains(e.getKey()) && !e.getValue().equals(b.get(e.getKey())) && b.get(e.getKey()) != null) { r.add(name(a.shortName()) + " at " + Grid.say(p) + " has " + e.getKey() + " " + b.get(e.getKey()) + ", not " + e.getValue()); break; }
		}
		return r;
	}
	/** What a player set and the machine never changes itself. */
	private static final Set<String> SET = Set.of("facing", "delay", "mode", "orientation", "face", "half", "type", "axis", "note", "inverted", "hinge");
	private static final Set<String> LIVING = Set.of("water", "lava", "sugar_cane", "cactus", "bamboo", "bamboo_sapling", "kelp", "kelp_plant", "melon", "pumpkin", "melon_stem", "pumpkin_stem", "attached_melon_stem", "attached_pumpkin_stem", "piston_head", "moving_piston", "grass_block", "dirt", "farmland", "tnt", "cobblestone", "stone", "basalt", "obsidian", "ice", "bubble_column", "fire", "nether_portal", "cauldron", "water_cauldron", "lava_cauldron", "torchflower", "torchflower_crop", "seagrass", "tall_seagrass", "short_grass");
	private static boolean moves(BlockState a, BlockState b) { return LIVING.contains(a.shortName()) && (b.isAir() || LIVING.contains(b.shortName())) || b.shortName().equals("moving_piston") || b.shortName().equals("piston_head"); }
	static String name(String id) { return id.replace('_', ' '); }
}
