package blueprint.mod.core.run;

import com.google.gson.*;
import java.util.*;
import java.util.regex.*;

/**
 * A workflow written down in a JSON file: a list of steps that is read once, checked completely, and then carried out by ScriptRun. Nothing runs from a file with a mistake in it.
 * What the words mean is in docs/WORKFLOW-FILES.md.
 */
public final class Script {
	public static final int MOST_STEPS = 500, DEEPEST = 8, MOST_TURNS = 10_000;
	/** Ticks a step may take when the file does not say: two hours. The longest it may say is a day. */
	static final int USUAL = 144_000, LONGEST = 1_728_000;
	/** What the bag can hold of one thing. */
	private static final int BAG = 2304;
	private static final Set<String> EVENTS = names(Events.Type.values());

	/** The words a step begins with, and what else may stand in it. */
	public enum Verb {
		GATHER("count have"), MINE("count have"), CRAFT("count have"), SMELT("count have"), FETCH("count have"), STORE("into except"), BUILD("at get_material"), REPAIR("extras"), CHECK_FARM(""), SELL("stacks"),
		READ(""), EAT(""), REST(""), GO_TO(""), WAIT_EVENT("of"), WAIT(""), WAIT_FOR(""), SAY(""), STOP(""), DONE(""), IF("then else"), REPEAT("steps"), UNTIL("steps at_most");
		final List<String> keys;
		Verb(String keys) { this.keys = keys.isEmpty() ? List.of() : List.of(keys.split(" ")); }
		public String word() { return name().toLowerCase(Locale.ROOT); }
		/** One that is work for the character or the shop: it can fail and be tried again. */
		public boolean work() { return ordinal() <= WAIT_EVENT.ordinal(); }
		/** One that raises the number of an item in the bag. */
		public boolean gains() { return ordinal() <= FETCH.ordinal(); }
		private boolean fails() { return work() || this == WAIT_FOR || this == UNTIL; }
	}
	/** what: the item, file, text or place. more: items to leave out. count: pieces, stacks or rounds. total: count is what the bag holds in the end, not what is added. at: a block or null. within: ticks. Lists of steps are numbers for block(); -1: none. */
	public record Step(String where, Verb verb, String what, List<String> more, int count, boolean total, int[] at, boolean flag, int within, int tries, boolean skip, int failed, Test test, int body, int other) {
		@Override public String toString() { return where + ": " + verb.word() + (what.isEmpty() ? "" : " " + what.replace("minecraft:", "")); }
	}

	// ---- conditions ----
	public interface Values {
		/** NaN: not known now. */
		double read(String what, String item);
	}
	public interface Test {
		/** Null: cannot be told now. */
		Boolean is(Values v);
	}
	/** What can be asked about an item, and what about everything else. day, night, raining and failed are 0 or 1. */
	static final Set<String> OF_ITEM = Set.of("count", "chests", "total", "spare"), PLAIN = Set.of("money", "health", "hunger", "free_slots", "level", "minutes", "time", "built", "farm_per_hour"), YES_NO = Set.of("day", "night", "raining", "failed");
	private record Number(String what, String item, String op, double than) implements Test {
		@Override public Boolean is(Values v) {
			double n = v.read(what, item);
			if (Double.isNaN(n)) return null;
			return switch (op) { case "<" -> n < than; case "<=" -> n <= than; case ">" -> n > than; case ">=" -> n >= than; case "!=" -> n != than; default -> n == than; };
		}
	}
	private record Not(Test of) implements Test { @Override public Boolean is(Values v) { Boolean b = of.is(v); return b == null ? null : !b; } }
	/** all: every one of them; otherwise one is enough. */
	private record Many(boolean all, List<Test> of) implements Test {
		@Override public Boolean is(Values v) {
			boolean unknown = false;
			for (Test t : of) { Boolean b = t.is(v); if (b == null) unknown = true; else if (b != all) return !all; }
			return unknown ? null : all;
		}
	}

