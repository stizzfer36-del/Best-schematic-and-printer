package blueprint.mod.core.project;

import java.util.*;

/** One job of a project: what it needs, what it gives, where, what it waits for, and how it went. All fields are saved as they are. */
public final class Work {
	/** WAITING: its own part is started (the furnace burns) and it has to come back. */
	public enum State { TODO, RUNNING, WAITING, DONE, FAILED, SKIPPED }
	public String id = "", kind = "", what = "", label = "";
	public int amount;
	/** The amount is what the bag should hold, not what is to be added. */
	public boolean total;
	/** Has to be in the bag or in a chest before it starts. */
	public Map<String, Integer> needs = new LinkedHashMap<>();
	/** What comes of it. */
	public Map<String, Integer> gives = new LinkedHashMap<>();
	/** These must be done first. */
	public List<String> after = new ArrayList<>();
	/** These must be over first, well or badly. */
	public List<String> ended = new ArrayList<>();
	/** "x y z", an area "x y z/x y z", or empty for wherever the player stands. */
	public String place = "";
	/** Out in the open, where the night matters. */
	public boolean exposed;
	/** The project goes on without it when it fails. */
	public boolean optional;
	/** Something that can be true already or become untrue again (supplies, tools): looked at once more after a restart. */
	public boolean recheck;
	/** Only for a BUILD. repair: wrong blocks are taken out first. extras: also what stands in the blueprint's own air. */
	public boolean repair, extras;
	/** Seconds of the player's time, and seconds it then goes on by itself. */
	public double seconds, alone;
	/** The job it was made by, when a job was split up. */
	public String from = "";
	public State state = State.TODO;
	/** phase: which part of it is next. rounds: how often that part came to nothing new. gained: what came of it so far. */
	public int phase, tries, most = 3, passed, gained, rounds;
	/** When its crops were sown. */
	public long planted;
	public Wait wait;
	public String reason = "";
	public long began, finished;

	public Work() {}
	public Work(String id, String kind, String what, int amount) {
		this.id = id;
		this.kind = kind;
		this.what = what;
		this.amount = amount;
	}
	public Work label(String s) { label = s; return this; }
	public Work after(String... ids) { for (String s : ids) if (s != null && !s.isEmpty() && !after.contains(s)) after.add(s); return this; }
	public Work ended(String... ids) { for (String s : ids) if (s != null && !s.isEmpty() && !ended.contains(s)) ended.add(s); return this; }
	public Work needs(Map<String, Integer> m) { needs.putAll(m); return this; }
	public Work gives(String item, int n) { if (n > 0) gives.merge(item, n, Integer::sum); return this; }
	public Work at(String place) { this.place = place; return this; }
	public Work outside() { exposed = true; return this; }
	public Work optional() { optional = true; return this; }
	public Work recheck() { recheck = true; return this; }
	public Work repair(boolean extras) { repair = true; this.extras = extras; return this; }
	public Work total() { total = true; return this; }
	public Work seconds(double s) { seconds = s; return this; }
	public Work alone(double s) { alone = s; return this; }
	public Work most(int n) { most = n; return this; }

	/** What is still to be got when it is tried again: never nothing. */
	public int rest() { return amount <= gained ? 1 : amount - Math.max(0, gained); }
	/** So much came of a try that was cut short. What was only carried is lost with a death; a build stands, and what is up for sale stays there. */
	public void cut(int got, boolean died) {
		if (Set.of("GATHER", "MINE", "CRAFT").contains(kind)) gained = died ? 0 : gained + Math.max(0, got);
		else if (kind.equals("SMELT")) { if (died) gained = 0; } // it keeps its own count, load by load
		else if (kind.equals("BUILD")) gained += Math.max(0, got);
	}
	/** Seconds after which it takes far too long. What burns in the furnace takes ten of them a piece, however quick the player is. */
	public double longest() { return Math.max(1800, 8 * seconds) + (kind.equals("SMELT") ? 12.0 * Math.max(0, amount) : 0); }

	/** Over, well or badly. */
	public boolean over() { return state == State.DONE || state == State.FAILED || state == State.SKIPPED; }
	/** Fields that a damaged or older file left out. */
	void mend() {
		if (id == null) id = "";
		if (kind == null) kind = "";
		if (what == null) what = "";
		if (label == null) label = "";
		if (needs == null) needs = new LinkedHashMap<>();
		if (gives == null) gives = new LinkedHashMap<>();
		if (after == null) after = new ArrayList<>();
		if (ended == null) ended = new ArrayList<>();
		if (place == null) place = "";
		if (from == null) from = "";
		if (reason == null) reason = "";
		if (state == null) state = State.TODO;
		if (most < 1) most = 3;
		if (state == State.WAITING && (wait == null || wait.type == null)) state = State.TODO;
	}
	@Override public String toString() { return label.isEmpty() ? (kind + " " + what + (amount > 0 ? " " + amount : "")).trim() : label; }
}
