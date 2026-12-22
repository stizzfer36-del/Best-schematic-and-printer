package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.run.Script.*;
import blueprint.mod.core.run.ScriptRun.*;
import java.util.*;

/** Workflow files: what they may say, what is told about a mistake, and how they are carried out. */
public final class ScriptTest {
	public static void main(String[] a) {
		mistakes();
		conditions();
		work();
		failures();
		loops();
		waits();
		resume();
		full();
		done(ScriptTest.class);
	}

	private static String steps(String s) { return "{\"steps\":[" + s + "]}"; }
	private static void wrong(String text, String... says) {
		try { Script.parse(text); } catch (Mistake e) {
			for (String s : says) that(e.getMessage().contains(s), "\"" + s + "\" in: " + e.getMessage());
			return;
		}
		throw new AssertionError("accepted: " + text);
	}
	private static void mistakes() {
		wrong("", "not");
		wrong("[]", "\"steps\"");
		wrong("{\"steps\":[\n{\"eat\" true}]}", "line 2", "not JSON");
		wrong("{\"steps\":[{\"eat\":true}", "not JSON");
		wrong("{}", "\"steps\" is missing");
		wrong("{\"steps\":[],\"x\":1}", "unknown word \"x\"", "about, on_fail, steps");
		wrong(steps(""), "empty");
		wrong(steps("{\"eat\":true},"), "step 2", "comma too many");
		wrong(steps("{\"eat\":true},{\"dig\":\"stone\"}"), "step 2", "[dig]", "gather, mine");
		wrong(steps("{\"mine\":\"raw_iron\",\"craft\":\"stick\"}"), "two steps");
		wrong(steps("{\"mine\":\"raw_iron\"}"), "\"count\"", "\"have\"");
		wrong(steps("{\"mine\":\"raw_iron\",\"count\":64,\"have\":3}"), "either");
		wrong(steps("{\"mine\":\"raw_iron\",\"cuont\":64}"), "\"cuont\"", "count, have, within, tries, on_fail");
		wrong(steps("{\"mine\":\"raw_iron\",\"count\":1.5}"), "1 to 2304", "1.5");
		wrong(steps("{\"mine\":\"raw_iron\",\"count\":99999}"), "1 to 2304");
		wrong(steps("{\"mine\":\"raw iron\",\"count\":9}"), "written like");
		wrong(steps("{\"if\":\"night\"}"), "\"then\" is missing");
		wrong(steps("{\"if\":\"night\",\"then\":[{\"rest\":true},{\"wait\":\"soon\"}]}"), "step 1 / then / step 2", "\"10m\"", "\"soon\"");
		wrong(steps("{\"if\":\"iron > 3\",\"then\":[{\"rest\":true}]}"), "no \"iron\"", "money", "count");
		wrong(steps("{\"if\":\"count > 3\",\"then\":[{\"rest\":true}]}"), "needs an item");
		wrong(steps("{\"if\":\"money dirt > 3\",\"then\":[{\"rest\":true}]}"), "takes no item");
		wrong(steps("{\"if\":{\"every\":[]},\"then\":[{\"rest\":true}]}"), "\"all\"");
		wrong(steps("{\"repeat\":0,\"steps\":[{\"rest\":true}]}"), "1 to 10000");
		wrong(steps("{\"repeat\":100000,\"steps\":[{\"rest\":true}]}"), "1 to 10000");
		wrong(steps("{\"wait\":\"25h\"}"), "24 hours");
		wrong(steps("{\"wait\":\"\"}"), "24 hours");
		wrong(steps("{\"wait_event\":\"RAIN\"}"), "no event", "CROP_RIPE");
		wrong(steps("{\"go_to\":[1,2]}"), "[x, y, z]");
		wrong(steps("{\"eat\":true,\"on_fail\":\"again\"}"), "\"skip\"");
		wrong(steps("{\"say\":\"x\",\"tries\":3}"), "unknown word \"tries\"");
		wrong(steps("{\"store\":\"dirt\",\"except\":[\"bread\"]}"), "everything");
		String deep = "{\"rest\":true}";
		for (int i = 0; i < 9; i++) deep = "{\"repeat\":2,\"steps\":[" + deep + "]}";
		wrong(steps(deep), "at most 8 deep");
		wrong(steps("{\"rest\":true}" + ",{\"rest\":true}".repeat(500)), "at most 500");
		Script s = Script.parse("\uFEFF" + steps("{\"gather\":\"Oak_Log\",\"count\":64,\"within\":\"1h 30m\"}, // a remark\n{\"if\":\"chests mod:thing<=2.5k\",\"then\":[{\"wait\":90}]}"));
		same(108_000, s.block(0).get(0).within(), "an hour and a half");
		same(1800, s.block(s.block(0).get(1).body()).get(0).within(), "ninety seconds");
		same(Map.of("minecraft:oak_log", "step 1", "mod:thing", "step 2"), s.items(), "every item with its place");
	}

