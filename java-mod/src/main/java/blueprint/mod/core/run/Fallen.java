package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * What lies where the character died, and whether to go back for it. Dropped things last five minutes, and only the time counts in which the place is loaded.
 * All in seconds of work: what it would take to have the things again, against the way, the danger there and what is carried now.
 */
public final class Fallen {
	/** Ticks a dropped item lasts. */
	public static final int LIFE = 6000;
	/** One trip that did not get there may be repeated once. */
	static final int TRIPS = 2;
	/** Blocks round a place within which it is loaded: the clock runs again from here on. */
	static final double NEAR = 160;
	/** Seconds: an enchantment, a thing nobody knows how to get, looking about and picking up at the place, and starting anew after another death. */
	static final double ENCHANTED = 600, DEAR = 3600, PICKING = 20, AGAIN = 60;
	public enum Do { GO, GO_AFTER_PREPARING, LEAVE }
	/** left: from 0, broken, to 1, new. */
	public record Piece(String id, int n, double left, int enchantments) {}
	/**
	 * What is known when it is decided. blocks: to the place. pace: blocks per second. loaded: the place is, now. reach: how far health, food and light let it go now.
	 * danger: what is remembered of the place, 0 to 10. guard, ready: armour and weapon from 0 to 1, now and after preparing; preparing: seconds that takes, NaN when there is nothing to prepare with. carries: seconds of work in what it has on it.
	 */
	public record Here(String world, double blocks, double pace, boolean loaded, boolean dark, double reach, double danger, double guard, double ready, double preparing, double carries) {}
	public record Choice(Do what, String why) {}

	public final String world, cause;
	public final Cell at;
	private final List<Piece> rest;
	private int ticks, deaths = 1, trips;

	/** cause: "lava", "void" or "fire" when the things are gone with the character, else what did it, or "". */
	public Fallen(String world, Cell at, String cause, List<Piece> lost) {
		this.world = world;
		this.at = at;
		this.cause = cause == null ? "" : cause;
		rest = new ArrayList<>(lost);
	}

	/** What the character has on it, looked at again and again while it works: at the moment of death it is too late to look. */
	public static final class Carried {
		private List<Piece> last = List.of();
		private Cell at;
		private String world = "";
		private long seen, empty = -1;
		public void see(long tick, String world, Cell at, List<Piece> now) {
			if (now.isEmpty() && !last.isEmpty()) { // the bag may be empty a moment before the death is known
				if (empty < 0) empty = tick;
				if (tick - empty < 20) return;
			}
			empty = -1;
			last = List.copyOf(now);
			this.world = world;
			this.at = at;
			seen = tick;
		}
		/** Null: nothing was carried, or nobody looked just before. */
		public Fallen died(long tick, String cause) {
			List<Piece> l = tick - seen > 40 ? List.of() : last;
			last = List.of();
			empty = -1;
			return l.isEmpty() ? null : new Fallen(world, at, cause, l);
		}
	}

	/** Died once more before the first things were fetched. Both may be null. Things that lie together stay together, else the better ones are what counts. */
	public static Fallen again(Fallen old, Fallen now) {
		if (old == null || old.over() != null) return now;
		old.deaths++;
		if (now == null || now.over() != null) return old;
		boolean together = now.world.equals(old.world) && now.at.far(old.at) <= 8;
		if (together) { old.rest.addAll(now.rest); return old; }
		if (old.rough() >= now.rough()) return old;
		now.deaths = old.deaths;
		return now;
	}
	private double rough() { double v = 0; for (Piece p : rest) v += p.enchantments * 100 + (p.n == 1 ? 50 * p.left : p.n); return v; }

