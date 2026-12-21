package blueprint.mod.api;

import blueprint.mod.api.PluginValues.EventView;
import java.util.Set;
import java.util.function.Consumer;

/** Events for a plugin outside an errand. */
public interface RunControl extends RunApi {
	interface Listener { void off(); }
	/** Tells the plugin at once or by the next tick, always on the game's thread, also in the middle of an errand: keep it short and only note what to do; act in tick(). One that throws is dropped. All are taken off when the plugin stops. At most 64. */
	Listener on(Set<String> types, Consumer<EventView> to);
}
