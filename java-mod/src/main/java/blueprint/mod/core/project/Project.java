package blueprint.mod.core.project;

import blueprint.mod.core.project.Work.State;
import java.util.*;

/**
 * Jobs that depend on each other, with their progress. Saved as it is. Every job ends: it has a number of tries, and a reason when they are used up.
 * After a restart nothing in the file is taken as true that the world can answer: see resume().
 */
public final class Project {
	/** A job may be split up this often before it has to give up, however much progress it reports. */
	public static final int SPLITS = 40;
	public String id = "", template = "", name = "";
	public List<Work> works = new ArrayList<>();
	/** The blueprints it builds. A job names one by its number here. */
	public List<Spot> spots = new ArrayList<>();
	/** What it may spend of the player's own money, what its sales brought in, what it spent. */
	public double budget, earned, spent;
	/** A purchase of up to this much was begun and nobody saw how it ended; and the balance before it. Settled from the next balance, before anything else is paid. */
	public double pending, before;
	/** What was asked for the goods put up for sale and not seen to be sold yet, and the balance before that. */
	public double asked, had;
	/** When that balance was read. */
	public long hadAt;
	/** What it cannot get by itself, as counted the last time supplies were planned. */
	public Map<String, Integer> shortage = new LinkedHashMap<>();
	/** What each blueprint still took when it could last be seen whole, by its Spot.key(): for when it is too far away to look. */
	public Map<String, Map<String, Integer>> bills = new LinkedHashMap<>();
	public long created;
	/** One job of the player's own queue: kept strictly in the queue's order. */
	public boolean plain;

	public Project() {}
	public Project(String id, String template, String name) {
		this.id = id;
		this.template = template;
		this.name = name;
	}
	public static Project single(String id, Work w) {
		Project p = new Project(id, "", w.toString());
		p.plain = true;
		p.works.add(w);
		return p;
	}

	public Work add(Work w) {
		if (get(w.id) != null) throw new IllegalArgumentException("two jobs called " + w.id);
		works.add(w);
		return w;
	}
	public Work add(String id, String kind, String what, int amount) { return add(new Work(id, kind, what, amount)); }
	public Work get(String id) {
		for (Work w : works) if (w.id.equals(id)) return w;
		return null;
	}

	// ---- how it stands ----
	public boolean over() { return works.stream().allMatch(Work::over); }
	public boolean ok() { return works.stream().allMatch(w -> w.state == State.DONE || w.state == State.SKIPPED); }
	public int done() { return (int) works.stream().filter(Work::over).count(); }
	/** Seconds of work left as far as is known. */
	public double left() { return works.stream().filter(w -> !w.over()).mapToDouble(w -> Math.max(0, w.seconds)).sum(); }
	/** The first failure, for the player. */
	public String trouble() {
		for (Work w : works) if (w.state == State.FAILED && !w.reason.startsWith(NEEDS)) return w + ": " + w.reason;
		for (Work w : works) if (w.state == State.FAILED) return w + ": " + w.reason;
		return "";
	}
	static final String NEEDS = "needs ";
	/** Jobs that only look; what they say is the result the player waits for. */
	private static final Set<String> LOOKS = Set.of("COMMISSION", "PARTS", "CHECK", "FINISH");
	/** What the last of them found out, or nothing. */
	public String found() {
		String s = "";
		for (Work w : works) if (w.state == State.DONE && LOOKS.contains(w.kind) && !w.reason.isEmpty()) s = w.reason;
		return s;
	}
	/** Money it may still use. */
	public double room() { return Math.max(0, budget + earned - spent - pending); }
	/** All jobs that cannot go on before this one, near and far. */
	public Set<Work> behind(Work w) {
		Set<Work> out = new LinkedHashSet<>();
		Deque<Work> todo = new ArrayDeque<>(List.of(w));
		while (!todo.isEmpty()) {
			String at = todo.poll().id;
			for (Work x : works) if (x != w && (x.after.contains(at) || x.ended.contains(at)) && out.add(x)) todo.add(x);
		}
		return out;
	}
	/** Seconds of the longest chain of jobs, not done yet, that begins with one that uses this item. */
	public double behind(String item) {
		double most = 0;
		Map<String, Double> known = new HashMap<>();
		for (Work w : works) if (w.state != State.DONE && w.needs.getOrDefault(item, 0) > 0) most = Math.max(most, chain(w, known));
		return most;
	}
	private double chain(Work w, Map<String, Double> known) {
		Double was = known.get(w.id);
		if (was != null) return was;
		known.put(w.id, 0.0); // a plan that waits for itself still comes to an end here
		double next = 0;
		for (Work x : works) if (x.state != State.DONE && (x.after.contains(w.id) || x.ended.contains(w.id))) next = Math.max(next, chain(x, known));
		double all = Math.max(0, w.seconds) + Math.max(0, w.alone) + next;
		known.put(w.id, all);
		return all;
	}
	/** What is wrong with the plan itself; empty when it can be worked through. */
	public List<String> problems() {
		List<String> l = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (Work w : works) if (!ids.add(w.id)) l.add("two jobs called " + w.id);
		for (Work w : works) for (List<String> d : List.of(w.after, w.ended)) for (String s : d) if (!ids.contains(s)) l.add(w.id + " waits for " + s + ", which is not there");
		for (Work w : works) if (behind(w).stream().anyMatch(x -> w.after.contains(x.id) || w.ended.contains(x.id))) l.add(w.id + " waits for itself");
		return l;
	}

