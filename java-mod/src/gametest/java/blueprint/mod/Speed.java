package blueprint.mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;

/** Test only: the whole game, server and client in step, runs X times as fast (BP_SPEED). A game second stays 20 ticks, so all seconds in the results are game seconds. */
public final class Speed {
	public static final float X = Float.parseFloat(System.getenv().getOrDefault("BP_SPEED", "1")); private static volatile long ticks; private static boolean set;
	public static void start(Minecraft mc) {
		if (set) return; set = true; ClientTickEvents.START_CLIENT_TICK.register(c -> ticks++); if (X == 1) return;
		try { var f = DeltaTracker.Timer.class.getDeclaredField("msPerTick"); f.setAccessible(true); f.setFloat(mc.getDeltaTracker(), 50 / X); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
		// Only the disposable game-test client. Long crop waits must not enter AFK throttling.
		mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
		mc.options.framerateLimit().set(260);
		if("wildfarm".equals(System.getenv("BP_TEST"))||"minewild".equals(System.getenv("BP_TEST"))){mc.options.renderDistance().set(5);mc.options.simulationDistance().set(5);}
		String view = System.getenv("BP_VIEW"); if (view != null && !view.isEmpty()) { mc.options.renderDistance().set(5); } // the wide view comes when the world stands: view()
		mc.options.enableVsync().set(false); Printer.byTick = true; Printer.clock = () -> now() / 1_000_000; // the camera turns by game time, not by the clock on the wall
	}
	/** The view the test asks for, set once the world is there: waiting for all of it to be drawn never ends in a hidden window. */
	public static void view(Minecraft mc) { String view = System.getenv("BP_VIEW"); if (view != null && !view.isEmpty()) { mc.options.renderDistance().set(Integer.parseInt(view)); mc.options.simulationDistance().set(8); } }
	/** Game time in nanoseconds. */
	public static long now() { return ticks * 50_000_000L; }
	/** For drawn frames: the real clock at normal speed, game time otherwise. */
	public static long real() { return X == 1 ? System.nanoTime() : now(); }
	/** The clock of the logs, in milliseconds. */
	public static long stamp() { return Printer.clock.getAsLong(); }
	private Speed() { }
}
