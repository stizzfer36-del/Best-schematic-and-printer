package blueprint.mod.core.market;

import com.google.gson.*;
import java.util.*;

/**
 * What a screen of the server looked like when it was learned, and whether it still does. Shops get rebuilt: where Confirm was may be Cancel tomorrow, or a page that sells.
 * Only what should stay the same is compared: the kind of screen, the fixed words of its title, its size, and which places hold buttons of which kind. Offers, prices and names of things are left out by whoever makes the shape.
 */
public final class Signature {
	private Signature() {}

	public enum Verdict { SAME, SMALL_CHANGE, CHANGED }
	/** A button. at: its place in a chest screen, -1 where places move with the content. kind: what it is for: "yes", "no", "next"... */
	public record Control(int at, String kind) {}
	/** title: words with one space between them, empty when it says nothing. size: places of a chest screen, 0 elsewhere. about: what the title speaks of that matters, like selling. */
	public record Shape(String kind, String title, int size, Set<String> about, List<Control> controls) {
		public Shape {
			title = String.join(" ", words(title));
			about = Collections.unmodifiableSet(new TreeSet<>(about));
			controls = List.copyOf(controls);
		}
	}
	/** like: 0 nothing in common, 1 the same. why: in plain words what is different, empty when nothing is. now: the shape that was compared. */
	public record Match(Verdict verdict, double like, String why, Shape now) {}
	/** One mismatch that was seen. times: how often in a row. */
	public record Event(long at, String action, String screen, Verdict verdict, String why, int times) {}

	/** The kind of screen that is no screen: a question in chat. Only its words count. */
	public static final String CHAT = "chat";
	/** Less in common than this is another screen. */
	static final double ENOUGH = .6;
	private static final double TITLE = .3, SIZE = .2, BUTTONS = .5, MOVED = .6;
	/** Not on every page of the same list, so that a missing one says nothing. */
	private static final Set<String> COMES_AND_GOES = Set.of("next", "prev", "back", "arrow", "claim");
	private static final String YES = "yes", NO = "no";

	private static List<String> words(String s) {
		List<String> l = new ArrayList<>();
		for (String w : s.trim().split("\\s+")) if (!w.isEmpty()) l.add(w);
		return l;
	}

	/** How alike the screen that is open now is to one that was learned. */
	public static Match compare(Shape was, Shape now) {
		if (!was.kind.equals(now.kind)) return changed(0, "it was a " + was.kind + " and is a " + now.kind + " now", now);
		for (String a : now.about) if (!was.about.contains(a)) return changed(0, "its title speaks of \"" + a + "\" now", now);
		List<String> diff = new ArrayList<>();
		double sum = 0, weight = 0;
		boolean says = false;

		List<String> old = words(was.title), title = words(now.title);
		if (!old.isEmpty()) {
			says = true;
			long there = old.stream().filter(title::contains).count();
			sum += TITLE * there / old.size();
			weight += TITLE;
			if (there < old.size()) diff.add("its title was \"" + was.title + "\"");
		}
		if (was.size > 0) {
			sum += SIZE * Math.min(was.size, now.size) / Math.max(was.size, now.size);
			weight += SIZE;
			if (was.size != now.size) diff.add("it had " + was.size + " places and has " + now.size);
		}

		List<Control> left = new ArrayList<>(now.controls);
		List<Control> gone = new ArrayList<>();
		for (Control c : was.controls) if (!take(left, was, now, c)) gone.add(c);
		double found = was.controls.size() - gone.size();
		int count = was.controls.size();
		for (Control c : gone) {
			boolean moved = left.removeIf(first(left, c.kind));
			// a click that was learned as yes or no must not land on something else
			Control there = c.at < 0 ? null : at(now, place(was, now, c.at));
			if (there != null && !there.kind.equals(c.kind) && (decides(c.kind) || decides(there.kind))) return changed(0, "where \"" + c.kind + "\" was, there is \"" + there.kind + "\" now", now);
			if (moved) { found += MOVED; diff.add("\"" + c.kind + "\" moved"); }
			else if (COMES_AND_GOES.contains(c.kind)) count--;
			else {
				if (c.kind.equals(YES) && now.controls.stream().noneMatch(x -> x.kind.equals(YES))) return changed(0, "the button that says yes is gone", now);
				diff.add("\"" + c.kind + "\" is gone");
			}
		}
		if (count > 0) { says = true; sum += BUTTONS * found / count; weight += BUTTONS; }
		for (Control c : left) if (!COMES_AND_GOES.contains(c.kind)) diff.add("\"" + c.kind + "\" is new");

		double like = weight == 0 ? 1 : sum / weight;
		if (diff.isEmpty()) return new Match(Verdict.SAME, 1, "", now);
		String why = String.join(", ", diff);
		// a size alone says too little: many lists are as long as what is in them
		return like + 1e-9 >= ENOUGH || !says ? new Match(Verdict.SMALL_CHANGE, like, why, now) : changed(like, why, now);
	}
	private static Match changed(double like, String why, Shape now) { return new Match(Verdict.CHANGED, like, why, now); }
	private static boolean decides(String kind) { return kind.equals(YES) || kind.equals(NO); }
	/** The same place, also when the screen grew or shrank and its bottom row went along. */
	private static int place(Shape was, Shape now, int at) { return was.size != now.size && was.size - at <= 9 ? now.size - (was.size - at) : at; }
	private static Control at(Shape s, int at) { for (Control c : s.controls) if (c.at == at) return c; return null; }
	private static boolean take(List<Control> left, Shape was, Shape now, Control c) {
		return left.remove(new Control(c.at < 0 ? c.at : place(was, now, c.at), c.kind)) || left.remove(c);
	}
	/** Only the first one of this kind. */
	private static java.util.function.Predicate<Control> first(List<Control> l, String kind) {
		Control[] hit = {null};
		for (Control c : l) if (hit[0] == null && c.kind.equals(kind)) hit[0] = c;
		return c -> c == hit[0];
	}
	/** What both have in common, with the buttons where they are now: a word or a button that comes and goes is no part of the look. */
	private static Shape merge(Shape was, Shape now) {
		List<String> title = words(was.title);
		title.retainAll(words(now.title));
		Set<String> kinds = new HashSet<>();
		was.controls.forEach(c -> kinds.add(c.kind));
		return new Shape(now.kind, String.join(" ", title), now.size, was.about, now.controls.stream().filter(c -> kinds.contains(c.kind)).toList());
	}

