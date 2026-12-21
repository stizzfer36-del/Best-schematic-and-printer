package blueprint.mod.api;

import static blueprint.mod.core.Check.*;
import blueprint.example.*;
import blueprint.mod.api.BlueprintReads.*;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.io.StringWriter;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import javax.tools.ToolProvider;

/** The plugin API stands by itself, older plugins fit it, and the two example plugins do their work with it. */
public final class PluginApiTest {
	public static void main(String[] a) throws Exception {
		pure();
		old();
		alone();
		stockedBuild();
		ironShift();
		done(PluginApiTest.class);
	}

	// ---- nothing but plain Java and the API itself ----
	private static void plain(Type t, String where) {
		switch (t) {
			case Class<?> c when c.isArray() -> plain(c.getComponentType(), where);
			case Class<?> c -> that(c.isPrimitive() || c.getName().startsWith("java.") || c.getPackageName().equals("blueprint.mod.api"), where + " shows " + c.getName());
			case ParameterizedType p -> { plain(p.getRawType(), where); for (Type x : p.getActualTypeArguments()) plain(x, where); }
			default -> { }
		}
	}
	private static void pure() throws Exception {
		Path in = Path.of(WorkflowHost.class.getProtectionDomain().getCodeSource().getLocation().toURI()).resolve("blueprint/mod/api");
		int n = 0;
		try (var l = Files.list(in)) {
			for (Path p : l.toList()) {
				String s = p.getFileName().toString().replace(".class", "");
				if (s.startsWith("Fake") || s.startsWith("PluginApiTest")) continue;
				Class<?> c = Class.forName("blueprint.mod.api." + s);
				for (Method m : c.getDeclaredMethods()) { if (m.isSynthetic() || Modifier.isPrivate(m.getModifiers())) continue; plain(m.getGenericReturnType(), s + "." + m.getName()); for (Type t : m.getGenericParameterTypes()) plain(t, s + "." + m.getName()); }
				if (c.isRecord()) for (var r : c.getRecordComponents()) plain(r.getGenericType(), s + "." + r.getName());
				n++;
			}
		}
		that(n > 40, "the whole API was looked at: " + n);
	}

	// ---- plugins from before ----
	private static Set<String> must(Class<?> c) { return Arrays.stream(c.getMethods()).filter(m -> Modifier.isAbstract(m.getModifiers())).map(Method::getName).collect(Collectors.toCollection(TreeSet::new)); }
	private static void old() throws Exception {
		same(new TreeSet<>(Set.of("count", "supply", "obtain", "depositAll", "withdraw")), must(WorkflowActions.class), "nothing new has to be implemented");
		same(new TreeSet<>(Set.of("pluginId", "placementKey", "placementOrigin", "playerName", "printerOn", "printerStatus", "startPrinter", "runErrand", "lastErrandResult", "log", "reply", "status", "complete", "stop", "loadState", "saveState", "commandTree", "sendCommand", "chat", "messageCount", "messagesSince", "bag", "blueprintNeed", "count")), must(WorkflowHost.class), "of the host neither");
		same(new TreeSet<>(Set.of("id", "start", "tick", "stop")), must(WorkflowPlugin.class), "a plugin is what it was");
		WorkflowErrand lambda = x -> x.supply("minecraft:bread", 8) ? "ok" : "no bread";
		WorkflowActions few = new WorkflowActions() {
			@Override public int count(String id) { return 0; }
			@Override public boolean supply(String id, int n) { return n == 8; }
			@Override public boolean obtain(String id, int n) { return false; }
			@Override public String depositAll(List<int[]> chests, Set<String> skip) { return ""; }
			@Override public String withdraw(Map<String, Integer> wanted) { return ""; }
		};
		same("ok", lambda.run(few), "an errand from before");
		throwing(UnsupportedOperationException.class, few::blocks, "a host without the new subjects says so");
	}
	/** The examples as a plugin writer compiles them: with the API's sources and nothing else. */
	private static void alone() throws Exception {
		List<String> args = new ArrayList<>(List.of("-proc:none", "-nowarn", "-cp", Files.createTempDirectory("none").toString(), "-d", Files.createTempDirectory("alone").toString()));
		for (String d : List.of("src/main/java/blueprint/mod/api", "src/core-test/java/blueprint/example")) try (var l = Files.list(Path.of(d))) { l.forEach(p -> args.add(p.toString())); }
		var err = new java.io.ByteArrayOutputStream();
		same(0, ToolProvider.getSystemJavaCompiler().run(null, null, err, args.toArray(String[]::new)), "the examples need only the API: " + err);
	}

	// ---- the examples at work ----
	/** Runs an errand at once and keeps its answer, like the mod does over many ticks. */
	private static final class Mod {
		final List<String> calls = new ArrayList<>(), log = new ArrayList<>();
		final Fake host = new Fake("host", calls), actions = new Fake("a", calls);
		String last = "", state = "", over;
		WorkflowHost now;
		Mod() {
			var control = new Fake("control", calls).on("on", x -> (RunControl.Listener) () -> { });
			host.on("log", x -> { log.add((String) x[0]); return null; }).on("lastErrandResult", x -> last).on("loadState", x -> state).on("saveState", x -> { state = (String) x[0]; return null; }).with("placementKey", "home|house")
				.on("complete", x -> { over = "complete: " + x[0]; return null; }).on("stop", x -> { over = "stop: " + x[0]; return null; }).with("control", control.as(RunControl.class));
			host.on("runErrand", x -> errand((WorkflowErrand) x[x.length - 1])).on("runBuildErrand", x -> errand((WorkflowErrand) x[2]));
		}
		private boolean errand(WorkflowErrand e) { try { last = e.run(actions.as(WorkflowActions.class)); } catch (Exception t) { last = "error: " + t; } return true; }
		String run(WorkflowPlugin p, int most) {
			now = host.as(WorkflowHost.class);
			that(p.start(now), p.id() + " starts");
			for (int i = 0; i < most && over == null; i++) p.tick(now);
			return over;
		}
	}
	private static Result ok(int n) { return new Result(true, n, ""); }

