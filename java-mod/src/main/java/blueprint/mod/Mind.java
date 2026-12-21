package blueprint.mod;

import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.plan.Reserve;
import blueprint.mod.core.run.*;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** What the whole mod knows and remembers in common. Each part keeps its own file in config/blueprintmod/mind; one world or server has its own folder there. */
final class Mind {
	private static final Path ROOT = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("mind");
	/** Times and success of every skill: the same in every world. */
	static final Meter meter = new Meter(ROOT.resolve("skills.json"));
	static final Events events = new Events(Mind::now); // one clock for all: a job counts its own ticks from 0
	/** The parts that belong to one place. Set by enter(), never null. */
	static Ledger ledger = new Ledger(null); static Reserve reserve = new Reserve(); static Path here;
	private static String place = "";
	private Mind() {}
	/** Another world or server: its own book and memory. Called on the game thread, before any job starts there. */
	static void enter(String id) {
		if (id == null || id.equals(place)) return; save(); place = id; here = ROOT.resolve(id.replaceAll("[^A-Za-z0-9._-]", "_")); ledger = new Ledger(here.resolve("ledger.jsonl")); reserve = new Reserve();
		if (!ledger.trouble.isEmpty()) BlueprintMod.LOG.warn("ledger: {}", ledger.trouble);
	}
	static void save() { try { meter.save(); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("skill times not saved: {}", e.getMessage()); } Recall.save(); }
	private static volatile int ticks;
	/** The clock of all events: client ticks since the game started. */
	static long now() { return ticks; }
	/** Every client tick: what was learned goes to disk about once a minute. */
	static void tick() { if (++ticks % 1200 == 0) save(); }
	/** Measures one piece of work: Mind.Run r = Mind.begin("mine", id, j.age); ... r.end(ok, pieces, cost, j.age). */
	record Run(String skill, String about, long from) { void end(boolean ok, double pieces, double cost, long now) { meter.add(skill, about, ok, pieces, Math.max(0, now - from) / 20.0, cost, System.currentTimeMillis()); } }
	static Run begin(String skill, String about, long tick) { return new Run(skill, about == null ? "" : about, tick); }
}