	/** The message says where in the file and what should stand there. */
	public static final class Mistake extends RuntimeException { Mistake(String where, String what) { super((where.isEmpty() ? "" : where + ": ") + what, null, false, false); } }

	public final String about;
	/** Another text gives another mark: a place in the old steps means nothing in the new ones. */
	public final String mark;
	private final List<List<Step>> blocks = new ArrayList<>();
	/** Every item that is named, and where first. */
	private final Map<String, String> items = new LinkedHashMap<>();
	private final boolean skip;
	private int steps;

	public List<Step> block(int n) { return blocks.get(n); }
	public int blocks() { return blocks.size(); }
	public Map<String, String> items() { return Collections.unmodifiableMap(items); }

	/** Throws Mistake. */
	public static Script parse(String text) {
		String s = text.startsWith("\uFEFF") ? text.substring(1) : text; // some editors put it there
		JsonElement e;
		try { e = JsonParser.parseString(s); }
		catch (JsonParseException | IllegalStateException x) {
			Throwable t = x.getCause() == null ? x : x.getCause();
			Matcher at = Pattern.compile("(.*?) at (line \\d+ column \\d+)", Pattern.DOTALL).matcher(String.valueOf(t.getMessage()));
			throw at.find() ? new Mistake(at.group(2), "this is not JSON: " + at.group(1) + ". Look for a missing comma, quote or bracket just before it") : new Mistake("", "this is not JSON: the end is missing, or a bracket is");
		}
		return new Script(s, e);
	}
	private Script(String text, JsonElement e) {
		if (!e.isJsonObject()) throw new Mistake("", "the file must be { \"steps\": [ ... ] }, not " + say(e));
		JsonObject o = e.getAsJsonObject();
		allowed("", o, List.of("about", "on_fail", "steps"), "the file");
		mark = Integer.toHexString(text.hashCode()) + "-" + text.length();
		about = o.has("about") ? text("", o, "about") : "";
		String f = o.has("on_fail") ? text("", o, "on_fail") : "stop";
		if (!f.equals("stop") && !f.equals("skip")) throw new Mistake("", "\"on_fail\" for the whole file is \"stop\" or \"skip\", not " + say(o.get("on_fail")));
		skip = f.equals("skip");
		if (!o.has("steps")) throw new Mistake("", "\"steps\" is missing: a list of what to do");
		blocks.add(List.of()); // 0 is the outermost list and is filled in when all the others are read
		blocks.set(0, list("", o.get("steps"), 1));
	}

	private List<Step> list(String in, JsonElement e, int deep) {
		if (!e.isJsonArray()) throw new Mistake(in, "a list of steps [ ... ] should stand here, not " + say(e));
		if (deep > DEEPEST) throw new Mistake(in, "steps inside steps go at most " + DEEPEST + " deep");
		if (e.getAsJsonArray().isEmpty()) throw new Mistake(in, "the list of steps is empty");
		List<Step> l = new ArrayList<>();
		for (JsonElement x : e.getAsJsonArray()) l.add(step((in.isEmpty() ? "" : in + " / ") + "step " + (l.size() + 1), x, deep));
		return List.copyOf(l);
	}
	private int block(String in, JsonElement e, int deep) {
		List<Step> l = list(in, e, deep + 1);
		blocks.add(l);
		return blocks.size() - 1;
	}