	private static Boolean test(String condition, Map<String, Double> world) { return Script.parse(steps("{\"wait_for\":" + condition + "}")).block(0).get(0).test().is((w, i) -> world.getOrDefault((w + " " + i).trim(), Double.NaN)); }
	private static void conditions() {
		var w = Map.of("money", 1500.0, "count minecraft:dirt", 64.0, "night", 1.0, "day", 0.0);
		same(true, test("\"money > 1k\"", w), "k is a thousand");
		same(false, test("\"count dirt != 64\"", w), "not equal");
		same(true, test("\"count dirt = 64\"", w), "equal");
		same(true, test("\"Night\"", w), "a word alone");
		same(true, test("{\"not\":\"day\"}", w), "not");
		same(null, test("\"health < 5\"", w), "unknown stays unknown");
		same(null, test("{\"not\":\"health < 5\"}", w), "also turned round");
		same(false, test("{\"all\":[\"health < 5\",\"day\"]}", w), "one that is not so is enough");
		same(null, test("{\"all\":[\"health < 5\",\"night\"]}", w), "all, with one unknown");
		same(true, test("{\"any\":[\"health < 5\",\"night\"]}", w), "one that is so is enough");
		same(null, test("{\"any\":[\"health < 5\",\"day\"]}", w), "any, with one unknown");
	}

	/** Work takes five ticks. gives: what a step adds to the bag, -1: it fails. */
	private static final class Fake implements Hands {
		final List<String> did = new ArrayList<>(), said = new ArrayList<>();
		final Map<String, Double> world = new HashMap<>();
		final Deque<Integer> gives = new ArrayDeque<>();
		Step at;
		int left, target;
		@Override public String begin(Step s, int target) {
			did.add(s.verb().word() + (s.what().isEmpty() ? "" : " " + s.what().replace("minecraft:", "")) + (target > 0 ? " " + target : ""));
			at = s; this.target = target; left = 5;
			return null;
		}
		@Override public Answer poll() {
			if (--left > 0) return null;
			int n = gives.isEmpty() ? Integer.MAX_VALUE : gives.poll();
			if (n < 0) return new Answer(false, "no luck");
			if (at.verb().gains()) world.merge("count " + at.what(), (double) Math.min(n, target - (int) read("count", at.what())), Double::sum);
			return n < target ? new Answer(false, "too few") : new Answer(true, "");
		}
		@Override public void say(String t) { said.add(t); }
		@Override public double read(String what, String item) { return world.getOrDefault((what + " " + item).trim(), what.equals("count") ? 0 : Double.NaN); }
	}
	private static int go(ScriptRun r, Hands h, int most) { int n = 0; while (n < most && r.tick(h) == End.RUNNING) n++; return n; }

	private static void work() {
		Fake h = new Fake();
		h.world.put("count minecraft:raw_iron", 10.0);
		var r = new ScriptRun(Script.parse(steps("{\"mine\":\"raw_iron\",\"count\":64},{\"craft\":\"stick\",\"have\":8},{\"craft\":\"stick\",\"have\":4},{\"store\":\"raw_iron\"},{\"say\":\"hello\"},{\"done\":\"well\"},{\"rest\":true}")), "");
		go(r, h, 1000);
		same(List.of("mine raw_iron 74", "craft stick 8", "store raw_iron"), h.did, "so many more, so many in all, and nothing for what is there");
		same(List.of("hello"), h.said, "said");
		same(End.DONE, r.end(), "over");
		same("well", r.why(), "its own last word");
		same("", r.save(), "nothing left to go on with");
	}

