package blueprint.mod.core.run;

import java.util.*;

/** The player's recording against the bot's log: how long between two blocks, how long the hands do nothing, how far the feet go for one block. */
public final class Compare {
	private Compare() {}
	/** Further apart than this two blocks do not belong to the same piece of work. */
	static final int CHAIN = 100;
	/** NaN: the file does not say. breaks, places: seen in the world. gap: median ticks from one block to the next of the same work. turn: median ticks from a finished block to the next strike or click. idle, turning: share of all ticks. walked: blocks on foot per block of work. perMinute: blocks of work a minute, pauses left out. */
	public record Side(String name, int breaks, int places, double gapBreak, double gapPlace, double turn, double idle, double turning, double walked, double perMinute) {}
	public record Line(String what, double player, double bot, String unit, String note) {}

	private static double median(List<Double> l) {
		if (l.isEmpty()) return Double.NaN;
		List<Double> s = new ArrayList<>(l);
		Collections.sort(s);
		int n = s.size();
		return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
	}
	public static Side side(Trace t) {
		List<Double> broke = new ArrayList<>(), put = new ArrayList<>(), turn = new ArrayList<>();
		int breaks = 0, places = 0;
		long worked = 0;
		Trace.Mark last = null, done = null;
		for (Trace.Mark m : t.marks) {
			boolean work = m.kind() == Trace.Kind.BREAK || m.kind() == Trace.Kind.PLACE;
			if (!work) {
				if (done != null && m.part() == done.part() && m.tick() > done.tick() && m.tick() - done.tick() <= CHAIN) turn.add((double) (m.tick() - done.tick()));
				done = null; // only the first strike or click after it
				continue;
			}
			if (m.kind() == Trace.Kind.BREAK) breaks++; else places++;
			if (last != null && last.part() == m.part() && m.tick() - last.tick() <= CHAIN) {
				long d = m.tick() - last.tick();
				worked += d;
				if (last.kind() == m.kind() && d > 0) (m.kind() == Trace.Kind.BREAK ? broke : put).add((double) d);
			} else worked += 20; // the first one of a piece of work
			last = m;
			done = m;
		}
		int n = breaks + places;
		Trace.Pace p = t.pace;
		boolean paced = p != null && p.ticks() > 0;
		return new Side(t.name, breaks, places, median(broke), median(put), median(turn), paced ? (double) p.idle() / p.ticks() : Double.NaN, paced ? (double) p.turned() / p.ticks() : Double.NaN,
			paced && n > 0 ? p.blocks() / n : Double.NaN, n > 0 && worked > 0 ? n * 1200.0 / worked : Double.NaN);
	}
	/** Only what both have; the rest is named as not recorded. Different blocks take different times: a note says so when the two did not work on the same ones. */
	public static List<Line> lines(Trace player, Trace bot) {
		Side a = side(player), b = side(bot);
		List<Line> l = new ArrayList<>();
		String other = same(player, bot) < .5 ? "different blocks: breaking times are not comparable" : "";
		add(l, "ticks from block to block, breaking", a.gapBreak, b.gapBreak, "ticks", other);
		add(l, "ticks from block to block, placing", a.gapPlace, b.gapPlace, "ticks", "");
		add(l, "ticks from a finished block to the next click", a.turn, b.turn, "ticks", "");
		add(l, "share of the time with nothing happening", a.idle, b.idle, "", "");
		add(l, "share of the time the view turns", a.turning, b.turning, "", "");
		add(l, "blocks walked per block of work", a.walked, b.walked, "blocks", "");
		add(l, "blocks of work a minute", a.perMinute, b.perMinute, "a minute", other);
		return l;
	}
	private static void add(List<Line> l, String what, double a, double b, String unit, String note) {
		String no = Double.isNaN(a) && Double.isNaN(b) ? "not recorded" : Double.isNaN(a) ? "not in the recording" : Double.isNaN(b) ? "not in the bot's log" : note;
		l.add(new Line(what, a, b, unit, no));
	}
	/** How much of the player's work was on kinds of block the bot worked on too. */
	private static double same(Trace a, Trace b) {
		Set<String> kinds = new HashSet<>();
		for (Trace.Mark m : b.marks) if (m.kind() == Trace.Kind.BREAK) kinds.add(m.what());
		int n = 0, in = 0;
		for (Trace.Mark m : a.marks) if (m.kind() == Trace.Kind.BREAK) { n++; if (kinds.contains(m.what())) in++; }
		return n == 0 ? 0 : (double) in / n;
	}
	/** Readable, one line each. */
	public static List<String> text(List<Line> l) {
		List<String> out = new ArrayList<>();
		for (Line x : l) {
			String a = Double.isNaN(x.player) ? "-" : String.format(Locale.ROOT, "%.2f", x.player), b = Double.isNaN(x.bot) ? "-" : String.format(Locale.ROOT, "%.2f", x.bot);
			out.add(x.what + ": you " + a + ", bot " + b + (x.unit.isEmpty() ? "" : " " + x.unit) + (x.note.isEmpty() ? "" : " (" + x.note + ")"));
		}
		return out;
	}
}
