package blueprint.mod.core.market;

import java.util.Locale;

/** After how many hours a farm has brought in what it cost. Only what was measured counts: what comes out, what was really sold and for how much. */
public final class Payback {
	/**
	 * hours: from the moment it stands until it has paid for itself; infinite when it earns nothing, NaN when not known. perHour: money it brings in an hour, standing still included. known: false when something was never measured.
	 * least, most: between these the hours lie by all that was seen.
	 */
	public record Result(double hours, double perHour, boolean known, double least, double most) {
		public String text() {
			if (!known) return "when it has paid for itself is not known";
			if (Double.isInfinite(hours)) return "it never pays for itself: nothing is earned after fees";
			String s = "it has paid for itself after about " + time(hours) + ", " + String.format(Locale.ROOT, "%,.0f", perHour) + " an hour";
			return Math.abs(most - least) < .1 * hours ? s : s + " (" + time(least) + (Double.isInfinite(most) ? " or far more)" : " to " + time(most) + ")");
		}
		private static String time(double h) { return h < 1 ? Math.max(1, Math.round(h * 60)) + " min" : h < 48 ? String.format(Locale.ROOT, "%.1f h", h) : String.format(Locale.ROOT, "%.0f days", h / 24); }
	}
	public static final Result UNKNOWN = new Result(Double.NaN, Double.NaN, false, Double.NaN, Double.NaN);
	/** So few sales say nothing yet. */
	private static final int SALES = 3;
	private Payback() {}

	/** cost: money for its material. unitsPerHour: while it runs. netEach: for one piece after fees. uptime: 0 to 1, the part of the time it runs. hourValue: what an hour of the character's time is worth, 0 or NaN when not known; then only the money counts. */
	public static Result of(double cost, double buildSeconds, double unitsPerHour, double netEach, double uptime, double hourValue) {
		if (!(cost >= 0) || Double.isInfinite(cost) || !(unitsPerHour > 0) || Double.isInfinite(unitsPerHour) || !Double.isFinite(netEach) || Double.isNaN(uptime)) return UNKNOWN;
		double per = unitsPerHour * Math.clamp(uptime, 0, 1) * netEach;
		boolean time = hourValue > 0 && Double.isFinite(hourValue);
		if (time && (Double.isNaN(buildSeconds) || Double.isInfinite(buildSeconds))) return UNKNOWN;
		double all = cost + (time ? Math.max(0, buildSeconds) / 3600 * hourValue : 0), h = per > 0 ? all / per : Double.POSITIVE_INFINITY;
		return new Result(h, per, true, h, h);
	}

	/**
	 * What is known about a farm that stands. perHour: measured, seconds: for how long. sold: pieces an hour really sold, each: money for one after fees, sales: how many sales that rests on.
	 * room: items that fit into its storage, 0 when not known. away: hours between two visits.
	 */
	public record Seen(double cost, double buildSeconds, double perHour, double seconds, double sold, double each, int sales, double room, double away, double hourValue) {}
	/** The guess goes by what was really sold: what lies in the chest has paid for nothing. At best all is sold that comes out until the storage is full. */
	public static Result of(Seen s) {
		if (s.sales < SALES || !(s.perHour > 0) || !(s.sold > 0)) return UNKNOWN;
		double real = Math.min(1, s.sold / s.perHour), full = s.room > 0 && s.away > 0 ? Math.min(1, s.room / (s.perHour * s.away)) : 1;
		Result r = of(s.cost, s.buildSeconds, s.perHour, s.each, real, s.hourValue);
		if (!r.known || Double.isInfinite(r.hours)) return r;
		double pieces = s.perHour * Math.max(0, s.seconds) / 3600, off = pieces > 0 ? Math.min(.9, 1 / Math.sqrt(pieces)) : .9, doubt = Math.min(.9, 1 / Math.sqrt(s.sales));
		double up = Math.max(1, Math.max(real, full) / real);
		return new Result(r.hours, r.perHour, true, r.hours / (up * (1 + off)), r.hours / (1 - doubt));
	}
}
