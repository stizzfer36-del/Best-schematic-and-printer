package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import com.google.gson.*;
import java.util.*;

/**
 * One run as a list of what happened when, the same for a recording of the player (Run Coach) and for the bot's own log, so that the two can be set side by side.
 * Only what is written there: a number that a file does not hold stays unknown and is never taken as zero.
 */
public final class Trace {
	public enum Kind { BREAK, PLACE, CLICK, STRIKE }
	/** tick: 20 a second. at: the block. what: its id. feet: where it stood, or null. sure: the change was seen in the world, not only asked for. */
	public record Mark(int part, long tick, Kind kind, Cell at, String what, double[] feet) {}
	/** One moment of the body: {x, y, z, yaw, pitch}. */
	public record Body(int part, long tick, double[] at) {}
	/** Sums over a stretch of time that a run wrote down itself. held: ticks with the attack or use key down. */
	public record Pace(long ticks, long idle, long turned, long moved, long held, double blocks) {}

	public final String name;
	public final List<Mark> marks = new ArrayList<>();
	public final List<Body> bodies = new ArrayList<>();
	public Pace pace;
	/** Lines that could not be read, and actions nobody here knows, for the report. */
	public int unread;
	public final Map<String, Integer> other = new TreeMap<>();
	public Trace(String name) { this.name = name; }

