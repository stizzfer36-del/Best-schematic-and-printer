package blueprint.mod;

import java.util.*;
import java.util.function.DoublePredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/**
 * Which way may the character's head point on the server right now? Pistons, observers, dispensers and droppers are placed by the head, and the server turns the head
 * only in its own tick, not when our look arrives. A look and a click that it handles in one go therefore give a block that faces the way of the look before.
 * So this keeps every direction we sent that the server has not surely ticked with yet. What it takes as a sign, all of it messages the server sends anyway, from its tick:
 * - the answer to one of our own clicks: sent at the start of the player's tick, so whatever we click after reading it comes after that tick. A proof, however slow the line is.
 * - the time, once in 20 ticks: it does not say what had arrived by then, so it counts only for looks that are older than the usual delay, and than the delay of this very message.
 */
public final class Heard {
	private record Look(long at, float yaw) { }
	private record Ask(BlockPos p, long at) { }
	private static final ArrayDeque<Look> looks = new ArrayDeque<>(); private static final List<Ask> asked = new ArrayList<>(), open = new ArrayList<>(); private static final int[] delays = new int[8];
	private static ClientLevel level; private static long age, drawn, drawnBefore, timeAt = -1; private static int answers;
	private Heard() { }

	/** End of every game tick, after the game has sent its look. */
	static void sent(Minecraft mc) {
		if (mc.level != level) { level = mc.level; looks.clear(); asked.clear(); open.clear(); timeAt = -1; Arrays.fill(delays, 0); }
		if (level == null || mc.player == null) return; float yaw = mc.player.getYRot(); if (looks.isEmpty() || looks.getLast().yaw != yaw) looks.add(new Look(age, yaw));
		for (Ask a : asked) if (Printer.pending(level, a.p)) open.add(a); asked.clear(); age++; while (looks.size() > 2000) looks.removeFirst();
	}
	/** Start of every game tick: which clicks have been answered by now? */
	static void answered() {
		for (var it = open.iterator(); it.hasNext(); ) { Ask a = it.next(); if (level != null && Printer.pending(level, a.p)) continue; it.remove(); delays[answers++ & 7] = (int) (age - a.at - 1); surely(a.at); }
	}
	/** A use click at this block goes out in this tick, before the look of this tick. */
	static void click(BlockPos p) { asked.add(new Ask(p, age - 1)); }
	static void frame() { if (drawn != age) { drawnBefore = drawn; drawn = age; } }
	/** The server's time has come in. Late by how much? By that much its tick may have started before our looks arrived. */
	public static void time() {
		long before = timeAt; timeAt = age; if (before < 0) return; Minecraft mc = Minecraft.getInstance(); var me = mc.player == null || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
		long delay = me == null ? 0 : (me.getLatency() + 49) / 50; for (int d : delays) delay = Math.max(delay, d);
		surely(Math.min(age - 2 - delay, drawnBefore - 1) - Math.max(0, age - before - 20));
	}
	/** The server has ticked with the look of this tick or with a later one: the looks before it are history. */
	private static void surely(long at) { while (looks.size() > 1) { Look first = looks.removeFirst(); if (looks.getFirst().at > at) { looks.addFirst(first); return; } } }
	/** Is it right with every direction the head may still have there? */
	static boolean all(DoublePredicate right) { for (Look l : looks) if (!right.test(l.yaw)) return false; return !looks.isEmpty(); }
}
