package blueprint.mod;

import blueprint.mod.core.market.Demand;
import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.plan.Reserve;
import blueprint.mod.core.run.*;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import net.fabricmc.loader.api.FabricLoader;

/** What the whole mod knows and remembers in common. Each part keeps its own file in config/blueprintmod/mind; one world or server has its own folder there. */
final class Mind {
	private static final Path ROOT = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("mind");
	/** Times and success of every skill: the same in every world. */
	static final Meter meter = new Meter(ROOT.resolve("skills.json"));
	/** When the player stays on the spot and when they step closer, from their recordings. */
	static final Stay stay = new Stay(ROOT.resolve("stay.json"));
	static final Events events = new Events(Mind::now); // one clock for all: a job counts its own ticks from 0
	/** How far slides and jumps really carry, against the model: the same in every world. */
	static final Corrections moves = new Corrections(ROOT.resolve("moves.json"));
	/** The parts that belong to one place. Set by enter(), never null. */
	static Ledger ledger = new Ledger(null); static Reserve reserve = new Reserve(); static Path here;
	private static String place = "";
	/** What others really buy here. Replaced by the market part as soon as it knows something. */
	static volatile Demand demand = Demand.UNKNOWN;
	private static final List<Local<?>> locals = new java.util.concurrent.CopyOnWriteArrayList<>();
	/** Which of two harmless ways gets more done, per world. */
	static final Local<Learn> learn = new Local<>("learned.json", Better::open, Learn::save);
	private Mind() {}
	/**
	 * Something one part remembers for each world by itself: static final Mind.Local<Book> book = new Mind.Local<>("book.json", Book::load, Book::save); then book.get() anywhere.
	 * It is read at the first use in a world and saved with everything else, about once a minute and when the world changes. load gets a path that may not exist yet, or null before any world.
	 */
	static final class Local<T> {
		interface Load<T> { T from(Path file) throws Exception; }
		interface Save<T> { void to(T what, Path file) throws Exception; }
		private final String file; private final Load<T> load; private final Save<T> save;
		private T value; private Path at; private boolean had;
		Local(String file, Load<T> load, Save<T> save) { this.file = file; this.load = load; this.save = save; locals.add(this); }
		synchronized T get() {
			Path want = here == null ? null : here.resolve(file);
			if (had && Objects.equals(want, at)) return value;
			keep();
			try { value = load.from(want); }
			catch (Exception e) {
				BlueprintMod.LOG.warn("{} not read, begun anew: {}", file, e.toString());
				try { value = load.from(null); } catch (Exception f) { throw new IllegalStateException(file, f); }
			}
			at = want; had = true;
			return value;
		}
		private synchronized void keep() {
			if (!had || at == null) return;
			try { save.to(value, at); } catch (Exception e) { BlueprintMod.LOG.warn("{} not saved: {}", file, e.toString()); }
		}
	}
	/** How quickly this server answers. */
	static final Local<Latency> timing = new Local<>("timing.json", Latency::load, Latency::save);
	/** The wait for an answer of the server that would be "now" ticks: longer where this server is known to be slow, never more than three times. */
	static int patience(Latency.Kind k, int now) { return timing.get().wait(k, now); }
	/** Another world or server: its own book and memory. Called on the game thread, before any job starts there. */
	static void enter(String id) {
		if (id == null || id.equals(place)) return; save(); place = id; here = ROOT.resolve(id.replaceAll("[^A-Za-z0-9._-]", "_")); ledger = new Ledger(here.resolve("ledger.jsonl")); reserve = new Reserve();
		if (!ledger.trouble.isEmpty()) BlueprintMod.LOG.warn("ledger: {}", ledger.trouble);
	}
	static void save() { try { meter.save(); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("skill times not saved: {}", e.getMessage()); } try { moves.save(); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("move corrections not saved: {}", e.getMessage()); } Recall.save(); for (Local<?> l : List.copyOf(locals)) l.keep(); }
	private static volatile int ticks;
	/** The clock of all events: client ticks since the game started. */
	static long now() { return ticks; }
	/** Every client tick: what was learned goes to disk about once a minute. */
	static void tick() { if (++ticks % 1200 == 0) save(); }
	/** Measures one piece of work: Mind.Run r = Mind.begin("mine", id, j.age); ... r.end(ok, pieces, cost, j.age). */
	record Run(String skill, String about, long from) { void end(boolean ok, double pieces, double cost, long now) { meter.add(skill, about, ok, pieces, Math.max(0, now - from) / 20.0, cost, System.currentTimeMillis()); } }
	static Run begin(String skill, String about, long tick) { return new Run(skill, about == null ? "" : about, tick); }
}
