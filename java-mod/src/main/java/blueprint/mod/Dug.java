package blueprint.mod;

import blueprint.mod.core.run.Strips;
import java.util.*;
import net.minecraft.core.BlockPos;

/** How far tunnels and boxes got in this world, for Miner and Excavate: the next session goes on there. */
final class Dug {
	private Dug() {}
	static final Mind.Local<Strips> book = new Mind.Local<>("strips.json", Strips::load, Strips::save);
	private static Object link;
	private static long visit;
	/** The dimension; the game's own tests keep their scenes apart. */
	static String where(Printer.Job j) { return Miner.fixtureScope + Recall.world(j); }
	/** Another number after each joining: a ghost block is gone then, a refused one is not. */
	private static synchronized long visit(Printer.Job j) {
		Object now = j.mc.getConnection();
		if (now != link) { link = now; visit = System.currentTimeMillis(); }
		return visit;
	}
	/** The cells from a to b of a row along X are open. Other directions are no rows. */
	static void mark(Printer.Job j, BlockPos a, BlockPos b) {
		if (a.getY() == b.getY() && a.getZ() == b.getZ()) book.get().dug(where(j), a.getY(), a.getZ(), a.getX(), b.getX(), System.currentTimeMillis());
	}
	static void refuse(Printer.Job j, BlockPos p) { book.get().refuse(where(j), Recall.cell(p), visit(j), System.currentTimeMillis()); }
	static Set<BlockPos> barred(Printer.Job j) {
		Set<BlockPos> l = new HashSet<>();
		for (var c : book.get().barred(where(j), System.currentTimeMillis())) l.add(Recall.pos(c));
		return l;
	}
}
