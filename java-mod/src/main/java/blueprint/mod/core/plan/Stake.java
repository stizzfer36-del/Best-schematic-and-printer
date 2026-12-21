package blueprint.mod.core.plan;

import blueprint.mod.core.market.Ledger;
import java.util.*;

/** What is at stake: what it would take to replace everything the character carries, how likely it is to lose that here, and whether going home is the better choice. All in seconds of its time. */
public final class Stake {
	private Stake() {}
	/** left: part of its use that is left, 1 for what does not wear. levels: of all enchantments together. */
	public record Thing(String id, int n, double left, int levels) {}

	/** Seconds to get one again, roughly. Only how they compare matters much. */
	private static final Map<String, Double> OF = new HashMap<>(), STUFF = new LinkedHashMap<>(), PARTS = new LinkedHashMap<>();
	static {
		Object[] of = {"elytra", 10800, "beacon", 14400, "nether_star", 10800, "mace", 10800, "enchanted_golden_apple", 7200, "trident", 5400, "ender_chest", 900, "totem_of_undying", 1800, "golden_apple", 500, "enchanted_book", 600, "shield", 40, "bow", 40, "crossbow", 70,
			"ender_pearl", 60, "blaze_rod", 60, "experience_bottle", 30, "ancient_debris", 900, "bucket", 90, "water_bucket", 95, "lava_bucket", 100, "flint_and_steel", 40, "shears", 60, "spyglass", 80, "saddle", 300, "netherite_upgrade_smithing_template", 1700, "turtle_helmet", 1500, "hopper", 160, "obsidian", 15};
		for (int i = 0; i < of.length; i += 2) OF.put((String) of[i], ((Number) of[i + 1]).doubleValue());
		Object[] stuff = {"diamond", 240, "emerald", 120, "iron", 30, "golden", 60, "gold", 60, "copper", 10, "chainmail", 60, "leather", 40, "lapis", 8, "redstone", 5, "coal", 10, "quartz", 8, "stone", 2, "wooden", 2};
		for (int i = 0; i < stuff.length; i += 2) STUFF.put((String) stuff[i], ((Number) stuff[i + 1]).doubleValue());
		Object[] parts = {"helmet", 5, "chestplate", 8, "leggings", 7, "boots", 4, "pickaxe", 3, "axe", 3, "sword", 2, "shovel", 1, "hoe", 2, "ingot", 1, "ore", 1, "horse_armor", 8, "block", 9, "lazuli", 1};
		for (int i = 0; i < parts.length; i += 2) PARTS.put((String) parts[i], ((Number) parts[i + 1]).doubleValue());
	}
	/** An enchantment level: experience, books and tries. */
	static final double LEVEL = 120;
	/** So many things with a price must be known before prices count. */
	static final int KNOWN = 3;

	/** Seconds one new piece takes, without any price. */
	static double usual(String id) {
		String s = id.substring(id.indexOf(':') + 1);
		Double d = OF.get(s);
		if (d != null) return d;
		if (s.endsWith("shulker_box")) return 2400;
		if (s.startsWith("deepslate_")) s = s.substring(10);
		if (s.startsWith("raw_")) s = s.substring(4) + (s.endsWith("_block") ? "" : "_ingot");
		if (s.startsWith("netherite_")) { // the diamond one and an ingot
			String part = s.substring(10);
			return part.equals("ingot") ? 3600 : part.equals("scrap") ? 900 : part.equals("block") ? 9 * 3600 : 3600 + usual("diamond_" + part);
		}
		if (STUFF.containsKey(s)) return STUFF.get(s);
		int at = s.indexOf('_');
		Double one = at < 0 ? null : STUFF.get(s.substring(0, at)), parts = at < 0 ? null : PARTS.get(s.substring(at + 1));
		return one != null && parts != null ? one * parts : 1;
	}
	/** Money per piece as it was really paid or earned since then. */
	public static Map<String, Double> prices(Collection<Ledger.Entry> book, long since) {
		Map<String, double[]> sum = new HashMap<>();
		for (Ledger.Entry e : book) {
			if (e.at() < since || e.item() == null || e.n() == 0 || e.money() == 0 || !Double.isFinite(e.money()) || e.kind() != Ledger.Kind.BUY && e.kind() != Ledger.Kind.SELL) continue;
			double[] s = sum.computeIfAbsent(e.item(), k -> new double[2]);
			s[0] += Math.abs(e.money());
			s[1] += Math.abs(e.n());
		}
		Map<String, Double> m = new HashMap<>();
		sum.forEach((k, s) -> m.put(k, s[0] / s[1]));
		return m;
	}
	/** Seconds to replace all of it. price: money per piece where known; what a second is worth in money follows from the things of which both are known, so any currency will do. */
	public static double worth(Collection<Thing> all, Map<String, Double> price) {
		List<Double> rate = new ArrayList<>();
		price.forEach((k, v) -> { if (v > 0 && usual(k) > 1) rate.add(v / usual(k)); });
		Collections.sort(rate);
		double money = rate.size() < KNOWN ? 0 : rate.get(rate.size() / 2), sum = 0;
		for (Thing t : all) {
			if (t.n() <= 0) continue;
			Double p = money > 0 ? price.get(t.id()) : null;
			double one = p != null && p > 0 ? p / money : usual(t.id());
			sum += t.n() * (one * Math.clamp(t.left(), 0, 1) + t.levels() * LEVEL);
		}
		return sum;
	}

	/** Chance to die of something that costs this much health on average: usually less, now and then far more. */
	public static double dies(double health, double loss) { return loss <= 0 ? 0 : health <= 0 ? 1 : Math.exp(-health / loss); }

	/**
	 * health: now; whole: when it is healed; heals: it has food for that. here: chance to die of those who are after it right now. chance, harm: that it is attacked again when it stays (Ambush), and what that costs.
	 * ways: open sides, 0 to 4. worth: see above. home: seconds to get there; homeLoss: health the way home costs on average.
	 */
	public record State(double health, double whole, boolean heals, double here, double chance, double harm, int ways, double worth, double home, double homeLoss) {}
	/** on, back: seconds each choice costs on average, losses included. die: chance to die when it goes on. */
	public record Verdict(boolean back, double on, double home, double die) {}
	/** Below this nobody turns back for a danger. */
	static final double CARE = .02;

	/** Go on here, or home and come again later? Without any known danger the answer is always to go on. */
	public static Verdict weigh(State s) {
		double fit = s.heals() ? Math.max(s.health(), s.whole()) : s.health(); // before the next attack it eats and rests
		double here = Math.clamp(s.here(), 0, 1);
		double stay = 1 - (1 - here) * (1 - Math.clamp(s.chance(), 0, 1) * dies(fit, s.harm()));
		double follow = here * (s.ways() >= 2 ? .5 : s.ways() == 1 ? .75 : 1); // those who are here now come after it, the more so when there is hardly a way out
		double leave = 1 - (1 - follow) * (1 - dies(s.health(), s.homeLoss()));
		double all = Math.max(0, s.worth()) + 2 * s.home() + 120; // everything again, and the way to here
		double on = stay * all, home = leave * all + 2 * s.home() + 60;
		return new Verdict(stay >= CARE && on > home, on, home, stay);
	}
}
