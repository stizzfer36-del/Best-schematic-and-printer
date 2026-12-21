package blueprint.mod.core.machine;

import blueprint.mod.core.machine.sim.*;
import java.util.*;

/**
 * Finds the parts of a build that look like a duper: TNT, a carpet, a rail or sand that hangs on slime, honey or a piston together with the loose
 * things dupers use. They are only marked. Whether one works is never asked: the owner's rule is "built to design, not judged".
 */
public final class Dupers {
	private Dupers() {}
	public static final String SAYS = "built to design, not judged";

	private static boolean sticky(BlockState s) { return s.shortName().equals("slime_block") || s.shortName().equals("honey_block"); }
	private static boolean piston(BlockState s) { return s.shortName().equals("piston") || s.shortName().equals("sticky_piston"); }
	private static boolean loose(BlockState s) { String n = s.shortName(); return n.endsWith("rail") || n.endsWith("_carpet") || n.endsWith("_coral_fan") || n.endsWith("_coral_wall_fan") || n.endsWith("_coral"); }
	private static boolean falls(BlockState s) { String n = s.shortName(); return n.equals("sand") || n.equals("red_sand") || n.equals("gravel") || n.endsWith("_concrete_powder"); }

	/** The cells of every such spot. Marked too often rather than too seldom: what is marked is only left unjudged. */
	public static Set<Pos> find(Grid g) {
		Set<Pos> r = new TreeSet<>();
		for (var e : g.cells.entrySet()) {
			Pos p = e.getKey(); BlockState s = e.getValue(); boolean tnt = s.shortName().equals("tnt"), l = loose(s), f = falls(s); if (!tnt && !l && !f) continue;
			Set<Pos> near = new TreeSet<>(); boolean glue = false, push = false, other = false, portal = false;
			for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) {
				Pos q = p.add(x, y, z); BlockState o = g.at(q); if (o.isAir()) continue; int d = Math.abs(x) + Math.abs(y) + Math.abs(z);
				if (sticky(o) && d <= (tnt ? 1 : 2)) { glue = true; near.add(q); }
				if (piston(o) && d <= 3) { push = true; near.add(q); }
				if (loose(o) && d > 0 && d <= 3) { other = true; near.add(q); }
				if (o.shortName().equals("end_portal") && d <= 4) portal = true;
			}
			boolean is = tnt ? glue && (other || push) : l ? glue && push && !s.shortName().endsWith("_coral") && touchesGlue(g, p) : portal && push;
			if (is) { r.add(p); r.addAll(near); }
		}
		return r;
	}
	private static boolean touchesGlue(Grid g, Pos p) { for (Dir d : Dir.values()) if (sticky(g.at(p.offset(d)))) return true; return false; }
}
