package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import com.google.gson.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * What was begun and may not be done twice: written down before it happens and again when its end was seen. After a crash or a lost connection open() names the actions nobody saw end, and
 * settle() tells from what can be counted now (money, bag, chest, blocks) whether they happened. One small file for each world; it only grows by lines and is written anew when it gets long.
 */
public final class Checkpoints {
	public enum Outcome {
		/** It happened. */ DONE,
		/** It did not: it may be tried again. */ NOT_DONE,
		/** What can be counted does not tell. */ UNKNOWN
	}
	/**
	 * Something that can be counted, as it was before the action. by: how much the action changes it; infinite when only the direction is known. blur: how exactly it is told.
	 * must: without this change the action cannot have happened, whatever the others say.
	 */
	public record Fact(double before, double by, double blur, boolean must) {}
	/** An action nobody saw end. asked: how often it was looked at without an answer. */
	public record Open(String id, String kind, String about, long at, Map<String, Fact> before, Map<String, String> notes, int asked) {
		/** Empty when there is no such note. */
		public String note(String key) { return notes.getOrDefault(key, ""); }
	}
	public record Result(Outcome outcome, String why) {}

	/** One line of the file. state: "" begins the action, "note" adds to its notes, "unknown" was looked at in vain, the others end it. */
	private static final class Line { String id, kind, about, state, why; long at; Map<String, Fact> before; Map<String, String> notes; int asked; }
	/** Written anew after so many lines; so many ended actions stay known then, so that their ids are not used twice. */
	static final int LONG = 500, ENDED = 100;
	private final Path file;
	private final Map<String, Open> open = new LinkedHashMap<>();
	private final Map<String, Outcome> ended = new LinkedHashMap<>();
	private int lines, number;
	/** What went wrong with the file last; empty when all is well. */
	public String trouble = "";

	/** file: a .jsonl that may not exist yet; null keeps it in memory only. */
	public Checkpoints(Path file) {
		this.file = file;
		if (file == null) return;
		try {
			for (JsonObject o : Disk.lines(file)) {
				lines++;
				try { take(Disk.GSON.fromJson(o, Line.class)); } catch (RuntimeException e) { trouble = "a line could not be read"; }
			}
		} catch (IOException e) { trouble = "not read: " + e.getMessage(); }
	}

	/** A new id that no other action has. */
	public synchronized String id(String kind, long now) {
		String id;
		do id = kind + "-" + Long.toString(now, 36) + "-" + ++number; while (open.containsKey(id) || ended.containsKey(id));
		return id;
	}
	/** Right before the action. False: an action of this id was begun already (see outcome), so it must not be done again. When the file cannot be written, trouble says so and it is known in memory only. */
	public synchronized boolean begin(String id, String kind, String about, long now, Map<String, Fact> before, Map<String, String> notes) {
		if (open.containsKey(id) || ended.getOrDefault(id, Outcome.NOT_DONE) != Outcome.NOT_DONE) return false;
		Line l = line(id, "", "", now);
		l.kind = kind;
		l.about = about;
		l.before = new LinkedHashMap<>(before);
		l.notes = new LinkedHashMap<>(notes);
		put(l);
		return true;
	}
	/** Something more about an open action: how far it is. */
	public synchronized void note(String id, String key, String value, long now) {
		Open o = open.get(id);
		if (o == null || value.equals(o.note(key))) return;
		Line l = line(id, "note", "", now);
		l.notes = new LinkedHashMap<>(Map.of(key, value));
		put(l);
	}
	/** Its end was seen, or found out. */
	public synchronized void done(String id, String result, long now) { if (open.containsKey(id)) put(line(id, "done", result, now)); }
	/** It did not happen: the same id may be begun again. */
	public synchronized void undone(String id, String why, long now) { if (open.containsKey(id)) put(line(id, "undone", why, now)); }
	/** Looked at, and nothing tells. It stays open. */
	public synchronized void unknown(String id, String why, long now) { if (open.containsKey(id)) put(line(id, "unknown", why, now)); }

	/** The oldest first. */
	public synchronized List<Open> open() { return List.copyOf(open.values()); }
	public synchronized List<Open> open(String kind) {
		if (open.isEmpty()) return List.of(); // the usual case, asked often
		return open.values().stream().filter(o -> o.kind.equals(kind)).toList();
	}
	/** DONE and NOT_DONE of the last ended ones, UNKNOWN while it is open, null when it was never begun or long ago. */
	public synchronized Outcome outcome(String id) { return open.containsKey(id) ? Outcome.UNKNOWN : ended.get(id); }