	/**
	 * All screens that were learned on one server, by action ("/ah") and by which screen of it ("confirm"), what does not fit any more, and what was noticed.
	 * An action with a changed screen is off until it is shown again.
	 */
	public static final class Book {
		/** So many looks of one screen: a dear thing may ask once more than a cheap one. */
		private static final int LOOKS = 6;
		private static final int EVENTS = 30;
		private final Map<String, List<Shape>> shapes = new TreeMap<>();
		private final Map<String, String> stale = new TreeMap<>();
		private final List<Event> history = new ArrayList<>();

		private static String key(String action, String screen) { return action + " > " + screen; }
		public synchronized boolean empty() { return shapes.isEmpty() && stale.isEmpty() && history.isEmpty(); }
		/** Why this action is off, or null when it is not. */
		public synchronized String stale(String action) { return stale.get(action); }
		public synchronized List<Event> history() { return List.copyOf(history); }

		/** now: what may be that screen, usually one. Null when there is nothing to compare with yet. CHANGED switches the action off. */
		public synchronized Match check(String action, String screen, List<Shape> now, long at) {
			String off = stale.get(action);
			if (off != null) return new Match(Verdict.CHANGED, 0, off, now.isEmpty() ? null : now.getFirst());
			Match best = best(action, screen, now);
			if (best == null || best.verdict == Verdict.SAME) return best;
			note(new Event(at, action, screen, best.verdict, best.why, 1));
			if (best.verdict == Verdict.CHANGED) stale.put(action, "\"" + (best.now.title.isEmpty() ? screen : best.now.title) + "\": " + best.why);
			return best;
		}
		private Match best(String action, String screen, List<Shape> now) {
			Match best = null;
			for (Shape was : shapes.getOrDefault(key(action, screen), List.of())) for (Shape n : now) {
				Match m = compare(was, n);
				if (best == null || m.verdict.compareTo(best.verdict) < 0 || m.verdict == best.verdict && m.like > best.like) best = m;
			}
			return best;
		}
		private void note(Event e) {
			Event last = history.isEmpty() ? null : history.getLast();
			if (last != null && last.action.equals(e.action) && last.screen.equals(e.screen) && last.verdict == e.verdict && last.why.equals(e.why)) {
				history.removeLast();
				e = new Event(e.at, e.action, e.screen, e.verdict, e.why, last.times + 1);
			}
			history.add(e);
			while (history.size() > EVENTS) history.removeFirst();
		}

		/** It went through to the end past this screen: that is how it looks. True when there was something new in it. */
		public synchronized boolean worked(String action, String screen, Shape now) {
			if (stale.containsKey(action)) return false;
			return add(key(action, screen), now);
		}
		private boolean add(String key, Shape now) {
			List<Shape> l = shapes.computeIfAbsent(key, x -> new ArrayList<>());
			for (Shape was : l) if (compare(was, now).verdict == Verdict.SAME) return false;
			for (int i = 0; i < l.size(); i++) {
				Shape was = l.get(i);
				if (compare(was, now).verdict != Verdict.SMALL_CHANGE) continue;
				Shape both = merge(was, now);
				if (both.equals(was)) return false;
				if (both.title.isEmpty() && !was.title.isEmpty()) continue; // nothing of the title in common: rather another look of it
				l.remove(i);
				l.addFirst(both);
				return true;
			}
			l.addFirst(now);
			while (l.size() > LOOKS) l.removeLast();
			return true;
		}