	// ---- how it went ----
	public void begin(Work w, long at) {
		w.state = State.RUNNING;
		w.began = at;
		w.passed = 0;
		w.wait = null;
	}
	/** Its own part is started; it comes back when the wait is over. No try is used up. */
	public void waits(Work w, Wait wait, long at) {
		w.state = State.WAITING;
		w.wait = wait;
		w.finished = at;
	}
	public void done(Work w, String note, long at) {
		w.state = State.DONE;
		w.wait = null;
		w.reason = note == null ? "" : note;
		w.finished = at;
	}
	/** One try used up. True: it gets another one. */
	public boolean failed(Work w, String why, long at) {
		w.tries++;
		w.reason = why == null || why.isBlank() ? "failed without a reason" : why;
		if (w.tries < w.most) {
			w.state = State.TODO;
			w.wait = null;
			return true;
		}
		give(w, w.reason, at);
		return false;
	}
	/** No more tries: over, with this reason. */
	public void give(Work w, String why, long at) {
		w.state = w.optional ? State.SKIPPED : State.FAILED;
		w.wait = null;
		w.reason = why;
		w.finished = at;
	}
	/** Stopped from outside (the Stop key): the try does not count. */
	public void stopped(Work w) {
		if (w.state == State.RUNNING) w.state = State.TODO;
	}
	/** This job is done by others first and then looked at again. What waits for it goes on waiting for it. False: it was split up too often. */
	public boolean split(Work w, List<Work> into) {
		drop(w);
		if (w.phase >= SPLITS) return false;
		w.phase++;
		int n = 0;
		Map<String, String> names = new HashMap<>();
		for (Work x : into) names.put(x.id, w.id + "." + w.phase + "." + ++n);
		int at = works.indexOf(w);
		for (Work x : into) {
			x.id = names.get(x.id);
			x.after.replaceAll(s -> names.getOrDefault(s, s));
			x.ended.replaceAll(s -> names.getOrDefault(s, s));
			x.from = w.id;
			works.add(at++, x);
			w.ended.add(x.id);
		}
		w.state = State.TODO;
		return true;
	}
	/** Forgets the jobs this one was split into, and what those were split into: left behind they would share their names with the next ones. */
	private void drop(Work w) {
		Set<String> gone = new HashSet<>();
		Deque<String> todo = new ArrayDeque<>(List.of(w.id));
		while (!todo.isEmpty()) {
			String at = todo.poll();
			for (Work x : works) if (x.from.equals(at) && gone.add(x.id)) todo.add(x.id);
		}
		if (gone.isEmpty()) return;
		works.removeIf(x -> gone.contains(x.id));
		for (Work x : works) {
			x.after.removeAll(gone);
			x.ended.removeAll(gone);
		}
	}
	/** Before this job is tried again, the jobs of this kind right before it look at the world once more. */
	public void again(Work w, String kind) {
		for (String s : w.after) {
			Work x = get(s);
			if (x != null && x.kind.equals(kind) && x.state == State.DONE) fresh(x);
		}
	}
	/** Fewer blocks than this are no load, only a try like any other. */
	static final int LOAD = 32;
	/** A build that ran out after it had set a whole load goes on with the next one, and that is no try used up. placed: in this run; size: blocks of the whole blueprint. It ends, because nothing is set much more than twice. */
	public boolean load(Work w, int placed, int size) {
		if (placed < LOAD || w.gained > 2L * size) return false;
		if (w.after.stream().map(this::get).noneMatch(x -> x != null && x.kind.equals("STAGE"))) return false; // nobody would bring more
		w.state = State.TODO;
		w.wait = null;
		again(w, "STAGE");
		return true;
	}
	private void fresh(Work w) {
		drop(w);
		w.state = State.TODO;
		w.phase = 0;
		w.tries = 0;
		w.gained = 0;
		w.rounds = 0;
		w.wait = null;
	}
	/** Its things lie in a furnace: they are fetched, whatever is planned anew. */
	private static boolean loaded(Work w) { return w.kind.equals("SMELT") && w.phase == 1 && !w.over(); }
	/** After a restart or a death. Running jobs start again, split jobs are planned anew from what is really there, and what may have become untrue is looked at again when something still depends on it. */
	public void resume() {
		for (Work w : List.copyOf(works)) {
			if (!works.contains(w)) continue;
			boolean split = works.stream().anyMatch(x -> x.from.equals(w.id));
			if (split && !w.over()) {
				List<Work> hot = works.stream().filter(x -> x.from.equals(w.id) && loaded(x)).toList();
				if (hot.isEmpty()) {
					fresh(w);
					continue;
				}
				works.removeIf(x -> x.from.equals(w.id) && !hot.contains(x));
				Set<String> ids = new HashSet<>();
				for (Work x : works) ids.add(x.id);
				for (Work x : works) {
					x.after.retainAll(ids);
					x.ended.retainAll(ids);
				}
				w.state = State.TODO;
				w.tries = w.rounds = 0;
				w.gained = Integer.MAX_VALUE; // how much was missing says nothing any more
			}
			else if (w.state == State.RUNNING) w.state = State.TODO;
			else if (w.state == State.DONE && w.recheck && behind(w).stream().anyMatch(x -> !x.over())) fresh(w);
		}
	}
	/** The character died in this job. The job that others were split off from pays with one of its tries as well: planned anew, those begin with all of theirs, and dying would never come to an end. True: it goes on. */
	public boolean died(Work w, long at) {
		boolean on = failed(w, "died", at);
		Work top = w;
		while (!top.from.isEmpty() && get(top.from) != null) top = get(top.from);
		int tries = top == w ? w.tries : top.tries + 1;
		if (top != w) {
			on = tries < top.most;
			if (!on) {
				give(top, "died " + tries + " times in \"" + w + "\"", at);
				drop(top); // nobody needs the other parts any more
			}
		}
		resume();
		if (!top.over()) top.tries = tries;
		return on;
	}
	/** The player pressed Run again: what failed gets all its tries back. */
	public void retry() {
		for (Work w : List.copyOf(works)) if (works.contains(w) && w.state == State.FAILED) fresh(w);
		for (Work w : works) if (!w.over()) w.tries = 0;
		resume();
	}

