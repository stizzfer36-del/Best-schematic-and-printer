package blueprint.mod;

import java.util.*;

/** Deterministic buy-vs-harvest-vs-sell planner used by the autonomous workflow. */
public final class Economy {
	public static final double RESERVE = 5_000.0;
	public enum Kind { SELL, UPGRADE, BUY, HARVEST, CRAFT }
	public record Task(Kind kind, String id, int amount, double cost, double unit, String why) {}

	private Economy() {}

	/** Raw or cheap-to-make items: buying is compared with the value of the time gathering them takes. */
	static boolean raw(String id) {
		return id.matches(".*(dirt|cobblestone|cobbled_deepslate|sand|gravel|_log|_planks|_slab|_trapdoor|stone|deepslate|glass|nautilus).*");
	}

	/** Things the optimizer refuses to sell: tools, armour, food, buckets and basic crafting stock. */
	static boolean sellable(String id) {
		return !id.matches(".*(pickaxe|axe|shovel|hoe|sword|helmet|chestplate|leggings|boots|totem|bucket|bread|carrot|potato|beef|porkchop|mutton|chicken|cod|salmon|apple|cooked|_planks|_log|stick|crafting_table).*");
	}

	/**
	 * One planning step. deficits: item id -> missing count. buyUnit/buyCost/buyCan: observed AH deal per item
	 * (per-item average, real outlay for the lot, count in the lot). surplus: items needed for nothing at all (id -> count).
	 * sellUnit: realized /sell price per item. Returns tasks in execution priority; the workflow runs the first.
	 */
	public static List<Task> plan(Map<String, Integer> deficits,
			Map<String, Double> buyUnit, Map<String, Double> buyCost, Map<String, Integer> buyCan,
			Map<String, Integer> surplus, Map<String, Double> sellUnit, Set<String> sellFailed,
			double rawBalance, double moneyPerHour, boolean hasDiamondPickaxe, Set<String> urgent) {
		List<Task> out = new ArrayList<>();
		Map<String, Integer> left = new LinkedHashMap<>();
		deficits.forEach((k, v) -> { if (v != null && v > 0) left.put(k, v); });
		if (left.isEmpty()) return out;
		double budget = Math.max(0, rawBalance - RESERVE);

		// Worthwhile purchases with a known lot, cheapest outlay first.
		List<String> wanted = new ArrayList<>();
		for (String id : left.keySet()) {
			Double cost = buyCost.get(id), unit = buyUnit.get(id); Integer can = buyCan.get(id);
			if (cost == null || unit == null || can == null || cost <= 0 || unit <= 0 || can <= 0) continue;
			double timeValue = estimateSeconds(id, left.get(id)) / 3600.0 * Math.max(0, moneyPerHour);
			if (raw(id) && timeValue < cost) continue; // gathering is worth more than the lot costs
			wanted.add(id);
		}
		wanted.sort(Comparator.comparingDouble((String id) -> buyCost.getOrDefault(id, Double.MAX_VALUE)).thenComparing(id -> id));
		for (String id : wanted) {
			double cost = buyCost.get(id);
			if (cost <= budget + 1e-9) {
				out.add(new Task(Kind.BUY, id, buyCan.get(id), cost, buyUnit.get(id), "AH lot fits budget"));
				return out;
			}
		}

		// Nothing affordable right now: sell pure surplus (highest expected proceeds first; unknown prices are measured) to fund the next purchase.
		if (!wanted.isEmpty()) {
			List<Map.Entry<String, Integer>> cands = new ArrayList<>();
			for (var e : surplus.entrySet()) {
				String id = e.getKey(); int amt = e.getValue() == null ? 0 : e.getValue();
				if (amt <= 0 || left.containsKey(id) || sellFailed.contains(id) || !sellable(id)) continue;
				cands.add(e);
			}
			cands.sort((a, b) -> {
				double sa = score(a.getKey(), a.getValue(), sellUnit), sb = score(b.getKey(), b.getValue(), sellUnit);
				int c = Double.compare(sb, sa); if (c != 0) return c;
				c = Integer.compare(b.getValue(), a.getValue()); if (c != 0) return c;
				return a.getKey().compareTo(b.getKey());
			});
			if (!cands.isEmpty()) {
				var e = cands.get(0);
				double u = sellUnit.getOrDefault(e.getKey(), 0.0);
				out.add(new Task(Kind.SELL, e.getKey(), e.getValue(), u * e.getValue(), u, u > 0 ? "sell surplus to fund materials" : "sell surplus to measure its sell price and fund materials"));
				return out;
			}
		}

		if (!hasDiamondPickaxe && rawBalance > RESERVE + 500) {
			out.add(new Task(Kind.UPGRADE, "minecraft:diamond_pickaxe", 1, 0, 0, "upgrade pickaxe for harvesting"));
			return out;
		}

		// No affordable lot: harvest/craft the deficits, platform-critical items first, then quickest ones.
		List<Task> harvest = new ArrayList<>();
		for (var e : left.entrySet()) harvest.add(new Task(Kind.HARVEST, e.getKey(), e.getValue(), 0, 0, "harvest/craft yourself"));
		harvest.sort(Comparator.comparingInt((Task t) -> urgent != null && urgent.contains(t.id()) ? 0 : 1)
			.thenComparingDouble(t -> estimateSeconds(t.id(), t.amount())).thenComparing(Task::id));
		out.addAll(harvest);
		return out;
	}

	private static double score(String id, int amt, Map<String, Double> sellUnit) {
		Double u = sellUnit.get(id);
		return u != null && u > 0 ? u * amt : -1.0;
	}

	/** Rough default harvest times in seconds; kept simple, compared against measured money per hour. */
	public static double estimateSeconds(String id, int n) {
		if (id.contains("dirt")) return n * 0.8;
		if (id.contains("log")) return n * 2.0;
		if (id.contains("cobble") || id.contains("stone")) return n * 0.6;
		if (id.contains("sand")) return n * 0.7;
		if (id.contains("planks") || id.contains("stick")) return n * 0.5;
		return n * 1.2;
	}
}
