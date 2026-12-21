package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/**
 * What the plants of a farm can give at most, from how often a block gets a random tick (3 of 4096 a tick, so once in 68.27 s on average). It assumes that every
 * grown piece is taken at once and arrives; a real farm gives less. For farms too big to play through, and as a check on the simulator.
 */
public final class Yield {
	private Yield() {}
	/** Random ticks one block gets in an hour at random tick speed 3. */
	public static final double TICKS = 72000 * 3 / 4096.0;

	/** Items per hour, by item. */
	public static Map<String, Double> perHour(Grid g) {
		Map<String, Double> m = new TreeMap<>();
		for (var e : g.cells.entrySet()) {
			Pos p = e.getKey(); String n = e.getValue().shortName(); BlockState below = g.at(p.down());
			switch (n) {
				case "sugar_cane", "cactus" -> { if (!below.shortName().equals(n) && room(g, p, n)) m.merge(n, TICKS / 16, Double::sum); }
				case "bamboo" -> { if (!below.shortName().equals(n)) m.merge(n, TICKS / 3, Double::sum); }
				case "kelp" -> m.merge(n, TICKS * .14, Double::sum); // only the head grows
				case "nether_wart" -> m.merge(n, TICKS / 10 / 3 * 3, Double::sum); // three steps for one harvest of about three
				case "wheat", "carrots", "potatoes" -> m.merge(n.equals("wheat") ? n : n.substring(0, n.length() - (n.equals("potatoes") ? 2 : 1)), TICKS * chance(g, p, n) / 7 * (n.equals("wheat") ? 1 : 3.7), Double::sum);
				case "beetroots" -> m.merge("beetroot", TICKS * chance(g, p, n) * 2 / 3 / 3, Double::sum); // only two in three of its random ticks count
				case "melon_stem", "attached_melon_stem" -> m.merge("melon_slice", TICKS * chance(g, p, "melon_stem") * sides(g, p) / 4 * 5, Double::sum);
				case "pumpkin_stem", "attached_pumpkin_stem" -> m.merge("pumpkin", TICKS * chance(g, p, "pumpkin_stem") * sides(g, p) / 4, Double::sum);
				default -> { }
			}
		}
		return m;
	}
	private static boolean room(Grid g, Pos p, String n) { String up = g.at(p.up()).shortName(); return up.equals("air") || up.equals(n); }
	private static double sides(Grid g, Pos p) { int n = 0; for (Dir d : Dir.HORIZONTAL) { String at = g.at(p.offset(d)).shortName(), under = g.at(p.offset(d).down()).shortName(); if ((at.equals("air") || at.equals("melon") || at.equals("pumpkin")) && (under.equals("farmland") || under.endsWith("dirt") || under.equals("grass_block") || under.equals("mud"))) n++; } return n; }

	/** Chance that a random tick makes the crop grow: 1 in floor(25 / f) + 1, f from the farmland round it (CropBlock.getGrowthSpeed), wet as a finished farm is. */
	static double chance(Grid g, Pos p, String n) {
		double f = 1;
		for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) if (g.at(p.add(x, -1, z)).shortName().equals("farmland")) f += x == 0 && z == 0 ? 3 : .75;
		boolean ew = same(g, p, 1, 0, n) || same(g, p, -1, 0, n), ns = same(g, p, 0, 1, n) || same(g, p, 0, -1, n);
		if (ew && ns || same(g, p, 1, 1, n) || same(g, p, -1, -1, n) || same(g, p, 1, -1, n) || same(g, p, -1, 1, n)) f /= 2;
		return 1 / (Math.floor(25 / f) + 1);
	}
	private static boolean same(Grid g, Pos p, int x, int z, String n) { return g.at(p.add(x, 0, z)).shortName().equals(n); }
}
