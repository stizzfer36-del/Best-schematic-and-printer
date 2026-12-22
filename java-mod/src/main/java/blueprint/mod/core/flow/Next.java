package blueprint.mod.core.flow;

/** Which block comes next: everything in ticks, the smallest wins. No Minecraft in here. */
public final class Next {
	private Next() {}
	/** Ticks a turn takes a practised player: measured in Levi's run (1.94 x degrees^0.34). The five ticks the game waits between two blocks are free. */
	public static double turn(double degrees) { return degrees < .5 ? 0 : 1.94 * Math.pow(degrees, .34); }
	/**
	 * degrees: how far the eyes turn; away: blocks from the eye; dig: ticks to break it; up: how far above the feet; wood: a trunk is taken from below, so that what falls lands at the feet.
	 * A block in the floor costs more: what falls into the hole has to be fetched.
	 */
	public static double cost(double degrees, double away, double dig, int up, boolean wood) {
		return Math.max(0, turn(degrees) - 5) + dig + Math.max(0, away - 2) * 3 + (up < 0 ? 12 : wood ? up * 2 : up > 2 ? 4 : 0);
	}
}
