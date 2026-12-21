package blueprint.mod;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

/**
 * Whose call it is. Inside an errand there is a job, and every call is checked: right thread, still running, still allowed here.
 * Between errands there is none: then only reads work, and only on the game's own thread.
 */
final class ApiContext {
	/** Null between errands. */
	final Printer.Job j;
	final Minecraft mc;
	final String plugin;
	private final Thread thread;
	/** The plugin runs and may change things. */
	private final BooleanSupplier live;

	ApiContext(String plugin, Printer.Job j, BooleanSupplier live) {
		this.plugin = plugin;
		this.j = j;
		this.live = live;
		mc = Minecraft.getInstance();
		thread = Thread.currentThread();
	}
	/** Who sets things aside in Mind.reserve. */
	String owner() { return "plugin " + plugin; }

	/** Before every read. */
	void check() {
		if (j == null) {
			if (!mc.isSameThread()) throw new IllegalStateException("Between errands this works on the game's thread only: in start, tick, stop or a listener");
			return;
		}
		if (Thread.currentThread() != thread) throw new IllegalStateException("Actions require the errand worker");
		if (j.dead || !BlueprintMod.permission.allowed()) throw new Printer.Stopped();
	}
	/** Before what changes something between errands: null, or why it may not. In stop() reading still works, but nothing is begun any more. */
	String stopped() { check(); return !BlueprintMod.permission.allowed() ? "the Printer is not allowed here" : live.getAsBoolean() ? null : "the plugin does not run any more"; }
	LocalPlayer player() {
		check();
		if (mc.player == null || mc.level == null) throw new IllegalStateException("There is no world now: ask me().present() first");
		return mc.player;
	}
	/** Before everything that acts. */
	Printer.Job act() {
		check();
		if (j == null) throw new IllegalStateException("This needs an errand: WorkflowHost.runErrand");
		return j;
	}
	Sight sight() { player(); return j != null ? j.sight : Sight.of(mc); }
	BlockPos feet() { return j != null ? j.feet() : SiteCheck.feet(mc); }
	void breathe() { if (j != null) j.breathe(); }

	/** For work that finds its own way through unknown country: it knows only what was seen, and looks around while it walks. survival: it may also get food, wood and stone. */
	<T> T knowing(boolean survival, Supplier<T> work) {
		Printer.Job k = act();
		var seen = Planner.seen;
		boolean busy = k.gather.busy, alive = k.survival.active;
		Planner.seen = k.sight::knows;
		k.gather.busy = true;
		if (survival) k.survival.active = true;
		try { return work.get(); }
		finally {
			k.gather.busy = busy;
			k.survival.active = alive;
			if (!k.dead) Planner.seen = seen; // a stopped job has let go of it already
		}
	}
}