	// ---- money ----
	/** A purchase of at most this much starts now, with this balance (0: not known). */
	public void paying(double cap, double balance) {
		pending = cap;
		before = balance;
	}
	/** The shop's own words tell what it cost. False: they do not, and it stays open until settle(). */
	public boolean paid(List<String> answer) {
		double v = bought(answer);
		if (Double.isNaN(v)) return false;
		spent += v;
		pending = 0;
		return true;
	}
	/** An open purchase is closed by the balance now. Where a balance is not known, all it was allowed to take counts as gone. */
	public void settle(double now) {
		if (pending <= 0) return;
		spent += before > 0 && now >= 0 ? Math.clamp(before - now, 0, pending) : pending;
		pending = 0;
	}
	/** Goods are up for sale: what comes in from now on, up to the price asked, is taken as theirs. */
	public void sold(double now) {
		if (asked <= 0 || Double.isNaN(now)) return;
		if (now <= had) { // something was paid for meanwhile: what comes in is counted from here
			had = now;
			return;
		}
		double in = Math.min(asked, now - had);
		earned += in;
		asked -= in;
		had = now;
	}
	/** The book of the market knows of sales that the balance alone did not show, because something was paid for in between or they came late. */
	public void booked(double more) {
		double in = Math.min(asked, more);
		if (!(in > 0)) return;
		earned += in;
		asked -= in;
	}
	/** The amount in "Bought for 1,234, ...". NaN: it does not say. */
	static double bought(List<String> answer) {
		for (String s : answer) {
			var m = java.util.regex.Pattern.compile("^Bought for ([0-9,]+(?:\\.[0-9]+)?),? ").matcher(s + " ");
			if (m.find()) return number(m.group(1));
		}
		return Double.NaN;
	}
	/** The amount in "Balance: 1,234". NaN: it was not seen. */
	public static double balance(List<String> answer) {
		for (String s : answer) {
			var m = java.util.regex.Pattern.compile("^Balance: ([0-9,]+(?:\\.[0-9]+)?)").matcher(s);
			if (m.find()) return number(m.group(1));
		}
		return Double.NaN;
	}
	private static double number(String s) { return Double.parseDouble(s.replaceAll(",+$", "").replace(",", "")); }

	/** Fields that a damaged or older file left out. False: nothing in it can be used. */
	public boolean mend() {
		if (id == null) id = "";
		if (template == null) template = "";
		if (name == null) name = "";
		if (works == null) works = new ArrayList<>();
		if (spots == null) spots = new ArrayList<>();
		if (shortage == null) shortage = new LinkedHashMap<>();
		if (bills == null) bills = new LinkedHashMap<>();
		bills.values().removeIf(Objects::isNull);
		works.removeIf(Objects::isNull);
		spots.removeIf(Objects::isNull);
		works.forEach(Work::mend);
		spots.forEach(Spot::mend);
		return !works.isEmpty() && problems().isEmpty();
	}
	@Override public String toString() { return name.isEmpty() ? template : name; }
}
