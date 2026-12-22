package blueprint.mod.core.project;

import blueprint.mod.core.Cell;
import blueprint.mod.core.project.Work.State;
import java.util.*;

/**
 * Which job comes next. The queue's order counts first; inside a project the job that opens the way for most others does, things that go on by themselves are
 * started early, and near and short jobs go before far and long ones. While everything in front waits, a later job may go ahead when it takes nothing from it.
 */
public final class Chooser {
	/** What the night does. SHELTER: jobs in the open come last then. WAIT: they wait for the day. ANY: no difference. */
	public enum Night { SHELTER, WAIT, ANY }
	/** Jobs that may go ahead of a waiting one: they stay near, and what they use is known. */
	static final Set<String> FLEXIBLE = Set.of("GATHER", "MINE", "CRAFT", "SMELT", "FOOD", "HARVEST", "STORE");
	public enum Can { RUN, WAITS, BLOCKED, NEVER }
	/** until: when to look again, 0 when only another job can change it. */
	public record Status(Can can, String why, long until) {}
	public record Dead(Project project, Work work, String why) {}
	/** work null: nothing can run now. waits: what for, in the player's words. dead: these will never run, with the reason; the caller gives them up and asks again. */
	public record Choice(Project project, Work work, String waits, long wake, List<Dead> dead) {}
	private Chooser() {}

	public static Status status(Project p, Work w, World g, Night night) {
		if (w.over()) return new Status(Can.NEVER, w.reason, 0);
		if (w.state == State.WAITING && w.wait != null) {
			if (w.wait.over(g)) return dark(w, g, night);
			if (w.wait.late(g)) return new Status(Can.NEVER, w.wait.name + " took too long", 0);
			return new Status(Can.WAITS, w.wait.text(g), Math.max(w.wait.until, g.at() + 2000));
		}
		if (w.tries >= w.most) return new Status(Can.NEVER, w.reason.isEmpty() ? "no tries left" : w.reason, 0);
		for (String s : w.after) {
			Work d = p.get(s);
			if (d == null) return new Status(Can.NEVER, Project.NEEDS + s + ", which is not there", 0);
			if (d.state == State.FAILED || d.state == State.SKIPPED && !d.optional) return new Status(Can.NEVER, Project.NEEDS + "\"" + d + "\", which failed", 0);
			if (!d.over()) return new Status(Can.BLOCKED, "after \"" + d + "\"", 0);
		}
		for (String s : w.ended) {
			Work d = p.get(s);
			if (d != null && !d.over()) return new Status(Can.BLOCKED, "after \"" + d + "\"", 0);
		}
		if (!p.plain && w.phase == 0) for (var e : w.needs.entrySet()) { // a task of the player's own queue gets its parts by itself, as it always did
			int miss = e.getValue() - g.stock(p, e.getKey());
			if (miss <= 0) continue;
			String what = miss + " " + plain(e.getKey());
			for (Work d : p.works) if (d != w && !d.over() && d.gives.containsKey(e.getKey()) && !p.behind(w).contains(d)) return new Status(Can.BLOCKED, "waits for " + what + " from \"" + d + "\"", 0);
			return new Status(Can.NEVER, "short of " + what, 0);
		}
		return dark(w, g, night);
	}
	private static Status dark(Work w, World g, Night night) {
		if (w.exposed && night == Night.WAIT && g.dark()) return new Status(Can.WAITS, "waits for the morning", g.at() + 5000);
		return new Status(Can.RUN, "", 0);
	}
	static String plain(String id) { return id.replace("minecraft:", "").replace('_', ' '); }

