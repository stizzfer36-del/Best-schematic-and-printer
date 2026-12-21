package blueprint.mod.core.project;

import blueprint.mod.core.Cell;
import blueprint.mod.core.project.Work.State;
import java.util.*;

/**
 * Is a build really delivered? Not when its last block is placed, but when nothing is missing, what the work left behind is gone, one can walk in and out unharmed,
 * and a farm was seen to give something. Says for each point how it stands and what to do about it, and makes the jobs for what can still be done, once for each build.
 */
public final class Finish {
	private Finish() {}

	// ---- the way in and out ----
	/** A cell as far as walking goes. DOOR: opens by hand. LOCK: an iron one. WALL: too high to step on (fences). HURTS: fire, cactus, magma and the like. */
	public enum What { FREE, DOOR, LOCK, CLIMB, WATER, FLOOR, WALL, LAVA, HURTS, UNSEEN }
	public interface Ground {
		What at(int x, int y, int z);
		/** No lamp reaches this cell and monsters could stand on what is below it. */
		boolean dark(int x, int y, int z);
	}
	/** IN: one gets in, but only by a jump down that nobody gets back up. FREE: there is nothing in it to get at. UNKNOWN: too little was seen to say. */
	public enum Reach { BOTH, IN, NONE, FREE, UNKNOWN }
	/** goals, got: the chests or doors that matter, and how many of them can be got at. first: one that cannot. lava, falls, dark: places on the ways to them that have no safer way round. locks: iron doors passed. */
	public record Way(Reach reach, int goals, int got, Cell first, int lava, int falls, int dark, int locks, Cell danger) {
		public static final Way UNKNOWN = new Way(Reach.UNKNOWN, 0, 0, null, 0, 0, 0, 0, null);
	}
	/** So deep a fall costs one and a half hearts or more. */
	static final int FALL = 6;
	/** Blocks looked at around the build, and cells one can stand in at most. */
	static final int AROUND = 4, MOST = 60_000;
	private static final int LAVA = 1, DEEP = 2, DARK = 4;
	private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

	/** lo, hi: the box of the build. goals: what has to be got at; empty when any place in it will do. from: where the character stands. breathe: called often. */
	public static Way way(Ground g, Cell lo, Cell hi, Collection<Cell> goals, Cell from, Runnable breathe) { return new Walk(g, lo, hi, breathe).way(goals, from); }

