package blueprint.mod.core.plan;

/** Is it time to turn back? Asked on the way: there must always be enough left of everything for the way home, before anything is critical. */
public final class Retreat {
	private Retreat() {}
	/**
	 * homeSeconds: the way home as it is now. foodPoints: in the bag (Rations). toolUses: blocks the tools are still good for; digHome: blocks to be broken on the way.
	 * spareBlocks: to shut holes and bridge gaps; blocksHome: how many of them the way needs. lightSeconds: until monsters come out (infinite under ground); exposed: the way home is under the open sky.
	 */
	public record State(double homeSeconds, double health, double maxHealth, int food, double saturation, double foodPoints, int toolUses, int digHome, int spareBlocks, int blocksHome, int freeSlots, double lightSeconds, boolean exposed) {}
	/** why: empty when there is no need. slack: seconds of work that are still fine; ask again before they are over. */
	public record Verdict(boolean back, String why, double slack) {}

	/** next: seconds the next piece of work takes before this is asked again. */
	public static Verdict decide(State s, Rations.Work work, double next) {
		double way = Math.max(0, s.homeSeconds()), slack = Double.POSITIVE_INFINITY;
		double left = Rations.body(s.food(), s.saturation()) + Math.max(0, s.foodPoints()) - way * Rations.Work.TRAVEL.rate - 1;
		double lasts = work.rate <= 0 ? Double.POSITIVE_INFINITY : left / work.rate;
		if (left <= 0 || lasts < next) return back("the food is only enough for the way home");
		slack = Math.min(slack, lasts);
		if (s.toolUses() < s.digHome() * 1.2 + 8) return back("the tools are only good for the way home (" + s.toolUses() + " blocks)");
		if (s.spareBlocks() < s.blocksHome() + 4) return back("only " + s.spareBlocks() + " blocks left to shut holes with");
		boolean heals = s.food() >= 18 || s.foodPoints() > 1;
		if (s.health() <= s.maxHealth() * .4 && !heals) return back("health " + (int) Math.ceil(s.health()) + " and nothing to eat");
		if (s.exposed() && s.lightSeconds() < way * 1.25 + next + 10) return back("it gets dark outside");
		if (s.exposed()) slack = Math.min(slack, s.lightSeconds() - way * 1.25 - 10);
		if (s.freeSlots() <= 0) return back("the bag is full");
		return new Verdict(false, "", slack);
	}
	private static Verdict back(String why) { return new Verdict(true, why, 0); }
}
