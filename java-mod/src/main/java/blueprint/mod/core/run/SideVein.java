package blueprint.mod.core.run;

/** Ore beside the way: is it worth leaving the tunnel for it? */
public final class SideVein {
	private SideVein() {}
	/** limit: the way there may cost this many ticks at most; 0: leave it. */
	public record Choice(int limit, String why) { public boolean go() { return limit > 0; } }
	/** More than this many blocks of one vein do not make it worth a longer way: the rest of it is not certain. */
	static final int COUNTS = 5;

	/**
	 * worth: ticks one ore of this kind is worth, which is about what it takes to find the next one.
	 * wanted: it is what the trip is for. size: blocks of the vein seen so far. need: how many are still missing (for others: how many are useful).
	 * toolLeft: blocks the pickaxes are good for. keep: blocks of that which the way home needs. perBlock: ticks to dig through one block of rock.
	 * away: ticks that the way home gets longer by going there. room: places left in the bag for this kind of drop, 0 = none.
	 */
	public static Choice judge(int worth, boolean wanted, int size, int need, int toolLeft, int keep, int perBlock, int away, int room) {
		if (worth <= 0) return new Choice(0, "not worth anything on this trip");
		if (need <= 0) return new Choice(0, "enough of it already");
		if (room <= 0) return new Choice(0, "no room in the bag for it");
		int n = Math.max(1, Math.min(size, need));
		double value = worth * (1 + .5 * (Math.min(n, COUNTS) - 1));
		// the way out is walked back as well; what the lab measured as worth was for a vein right beside the tunnel
		value -= Math.max(0, away) * .5;
		int spare = toolLeft - keep;
		if (spare <= n && !wanted) return new Choice(0, "the pickaxe is kept for the way home");
		if (spare <= 0) return new Choice(0, "the pickaxe only lasts for the way home");
		double tool = (double) (spare - (wanted ? 0 : n)) * Math.max(1, perBlock);
		if (tool < value) return new Choice((int) Math.max(1, tool), "as far as the pickaxe lasts");
		if (value < 1) return new Choice(0, "too far from the way home");
		return new Choice((int) Math.min(value, 1 << 20), n + " of it worth " + (int) value + " ticks");
	}
}