	// ---- reading values that may not be there ----
	private static Double num(JsonObject o, String k) {
		JsonElement e = o == null ? null : o.get(k);
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : null;
	}
	private static String text(JsonObject o, String k) {
		JsonElement e = o == null ? null : o.get(k);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
	}
	private static JsonObject obj(JsonElement e) { return e != null && e.isJsonObject() ? e.getAsJsonObject() : null; }
	private static Cell cell(JsonElement e) {
		try {
			if (e == null) return null;
			if (e.isJsonArray() && e.getAsJsonArray().size() >= 3) {
				JsonArray a = e.getAsJsonArray();
				return new Cell((int) Math.round(a.get(0).getAsDouble()), (int) Math.round(a.get(1).getAsDouble()), (int) Math.round(a.get(2).getAsDouble()));
			}
			return e.isJsonPrimitive() ? Cell.of(e.getAsString()) : null;
		} catch (RuntimeException x) { return null; }
	}
	/** "Block{minecraft:stone}[...]" or "minecraft:stone" to "minecraft:stone". */
	public static String id(String raw) {
		if (raw == null) return "";
		int a = raw.indexOf('{'), b = raw.indexOf('}');
		String s = a >= 0 && b > a ? raw.substring(a + 1, b) : raw;
		int c = s.indexOf('[');
		return c >= 0 ? s.substring(0, c) : s;
	}
	private static boolean empty(String id) { return id.endsWith(":air") || id.endsWith("_air") || id.endsWith(":water") || id.endsWith(":lava") || id.isEmpty(); }
	private static double[] body(JsonObject o) {
		if (o == null) return null;
		Double yaw = num(o, "yaw"), pitch = num(o, "pitch"), x = num(o, "x"), y = num(o, "y"), z = num(o, "z");
		if (x == null) for (String k : new String[]{"pos", "position", "player"}) {
			JsonElement e = o.get(k);
			if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() < 3) continue;
			try { x = e.getAsJsonArray().get(0).getAsDouble(); y = e.getAsJsonArray().get(1).getAsDouble(); z = e.getAsJsonArray().get(2).getAsDouble(); } catch (RuntimeException q) { x = null; }
			break;
		}
		return x == null || y == null || z == null ? null : new double[]{x, y, z, yaw == null ? Double.NaN : yaw, pitch == null ? Double.NaN : pitch};
	}

	/**
	 * Run Coach's workflow.jsonl. Surely there: begin, end, use (target, face, held), blockChange [pos, before, after], each with tick and part.
	 * A break counts when a block that stood there turned into nothing and the player had struck it (or was within reach, when strikes are not in the file).
	 */
	public static Trace coach(String name, Iterable<String> lines) {
		Trace t = new Trace(name);
		int part = 0;
		Map<Cell, long[]> used = new HashMap<>(), struck = new HashMap<>();
		List<Object[]> gone = new ArrayList<>(); // changes into nothing, judged at the end: only then it is known whether strikes are written down
		boolean strikes = false;
		double[] feet = null;
		for (String line : lines) {
			if (line == null || line.isBlank()) continue;
			JsonObject o;
			try { o = JsonParser.parseString(line).getAsJsonObject(); } catch (RuntimeException e) { t.unread++; continue; }
			String action = text(o, "action");
			Double at = num(o, "tick");
			if (action == null || at == null) { t.unread++; continue; }
			long tick = at.longValue();
			if (num(o, "part") != null) part = num(o, "part").intValue();
			JsonObject d = obj(o.get("data"));
			double[] b = body(d);
			if (b == null) b = body(o);
			if (b != null) { feet = b; t.bodies.add(new Body(part, tick, b)); }
			switch (action) {
				case "begin" -> { used.clear(); }
				case "end" -> { }
				case "use" -> {
					Cell c = d == null ? null : cell(d.get("target"));
					if (c == null) break;
					Cell on = side(c, text(d, "face"));
					used.put(on, new long[]{tick});
					t.marks.add(new Mark(part, tick, Kind.CLICK, on, id(text(d, "held")), feet));
				}
				case "blockChange" -> {
					JsonElement e = o.get("data");
					if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() < 3) { t.unread++; break; }
					JsonArray a = e.getAsJsonArray();
					Cell c = cell(a.get(0));
					if (c == null || !a.get(2).isJsonPrimitive()) { t.unread++; break; }
					String now = id(a.get(2).getAsString()), was = a.get(1).isJsonPrimitive() ? id(a.get(1).getAsString()) : "";
					long[] press = used.remove(c);
					if (!empty(now)) { if (press != null && tick - press[0] <= 10) t.marks.add(new Mark(part, tick, Kind.PLACE, c, now, feet)); }
					else if (!empty(was)) gone.add(new Object[]{part, tick, c, was, feet, struck.get(c) == null ? -1L : struck.get(c)[0]});
				}
				default -> {
					String low = action.toLowerCase(Locale.ROOT);
					Cell c = d == null ? cell(o.get("target")) : cell(d.get("target") != null ? d.get("target") : d.get("pos"));
					if (c != null && (low.contains("attack") || low.contains("break") || low.contains("destroy") || low.contains("dig"))) {
						strikes = true;
						struck.put(c, new long[]{tick});
						t.marks.add(new Mark(part, tick, Kind.STRIKE, c, action, feet));
					} else if (b == null) t.other.merge(action, 1, Integer::sum);
				}
			}
		}
		for (Object[] g : gone) {
			long tick = (Long) g[1], hit = (Long) g[5];
			Cell c = (Cell) g[2];
			double[] f = (double[]) g[4];
			String was = (String) g[3];
			boolean his = strikes ? hit >= 0 && tick - hit <= 900 : !was.endsWith("_leaves") && (f == null || Math.hypot(Math.hypot(f[0] - c.x() - .5, f[2] - c.z() - .5), f[1] + 1.6 - c.y() - .5) <= 6);
			if (his) t.marks.add(new Mark((Integer) g[0], tick, Kind.BREAK, c, was, f));
		}
		t.marks.sort(Comparator.comparingLong(Mark::tick));
		t.count();
		return t;
	}
	private static Cell side(Cell c, String face) {
		return switch (face == null ? "" : face.toUpperCase(Locale.ROOT)) {
			case "UP" -> c.plus(0, 1, 0);
			case "DOWN" -> c.plus(0, -1, 0);
			case "NORTH" -> c.plus(0, 0, -1);
			case "SOUTH" -> c.plus(0, 0, 1);
			case "WEST" -> c.plus(-1, 0, 0);
			case "EAST" -> c.plus(1, 0, 0);
			default -> c;
		};
	}
	/** Moves, turns and idle ticks out of the moments of the body, where there is one for nearly every tick. */
	private void count() {
		long ticks = 0, idle = 0, turned = 0, moved = 0;
		double blocks = 0;
		int thin = 0;
		Set<Long> busy = new HashSet<>();
		for (Mark m : marks) busy.add(m.tick);
		for (int i = 1; i < bodies.size(); i++) {
			Body a = bodies.get(i - 1), b = bodies.get(i);
			long d = b.tick - a.tick;
			if (d <= 0 || a.part != b.part) continue;
			if (d > 5) { thin++; continue; }
			double way = Math.hypot(b.at[0] - a.at[0], b.at[2] - a.at[2]), turn = Stance.angle(a.at[3], a.at[4], b.at[3], b.at[4]);
			ticks += d;
			boolean go = way > .02 * d, look = turn > .3;
			if (go) moved += d;
			if (look) turned += d;
			if (!go && !look && !busy.contains(b.tick)) idle += d;
			if (way < 20) blocks += way; // further in a moment is a teleport
		}
		if (ticks > 100 && thin * 5L < bodies.size()) pace = new Pace(ticks, idle, turned, moved, -1, blocks);
	}

	/**
	 * The bot's own two logs. decisions.jsonl: "broke" (a block seen gone, with id and place) and "pace" (sums of the last ticks) are what counts here. placements.jsonl: every placement with the block that was seen afterwards.
	 * The ticks of a placement come from its clock (t, in milliseconds), set against a decision near it.
	 */
	public static Trace bot(String name, Iterable<String> decisions, Iterable<String> placements) {
		Trace t = new Trace(name);
		long ticks = 0, idle = 0, turned = 0, moved = 0, held = 0;
		double blocks = 0;
		boolean paced = false;
		TreeMap<Long, long[]> clock = new TreeMap<>(); // time of day to {tick, part}
		int part = 0;
		long last = -1, shift = 0;
		for (String line : decisions) {
			if (line == null || line.isBlank()) continue;
			JsonObject o;
			try { o = JsonParser.parseString(line).getAsJsonObject(); } catch (RuntimeException e) { t.unread++; continue; }
			Double tick = num(o, "tick"), ms = num(o, "t");
			if (tick == null) continue;
			long n = tick.longValue();
			if (n + shift < last) { shift = last + 200 - n; part++; } // another run began and counts from 0 again
			n += shift;
			last = n;
			if (ms != null) clock.put(ms.longValue(), new long[]{n, part});
			if (o.has("broke")) {
				Cell c = cell(o.get("broke"));
				if (c != null) t.marks.add(new Mark(part, n, Kind.BREAK, c, text(o, "id") == null ? "" : text(o, "id"), body(o)));
			}
			if (o.has("pace")) {
				paced = true;
				ticks += n(o, "pace");
				idle += n(o, "idle");
				turned += n(o, "turned");
				moved += n(o, "moved");
				held += n(o, "held");
				blocks += num(o, "blocks") == null ? 0 : num(o, "blocks");
			}
		}
		for (String line : placements) {
			if (line == null || line.isBlank()) continue;
			JsonObject o;
			try { o = JsonParser.parseString(line).getAsJsonObject(); } catch (RuntimeException e) { t.unread++; continue; }
			Cell c = cell(o.get("pos"));
			Double ms = num(o, "t");
			if (c == null || ms == null || clock.isEmpty()) continue;
			var near = clock.floorEntry(ms.longValue());
			if (near == null) near = clock.firstEntry();
			int in = (int) near.getValue()[1]; // the run it belongs to: otherwise blocks broken and placed in one run would never count as one piece of work
			long n = near.getValue()[0] + Math.round((ms - near.getKey()) / 50);
			t.marks.add(new Mark(in, n, Kind.CLICK, c, id(text(o, "intended")), body(o)));
			if (!o.has("failure") && id(text(o, "intended")).equals(id(text(o, "observed")))) t.marks.add(new Mark(in, n, Kind.PLACE, c, id(text(o, "observed")), body(o)));
		}
		t.marks.sort(Comparator.comparingLong(Mark::tick));
		if (paced) t.pace = new Pace(ticks, idle, turned, moved, held, blocks);
		return t;
	}
	private static long n(JsonObject o, String k) { Double d = num(o, k); return d == null ? 0 : d.longValue(); }
}
