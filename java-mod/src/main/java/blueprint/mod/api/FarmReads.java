package blueprint.mod.api;

import java.util.List;

/** What finished farms were measured to give. Asking costs nothing and touches nothing. */
public interface FarmReads {
	/** farm: blueprint and place. item: what most of the output is. expected: from the simulator or the plants, 0 when not known. verdict: WORKS, SLOW, NOTHING, NOT_BUILT or CANNOT. at: when, in milliseconds. */
	record FarmView(String farm, String item, double perHour, double expected, String verdict, String text, long at) {}
	/** next: MODULE, STORAGE, SELLING, NOTHING or UNKNOWN. modules: how many more pay now, one at a time. hoursUntilFull and payback (hours of running): NaN when not known. */
	record ScaleView(String next, int modules, String text, double hoursUntilFull, double payback) {}

	/** hours: of standing there until it has paid for itself, between least and most by all that was seen; infinite when it earns nothing. perHour: money. All NaN while known is false. */
	record PaybackView(boolean known, double hours, double least, double most, double perHour, String text) {}

	/** All farms measured in this world. */
	List<FarmView> measured();
	/** The loaded blueprint where it lies now, or null when it was never measured there. */
	FarmView last();
	/** What holds the loaded farm back, from its last measurement and the sales in the books. item: "" for its main output. costOfOneMore: NaN for the prices seen when it was measured. hoursAway: between two visits. */
	ScaleView scale(String item, double costOfOneMore, double hoursAway);
	/** When the loaded farm has paid for itself, by what was measured and really sold. The values as in scale(). */
	default PaybackView payback(String item, double cost, double hoursAway) { throw new UnsupportedOperationException(); }
}
