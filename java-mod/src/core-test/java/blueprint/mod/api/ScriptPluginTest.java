package blueprint.mod.api;

import static blueprint.mod.core.Check.*;
import blueprint.mod.api.BlueprintReads.*;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.run.ScriptPlugin;
import java.nio.file.*;
import java.util.*;

/** Workflow files as plugins: found in the folder, and run with the plugin API alone. */
public final class ScriptPluginTest {
	public static void main(String[] a) throws Exception {
		folder();
		shift();
		farm();
		again();
		done(ScriptPluginTest.class);
	}
	private static Result ok(int n) { return new Result(true, n, ""); }
	private static ScriptPlugin only(String name, String text) throws Exception {
		Path dir = Files.createTempDirectory("wf");
		Files.writeString(dir.resolve(name), text);
		var l = ScriptPlugin.load(dir, List.of());
		same(List.of(), ScriptPlugin.problems(), "no mistakes in " + name);
		return l.getFirst();
	}
	private static ScriptPlugin example(String name) throws Exception { return only(name, Files.readString(Path.of("../docs/workflows").resolve(name))); }

	private static void folder() throws Exception {
		Path dir = Files.createTempDirectory("wf");
		Files.writeString(dir.resolve("good.json"), "{\"about\":\"rests\",\"steps\":[{\"rest\":true}]}");
		Files.writeString(dir.resolve("bad.json"), "{\"steps\":[{\"rest\":true},{\"mine\":\"raw_iron\"}]}");
		Files.writeString(dir.resolve("iron-shift.json"), "128"); // what a plugin from a jar has saved
		Files.writeString(dir.resolve("file_good.json"), "x {}");
		Files.writeString(dir.resolve("two words.json"), "{}");
		Files.write(dir.resolve("old.json"), new byte[]{'{', (byte) 0xE4, '}'});
		Files.writeString(dir.resolve("tower.json"), "{\"steps\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}"); // must not take the game down
		var l = ScriptPlugin.load(dir, List.of("ocean-build", "iron-shift"));
		same(List.of("file:good"), l.stream().map(ScriptPlugin::id).toList(), "only what can run");
		same("rests", l.getFirst().description(), "what it is for");
		same(4, ScriptPlugin.problems().size(), "the others are named: " + ScriptPlugin.problems());
		that(ScriptPlugin.problems().getFirst().startsWith("bad.json: step 2: "), "file and step: " + ScriptPlugin.problems());
		that(ScriptPlugin.problems().get(1).contains("UTF-8"), "the encoding");
	}

	// ---- a small world ----
	private static final Position HOME = new Position(0, 64, 0), BOX = new Position(3, 64, 0);
	private static Map<String, Integer> bag, chest;
	private static List<String> calls, log;
	private static String last, state, over;
	private static Map<String, MemoryApi.PlaceView> places;
	private static boolean dead;
	private static Fake host, actions, plan, trade;
	private static void world() {
		bag = new HashMap<>(); chest = new HashMap<>(); calls = new ArrayList<>(); log = new ArrayList<>(); places = new HashMap<>();
		last = state = ""; over = null; dead = false;
		var chests = List.of(new StoreReads.ChestView(BOX, 1, Map.of()));
		StoreApi store = new Fake("store", calls).with("chests", chests).with("readAll", ok(1)).on("total", x -> { if (x[0].equals("minecraft:nonsense")) throw new IllegalArgumentException("unknown item: " + x[0]); return bag.getOrDefault(x[0], 0) + chest.getOrDefault(x[0], 0); })
			.on("deposit", x -> { int n = Objects.requireNonNullElse(bag.remove(x[1]), 0); chest.merge((String) x[1], n, Integer::sum); return ok(n); })
			.on("withdraw", x -> { int n = Math.min((int) x[1] - bag.getOrDefault(x[0], 0), chest.getOrDefault(x[0], 0)); bag.merge((String) x[0], n, Integer::sum); chest.merge((String) x[0], -n, Integer::sum); return ok(n); }).as(StoreApi.class);
		MeApi me = new Fake("me", calls).with("present", true).with("feet", HOME).with("health", 20.0).with("hunger", 20).on("dead", x -> dead).with("gameMode", "survival").as(MeApi.class);
		MemoryApi memory = new Fake("memory", calls).on("place", x -> places.get(x[0])).on("remember", x -> places.put((String) x[0], new MemoryApi.PlaceView((Position) x[1], "minecraft:overworld", (String) x[2], 1))).on("forget", x -> places.remove(x[0])).as(MemoryApi.class);
		plan = new Fake("plan", calls);
		trade = new Fake("trade", calls).with("closed", null).with("surplusReady", true).with("askBalance", ok(0)).with("balance", 5000.0);
		host = new Fake("host", calls).on("log", x -> { log.add((String) x[0]); return null; }).on("lastErrandResult", x -> last).on("loadState", x -> state).on("saveState", x -> { state = (String) x[0]; return null; }).on("complete", x -> { over = "complete: " + x[0]; return null; })
			.on("stop", x -> { over = "stop: " + x[0]; return null; }).on("status", x -> null).with("me", me).with("memory", memory).with("stores", store).with("backpack", new Fake("bag", calls).on("count", x -> bag.getOrDefault(x[0], 0)).as(BagReads.class))
			.with("world", new Fake("world", calls).with("timeOfDay", 6000).as(WorldApi.class)).on("runErrand", x -> errand(x[2])).on("runBuildErrand", x -> errand(x[2]));
		actions = new Fake("a", calls).with("me", me).with("store", store).on("count", x -> bag.getOrDefault(x[0], 0)).on("mine", x -> { bag.merge((String) x[0], (int) x[1], Integer::sum); return x[1]; }).on("supply", x -> { bag.put((String) x[0], (int) x[1]); return true; })
			.with("survive", new Fake("survive", calls).with("eat", true).as(SurviveApi.class))
			.with("make", new Fake("make", calls).on("smelt", x -> { bag.put((String) x[0], (int) x[1]); bag.remove("minecraft:raw_iron"); return ok(64); }).as(MakeApi.class));
	}
	private static boolean errand(Object body) { try { last = ((WorkflowErrand) body).run(actions.as(WorkflowActions.class)); } catch (Exception t) { last = "error: " + t; } return true; }
	private static String run(ScriptPlugin p, int most) {
		var h = host.with("trade", trade.as(TradeApi.class)).with("blueprints", plan.as(BlueprintApi.class)).as(WorkflowHost.class);
		over = null;
		if (!p.start(h)) return "not started";
		for (int i = 0; i < most && over == null; i++) p.tick(h);
		if (over == null) over = "stop: cut";
		if (over.startsWith("stop")) p.stop(h, over);
		return over;
	}