	private static void failures() {
		Fake h = new Fake();
		h.gives.addAll(List.of(30, 1000));
		var r = new ScriptRun(Script.parse(steps("{\"mine\":\"coal\",\"count\":64}")), "");
		that(go(r, h, 1000) > ScriptRun.PAUSE, "a rest before the second try");
		same(List.of("mine coal 64", "mine coal 64"), h.did, "the second try is for what is missing, not for as many again");
		same(End.DONE, r.end(), "the second try did it");

		h = new Fake();
		h.gives.addAll(List.of(-1, -1, -1));
		r = new ScriptRun(Script.parse(steps("{\"eat\":true,\"tries\":3},{\"rest\":true}")), "");
		go(r, h, 5000);
		same(End.STOPPED, r.end(), "it stops when nothing else is said");
		same("step 1: eat: no luck", r.why(), "where and why");
		var again = new ScriptRun(Script.parse(steps("{\"eat\":true,\"tries\":3},{\"rest\":true}")), r.save());
		go(again, h, 5000);
		same(List.of("eat", "eat", "eat", "eat", "rest"), h.did, "Start takes up the step that failed");

		h = new Fake();
		h.gives.addAll(List.of(-1, -1, 0));
		r = new ScriptRun(Script.parse(steps("{\"eat\":true,\"tries\":1,\"on_fail\":\"skip\"},{\"if\":\"failed\",\"then\":[{\"say\":\"hungry\"}]},{\"eat\":true,\"tries\":1,\"on_fail\":[{\"rest\":true},{\"say\":\"rested\"}]},{\"if\":\"failed\",\"then\":[{\"say\":\"no\"}]},{\"repair\":\"loaded\"}")), "");
		go(r, h, 5000);
		same(List.of("eat", "eat", "rest", "repair loaded"), h.did, "steps for a failure, then on");
		that(h.said.contains("hungry") && h.said.contains("rested") && !h.said.contains("no"), "failed is about the step before: " + h.said);
		same(End.DONE, r.end(), "done all the same");

		h = new Fake();
		h.gives.add(-1);
		r = new ScriptRun(Script.parse("{\"on_fail\":\"skip\",\"steps\":[{\"eat\":true,\"tries\":1},{\"rest\":true}]}"), "");
		go(r, h, 500);
		same(End.DONE, r.end(), "one rule for the whole file");
		h = new Fake();
		r = new ScriptRun(Script.parse(steps("{\"if\":\"money < 5\",\"then\":[{\"rest\":true}],\"else\":[{\"stop\":\"rich\"}]}")), "");
		go(r, h, 500);
		same("rich", r.why(), "what is not known counts as not so");
		that(h.said.getFirst().contains("cannot be told"), "and that is said");
		same("", r.save(), "a stop that was written down begins anew");
	}

	private static void loops() {
		Fake h = new Fake();
		h.world.put("chests minecraft:dirt", 0.0);
		var r = new ScriptRun(Script.parse(steps("{\"repeat\":3,\"steps\":[{\"eat\":true},{\"repeat\":2,\"steps\":[{\"rest\":true}]}]},{\"say\":\"end\"}")), "");
		for (int i = 0; i < 40; i++) r.tick(h);
		that(r.doing().startsWith("round 2 of 3, "), "the rounds are shown: " + r.doing());
		go(r, h, 5000);
		same("eat rest rest ".repeat(3).trim(), String.join(" ", h.did), "three rounds of two");
		r = new ScriptRun(Script.parse(steps("{\"until\":\"count dirt >= 30\",\"steps\":[{\"gather\":\"dirt\",\"count\":10}]}")), "");
		h.did.clear();
		go(r, h, 5000);
		same(List.of("gather dirt 10", "gather dirt 20", "gather dirt 30"), h.did, "as long as it takes, each round anew");
		r = new ScriptRun(Script.parse(steps("{\"until\":\"night\",\"at_most\":4,\"steps\":[{\"say\":\"round\"}],\"on_fail\":\"skip\"},{\"if\":\"failed\",\"then\":[{\"stop\":\"never dark\"}]}")), "");
		h.said.clear();
		int n = go(r, h, 5000);
		same(4L, h.said.stream().filter("round"::equals).count(), "not for ever");
		that(n >= 3 * ScriptRun.GAP, "and not all in one tick");
		same("never dark", r.why(), "at_most is a failure like others");
		String idle = "{\"say\":\"x\"}";
		for (int i = 0; i < 3; i++) idle = "{\"repeat\":10000,\"steps\":[" + idle + "]}";
		r = new ScriptRun(Script.parse(steps(idle)), "");
		go(r, h, 10_000_000);
		that(r.end() == End.STOPPED && r.why().contains("100000 steps"), "a loop without work ends: " + r.why());
	}

