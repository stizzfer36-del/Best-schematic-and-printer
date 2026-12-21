package blueprint.example;

import blueprint.mod.api.*;
import java.util.*;

/**
 * Builds the loaded blueprint from the marked supply chests: reads the chests, clears the ground, fetches a load, builds, and does so again until nothing is missing.
 * What it cannot find in the chests it gets by itself. It goes on where it stopped, also after a restart of the game.
 */
public final class StockedBuild implements WorkflowPlugin {
	private static final int HOUR = 72_000, LOAD = 24;
	/** The step to do next: "ground", "fetch" or "build". Saved, with the blueprint it belongs to. */
	private String step = "ground", job = "";
	private int stuck;
	private int right;

	@Override public String id() { return "stocked-build"; }
	@Override public String description() { return "Builds the loaded blueprint from the marked chests, load by load"; }

	@Override public boolean start(WorkflowHost host) {
		if (host.blueprints().loaded() == null) { host.status("load a blueprint first"); return false; }
		job = "";
		stuck = 0;
		right = host.blueprints().progress().right();
		String[] saved = host.loadState().split("\n");
		step = saved.length == 2 && saved[1].equals(host.placementKey()) ? saved[0] : "ground";
		host.control().on(Set.of("DIED"), e -> host.stop("the character died" + (e.what().isEmpty() ? "" : ", by " + e.what())));
		host.status("next: " + step);
		return true;
	}

	@Override public void tick(WorkflowHost host) {
		if (host.printerOn()) return;
		if (!job.isEmpty()) { // the errand that was started is over
			String end = host.lastErrandResult();
			boolean ok = end.startsWith("ok");
			host.log(job + ": " + end);
			next(host, ok);
			if (stuck >= 3) { host.stop(job + " failed three times: " + end); return; }
			job = "";
		}
		var p = host.blueprints().progress();
		if (p.missing() + p.wrong() + p.settings() == 0 && p.unseen() == 0 && p.all() > 0) { host.saveState(""); host.complete("built, " + p.right() + " blocks"); return; }
		long minutes = Math.round(host.blueprints().estimateSeconds() / 60);
		if (switch (step) {
			case "ground" -> host.runErrand(step, HOUR, this::ground);
			case "fetch" -> host.runErrand(step, HOUR, this::fetch);
			default -> host.runBuildErrand(step, 10 * HOUR, this::build);
		}) {
			job = step;
			host.status(step + ", " + Math.round(p.part() * 100) + "% stands, about " + minutes + " min of placing left");
		} else if (!host.lastErrandResult().isEmpty()) host.status(host.lastErrandResult()); // "not started: ..."
	}
	/** Ground once, then loads and building in turn. Three turns without a new block are enough. */
	private void next(WorkflowHost host, boolean ok) {
		int now = host.blueprints().progress().right();
		if (job.equals("build") && now > right || job.equals("ground") && ok) stuck = 0;
		else if (!ok) stuck++;
		right = Math.max(right, now);
		step = job.equals("ground") ? ok ? "fetch" : "ground" : job.equals("fetch") ? "build" : "fetch";
		host.saveState(step + "\n" + host.placementKey());
	}

	private String ground(WorkflowActions a) {
		var r = a.blueprint().prepareGround();
		return (r.ok() ? "ok " : "not all ") + r.count() + " dug " + r.why();
	}
	/** As many whole stacks as fit, the most wanted first. */
	private String fetch(WorkflowActions a) {
		a.survive().eat();
		a.bag().merge();
		a.store().readAll();
		Map<String, Integer> lacking = a.blueprint().lacking(), load = new LinkedHashMap<>();
		int slots = Math.min(LOAD, a.bag().freeSlots() - 3);
		for (var e : lacking.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).toList()) {
			int there = a.store().total(e.getKey()) - a.bag().count(e.getKey());
			int n = Math.min(Math.min(e.getValue(), there), slots * 64);
			if (n <= 0) continue;
			slots -= (n + 63) / 64;
			load.put(e.getKey(), a.bag().count(e.getKey()) + n);
		}
		if (load.isEmpty()) return "ok, the chests have nothing for this build";
		a.bag().reserve(load); // no other job uses it up on the way
		var r = a.store().withdraw(load);
		return "ok, " + r.count() + " fetched " + r.why();
	}
	private String build(WorkflowActions a) {
		if (a.me().health() < 12) a.survive().rest();
		var r = a.blueprint().build(true);
		a.blocks().removeTemporary();
		return (r.ok() ? "ok " : "stopped after ") + r.count() + " blocks: " + r.why();
	}

	@Override public void stop(WorkflowHost host, String why) { host.log("stopped at " + step + ": " + why); }
}