	private static void shift() throws Exception {
		world();
		List<MarketReads.ListingView> up = new ArrayList<>();
		trade.on("listings", x -> List.copyOf(up)).on("sellSurplus", x -> { up.add(new MarketReads.ListingView(1, (String) x[0], 64, 900)); return ok(64); });
		same("complete: the shift is over", run(example("iron-shift.json"), 5000), "the whole shift");
		same(4L, calls.stream().filter("a.mine"::equals).count(), "four trips");
		same(1, up.size(), "one stack put up");
		same(192, chest.get("minecraft:iron_ingot"), "the rest in the chest");
		same("", state, "nothing left to go on with");
		same(Map.of(), places, "and no mark left in the memory");
	}

	private static void farm() throws Exception {
		world();
		String[] loaded = {null};
		int[] tries = {0};
		var view = new BlueprintView("wheat-starter.litematic", "w", "litematic", HOME, 0, "none", "all", 0, 10, HOME, HOME, List.of(), List.of());
		plan.with("files", List.of("wheat-starter.litematic")).on("loaded", x -> loaded[0] == null ? null : view).on("load", x -> { loaded[0] = (String) x[0]; return ok(10); }).on("build", x -> new Result(++tries[0] > 1, 5, tries[0] > 1 ? "complete" : "out of dirt")).with("progress", new ProgressView(10, 10, 0, 0, 0, 0, 0));
		var farms = new Fake("farms", calls).with("check", new Result(true, 40, "WORKS")).with("last", new FarmReads.FarmView("w", "minecraft:wheat", 40, 50, "WORKS", "", 1)).as(FarmApi.class);
		actions.with("blueprint", plan.as(BlueprintApi.class)).with("farms", farms);
		host.with("farms", farms);
		same("complete: the farm works", run(example("build-and-check-farm.json"), 60_000), "built, checked");
		same(1L, calls.stream().filter("plan.load"::equals).count(), "loaded once, not again for the second try");
		same(3L, calls.stream().filter("farms.check"::equals).count(), "looked at three times");
		plan.with("files", List.of());
		same("not started", run(example("build-and-check-farm.json"), 10), "a blueprint that is not there is found before anything is done");
	}

	private static void again() throws Exception {
		world();
		String text = "{\"steps\":[{\"mine\":\"raw_iron\",\"count\":64},{\"wait\":\"1m\"},{\"mine\":\"coal\",\"count\":10}]}";
		var p = only("two.json", text);
		same("stop: cut", run(p, 100), "stopped in the wait");
		String saved = state;
		same("complete: all steps done", run(p, 5000), "goes on");
		same(List.of(64, 10), List.of(bag.get("minecraft:raw_iron"), bag.get("minecraft:coal")), "nothing twice");
		state = saved; // another world: no mark there
		run(p, 100);
		same(128, bag.get("minecraft:raw_iron"), "from the beginning in another world");
		dead = true;
		that(run(p, 10).startsWith("stop: the character died"), "no work for a dead one");
		dead = false;
		world();
		same("not started", run(only("x.json", "{\"steps\":[{\"mine\":\"nonsense\",\"count\":1}]}"), 10), "an unknown item is found before anything is done");
		same("stop: step 1: mine raw_iron: 0 of 5 in the bag; found no more", dry(only("y.json", "{\"steps\":[{\"mine\":\"raw_iron\",\"count\":5}]}")), "only what is in the bag counts");
	}
	private static String dry(ScriptPlugin p) { world(); actions.on("mine", x -> 5); return run(p, 1000); }
}
