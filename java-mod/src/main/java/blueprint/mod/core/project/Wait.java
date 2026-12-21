package blueprint.mod.core.project;

/** What a job waits for while the world works for it. Times are in milliseconds of the real clock. */
public final class Wait {
	/** TIME: until then (a furnace). DAY: light outside. HAVE: n of an item in the bag or a chest (a delivery). RIPE: the crops in an area. MONEY: a balance of n. */
	public enum Type { TIME, DAY, HAVE, RIPE, MONEY }
	public Type type = Type.TIME;
	/** The item, or the area "x y z/x y z". */
	public String what = "";
	public double n;
	/** Not worth looking before this. */
	public long until;
	/** Given up after this. 0: when it has taken much too long. */
	public long latest;
	/** For the player: "the furnace", "the wheat". */
	public String name = "";

	public static Wait of(Type type, String what, double n, long until, long latest, String name) {
		Wait w = new Wait();
		w.type = type;
		w.what = what;
		w.n = n;
		w.until = until;
		w.latest = latest;
		w.name = name;
		return w;
	}
	public static Wait time(long until, String name) { return of(Type.TIME, "", 0, until, 0, name); }

	/** TRUE: go on. FALSE: not yet. A crop that cannot be seen from here counts as ripe when its time has come: somebody has to go and look. */
	public boolean over(World w) {
		if (type == null) return true;
		return switch (type) {
			case TIME -> w.at() >= until;
			case DAY -> !w.dark();
			case HAVE -> w.stock(null, what) >= n;
			case RIPE -> { Boolean ripe = w.ripe(what); yield ripe == null ? w.at() >= until : ripe; }
			case MONEY -> w.balance() >= n;
		};
	}
	public boolean late(World w) { return latest > 0 && w.at() > latest; }
	public String text(World w) {
		long s = Math.max(0, (until - w.at() + 999) / 1000);
		String rest = s == 0 ? "" : ", about " + span(s);
		String what = name == null || name.isEmpty() ? String.valueOf(type).toLowerCase(java.util.Locale.ROOT) : name;
		return "waits for " + what + rest;
	}
	public static String span(double seconds) {
		long s = Math.round(seconds);
		if (s < 90) return s + " s";
		if (s < 5400) return Math.round(s / 60.0) + " min";
		return s / 3600 + " h " + s % 3600 / 60 + " min";
	}
}
