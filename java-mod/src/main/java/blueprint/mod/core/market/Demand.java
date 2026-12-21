package blueprint.mod.core.market;

/** How much of a thing others really buy here. Answers come from what was seen; NaN means nobody knows yet. */
public interface Demand {
	/** Pieces bought by others in an hour, at about the usual price. */
	double perHour(String id);
	/** How sure it is, 0 to 1, that so many pieces sell within so many hours at this price for one. */
	double chance(String id, double each, int amount, double hours);
	/** How long a listing stands before it runs out, in hours. */
	default double stands() { return Double.NaN; }
	Demand UNKNOWN = new Demand() {
		@Override public double perHour(String id) { return Double.NaN; }
		@Override public double chance(String id, double each, int amount, double hours) { return Double.NaN; }
	};
}
