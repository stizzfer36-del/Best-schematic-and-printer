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
		mc.options.enableVsync().set(false); Printer.byTick = true; Printer.clock = () -> now() / 1_000_000; // the camera turns by game time, not by the clock on the wall
	}
	/** Game time in nanoseconds. */
	public static long now() { return ticks * 50_000_000L; }
	/** For drawn frames: the real clock at normal speed, game time otherwise. */
	public static long real() { return X == 1 ? System.nanoTime() : now(); }
	/** The clock of the logs, in milliseconds. */
	public static long stamp() { return Printer.clock.getAsLong(); }
	private Speed() { }
}
