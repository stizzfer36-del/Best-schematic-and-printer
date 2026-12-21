package blueprint.mod;

import blueprint.mod.core.run.*;
import java.util.List;

/** One piece of work in which something may be done one way or another. Asks core Learn which way to take, and tells it what came of it. None of the ways may be worse than a little slower. */
final class Better {
	/** Which block comes next inside an object; which blocks are worked on from one spot; how many blocks are broken before the drops are fetched. */
	static final String NEXT = "next block", STAND = "from one spot", DROPS = "drops after";
	private static final List<String> NEXTS = List.of("most of one material", "as listed"), AFTER = List.of("24", "12");
	private static final String ALL = "all in reach";
	private final Printer.Job j;
	private final Learn.Round round;
	private final int broken;
	/** work: what is done with what. size: how many blocks. Only pieces of work where all of it is alike are compared. */
	Better(Printer.Job j, String work, int size) {
		this.j = j;
		broken = j.gather.breaks();
		Feel.Values v = j.feel();
		round = Mind.learn.get().round(work + "|" + Learn.size(size) + "|" + v.gait() + " " + v.turn() + " " + v.click());
	}
	static Learn open(java.nio.file.Path file) {
		Learn l = Learn.load(file).harmless(NEXT, STAND, DROPS);
		l.news = s -> BlueprintMod.LOG.info("learned: {}", s);
		return l;
	}
	/** Take the next block just as the order of work gives it, without looking for the one with the most of its material around it. */
	boolean asListed() { return told(NEXT, round.pick(NEXT, NEXTS)).equals("as listed"); }
	/** Only blocks up to this far from the eye are done from one spot, as the player does it in the recordings; infinite: everything in reach, as ever. */
	double reach(Trace.Kind k) {
		double r = Mind.stay.reach(k);
		if (Double.isNaN(r)) return Double.POSITIVE_INFINITY;
		r = Math.clamp(Math.rint(r * 2) / 2, 2.5, 4.5);
		return told(STAND, round.pick(STAND, List.of(ALL, "up to " + r))).equals(ALL) ? Double.POSITIVE_INFINITY : r;
	}
	int dropsAfter() { return Integer.parseInt(told(DROPS, round.pick(DROPS, AFTER))); }
	private String said = "";
	private String told(String choice, String way) {
		String t = round.trying();
		if (t != null && !t.equals(said)) { said = t; BlueprintMod.LOG.info("trying: {}", t); }
		return way;
	}
	/** pieces: what the world shows. Not counted when a fight or a danger broke into it: that says nothing about the way. */
	void end(boolean ok, double pieces, long ticks) { if (broken == j.gather.breaks()) round.end(ok, pieces, ticks / 20.0); }
}
