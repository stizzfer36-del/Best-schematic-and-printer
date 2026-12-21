package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import blueprint.mod.core.run.Script.*;
import com.google.gson.JsonParseException;
import java.util.*;

/**
 * Carries out a Script, one small move at a time: tick() is called every game tick and never waits. The work itself is done by Hands.
 * Where it is can be written down at any moment and taken up later; the step at hand then begins anew, but only for what is still missing.
 */
public final class ScriptRun {
	/** ok false: why is the reason. */
	public record Answer(boolean ok, String why) {}
	/** What does the work. One piece at a time. */
	public interface Hands extends Values {
		/** Begins it and comes back at once. target: how many of the item the bag is to hold (only where the step gains something). Null: begun, otherwise why not. */
		String begin(Step s, int target);
		/** Null: still at it. */
		Answer poll();
		void say(String text);
	}
	public enum End { RUNNING, DONE, STOPPED }

	/** Between two tries and between two rounds, in ticks. */
	static final int PAUSE = 200, GAP = 10;
	/** Steps of one run, all rounds together: a loop that does nothing does not go on for ever. */
	static final int MOST_DONE = 100_000;
	/** One list of steps that is under way. turns: rounds of the loop at this place, 1 once an "if" was decided, -1 when the steps for a failure were taken. */
	private static final class Frame { int block, at, turns; Frame() { } Frame(int block) { this.block = block; } }
	private static final class Saved { String mark; List<Frame> frames = new ArrayList<>(); int base = -1, waited, done; long ticks; boolean failed; }

	private final Script script;
	private final Saved s;
	private End end = End.RUNNING;
	private String why = "";
	private boolean working, changed = true;
	private int tries, pause, gap;

	/** saved: from save(), or empty. What belongs to another text, or cannot be read, is passed over. */
	public ScriptRun(Script script, String saved) {
		this.script = script;
		Saved was = null;
		try { was = saved == null || saved.isBlank() ? null : Disk.GSON.fromJson(saved, Saved.class); } catch (JsonParseException e) { /* from the beginning */ }
		if (was != null && fits(was)) { s = was; return; }
		s = new Saved();
		s.mark = script.mark;
		s.frames.add(new Frame(0));
	}
	private boolean fits(Saved w) {
		if (!script.mark.equals(w.mark) || w.frames == null || w.frames.isEmpty() || w.frames.size() > Script.DEEPEST + 1) return false;
		for (int i = 0; i < w.frames.size(); i++) {
			Frame f = w.frames.get(i);
			if (f == null || f.block < 0 || f.block >= script.blocks() || i == 0 != (f.block == 0) || f.at < 0 || f.at >= script.block(f.block).size() + (i == w.frames.size() - 1 ? 1 : 0)) return false;
		}
		return true;
	}
	/** Where it is. Empty when there is nothing to go on with. */
	public String save() { changed = false; return s.frames.isEmpty() ? "" : Disk.GSON.toJson(s); }
	/** Something is different since save(). */
	public boolean changed() { return changed; }
	/** It goes on in the middle, not from the first step. */
	public boolean resumed() { return s.done > 0; }
	public End end() { return end; }
	/** The last words. */
	public String why() { return why; }
	/** After a death the bag is another one: what was in it before the step counts no more. */
	public void lostBag() { s.base = -1; changed = true; }

	/** The step at hand and the rounds around it, for the screen. */
	public String doing() {
		StringBuilder b = new StringBuilder();
		for (Frame f : s.frames) if (f.at < script.block(f.block).size()) {
			Step t = script.block(f.block).get(f.at);
			if (f == s.frames.getLast()) b.append(t); else if (t.verb() == Verb.REPEAT || t.verb() == Verb.UNTIL) b.append("round ").append(f.turns).append(t.verb() == Verb.REPEAT ? " of " + t.count() : "").append(", ");
		}
		if (pause > 0) b.append(" (again in ").append((pause + 19) / 20).append(" s: ").append(why).append(")");
		return b.toString();
	}