	private static final class Walk {
		final Ground g;
		final Cell lo, hi;
		final Runnable breathe;
		final Map<Cell, What> seen = new HashMap<>();
		final Map<Cell, Integer> risks = new HashMap<>();
		boolean whole = true;
		int looked;
		Walk(Ground g, Cell lo, Cell hi, Runnable breathe) {
			this.g = g;
			this.lo = lo;
			this.hi = hi;
			this.breathe = breathe;
		}
		boolean near(int x, int y, int z) { return x >= lo.x() - AROUND && x <= hi.x() + AROUND && z >= lo.z() - AROUND && z <= hi.z() + AROUND && y >= lo.y() - AROUND && y <= hi.y() + AROUND; }
		boolean inside(Cell c) { return c.x() >= lo.x() && c.x() <= hi.x() && c.z() >= lo.z() && c.z() <= hi.z() && c.y() >= lo.y() && c.y() <= hi.y() + 1; }
		What at(Cell c) {
			if ((++looked & 255) == 0) breathe.run(); // also for what is known already: a large build is walked through several times
			What had = seen.get(c);
			if (had != null) return had;
			What w = g.at(c.x(), c.y(), c.z());
			if (w == What.UNSEEN) whole = false;
			seen.put(c, w);
			return w;
		}
		boolean body(Cell c) {
			What w = at(c);
			return w == What.FREE || w == What.DOOR || w == What.LOCK || w == What.CLIMB || w == What.WATER;
		}
		boolean carries(Cell c) { return at(c) == What.CLIMB || at(c) == What.WATER; }
		boolean stand(Cell c) { return near(c.x(), c.y(), c.z()) && body(c) && body(c.plus(0, 1, 0)) && (carries(c) || at(c.plus(0, -1, 0)) == What.FLOOR); }
		/** Where one step from here leads. drop: how many blocks down is still a step. */
		List<Cell> steps(Cell c, int drop) {
			List<Cell> l = new ArrayList<>();
			Cell up = c.plus(0, 1, 0), down = c.plus(0, -1, 0);
			for (int[] d : SIDES) {
				Cell n = c.plus(d[0], 0, d[1]);
				if (body(n) && body(n.plus(0, 1, 0))) {
					for (int k = 0; k <= drop; k++) {
						Cell q = n.plus(0, -k, 0);
						if (!body(q)) break;
						if (stand(q)) {
							l.add(q);
							break;
						}
					}
				} else if (at(n) == What.FLOOR && stand(n.plus(0, 1, 0)) && body(c.plus(0, 2, 0))) l.add(n.plus(0, 1, 0));
			}
			if (carries(c) && carries(up) && stand(up)) l.add(up);
			if (carries(down) && stand(down)) l.add(down);
			return l;
		}
		/** Everything that can be walked to, with the cell before it. careful: only where nothing threatens. */
		Map<Cell, Cell> flood(Cell from, int drop, boolean careful) {
			Map<Cell, Cell> before = new HashMap<>();
			Deque<Cell> todo = new ArrayDeque<>();
			before.put(from, from);
			todo.add(from);
			while (!todo.isEmpty()) {
				if (before.size() >= MOST) {
					whole = false;
					break;
				}
				Cell c = todo.poll();
				for (Cell n : steps(c, drop)) {
					if (before.containsKey(n) || careful && risk(n) != 0) continue;
					before.put(n, c);
					todo.add(n);
				}
			}
			return before;
		}
		int risk(Cell c) {
			Integer had = risks.get(c);
			if (had != null) return had;
			int r = inside(c) && !carries(c) && g.dark(c.x(), c.y(), c.z()) ? DARK : 0;
			for (int[] d : SIDES) {
				Cell n = c.plus(d[0], 0, d[1]);
				if (at(n) == What.LAVA || at(n.plus(0, 1, 0)) == What.LAVA) r |= LAVA;
				if (at(n) != What.FREE || at(n.plus(0, 1, 0)) != What.FREE) continue;
				int deep = 0;
				Cell q = n.plus(0, -1, 0);
				while (at(q) == What.FREE && deep < 64) {
					deep++;
					q = q.plus(0, -1, 0);
				}
				if (at(q) == What.LAVA) r |= LAVA;
				else if (deep >= FALL && at(q) != What.WATER && at(q) != What.UNSEEN) r |= DEEP;
			}
			risks.put(c, r);
			return r;
		}
		/** The place to stand from which this can be used: a hand reaches a little way through open air, never through a wall. Null: none. */
		Cell reaches(Cell goal, Map<Cell, Cell> ways) {
			if (ways.containsKey(goal)) return goal;
			Set<Cell> had = new HashSet<>(Set.of(goal));
			List<Cell> edge = List.of(goal);
			for (int far = 0; far < 3; far++) {
				List<Cell> next = new ArrayList<>();
				for (Cell c : edge) for (Cell n : List.of(c.plus(1, 0, 0), c.plus(-1, 0, 0), c.plus(0, 0, 1), c.plus(0, 0, -1), c.plus(0, 1, 0), c.plus(0, -1, 0))) {
					if (!had.add(n) || !body(n)) continue;
					if (ways.containsKey(n)) return n;
					Cell feet = n.plus(0, -1, 0);
					if (ways.containsKey(feet)) return feet;
					next.add(n);
				}
				edge = next;
			}
			return null;
		}
		/** Outside of the build: where the character stands, or else the largest piece of ground around it. */
		Map<Cell, Cell> outside(Cell from) {
			if (from != null && stand(from) && !inside(from)) return flood(from, 1, false);
			Map<Cell, Cell> best = Map.of();
			Set<Cell> had = new HashSet<>();
			for (int x = lo.x() - 3; x <= hi.x() + 3; x++) for (int z = lo.z() - 3; z <= hi.z() + 3; z++) {
				if (x > lo.x() - 3 && x < hi.x() + 3 && z > lo.z() - 3 && z < hi.z() + 3) continue;
				for (int y = hi.y() + AROUND; y >= lo.y() - AROUND; y--) {
					Cell c = new Cell(x, y, z);
					if (had.contains(c) || !stand(c)) continue;
					Map<Cell, Cell> f = flood(c, 1, false);
					had.addAll(f.keySet());
					if (f.size() > best.size()) best = f;
					if (had.size() >= MOST) return best;
				}
			}
			return best;
		}
		Way way(Collection<Cell> goals, Cell from) {
			Map<Cell, Cell> ways = outside(from);
			if (ways.isEmpty()) return Way.UNKNOWN;
			Cell start = ways.entrySet().stream().filter(e -> e.getKey().equals(e.getValue())).findFirst().orElseThrow().getKey();
			if (goals.isEmpty()) {
				Cell in = ways.keySet().stream().filter(this::inside).min(Comparator.naturalOrder()).orElse(null);
				return new Way(in == null ? Reach.FREE : Reach.BOTH, 0, 0, null, 0, 0, 0, 0, null);
			}
			List<Cell> all = new ArrayList<>(new TreeSet<>(goals)), got = new ArrayList<>();
			Cell first = null;
			for (Cell c : all) {
				if (reaches(c, ways) != null) got.add(c);
				else if (first == null) first = c;
			}
			if (got.isEmpty()) {
				Map<Cell, Cell> jumps = flood(start, 3, false);
				for (Cell c : all) if (reaches(c, jumps) != null) return new Way(Reach.IN, all.size(), 0, c, 0, 0, 0, 0, null);
				return new Way(whole ? Reach.NONE : Reach.UNKNOWN, all.size(), 0, first, 0, 0, 0, 0, null);
			}
			Map<Cell, Cell> safe = flood(start, 1, true);
			Set<Cell> walked = new HashSet<>();
			int lava = 0, falls = 0, dark = 0, locks = 0;
			Cell danger = null;
			for (Cell c : got) {
				boolean calm = reaches(c, safe) != null;
				Map<Cell, Cell> by = calm ? safe : ways;
				for (Cell at = reaches(c, by); walked.add(at); at = by.get(at)) {
					if (at(at) == What.LOCK) locks++;
					int r = calm ? 0 : risk(at);
					if ((r & LAVA) != 0) lava++;
					if ((r & DEEP) != 0) falls++;
					if ((r & DARK) != 0) dark++;
					if (danger == null && r != 0 || (r & LAVA) != 0 && lava == 1) danger = at;
				}
			}
			return new Way(Reach.BOTH, all.size(), got.size(), first, lava, falls, dark, locks, danger);
		}
	}