	/** Did it happen? now: what can be counted at this moment, under the same names; NaN or missing: cannot be seen. More has moved than expected counts as moved. */
	public static Result settle(Open o, Map<String, Double> now) {
		List<String> yes = new ArrayList<>(), no = new ArrayList<>(), dim = new ArrayList<>();
		for (var e : o.before.entrySet()) {
			Fact f = e.getValue();
			double is = now.getOrDefault(e.getKey(), Double.NaN), moved = (is - f.before) * Math.signum(f.by), whole = Math.abs(f.by), blur = Math.max(1e-6, f.blur * 1.01);
			String name = e.getKey() + " " + plain(f.before) + " -> " + plain(is);
			if (Double.isNaN(moved) || f.by == 0 || whole <= 2 * blur) continue; // cannot be seen, or too little to be told
			boolean rough = Double.isInfinite(whole);
			// the wrong way: something else happened to it as well
			if (moved < -blur) { if (f.must) return new Result(Outcome.NOT_DONE, name); dim.add(name); }
			else if (moved <= blur || !rough && moved < whole * .1) { if (f.must) return new Result(Outcome.NOT_DONE, name); no.add(name); }
			else if (rough || moved >= whole * .9 - blur) yes.add(name);
			else dim.add(name);
		}
		if (!yes.isEmpty() && no.isEmpty()) return new Result(Outcome.DONE, String.join(", ", yes));
		if (!no.isEmpty() && yes.isEmpty() && dim.isEmpty()) return new Result(Outcome.NOT_DONE, String.join(", ", no));
		List<String> all = new ArrayList<>(yes);
		all.addAll(no);
		all.addAll(dim);
		return new Result(Outcome.UNKNOWN, all.isEmpty() ? "nothing of it can be seen" : String.join(", ", all));
	}
	/** The same for something paid in advance, by the balance alone. A balance that moved by anything else than the price does not show that nothing was paid: something may have been sold in the same time, also while the player was away. */
	public static Result paid(Open o, double money, double step) {
		Result r = settle(o, Map.of("money", money));
		Fact was = o.before.get("money");
		if (r.outcome != Outcome.NOT_DONE || was == null || Math.abs(money - was.before) <= Math.max(.011, Math.max(was.blur, step) * 1.01)) return r;
		return new Result(Outcome.UNKNOWN, "something else came in or went as well, " + r.why);
	}
	private static String plain(double v) { return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v); }

	private static Line line(String id, String state, String why, long now) {
		Line l = new Line();
		l.id = id;
		l.state = state;
		l.why = why == null || why.isEmpty() ? null : why;
		l.at = now;
		return l;
	}
	/** Fields may be missing: a line that makes no sense is passed over. */
	private void take(Line l) {
		if (l == null || l.id == null || l.id.isEmpty()) return;
		Open o = open.get(l.id);
		switch (l.state == null ? "" : l.state) {
			case "" -> {
				Map<String, Fact> before = l.before == null ? new LinkedHashMap<>() : new LinkedHashMap<>(l.before);
				before.values().removeIf(Objects::isNull);
				ended.remove(l.id);
				open.put(l.id, new Open(l.id, l.kind == null ? "" : l.kind, l.about == null ? "" : l.about, l.at, before, notes(Map.of(), l.notes), l.asked));
			}
			case "note" -> { if (o != null) open.put(l.id, new Open(o.id, o.kind, o.about, o.at, o.before, notes(o.notes, l.notes), o.asked)); }
			case "unknown" -> { if (o != null) open.put(l.id, new Open(o.id, o.kind, o.about, o.at, o.before, o.notes, o.asked + 1)); }
			default -> {
				open.remove(l.id);
				ended.remove(l.id); // the newest last
				ended.put(l.id, l.state.equals("undone") ? Outcome.NOT_DONE : Outcome.DONE);
				while (ended.size() > ENDED) ended.remove(ended.keySet().iterator().next());
			}
		}
	}
	private static Map<String, String> notes(Map<String, String> had, Map<String, String> more) {
		Map<String, String> m = new LinkedHashMap<>(had);
		if (more != null) more.forEach((k, v) -> { if (v != null) m.put(k, v); });
		return m;
	}
	private void put(Line l) {
		take(l);
		if (file == null) return;
		try {
			if (++lines > LONG + open.size()) shorten();
			else Disk.append(file, Disk.GSON.toJsonTree(l).getAsJsonObject());
			trouble = "";
		} catch (IOException e) { trouble = "not written: " + e.getMessage(); }
	}
	/** What is open and the last that ended. The old file stays until the new one is whole. */
	private void shorten() throws IOException {
		StringBuilder b = new StringBuilder();
		int n = 0;
		for (var e : ended.entrySet()) {
			b.append(Disk.GSON.toJson(line(e.getKey(), e.getValue() == Outcome.DONE ? "done" : "undone", "", 0))).append('\n');
			n++;
		}
		for (Open o : open.values()) {
			Line l = line(o.id, "", "", o.at);
			l.kind = o.kind;
			l.about = o.about;
			l.before = o.before;
			l.notes = o.notes;
			l.asked = o.asked;
			b.append(Disk.GSON.toJson(l)).append('\n');
			n++;
		}
		Disk.write(file, b.toString());
		lines = n;
	}
}