	private Step step(String in, JsonElement e, int deep) {
		if (e.isJsonNull()) throw new Mistake(in, "nothing stands here: there is a comma too many before it");
		if (!e.isJsonObject()) throw new Mistake(in, "a step looks like { \"gather\": \"oak_log\", \"count\": 64 }, not " + say(e));
		if (++steps > MOST_STEPS) throw new Mistake(in, "a file has at most " + MOST_STEPS + " steps");
		JsonObject o = e.getAsJsonObject();
		Verb verb = null;
		for (Verb v : Verb.values()) if (o.has(v.word())) {
			if (verb != null) throw new Mistake(in, "\"" + verb.word() + "\" and \"" + v.word() + "\" are two steps: give each its own { }");
			verb = v;
		}
		if (verb == null) throw new Mistake(in, "no known work in " + o.keySet() + "; a step begins with one of " + words());
		Verb v = verb;
		List<String> may = new ArrayList<>(List.of(v.word()));
		may.addAll(v.keys);
		if (v.work()) may.addAll(List.of("within", "tries"));
		if (v == Verb.WAIT_FOR) may.add("within");
		if (v.fails()) may.add("on_fail");
		allowed(in, o, may, "a \"" + v.word() + "\" step");

		JsonElement main = o.get(v.word());
		String what = "";
		List<String> more = List.of();
		int count = 1, body = -1, other = -1, within = USUAL;
		boolean total = false, flag = false;
		int[] at = null;
		Test test = null;
		switch (v) {
			case GATHER, MINE, CRAFT, SMELT, FETCH -> {
				what = item(in, main);
				total = o.has("have");
				if (total == o.has("count")) throw new Mistake(in, "say either \"count\" (so many more) or \"have\" (so many in the bag in the end)");
				count = whole(in, o, total ? "have" : "count", 1, BAG);
			}
			case STORE -> {
				String s = text(in, o, v.word());
				boolean all = s.equals("everything");
				what = all ? s : item(in, main);
				if (o.has("into")) at = place(in, "into", o.get("into"));
				if (o.has("except")) {
					if (!all) throw new Mistake(in, "\"except\" goes with \"store\": \"everything\" only");
					if (!o.get("except").isJsonArray()) throw new Mistake(in, "\"except\" is a list of items [\"bread\", \"torch\"], not " + say(o.get("except")));
					more = new ArrayList<>();
					for (JsonElement x : o.getAsJsonArray("except")) more.add(item(in, x));
				}
			}
			case BUILD -> {
				what = text(in, o, v.word());
				if (o.has("at")) at = place(in, "at", o.get("at"));
				if (at != null && what.equals("loaded")) throw new Mistake(in, "\"at\" needs the name of a blueprint file; \"loaded\" is built where it lies");
				flag = !o.has("get_material") || yes(in, o, "get_material");
			}
			case REPAIR -> { what = only(in, o, v, "loaded"); flag = o.has("extras") && yes(in, o, "extras"); }
			case CHECK_FARM -> what = only(in, o, v, "loaded");
			case SELL -> {
				what = text(in, o, v.word());
				what = what.equals("surplus") ? "" : item(in, main);
				if (o.has("stacks")) count = whole(in, o, "stacks", 1, 64);
			}
			case READ -> {
				what = text(in, o, v.word());
				if (!Set.of("money", "chests").contains(what)) throw new Mistake(in, "\"read\" is \"money\" or \"chests\", not " + say(main));
			}
			case EAT, REST -> { if (!yes(in, o, v.word())) throw new Mistake(in, "write \"" + v.word() + "\": true"); }
			case GO_TO -> { if (main.isJsonArray()) at = place(in, v.word(), main); else what = text(in, o, v.word()); }
			case WAIT_EVENT -> {
				what = text(in, o, v.word()).toUpperCase(Locale.ROOT);
				if (!EVENTS.contains(what)) throw new Mistake(in, "no event " + say(main) + "; there are " + String.join(", ", EVENTS));
				if (o.has("of")) more = List.of(text(in, o, "of"));
			}
			case WAIT -> within = time(in, v.word(), main);
			case WAIT_FOR -> test = test(in, main, 0);
			case SAY, STOP, DONE -> what = text(in, o, v.word());
			case IF -> {
				test = test(in, main, 0);
				if (!o.has("then")) throw new Mistake(in, "\"then\" is missing: the steps for when it is so");
				body = block(in + " / then", o.get("then"), deep);
				if (o.has("else")) other = block(in + " / else", o.get("else"), deep);
			}
			case REPEAT, UNTIL -> {
				if (v == Verb.UNTIL) test = test(in, main, 0);
				count = v == Verb.REPEAT ? whole(in, o, v.word(), 1, MOST_TURNS) : o.has("at_most") ? whole(in, o, "at_most", 1, MOST_TURNS) : 100;
				if (!o.has("steps")) throw new Mistake(in, "\"steps\" is missing: what is to be repeated");
				body = block(in, o.get("steps"), deep);
			}
		}
		if (o.has("within")) within = time(in, "within", o.get("within"));
		int tries = o.has("tries") ? whole(in, o, "tries", 1, 20) : v.work() && v != Verb.WAIT_EVENT ? 2 : 1, failed = -1;
		boolean skips = skip;
		if (o.has("on_fail")) {
			JsonElement f = o.get("on_fail");
			skips = f.isJsonPrimitive() && f.getAsString().equals("skip");
			if (f.isJsonArray()) failed = block(in + " / on_fail", f, deep);
			else if (!skips && !(f.isJsonPrimitive() && f.getAsString().equals("stop"))) throw new Mistake(in, "\"on_fail\" is \"stop\", \"skip\" or a list of steps, not " + say(f));
		}
		return new Step(in, v, what, List.copyOf(more), count, total, at, flag, within, tries, skips, failed, test, body, other);
	}