	// ---- the farm ----
	/** NONE: no farm and no machine. OFF: the player does not want them tried out. NOT_YET: nobody could try it. NOT_JUDGED: it was looked at, and nothing can be said (every duper: built to design). */
	public enum Tried { NONE, WORKS, NOTHING, NOT_JUDGED, NOT_YET, OFF }
	private static final Set<String> TRIES = Set.of("COMMISSION", "PARTS");
	/** The last try of this blueprint in this project. Null: there was none. */
	static Work tryOf(Project p, String spot) {
		Work last = null;
		for (Work w : p.works) if (TRIES.contains(w.kind) && w.what.equals(spot) && w.over()) last = w;
		return last;
	}
	/** farm: there is something to try out in it. on: the player wants that. */
	public static Tried tried(Project p, Work finish, boolean farm, boolean on) {
		if (!farm) return Tried.NONE;
		Work w = tryOf(p, finish.what);
		if (w == null) return on ? Tried.NOT_YET : Tried.OFF;
		if (w.reason.contains("cannot judge") || w.reason.contains(blueprint.mod.core.machine.Dupers.SAYS)) return Tried.NOT_JUDGED;
		if (w.state == State.DONE) return Tried.WORKS;
		for (String s : List.of("gives nothing", "not built right", "does not move as designed")) if (w.reason.contains(s)) return Tried.NOTHING;
		return Tried.NOT_YET; // it did not come to a try: no way there, stopped, died
	}
	public static String said(Project p, Work finish) {
		Work w = tryOf(p, finish.what);
		return w == null ? "" : w.reason;
	}