	/** Once a game tick. */
	public End tick(Hands h) {
		if (end != End.RUNNING) return end;
		s.ticks++;
		if (pause > 0) { pause--; return end; }
		if (gap > 0) { gap--; return end; }
		for (int n = 0; n < 32 && end == End.RUNNING; n++) if (!move(h)) break;
		return end;
	}
	/** False: enough for this tick. */
	private boolean move(Hands h) {
		Frame f = s.frames.getLast();
		List<Step> list = script.block(f.block);
		if (f.at >= list.size()) {
			s.frames.removeLast();
			if (s.frames.isEmpty()) finish(End.DONE, "all steps done");
			return true; // back to the step that began this list
		}
		Step t = list.get(f.at);
		if (f.turns < 0) { next(f); return true; }
		if (working) {
			Answer a = h.poll();
			if (a == null) return false;
			working = false;
			if (a.ok()) { s.failed = false; if (a.why() != null && !a.why().isBlank()) h.say(t + ": " + a.why()); next(f); } else failed(h, f, t, a.why());
			return false;
		}
		if (f.turns == 0 && s.waited == 0 && tries == 0 && ++s.done > MOST_DONE) { s.done = 1; finish(End.STOPPED, "more than " + MOST_DONE + " steps: a loop that does nothing?"); return false; }
		Values v = (what, item) -> switch (what) { case "minutes" -> s.ticks / 1200.0; case "failed" -> s.failed ? 1 : 0; default -> h.read(what, item); };
		switch (t.verb()) {
			case IF -> {
				if (f.turns > 0) { next(f); return true; }
				int to = is(h, t, v) ? t.body() : t.other();
				if (to < 0) { next(f); return true; }
				enter(f, 1, to);
			}
			case REPEAT -> { if (f.turns >= t.count()) { next(f); return true; } return round(f, t); }
			case UNTIL -> {
				if (is(h, t, v)) { next(f); return true; }
				if (f.turns >= t.count()) { failed(h, f, t, "still not so after " + t.count() + " rounds"); return false; }
				return round(f, t);
			}
			case WAIT -> { if (++s.waited % 600 == 0) changed = true; if (s.waited >= t.within()) next(f); return false; }
			case WAIT_FOR -> {
				if (s.waited++ % 20 == 0 && is(h, t, v)) { next(f); return true; }
				if (s.waited % 600 == 0) changed = true;
				if (s.waited >= t.within()) failed(h, f, t, "it did not come in time");
				return false;
			}
			case SAY -> { h.say(t.what()); next(f); }
			case STOP -> { s.frames.clear(); finish(End.STOPPED, t.what()); }
			case DONE -> { s.frames.clear(); finish(End.DONE, t.what()); }
			default -> { return begin(h, f, t); }
		}
		return true;
	}
	/** A condition that cannot be told counts as not so, and that is said once per step. */
	private boolean is(Hands h, Step t, Values v) {
		Boolean b = t.test().is(v);
		if (b == null && puzzled.add(t.where())) h.say(t + ": this cannot be told yet and counts as not so");
		return b != null && b;
	}
	private final Set<String> puzzled = new HashSet<>();

	private boolean begin(Hands h, Frame f, Step t) {
		int target = 0;
		if (t.verb().gains()) {
			double has = h.read("count", t.what());
			if (Double.isNaN(has)) return false; // no bag to look into just now
			if (s.base < 0) { s.base = (int) has; changed = true; }
			target = t.total() ? t.count() : s.base + t.count();
			if (has >= target) { s.failed = false; next(f); return true; }
		}
		String no = h.begin(t, target);
		if (no == null) working = true; else failed(h, f, t, no);
		return false;
	}
	private void failed(Hands h, Frame f, Step t, String because) {
		why = because == null || because.isBlank() ? "it did not work" : because;
		if (++tries < t.tries()) { h.say(t + ": " + why + " (try " + tries + " of " + t.tries() + ")"); pause = PAUSE; return; }
		s.failed = true;
		h.say(t + " failed: " + why);
		if (t.failed() >= 0) enter(f, -1, t.failed());
		else if (t.skip()) next(f);
		else { // Start then takes up this step again, for what is still missing
			s.waited = f.turns = tries = 0;
			finish(End.STOPPED, t + ": " + why);
		}
	}
	private void enter(Frame f, int turns, int block) { fresh(); f.turns = turns; s.frames.add(new Frame(block)); }
	private boolean round(Frame f, Step t) { enter(f, f.turns + 1, t.body()); if (f.turns > 1) gap = GAP; return gap == 0; }
	private void next(Frame f) { fresh(); f.at++; f.turns = 0; }
	private void fresh() { s.base = -1; s.waited = tries = 0; changed = true; }
	private void finish(End e, String with) { end = e; why = with; changed = true; }
}
