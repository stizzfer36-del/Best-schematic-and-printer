package blueprint.example;

import blueprint.mod.api.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;

/**
 * Works a shift for iron: mines ore by day, smelts it beside other work, puts the ingots into the first marked chest, and waits out the night in a safe place.
 * At the end it offers one spare stack in the auction house, but only when the median price is known.
 */
public final class IronShift implements WorkflowPlugin {
	private static final String ORE = "minecraft:raw_iron", INGOT = "minecraft:iron_ingot";
	static final int GOAL = 256, TRIP = 64;
	private int stored, failed;
	private boolean working, selling;

	@Override public String id() { return "iron-shift"; }
	@Override public String description() { return "Mines, smelts and stores " + GOAL + " iron ingots"; }

	@Override public boolean start(WorkflowHost host) {
		if (host.stores().chests().isEmpty()) { host.status("mark a supply chest first"); return false; }
		try { stored = Integer.parseInt(host.loadState().trim()); } catch (NumberFormatException e) { stored = 0; }
		failed = 0;
		working = selling = false;
		host.control().on(Set.of("HUNGRY", "NIGHT"), e -> host.log(e.type() + " at tick " + e.tick()));
		return true;
	}

	@Override public void tick(WorkflowHost host) {
		if (selling) {
			if (host.trade().busy()) return;
			host.complete("done; " + String.join(" / ", host.trade().answer()));
			return;
		}
		if (host.printerOn()) return;
		if (working) {
			working = false;
			String end = host.lastErrandResult();
			host.log(end);
			if (end.startsWith("stored ")) { stored += Integer.parseInt(end.substring(7).trim()); failed = 0; host.saveState("" + stored); }
			else if (++failed >= 3) { host.stop("three trips came to nothing, the last one: " + end); return; }
		}
		if (stored >= GOAL) { host.saveState(""); if (!offer(host)) host.complete(stored + " ingots stored"); return; }
		double left = host.memory().seconds("plugin iron-shift: trip", "", (GOAL - stored) / (double) TRIP, 15 * 60 * (GOAL - stored) / (double) TRIP);
		working = host.runErrand("iron trip", 36_000, this::trip);
		if (working) host.status(stored + " of " + GOAL + " ingots, about " + Math.round(left / 60) + " min left");
	}

	private String trip(WorkflowActions a) {
		long began = a.run().age();
		Position home = a.me().feet(), chest = a.store().chests().getFirst().at();
		a.memory().remember("iron-shift chest", chest, "ingots go here");
		if (a.world().dark()) {
			Position safe = a.survive().shelter(true);
			if (safe != null) a.body().walkTo(safe);
			a.run().waitFor(Set.of("DAY", "HURT"), "", 12_000);
		}
		List<String> lacking = a.survive().missingFor(true, ORE);
		if (!lacking.isEmpty()) return "not ready: " + String.join(", ", lacking);

		// ore in sight first, then the miner looks for more
		for (var ore : a.world().find("minecraft:iron_ore", 4)) if (a.bag().count(ORE) < TRIP) { a.blocks().mineVein(ore.at(), 16); a.blocks().collectDrops(ore.at()); }
		int more = TRIP - a.bag().count(ORE);
		if (more > 0) a.mine(ORE, more);
		if (!a.body().walkTo(home)) return "could not get home: " + a.body().lastWay();

		int ore = Math.min(TRIP, a.bag().count(ORE)), had = a.bag().count(INGOT);
		if (ore == 0) return "no ore found";
		var load = a.make().startSmelting(INGOT, had + ore);
		if (!load.ok()) return "furnace: " + load.why();
		a.survive().eat(); // the furnace works by itself
		a.bag().merge();
		a.bag().dropJunk();
		if (!a.make().collectSmelted()) return "could not empty the furnace";
		var put = a.store().deposit(chest, INGOT);
		a.memory().measured("trip", "", put.ok(), 1, (a.run().age() - began) / 20.0, 0);
		return put.count() > 0 ? "stored " + put.count() : "the chest took nothing: " + put.why();
	}

	/** One stack at the median, less one in a hundred. */
	private boolean offer(WorkflowHost host) {
		var t = host.trade();
		var price = t.price(INGOT);
		if (t.closed() != null || price == null || !(price.median() > 0) || host.backpack().spare().getOrDefault(INGOT, 0) < 64) return false;
		var r = t.list(INGOT, Math.floor(price.median() * 64 * .99));
		host.log("offer: " + r.why());
		return selling = r.ok();
	}

	@Override public void stop(WorkflowHost host, String why) { host.log("stopped with " + stored + " ingots stored: " + why); }
}