	/** Every tick, dead or alive. */
	public void tick(boolean loaded) { if (loaded) ticks++; }
	public int left() { return Math.max(0, LIFE - ticks); }
	public boolean wants(String id) { return rest.stream().anyMatch(p -> p.id.equals(id)); }
	public Set<String> ids() { Set<String> s = new TreeSet<>(); for (Piece p : rest) s.add(p.id); return s; }
	public int missing() { return rest.stream().mapToInt(Piece::n).sum(); }
	/** So many of it are in the bag again, or were never lost. */
	public void found(String id, int n) {
		for (var i = rest.listIterator(); i.hasNext() && n > 0; ) {
			Piece p = i.next();
			if (!p.id.equals(id)) continue;
			int k = Math.min(n, p.n);
			n -= k;
			if (k == p.n) i.remove();
			else i.set(new Piece(p.id, p.n - k, p.left, p.enchantments));
		}
	}
	/** Why there is nothing to go for any more, or null. */
	public String over() {
		if (rest.isEmpty()) return "nothing of it is missing";
		if (Set.of("lava", "void", "fire").contains(cause)) return "gone in " + (cause.equals("void") ? "the void" : cause);
		return left() == 0 ? "the five minutes are over" : null;
	}
	/** On the way: is it still in time from here? Why not, or null. first: seconds before it sets off. */
	public String late(double blocks, double pace, boolean loaded, double first) {
		String no = over();
		if (no != null) return no;
		double way = blocks / Math.max(.1, pace), counted = (loaded ? first + way : Math.min(way, NEAR / Math.max(.1, pace)));
		return counted * 20 <= left() ? null : String.format(Locale.ROOT, "%d s left, the way takes %.0f s", left() / 20, first + way);
	}
	/** Another trip begins. */
	public void trip() { trips++; }
	/** May it be tried once more later? */
	public boolean more() { return trips < TRIPS && over() == null; }

	/** each: seconds to get one of a thing again. */
	public static double worth(Collection<Piece> l, ToDoubleFunction<String> each) {
		double v = 0;
		for (Piece p : l) {
			double one = each.applyAsDouble(p.id);
			v += (Double.isFinite(one) ? Math.clamp(one, 0, DEAR) : DEAR) * p.n * Math.clamp(p.left, 0, 1) + p.enchantments * ENCHANTED * p.n;
		}
		return v;
	}
	public double worth(ToDoubleFunction<String> each) { return worth(rest, each); }
	/** The chance to die there again. */
	double risk(Here h, double guard) {
		double r = .05 + (cause.isEmpty() ? .05 : .25) + (h.dark ? .2 : 0) + Math.min(.3, Math.max(0, h.danger) * .03) + .15 * (deaths - 1);
		return Math.clamp(r * (1 - .6 * Math.clamp(guard, 0, 1)), .02, .9);
	}

	public Choice decide(Here h, ToDoubleFunction<String> each) {
		String no = !world.equals(h.world) ? "it lies in another world" : trips >= TRIPS ? "tried " + trips + " times" : over();
		if (no != null) return new Choice(Do.LEAVE, no);
		double gain = worth(each);
		List<Score.Option> l = new ArrayList<>();
		l.add(new Score.Option(Do.LEAVE.name(), 0, 0, 0, 1, 0));
		no = h.reach < h.blocks ? String.format(Locale.ROOT, "%.0f blocks away, %.0f are safe now", h.blocks, h.reach) : late(h.blocks, h.pace, h.loaded, 0);
		if (no == null) l.add(trip(Do.GO, h, 0, h.guard, gain));
		if (Double.isFinite(h.preparing) && late(h.blocks, h.pace, h.loaded, h.preparing) == null) l.add(trip(Do.GO_AFTER_PREPARING, h, h.preparing, h.ready, gain));
		if (l.size() == 1) return new Choice(Do.LEAVE, no);
		Score.Rated best = Score.rank(l, 3600).getFirst(); // the unit is a second of work
		if (!best.option().id().equals(Do.LEAVE.name())) return new Choice(Do.valueOf(best.option().id()), best.why());
		return new Choice(Do.LEAVE, String.format(Locale.ROOT, "not worth it: %.0f s of work lie there, %.0f blocks away, %.0f%% danger", gain, h.blocks, 100 * risk(h, h.guard)));
	}
	private Score.Option trip(Do what, Here h, double first, double guard, double gain) {
		double way = h.blocks / Math.max(.1, h.pace), there = cause.endsWith("creeper") ? .8 : .95; // the blast takes some with it
		return new Score.Option(what.name(), gain, 0, first + 2 * way + PICKING, (1 - risk(h, guard)) * there, h.carries + AGAIN);
	}
}