	private static final Pattern COMPARED = Pattern.compile("([a-z_]+)(?:\\s+([a-z0-9_:./-]+))?\\s*(<=|>=|!=|==|=|<|>)\\s*(-?[0-9]+(?:\\.[0-9]+)?)([km]?)");
	private Test test(String in, JsonElement e, int deep) {
		if (deep > DEEPEST) throw new Mistake(in, "conditions inside conditions go at most " + DEEPEST + " deep");
		if (e.isJsonObject()) {
			JsonObject o = e.getAsJsonObject();
			String k = o.size() == 1 ? o.keySet().iterator().next() : "";
			if (k.equals("not")) return new Not(test(in, o.get(k), deep + 1));
			if (!k.equals("all") && !k.equals("any")) throw new Mistake(in, "a condition with { } has one of \"all\", \"any\" or \"not\" in it, not " + o.keySet());
			if (!o.get(k).isJsonArray() || o.getAsJsonArray(k).isEmpty()) throw new Mistake(in, "\"" + k + "\" is a list of conditions [ ... ], not " + say(o.get(k)));
			List<Test> l = new ArrayList<>();
			for (JsonElement x : o.getAsJsonArray(k)) l.add(test(in, x, deep + 1));
			return new Many(k.equals("all"), List.copyOf(l));
		}
		if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new Mistake(in, "a condition looks like \"count iron_ingot >= 64\" or \"night\", not " + say(e));
		String s = e.getAsString().trim().toLowerCase(Locale.ROOT);
		if (YES_NO.contains(s)) return new Number(s, "", ">", 0);
		Matcher m = COMPARED.matcher(s);
		if (!m.matches()) throw new Mistake(in, "cannot read the condition " + say(e) + ": it is \"what < number\" (also <= > >= = !=) or one of " + sorted(YES_NO));
		String what = m.group(1), item = m.group(2);
		if (OF_ITEM.contains(what)) {
			if (item == null) throw new Mistake(in, "\"" + what + "\" needs an item: \"" + what + " iron_ingot >= 64\"");
			item = item(in, new JsonPrimitive(item));
		} else if (!PLAIN.contains(what)) throw new Mistake(in, "no \"" + what + "\" to compare; there are " + sorted(PLAIN) + ", and with an item " + sorted(OF_ITEM));
		else if (item != null) throw new Mistake(in, "\"" + what + "\" takes no item, found \"" + item + "\"");
		return new Number(what, item == null ? "" : item, m.group(3), Double.parseDouble(m.group(4)) * (m.group(5).equals("k") ? 1e3 : m.group(5).equals("m") ? 1e6 : 1));
	}