	private static void stockedBuild() {
		Mod m = new Mod();
		int[] built = {0}, bag = {0}, chest = {200};
		Position p = new Position(1, 2, 3);
		var plan = new Fake("plan", m.calls).with("loaded", new BlueprintView("house.litematic", "house", "litematic", p, 0, "none", "all", 0, 200, p, p, List.of(), List.of()))
			.on("progress", x -> new ProgressView(200, built[0], 200 - built[0], 0, 0, 0, 0)).on("lacking", x -> Map.of("minecraft:stone", 200 - built[0] - bag[0])).with("prepareGround", ok(5))
			.on("build", x -> { int n = Math.min(bag[0], 200 - built[0]); bag[0] -= n; built[0] += n; return new Result(built[0] == 200, n, "out of stone"); });
		m.host.with("blueprints", plan.as(BlueprintApi.class));
		m.actions.with("blueprint", plan.as(BlueprintApi.class)).with("survive", new Fake("survive", m.calls).as(SurviveApi.class)).with("blocks", new Fake("blocks", m.calls).as(BlocksApi.class)).with("me", new Fake("me", m.calls).with("health", 20.0).as(MeApi.class))
			.with("bag", new Fake("bag", m.calls).with("freeSlots", 5).on("count", x -> bag[0]).as(BagApi.class))
			.with("store", new Fake("store", m.calls).on("total", x -> bag[0] + chest[0]).on("withdraw", x -> { int n = ((Map<String, Integer>) x[0]).get("minecraft:stone") - bag[0]; bag[0] += n; chest[0] -= n; return ok(n); }).as(StoreApi.class));
		same("complete: built, 200 blocks", m.run(new StockedBuild(), 40), "builds it load by load");
		same(1L, m.calls.stream().filter("plan.prepareGround"::equals).count(), "ground once");
		same(2L, m.calls.stream().filter("plan.build"::equals).count(), "two loads of two stacks");
		same("", m.state, "nothing left to go on with");
		built[0] = 0;
		Mod n = new Mod();
		n.host.with("blueprints", new Fake("plan", n.calls).with("loaded", plan.as(BlueprintApi.class).loaded()).with("progress", new ProgressView(200, 0, 200, 0, 0, 0, 0)).as(BlueprintApi.class)).on("runErrand", x -> { n.last = "error: x"; return true; });
		same("stop: ground failed three times: error: x", n.run(new StockedBuild(), 40), "it does not try for ever");
	}

	private static void ironShift() {
		Mod m = new Mod();
		int[] ore = {0}, ingots = {0}, chest = {0};
		Position home = new Position(0, 64, 0), box = new Position(3, 64, 0), vein = new Position(9, 12, 4);
		var store = new Fake("store", m.calls).with("chests", List.of(new StoreReads.ChestView(box, 0, Map.of()))).on("deposit", x -> { int n = ingots[0]; ingots[0] = 0; chest[0] += n; return ok(n); });
		var memory = new Fake("memory", m.calls).on("seconds", x -> x[3]).as(MemoryApi.class);
		m.host.with("stores", store.as(StoreApi.class)).with("memory", memory).with("backpack", new Fake("bag", m.calls).with("spare", Map.of("minecraft:iron_ingot", 80)).as(BagReads.class))
			.with("trade", new Fake("trade", m.calls).with("closed", null).with("price", new MarketReads.PriceView("minecraft:iron_ingot", 90, 100, 100, 80, 12, 3, 1, 5)).with("answer", List.of("listed")).on("list", x -> { same(6336.0, x[1], "a stack at the median less one percent"); return ok(64); }).as(TradeApi.class));
		m.actions.with("store", store.as(StoreApi.class)).with("memory", memory).with("me", new Fake("me", m.calls).with("feet", home).as(MeApi.class)).with("run", new Fake("run", m.calls).as(RunActions.class))
			.with("world", new Fake("world", m.calls).with("dark", true).with("find", List.of(new BlockView(vein, "minecraft:iron_ore", "minecraft:iron_ore", Map.of(), false, true, false))).as(WorldApi.class))
			.with("survive", new Fake("survive", m.calls).with("shelter", home).as(SurviveApi.class)).with("body", new Fake("body", m.calls).with("walkTo", true).as(BodyApi.class))
			.with("blocks", new Fake("blocks", m.calls).on("mineVein", x -> { ore[0] += 7; return ok(7); }).as(BlocksApi.class)).on("mine", x -> { ore[0] += (int) x[1]; return x[1]; })
			.with("bag", new Fake("bag", m.calls).on("count", x -> x[0].equals("minecraft:raw_iron") ? ore[0] : ingots[0]).as(BagApi.class))
			.with("make", new Fake("make", m.calls).with("startSmelting", ok(64)).on("collectSmelted", x -> { ingots[0] += ore[0]; ore[0] = 0; return true; }).as(MakeApi.class));
		same("complete: done; listed", m.run(new IronShift(), 40), "the whole shift");
		same(256, chest[0], "all of it in the chest");
		that(m.calls.contains("run.waitFor") && m.calls.contains("survive.shelter"), "it waits out the night");
	}
}
