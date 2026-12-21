package blueprint.mod.core.plan;

import java.util.*;

/** What to burn: only free stock, in whole pieces, and nothing that is worth more than its heat. */
public final class Fuel {
	private Fuel() {}
	/** pieces of item are enough. */
	public record Load(String item, int pieces) {}

	/** Items smelted by one piece; 0: not burned. A lava bucket is left out on purpose, it leaves its bucket in the furnace. */
	public static double burns(String item) {
		String i = item.substring(item.indexOf(':') + 1);
		if (i.equals("coal") || i.equals("charcoal")) return 8;
		if (i.equals("coal_block")) return 80;
		if (i.equals("dried_kelp_block")) return 20;
		if (i.startsWith("crimson_") || i.startsWith("warped_")) return 0; // wood of the Nether does not burn
		if (i.endsWith("_planks") || i.endsWith("_log") || i.endsWith("_wood")) return 1.5;
		if (i.equals("stick")) return .5;
		return 0;
	}
	public static int pieces(String item, int smelts) {
		double b = burns(item);
		return b <= 0 ? Integer.MAX_VALUE : (int) Math.ceil(smelts / b - 1e-9);
	}
	/** The best fuel of which there is enough. except: what is being smelted. Null: none, some has to be got. */
	public static Load choose(int smelts, Map<String, Integer> free, String except) {
		Load best = null;
		double top = Double.POSITIVE_INFINITY;
		for (var e : new TreeMap<>(free).entrySet()) {
			String i = e.getKey();
			if (i.equals(except) || burns(i) <= 0) continue;
			int n = pieces(i, smelts);
			if (n > e.getValue() || n > 64) continue;
			double v = worth(i) * n;
			if (v < top) {
				top = v;
				best = new Load(i, n);
			}
		}
		return best;
	}
	/** Coal is meant for burning; a log is worth its four planks. */
	private static double worth(String i) {
		return i.endsWith("coal") ? 1 : i.endsWith("dried_kelp_block") ? 3 : i.endsWith("coal_block") ? 9 : i.endsWith("stick") ? .6 : i.endsWith("_planks") ? 1.2 : 4.8;
	}
}
