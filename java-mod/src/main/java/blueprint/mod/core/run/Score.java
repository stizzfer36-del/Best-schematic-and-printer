package blueprint.mod.core.run;

import java.util.*;

/**
 * One way of comparing things that could be done next. gain and cost in money (or any one unit), seconds of the character's time, chance from 0 to 1 that it works out,
 * loss: what is gone when it does not. Everything that chooses between unlike things (a trip, a purchase, a farm, the next project) goes through here, so that the reasons can be read and compared later.
 */
public final class Score {
	public record Option(String id, double gain, double cost, double seconds, double chance, double loss) {
		public Option {
			if (id == null) throw new IllegalArgumentException("an option needs a name");
			chance = Double.isNaN(chance) ? .5 : Math.clamp(chance, 0, 1);
			seconds = Double.isNaN(seconds) ? 0 : Math.max(0, seconds);
		}
		/** What it brings on average. */
		public double worth() { return chance * gain - cost - (1 - chance) * loss; }
	}
	public record Rated(Option option, double value, String why) {}
	private Score() {}

	/** hour: what an hour of the character's time is worth, in the same unit. */
	public static double value(Option o, double hour) { return o.worth() - o.seconds() / 3600 * hour; }
	/** The best first; equal ones stay in the order given. Options whose numbers are not known (NaN) come last. */
	public static List<Rated> rank(Collection<Option> options, double hour) {
		List<Rated> l = new ArrayList<>();
		for (Option o : options) {
			double v = value(o, hour);
			l.add(new Rated(o, v, String.format(Locale.ROOT, "%s: brings %.0f, costs %.0f, %.0f min, %.0f%% sure, %.0f at risk", o.id(), o.gain(), o.cost(), o.seconds() / 60, o.chance() * 100, o.loss())));
		}
		l.sort(Comparator.comparingDouble((Rated r) -> Double.isNaN(r.value()) ? Double.NEGATIVE_INFINITY : r.value()).reversed());
		return l;
	}
}
