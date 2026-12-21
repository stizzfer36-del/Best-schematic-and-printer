package blueprint.mod.core;

import java.util.Objects;

/** The few checks the tests of the game-independent code need. Each test is a class with a main that ends with done(). */
public final class Check {
	private static int n;
	private Check() {}
	public static void that(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }
	public static void same(Object want, Object got, String what) { n++; if (!Objects.equals(want, got)) throw new AssertionError(what + ": wanted " + want + ", got " + got); }
	public static void near(double want, double got, double off, String what) { n++; if (!(Math.abs(want - got) <= off)) throw new AssertionError(what + ": wanted " + want + ", got " + got); }
	public static void throwing(Class<? extends Throwable> t, Runnable r, String what) { n++; try { r.run(); } catch (Throwable e) { if (t.isInstance(e)) return; throw new AssertionError(what + ": threw " + e, e); } throw new AssertionError(what + ": threw nothing"); }
	public static void done(Class<?> test) { System.out.println("ok " + test.getSimpleName() + " (" + n + " checks)"); }
}
