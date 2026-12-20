package blueprint.mod;

/** Two made-up groups as long as "Speed profile" and "Care" may get, only to check that the menu still fits with them. */
public final class LookGroups {
	private static int v = 5; private static boolean b;
	public static void add() {
		MenuScreen.more.add(m -> { var g = m.group("example group one"); for (int i = 0; i < 3; i++) g.row(m.slider(1, "example %s", 0, 10, 1, () -> v, n -> v = n), m.slider(1, "example %s", 0, 10, 1, () -> v, n -> v = n)); });
		MenuScreen.more.add(m -> { var g = m.group("example group two"); for (int i = 0; i < 2; i++) g.row(m.toggle(1, "example %s", () -> b, n -> b = n), m.toggle(1, "example %s", () -> b, n -> b = n)); });
	}
	public static void remove() { MenuScreen.more.clear(); }
}