		/**
		 * The player did it himself: the action is on again, and these are its screens. What was learned of an action that did not fit any more and was not shown now is dropped, also for what hangs on it ("/ah listing" on "/ah").
		 * whole: every screen of it was shown, so nothing older counts.
		 */
		public synchronized void shown(String action, Map<String, List<Shape>> seen, boolean whole) {
			boolean off = stale.keySet().removeIf(a -> under(a, action));
			Set<String> keys = new HashSet<>();
			seen.keySet().forEach(s -> keys.add(key(action, s)));
			if (whole) shapes.keySet().removeIf(k -> under(k, action));
			else if (off) shapes.keySet().removeIf(k -> under(k, action) && !keys.contains(k));
			seen.forEach((s, l) -> l.forEach(x -> add(key(action, s), x)));
		}
		private static boolean under(String name, String action) { return name.equals(action) || name.startsWith(action + " "); }

		public synchronized JsonObject json() {
			JsonObject o = new JsonObject(), all = new JsonObject(), off = new JsonObject();
			shapes.forEach((k, l) -> { JsonArray a = new JsonArray(); l.forEach(s -> a.add(json(s))); all.add(k, a); });
			stale.forEach(off::addProperty);
			JsonArray h = new JsonArray();
			for (Event e : history) {
				JsonObject x = new JsonObject();
				x.addProperty("at", e.at);
				x.addProperty("action", e.action);
				x.addProperty("screen", e.screen);
				x.addProperty("verdict", e.verdict.name());
				x.addProperty("why", e.why);
				x.addProperty("times", e.times);
				h.add(x);
			}
			o.add("looks", all);
			o.add("to be shown again", off);
			o.add("mismatches", h);
			return o;
		}
		private static JsonObject json(Shape s) {
			JsonObject o = new JsonObject();
			o.addProperty("kind", s.kind);
			o.addProperty("title", s.title);
			o.addProperty("size", s.size);
			JsonArray about = new JsonArray(), controls = new JsonArray();
			s.about.forEach(about::add);
			for (Control c : s.controls) { JsonObject x = new JsonObject(); x.addProperty("at", c.at); x.addProperty("kind", c.kind); controls.add(x); }
			o.add("about", about);
			o.add("controls", controls);
			return o;
		}
		/** What is missing or cannot be read is left out: then there is nothing to compare with, and it is learned again. */
		public static Book of(JsonObject o) {
			Book b = new Book();
			if (o == null) return b;
			if (o.get("looks") instanceof JsonObject all) for (var e : all.entrySet()) {
				List<Shape> l = new ArrayList<>();
				if (e.getValue() instanceof JsonArray a) for (JsonElement x : a) if (x instanceof JsonObject s) l.add(shape(s));
				if (!l.isEmpty()) b.shapes.put(e.getKey(), l);
			}
			if (o.get("to be shown again") instanceof JsonObject off) for (var e : off.entrySet()) if (e.getValue().isJsonPrimitive()) b.stale.put(e.getKey(), e.getValue().getAsString());
			if (o.get("mismatches") instanceof JsonArray h) for (JsonElement x : h) if (x instanceof JsonObject e) {
				Verdict v = Verdict.SMALL_CHANGE;
				if (text(e, "verdict").equals(Verdict.CHANGED.name())) v = Verdict.CHANGED;
				b.history.add(new Event(number(e, "at", 0), text(e, "action"), text(e, "screen"), v, text(e, "why"), (int) number(e, "times", 1)));
			}
			return b;
		}
		private static Shape shape(JsonObject o) {
			Set<String> about = new TreeSet<>();
			List<Control> controls = new ArrayList<>();
			if (o.get("about") instanceof JsonArray a) for (JsonElement x : a) if (x.isJsonPrimitive()) about.add(x.getAsString());
			if (o.get("controls") instanceof JsonArray a) for (JsonElement x : a) if (x instanceof JsonObject c) controls.add(new Control((int) number(c, "at", -1), text(c, "kind")));
			return new Shape(text(o, "kind"), text(o, "title"), (int) number(o, "size", 0), about, controls);
		}
		private static String text(JsonObject o, String key) { return o.get(key) instanceof JsonPrimitive p ? p.getAsString() : ""; }
		private static long number(JsonObject o, String key, long or) { return o.get(key) instanceof JsonPrimitive p && p.isNumber() ? p.getAsLong() : or; }
	}
}