	/** The queue in its order, the most urgent first. */
	public static Choice choose(List<Project> queue, World g, Night night) {
		List<Dead> dead = new ArrayList<>();
		List<Project> before = new ArrayList<>();
		String waits = "";
		long wake = 0;
		for (Project p : queue) {
			if (p.over()) continue;
			List<Work> can = new ArrayList<>();
			List<Work> stuck = new ArrayList<>();
			boolean later = false;
			for (Work w : p.works) {
				if (w.over()) continue;
				Status s = status(p, w, g, night);
				Work burns = s.can == Can.RUN && w.kind.equals("SMELT") && w.phase == 0 ? burning(queue, w) : null;
				if (burns != null) s = new Status(Can.WAITS, "waits until the furnace is free", Math.max(burns.wait.until, g.at() + 1000));
				switch (s.can) {
					case RUN -> can.add(w);
					case NEVER -> dead.add(new Dead(p, w, s.why));
					case BLOCKED -> stuck.add(w);
					case WAITS -> {
						later = true;
						if (wake == 0 || s.until < wake) wake = s.until;
						if (waits.isEmpty()) waits = w + ": " + s.why;
					}
				}
			}
			if (!dead.isEmpty()) return new Choice(null, null, "", 0, dead);
			if (can.isEmpty() && !later) { // only jobs that wait for each other are left
				for (Work w : stuck) dead.add(new Dead(p, w, "waits for a job that waits for it"));
				return new Choice(null, null, "", 0, dead);
			}
			if (!before.isEmpty()) can.removeIf(w -> before.stream().anyMatch(q -> !free(w, q)));
			Work best = best(p, can, g);
			if (best != null) {
				for (Work w : can) if (w != best) w.passed++;
				return new Choice(p, best, "", 0, List.of());
			}
			before.add(p);
		}
		return new Choice(null, null, waits, wake, List.of());
	}
	/** Another job whose things are in the furnace: loading it now would throw them out. */
	private static Work burning(List<Project> queue, Work but) {
		for (Project p : queue) for (Work w : p.works) if (w != but && w.kind.equals("SMELT") && w.phase == 1 && w.state == State.WAITING && w.wait != null) return w;
		return null;
	}
	/** Is there something else to do while this job waits? Decides whether the player stays at the furnace. */
	public static boolean meanwhile(List<Project> queue, Project p, Work w, World g, Night night) {
		State was = w.state;
		Wait old = w.wait;
		int phase = w.phase;
		Map<Work, Integer> passed = new IdentityHashMap<>();
		for (Project q : queue) for (Work x : q.works) passed.put(x, x.passed);
		w.state = State.WAITING;
		w.wait = Wait.time(Long.MAX_VALUE, "");
		w.phase = 1;
		try {
			return choose(queue, g, night).work != null;
		} finally {
			w.state = was;
			w.wait = old;
			w.phase = phase;
			passed.forEach((x, n) -> x.passed = n);
		}
	}
	/** May this job go ahead of a project that waits? Only when it uses nothing that project still makes or needs. */
	static boolean free(Work w, Project q) {
		if (!FLEXIBLE.contains(w.kind)) return false;
		for (Work x : q.works) {
			if (x.over()) continue;
			for (String s : w.needs.keySet()) if (x.gives.containsKey(s) || x.needs.containsKey(s)) return false;
			for (String s : w.gives.keySet()) if (x.gives.containsKey(s)) return false; // both count the same item in the bag
		}
		return true;
	}
	private static Work best(Project p, List<Work> can, World g) {
		Work best = null;
		double top = Double.NEGATIVE_INFINITY;
		for (Work w : can) {
			double v = score(p, w, g);
			if (v > top) {
				top = v;
				best = w;
			}
		}
		return best;
	}
	/** Being passed over adds up, so that nothing waits for ever. */
	static double score(Project p, Work w, World g) {
		double v = 5 * p.behind(w).size() + 3 * w.passed;
		if (w.alone > 0) v += 40;
		if (w.state == State.WAITING && (w.phase > 0 || w.tries == 0)) v += 30; // what is ready is fetched: the furnace is free again
		else if (w.tries > 0) v -= 10 * w.tries; // it went wrong just now: anything else that can be done comes first
		v -= Math.min(30, w.seconds / 60);
		if (!w.place.isEmpty() && g.feet() != null) v -= Math.min(30, centre(w.place).far(g.feet()) / 8);
		if (w.exposed && g.dark()) v -= 100;
		return v;
	}
	/** The middle of "x y z" or "x y z/x y z". */
	public static Cell centre(String place) {
		String[] s = place.split("/");
		Cell a = Cell.of(s[0]), b = Cell.of(s[s.length - 1]);
		return new Cell(Math.floorDiv(a.x() + b.x(), 2), Math.min(a.y(), b.y()), Math.floorDiv(a.z() + b.z(), 2));
	}
}