	// ---- the checklist ----
	/** OK. NOTE: the player should know, but the build is finished with it. OPEN: with this it is not finished. */
	public enum Stands { OK, NOTE, OPEN }
	public enum Todo { NOTHING, REPAIR, CLEAN, TRY }
	/** advice: what to do about it, or empty. todo: what the mod itself can do about it. */
	public record Point(String what, Stands stands, String says, String advice, Todo todo) {}
	/**
	 * wrong: blocks that are missing or not as designed. left: what is not as designed for good, why and how often. unseen: too far away to compare. scaffolds: own temporary blocks that still stand.
	 * blocking: own tables and furnaces where the design wants air. going: others that the player wants taken along. staying: those that stay. farm: what the try said.
	 * spent: what was paid for it in the player's words, or empty. unsettled: a purchase is still open.
	 */
	public record Facts(int wrong, Map<String, Integer> left, int unseen, int scaffolds, int blocking, int going, int staying, Way way, Tried tried, String farm, String spent, boolean unsettled) {}
	public record Report(List<Point> points) {
		public boolean done() { return points.stream().noneMatch(p -> p.stands == Stands.OPEN); }
		public Set<Todo> todo() {
			Set<Todo> s = EnumSet.noneOf(Todo.class);
			for (Point p : points) if (p.todo != Todo.NOTHING) s.add(p.todo);
			return s;
		}
		/** What is open first, then what there is to know, then what is fine and worth saying. */
		public String text() {
			StringJoiner open = new StringJoiner("; "), note = new StringJoiner("; "), fine = new StringJoiner(", ");
			for (Point p : points) {
				if (p.stands == Stands.OK) {
					if (!p.says.isEmpty()) fine.add(p.says);
					continue;
				}
				(p.stands == Stands.OPEN ? open : note).add(p.says + (p.advice.isEmpty() ? "" : " (" + p.advice + ")"));
			}
			String s = done() ? "finished" : "not finished: " + open;
			if (fine.length() > 0) s += (done() ? ": " : ". Fine: ") + fine;
			return note.length() > 0 ? s + ". To know: " + note : s;
		}
	}

	public static Report judge(Facts f) {
		List<Point> l = new ArrayList<>();
		if (f.wrong > 0) l.add(new Point("blocks", Stands.OPEN, f.wrong + " blocks are missing or wrong", "Repair", Todo.REPAIR));
		else if (f.unseen > 0) l.add(new Point("blocks", Stands.NOTE, f.unseen + " blocks were too far away to compare", "walk there and compare", Todo.NOTHING));
		else l.add(new Point("blocks", Stands.OK, "nothing is missing", "", Todo.NOTHING));
		if (!f.left.isEmpty()) {
			StringJoiner s = new StringJoiner(", ");
			f.left.forEach((why, n) -> s.add(n + " x " + why));
			l.add(new Point("left", Stands.NOTE, "left as it is: " + s, "", Todo.NOTHING));
		}
		if (f.scaffolds > 0) l.add(new Point("scaffold", Stands.OPEN, f.scaffolds + " temporary blocks still stand", "take the dirt away", Todo.CLEAN));
		if (f.blocking > 0) l.add(new Point("stations", Stands.OPEN, f.blocking + " own tables or furnaces stand in it", "take them out", Todo.CLEAN));
		if (f.going > 0) l.add(new Point("stations", Stands.NOTE, f.going + " own tables or furnaces are still there", "take them along", Todo.CLEAN));
		if (f.staying > 0) l.add(new Point("stations", Stands.OK, f.staying + " own tables or furnaces stay beside it", "", Todo.NOTHING));
		way(l, f.way);
		farm(l, f);
		if (f.unsettled) l.add(new Point("money", Stands.NOTE, "it is not certain yet what the last purchase cost", "look at the balance", Todo.NOTHING));
		else if (!f.spent.isEmpty()) l.add(new Point("money", Stands.OK, f.spent, "", Todo.NOTHING));
		return new Report(l);
	}
	private static void way(List<Point> l, Way w) {
		String where = w.first == null ? "" : ", the first at " + w.first;
		switch (w.reach) {
			case NONE -> l.add(new Point("way", Stands.OPEN, "no way to walk to any of its " + w.goals + " chests or doors" + where, "make a way in: a gap, a door or stairs", Todo.NOTHING));
			case IN -> l.add(new Point("way", Stands.OPEN, "one gets in only by a jump down and not out again" + where, "put a ladder or stairs there", Todo.NOTHING));
			case UNKNOWN -> l.add(new Point("way", Stands.NOTE, "it could not be seen whether one gets in and out", "walk in once", Todo.NOTHING));
			case FREE -> l.add(new Point("way", Stands.OK, "nothing in it has to be got at", "", Todo.NOTHING));
			case BOTH -> {
				if (w.got == w.goals) l.add(new Point("way", Stands.OK, w.goals == 0 ? "one can walk onto it" : "one can walk in and out", "", Todo.NOTHING));
				else l.add(new Point("way", Stands.NOTE, w.got + " of its " + w.goals + " chests or doors can be got at on foot" + where, "", Todo.NOTHING));
			}
		}
		String at = w.danger == null ? "" : ", see " + w.danger;
		if (w.lava > 0) l.add(new Point("lava", Stands.OPEN, "lava beside the way in" + at, "wall it off", Todo.NOTHING));
		if (w.falls > 0) l.add(new Point("fall", Stands.NOTE, "a deep drop beside the way in" + at, "put a rail there", Todo.NOTHING));
		if (w.dark > 0) l.add(new Point("dark", Stands.NOTE, w.dark + " blocks of the way in it have no light" + at, "monsters can appear there: put up a light, unless it is meant to be dark", Todo.NOTHING));
		if (w.locks > 0) l.add(new Point("lock", Stands.NOTE, "an iron door is on the way", "it needs its button or lever", Todo.NOTHING));
	}
	private static void farm(List<Point> l, Facts f) {
		String said = f.farm.isEmpty() ? "" : ": " + f.farm;
		switch (f.tried) {
			case NONE -> {}
			case WORKS -> l.add(new Point("farm", Stands.OK, "tried out" + said, "", Todo.NOTHING));
			case NOTHING -> l.add(new Point("farm", Stands.OPEN, "tried out" + said, "look there first", f.wrong > 0 ? Todo.TRY : Todo.NOTHING)); // after a repair it gets another chance
			case NOT_JUDGED -> l.add(new Point("farm", Stands.NOTE, "not judged" + said, "", Todo.NOTHING));
			case NOT_YET -> l.add(new Point("farm", Stands.NOTE, "not judged, it was not tried out yet" + said, "try it out", Todo.TRY));
			case OFF -> l.add(new Point("farm", Stands.NOTE, "not judged, trying out is switched off", "", Todo.NOTHING));
		}
	}