	// ---- single values ----
	private static void allowed(String in, JsonObject o, List<String> may, String of) {
		for (String k : o.keySet()) if (!may.contains(k)) throw new Mistake(in, "unknown word \"" + k + "\"; " + of + " takes " + String.join(", ", may));
	}
	private static String text(String in, JsonObject o, String key) {
		JsonElement e = o.get(key);
		if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString() || e.getAsString().isBlank()) throw new Mistake(in, "\"" + key + "\" is a text in quotes, not " + say(e));
		return e.getAsString().trim();
	}
	private static boolean yes(String in, JsonObject o, String key) {
		JsonElement e = o.get(key);
		if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw new Mistake(in, "\"" + key + "\" is true or false, not " + say(e));
		return e.getAsBoolean();
	}
	private static String only(String in, JsonObject o, Verb v, String word) { if (!text(in, o, v.word()).equals(word)) throw new Mistake(in, "write \"" + v.word() + "\": \"" + word + "\"; it is always the loaded blueprint"); return word; }
	private static int whole(String in, JsonObject o, String key, int lo, int hi) { return whole(in, "\"" + key + "\"", o.get(key), lo, hi); }
	private static int whole(String in, String name, JsonElement e, int lo, int hi) {
		double d = e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : Double.NaN;
		if (!(d >= lo && d <= hi) || d != Math.rint(d)) throw new Mistake(in, name + " is a whole number from " + lo + " to " + hi + ", not " + say(e));
		return (int) d;
	}
	private static int[] place(String in, String key, JsonElement e) {
		if (!e.isJsonArray() || e.getAsJsonArray().size() != 3) throw new Mistake(in, "\"" + key + "\" is a place [x, y, z], not " + say(e));
		int[] p = new int[3];
		for (int i = 0; i < 3; i++) p[i] = whole(in, "\"" + key + "\", number " + (i + 1) + ",", e.getAsJsonArray().get(i), i == 1 ? -2048 : -30_000_000, i == 1 ? 2048 : 30_000_000);
		return p;
	}
	private String item(String in, JsonElement e) {
		String s = e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString().trim().toLowerCase(Locale.ROOT) : "";
		if (!s.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) throw new Mistake(in, "an item is written like \"iron_ingot\", not " + say(e));
		if (!s.contains(":")) s = "minecraft:" + s;
		items.putIfAbsent(s, in);
		return s;
	}
	private static final Pattern TIME = Pattern.compile("(?:(\\d{1,5})\\s*h)?\\s*(?:(\\d{1,5})\\s*m)?\\s*(?:(\\d{1,6})\\s*s)?");
	/** In ticks. A bare number is seconds. */
	private static int time(String in, String key, JsonElement e) {
		double s = Double.NaN;
		if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) s = e.getAsDouble();
		else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
			Matcher m = TIME.matcher(e.getAsString().trim().toLowerCase(Locale.ROOT));
			if (m.matches()) s = part(m.group(1)) * 3600 + part(m.group(2)) * 60 + part(m.group(3));
		}
		if (!(s >= 1 && s * 20 <= LONGEST)) throw new Mistake(in, "\"" + key + "\" is a time like \"90s\", \"10m\" or \"1h 30m\", from 1 second to 24 hours, not " + say(e));
		return (int) Math.ceil(s * 20);
	}
	private static double part(String s) { return s == null ? 0 : Double.parseDouble(s); }
	private static String say(JsonElement e) {
		String s = e.isJsonNull() ? "nothing" : e.toString();
		return s.length() > 60 ? s.substring(0, 57) + "..." : s;
	}
	private static String words() { return String.join(", ", Arrays.stream(Verb.values()).map(Verb::word).toList()); }
	private static String sorted(Set<String> s) { return String.join(", ", new TreeSet<>(s)); }
	private static Set<String> names(Enum<?>[] of) { Set<String> s = new LinkedHashSet<>(); for (Enum<?> e : of) s.add(e.name()); return s; }
}
