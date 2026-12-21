package blueprint.mod.api;

import blueprint.mod.api.PluginValues.EventView;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Letting time pass inside an errand. */
public interface RunActions extends RunApi {
	/** Ticks since this errand began. */
	long age();
	/** 1 to 24000. Held keys stay down. */
	void ticks(int n);
	/** Asks once a tick; true when it came true within this many ticks. */
	boolean until(BooleanSupplier done, int most);
	/** The first event of one of these types from now on, or null after this many ticks. what: only this item, block or mob; empty for any. */
	EventView waitFor(Set<String> types, String what, int most);
	/** Gives the frame back to the game: call it now and then in long calculations. */
	void breathe();
}