	// ---- its jobs in the project ----
	/** After this build, and after its try when it gets one: is it finished? Once for each build. Not for a bed of seeds that is harvested later, and not for a repair that this look itself asked for. */
	public static void plan(Project p, Work build) {
		List<Integer> l = Templates.spots(build);
		if (l.isEmpty() || l.getFirst() >= p.spots.size() || !build.from.isEmpty() || p.get("finish-" + build.id) != null) return;
		if (p.works.stream().anyMatch(w -> w.kind.equals("HARVEST") && w.after.contains(build.id))) return;
		Spot s = p.spots.get(l.getFirst());
		Work w = p.add("finish-" + build.id, "FINISH", "" + l.getFirst(), 0).label("Is " + s + " finished?").after(build.id).at(s.origin).outside().seconds(30).most(2);
		if (p.get("try-" + build.id) != null) w.ended("try-" + build.id);
	}
	/** What is still to be done about it, as jobs that run before it is looked at once more. Empty the second time, and when only the player can do something. farm: COMMISSION, PARTS or null. */
	public static List<Work> next(Project p, Work finish, Report r, String farm) {
		List<Work> l = new ArrayList<>();
		List<Integer> spots = Templates.spots(finish);
		if (finish.phase > 0 || spots.isEmpty() || spots.getFirst() >= p.spots.size()) return l;
		Spot s = p.spots.get(spots.getFirst());
		Set<Todo> todo = r.todo();
		Work build = finish.id.startsWith("finish-") ? p.get(finish.id.substring(7)) : null;
		if (todo.contains(Todo.REPAIR) && (build == null || !build.repair)) { // a repair that did not help is not done twice
			l.add(new Work("stage", "STAGE", finish.what, 0).label("Supplies to repair " + s).recheck().seconds(60));
			l.add(new Work("repair", "BUILD", finish.what, 0).label("Repair " + s).after("stage").at(s.origin).outside().repair(false).seconds(60).most(2));
		}
		if (todo.contains(Todo.CLEAN)) l.add(new Work("clean", "CLEAN", finish.what, 0).label("Clear up at " + s).at(s.origin).outside().seconds(60).most(2));
		if (todo.contains(Todo.TRY) && farm != null) l.add(Templates.tryOut("try", spots.getFirst(), s, farm));
		String last = "";
		for (Work w : l) {
			w.optional(); // whatever becomes of them, the second look says how it stands
			w.ended(last);
			last = w.id;
		}
		return l;
	}
}
