package blueprint.mod.core.run;

import blueprint.mod.api.*;
import blueprint.mod.api.BlueprintReads.BlueprintView;
import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.StoreReads.ChestView;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.run.Script.*;
import blueprint.mod.core.run.ScriptRun.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * A workflow file from the plugins' folder, run as a plugin: it has the plugin API and nothing else, so every gate and limit that holds for a plugin holds for it.
 * The file is read again at every start. Where it was is kept as the plugin's own state, together with a mark in the memory of the world, so that it only goes on in the world it began in.
 */
public final class ScriptPlugin implements WorkflowPlugin, Hands {
	private static final String ID = "file:";
	/** Files in the same folder that begin like this hold where a workflow was. */
	private static final String STATE = "file_";
	private static final int LARGEST = 256 * 1024, MOST = 200, SOON = 1200;
	/** Files that could not be used, and why; for the list of plugins. */
	private static volatile List<String> problems = List.of();
	public static List<String> problems() { return problems; }

	/** Every workflow file in the folder. others: the ids of the plugins from jars, whose saved states lie in the same folder. */
	public static List<ScriptPlugin> load(Path dir, Collection<String> others) {
		Set<String> states = new HashSet<>();
		for (String id : others) states.add(id.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
		List<Path> files = new ArrayList<>();
		List<ScriptPlugin> l = new ArrayList<>();
		List<String> bad = new ArrayList<>();
		try (var ds = Files.newDirectoryStream(dir, "*.json")) {
			for (Path p : ds) if (!states.contains(p.getFileName().toString()) && !p.getFileName().toString().startsWith(STATE)) files.add(p);
		} catch (IOException | DirectoryIteratorException e) { bad.add("the folder: " + e.getMessage()); }
		Collections.sort(files);
		for (Path p : files) {
			String name = p.getFileName().toString();
			try {
				if (l.size() >= MOST) throw new Mistake("", "there are more than " + MOST + " workflow files");
				if (!name.matches("[A-Za-z0-9._-]{1,60}\\.json")) throw new Mistake("", "the file name may only have letters, digits, dots, - and _, at most 60 of them");
				l.add(new ScriptPlugin(p, ID + name.substring(0, name.length() - 5)));
			} catch (IOException | RuntimeException | StackOverflowError e) { bad.add(name + ": " + said(e)); } // one bad file stops neither the others nor the game
		}
		problems = List.copyOf(bad);
		return l;
	}
	private static Script read(Path file) throws IOException {
		if (Files.size(file) > LARGEST) throw new Mistake("", "the file is larger than " + LARGEST / 1024 + " KB");
		return Script.parse(Files.readString(file));
	}
	private static String said(Throwable e) { return e instanceof Mistake ? e.getMessage() : e instanceof java.nio.charset.CharacterCodingException ? "the file must be saved as UTF-8 text" : "cannot be read: " + e; }

	private final Path file;
	private final String id;
	private Script script;
	private ScriptPlugin(Path file, String id) throws IOException { this.file = file; this.id = id; script = read(file); }

	@Override public String id() { return id; }
	@Override public String description() { return script.about; }

	// ---- the plugin ----
	private WorkflowHost host;
	private ScriptRun run;
	private String mark;
	private int sinceSaved;

	@Override public boolean start(WorkflowHost host) {
		this.host = host;
		String no = ready();
		if (no != null) { host.status(no); return false; }
		String name = "workflow " + id, saved = host.loadState();
		int cut = saved.indexOf(' ');
		mark = cut > 0 ? saved.substring(0, cut) : "";
		var place = host.memory().place(name);
		boolean here = place != null && !mark.isEmpty() && place.note().equals(mark);
		run = new ScriptRun(script, here ? saved.substring(cut + 1) : "");
		if (!run.resumed()) {
			mark = Long.toString(System.currentTimeMillis(), 36);
			try { host.memory().remember(name, host.me().feet(), mark); }
			catch (IllegalArgumentException e) { host.log("cannot be taken up again after a stop: " + e.getMessage()); }
		} else host.log("goes on at " + run.doing());
		working = null;
		sinceSaved = 0;
		show();
		return true;
	}
	/** Null, or why it cannot start. */
	private String ready() {
		if (!host.me().present()) return "there is no world yet";
		try { script = read(file); } catch (IOException | RuntimeException | StackOverflowError e) { return "error in " + file.getFileName() + ": " + said(e); }
		for (var e : script.items().entrySet())
			try { host.stores().total(e.getKey()); } catch (IllegalArgumentException x) { return "error in " + file.getFileName() + ": " + e.getValue() + ": " + x.getMessage(); }
		List<String> files = null;
		for (int i = 0; i < script.blocks(); i++) for (Step s : script.block(i)) if (s.verb() == Verb.BUILD && !s.what().equals("loaded")) {
			if (files == null) files = host.blueprints().files();
			if (blueprint(files, s.what()) == null) return "error in " + file.getFileName() + ": " + s.where() + ": no blueprint \"" + s.what() + "\" in the blueprints folder";
		}
		return null;
	}
	/** The ending may be left out where only one file fits. */
	private static String blueprint(List<String> files, String name) {
		if (files.contains(name)) return name;
		List<String> l = files.stream().filter(f -> f.startsWith(name + ".")).toList();
		return l.size() == 1 ? l.getFirst() : null;
	}

	@Override public void tick(WorkflowHost host) {
		this.host = host;
		if (!host.me().present()) return;
		if (host.me().dead()) { run.lostBag(); host.stop("the character died; Start goes on from here"); return; }
		switch (run.tick(this)) {
			case RUNNING -> { if (++sinceSaved >= 100 && run.changed()) save(); if (sinceSaved % 20 == 0) show(); }
			case DONE -> { host.saveState(""); host.memory().forget("workflow " + id); host.complete(run.why()); }
			case STOPPED -> host.stop(run.why());
		}
	}
	@Override public void stop(WorkflowHost host, String why) {
		this.host = host;
		if (ear != null) { ear.off(); ear = null; }
		if (run != null) save();
	}
	private void save() {
		sinceSaved = 0;
		String s = run.save();
		host.saveState(s.isEmpty() ? "" : mark + " " + s);
	}
	private void show() { host.status(run.doing()); }

	// ---- the work ----
	/** Asked once a tick while a step is under way. */
	private interface Look { Answer now(); }
	private Look working;
	private RunControl.Listener ear;

	@Override public Answer poll() { return working.now(); }
	@Override public void say(String text) { host.log(text); }

	@Override public String begin(Step s, int target) {
		working = null;
		try { return start(s, target); }
		catch (IllegalArgumentException e) { return e.getMessage(); }
	}
	private String start(Step s, int target) {
		String id = s.what();
		return switch (s.verb()) {
			case GATHER -> errand(s, a -> held(a, id, target, a.supply(id, target) ? "" : "could not get more"));
			case MINE -> errand(s, a -> { a.mine(id, target - a.count(id)); return held(a, id, target, "found no more"); });
			case CRAFT -> errand(s, a -> { Result r = a.make().craft(id, target - a.count(id)); return held(a, id, target, r.why()); });
			case SMELT -> errand(s, a -> { Result r = a.make().smelt(id, target); return held(a, id, target, r.why()); });
			case FETCH -> errand(s, a -> { Result r = a.store().withdraw(id, target); return held(a, id, target, r.why()); });
			case STORE -> errand(s, a -> store(a, s));
			case BUILD -> build(s);
			case REPAIR -> host.blueprints().loaded() == null ? "no blueprint is loaded" : begun(host.runBuildErrand("repair", s.within(), a -> told(a.blueprint().repair(s.flag()))));
			case CHECK_FARM -> errand(s, a -> told(a.farms().check()));
			case SELL -> sell(s);
			case READ -> id.equals("money") ? money(s) : errand(s, a -> a.store().chests().isEmpty() ? "no: the player has marked no supply chest" : told(a.store().readAll()));
			case EAT -> errand(s, a -> a.survive().eat() || a.me().hunger() >= 14 ? "ok" : "no: nothing to eat");
			case REST -> errand(s, a -> { a.survive().rest(); return "ok"; });
			case GO_TO -> go(s);
			case WAIT_EVENT -> event(s);
			default -> throw new IllegalStateException(s.toString());
		};
	}
	/** The answer of an errand is a line: "ok", "ok: a report" or "no: the reason". Everything else is what the mod says when it was cut off. */
	private String errand(Step s, WorkflowErrand body) { return begun(host.runErrand(s.verb().word(), s.within(), body)); }
	private String begun(boolean ok) {
		if (!ok) { String r = host.lastErrandResult(); return r == null || !r.startsWith("not started") ? "something else is running" : r; }
		working = () -> {
			if (host.printerOn()) return null;
			String r = host.lastErrandResult();
			return r.startsWith("ok") ? new Answer(true, r.length() > 4 ? r.substring(4) : "") : new Answer(false, r.startsWith("no: ") ? r.substring(4) : r);
		};
		return null;
	}
	private static String told(Result r) { return (r.ok() ? "ok" : "no") + (r.why() == null || r.why().isBlank() ? r.ok() ? "" : ": it did not work" : ": " + r.why()); }
	/** Only what is in the bag counts, not what the work said. */
	private static String held(WorkflowActions a, String id, int target, String why) {
		int n = a.count(id);
		return n >= target ? "ok" : "no: " + n + " of " + target + " in the bag" + (why == null || why.isBlank() ? "" : "; " + why);
	}
	/** What depositAll says when there was something to put away and no chest took any of it. */
	public static final String STUCK = "deposit: nothing went in";
	private static String store(WorkflowActions a, Step s) {
		List<Position> to = new ArrayList<>();
		if (s.at() != null) to.add(new Position(s.at()[0], s.at()[1], s.at()[2])); else for (ChestView c : a.store().chests()) to.add(c.at());
		if (to.isEmpty()) return "no: the player has marked no supply chest";
		if (s.what().equals("everything")) {
			String put = a.depositAll(to.stream().map(p -> new int[]{p.x(), p.y(), p.z()}).toList(), Set.copyOf(s.more()));
			return (put.startsWith(STUCK) ? "no: " : "ok: ") + put;
		}
		String why = "";
		for (Position p : to) {
			Result r = a.store().deposit(p, s.what());
			if (r.ok()) return "ok";
			why = r.why();
		}
		return "no: " + why;
	}
	private String build(Step s) {
		BlueprintEdits b = host.blueprints();
		BlueprintView now = b.loaded();
		if (s.what().equals("loaded")) { if (now == null) return "no blueprint is loaded"; }
		else {
			String f = blueprint(b.files(), s.what());
			if (f == null) return "no blueprint \"" + s.what() + "\"";
			Position at = s.at() == null ? null : new Position(s.at()[0], s.at()[1], s.at()[2]);
			if (now == null || !now.file().equals(f) || at != null && !now.origin().equals(at)) { // one that lies there already keeps its place and turn
				Result r = b.load(f, at);
				if (!r.ok()) return r.why();
			}
		}
		return begun(host.runBuildErrand("build", s.within(), a -> told(a.blueprint().build(s.flag() && !a.me().gameMode().equals("creative")))));
	}
	private String go(Step s) {
		Position to = s.at() != null ? new Position(s.at()[0], s.at()[1], s.at()[2]) : null;
		if (to == null) {
			var p = host.memory().place(s.what());
			if (p == null) return "no place \"" + s.what() + "\" is remembered in this world";
			if (!p.dimension().equals(host.world().dimension())) return "\"" + s.what() + "\" is in " + p.dimension();
			to = p.at();
		}
		Position there = to;
		return errand(s, a -> a.body().walkTo(there) ? "ok" : "no: " + a.body().lastWay());
	}
	private String event(Step s) {
		boolean[] came = {false};
		int[] waited = {0};
		String only = s.more().isEmpty() ? "" : s.more().getFirst().toLowerCase(Locale.ROOT);
		ear = host.control().on(Set.of(s.what()), e -> { String w = e.what().toLowerCase(Locale.ROOT); if (only.isEmpty() || w.equals(only) || w.equals("minecraft:" + only)) came[0] = true; });
		working = () -> {
			if (!came[0] && ++waited[0] < s.within()) return null;
			ear.off();
			ear = null;
			return new Answer(came[0], came[0] ? "" : "it did not happen in time");
		};
		return null;
	}

	// ---- money: only what a plugin may do, one thing at a time ----
	private String money(Step s) {
		Result r = host.trade().askBalance();
		if (!r.ok()) return r.why();
		int[] waited = {0};
		working = () -> {
			if (host.trade().busy()) return ++waited[0] < s.within() ? null : new Answer(false, "no answer in time");
			return Double.isNaN(host.trade().balance()) ? new Answer(false, String.join(" / ", host.trade().answer())) : new Answer(true, "");
		};
		return null;
	}
	/** Stack by stack. A stack counts when it stands in the books. */
	private String sell(Step s) {
		TradeApi t = host.trade();
		if (t.closed() != null) return t.closed();
		long began = System.currentTimeMillis();
		int[] up = {0}, asked = {0}, waited = {0};
		working = () -> {
			if (++waited[0] >= s.within()) return new Answer(false, up[0] + " of " + s.count() + " stacks put up in time");
			if (t.busy()) return null;
			if (asked[0] > up[0]) {
				if (t.listings(began).size() < asked[0]) return new Answer(false, up[0] + " of " + s.count() + " stacks put up; " + String.join(" / ", t.answer()));
				up[0]++;
			}
			if (up[0] >= s.count()) return new Answer(true, up[0] + " stacks put up");
			if (!t.surplusReady()) return waited[0] < SOON ? null : new Answer(false, "the blueprint is still being counted");
			Result r = t.sellSurplus(s.what());
			if (!r.ok()) return up[0] > 0 ? new Answer(true, up[0] + " stacks put up; " + r.why()) : new Answer(false, r.why());
			asked[0]++;
			host.log("put up: " + r.why());
			return null;
		};
		return null;
	}

	// ---- what conditions ask ----
	@Override public double read(String what, String item) {
		return switch (what) {
			case "count" -> host.backpack().count(item);
			case "total" -> looked() ? host.stores().total(item) : Double.NaN;
			case "chests" -> looked() ? host.stores().total(item) - host.backpack().count(item) : Double.NaN;
			case "spare" -> host.backpack().spare().getOrDefault(item, 0);
			case "money" -> host.trade().balance();
			case "health" -> host.me().health();
			case "hunger" -> host.me().hunger();
			case "level" -> host.me().xpLevel();
			case "free_slots" -> host.backpack().freeSlots();
			case "time" -> host.world().timeOfDay();
			case "day" -> night() ? 0 : 1;
			case "night" -> night() ? 1 : 0;
			case "raining" -> host.world().raining() ? 1 : 0;
			case "built" -> host.blueprints().loaded() == null ? Double.NaN : 100 * host.blueprints().progress().part();
			case "farm_per_hour" -> { var f = host.farms().last(); yield f == null ? Double.NaN : f.perHour(); }
			default -> Double.NaN;
		};
	}
	/** What is in the chests is only known when one was opened since the game began. */
	private boolean looked() { List<ChestView> l = host.stores().chests(); return l.isEmpty() || l.stream().anyMatch(c -> c.readAt() > 0); }
	/** When monsters come out under a clear sky. */
	private boolean night() { int t = host.world().timeOfDay(); return t >= 13_000 && t < 23_000; }
}