	private static void waits() {
		Fake h = new Fake();
		near(100, go(new ScriptRun(Script.parse(steps("{\"wait\":5}")), ""), h, 1000), 1, "five seconds");
		h.world.put("day", 0.0);
		var r = new ScriptRun(Script.parse(steps("{\"wait_for\":\"day\",\"within\":\"1m\"}")), "");
		for (int i = 0; i < 100; i++) r.tick(h);
		same(End.RUNNING, r.end(), "still night");
		h.world.put("day", 1.0);
		that(go(r, h, 1000) <= 20 && r.end() == End.DONE, "within a second of the morning");
		h.world.put("day", 0.0);
		r = new ScriptRun(Script.parse(steps("{\"wait_for\":\"day\",\"within\":\"1m\"}")), "");
		near(1200, go(r, h, 5000), 2, "a minute and no longer");
		same(End.STOPPED, r.end(), "too late");
	}

	/** "store everything" is done only when a chest took something, or when there was nothing to put away. */
	private static void full() {
		Script.Step put = Script.parse(steps("{\"store\":\"everything\",\"into\":[1,2,3]}")).block(0).getFirst();
		for (String said : List.of("deposit:", "deposit: dirtx64", ScriptPlugin.STUCK + ", the chests are full or out of reach")) {
			var a = (blueprint.mod.api.WorkflowActions) java.lang.reflect.Proxy.newProxyInstance(ScriptTest.class.getClassLoader(), new Class<?>[]{blueprint.mod.api.WorkflowActions.class}, (p, m, x) -> m.getName().equals("depositAll") ? said : null);
			that(ScriptPlugin.store(a, put).startsWith(said.startsWith(ScriptPlugin.STUCK) ? "no: " : "ok: "), said);
		}
	}
	private static void resume() {
		String text = steps("{\"eat\":true},{\"repeat\":3,\"steps\":[{\"if\":\"count dirt >= 0\",\"then\":[{\"gather\":\"dirt\",\"count\":50}]}]},{\"rest\":true}");
		Fake whole = new Fake();
		go(new ScriptRun(Script.parse(text), ""), whole, 5000);
		for (int cut = 0; cut < 60; cut++) { // stopped after every tick once, and taken up from what was written down
			Fake h = new Fake();
			var r = new ScriptRun(Script.parse(text), "");
			for (int i = 0; i < cut; i++) r.tick(h);
			if (r.end() != End.RUNNING) break;
			h.world.merge("count minecraft:dirt", h.at != null && h.at.verb() == Verb.GATHER && h.left > 0 ? 7.0 : 0.0, Double::sum); // part of it was there already
			var s = new ScriptRun(Script.parse(text), r.save());
			go(s, h, 5000);
			same(End.DONE, s.end(), "cut after " + cut);
			same(150.0, h.world.get("count minecraft:dirt"), "neither too much nor too little, cut after " + cut);
			same("rest", h.did.getLast(), "to the end");
		}
		var r = new ScriptRun(Script.parse(text), "");
		Fake h = new Fake();
		for (int i = 0; i < 20; i++) r.tick(h);
		String at = r.save();
		that(!r.changed() && new ScriptRun(Script.parse(text), at).resumed(), "in the middle");
		that(!new ScriptRun(Script.parse(text + " "), at).resumed(), "another text begins anew");
		for (String bad : List.of("{", "null", "{}", "7", "{\"mark\":\"" + Script.parse(text).mark + "\",\"frames\":[{\"block\":9}]}", "{\"mark\":\"" + Script.parse(text).mark + "\",\"frames\":[null]}")) that(!new ScriptRun(Script.parse(text), bad).resumed(), "not to be used: " + bad);
	}
}
