package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.Events;
import blueprint.mod.core.run.Inputs;
import blueprint.mod.core.run.Latency;
import blueprint.mod.core.run.Urgency.Danger;
import com.google.gson.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * Builds with the character's own controls: key mappings and mouse turning. The game's crosshair and use-item code do the rest.
 * The build logic is a plain sequence on its own thread, but it only ever runs while the game thread is parked inside tick().
 */
public final class Printer {
	static final class Stopped extends RuntimeException { Stopped() { super(null, null, false, false); } }
	/** The Printer ends this run itself and says why. */
	static final class Halt extends RuntimeException { Halt(String why) { super(why, null, false, false); } }
	public static final Block HELPER = Blocks.DIRT;
	/** Walking, turning, delays: what the player picked. */
	public final Feel feel = new Feel();
	/** For choosing among good ways and spots: the same number gives the same choices. 0 = a new one at each Start; it is in the log. */
	public long seed;
	/** For tests: walk from one of these to the next, under the same Start, Stop and permission rules, and build nothing. */
	public List<BlockPos> trips;
	public void pick(Feel.Profile p) { feel.profile(p); }
	/** Why there are no mistakes on purpose right now, or null when they are on. Asked again before every single one. */
	public String mistakesOff() { return feel.mistakes() ? null : "switched off"; }
	public int mistakesMade;
	/** What came of every fight of this run: expected and measured. */
	public final List<JsonObject> fights = new ArrayList<>();
	/** How many ticks of this run the fighting part looked around. Stays 0 while fighting is switched off. */
	public int fightLooks;
	/** The danger meter, 0 to 100, and its reason in one line. 0 while the Printer is off. See Danger for the limits. */
	public int danger() { Job j = job; return j == null ? 0 : j.fight.meter; }
	public String dangerWhy() { Job j = job; return j == null ? "" : j.fight.meterWhy; }
	/** Only for tests: plays the same situation with another choice (fight, hold, heal, run), to see whether it would have been better. Empty: it decides itself. */
	public String force = "";
	/** For comparing: clicks and turns the way they were before the rhythm. */
	public boolean steady;
	/** What it is doing and why, for the screen and the log. */
	public volatile String doing = "";
	/** One thing after the other (platform, wall, machine), each finished before the next. Off: the whole blueprint layer by layer. */
	public boolean byThing = true;
	/** Test only: clicks as before 0.8.0, as soon as the look has been sent. */ public boolean trusting;
	public int headWaits, headTicks; // how many blocks had to wait for the server to follow the look, and how long in all
	/** Which thing it is building, for the screen: "3 of 9: wall". */
	public volatile String thing = "";
	/** A platform above reach is built from on top: up once on a pillar beside it, down once at the end. Off: from below, a climb for every few blocks. */
	public boolean decks = true;
	/** Top of the pillar that leads down from a platform in work; kept for the next Start, in case it was stopped up there. */
	BlockPos perch;
	/** Build free-hanging decks by leaning out over the edge, crouched. Off: from pillars and temporary blocks. */
	public boolean bridges = true;
	/** Natural ground where a thing goes is dug out before the thing is built. Off: such blocks are left alone and reported. */
	public boolean digFirst = false;
	/** Set by repair() for one run: wrong blocks are taken out before the build goes on. */
	private boolean repairing, repairExtras;
	private BlockPos base, inside; private Placement baseFor; final Set<BlockPos> stairs = new LinkedHashSet<>();
	private final Permission permission;
	private final Path log;
	private final Object lock = new Object();
	private boolean workerTurn;
	private Job job;
	/** The motion model, and how well it predicted every tick so far. */
	public final Track track = new Track();
	/** Only for comparing: steer by the fixed numbers from before the model. */
	boolean guess;
	long slice = USUAL; // ns of planning per half tick
	private static final long USUAL = 11_000_000;
	/** Only for comparing versions, with a very large slice: half ticks that planning would have cost at the usual one. */ int late; private int lateNow;
	/** Only for comparing: the digging hand from before. */ boolean oldHands;
	static final int NEAR = Integer.getInteger("bp.near", 7), AHEAD = Integer.getInteger("bp.ahead", 5);
	static final int UP = Integer.getInteger("bp.up", -1), SWAP = Integer.getInteger("bp.swap", 400); static final boolean WAITS = Boolean.getBoolean("bp.waits");
	private BlockPos goal; boolean maySpan; String way = ""; double byModel;
	private final List<Runnable> forGameThread = new ArrayList<>();
	public String status = "off";
	public int inputs, clicks, placed, helpers, filled, skipped, eaten;
	public final List<String> problems = new ArrayList<>();
	public final LinkedHashSet<BlockPos> temporary = new LinkedHashSet<>();
	/** Chests the player marked in the menu: the only ones it ever opens. */
	public final LinkedHashSet<BlockPos> supplies = new LinkedHashSet<>();
	public int supplyTrips, chestsOpened; public long supplyTicks;

	Printer(Permission permission, Path log) { this.permission = permission; this.log = log; }
	public boolean on() { return job != null; }
	/** A build from a blueprint is under way: what it lacks may be got by itself. */
	boolean gathers() { Job j = job; return j != null && (j.pl != null || j.survival.active); }

	/** Every drawn frame, and at least once per tick when the display is hidden. Only while a job runs; the worker is parked then. */
	public void frame(Minecraft mc) {
		if (!byTick) turn(mc, System.nanoTime());
	}
	/** Tests that run the game faster than real time turn the camera once per tick, by exactly one tick. Never set in play. */
	static boolean byTick; static java.util.function.LongSupplier clock = System::currentTimeMillis;
	private void turn(Minecraft mc, long now) {
		Job j = job; if (j == null) return;
		double dt = Math.min((now - j.looked) / 1e9, .06); j.looked = now;
		if (!j.aiming || mc.gui.screen() != null || mc.player == null || mc.level != j.level || !permission.allowed()) { j.still(); return; }
		j.swing(dt);
	}

	// ---- game thread ----
	/** No blueprint: only look after the character and answer whoever attacks. The same tick, Stop key and stop reasons. */
	public boolean guard() { errand = null; return start(null, true); }
	public boolean survive(Placement plan) {
		if(on())return false;
		errand=j->{
			j.shopping=false; j.caring=false; j.home=j.feet(); j.survival.active=true; Planner.seen=j.sight::knows;
			return plan==null?j.survival.survive():j.survival.run();
		};
		boolean ok=start(plan,plan==null); if(!ok)errand=null;return ok;
	}
	/** The key the player has for this; replaced in checks without a client. */ static java.util.function.Function<KeyMapping, com.mojang.blaze3d.platform.InputConstants.Key> boundKey = KeyMappingHelper::getBoundKeyOf;
	/** Goes mining with what is picked in Miner. */
	public boolean mine() {
		if (on()) return false; errand = j -> { j.shopping = false; j.caring = false; Planner.seen = j.sight::knows; return j.miner.run(); };
		boolean ok = start(null, true); if (!ok) errand = null; return ok;
	}
	/** Back to where the last mining trip began. */
	public boolean mineHome() { if (on() || Miner.lastHome == null) return false; errand = j -> { j.shopping = false; j.caring = false; Planner.seen = j.sight::knows; j.home = j.feet(); return j.miner.goHome(); }; boolean ok = start(null, true); if (!ok) errand = null; return ok; }
	/** The miner at work, for the panel. */ Miner miner() { Job j = job; return j != null && j.miner.on ? j.miner : null; }
	public boolean quarry() {
		if (on() || !Gather.ready()) return false;
		errand = j -> { j.shopping = false; j.caring = false; j.home = j.feet(); return j.gather.clear(); };
		boolean ok = start(null,true); if (!ok) errand = null; return ok;
	}
	/** Digs out the box between Point 1 and Point 2: everything natural in it, top down, from as few stances as it can (Excavate). */
	public boolean excavate() {
		BlockPos a = BlueprintMod.cornerA, b = BlueprintMod.cornerB; if (on() || a == null || b == null) return false;
		errand = j -> { j.shopping = false; j.caring = false; j.home = j.feet(); return new Excavate(j).box(a, b); };
		boolean ok = start(null, true); if (!ok) errand = null; else Journal.started("digging out a box", Journal.dig(a, b)); return ok;
	}
	public boolean start(Placement pl) { errand = null; if (!start(pl, false)) return false; Journal.started("building " + pl.bp.name, Journal.build(pl)); return true; }
	/** Does the mod itself hold this key down? */
	boolean holds(KeyMapping k) { Job j = job; return j != null && j.held.contains(k); }
	/** The decisions so far into their file. On the game thread, while the worker is parked. */
	void flushNotes() { Job j = job; if (j != null) j.writeNotes(); }
	/** Is this blueprint being worked on right now? */
	boolean building(Placement p) { Job j = job; return j != null && p != null && j.pl == p; }
	/** Brings a damaged building back to its blueprint: wrong blocks are taken out (only ground, or kinds the blueprint uses itself; see Repair), then everything missing is built. extras: also what stands in the blueprint's own air, because the player asked for it. */
	boolean repair(Placement pl, boolean extras) {
		if (on() || pl == null) return false;
		errand = null;
		repairing = true;
		repairExtras = extras;
		boolean ok = start(pl, false);
		if (!ok) repairing = repairExtras = false;
		return ok;
	}
	/** Only the ground: everything natural that stands where the blueprint wants something else is dug out, whether digFirst is on or not. Builds nothing. */
	boolean prepare(Placement pl) {
		return errand(pl, j -> {
			j.shopping = false;
			j.caring = false;
			j.home = j.feet();
			return j.prepareGround();
		});
	}
	/** Compares places and turns for this blueprint round where it lies now and hands the best ones to "to" on the game thread. Moves nothing: Plot.apply does, when the player says so. */
	boolean compareSites(Placement p, int radius, int most, java.util.function.Consumer<List<Plot.Option>> to) {
		return errand(null, j -> {
			j.shopping = false;
			j.caring = false;
			j.say("compare", "places and turns for " + p.bp.name);
			List<Plot.Option> l = Plot.options(j, p, radius, most);
			for (Plot.Option o : l) j.say("place", o.line());
			j.later(() -> to.accept(l));
			return l.isEmpty() ? "no place to compare" : "compared: best " + l.getFirst().line();
		});
	}
	/** What comes out of a finished farm, or what is missing (Commission.run). It watches from where the player stands. */
	boolean tryOut(Placement p) { return look(j -> Commission.run(j, p)); }
	/** Whether every part of a machine moves as designed, watched for so many seconds. */
	boolean tryParts(Placement p, int seconds) { return look(j -> Commission.verify(j, p, seconds)); }
	/** Where the items that start here get stuck on their way. to and p may be null. */
	boolean follow(Placement p, BlockPos from, BlockPos to) { return look(j -> Commission.trace(j, p, from, to)); }
	/** An errand that changes nothing: it only looks, and opens marked chests. The answer is also told to the menu and the command inbox. */
	private boolean look(java.util.function.Function<Job, String> f) {
		return errand(null, j -> {
			j.shopping = false;
			j.caring = false;
			j.home = j.feet();
			String end = f.apply(j);
			j.later(() -> { MenuScreen.say(List.of(end)); CommandInbox.log("farm: " + end); });
			return end;
		});
	}
	/** Set by Shop. */ Shop shop; private java.util.function.Function<Job, String> errand; boolean shopping() { return job != null && job.shopping; }
	/** Something else than building, under the same gate and the same stop rules. What it returns is shown as the state afterwards. */
	boolean errand(Placement pl, java.util.function.Function<Job, String> f) { if (on()) return false; errand = f; boolean ok = start(pl, pl == null); if (!ok) errand = null; return ok; }
	/** In Creative two quick jumps start flying, which the Printer cannot use. Off while it works, back on afterwards. */
	private static void wings(Minecraft mc, boolean on) { if (mc.player == null || !mc.player.isCreative()) return; var a = mc.player.getAbilities(); a.mayfly = on; if (!on && a.flying) { a.flying = false; mc.player.onUpdateAbilities(); } }
	private boolean start(Placement pl, boolean guard) {
		Minecraft mc = Minecraft.getInstance();
		if (on() || pl == null && !guard || mc.level == null || mc.player == null) return false;
		if (!permission.allowed()) { status = "not allowed here: tick the box first"; return false; }
		if (mc.player.isSpectator() || mc.player.getAbilities().flying && !mc.player.isCreative()) { status = "stand on the ground first"; return false; }
		if (mc.player.isCreative()) wings(mc, false);
		for (KeyMapping k : List.of(mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight, mc.options.keySprint, mc.options.keyJump, mc.options.keyShift, mc.options.keyUse, mc.options.keyAttack, mc.options.keyInventory))
			if (k.isUnbound()) { status = "bind all movement, use, attack and inventory keys first"; return false; }
		Planner.seen = null; Planner.range(mc.player.blockInteractionRange()); doing = ""; inputs = clicks = placed = helpers = filled = skipped = eaten = 0; problems.clear(); fights.clear(); fightLooks = 0; status = "ON"; goal = null; track.reset(); supplyTrips = chestsOpened = 0; supplyTicks = 0;
		job = new Job(mc, pl, permission.here().id()); job.repair = repairing; job.extras = repairExtras; repairing = repairExtras = false; workerTurn = false; job.thread.start();
		return true;
	}

	/** Only for tests: walk to this cell with the code that also walks during a build. Same gate, same stop rules. dirt: it may bridge and pillar with what it carries. */
	boolean go(BlockPos to, boolean dirt) {
		Minecraft mc = Minecraft.getInstance(); if (on() || mc.level == null || mc.player == null || !permission.allowed()) return false;
		Planner.range(mc.player.blockInteractionRange()); doing = ""; inputs = clicks = placed = helpers = filled = 0; problems.clear(); status = "ON"; goal = to; maySpan = dirt; track.reset();
		job = new Job(mc, null, permission.here().id()); workerTurn = false; job.thread.start(); return true;
	}

	/** A fault in the journal must not keep a run from ending: the game would wait for it for ever. */
	private static void ended(String why) { try { Journal.ended(why); } catch (RuntimeException e) { BlueprintMod.LOG.warn("journal", e); } }
	/** Safe from any event: the worker is always parked when game code runs. */
	public void stop(String why) {
		Job j = job; if (j == null) return;
		ended(why); Tasks.interrupted(why); job = null; j.dead = true; Planner.seen = null; j.controls.stop(); j.releaseAll(); wings(Minecraft.getInstance(), true); status = "stopped: " + why; forGameThread.clear(); j.supply.abandon(); if (shop != null) shop.abandon();
		synchronized (lock) { workerTurn = true; lock.notifyAll(); }
	}

	private String stopReason(Minecraft mc, Job j) {
		if (permission.here() == null || !permission.here().id().equals(j.place) || !permission.allowed()) return "Printer is not allowed here";
		if (mc.level != j.level) return "the world changed";
		if (mc.player == null || !mc.player.isAlive()) return "the character died";
		if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen && j.signed > 0) return null; // opened by the sign it just placed, closed at once
		if (j.survival.owns(mc.gui.screen())) return null;
		if (j.shopping && shop.owns(mc.gui.screen())) return null;
		return j.inventory && mc.gui.screen() instanceof InventoryScreen ? null : j.supply.check(mc.gui.screen());
	}
	/** A key or click of the player while a screen of the Printer is open. True: it stopped, and the key has done its work. */
	boolean interrupt(net.minecraft.client.gui.screens.Screen s, String why) {
		Job j = job; if (j == null) return false; boolean bag = j.inventory && s instanceof InventoryScreen || j.survival.owns(s); boolean store = j.shopping && shop.owns(s); if (!bag && !store && !j.supply.owns(s)) return false;
		stop(why); if (bag) Minecraft.getInstance().player.closeContainer(); return true;
	}

	public void tick(Minecraft mc, boolean start) {
		Job j = job; if (j == null) return;
		String why = stopReason(mc, j);
		if (why != null) { if(!WorkflowPlugins.active() && Tasks.active==null && !Tasks.running && j.survival.active && Survival.recover && mc.player!=null && !mc.player.isAlive())BlueprintMod.respawn=true; stop(why); return; }
		if (start) { if (byTick) turn(mc, j.looked + 50_000_000); else frame(mc); if (j.signed > 0) j.signed--; } else track.after(mc); if (j.signed > 0 && mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen s) { s.onClose(); for (KeyMapping k : j.held) k.setDown(true); j.signed = 0; }
		if (start) j.keep();
		j.turnStart = System.nanoTime(); lateNow = 0; j.start = start;
		synchronized (lock) {
			workerTurn = true; lock.notifyAll();
			while (workerTurn) try { lock.wait(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
		}
		List<Runnable> r = List.copyOf(forGameThread); forGameThread.clear(); r.forEach(Runnable::run); if (start) Talk.hush(mc); /* a screen it just shut gives a held Space back to the game */ if (start && job == j) {
			if (Gather.safety || j.gather.busy || j.survival.active || j.miner.on) {
				String hazard=track.unsafe(mc); var shift=mc.options.keyShift;
				if(j.edgeHeld){j.release(shift);j.edgeHeld=false;hazard=track.unsafe(mc);} // held only while the drop is ahead
				if(hazard.equals("unsafe drop")&&j.takeOff)hazard="";else if(hazard.equals("unsafe drop")&&!shift.isDown()){j.hold(shift);j.edgeHeld=true;hazard=track.unsafe(mc);if(!hazard.isEmpty()){j.release(shift);j.edgeHeld=false;}else j.say("crouch","a drop the feet would go over: crouched, they stop at the edge");}
				if(!hazard.isEmpty()) j.say("hazard", hazard + ": continuing");
			}
			track.before(mc); j.hands();
		}
	}

	// ---- worker ----
	final class Job implements Runnable {
		boolean repair, extras;
		final Sight sight; final Gather gather = new Gather(this); final Survival survival = new Survival(this); final Filling filling = new Filling(this); final Miner miner;
		Printer pr() { return Printer.this; }
		final Minecraft mc; final Placement pl; final String place; final ClientLevel level;
		final Thread thread = new Thread(this, "blueprint-printer");
		final Map<BlockPos, BlockState> want, leftOut = new LinkedHashMap<>(); // left out: as the blueprint has it
		final Set<KeyMapping> held = new HashSet<>();
		final Map<BlockPos, Integer> tries = new HashMap<>(), triedAt = new HashMap<>(), helpedAt = new HashMap<>(); // blocks placed when last tried, alone and with a temporary block
		final Map<BlockPos, Set<BlockPos>> bad = new HashMap<>(), badHelp = new HashMap<>(), lookBad = new HashMap<>(); // spots that did not work out, per block
		final Map<BlockPos, String> why = new LinkedHashMap<>();
		volatile boolean dead;
		final List<BlockPos> built = new ArrayList<>(); final Routes routes = new Routes(seed != 0 ? seed : new Random().nextLong()); final Rhythm rhythm = new Rhythm(routes.seed, steady); final Supply supply; final Fight fight; int shortBy;
		int signed; // ticks in which the text screen of a sign it placed may still open
		boolean inventory, climb; int raised; long turnStart; BlockPos home; int retries; String last = "", lookWhy = "";
		int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;

		Job(Minecraft mc, Placement pl, String place) {
			this.mc = mc; this.pl = pl; this.place = place; level = mc.level; sight = Sight.of(mc); miner = new Miner(this); Map<BlockPos, BlockState> w = new HashMap<>(); if (pl != null) pl.visible.forEach((p, s) -> { BlockState b = Placement.buildable(s); if (b != null) w.put(p, b); if (b != s) leftOut.put(p, s); }); want = Map.copyOf(w); supply = new Supply(Printer.this, this); fight = new Fight(Printer.this, this); thread.setDaemon(true);
			for (BlockPos p : want.keySet()) { x0 = Math.min(x0, p.getX()); x1 = Math.max(x1, p.getX()); z0 = Math.min(z0, p.getZ()); z1 = Math.max(z1, p.getZ()); }
			if (pl == null) { BlockPos at = goal != null ? goal : mc.player.blockPosition(); x0 = x1 = at.getX(); z0 = z1 = at.getZ(); }
		}

		@Override public void run() {
			try { waitTurn(); if (mc.player.isCreative()) for (int n = 0; n < 200 && !mc.player.onGround(); n++) tick(); var other = errand; errand = null; if (other != null) { caring = shopping = true; String end = other.apply(this); if (dead) throw new Stopped(); /* stopped, and whoever wrote the errand caught that: this run ends nothing any more */ shopping = false; releaseAll(); writeNotes(); finish(end); return; } if (temporary.contains(feet().below()) && !stairs.contains(feet().below())) raised = 99; if (goal != null) { if (raised == 99 && goal.getY() < feet().getY()) lower(); boolean ok = reach(goal); releaseAll(); writeNotes(); finish(ok ? "there" : "not there: " + way); return; } lower(); downAgain(); if (pl == null) { home = feet(); String end = fight.guard(); releaseAll(); writeNotes(); finish(end); return; } String end = construct(); releaseAll(); if (trips != null || notes.length() > 0) writeNotes(); finish(end); }
			catch (Stopped e) { if (pl == null && goal == null || BlueprintMod.care.fight()) writeNotes(); /* keys were already released by stop() */ }
			catch (Halt e) { releaseAll(); if(survival.owns(mc.gui.screen()) || inventory && mc.gui.screen() instanceof InventoryScreen)later(()->mc.player.closeContainer()); writeNotes(); finish("stopped: " + e.getMessage()); }
			catch (Throwable e) { BlueprintMod.LOG.error("Printer failed", e); if (!dead) { releaseAll(); finish("stopped by an error: " + e); } }
			finally { survival.over(); }
		}
		/** The build itself, from wherever the character stands: walks there, puts everything in order, builds what is missing, takes its own temporary blocks away. Goes on with a build that was begun. Returns how it ended. An errand with a placement may call it once. */
		String construct() {
			if (trips == null && !supply.near(feet()) && (baseFor != pl || base == null || !way(feet(), base, null))) {
				BlockPos b = supply.goToStart(baseFor == pl ? base : null); if (b == null) return "no way to walk to the build from here: move closer and press Start again";
				if (!b.equals(base)) { inside = null; stairs.clear(); } base = b; baseFor = pl;
			}
			if (baseFor != pl || base == null || !way(feet(), base, null)) { base = feet(); baseFor = pl; inside = null; stairs.clear(); }
			home = base; chose(new JsonObject(), "seed", routes.seed); if (trips == null) sortOut(); return trips != null ? travel() : build();
		}
		Things things; List<Map.Entry<Integer, List<BlockPos>>> lines; Things.Thing current;
		/** What the blueprint consists of and in which order it is built. Goes into the decision log. */
		void sortOut() {
			todos.clear(); todoOf.clear(); todoAt.clear(); todoList.clear(); sweepRow = sweepBit = 0; todoSeen = built.size();
			airOf = null; dugOut.clear(); dugRest = false; current = null; spent.clear(); putIn.clear(); toldDone.clear(); betters.clear(); // all of it is kept per thing, and the things are made anew: a second build() in one run (survival) would find none of its ground
			thing = ""; if (!byThing) return; things = new Things(want, this::breathe); lines = things.lines(p -> p.getY() - (upward(want.get(p)) ? 1 : 0));
			for (Things.Thing t : things.order) note("thing", t.cells.getFirst(), (t.number + 1) + " of " + things.order.size() + ": " + t + ", group " + t.group);
			for (var row : lines) todo(row.getValue()); // each thing's own to-do list, made once here
		}
		/** The to-do list of one row of the plan: a set bit is a block of the row not seen done yet. A block leaves when next() sees it done, and comes back when the world near it changes. */
		final class Todo { final List<BlockPos> row; final int size; final BitSet left; Todo(List<BlockPos> row) { this.row = row; size = row.size(); left = new BitSet(size); left.set(0, size); } }
		final Map<List<BlockPos>, Todo> todos = new IdentityHashMap<>(); final Map<BlockPos, Todo> todoOf = new HashMap<>(); final Map<BlockPos, Integer> todoAt = new HashMap<>(); final List<Todo> todoList = new ArrayList<>(); int todoSeen, sweepRow, sweepBit, recheckedAt = -1; long sweptAt = -1;
		/** The row's to-do list, made the first time the row is looked at (or again when the row itself grew). */
		Todo todo(List<BlockPos> row) {
			Todo t = todos.get(row); if (t != null && t.size == row.size()) return t;
			Todo made = new Todo(row), old = todos.put(row, made); if (old != null) todoList.removeIf(x -> x == old); todoList.add(made);
			for (int i = 0; i < made.size; i++) { todoOf.put(row.get(i), made); todoAt.put(row.get(i), i); }
			return made;
		}
		/** A block that was seen done is looked at again: when it is not done any more (broken, or its shape changed), it is back on its row's list. True when it came back. */
		boolean recheck(Todo t, int i) { if (i >= t.size || t.left.get(i)) return false; BlockPos p = t.row.get(i); BlockState w = want.get(p); if (w == null || Placement.done(level.getBlockState(p), w)) return false; t.left.set(i); return true; }
		boolean recheck(BlockPos p) { Todo t = todoOf.get(p); return t != null && recheck(t, todoAt.get(p)); }
		/** What the plan relied on is checked against the world: blocks close to every block built since the last look (a new neighbour can change a shape), and a few more of the done blocks each tick, in turn. */
		void news() {
			for (; todoSeen < built.size(); todoSeen++) { BlockPos b = built.get(todoSeen); for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= 2) recheck(b.offset(x, y, z)); }
			if (sweptAt == age || todoList.isEmpty()) return; sweptAt = age;
			for (int n = 0, passed = 0; n < 128 && passed <= todoList.size(); ) { if (sweepRow >= todoList.size()) { sweepRow = 0; sweepBit = 0; } Todo t = todoList.get(sweepRow); int i = t.left.nextClearBit(sweepBit); if (i >= t.size) { sweepRow++; sweepBit = 0; passed++; continue; } recheck(t, i); sweepBit = i + 1; n++; }
		}
		/** Before the build gives up: every block seen done is looked at once more. True when any of them is missing again. */
		boolean recheckAll() { boolean back = false; for (Todo t : todoList) for (int i = t.left.nextClearBit(0); i < t.size; i = t.left.nextClearBit(i + 1)) { if ((i & 4095) == 0) breathe(); back |= recheck(t, i); } return back; }
		boolean wall(BlockPos p) { return things != null && things.of.get(p).kind == Things.Kind.WALL; }
		final Set<Things.Thing> dugOut = new HashSet<>(); boolean dugRest; Map<Things.Thing, List<BlockPos>> airOf;
		/** Natural ground where the next thing goes (its blocks, and the blueprint's air inside its box) is dug out first, the whole thing at once. all: also what is left anywhere. True: something came out. */
		boolean clearAhead(boolean all) {
			if (!digFirst || pl == null || aloft || deck != null || raised > 0 || !sent.isEmpty()) return false; // only from the ground, with nothing on the way
			if (airOf == null) { airOf = new HashMap<>(); int n = 0; // the blueprint's air where the world has a block: the few cells that matter, sorted to the thing whose box holds them
				for (BlockPos p : pl.air) { if ((++n & 4095) == 0) breathe(); if (pl.visible.containsKey(p) || !level.hasChunkAt(p) || level.getBlockState(p).isAir()) continue; Things.Thing in = null;
					if (things != null) for (Things.Thing t : things.order) if (p.getX() >= t.low.getX() && p.getX() <= t.high.getX() && p.getY() >= t.low.getY() && p.getY() <= t.high.getY() && p.getZ() >= t.low.getZ() && p.getZ() <= t.high.getZ()) { in = t; break; }
					if (in != null) airOf.computeIfAbsent(in, k -> new ArrayList<>()).add(p); else airOf.computeIfAbsent(null, k -> new ArrayList<>()).add(p); }
			}
			List<BlockPos> cells = new ArrayList<>(); String what;
			Things.Thing next = null; if (things != null) { int upTo = all ? Integer.MAX_VALUE : current == null ? 0 : current.number + 1; for (Things.Thing t : things.order) if (t.number <= upTo && !dugOut.contains(t)) { next = t; break; } }
			if (next != null) return digFor(next);
			else if (things == null || all) { if (dugRest) return false; dugRest = true; if (things == null) cells.addAll(want.keySet()); cells.addAll(airOf.getOrDefault(null, List.of())); if (things == null) for (List<BlockPos> l : airOf.values()) cells.addAll(l); what = "ground in the way of the build"; }
			else return false;
			return dig(cells, what);
		}
		/** The ground where this one thing goes, once. */
		private boolean digFor(Things.Thing next) {
			dugOut.add(next); List<BlockPos> cells = new ArrayList<>(next.cells); cells.addAll(airOf.getOrDefault(next, List.of()));
			return dig(cells, "ground for " + (next.number + 1) + " of " + things.order.size() + ": " + next.kind.name().toLowerCase(Locale.ROOT));
		}
		int dugBlocks;
		private boolean dig(List<BlockPos> cells, String what) {
			Excavate x = new Excavate(this); int n = x.ground(cells, what); if (n == 0) return false; dugBlocks += n; // Excavate measures it, once
			for (BlockPos p : x.dug) { why.remove(p); tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); }
			return true;
		}
		/** For Printer.prepare(): all of the ground at once. */
		String prepareGround() {
			boolean was = digFirst; digFirst = true;
			try {
				sortOut();
				int all = things == null ? 1 : things.order.size() + 1; // each thing once, then what is left between them; a thing with nothing to dig says no
				for (int i = 0; i < all; i++) { breathe(); clearAhead(true); }
			} finally { digFirst = was; }
			return dugBlocks == 0 ? "nothing natural in the way" : "ground ready: " + dugBlocks + " blocks dug";
		}
		/** Short of something that lies in the ground which has to go anyway: that ground is dug now, before anybody walks to a chest or a mine for it. Only when the ground is to be dug at all. True: there is enough of it now. */
		private boolean fromTheGround() {
			Item i = shortOf; int need = Math.max(1, shortBy);
			if (!digFirst || i == null || pl == null || things == null || mc.player.isCreative() || aloft || deck != null || raised > 0) return false;
			settleSent(); if (!sent.isEmpty()) return false; String id = BlueprintAccounting.id(i);
			for (Things.Thing t : things.order) {
				if (count(i) >= need) break; if (dugOut.contains(t) || airOf == null || !groundGives(t, id)) continue;
				say("dig first", new ItemStack(i).getHoverName().getString() + " lies in the ground for " + (t.number + 1) + " of " + things.order.size()); digFor(t);
			}
			if (count(i) < need) return false; shortOf = null; shortBy = 0; pr().problems.removeIf(x -> x.startsWith("stairs need")); return true;
		}
		private boolean groundGives(Things.Thing t, String item) {
			int n = 0;
			for (List<BlockPos> l : List.of(t.cells, airOf.getOrDefault(t, List.of()))) for (BlockPos p : l) {
				if ((++n & 255) == 0) breathe(); if (!level.hasChunkAt(p)) continue; BlockState s = level.getBlockState(p);
				if (s.isAir() || !item.equals(Salvage.of(Plot.id(s)).item()) || !Plot.inTheWay(level, p, s, want.get(p))) continue;
				if (!s.requiresCorrectToolForDrops() || miner.pick.tool(s) >= 0) return true;
			}
			return false;
		}
		Things.Thing only; boolean byHelp;
		/** What was begun is finished first, with a jump or temporary blocks if need be, before the next thing is started. */
		BlockPos finish(java.util.function.Supplier<BlockPos> plain, java.util.function.Supplier<BlockPos> help) {
			byHelp = false; Things.Thing was = current; if (things == null || was == null) return null; only = was;
			try { BlockPos p = plain.get(); if (p == null && oldHands) { p = help.get(); byHelp = p != null; } return p; /* what takes a pillar waits until everything that takes none is done: often it needs none then */ } finally { only = null; }
		}
		/** A block of an earlier thing that had no place to be clicked on, and now its neighbour stands (the hopper that needs its chest): now, before the rest closes it in. */
		BlockPos leftOver() {
			if (things == null || current == null) return null;
			for (var e : List.copyOf(triedAt.entrySet())) {
				BlockPos p = e.getKey(); Things.Thing t = things.of.get(p); if (t == null || t.number >= current.number || e.getValue() < 0 || tries.getOrDefault(p, 0) >= 12 || !level.getBlockState(p).canBeReplaced()) continue;
				boolean now = false; for (int i = e.getValue(); i < built.size() && !now; i++) now = built.get(i).distManhattan(p) == 1; if (!now) continue;
				Things.Thing was = current; only = t; try { BlockPos q = next(false, false, false); if (p.equals(q)) return q; current = was; } finally { only = null; }
			}
			return null;
		}
		BlockPos working(BlockPos p) { if (p != null && things != null) { Things.Thing t = things.of.get(p); if (t != current) { stopClock(); current = t; thing = (t.number + 1) + " of " + things.order.size() + ": " + t.kind.name().toLowerCase(Locale.ROOT); say("thing", thing); } if (current != null) Journal.at(thing); } return p; }
		/** Ticks of work on each thing in this run, blocks placed for it, and which are finished and told. Trips for material are not counted. */
		private final Map<Things.Thing, Long> spent = new LinkedHashMap<>(); private final Map<Things.Thing, Integer> putIn = new HashMap<>(); private final Set<Things.Thing> toldDone = new HashSet<>(); private long clockAt;
		/** It turns to another thing: the time goes to the old one, and everything that is whole now is told. */
		private void stopClock() {
			if (things == null) return; if (current != null) spent.merge(current, Math.max(0, age - clockAt), Long::sum); clockAt = age;
			for (Things.Thing t : spent.keySet()) if (!toldDone.contains(t) && putIn.getOrDefault(t, 0) > 0 && whole(t)) {
				toldDone.add(t); String kind = t.kind.name().toLowerCase(Locale.ROOT); int n = putIn.get(t); Mind.events.fire(Events.Type.STAGE_DONE, age, kind + " " + (t.number + 1) + " of " + things.order.size(), at(t.low), t.cells.size());
				Mind.begin("object", kind, age - spent.get(t)).end(true, n, 0, age);
				Better b = betters.remove(t); if (b != null && n * 2 >= t.cells.size()) b.end(true, n, spent.get(t)); // most of it stood already: nothing to compare
			}
		}
		private final Map<Things.Thing, Better> betters = new HashMap<>();
		/** What may be done one way or another in the thing p belongs to. Null: too small to tell a difference, or finished already. */
		private Better better(BlockPos p) {
			Things.Thing t = things == null ? null : things.of.get(p); if (t == null || t.cells.size() < 12 || toldDone.contains(t)) return null;
			return betters.computeIfAbsent(t, k -> new Better(this, (mc.player.isCreative() ? "creative " : "") + k.kind.name().toLowerCase(Locale.ROOT), k.cells.size()));
		}
		/** Nothing of it is missing any more. Looks only at what is still on its lists. */
		private boolean whole(Things.Thing t) {
			for (BlockPos p : sent.keySet()) if (things.of.get(p) == t) return false; // not answered yet
			for (List<BlockPos> row : t.rows.values()) { Todo td = todos.get(row); if (td == null) return false; breathe();
				for (int i = td.left.nextSetBit(0); i >= 0 && i < td.size; i = td.left.nextSetBit(i + 1)) { BlockPos p = row.get(i); BlockState w = want.get(p); if (!Placement.done(level.getBlockState(p), w) && !Placement.secondHalf(w) && (Steps.source(w) || !Steps.unsupported(w))) return false; } }
			return true;
		}
		private static String at(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }
		/** The server has this block of the blueprint now. */
		private void stands(BlockPos p) {
			BlockState w = want.get(p); if (w == null) return; if (things != null) { Things.Thing t = things.of.get(p); if (t != null) putIn.merge(t, 1, Integer::sum); }
			Mind.events.fire(Events.Type.BLOCK_PLACED, age, BlueprintAccounting.id(Steps.source(w) ? Steps.bucket(w) : Steps.item(w)), at(p), 1);
		}
		/** What placing is measured by: blocks of one kind take about the same time. */
		static String sort(BlockState w) { return Steps.source(w) ? "fluid" : plant(w) ? "plant" : Things.machine(w) ? "redstone" : Steps.directional(w) ? "turned" : w.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? "full" : "other"; }
		private void finish(String end) {
			thing = "";
			why.forEach((p, w) -> problems.add(p.toShortString() + " " + name(want.get(p)) + ": " + w));
			letUp(); wings(mc, true); status = end; if(Tasks.active!=null)Tasks.result=end; doing = ""; job = null; Planner.seen = null; ended(end);
			synchronized (lock) { workerTurn = false; lock.notifyAll(); }
		}
		private void waitTurn() {
			synchronized (lock) { while (!workerTurn) try { lock.wait(); } catch (InterruptedException e) { throw new Stopped(); } }
			if (dead) throw new Stopped();
		}
		/** One half tick: the game handles the keys between the start and the end of its tick, and draws frames between the end and the next start. */
		void half() { if (!start) age++; if (start) { sentYaw = mc.player.getYRot(); sentPitch = mc.player.getXRot(); } synchronized (lock) { workerTurn = false; lock.notifyAll(); } waitTurn(); if (letGo >= 0 && age >= letGo && !dead) { letGo = -1; release(mc.options.keyUse); } } // also while a plan is worked out over several ticks: held on, the button would click again after four
		/** To the next start of a game tick. */
		void tick() { if(survival.active) survival.vitals(); if (start) half(); if (!start) half(); if (survival.active || gather.busy || Gather.auto || miner.on) sight.look(mc); if (tapped != null) { KeyMapping k = tapped; tapped = null; release(k); } controls.tick(age); meal.tick(); miner.watch(); if (letGo >= 0 && age >= letGo) { letGo = -1; release(mc.options.keyUse); } fight.look(); if (!caring) care(); }
		void atStart() { if (!start) tick(); }
		volatile boolean start = true; long age; float sentYaw, sentPitch; // the direction the server heard last
		/** Runs on the game thread as soon as the worker is parked. */
		void later(Runnable r) { forGameThread.add(r); }
		/** Ends this run with a reason. */
		RuntimeException end(String why) { return new Halt(why); }
		void ticks(int n) { for (int i = 0; i < n; i++) tick(); }
		/** Ticks until this is true, at most this many ticks. True when it came true. */ boolean until(java.util.function.BooleanSupplier done, int most) { for (int i = 0; i < most; i++) { if (done.getAsBoolean()) return true; tick(); } return done.getAsBoolean(); }
		/** until() for something the server has to answer: learns from it how long this server takes, and waits as long as it is known to need. most: the wait while nothing is known; least: for a server known to be quick. */
		boolean answer(Latency.Kind k, java.util.function.BooleanSupplier done, int most, int least) {
			Latency l = Mind.timing.get();
			int wait = l.wait(k, most, least);
			for (int i = 0; i <= wait; i++) {
				if (done.getAsBoolean()) { if (i > 0) l.answered(k, i); return true; } // true at once: nobody had to answer
				if (i < wait) tick();
			}
			l.missed(k);
			return false;
		}
		/** At least one tick, then until the body is crouched (or upright) as asked, at most this many ticks in all. Under a low ceiling it stays crouched: then it is the old wait. */ boolean crouched(boolean down, int most) { tick(); return until(() -> mc.player.isCrouching() == down, Math.max(0, most - 1)); }
		/** Until no screen is open, at most ten ticks. */ boolean closed() { return until(() -> mc.gui.screen() == null, 10); }
		/** Until the number of this item in the bag is no longer what it was, at most this many ticks. */ boolean countChanged(Item it, int before, int most) { return until(() -> count(it) != before, most); }
		/** Until the player no longer slides sideways, at most this many ticks. */ boolean stopped(int most) { return until(() -> mc.player.getDeltaMovement().horizontalDistance() < .02, most); }
		/** At least one tick for the crosshair to follow the turn, then until it rests on a block that passes this test, at most this many ticks in all. */ boolean aimed(java.util.function.Predicate<BlockHitResult> ok, int most) { tick(); return until(() -> mc.hitResult instanceof BlockHitResult r && r.getType() == HitResult.Type.BLOCK && ok.test(r), Math.max(0, most - 1)); }
		/** The same, for the crosshair on this block. */ boolean aimed(BlockPos p, int most) { return aimed(r -> r.getBlockPos().equals(p), most); }
		/** Until the main hand holds this item, at most three ticks. */ boolean holds(Item it) { return until(() -> mc.player.getMainHandItem().is(it), 3); }
		/** After a try that changed nothing: until the feet moved or a block around them changed, at most this many ticks. */
		boolean moved(int most) { BlockPos f = feet(); List<BlockState> was = new ArrayList<>(); for (BlockPos c : BlockPos.betweenClosed(f.offset(-1, -1, -1), f.offset(1, 2, 1))) was.add(level.getBlockState(c)); return until(() -> { if (!feet().equals(f)) return true; int i = 0; for (BlockPos c : BlockPos.betweenClosed(f.offset(-1, -1, -1), f.offset(1, 2, 1))) if (level.getBlockState(c) != was.get(i++)) return true; return false; }, most); }
		/** Long planning gives the frame back to the game. */
		void breathe() { long t = System.nanoTime() - turnStart; if (t > slice) half(); else if (t > USUAL * (lateNow + 1)) { lateNow++; late++; } }

		// ---- the only code that touches the controls ----
		void input() { if (dead || !permission.allowed()) throw new Stopped(); inputs++; }
		/** The movement safety holds crouch for a drop ahead; whatever the work holds itself stays its own. */
		boolean edgeHeld;
		void hold(KeyMapping k) { if(k==mc.options.keyAttack)Tasks.attack(this); if (dead) throw new Stopped(); if (!grant(k)) return; if (k == mc.options.keyShift) edgeHeld = false; if (held.contains(k)) return; input(); if (!k.isDown()) k.setDown(true); held.add(k); }
		/** The player tapped a key the work holds, and letting go of it let go for the work too: down again. On the game thread, while the worker is parked. */
		void keep() { if (mc.gui.screen() == null) for (KeyMapping k : held) if (!k.isDown()) k.setDown(true); }
		void release(KeyMapping k) { if (held.remove(k)) { grant(k); if (k == mc.options.keyAttack && lingers()) { linger = true; return; } up(k); } }
		private static void up(KeyMapping k) { k.setDown(false); if (k.isDown()) k.setDown(true); } // second call covers toggle-sneak
		void releaseAll() { for (KeyMapping k : List.copyOf(held)) release(k); letUp(); }
		// The game pauses five ticks after each block and counts them only while the button is down: see DigHand. The work has let go, the finger comes up when the pause is over.
		private boolean linger; private long struck = -9;
		private boolean lingers() { return !dead && !oldHands && mc.gui.screen() == null && mc.gameMode != null && DigHand.pause(mc) > 0; }
		void letUp() { if (linger) { linger = false; if (!held.contains(mc.options.keyAttack)) up(mc.options.keyAttack); } }
		/** The block it means to break now. Only this one is clicked: what comes into view behind a block that just broke is left alone. */
		BlockPos digging;
		/** Right before the game handles the keys of this tick. The button goes down with a click on every new block, as a finger does it: the game then begins with it at once and not a tick later. */
		void hands() {
			boolean digs = held.contains(mc.options.keyAttack); if (digs) linger = false; else if (linger && (DigHand.pause(mc) == 0 || mc.gui.screen() != null)) letUp();
			if (!digs || oldHands || digging == null || mc.gui.screen() != null || age - struck < 2 || mc.player.isUsingItem() || !(mc.hitResult instanceof BlockHitResult h) || !digging.equals(h.getBlockPos()) || DigHand.begun(mc, h.getBlockPos()) || !DigHand.clear(mc)) return;
			if (DigHand.pause(mc) > 0 && level.getBlockState(h.getBlockPos()).getDestroyProgress(mc.player, level, h.getBlockPos()) >= 1) return; // what breaks at once breaks with the held button too, one after the other
			struck = age; KeyMapping.click(boundKey.apply(mc.options.keyAttack));
		}
		/** A press the game handles in this very tick. */
		void press(KeyMapping k) { atStart(); if(k==mc.options.keyAttack)Tasks.attack(this); if (k == mc.options.keyUse && letGo >= 0) { letGo = -1; release(k); } if (tapped != null && tapped != k && channel(k) == Inputs.Channel.SLOT) tick(); /* two number keys in one tick: the game would take the higher one */ if (dead) throw new Stopped(); if (!grant(k)) return; input(); k.setDown(true); held.add(k); KeyMapping.click(boundKey.apply(k)); }
		void click(KeyMapping k) { press(k); tick(); release(k); }
		/** A click that nobody waits for: the button comes up by itself after this tick, and whatever else is done in it goes on. */
		void tap(KeyMapping k) { press(k); tapped = k; }
		private KeyMapping tapped; boolean tapping() { return tapped != null; }

		// Who uses the controls right now: the work itself (null), or what interrupts it. See Inputs.
		final Inputs controls = new Inputs(); Inputs.Claim actor; final Meal meal = new Meal(this);
		Inputs.Channel channel(KeyMapping k) {
			var o = mc.options; if (k == o.keyUse) return Inputs.Channel.HAND_USE; if (k == o.keyAttack) return Inputs.Channel.HAND_ATTACK; if (k == o.keyInventory) return Inputs.Channel.SCREEN;
			if (k == o.keyUp || k == o.keyDown || k == o.keyLeft || k == o.keyRight || k == o.keyJump || k == o.keyShift || k == o.keySprint) return Inputs.Channel.FEET;
			for (KeyMapping n : o.keyHotbarSlots) if (n == k) return Inputs.Channel.SLOT; return null;
		}
		/** This key is used now: whatever went on beside the work with it is told and lets go. False: somebody more important has it. */
		private boolean grant(KeyMapping k) { Inputs.Channel c = channel(k); return c == null || controls.use(actor, c, age); }
		/** Interrupts the work: all controls, until done() with what this returned. What went on beside the work is told, and told again when it may go on. */
		Inputs.Claim take(String who, int rank) { Inputs.Claim was = actor, c = controls.claim(who, rank, was, age, Inputs.OPEN, null, Inputs.Channel.values()); if (c != null) actor = c; return was; }
		void done(Inputs.Claim was) { for (; actor != was && actor != null; actor = actor.under) actor.close(); }
		/** Something beside the work: only these controls, and only when nobody has them and none of their buttons is down. Null: not now. */
		Inputs.Claim beside(String who, Inputs.Told told, Inputs.Channel... want) {
			if (dead || inventory || mc.gui.screen() != null || held.contains(mc.options.keyUse) || held.contains(mc.options.keyAttack) && List.of(want).contains(Inputs.Channel.HAND_USE)) return null;
			return controls.claim(who, Inputs.ASIDE, actor, age, Inputs.OPEN, told, want);
		}
		/** Does this in the name of a claim: its own keys do not count as somebody else's. */
		void as(Inputs.Claim c, Runnable r) { Inputs.Claim was = actor; actor = c; try { r.run(); } finally { actor = was; } }
		void mouse(double dx, double dy) { input(); mc.player.turn(dx, dy); }

		/** Is there a way, staying on or close around the build? */
		boolean way(BlockPos a, BlockPos b, BlockPos blocked) {
			int[] x = {x0, x1, a.getX(), b.getX()}, z = {z0, z1, a.getZ(), b.getZ()}; Arrays.sort(x); Arrays.sort(z); return Planner.reaches(level, a, b, blocked, x[0] - 4, x[3] + 4, z[0] - 4, z[3] + 4);
		}
		BlockPos feet() { BlockPos b = BlockPos.containing(mc.player.getX(), mc.player.getY() + .01, mc.player.getZ()); return Planner.low(level, b.above()) ? b.above() : b; } // on a slab the feet are inside its block

		// The camera: speeds up, travels and brakes towards a target the worker sets. Runs between ticks, on the game's own frames.
		boolean aiming; float toYaw, toPitch; double vx, vy; long looked = System.nanoTime();
		void look(double yaw, double pitch) { if (!controls.use(actor, Inputs.Channel.LOOK, age)) return; toYaw = (float) yaw; toPitch = (float) Math.clamp(pitch, -90.0, 90.0); aiming = true; }
		double off() { return Math.hypot(Mth.wrapDegrees(toYaw - mc.player.getYRot()), toPitch - mc.player.getXRot()); }
		Feel.Values feel() { return Tasks.active!=null&&Tasks.speed!=Feel.Profile.OWN?Feel.ready(Tasks.speed):feel.values(); }
		// Every small step of the turn is handed out over the next "smooth" milliseconds, so the turning speed has no corners and the end is still hit exactly.
		private final double[] stepX = new double[128], stepY = new double[128]; private double owedX, owedY, sumX, sumY, spare; private int turnSlot, window;
		void still() { vx = vy = owedX = owedY = sumX = sumY = spare = 0; Arrays.fill(stepX, 0); Arrays.fill(stepY, 0); }
		/** Lets a turn run out instead of stopping it dead. */
		void ease() { if (controls.lent(actor, Inputs.Channel.LOOK)) return; /* something beside the walk looks at its own work */ double v = Math.hypot(vx, vy); if (v < 20) { if (Math.hypot(owedX, owedY) < .1) aiming = false; return; } double d = v * v / (3.2 * rhythm.pull()); look(mc.player.getYRot() + owedX + vx / v * d, mc.player.getXRot() + owedY + vy / v * d); }
		private float lastYawTo, lastPitchTo; private double size;
		void swing(double dt) {
			double far = off(); if (size == 0 || far > size * 1.3 + 3 || Math.hypot(Mth.wrapDegrees(toYaw - lastYawTo), toPitch - lastPitchTo) > 4) { size = Math.max(far, .1); rhythm.turn(size, feel().turn(), age); } lastYawTo = toYaw; lastPitchTo = toPitch; // another target, or it ran away: a new turn
			double top = rhythm.top(), pull = rhythm.pull(), bow = rhythm.bow(), h = .002, ex = Mth.wrapDegrees(toYaw - mc.player.getYRot()), ey = toPitch - mc.player.getXRot(), mx = 0, my = 0; int n = Math.clamp(feel().smooth() / 2, 1, 125);
			if (n != window) { still(); window = n; }
			for (spare += dt; spare >= h; spare -= h) {
				double x = ex - mx - owedX, y = ey - my - owedY, d = Math.hypot(x, y), v = Math.hypot(vx, vy), sx, sy;
				if (d < .05 || d <= v * h && v < pull * .012) { sx = x; sy = y; vx = vy = 0; }
				else { double go = Math.min(top, Math.sqrt(1.6 * pull * d)), b = bow * Math.min(1, d / size), ax = (x - y * b) / d * go - vx, ay = (y + x * b) / d * go - vy, a = Math.hypot(ax, ay), k = a <= pull * h ? 1 : pull * h / a; vx += ax * k; vy += ay * k; sx = vx * h; sy = vy * h; }
				turnSlot = (turnSlot + 1) % n; sumX += sx - stepX[turnSlot]; sumY += sy - stepY[turnSlot]; stepX[turnSlot] = sx; stepY[turnSlot] = sy; owedX += sx - sumX / n; owedY += sy - sumY / n; mx += sumX / n; my += sumY / n;
			}
			double g = mc.options.sensitivity().get() * .6 + .2, count = Math.min(g * g * g * 8, .6); // one mouse count, as the game scales it
			double cx = Math.rint(mx / .15 / count) * count, cy = Math.rint(my / .15 / count) * count; if (cx != 0 || cy != 0) mouse(cx, cy);
		}
		/** Stands and turns until the aim is right. */
		double turn(float yaw, float pitch, int max, double ok) {
			look(yaw, pitch); double err = off(); ok = Math.max(ok, .1);
			for (int i = 0; i < max + 40 && err > ok; i++) { tick(); err = off(); }
			aiming = false; still(); return err;
		}
		static double yaw(double x, double z) { return Math.toDegrees(Math.atan2(-x, z)); }
		static double pitch(Vec3 v) { return Math.toDegrees(-Math.atan2(v.y, Math.hypot(v.x, v.z))); }

		/** Says what it does and why, once per change. */
		void say(String what, String reason) {
			String d = what + (reason.isEmpty() ? "" : ": " + reason); if (d.equals(doing)) return; doing = d;
			JsonObject o = new JsonObject(); var p = mc.player; o.addProperty("t", clock.getAsLong()); o.addProperty("tick", age); o.addProperty("do", what); o.addProperty("why", reason); o.addProperty("at", String.format(Locale.ROOT, "%.2f %.2f %.2f", p.getX(), p.getY(), p.getZ())); notes.append(o).append('\n');
			if (notes.length() > 60000) writeNotes();
		}
		void chose(JsonObject o) { o.addProperty("t", clock.getAsLong()); o.addProperty("tick", age); notes.append(o).append('\n'); }
		private void chose(JsonObject o, String name, long n) { o.addProperty(name, n); chose(o); }
		/** One of the spots found, each within the bound: by chance, the less used ones more likely. */
		Planner.Click spot(List<Planner.Click> l, java.util.function.ToDoubleFunction<BlockPos> cost) { return routes.spot(l, Planner.Click::stance, l.stream().map(k -> cost.applyAsDouble(k.stance())).toList(), feel().vary(), this::chose); }
		String travel() { int n = 0; for (BlockPos p : List.copyOf(trips)) { long from = age; boolean ok = walk(p, around(feet(), null, p)); for (int again = 0; !ok && again < 2; again++) ok = walk(p, around(feet(), null, p)); JsonObject o = new JsonObject(); o.addProperty("trip", ++n); o.addProperty("ok", ok); o.addProperty("ticks", age - from); chose(o); if (!ok) return "incomplete: trip " + n + " did not arrive"; } return "complete"; }
		/** A check that held something back or chose a spot, once per block and kind. "doing" stays as it is. */
		void note(String check, BlockPos p, String what) {
			if (!noted.add(check + p.asLong())) return; JsonObject o = new JsonObject(); o.addProperty("t", clock.getAsLong()); o.addProperty("tick", age); o.addProperty("check", check); o.addProperty("block", p.toShortString()); o.addProperty("what", what); notes.append(o).append('\n');
		}
		final Set<String> noted = new HashSet<>();
		final StringBuilder notes = new StringBuilder();
		void writeNotes() { try { Files.createDirectories(log.getParent()); Files.writeString(Printer.this.log.resolveSibling("decisions.jsonl"), notes, StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("decision log", e); } notes.setLength(0); }

		/** Moves in a world direction with whichever of the eight key combinations fits the way the camera looks now. Returns how far off straight ahead that is. */
		double steer(double x, double z, boolean run) {
			double rel = Mth.wrapDegrees(yaw(x, z) - mc.player.getYRot()); int s = (int) Math.rint(rel / 45), n = Math.abs(s); var o = mc.options;
			set(o.keyUp, n <= 1); set(o.keyDown, n >= 3); set(o.keyRight, s >= 1 && s <= 3); set(o.keyLeft, s <= -1 && s >= -3); set(o.keySprint, run && n <= 1 && !o.keyShift.isDown()); return Math.abs(rel);
		}
		void set(KeyMapping k, boolean down) { if (down) hold(k); else release(k); }
		void halt() { var o = mc.options; for (KeyMapping k : List.of(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keySprint)) release(k); }
		/** How much further the character slides once the keys are up: measured 1.2 times the last step, on any full floor. */
		static final double SLIDE = 2.2;
		/** Nothing to stand on one step away, and a real drop below it. */
		boolean edge(BlockPos c) { for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) { BlockPos n = c.relative(d); boolean open = true; for (int i = 0; i < 3 && open; i++) open = level.getBlockState(n.below(i)).getCollisionShape(level, n.below(i)).isEmpty(); if (open) return true; } return false; }

		/** An errand asked for a way that may be built with dirt. */ boolean spans;
		private Moves moves; Moves moves() { if (moves == null) moves = new Moves(this, track.model(mc)); moves.mayPlace = spans || maySpan && goal != null; moves.careful = feel().gait() == 0; return moves; }
		/** Anywhere the character can get to: by plain walking when that is enough, otherwise by jumps, ladders, water and so on. */
		boolean reach(BlockPos to) { for (int i = 0; ; i++) { boolean ok = reach1(to); if (!track.knocked || i > 4) return ok && !track.knocked; knocked(); } } // pushed in the last moment: go again
		private boolean reach1(BlockPos to) {
			home = feet(); Planner.Flood now = around(feet(), null, to); Moves m = moves(); way = "";
			if (now.contains(to) && Planner.standable(level, to) && (!m.careful || now.path(to).stream().noneMatch(this::edge))) { List<Vec3> c = new ArrayList<>(); for (BlockPos p : now.path(to)) c.add(Vec3.atBottomCenterOf(p).add(0, Planner.floorY(level, p) - p.getY(), 0)); byModel = track.model(mc).ticks(mc.player.position(), corners(c), feel().gait() > 0); way = "plain walking"; boolean ok = walk(to, now); if (!ok) way += " did not get there"; return ok; }
			boolean ok = m.go(to); way = ok ? m.took : m.why; byModel = m.expected; return ok;
		}
		/** Leaves out what lies on a straight level line. */
		static List<Vec3> corners(List<Vec3> c) { List<Vec3> o = new ArrayList<>(); for (int i = 0; i < c.size(); i++) if (i == 0 || i == c.size() - 1 || c.get(i).subtract(c.get(i - 1)).distanceTo(c.get(i + 1).subtract(c.get(i))) > .01) o.add(c.get(i)); return o; }
		/** Pushed or moved by something else: hands off, wait until it lies still, then the way is planned anew from there. */
		void knocked() { say("knocked off course", track.how); shot = null; ease(); (moves == null ? moves() : moves).settle(); } // not moves(): that would take back what a walk under way was allowed
		boolean walk(BlockPos stance, Planner.Flood now) { return walk(stance, now, null); }
		/** How exactly a walk without work of its own ends. 0: it stands still in the middle of the cell. 1: in the cell, and what comes next begins while the body still slides. 2: it runs through, the keys stay down for the walk that follows. */
		int arrive;
		/** The walk has done what it was for before it is over: it ends there, and with arrive 2 it runs on into the next one. */
		java.util.function.BooleanSupplier enough;
		<T> T arriving(int how, java.util.function.BooleanSupplier until, java.util.function.Supplier<T> walk) { int was = arrive; var before = enough; arrive = pr().oldHands ? 0 : how; enough = until; try { return walk.get(); } finally { arrive = was; enough = before; } }
		/** Follows the way with the camera free: it looks along the way, then at the work, and with work to do it already clicks while arriving. */
		boolean walk(BlockPos stance, Planner.Flood now, Work work) {
			try { boolean ok = walked(stance, now, work); meal.finish(); return ok; } finally { meal.drop(); }
		}
		/** What is worked on right after the walk, when the walk itself does not know: looked at while arriving, as with any other work. */ private Vec3 nextAt;
		private boolean walked(BlockPos stance, Planner.Flood now, Work work) {
			List<BlockPos> path = now.path(stance); if (path == null) return false; atStart(); shot = null; Vec3 nextAt = this.nextAt; this.nextAt = null; Routes.Route route = null;
			if (path.isEmpty()) { if (work != null) return true; path = List.of(stance); } else { route = routes.route(level, now, stance, feel(), built.size(), this::edge, this::breathe, this::chose); atStart(); path = route.path(); release(mc.options.keyShift); }
			long set = age; Vec3 from0 = mc.player.position();
			int at = 0, spent = 0, clear = -1, limit = 0, ahead = feel().ahead() > 3 && !oldHands ? AHEAD : feel().ahead(), stuck = 0; double nearest = 99; boolean hop = false, ok = false, told = false; double whole = -1, sprintFrom = 1.4; int again = 0, touch = 0; Model model = track.model(mc);
			double anchorX = mc.player.getX(), anchorZ = mc.player.getZ(); int still = 0;
			for (;;) {
				if (track.knocked) { knocked(); if (again++ > 4) break; now = around(feet(), null, stance); path = now.path(stance); if (path == null) break; if (path.isEmpty()) path = List.of(stance); at = spent = stuck = 0; nearest = 99; route = null; clear = -1; anchorX = mc.player.getX(); anchorZ = mc.player.getZ(); still = 0; }
				while (at + 1 < path.size() && !(route != null && route.keep().contains(at) && flat(path.get(at)) > 1.2) && straight(path.get(at + 1), now)) { at++; spent = 0; }
				if (at > 0 && mc.player.onGround() && path.get(at).getY() == feet().getY() && !straight(path.get(at), now)) { // drifted off the line it wanted to cut: back to the cells of the way
					int near = at; for (int i = 0; i < at; i++) if (path.get(i).getY() == feet().getY() && flat(path.get(i)) < flat(path.get(near))) near = i;
					int back = flat(path.get(near)) < .35 ? near + 1 : near; // standing on that cell already: on to the next one, otherwise it would turn back for ever
					if (near < at - 1) for (int i = at - 1; i >= back; i--) if (i == back || straight(path.get(i), now)) { at = i; spent = 0; break; }
				}
				if (at + 1 < path.size() && !(route != null && route.keep().contains(at)) && mc.player.onGround() && Math.abs(Planner.floorY(level, path.get(at)) - mc.player.getY()) > .3 && Math.abs(Planner.floorY(level, path.get(at + 1)) - mc.player.getY()) < .1 && Math.hypot(path.get(at + 1).getX() + .5 - mc.player.getX(), path.get(at + 1).getZ() + .5 - mc.player.getZ()) < 1.3) { at++; spent = 0; } // landed on the next step already: not back down
				BlockPos cell = path.get(at); boolean last = at == path.size() - 1; var p = mc.player; Vec3 v = p.getDeltaMovement();
				double floor = Planner.floorY(level, cell), dx = cell.getX() + .5 - p.getX(), dz = cell.getZ() + .5 - p.getZ(), d = Math.hypot(dx, dz), dy = floor - p.getY(), slide = p.onGround() ? SLIDE : 3;
				Model.State lies = model.now().rest(0, p.getYRot(), 14); double known = guess || !p.onGround() ? 1 : track.longer(mc, "stop", lies.x() - p.getX(), lies.z() - p.getZ()), rx = guess ? v.x * slide : (lies.x() - p.getX()) * known, rz = guess ? v.z * slide : (lies.z() - p.getZ()) * known, ex = dx - rx, ez = dz - rz; boolean ground = p.onGround() && Math.abs(dy) < .6;
				if (work == null && enough != null && enough.getAsBoolean()) { if (arrive < 2) halt(); return true; }
				if (ground && last && work == null && arrive == 2 && d < .5 && !edge(stance)) return true;
				if (ground && last && Math.hypot(ex, ez) < (work == null ? .2 : .24) && d < (work == null ? .4 : .6)) { track.slides(mc, 0); ok = true; break; }
				if (ground && !last && d < .35) { at++; spent = 0; continue; }
				if (clear != at) { limit = 60 + (int) (8 * d); clear = at; sprintFrom = rhythm.sprintFrom(age); nearest = 99; hop = feel().gait() > 1 && d > (oldHands ? 8 : 5) && roomToHop(cell); }
				double ux = d < .01 ? 0 : dx / d, uz = d < .01 ? 0 : dz / d, along = v.x * ux + v.z * uz, sx = v.x - along * ux, sz = v.z - along * uz; // steer against drifting sideways
				if (d < nearest - .05) { nearest = d; stuck = 0; } else if (p.onGround() && d > .6 && ++stuck > 20) break; // a second without getting nearer: something is in the way
				if (p.onGround() && Math.hypot(p.getX() - anchorX, p.getZ() - anchorZ) > .3) { anchorX = p.getX(); anchorZ = p.getZ(); still = 0; } else if (p.onGround() && ++still > 80) break; else if (!oldHands && still > 10 && shot == null && ground && last && d < .8 && !edge(stance)) { note("close enough", stance, "arrived beside the middle"); ok = true; break; } // four seconds inside the same quarter block: pacing (left, right, left), not getting anywhere
				if (spent++ > limit) break;
				double rest = d; for (int i = at; i + 1 < path.size() && rest < 12; i++) rest += Math.sqrt(path.get(i).distSqr(path.get(i + 1)));
				if (whole < 0) whole = rest; // a short trip needs no look at the way: the feet go sideways just as well
				// where to look: the click that is lined up, the work ahead, or the way
				if (shot != null && !track()) shot = null;
				if (shot == null && age - rested > 4) {
					if (work == null && gather.approaching != null && rest < 3.5 && ground && dy <= .6) {
      Vec3 towardHarvest = Vec3.atCenterOf(gather.approaching).subtract(p.getEyePosition());
      if (Math.abs(Mth.wrapDegrees(yaw(towardHarvest.x,towardHarvest.z)-p.getYRot()))<65 || rest<1.2) look(yaw(towardHarvest.x,towardHarvest.z),pitch(towardHarvest));
     } else if (work == null && nextAt != null && rest < 3.5 && ground && dy <= .6) { Vec3 e = nextAt.subtract(p.getEyePosition()); double a = yaw(e.x, e.z), b = pitch(e); if (Math.hypot(Mth.wrapDegrees(a - p.getYRot()), b - p.getXRot()) > 25) look(a, b);
     } else if (work != null && (rest < Math.max(2, ahead) || ahead > 0 && whole < NEAR)) { Vec3 e = work.at.subtract(p.getEyePosition()); double a = yaw(e.x, e.z), b = pitch(e); if (Math.hypot(Mth.wrapDegrees(a - p.getYRot()), b - p.getXRot()) > 25) look(a, b); } // in view already: no swing to its middle and back
					else if (rest > 2.5 || dy > .6) { BlockPos see = d < 1.6 && !last ? path.get(at + 1) : cell; double a = yaw(see.getX() + .5 - p.getX(), see.getZ() + .5 - p.getZ()), b = Math.clamp(p.getXRot(), 0, rest > 12 ? 25 : 45); if (!oldHands && !last) a = onward(path, at, 5 - d, a); if (oldHands && gather.searching && ground && rest > 4 && dy < .1 && d > 2 && !p.horizontalCollision) {
       a += 20*Math.sin(age*.14); b = 12+16*Math.sin(age*.08);
      }
      double wrong = Math.abs(Mth.wrapDegrees(a - toYaw)); if (!aiming || wrong > 12 || wrong > 1.5 && d * Math.sin(Math.toRadians(wrong)) > .12 || Math.abs(toPitch - b) > 8) look(a, b); }
				}
				boolean past = rx * ux + rz * uz >= d - .05, brake = last && !(work == null && arrive == 2 && !edge(stance)) && (Math.hypot(ex, ez) < .12 || past), coast = dy < .1 && (guess ? !p.onGround() && d < .45 : past && (!p.onGround() && last || !now.contains(BlockPos.containing(lies.x() + ux * .25, cell.getY(), lies.z() + uz * .25)))); double rel = 0;
				if (brake) track.slides(mc, 0);
				if (brake || coast || d < .03) halt(); else rel = steer(ux * .25 - sx, uz * .25 - sz, feel().gait() > 0 && (d > sprintFrom || !last && !oldHands && rest > sprintFrom + 1.5 && dy < .6 && bend(path, at) < 70)); // round a flat corner it keeps running
				boolean up = dy > .6 && (guess || !p.onGround() || d < .8 || p.horizontalCollision && d < 1.2 || lands(model, floor, cell)), jump = up || hop && d > 2 && rel < 14 && (p.onGround() ? touch-- <= 0 && along > .12 && (guess ? d > 6.5 : d - leapt(model, ux, uz) > .4) : mc.options.keyJump.isDown() && d > 6.5); set(mc.options.keyJump, jump); if (jump && p.onGround()) touch = rhythm.touches(age);
				if (last && d < .5 && Math.abs(dy) < .1 && (work == null && arrive == 0 || edge(stance))) hold(mc.options.keyShift);
				if (brake && !told && p.onGround() && along > .05) { told = true; track.promise(mc, "stop", Model.keys(mc)); track.promise("stop, fixed number", 10, new Model.State(p.getX() + v.x * slide, p.getY(), p.getZ() + v.z * slide, 0, 0, 0, true, false, false, false, false, false, 0)); } if (jump && p.onGround()) { track.promise(mc, "jump", Model.keys(mc)); track.leaps(mc, up ? "up" : "hop", Model.keys(mc), 99); }
				if (brake) say("brake", "the model says how far it slides"); else if (up) say("jump", "one block up"); else if (jump) say("sprint and jump", "long clear stretch"); else if (rel > 68) say("strafe", shot != null ? "keeps the work in view" : "no need to turn first"); else if (mc.options.keySprint.isDown()) say("sprint", last ? "to the next spot" : "to the corner at " + cell.getX() + " " + cell.getZ()); else say("walk", rest < 2.5 ? "short step" : "close to the spot");
				if (shot == null) meal.step(rest - (work == null ? 0 : ahead + 1), path, at);
				if (shot != null && onTarget()) fire(); else half();
				if (work != null && ahead > 0 && shot == null && !meal.on() && rest < ahead + 1) { shot = choose(work, feet(), path.subList(at, path.size()), stance); if (shot != null) track(); }
				tick();
			}
			if (ok && work != null) { Vec3 m = mc.player.position().subtract(from0); double len = Math.hypot(m.x, m.z); if (len > 3) stepPast(stance, now, m.x / len, m.z / len); }
			halt(); if (!ok && path == null) { ease(); shot = null; return false; }
			if (!ok) { // this step, and the one it was really at, are not taken the same way again
				BlockPos b = path.get(at), a = at == 0 ? now.from : path.get(at - 1), me = feet(); routes.failed(a, b, built.size()); int i = path.indexOf(me); if (i >= 0 && i + 1 < path.size()) routes.failed(me, path.get(i + 1), built.size()); else if (me.equals(now.from)) routes.failed(me, path.getFirst(), built.size());
				JsonObject o = new JsonObject(); o.addProperty("failed", a.toShortString() + " -> " + b.toShortString()); o.addProperty("stuck", me.toShortString()); chose(o); ease(); shot = null; return false;
			}
			if (route != null && path.size() >= Routes.SHORT) { JsonObject o = new JsonObject(); o.addProperty("walked", (age - set) / 20.0); o.addProperty("expected", Math.round(route.time() * 100) / 100.0); chose(o); }
			if (work == null && arrive == 0 || edge(stance)) { if (work != null) say("crouch", "open edge beside this spot"); hold(mc.options.keyShift); }
			if (work == null) { ease(); if (arrive == 0) stopped(4); }
			mark(stance); return true;
		}
		/** The eyes rest on the way some blocks on and not on each corner: the feet go round the corners, the head turns once. Never so far off that it could not run. */
		private double onward(List<BlockPos> path, int at, double left, double next) {
			BlockPos q = path.get(at); for (int i = at; i + 1 < path.size() && left > 0; i++) { left -= Math.sqrt(q.distSqr(path.get(i + 1))); q = path.get(i + 1); }
			double x = q.getX() + .5 - mc.player.getX(), z = q.getZ() + .5 - mc.player.getZ(); return x * x + z * z < 2.25 ? next : next + Math.clamp(Mth.wrapDegrees(yaw(x, z) - next), -25, 25);
		}
		/** How far the way turns at this corner, in degrees. */
		private double bend(List<BlockPos> path, int at) { if (at + 1 >= path.size()) return 180; BlockPos c = path.get(at), n = path.get(at + 1); return Math.abs(Mth.wrapDegrees(yaw(n.getX() - c.getX(), n.getZ() - c.getZ()) - yaw(c.getX() + .5 - mc.player.getX(), c.getZ() + .5 - mc.player.getZ()))); }
		/** Jumping now, with the keys that are down: does it come down on top of the next cell? */
		boolean lands(Model m, double floor, BlockPos cell) { m.now(); int k = Model.keys(mc); float y = mc.player.getYRot(); Model.State s = m.step(k | Model.JUMP, y); for (int i = 0; i < 14 && !s.ground(); i++) s = m.step(k, y); double x = mc.player.getX(), z = mc.player.getZ(), f = track.longer(mc, "up", s.x() - x, s.z() - z); return s.ground() && Math.abs(s.y() - floor) < .1 && Math.abs(x + (s.x() - x) * f - cell.getX() - .5) < .8 && Math.abs(z + (s.z() - z) * f - cell.getZ() - .5) < .8; }
		/** How far a jump right now and the stop after it would carry. */
		double leapt(Model m, double ux, double uz) { m.now(); int k = Model.keys(mc); float y = mc.player.getYRot(); Model.State s = m.step(k | Model.JUMP, y); for (int i = 0; i < 16 && !s.ground(); i++) s = m.step(k, y); s = m.rest(0, y, 12); double dx = s.x() - mc.player.getX(), dz = s.z() - mc.player.getZ(); return (dx * ux + dz * uz) * track.longer(mc, "hop", dx, dz); }
		/** Head room for a jump along the straight line: measured rise 1.25, or 1.2 under a ceiling three blocks up, at the same speed. */
		boolean roomToHop(BlockPos to) {
			double x = mc.player.getX(), z = mc.player.getZ(), dx = to.getX() + .5 - x, dz = to.getZ() + .5 - z, d = Math.hypot(dx, dz); int y = to.getY();
			for (double k = 0; k <= d; k += .4) for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) { BlockPos c = BlockPos.containing(x + dx * k / d + i * .35, y, z + dz * k / d + j * .35); if (Planner.low(level, c) || !level.getBlockState(c.above(2)).getCollisionShape(level, c.above(2)).isEmpty()) return false; }
			return true;
		}
		/** Remembers a spot inside the build that stays open. */
		void mark(BlockPos stance) {
			if (stance.getY() > home.getY() + 2 && (inside == null || stance.getY() <= inside.getY() || rows.headMap(inside.getY()).isEmpty()) && stance.getX() > x0 + 1 && stance.getX() < x1 - 1 && stance.getZ() > z0 + 2 && stance.getZ() < z1 - 2 && !temporary.contains(stance.below()) && want.containsKey(stance.below()) && !(want.get(stance.below()).is(Blocks.GLASS)) && staysOpen(stance) && staysOpen(stance.above()) && (inside == null || stance.getY() < inside.getY() || inner(stance) > inner(inside))) inside = stance;
		}

		// ---- clicks lined up ahead of time ----
		/** The work of one stop: the layer of "first", the place to look at while arriving, and whether it is water. */
		final class Work {
   BlockPos previous, continuation;
   void placed(BlockPos p){
    continuation=null;
    if(previous!=null&&previous.distManhattan(p)==1){
     BlockPos next=p.offset(p.subtract(previous));
     if(near.contains(next)&&want.get(p).equals(want.get(next)))continuation=next;
    }
    previous=p;
   }
			final BlockPos first; final BlockState w; final boolean pour; final Vec3 at; final List<BlockPos> near = new ArrayList<>(); final Set<BlockPos> skip = new HashSet<>(); final Map<BlockPos, Integer> miss = new HashMap<>(); final double reach;
			Work(BlockPos first, BlockState w, boolean pour, BlockPos stance, Vec3 at) { this.first = first; this.w = w; this.pour = pour; this.at = at; Better b = pour ? null : better(first); reach = b == null ? Double.POSITIVE_INFINITY : b.reach(blueprint.mod.core.run.Trace.Kind.PLACE); for (BlockPos p : rows.getOrDefault(first.getY() - (upward(want.get(first)) ? 1 : 0), List.of(first))) if (p.distSqr(stance) < 60 && (things == null || pour || things.of.get(p) == things.of.get(first))) near.add(p);
				if (!pour && !oldHands && UP >= 0) for (int y = first.getY() - 1; y <= first.getY() + UP; y++) for (BlockPos p : rows.getOrDefault(y, List.of())) if (p.distSqr(stance) < 60 && !upward(want.get(p)) && level.getBlockState(p).canBeReplaced() && !near.contains(p)) near.add(p); // whatever is allowed from here, also of the next layers and of other things: fewer stops
				if (!pour && wall(first)) for (BlockPos p : things.of.get(first).cells) if (p.getY() > first.getY() && p.distSqr(stance) < 60) near.add(p); }
		}
		record Shot(Work job, BlockPos p, BlockState w, Planner.Click aim, long since, double from, boolean moving) { Item item() { return job.pour ? Items.WATER_BUCKET : Steps.item(w); } }
		record Sent(long at, boolean pour) {}
		long rested = -9; Shot shot; final Map<BlockPos, Sent> sent = new LinkedHashMap<>(); int onTheMove; BlockHitResult hit; java.util.function.Consumer<JsonObject> extra;
		boolean crouched() { return mc.player.isCrouching() && mc.options.keyShift.isDown(); }
		int slotOf(Item it) { var inv = mc.player.getInventory(); if (inv.getItem(inv.getSelectedSlot()).is(it)) return inv.getSelectedSlot(); for (int i = 0; i < 9; i++) if (inv.getItem(i).is(it)) return i; return -1; }

		/** The next click: smallest turn first along a row, outer rows before nearer ones, the item in hand before another. path: what must stay free while still walking. */
		Shot choose(Work job, BlockPos here, List<BlockPos> path, BlockPos stance) { return choose(job, here, path, stance, crouched()); }
		double lift; boolean leaping; /** On the run-up to a gap. */ boolean takeOff;
		Vec3 eyes(boolean low) { if (lift > 0) return mc.player.position().add(0, 1.62 + lift, 0); return low == mc.player.isCrouching() ? mc.player.getEyePosition() : mc.player.position().add(0, low ? Planner.CROUCH_EYE : 1.62, 0); }
		Shot choose(Work job, BlockPos here, List<BlockPos> path, BlockPos stance, boolean low) { Planner.crouching = low; seeing(); try { return choose1(job, here, path, stance, low); } finally { Planner.crouching = true; Planner.viewYaw = Double.NaN; } }
		private void seeing() { Planner.viewYaw = mc.player.getYRot(); Planner.viewPitch = mc.player.getXRot(); }
		private int sweep; private float lastYaw; // which way round the last clicks went
		Shot choose1(Work job, BlockPos here, List<BlockPos> path, BlockPos stance, boolean low) {
			Vec3 eye = eyes(low); float yaw = mc.player.getYRot(), pitch = mc.player.getXRot(); Item inHand = mc.player.getMainHandItem().getItem(); boolean moving = path != null, floor = job.first.getY() <= here.getY(); int mine = depth(here); long began = System.nanoTime();
			record Cand(BlockPos p, double key, double turn) {} List<Cand> l = new ArrayList<>();
			for (BlockPos p : job.near) {
				BlockState w = want.get(p), s = level.getBlockState(p); boolean given = p.equals(job.first); if (job.skip.contains(p) || sent.containsKey(p)) continue;
				if (job.pour) { if (!Steps.wet(w) || Steps.wet(s) || s.getBlock() != w.getBlock()) continue; }
				else if (!s.isAir() && !s.canBeReplaced() || s.getBlock() == w.getBlock() || Placement.secondHalf(w) || Steps.unsupported(w) || w.getBlock() instanceof DoorBlock && !given || w.getBlock() instanceof SignBlock || w.getBlock() instanceof TntBlock || plant(w) && !plant(job.w) || upward(w) && !given) continue;
				int up = job.pour ? 0 : !oldHands ? p.getY() - job.first.getY() : things != null ? Math.max(0, p.getY() - job.first.getY()) : 0;
				Vec3 c = Vec3.atCenterOf(p).subtract(eye); double d = c.length(); if (d > Planner.REACH + .9 || !given && d > job.reach) continue;
				double a = Math.hypot(Mth.wrapDegrees(yaw(c.x, c.z) - yaw), pitch(c) - pitch);
				int rowBonus = !moving && !job.pour && p.equals(job.continuation) && w.is(Block.byItem(inHand)) ? 100 : 0;
    l.add(new Cand(p, a - rowBonus + (given && !moving ? -1000 : 0) + (job.pour ? 0 : !oldHands && slotOf(Steps.item(w)) >= 0 ? w.is(Block.byItem(inHand)) ? 0 : SWAP /* a number key goes with the same click */ : Batches.later(w.is(Block.byItem(inHand)), slotOf(Steps.item(w)) >= 0, Steps.item(w) == nextUp) + (floor ? 15 * (6 - d) : -60 * depth(p) + 10 * (6 - d)) + 25 * up), a));
			}
			if (moving && !oldHands) l.removeIf(c -> c.turn > 60 && !c.p.equals(job.first)); // over the shoulder: that one is just as well taken on arrival, without the head going there and back
			if (!moving || !oldHands) l.replaceAll(c -> { Vec3 q = Vec3.atCenterOf(c.p).subtract(eyes(low)); double x = Mth.wrapDegrees(yaw(q.x, q.z) - yaw); return new Cand(c.p, c.key + (sweep * x < -8 ? 45 - x * sweep * .5 : 0), c.turn); }); // on round the same way rather than back and forth
			l.sort(Comparator.comparingDouble(Cand::key)); int looked = 0;
			for (Cand k : l) {
				BlockPos p = k.p; BlockState w = want.get(p), s = level.getBlockState(p); if (moving) { if (System.nanoTime() - began > 5_000_000 || ++looked > 30) return null; } else { breathe(); eye = eyes(low); }
				if (job.pour) { if (!Steps.sealed(level, p, want)) { note("rim open", p, "not poured yet: water would run out"); continue; } if (slotOf(Items.WATER_BUCKET) < 0) continue; Planner.Click a = Planner.line(level, mc.player, p, here, eye); if (a != null) return new Shot(job, p, w, a, age, k.turn, moving); continue; }
				boolean given = p.equals(job.first); if (!w.canSurvive(level, p) || Steps.falls(level, p, w) || !Steps.railSafe(level, p, w, want) || !given && (!ready(p) || !touches(p) && !stacks(p))) continue;
				boolean solid = !w.getCollisionShape(level, p).isEmpty(); Item item = Steps.item(w); if (w.is(Blocks.SCAFFOLDING) && inHand != item) { if (moving) continue; if (!select(item)) continue; } // its outline depends on the item in hand
				if (leaping && solid && !given && !wall(p)) continue;
				if (moving && solid && crosses(p, w)) continue; // finding another way to the chest takes too long while walking
				if (solid && !given && (closesIn(p) || shutsRoom(p, w) || lastWayIn(p, w))) { note("exit kept", p, "left out for now: it would shut in a place that is still needed"); continue; }
				if (solid && !given && p.getY() > here.getY() && depth(p) < mine - 1 || count(item) == 0 || moving && slotOf(item) < 0) continue;
				if (solid && new AABB(p).inflate(.02).intersects(mc.player.getBoundingBox()) || w.getBlock() instanceof BedBlock && new AABB(p.relative(w.getValue(BedBlock.FACING))).inflate(.02).intersects(mc.player.getBoundingBox())) continue;
				if (solid && moving) { boolean cross = false; for (BlockPos c : path) cross |= c.equals(p) || c.above().equals(p) || path.size() > 1 && Math.abs(c.getX() - p.getX()) + Math.abs(c.getZ() - p.getZ()) < 2 && (p.getY() == c.getY() || p.getY() == c.getY() + 1); cross |= bodyPasses(p, path.getFirst()); if (cross) continue; }
				BlockState step = Steps.next(level, p, s, w); Planner.Click a = Planner.aimFrom(level, mc.player, new ItemStack(item), p, step, here, eye, Planner.REACH, false);
				if (a == null || !low && Steps.opens(level.getBlockState(a.hit().getBlockPos()))) continue;
				if (solid && !way(stance, home, p) || solid && moving && !way(here, stance, p)) { note("exit kept", p, "left out for now: it would shut the way out"); continue; }
				return new Shot(job, p, step, a, age, k.turn, moving);
			}
			return null;
		}
		/** Would the body run into a block put at p on its straight line to c? The line cuts corners, so it also goes through cells the way does not list. */
		boolean bodyPasses(BlockPos p, BlockPos c) {
			Vec3 a = mc.player.position(), b = new Vec3(c.getX() + .5, a.y, c.getZ() + .5); int low = Math.min(feet().getY(), c.getY()), high = Math.max(feet().getY(), c.getY()) + 1; if (p.getY() < low || p.getY() > high) return false;
			AABB box = new AABB(p.getX() - .35, a.y - 1, p.getZ() - .35, p.getX() + 1.35, a.y + 1, p.getZ() + 1.35); return box.contains(a) || box.contains(b) || box.clip(a, b).isPresent();
		}
		/** Follows the target with the camera as the character moves. False when it can no longer be clicked. */
		boolean track() { Planner.crouching = crouched(); seeing(); try { return track1(); } finally { Planner.crouching = true; Planner.viewYaw = Double.NaN; } }
		private long besideOf = -1; private BlockPos besideAt; private float besideYaw, besidePitch;
		boolean track1() {
			Shot s = shot; if (age - Math.max(s.since, nextClick) > (waiting && !s.moving ? 200 : 24)) { miss(s); return false; } if (slotOf(s.item()) < 0) return false;
			if (mc.player.getDeltaMovement().horizontalDistance() > .02 || !mc.player.onGround()) {
				Vec3 eye = mc.player.getEyePosition(); Planner.Click a = s.job.pour ? Planner.line(level, mc.player, s.p, feet(), eye) : Planner.aimFrom(level, mc.player, new ItemStack(s.item()), s.p, s.w, feet(), eye, Planner.REACH, false);
				if (a == null) return false; shot = s = new Shot(s.job, s.p, s.w, a, s.since, s.from, s.moving);
			}
			if (besideOf != s.since || !s.p.equals(besideAt)) { besideOf = s.since; besideAt = s.p; double far = s.aim.hit() == null ? 4 : s.aim.hit().getLocation().distanceTo(mc.player.getEyePosition()); besideYaw = rhythm.beside(far); besidePitch = rhythm.beside(far); }
			boolean mid = age - Math.max(s.since, nextClick) > 8; look(s.aim.yaw() + (mid ? 0 : besideYaw), s.aim.pitch() + (mid ? 0 : besidePitch)); return true;
		}
		void miss(Shot s) { if (s.job.miss.merge(s.p, 1, Integer::sum) > 1 || !s.moving) s.job.skip.add(s.p); }
		/** Would a click right now, with the crosshair where it is, do exactly the wanted thing? Also with the direction the server last heard, when that matters. */
		long clickedAt = -99, nextClick = -99, letGo = -1; // for the delay between clicks, and for how long the button stays down
		void clicked() { clickedAt = age; nextClick = age + rhythm.afterClick(feel().click(), crouched() || raised > 0, age); }
		boolean onTarget() { Planner.crouching = crouched(); try { return onTarget1(); } finally { Planner.crouching = true; } }
		/** Pistons, observers, dispensers, droppers: would it also come out right with every direction the head may still have on the server? See Heard. */
		boolean headThere(ItemStack stack, BlockHitResult h, BlockState w) { return trusting || Heard.all(head -> Steps.gives(Planner.predict(level, mc.player, stack, h, sentYaw, sentPitch, (float) head), w)); }
		boolean waiting; private BlockPos waitedFor; private void waited(BlockPos p) { headTicks++; if (!p.equals(waitedFor)) { waitedFor = p; headWaits++; } }
		boolean onTarget1() {
			waiting = false;
			Shot s = shot; if (age < nextClick) return false; int slot = slotOf(s.item()); if (slot < 0) return false; ItemStack stack = mc.player.getInventory().getItem(slot);
			if (!(mc.player.raycastHitResult(1, mc.player) instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK) return false; hit = h;
			if (s.job.pour) return h.getBlockPos().equals(s.p) && !mc.options.keyShift.isDown() && !mc.player.isCrouching();
			if (Steps.opens(level.getBlockState(h.getBlockPos())) && !crouched()) return false;
			if (!Steps.gives(Planner.predict(level, mc.player, stack, h, mc.player.getYRot(), mc.player.getXRot(), s.p), s.w)) return false;
			if (!Steps.directional(s.w)) return true; if (!Steps.gives(Planner.predict(level, mc.player, stack, h, sentYaw, sentPitch, s.p), s.w)) return false;
			if (headThere(stack, h, s.w)) return true; waiting = true; waited(s.p); return false;
		}
		/** Presses use in this tick, with the number key in the same tick when the item is not in hand yet. Ends right after the game handled it. */
		boolean fire() {
			Shot s = shot; int slot = slotOf(s.item()); KeyMapping num = null;
			if (slot != mc.player.getInventory().getSelectedSlot()) press(num = mc.options.keyHotbarSlots[slot]);
			double speed = Math.hypot(mc.player.getX() - mc.player.xo, mc.player.getZ() - mc.player.zo) * 20, turning = Math.hypot(vx, vy); boolean swap = num != null, low = mc.player.isCrouching(), air = !mc.player.onGround(), rim = s.job.pour && Steps.sealed(level, s.p, want);
			press(mc.options.keyUse); Heard.click(s.p); clicks++; clicked(); int longer = s.job.pour || s.w.getBlock() instanceof SignBlock ? 0 : rhythm.holds(); if (s.w.getBlock() instanceof SignBlock) signed = 40; half(); if (longer == 0) release(mc.options.keyUse); else letGo = age + longer; if (num != null) release(num); while (signed > 0) tick();
			boolean ok = s.job.pour || Steps.kin(level.getBlockState(s.p).getBlock(), s.w.getBlock()); shot = null; if (ok && !s.job.pour) clicked.add(s.p);
			extra = o -> { o.addProperty("walkingBlocksPerS", Math.round(speed * 100) / 100.0); o.addProperty("cameraDegPerS", Math.round(turning)); o.addProperty("turnedDeg", Math.round(s.from)); o.addProperty("ticksFromChoice", age - s.since); o.addProperty("slotSwapSameTick", swap); o.addProperty("crouched", low); o.addProperty("inAir", air); if (s.job.pour) o.addProperty("rimClosed", rim); };
			record(s.p, s.w, s.aim, hit, 0, 1, ok ? null : "nothing appeared"); extra = null;
			double round = Mth.wrapDegrees(mc.player.getYRot() - lastYaw); if (Math.abs(round) > 8) sweep = (int) Math.signum(round); lastYaw = mc.player.getYRot(); rested = age; if (ok) { s.job.placed(s.p); sent.put(s.p, new Sent(age, s.job.pour)); s.job.skip.add(s.p); if (speed > .5) onTheMove++; } else miss(s);
			return ok;
		}

		private final Random slips = new Random((seed != 0 ? seed : routes.seed) ^ 0x51195L); private long slipAt; private String lastSlip = "";
		/** Is it time for a small mistake? Rare, well apart, never the same kind twice running, never high up or at an edge. */
		boolean slip(String kind) {
			if (slipAt == 0) slipAt = age + 160 + slips.nextInt(160); if (age < slipAt || kind.equals(lastSlip) || deck != null || raised > 0 || mistakesOff() != null || edge(feet())) return false;
			slipAt = age + 240 + slips.nextInt(240); lastSlip = kind; mistakesMade++; JsonObject o = new JsonObject(); o.addProperty("mistake on purpose", kind); o.addProperty("at", feet().toShortString()); chose(o); return true;
		}
		/** Looks a little past the block, sees it, comes back. Nothing is clicked in between. */
		void lookPast(Shot s) {
			double x = Mth.wrapDegrees(s.aim.yaw() - mc.player.getYRot()), y = s.aim.pitch() - mc.player.getXRot(), d = Math.hypot(x, y); if (d < 25 || !slip("looked past it")) return; double k = (7 + slips.nextInt(6)) / d;
			look(s.aim.yaw() + x * k, Math.clamp(s.aim.pitch() + y * k * .5, -85, 85)); for (int i = 0; i < 16 && off() > 1; i++) tick(); ticks(2);
		}
		/** Holds the key a moment too long at a stop, ends up a little past the spot and steps back. Only with level floor two blocks on. */
		void stepPast(BlockPos stance, Planner.Flood now, double ux, double uz) {
			BlockPos a = BlockPos.containing(stance.getX() + .5 + ux, stance.getY(), stance.getZ() + .5 + uz), b = BlockPos.containing(stance.getX() + .5 + 2 * ux, stance.getY(), stance.getZ() + .5 + 2 * uz);
			for (BlockPos c : List.of(a, b, new BlockPos(a.getX(), a.getY(), stance.getZ()), new BlockPos(stance.getX(), a.getY(), a.getZ()))) if (!now.contains(c) || edge(c) || Math.abs(Planner.floorY(level, c) - Planner.floorY(level, stance)) > .01) return; if (edge(stance) || !slip("held the key too long")) return;
			for (int i = 0; i < 3; i++) { steer(ux, uz, false); tick(); } halt(); stopped(4);
			for (int i = 0; i < 20 && flat(stance) > .25; i++) { steer(stance.getX() + .5 - mc.player.getX(), stance.getZ() + .5 - mc.player.getZ(), false); tick(); } halt(); stopped(4);
		}
		/** Clicks before the crosshair is there: at nothing but air, with a plain block in hand and an empty other hand, so the game does nothing. */
		void clickEarly(Shot s) {
			if (mc.player.getMainHandItem().getItem() instanceof BlockItem && mc.player.getOffhandItem().isEmpty() && mc.player.raycastHitResult(1, mc.player).getType() == HitResult.Type.MISS && slip("clicked too early")) { press(mc.options.keyUse); half(); release(mc.options.keyUse); tick(); }
		}

		/** Everything that can be done from this spot, one click after the other: the next one is chosen while the last one is being answered. */
		void stand(Work job) {
			BlockPos here = feet(); boolean tried = false; say(job.pour ? "pour" : "place", "everything in reach from " + here.getX() + " " + here.getZ()); long limit = age + 600;
			while (age < limit) {
				if (track.knocked) { knocked(); if (!feet().equals(here)) break; }
				if (shot == null) shot = choose(job, feet(), null, here);
				if (shot == null) {
					if (job.pour) { if (count(Items.WATER_BUCKET) == 0 || slotOf(Items.WATER_BUCKET) >= 0 || !select(Items.WATER_BUCKET)) break; continue; }
					if (!tried && !mc.options.keyShift.isDown()) { tried = true; job.skip.removeIf(p -> !sent.containsKey(p)); Shot lower = choose(job, feet(), null, here, true); if (lower == null) break; say("crouch", "to see " + name(lower.w) + " from lower down, or because the block here opens"); hold(mc.options.keyShift); look(lower.aim.yaw(), lower.aim.pitch()); crouched(true, 2); continue; }
					break;
				}
				if (slotOf(shot.item()) < 0) { if (hotbar(shot.item()) < 0) { job.skip.add(shot.p); shot = null; continue; } if (tried) { hold(mc.options.keyShift); crouched(true, 2); } }
				if (!track()) { shot = null; tick(); continue; }
				atStart(); if (shot.since >= age - 1) lookPast(shot);
				for (int i = 0; shot != null && !onTarget(); i++) { if (i == 1) clickEarly(shot); tick(); if (!track()) shot = null; else if (i > 6 && !waiting && age > nextClick + 2 && off() < .2) { miss(shot); shot = null; } }
				if (shot != null) fire();
			}
			ease(); shot = null;
		}
		/** The server's answers, read later so that nothing waits for them: did each click become what was wanted? */
		void settleSent() { if (!sent.isEmpty()) say("wait", "for the server's answers"); for (int i = 0; i < 20 + Mind.patience(Latency.Kind.PLACE, 60) && !sent.isEmpty(); i++) { confirm(); if (!sent.isEmpty()) tick(); } }
		void confirm() {
			if (sent.isEmpty()) return;
			int most = Mind.patience(Latency.Kind.PLACE, 60), wet = Mind.patience(Latency.Kind.PLACE, 12);
			for (var it = sent.entrySet().iterator(); it.hasNext(); ) {
				var e = it.next(); BlockPos p = e.getKey(); long old = age - e.getValue().at; BlockState w = want.get(p), got = level.getBlockState(p); boolean pour = e.getValue().pour;
				if (old < 4 || pour && !Steps.wet(got) && old < wet || pending(p) && old < most) continue; it.remove(); // rails and leaves settle one update later
				boolean good = pour ? Steps.wet(got) : !pending(p) && (Steps.same(got, Steps.next(level, p, Blocks.AIR.defaultBlockState(), w)) || w.getBlock() instanceof MultifaceBlock && Steps.canGrow(got, w));
				if (!pour && !pending(p)) Mind.timing.get().kept(Latency.Kind.PLACE, good);
				if (pour && good) { filled++; built.add(p); why.remove(p); }
				else if (good) { placed++; did(p); stands(p); why.remove(p); tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); }
				else { retries++; tries.merge(p, 1, Integer::sum); fail(p, "server", pour ? "the water did not go in" : pending(p) ? "the server did not confirm the click" : "the server made it " + got); }
			}
		}

		private double flat(BlockPos c) { return Math.hypot(c.getX() + .5 - mc.player.getX(), c.getZ() + .5 - mc.player.getZ()); }
		/** Every cell the body would touch on a straight line is floor at the same height. */
		boolean straight(BlockPos to, Planner.Flood now) {
			double x = mc.player.getX(), z = mc.player.getZ(), dx = to.getX() + .5 - x, dz = to.getZ() + .5 - z, d = Math.hypot(dx, dz); int y = feet().getY(); if (to.getY() != y || d > 40) return false;
			for (double k = 0; k <= d; k += .25) for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) if (!now.contains(BlockPos.containing(x + dx * k / d + i * .32, y, z + dz * k / d + j * .32))) return false;
			return true;
		}

		// ---- items ----
		/** Hotbar slot holding the item; fetches it from the backpack through the open inventory when needed. */
		int hotbar(Item it) {
			var inv = mc.player.getInventory();
			for (int i = 0; i < 9; i++) if (inv.getItem(i).is(it)) return i;
			int from = -1, to = -1;
			for (int i = 9; i < 36 && from < 0; i++) if (inv.getItem(i).is(it)) from = i;
			if (from < 0) return -1;
			List<Item> coming = mc.player.isCreative() ? List.of() : comingItems(96); if (!coming.isEmpty()) to = placeFor(coming, new HashSet<>(List.of(it, HELPER.asItem()))); // an empty place, or a block the coming work can do without; tools and food stay
			for (int i = 0; i < 9 && to < 0; i++) if (inv.getItem(i).isEmpty()) to = i;
			if (to < 0) {
				Set<Item> need = new HashSet<>(Set.of(HELPER.asItem()));
				want.forEach((p, s) -> { if (!s.equals(level.getBlockState(p))) need.add(Steps.item(s)); if (Steps.wet(s)) need.add(Items.WATER_BUCKET); if (Steps.source(s)) need.add(Steps.bucket(s)); if (Steps.fills(level.getBlockState(p), s)) need.add(Steps.fillBucket(s)); });
				for (int i = 8; i >= 0 && to < 0; i--) if (!need.contains(inv.getItem(i).getItem())) to = i;
			}
			if (to < 0) { // the one that is needed last, or least
				Map<Item, long[]> use = new HashMap<>(); want.forEach((p, s) -> { if (level.getBlockState(p).getBlock() != s.getBlock() && !sent.containsKey(p)) { long[] u = use.computeIfAbsent(Steps.item(s), k -> new long[]{999, 0}); if (p.getY() < u[0]) { u[0] = p.getY(); u[1] = 0; } if (p.getY() == u[0]) u[1]++; } });
				long worst = Long.MIN_VALUE; for (int i = 0; i < 9; i++) { Item h = inv.getItem(i).getItem(); long[] u = use.get(h); long v = u == null ? h == HELPER.asItem() ? 1L << 30 : 1L << 40 : (u[0] + 2048) * 100000 - Math.min(u[1], 99999); if (v > worst) { worst = v; to = i; } }
			}
			if (mc.player.isCreative()) { // the bag key opens another screen there: the two stacks change places the way that screen does it
				final int a = from, b = to; input(); later(() -> { if (!mc.player.isCreative()) return; ItemStack up = inv.getItem(a).copy(), down = inv.getItem(b).copy(); for (int k : new int[]{a, b}) { ItemStack s = k == b ? up : down; mc.player.inventoryMenu.getSlot(place(k)).setByPlayer(s); mc.gameMode.handleCreativeModeItemAdd(s, place(k)); } mc.player.inventoryMenu.broadcastChanges(); });
				until(() -> inv.getItem(b).is(it), 10); return inv.getItem(b).is(it) ? b : -1;
			}
			say("backpack", "fetch " + new ItemStack(it).getHoverName().getString()); releaseAll(); inventory = true; click(mc.options.keyInventory);
			for (int i = 0; i < 20 && !(mc.gui.screen() instanceof InventoryScreen); i++) tick();
			if (!(mc.gui.screen() instanceof InventoryScreen)) { inventory = false; return -1; }
			final int f = from, t = to;
			input(); ticks(rhythm.ticks(feel().bag(), 1, age)); // the same request the game sends for a number key pressed over a slot
			forGameThread.add(() -> mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, f, t, ContainerInput.SWAP, mc.player)); ticks(rhythm.ticks(feel().bag(), 1, age)); until(() -> inv.getItem(t).is(it), 10);
			if ((it == Items.BUCKET || it == Items.WATER_BUCKET || it == Items.LAVA_BUCKET || it == Items.POWDER_SNOW_BUCKET)) for (int i = 0, j = 9; i < 9; i++) { // buckets hardly stack: bring up a whole row while the inventory is open
				if (i == t || inv.getItem(i).is(it)) continue; while (j < 36 && (j == f || !inv.getItem(j).is(it))) j++; if (j >= 36) break;
				final int a = j++, b = i; input(); forGameThread.add(() -> mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, a, b, ContainerInput.SWAP, mc.player)); ticks(rhythm.ticks(feel().bag() / 2.0, 1, age)); until(() -> inv.getItem(b).is(it), 10);
			}
			if (!coming.isEmpty() && BlueprintMod.care.sort()) stage(coming, it);
			forGameThread.add(() -> mc.player.closeContainer()); closed();
			inventory = false;
			return inv.getItem(t).is(it) ? t : -1;
		}
		/** One item for each of the next blocks, in the order of work: the thing at hand first, then the ones after it. Buckets where water or lava goes in. Only what is in the bag. Empty before the order of work is known. A planner for the whole stock can take this list, or replace what Coming makes of it. */
		private List<Item> comingItems(int most) {
			List<Item> l = new ArrayList<>(); Map<Item, Boolean> have = new HashMap<>(); int[] n = {0};
			for (int turn = 0; turn < 2; turn++) for (var row : things == null || lines == null ? rows.entrySet() : lines) {
				if (l.size() >= most) return l; boolean now = things == null || current == null || row.getValue().isEmpty() || things.of.get(row.getValue().getFirst()) == current; if (now != (turn == 0)) continue;
				Todo td = todo(row.getValue());
				for (int i = td.left.nextSetBit(0); i >= 0 && i < td.size && l.size() < most; i = td.left.nextSetBit(i + 1)) {
					if ((++n[0] & 127) == 0) breathe(); if (n[0] > 3000) return l; /* asked at every stop: in a large build with little in the bag it would look at all of it each time */ BlockPos p = td.row.get(i); BlockState w = want.get(p), s = level.getBlockState(p); if (sent.containsKey(p) || Placement.done(s, w) || Placement.secondHalf(w) || Steps.unsupported(w) && !Steps.source(w)) continue;
					Item a = Steps.source(w) ? Steps.bucket(w) : Steps.same(s, w) || Steps.till(s, w) ? null : Steps.item(w); if (a != null && have.computeIfAbsent(a, k -> count(k) > 0)) l.add(a);
					if (Steps.wet(w) && !Steps.wet(s) && have.computeIfAbsent(Items.WATER_BUCKET, k -> count(k) > 0)) l.add(Items.WATER_BUCKET);
				}
			}
			return l;
		}
		/** Which place in the hotbar may be used for something else. -1: none without a loss. */
		private int placeFor(List<Item> coming, Set<Item> keep) {
			List<Coming.Slot<Item>> bar = new ArrayList<>(); for (int i = 0; i < 9; i++) { ItemStack s = mc.player.getInventory().getItem(i); bar.add(new Coming.Slot<>(s.getItem(), s.isEmpty(), s.getItem() instanceof BlockItem && !Care.plain(s))); }
			return Coming.giveUp(bar, coming, 48, keep);
		}
		/** What to bring up so that the bag stays shut for the longest stretch of the coming work (Hotbar). Tools, food and the like stay where the player keeps them, and so do the helper blocks. first: also wanted, before everything else. */
		private Hotbar.Plan barFor(List<Item> coming, List<Item> first) {
			List<ItemStack> l = bag(); List<Hotbar.Slot> now = new ArrayList<>(); Set<String> keep = new HashSet<>(Set.of(BlueprintAccounting.id(HELPER.asItem()))), lasting = new HashSet<>(); List<String> next = new ArrayList<>();
			for (int i = 0; i < l.size(); i++) {
				ItemStack s = l.get(i); if (s.isEmpty()) { now.add(Hotbar.Slot.EMPTY); continue; } String id = BlueprintAccounting.id(s.getItem()); now.add(new Hotbar.Slot(id, s.getCount()));
				if (i < 9 && !(s.getItem() instanceof BlockItem && !Care.plain(s))) keep.add(id); if (s.isDamageableItem()) lasting.add(id);
			}
			for (Item i : first) next.add(BlueprintAccounting.id(i)); for (Item i : coming) next.add(BlueprintAccounting.id(i));
			return Hotbar.plan(now, next, keep, lasting);
		}
		/** The bag is open for one item: up to four more stacks are brought up with it, those that are needed first, each to the place that is needed last. */
		private void stage(List<Item> coming, Item got) {
			var inv = mc.player.getInventory(); int more = 0;
			for (Hotbar.Swap s : barFor(coming, List.of(got)).swaps()) {
				if (more++ >= 4) return; final int a = s.from(), b = s.to(); Item i = inv.getItem(a).getItem(); input(); forGameThread.add(() -> mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, a, b, ContainerInput.SWAP, mc.player)); ticks(rhythm.ticks(feel().bag() / 2.0, 1, age)); until(() -> inv.getItem(b).is(i), 10);
			}
		}
		/** What the stops after this one need most: at this stop it goes last, and is in hand for the next. */
		private Item nextUp;
		private void lookAhead() { List<Item> l = comingItems(160); nextUp = l.size() < 60 ? null : Coming.first(l.subList(40, l.size()), 1).stream().findFirst().orElse(null); }

		// ---- looking after the character: only while the Printer is ON, each with its own switch ----
		boolean caring, shopping; private long caredAt = -99, laidOut = -999; private final Set<String> told = new HashSet<>();
		private static final net.minecraft.world.entity.EquipmentSlot[] BODY = {net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
		List<ItemStack> bag() { return mc.player.getInventory().getNonEquipmentItems(); }
		int find(java.util.function.Predicate<ItemStack> ok) { var l = bag(); for (int i = 0; i < l.size(); i++) if (!l.get(i).isEmpty() && ok.test(l.get(i))) return i; return -1; }
		void tell(String s) { if (told.add(s)) problems.add(s); }
		/** A look every tick, and only where the character stands safely. Whatever was going on continues afterwards with the same keys, hand and view. */
		void care() { if (mc.player.isCreative()) return; // nothing to eat, wear or sort: Creative needs none of it, and the bag there is the creative inventory
			var p = mc.player; Care c = BlueprintMod.care; if (dead || p == null || inventory || leaping || signed > 0 || !p.onGround() || mc.gui.screen() != null || miner.perils.acting()) return;
			// The one answer to low health: whatever comes before it (breath, lava, fire, a fall) is dealt with by Perils and a mob by Fight; then it rests here, or, with resting switched off, a character that lives by itself at least eats.
			if (unhealed && (!miner.on || p.getHealth() > c.restAt())) unhealed = false; boolean hurt = !unhealed && !resting && !foodFirst && !miner.perils.before(Danger.LOW_HEALTH), feed = hurt && survival.active && !c.rest() && p.getHealth() <= 6 && age - fedAt > 200;
			boolean totem = c.totem() && !Care.saves(p.getOffhandItem()) && find(Care::saves) >= 0, low = hurt && c.rest() && p.getHealth() <= c.restAt(), look = false; if (age - caredAt > 20) { caredAt = age; look = c.armour() && !survival.making && piece() != null; }
			if (!totem && !low && !look && !feed) return; caring = true; Inputs.Claim before = take("care", Inputs.HEALTH); Set<KeyMapping> keys = new LinkedHashSet<>(held); int slot = p.getInventory().getSelectedSlot(); float yaw = p.getYRot(), pitch = p.getXRot(), ty = toYaw, tp = toPitch; boolean was = aiming; aiming = false; String what = doing;
			try {
				if (totem) totem(); if (look) armour(); if (low) rest(); if (feed) { fedAt = age; BlockPos at = feet(); eat(); backTo(at); } releaseAll(); if (p.getInventory().getSelectedSlot() != slot) click(mc.options.keyHotbarSlots[slot]);
				if (keys.contains(mc.options.keyShift)) hold(mc.options.keyShift); if (Math.abs(Mth.wrapDegrees(p.getYRot() - yaw)) + Math.abs(p.getXRot() - pitch) > .05) turn(yaw, pitch, 40, .1);
			} finally { caring = false; done(before); }
			for (KeyMapping k : keys) if (k != mc.options.keyUse) hold(k); toYaw = ty; toPitch = tp; aiming = was; doing = what;
		}
		// The same requests the game sends for clicks in the open inventory. Places: 5-8 armour, 9-35 bag, 36-44 hotbar.
		boolean openBag(String why) {
			say("backpack", why); releaseAll(); inventory = true; click(mc.options.keyInventory); for (int i = 0; i < 20 && !(mc.gui.screen() instanceof InventoryScreen); i++) tick();
			if (mc.gui.screen() instanceof InventoryScreen) { tick(); return true; } inventory = false; return false;
		}
		void closeBag() { forGameThread.add(() -> mc.player.closeContainer()); closed(); inventory = false; }
		void bagClick(int at, int button, ContainerInput how) { input(); forGameThread.add(() -> mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, at, button, how, mc.player)); ticks(rhythm.ticks(feel().bag(), 1, age)); }
		static int place(int i) { return i < 9 ? 36 + i : i; }
		/** Slots this run filled itself, oldest first: only these may be used again. What the player had stays. */ private final LinkedHashMap<Integer, Item> taken = new LinkedHashMap<>();
		/** In Creative the player may take any block from the game's own creative inventory. This takes what is missing the same way. True when the missing thing is there now. Nothing happens in Survival. */
		boolean creative() {
			if (!mc.player.isCreative()) return false; Item i = shortOf; if (i == null) { if (count(HELPER.asItem()) < 64) stock(HELPER.asItem()); return false; }
			int need = Math.max(1, shortBy); for (int n = 0; n < 4 && count(i) < need; n++) if (!stock(i)) return false;
			if (count(i) < need) return false; shortOf = null; shortBy = 0; pr().problems.removeIf(x -> x.startsWith("stairs need")); return true;
		}
		private boolean stock(Item i) {
			if (!new ItemStack(i).isItemEnabled(level.enabledFeatures())) return false; int free = -1; List<ItemStack> l = bag();
			// the hotbar, as a player takes blocks in Creative: an empty place, else one this run filled, else the one used least, which a pick in Creative also replaces
			for (int k = 0; k < 9 && free < 0; k++) if (l.get(k).isEmpty()) free = k;
			if (free < 0) for (var e : taken.entrySet()) if (e.getKey() < 9 && e.getValue() != i && !(e.getValue() == HELPER.asItem() && i != HELPER.asItem() && count(HELPER.asItem()) < 16) && l.get(e.getKey()).is(e.getValue())) { free = e.getKey(); break; }
			if (free < 0) for (int k = 8; k >= 0 && free < 0; k--) if (!l.get(k).is(HELPER.asItem()) && l.get(k).getItem() != i && !(l.get(k).getItem() instanceof net.minecraft.world.item.BucketItem)) free = k;
			if (free < 0) { pr().problems.add("the hotbar is full: empty one slot"); return false; }
			int at = free, had = count(i); later(() -> { if (!mc.player.isCreative()) return; ItemStack s = new ItemStack(i, new ItemStack(i).getMaxStackSize()); mc.player.inventoryMenu.getSlot(place(at)).setByPlayer(s); mc.gameMode.handleCreativeModeItemAdd(s, place(at)); mc.player.inventoryMenu.broadcastChanges(); });
			countChanged(i, had, 10); taken.remove(at); taken.put(at, i); say("take", new ItemStack(i).getHoverName().getString() + " from the creative inventory"); return count(i) > 0;
		}
		/** As with the swap-hands key over the totem: what was in that hand goes where the totem came from. */
		void totem() { int i = find(Care::saves); if (i < 0 || !openBag("a totem into the other hand")) return; bagClick(place(i), 40, ContainerInput.SWAP); closeBag(); for (int n = 0; n < 10 && !Care.saves(mc.player.getOffhandItem()); n++) tick(); }
		/** The next piece to put on: where on the body, and which one from the bag. */
		record Piece(int body, int from) {}
		Piece piece() {
			var l = bag(); for (int b = 0; b < 4; b++) {
				ItemStack now = mc.player.getItemBySlot(BODY[b]); if (!now.isEmpty() && !(Care.worn(now) && Care.guard(now, BODY[b]) > 0)) continue; int best = -1; double top = 0;
				for (int i = 0; i < l.size(); i++) { double v = l.get(i).isEmpty() || Care.worn(l.get(i)) ? 0 : Care.guard(l.get(i), BODY[b]); if (v > top) { top = v; best = i; } }
				if (best >= 0) return new Piece(b, best); if (!now.isEmpty()) tell(now.getHoverName().getString() + " is about to break, and there is no other one in the bag");
			}
			return null;
		}
		void armour() {
			if (!openBag("armour")) return;
			for (int n = 0; n < 4; n++) { Piece q = piece(); if (q == null) break; boolean had = !mc.player.getItemBySlot(BODY[q.body]).isEmpty(); bagClick(place(q.from), 0, ContainerInput.PICKUP); bagClick(5 + q.body, 0, ContainerInput.PICKUP); if (had || !mc.player.inventoryMenu.getCarried().isEmpty()) bagClick(place(q.from), 0, ContainerInput.PICKUP); }
			closeBag();
		}
		/** Resting did not help, on this low health: it is not tried again before the health is back. */ private boolean unhealed, resting; /** On the way to something to eat: resting without it brings nothing back. */ boolean foodFirst; private long fedAt = -999;
		boolean unhealed() { return unhealed; }
		/** Low health: stay put, eat, wait for it to come back. Goes back towards the start when it still falls, looks for food when it does not rise, and ends the run when nothing helps. */
		void rest() {
			if (resting) return; if (!oldHands && mc.player.isInWall()) { miner.unbury(); return; } /* nothing heals in there */ resting = true; try { rest1(); } finally { resting = false; }
		}
		/** Nothing helps here. A miner does not stay down there but goes home with what is left; everybody else stops and says so. */
		private void noRest(String why) { if (!miner.on) throw new Halt(why); unhealed = true; say("rest", why + ": going home"); }
		/** Nothing in the bag brings the health back: out of a marked chest, or what lives and grows near by. Only from the ground, and back to the same place. */
		private boolean findFood() {
			if (!BlueprintMod.care.eat() || miner.on || home == null || raised > 0 || aloft || deck != null) return false; var f = mc.player.getFoodData(); BlockPos at = feet(); releaseAll();
			boolean ok = food(f.getFoodLevel(), f.getSaturationLevel()) || (gather.busy && survival.active ? survival.huntFood() : gather.food()); backTo(at); hold(mc.options.keyShift);
			return ok && Care.food(bag(), f.getFoodLevel(), f.getSaturationLevel(), this::needed) != null;
		}
		private void backTo(BlockPos at) { if (feet().equals(at)) return; release(mc.options.keyShift); Planner.Flood way = around(feet(), null, at); if (way.contains(at)) walk(at, way); }
		private void rest1() {
			Care c = BlueprintMod.care; float was = mc.player.getHealth(); int still = 0, falls = 0, looks = 0, fights = fight.times; BlueprintMod.LOG.info("care: resting at {} health, {} food", was, mc.player.getFoodData().getFoodLevel()); releaseAll(); hold(mc.options.keyShift);
			while (mc.player.getHealth() < Math.min(c.goOnAt(), mc.player.getMaxHealth())) {
				if (!oldHands && mc.player.isInWall()) { release(mc.options.keyShift); miner.unbury(); return; }
				say("rest", "health " + (int) Math.ceil(mc.player.getHealth()) + " of " + (int) mc.player.getMaxHealth()); var f = mc.player.getFoodData();
				if (c.totem() && !Care.saves(mc.player.getOffhandItem()) && find(Care::saves) >= 0) { totem(); hold(mc.options.keyShift); }
				if (c.eat() && f.getFoodLevel() < 20) { ItemStack s = Care.food(bag(), f.getFoodLevel(), f.getSaturationLevel(), this::needed); if (s != null && (f.getFoodLevel() < 18 || f.getSaturationLevel() < 1 && Care.worth(s, f.getFoodLevel(), f.getSaturationLevel()) > 0)) bite(s.getItem()); }
				tick(); float now = mc.player.getHealth(); if (now > was) { still = looks = 0; was = now; } else if (now < was) { was = now; still = 0; if (fights != fight.times) fights = fight.times; /* that was a mob, and Fight has answered it */ else if (!mc.player.hasEffect(net.minecraft.world.effect.MobEffects.POISON)) falls++; /* poison wears off and never kills */ } else still++;
				if (falls > 0 && now <= 4 && !Care.saves(mc.player.getOffhandItem()) || falls > 4) { noRest("health is down to " + (int) Math.ceil(now) + " and still falling"); return; }
				if (falls == 2) { falls++; say("step back", "something here hurts"); Planner.Flood way = around(feet(), null, home); if (way.contains(home)) walk(home, way); hold(mc.options.keyShift); }
				if (still > (!oldHands && f.getFoodLevel() < 18 && survival.foods().isEmpty() && !mc.player.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION) ? 5 /* that hungry it never heals by itself */ : 200)) { // whoever is not hungry heals twice in that time
					still = 0; looks++; boolean found = findFood(); if (looks > 6 || !found && looks >= (survival.active && !miner.on ? 5 : 1)) { noRest("health is " + (int) Math.ceil(now) + " and does not come back: bring food"); return; }
					say("rest", "health is " + (int) Math.ceil(now) + " and has not come back: " + (found ? "there is food now" : "still trying"));
				}
			}
			BlueprintMod.LOG.info("care: going on at {} health", mc.player.getHealth());
		}
		/** Carrots and potatoes may be there to be planted. */
		boolean needed(ItemStack s) { return s.getItem() instanceof BlockItem b && want.values().stream().anyMatch(w -> w.getBlock() == b.getBlock()); }
		/** One of it, crouched and looking up, so that nothing around reacts. */
		boolean bite(Item it) {
			if (!select(it)) return false; var f = mc.player.getFoodData(); int had = count(it), food = f.getFoodLevel(); float sat = f.getSaturationLevel(); say("eat", new ItemStack(it).getHoverName().getString() + " at " + food + " food, " + Math.round(sat * 10) / 10.0 + " saturation"); hold(mc.options.keyShift); turn(mc.player.getYRot(), -25, 30, 3);
			hold(mc.options.keyUse); for (int i = 0; i < 70 && count(it) == had; i++) tick(); release(mc.options.keyUse); tick(); until(() -> !mc.player.isUsingItem(), 1); if (count(it) == had) return false;
			eaten++; BlueprintMod.LOG.info("care: ate {} at {} food {} saturation, now {} and {}", it, food, sat, f.getFoodLevel(), f.getSaturationLevel()); return true;
		}
		/** Before a layer: what it needs goes to the hotbar in one go, half stacks are joined, marked junk goes out. Opens the bag only when there is enough to do. */
		void layOut() {
			Care c = BlueprintMod.care; if (!c.sort() || age - laidOut < 200 || mc.player.isCreative()) return; /* the bag key opens another screen there */ var l = bag();
			List<Item> coming = comingItems(250), first = new ArrayList<>(); if (count(HELPER.asItem()) > 0) first.add(HELPER.asItem());
			// while the bag is open anyway: the food for the next hunger, and the tool for the ground that is dug next
			var f = mc.player.getFoodData(); if (c.eat() && f.getFoodLevel() <= 14) { ItemStack s = Care.food(l, f.getFoodLevel(), f.getSaturationLevel(), this::needed); if (s != null) first.add(s.getItem()); }
			if (digFirst && things != null && dugOut.size() < things.order.size()) { int t = miner.pick.tool(Blocks.STONE.defaultBlockState()); if (t >= 9) first.add(l.get(t).getItem()); }
			// not before it is needed: while the quick slots serve the next 64 blocks, or half of what they could serve at best (many materials), the bag stays shut for this
			Hotbar.Plan plan = barFor(coming, first); int blocks = plan.reach() >= Math.min(first.size() + 64, plan.covered() / 2) ? 0 : plan.swaps().size(), junk = 0; for (ItemStack s : l) if (c.isJunk(s)) junk++; int halves = halves();
			if (blocks < 2 && junk == 0 && halves < 3 || !junkAway(junk) || !openBag("order for the coming layer")) return; laidOut = age;
			for (int i = 0; i < l.size(); i++) if (c.isJunk(l.get(i))) bagClick(place(i), 1, ContainerInput.THROW);
			for (int i = l.size() - 1; i > 0; i--) { for (int j = 0; j < i; j++) { ItemStack s = l.get(i), t = l.get(j); if (s.isEmpty() || s.getCount() >= s.getMaxStackSize()) break; if (t.isEmpty() || t.getCount() >= t.getMaxStackSize() || !ItemStack.isSameItemSameComponents(s, t)) continue; bagClick(place(i), 0, ContainerInput.PICKUP); bagClick(place(j), 0, ContainerInput.PICKUP); if (!mc.player.inventoryMenu.getCarried().isEmpty()) bagClick(place(i), 0, ContainerInput.PICKUP); } }
			plan = barFor(coming, first); // the stacks lie elsewhere now
			for (Hotbar.Swap s : plan.swaps()) bagClick(s.from(), s.to(), ContainerInput.SWAP);
			closeBag(); BlueprintMod.LOG.info("care: laid out {} stacks for the next {} blocks, threw out {} junk stacks, {} half stacks before, {} now", plan.swaps().size(), plan.covered(), junk, halves, halves());
		}
		/** Thrown things fly where the character looks: away from the build, so that they are not picked up again. */
		private boolean junkAway(int junk) { if (junk > 0) { releaseAll(); turn((float) Math.toDegrees(Math.atan2(-(mc.player.getX() - (x0 + x1 + 1) / 2.0), mc.player.getZ() - (z0 + z1 + 1) / 2.0)), -20, 40, 3); } return true; }
		int halves() { Map<Item, Integer> n = new HashMap<>(); int more = 0; for (ItemStack s : bag()) if (!s.isEmpty() && s.getCount() < s.getMaxStackSize() && n.merge(s.getItem(), 1, Integer::sum) > 1) more++; return more; }

		/** Between two blocks. Below seven points the game does not let the character sprint, below 18 it does not heal. */
		/** Plain food only. */
		static final Set<Item> FOOD = Collections.unmodifiableSet(new LinkedHashSet<>(List.of(Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.GOLDEN_CARROT, Items.COOKED_MUTTON, Items.COOKED_SALMON, Items.COOKED_CHICKEN, Items.COOKED_RABBIT, Items.BREAD, Items.COOKED_COD, Items.BAKED_POTATO, Items.CARROT, Items.APPLE))); // the most filling first: that is the order in which it is taken from a chest
		private final Set<Object> asked = new HashSet<>(); // fetched or looked for once already
		/** Between two blocks: what the character needs and has no more of comes from the marked chests. Each thing is looked for once; what is known to lie there is fetched again. */
		void restock() { if (mc.player.isCreative()) return;
			Care c = BlueprintMod.care; var p = mc.player; if (!supply.any()) return;
			if (c.totem() && !Care.saves(p.getOffhandItem()) && find(Care::saves) < 0 && !asked.contains("no totem") && (supply.knows(Items.TOTEM_OF_UNDYING) || asked.add("totem"))) { supply.bring(Items.TOTEM_OF_UNDYING, 2); int have = count(Items.TOTEM_OF_UNDYING) + (Care.saves(p.getOffhandItem()) ? 1 : 0); BlueprintMod.LOG.info("care: {} totems from the chests", have); if (have == 0) asked.add("no totem"); care(); }
			if (c.armour()) for (var at : BODY) {
				ItemStack now = p.getItemBySlot(at); boolean worn = !now.isEmpty() && Care.worn(now) && Care.guard(now, at) > 0; if (!now.isEmpty() && !worn || find(i -> !Care.worn(i) && Care.guard(i, at) > 0) >= 0) continue;
				if (worn && asked.add(at)) supply.look(now.getItem()); Item best = null; double top = 0;
				for (Item i : supply.known()) { double v = Care.guard(new ItemStack(i), at); if (v > top && !asked.contains(i)) { top = v; best = i; } }
				if (best != null) { asked.add(best); supply.bring(best, count(best) + 1); caredAt = -99; care(); boolean on = p.getItemBySlot(at).is(best) && !Care.worn(p.getItemBySlot(at)); BlueprintMod.LOG.info("care: {} from the chests: {}", best, on ? "put on" : "not put on"); if (on) problems.removeIf(x -> x.endsWith("no other one in the bag")); }
			}
		}
		/** Nothing to eat in the bag: the food in the chests that fills best, else a look into those not opened yet. */
		private boolean food(int level, float sat) {
			if (!supply.any() || asked.contains("no food")) return false; Item best = null; double top = 0;
			for (Item i : supply.known()) { ItemStack s = new ItemStack(i); if (!Care.plain(s) || needed(s)) continue; double v = Care.worth(s, level, sat); if (v > top) { top = v; best = i; } }
			if (best == null) return supply.food(); supply.bring(best, 16); BlueprintMod.LOG.info("care: {} {} from the chests", count(best), best); if (count(best) > 0) return true; asked.add("no food"); return false;
		}
		/** When a bite came to nothing. A fight or a slow server is no reason to starve for the rest of the run: tried again after half a minute. */ long noFood = -9999;
		void eat() {
			if (!BlueprintMod.care.eat() || age - noFood < 600) return; var f = mc.player.getFoodData();
			for (int n = 0; n < 6; n++) {
				ItemStack s = Care.food(bag(), f.getFoodLevel(), f.getSaturationLevel(), this::needed); if (s == null && (f.getFoodLevel() <= 10 || f.getFoodLevel() < 18 && mc.player.getHealth() < mc.player.getMaxHealth()) && (food(f.getFoodLevel(), f.getSaturationLevel()) || gather.food())) s = Care.food(bag(), f.getFoodLevel(), f.getSaturationLevel(), this::needed);
				if (s == null) { if (f.getFoodLevel() <= 8) tell("too hungry to sprint: carry some bread or cooked meat"); return; }
				if (!Care.hungry(s, f.getFoodLevel(), mc.player.getHealth(), mc.player.getMaxHealth())) return; if (!bite(s.getItem())) { noFood = age; return; }
			}
		}

		// ---- building ----
		/** Fell into a place without a way out: climb out on a pillar, as a player does. The pillar is removed afterwards from outside. */
		boolean escape() {
			Planner.Flood now = around(feet(), null, feet()); if (now.contains(home)) return true; BlockPos best = null; int high = 0, cost = Integer.MAX_VALUE;
			for (int up = 1; up <= 5 && best == null; up++) for (BlockPos c : now.prev.keySet()) {
				if (now.cost.get(c) >= cost || Planner.low(level, c) || !Planner.standable(level, c)) continue; boolean free = true; for (int j = 0; j <= up + 2 && free; j++) free = level.getBlockState(c.above(j)).isAir(); if (!free) continue;
				for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int y = -1; y <= 0; y++) { BlockPos n = c.above(up + y).relative(d); if (Planner.standable(level, n) && !now.contains(n) && way(n, home, null)) { best = c; high = up; cost = now.cost.get(c); } }
			}
			if (best == null || count(HELPER.asItem()) < high || !walk(best, now)) { Moves m = moves(); m.most = 1500; if (m.go(home)) { BlueprintMod.LOG.info("shut in: got out by {}", m.took); return true; } problems.add("shut in at " + feet().toShortString()); return false; }
			BlueprintMod.LOG.info("shut in: climbing out at {} by {}", best.toShortString(), high); boolean ok = raise(high); raised = 0; if (!ok) BlueprintMod.LOG.info("climbing stopped at {}", feet().toShortString()); Planner.Flood out = around(feet(), null, home);
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int y = 0; ok && y >= -1; y--) { BlockPos n = best.above(high + y).relative(d); if (out.contains(n) && way(n, home, null)) return walk(n, out); }
			return false;
		}
		String summary() {
			for (int i = 0; i < 4 && !escape(); i++) moved(5);
			releaseAll(); stairs.clear();
			boolean clean = cleanup(temporary); int left = 0; settleFlow();
			for (var e : want.entrySet()) {
				BlockState s = level.getBlockState(e.getKey());
				if (Placement.done(s, e.getValue()) || s.equals(leftOut.get(e.getKey()))) { why.remove(e.getKey()); continue; }
				left++; if (e.getValue().getBlock() instanceof LiquidBlock && !Steps.source(e.getValue())) { why.put(e.getKey(), "the flow should be " + e.getValue() + " and is " + s); continue; }
				if (Steps.same(s, e.getValue()) && !why.getOrDefault(e.getKey(), "").startsWith("cannot")) why.put(e.getKey(), "placed, but is " + s + " instead of " + e.getValue() + (s.getBlock() instanceof LeavesBlock && s.getValue(LeavesBlock.PERSISTENT) && !e.getValue().getValue(LeavesBlock.PERSISTENT) ? ". Not possible by hand: placed leaves always stay, only leaves grown on a tree can decay" : ""));
			}
			Map<String, Integer> out = new TreeMap<>(); leftOut.forEach((p, s) -> { if (!s.equals(level.getBlockState(p))) { out.merge(name(s) + ": " + Placement.leftOut(s), 1, Integer::sum); } });
			out.forEach((k, n) -> problems.add("left out on purpose, " + n + " x " + k)); skipped = out.values().stream().mapToInt(i -> i).sum();
			if (left == 0 && clean && skipped > 0) return "complete except " + skipped + " left out on purpose";
			return left == 0 ? clean ? "complete" : "built, but temporary blocks are left" : "incomplete: " + left + " of " + want.size() + " left";
		}

		/** Something was built close to p since then (or anywhere, when wide). */
		boolean changed(BlockPos p, int since, boolean wide) { if (since < 0) return true; if (wide) return since < built.size(); for (int i = since; i < built.size(); i++) if (built.get(i).distManhattan(p) <= 2) return true; return false; }

		/** Blocks that could not be placed because a mob, a villager or another player stood there, and how long it has waited for them in this run. */
		private final Set<BlockPos> crowd = new LinkedHashSet<>(); private long crowdWait;
		/** Somebody stands where this block goes: the game refuses the click until they are gone. The character itself steps aside on its own (place). */
		private boolean somebody(BlockPos p, BlockState w) {
			var shape = w.getCollisionShape(level, p); if (shape.isEmpty() || !level.getBlockState(p).canBeReplaced()) return false;
			AABB box = shape.bounds().move(p); for (var e : level.getEntities(mc.player, box)) if (e instanceof net.minecraft.world.entity.LivingEntity && e.isAlive() && !e.isSpectator()) return true;
			return false;
		}
		/** Nothing else is left to do: waits for them, half a minute in a run and no longer. True: one of the places is free again and counts as never tried. */
		private boolean waitForThem() {
			crowd.removeIf(p -> Placement.done(level.getBlockState(p), want.get(p))); if (crowd.isEmpty() || crowdWait >= 600) return false;
			say("wait", "somebody stands where " + name(want.get(crowd.iterator().next())) + " goes"); long from = age; boolean free = until(() -> crowd.stream().anyMatch(p -> !somebody(p, want.get(p))), (int) (600 - crowdWait)); crowdWait += Math.max(1, age - from); if (!free) return false;
			for (BlockPos p : List.copyOf(crowd)) if (!somebody(p, want.get(p))) { crowd.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); }
			return true;
		}

		boolean attempt(BlockPos t, boolean helped) {
			climb = helped;
			BlockState w = want.get(t), s = level.getBlockState(t);
			if (Steps.till(s, w)) return till(t, w); if (Steps.same(s, w)) return tune(t, w);
			BlockState step = Steps.next(level, t, s, w);
			if (place(t, step, true)) return true;
			if (helped && !last.equals("item") && viaHelper(t, step)) return true;
			if (!helped || count(HELPER.asItem()) >= 8 || deck != null || temporary.isEmpty() || !freed.add(t)) return false;
			say("dig", "temporary blocks are needed elsewhere"); stairs.clear(); cleanup(List.copyOf(temporary)); gather(); bad.remove(t); badHelp.remove(t); return attempt(t, true); // its own stairs hold the dirt
		}
		boolean fail(BlockPos t, String kind, String msg) { last = kind; if (want.containsKey(t)) why.put(t, msg); else note("not placed", t, msg); return false; }

		Planner.Flood around(BlockPos from, BlockPos blocked, BlockPos t) {
			// the build, the way out and a margin: the open country around it only costs time
			int[] x = {x0, x1, from.getX(), t.getX(), home.getX()}, z = {z0, z1, from.getZ(), t.getZ(), home.getZ()}; Arrays.sort(x); Arrays.sort(z);
			return Planner.flood(level, from, x[0] - 5, x[4] + 5, z[0] - 5, z[4] + 5, blocked, blocked == null && !aloft ? 2 : 1, this::breathe);
		}

		/** While a place to stand is worked out, or the body gets into position: the head turns to a near block that is out of view already. */
		private void facing(BlockPos t) {
			Vec3 e = Vec3.atCenterOf(t).subtract(mc.player.getEyePosition());
			double a = yaw(e.x, e.z), b = pitch(e);
			if (e.length() < 7 && Math.hypot(Mth.wrapDegrees(a - mc.player.getYRot()), b - mc.player.getXRot()) > 25) look(a, b);
		}
		boolean place(BlockPos t, BlockState w, boolean counts) {
			last = ""; long began = System.nanoTime(); say("plan", "where to stand for " + name(w) + " at " + t.toShortString());
			Item item = Steps.item(w); int slot = hotbar(item);
			if (slot < 0) return fail(t, "item", "no " + new ItemStack(item).getHoverName().getString() + " in your inventory");
			if (aimBad.containsKey(t) && changed(t, aimBadAt.getOrDefault(t, -1), false)) aimBad.remove(t); // something new to click on: those spots are asked again
			if (counts) facing(t); ItemStack stack = mc.player.getInventory().getItem(slot).copy(); Set<BlockPos> tried = bad.getOrDefault(t, Set.of());
			Planner.Flood now = around(feet(), null, t), safe = around(home, t, t);
			if (!w.getCollisionShape(level, t).isEmpty() && mc.player.getBoundingBox().intersects(new AABB(t))) { // standing in the way: nothing can be planned for this spot from inside it
				BlockPos off = null; for (BlockPos c : now.prev.keySet()) if (now.cost.get(c) > 1 && safe.contains(c) && !c.equals(t) && Planner.standable(level, c) && (off == null || now.cost.get(c) < now.cost.get(off))) off = c;
				if (off != null && walk(off, now)) now = around(feet(), null, t);
			}
			Planner.Flood now2 = now; Planner.Click plan = counts ? busiest(stack, t, w, now, safe, tried) : null; int up = 0; if (plan != null) note("looked ahead", t, inReach);
			if (plan == null) plan = Planner.plan(level, mc.player, stack, t, w, now, safe, want.keySet(), tried, this::breathe, feel().vary(), l -> spot(l, c -> now2.cost.get(c)));
			if (plan == null && Planner.scaffold(stack)) { Planner.crouching = false; try { plan = Planner.plan(level, mc.player, stack, t, w, now, safe, want.keySet(), tried, this::breathe); } finally { Planner.crouching = true; } } // standing, a click anywhere on the side of a column goes on top of it
			if (plan == null && counts && bridges && bridge(t, w, stack, now, safe)) return true;
			if (plan == null && counts && !freed.contains(t) && t.getY() - home.getY() > 2 && (helpedAt.containsKey(t) || climbs.getOrDefault(things == null ? null : things.of.get(t), 0) > 3) && steps(t.getY(), t.getY() - 2, safe)) return fail(t, "aim", "stairs were needed first");
			if (plan == null && counts && climb && inside != null && t.getY() > inside.getY() && !way(home, inside, null) && steps(t.getY() + 1, t.getY(), safe, true)) return fail(t, "aim", "stairs were needed first");
			if (plan == null && climb) {
				var h = Planner.high(level, t, now, safe, tried, Math.min(8, count(HELPER.asItem()) - (w.is(HELPER) ? 1 : 0)), this::breathe, (c, eye) -> Planner.aimFrom(level, mc.player, stack, t, w, c, eye, Planner.PLAN_REACH, true));
				if (h == null && counts && !holding && !kept.isEmpty() && count(HELPER.asItem()) < 6) { clearKept("the dirt is needed for a pillar"); return place(t, w, true); }
				if (h != null) { plan = h.click(); up = h.up(); }
			}
			if (plan == null && climb && counts && bridges && deck == null && pillarBridge(t, w, now, safe)) return true;
			if (plan == null) { bad.remove(t); Set<BlockPos> a = aimBad.get(t); if (a != null) bad.put(t, new HashSet<>(a)); } else bad.computeIfAbsent(t, k -> new HashSet<>()).add(plan.stance()); // a spot where the real crosshair missed stays out, so a pillar or another side gets its turn
			if (plan == null) return fail(t, "reach", "no place to stand where a click gives this result");
			if (counts) lookAhead(); inPlan += System.nanoTime() - began; began = System.nanoTime(); Work work = counts && up == 0 && !(w.getBlock() instanceof SignBlock || w.getBlock() instanceof TntBlock) ? new Work(t, w, false, plan.stance(), plan.hit().getLocation()) : null; if (work == null && up == 0) { nextAt = plan.hit() == null ? Vec3.atCenterOf(t) : plan.hit().getLocation(); if (slot != mc.player.getInventory().getSelectedSlot()) tap(mc.options.keyHotbarSlots[slot]); /* into the hand with the first step */ } boolean there = walk(plan.stance(), now, work); nextAt = null; inWalk += System.nanoTime() - began;
			if (there) routes.stood(plan.stance()); if (!there) { record(t, w, plan, null, 0, 0, "could not reach the spot"); return fail(t, "walk", "could not walk to the spot"); }
			if (up > 0 && !raise(up, " for " + name(w) + " at " + t.toShortString())) { lower(); return fail(t, "walk", "could not climb"); }
			if (work != null) { // the first block of a group is checked together with the rest
				long b = System.nanoTime(); stand(work); inSweep += System.nanoTime() - b;
				if (sent.containsKey(t) || Steps.same(level.getBlockState(t), w)) return true;
			}
			boolean ok = use(t, w, plan.stance().above(up), counts); if (up > 0) climbs.merge(things == null ? null : things.of.get(t), 1, Integer::sum);
			for (int more = 0; more < 2 && up > 0 && up < 8 && !ok && (last.equals("aim") || last.equals("reach")) && level.getBlockState(t).canBeReplaced() && feet().getY() - t.getY() < 3 && count(HELPER.asItem()) > 0 && level.getBlockState(feet().above(2)).isAir() && !t.equals(feet()); more++) { // not enough: one higher, instead of starting over
				note("scaffold grows", t, "one block higher, because: " + why.get(t)); if (!raise(1)) break; up++; ok = use(t, w, plan.stance().above(up), counts);
			}
			if (up > 0 && ok && counts && deck == null && feet().getY() - (aloft ? ground : home).getY() >= 2 && (!aloft || feet().getX() == home.getX() && feet().getZ() == home.getZ())) { stayUp(t); return true; }
			if (up > 0) { if (ok && counts && deck != null) alsoFromHere(t, plan.stance()); String l = last; lower(); last = l; }
			return ok;
		}
		final Map<Things.Thing, Integer> climbs = new HashMap<>(); // pillars so far for this thing: after a few, stairs are worth it
		/** While up here: the other blocks of the same layer that can be reached, as long as they leave a way home. */
		void alsoFromHere(BlockPos t, BlockPos base) {
			BlockPos here = feet(); List<BlockPos> more = new ArrayList<>();
			for (BlockPos p : want.keySet()) if (p.getY() == t.getY() && p.distSqr(here) < 20 && !p.equals(t)) more.add(p);
			float face = mc.player.getYRot(); java.util.function.ToDoubleFunction<BlockPos> side = p -> Mth.wrapDegrees(yaw(p.getX() - here.getX(), p.getZ() - here.getZ()) - face); double left = more.stream().mapToDouble(side).min().orElse(0), right = more.stream().mapToDouble(side).max().orElse(0); int dir = -left < right ? 1 : -1;
			more.sort(Comparator.<BlockPos>comparingDouble(p -> dir * Math.rint(side.applyAsDouble(p) / 20)).thenComparingDouble(p -> -p.distSqr(here))); // once round from the nearer end; in each direction the far ones first, so near ones do not hide them
			for (int pass = 0, n = -1; pass < 4 && n != built.size(); pass++) { n = built.size(); for (BlockPos p : more) {
				BlockState w = want.get(p), s = level.getBlockState(p); if (!s.isAir() || Placement.secondHalf(w) || Steps.unsupported(w) || w.getBlock() instanceof DoorBlock || covers(p) || p.getX() == base.getX() && p.getZ() == base.getZ()) continue;
				breathe(); Item item = Steps.item(w); if (count(item) == 0) continue;
				BlockState step = Steps.next(level, p, s, w); if (Planner.aimFrom(level, mc.player, new ItemStack(item), p, step, here, mc.player.getEyePosition(), Planner.PLAN_REACH, true) == null) continue;
				Planner.Flood out = around(home, p, p); boolean way = false; // the pillar stands on its own base, so ask for the cells beside it
				for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int y = -1; y <= 1; y++) way |= out.contains(base.relative(d).above(y));
				if (!way) continue;
				if (use(p, step, here, true)) { why.remove(p); tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); }
			} }
		}
		int count(Item it) { int n = 0; for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (s.is(it)) n += s.getCount(); return n; }
		boolean select(Item it) { int slot = hotbar(it); if (slot < 0) return false; if (mc.player.getInventory().getSelectedSlot() != slot) click(mc.options.keyHotbarSlots[slot]); return true; }

		/** Out over nothing: crouched at the very edge, leaning out, the side of the block underfoot comes into view. Clicks it, walks on over the new block, and so on. */
		boolean bridge(BlockPos t, BlockState w, ItemStack stack, Planner.Flood now, Planner.Flood safe) {
			BlockPos from = null; net.minecraft.core.Direction out = null;
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
				BlockPos c = t.relative(d.getOpposite()).above(); if (!now.contains(c) || !safe.contains(c) || !Planner.standable(level, c) || !level.getBlockState(t.above()).isAir() || !level.getBlockState(t.above(2)).isAir()) continue;
				Vec3 eye = new Vec3(c.getX() + .5 + d.getStepX() * LEAN, Planner.floorY(level, c) + Planner.CROUCH_EYE, c.getZ() + .5 + d.getStepZ() * LEAN);
				if ((from == null || now.cost.get(c) < now.cost.get(from)) && Planner.aimFrom(level, mc.player, stack, t, w, c, eye, Planner.PLAN_REACH, false) != null) { from = c; out = d; }
			}
			if (from == null || !walk(from, now) || !select(w.getBlock().asItem())) return false;
			say("bridge", "crouched, leaning out over the edge at " + from.toShortString()); Work job = new Work(t, w, false, from, Vec3.atCenterOf(t)); BlockPos p = t, last = null; BlockState step = w; long since = age; boolean any = false;
			while (age - since < 60) {
				atStart(); hold(mc.options.keyShift); double ahead = (mc.player.getX() - p.getX() - .5) * out.getStepX() + (mc.player.getZ() - p.getZ() - .5) * out.getStepZ() + .5; // 0 at the edge
				if (ahead < .27 && (last == null || !pending(last))) steer(out.getStepX(), out.getStepZ(), false); else halt(); // never out onto a block the server has not confirmed
				Planner.Click a = Planner.aimFrom(level, mc.player, new ItemStack(step.getBlock().asItem()), p, step, p.above().relative(out.getOpposite()), mc.player.getEyePosition(), Planner.REACH, false);
				if (a == null) { shot = null; look(yaw(-out.getStepX(), -out.getStepZ()), 78); } else { shot = new Shot(job, p, step, a, since, 0, false); look(a.yaw(), a.pitch()); }
				if (shot == null || !onTarget()) { half(); tick(); continue; }
				if (!fire()) break; any = true; last = p; p = p.relative(out); since = age; BlockState n = want.get(p); tick();
				if (n == null || Placement.secondHalf(n) || Steps.unsupported(n) || n.getBlock() instanceof DoorBlock || !n.isCollisionShapeFullBlock(level, p) && !(n.getBlock() instanceof SlabBlock) || !level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir() || !level.getBlockState(p.above(2)).isAir() || slotOf(n.getBlock().asItem()) < 0) break; step = n;
			}
			halt(); aiming = false; shot = null; for (int i = 0; i < 30 && !Planner.standable(level, feet()); i++) { steer(-out.getStepX(), -out.getStepZ(), false); tick(); } halt(); stopped(4); return any;
		}
		static final double LEAN = .75;
		/** Nothing to click on beside it: one pillar right next to it, up to its height, and from the top the side of the pillar's own last block is clicked, leaning out. The pillar stays for what else is near. */
		private final Set<BlockPos> pillared = new HashSet<>(); // once per block: what turns with the look cannot be clicked that way
		boolean pillarBridge(BlockPos t, BlockState w, Planner.Flood now, Planner.Flood safe) {
			if (aloft || Steps.directional(w) || pillared.contains(t) || !w.isCollisionShapeFullBlock(level, t) && !(w.getBlock() instanceof SlabBlock) || !level.getBlockState(t.above()).isAir()) return false; BlockPos best = null; int cost = Integer.MAX_VALUE, dirt = Math.min(8, count(HELPER.asItem()));
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) for (BlockPos c : now.prev.keySet()) {
				if (c.getX() != t.getX() + d.getStepX() || c.getZ() != t.getZ() + d.getStepZ() || c.getY() > t.getY() || !safe.contains(c) || !Planner.standable(level, c) || Planner.low(level, c)) continue;
				int up = t.getY() + 1 - c.getY(); if (up < 2 || up > dirt) continue; boolean free = true; for (int j = 0; j <= up + 1 && free; j++) free = level.getBlockState(c.above(j)).isAir() && !want.containsKey(c.above(j)) && !watched().contains(c.above(j));
				if (free && now.cost.get(c) + 3 * up < cost) { cost = now.cost.get(c) + 3 * up; best = c; }
			}
			if (best == null || !walk(best, now)) return false; pillared.add(t); /* used up only now: without dirt or a free spot it may be asked again */ int up = t.getY() + 1 - best.getY(); settleSent(); say("pillar", "beside " + name(w) + " at " + t.toShortString() + ": nothing there to click on, so from the top of its own pillar");
			if (!raise(up, " for " + name(w) + " at " + t.toShortString()) || !feet().equals(best.above(up))) { lower(); return false; }
			stayUp(t); ItemStack stack = new ItemStack(Steps.item(w)); return bridge(t, w, stack, around(feet(), null, t), around(home, null, t)) && (sent.containsKey(t) || Steps.same(level.getBlockState(t), w));
		}
		private Planner.Click upright(ItemStack stack, BlockPos t, BlockState w, BlockPos stance) { Planner.crouching = false; try { return Planner.aimFrom(level, mc.player, stack, t, w, stance, mc.player.getEyePosition(), Planner.REACH, false); } finally { Planner.crouching = true; } }
		boolean hits(Planner.Click aim, ItemStack stack, BlockState w, BlockPos t) { return mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(aim.hit().getBlockPos()) && h.getDirection() == aim.hit().getDirection() && Steps.gives(Planner.predict(level, mc.player, stack, h, mc.player.getYRot(), mc.player.getXRot(), t), w); }
		/** From where the character stands now: aim, check the real crosshair, click once, wait for the server. */
		/** Spots where the real crosshair could not make the click the plan promised. */
		final Map<BlockPos, Set<BlockPos>> aimBad = new HashMap<>(); private final Map<BlockPos, Integer> aimBadAt = new HashMap<>(); // and how many blocks stood then
		boolean use(BlockPos t, BlockState w, BlockPos stance, boolean counts) {
			last = ""; if (!select(Steps.item(w))) return fail(t, "item", "the item is gone");
			say("place", w.is(HELPER) ? "a temporary block" : "one careful click"); hold(mc.options.keyShift); facing(t); ticks(rhythm.ticks(2, 1, age));
			for (int i = 0; i < 12; i++) { Vec3 was = mc.player.position(); tick(); if (was.distanceTo(mc.player.position()) < .002) break; } // still sliding up a step: the click would go elsewhere
			ItemStack stack = mc.player.getMainHandItem().copy(); seeing(); Planner.Click aim;
			try { aim = Planner.aimFrom(level, mc.player, stack, t, w, stance, mc.player.getEyePosition(), Planner.REACH, false); } finally { Planner.viewYaw = Double.NaN; }
			boolean standing = aim == null && Planner.scaffold(stack);
			if (standing) { release(mc.options.keyShift); crouched(false, 4); aim = upright(stack, t, w, stance); }
			if (aim == null) { aimBad.computeIfAbsent(t, k -> new HashSet<>()).add(stance); aimBadAt.put(t, built.size()); record(t, w, new Planner.Click(t, w, stance, 0, 0, null, 0), null, 0, 0, "no clear click from the spot"); return fail(t, "aim", "no clear click from the spot"); }
			double far = aim.hit() == null ? 4 : aim.hit().getLocation().distanceTo(mc.player.getEyePosition()), err = turn(aim.yaw() + rhythm.beside(far), aim.pitch() + rhythm.beside(far), 60, .12); ticks(rhythm.ticks(1, 1, age));
			if (!rhythm.before && !hits(aim, stack, w, t)) { err = turn(aim.yaw(), aim.pitch(), 60, .12); aimed(aim.hit().getBlockPos(), 3); } // beside the middle is not good enough here
			if (!(mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK || !h.getBlockPos().equals(aim.hit().getBlockPos()) || h.getDirection() != aim.hit().getDirection()) {
				retries++; record(t, w, aim, null, err, 0, "crosshair is on something else"); return fail(t, "aim", "the crosshair was blocked");
			}
			if (standing) Planner.crouching = false; BlockState will; try { will = Planner.predict(level, mc.player, stack, h, mc.player.getYRot(), mc.player.getXRot(), t); } finally { Planner.crouching = true; }
			if (!Steps.gives(will, w)) { retries++; record(t, w, aim, h, err, 0, "would place " + will); return fail(t, "aim", "a click would place " + will); }
			Set<BlockPos> had = new HashSet<>(); if (w.is(HELPER)) for (BlockPos c : BlockPos.betweenClosed(t.offset(-2, -2, -2), t.offset(2, 2, 2))) if (!level.getBlockState(c).isAir()) had.add(c.immutable());
			while (age < nextClick) tick();
			if (Steps.directional(w)) { // for what turns with the look, the server must have heard the new direction too, and for some blocks have ticked with it. Otherwise no click
				boolean there = false; for (int i = 0; i < 200 && !(there = Steps.gives(Planner.predict(level, mc.player, stack, h, sentYaw, sentPitch, t), w) && headThere(stack, h, w)); i++) { if (i == 0) say("wait", "until the server knows where I look"); waited(t); tick(); }
				if (!there || !hits(aim, stack, w, t)) { retries++; record(t, w, aim, h, err, 0, there ? "moved while waiting for the server" : "the server does not know yet where I look"); return fail(t, "server", "the server was too slow to follow the look"); }
			}
			clicks++; clicked(); if (want.containsKey(t)) clicked.add(t); long t0 = System.nanoTime(); if (w.getBlock() instanceof SignBlock) signed = 40;
			atStart(); Heard.click(t); click(mc.options.keyUse);
			int n = settle(t); while (signed > 0) tick(); BlockState got = level.getBlockState(t);
			boolean ok = n >= 0 && Steps.same(got, w); if (n >= 0) Mind.timing.get().kept(Latency.Kind.PLACE, ok);
			if (w.is(HELPER) && !ok) { until(() -> { for (BlockPos q : BlockPos.betweenClosed(t.offset(-2, -2, -2), t.offset(2, 2, 2))) if (!had.contains(q) && level.getBlockState(q).is(HELPER)) return true; return false; }, 3); for (BlockPos c : BlockPos.betweenClosed(t.offset(-2, -2, -2), t.offset(2, 2, 2))) if (!had.contains(c) && level.getBlockState(c).is(HELPER) && temporary.add(c.immutable())) { strays.add(c.immutable()); BlueprintMod.LOG.info("temporary block landed at {} instead of {}", c.toShortString(), t.toShortString()); BlueprintMod.saveWork(); } }
			if (ok && counts) { placed++; did(t); stands(t); }
			if (!ok) retries++;
			record(t, w, aim, h, err, (System.nanoTime() - t0) / 1e6, ok ? null : n < 0 ? "the server did not confirm" : "became " + got + ", looking " + mc.player.getYRot() + " " + mc.player.getXRot() + ", sent " + sentYaw + " " + sentPitch);
			return ok || fail(t, "server", n < 0 ? "the server did not confirm the click" : "the server made it " + got);
		}

		/** Jump and put a temporary block underneath, as a player does. Written to disk before each click. */
		boolean raise(int up) { return raise(up, ""); }
		boolean raise(int up, String why) {
			if (!select(HELPER.asItem())) return false; say("pillar", "up " + up + " on temporary blocks"); if (!why.isEmpty()) BlueprintMod.LOG.info("pillar up {}{}", up, why);
			hold(mc.options.keyShift); crouched(true, 2); // crouched: otherwise a furnace or chest underfoot would open
			for (int i = 0; i < up; i++) {
				BlockPos c = feet(); turn(mc.player.getYRot(), rhythm.before ? 90 : 88.5f + rhythm.beside(2) * .6f, 30, .5); ticks(1 + rhythm.extra(1, age));
				if (!(mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK || !h.getBlockPos().equals(c.below())) return false;
				temporary.add(c); BlueprintMod.saveWork(); raised++;
				hold(mc.options.keyJump);
				for (int n = 0; n < 12 && mc.player.getY() < c.getY() + 1.0; n++) tick();
				release(mc.options.keyJump);
				if (mc.player.getY() >= c.getY() + 1.0) { clicks++; click(mc.options.keyUse); settle(c); }
				for (int n = 0; n < 20 && !mc.player.onGround(); n++) tick();
				if (!level.getBlockState(c).is(HELPER)) { if (level.getBlockState(c).isAir()) { temporary.remove(c); BlueprintMod.saveWork(); } return false; }
				helpers++;
			}
			hold(mc.options.keyShift); crouched(true, 4); return true;
		}
		Things.Thing deck; BlockPos ground; final Set<Things.Thing> decked = new HashSet<>();
		/** Up on a pillar that stays: everything that can be clicked from up here, or from one or two blocks higher on it, goes in before it comes down once. */
		boolean aloft; private final Set<BlockPos> triedUp = new HashSet<>(), failedUp = new HashSet<>(); String upWhy = ""; // up here is another situation than below: what failed below gets a chance
		void stayUp(BlockPos t) {
			if (!aloft) { ground = home; aloft = true; note("stays up", feet(), "after " + name(want.get(t)) + " at " + t.toShortString() + ": the pillar stays while blocks near can be clicked from it"); }
			home = perch = feet(); raised = 0;
		}
		/** What up here may be placed now: the same rules as next(), for any thing, the lowest layers first. */
		boolean open(BlockPos p) {
			BlockState w = want.get(p), s = level.getBlockState(p);
			if (!s.canBeReplaced() || Placement.done(s, w) || sent.containsKey(p) || Placement.secondHalf(w) || Steps.unsupported(w) || w.getBlock() instanceof DoorBlock || w.getBlock() instanceof LiquidBlock || Steps.wet(w) || w.getBlock() instanceof TntBlock || plant(w) || Steps.same(s, w) || Steps.till(s, w)) return false;
			if (count(w) == 0 || tries.getOrDefault(p, 0) >= 12 || failedUp.contains(p) || covers(p) || !ready(p) || Steps.falls(level, p, w) || !w.canSurvive(level, p) || !Steps.railSafe(level, p, w, want)) return false;
			return !shutsRoom(p, w) && !lastWayIn(p, w) && !sealsOff(p) && (w.getCollisionShape(level, p).isEmpty() || !closesIn(p));
		}
		BlockPos upHere() { return upHere(2); }
		BlockPos upHere(int climbs) {
			BlockPos me = feet(); int low = Integer.MAX_VALUE; List<BlockPos> near = new ArrayList<>(); breathe();
			for (BlockPos p : want.keySet()) if (Math.abs(p.getX() - me.getX()) <= (climbs == 0 ? 24 : 5) && Math.abs(p.getZ() - me.getZ()) <= (climbs == 0 ? 24 : 5) && p.getY() >= me.getY() - 5 && p.getY() <= me.getY() + 5 && open(p)) { near.add(p); low = Math.min(low, p.getY()); }
			upWhy = near.size() + " open blocks near, none in reach"; 
			for (BlockPos p : want.keySet()) { // set by a click: repeater delay, note, and so on
				if (Math.abs(p.getX() - me.getX()) > 5 || Math.abs(p.getZ() - me.getZ()) > 5 || Math.abs(p.getY() - me.getY()) > 5 || failedUp.contains(p) || tries.getOrDefault(p, 0) >= 12) continue; BlockState s = level.getBlockState(p), w = want.get(p);
				if (Steps.same(s, w) && !Steps.till(s, w) && Steps.tune(s, w) != null && Steps.tune(s, w) != net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED && Planner.line(level, mc.player, p, me, mc.player.getEyePosition()) != null) { byHelp = false; triedUp.add(p); return p; }
			}
			if (near.isEmpty()) { upWhy = "no open block near"; return null; } if (climbs == 0 && near.size() > 60) return null; int y0 = low; near.sort(Comparator.comparingLong(p -> ((long) (p.getY() - y0) * 8 + rank(p, want.get(p))) * 100 + p.distManhattan(me)));
			Planner.Flood now = around(me, null, me); int dirt = count(HELPER.asItem());
			for (int up = 0; up <= Math.min(climbs, dirt); up++) for (BlockPos p : near) { // first all that need no climb, then one block higher, then two
				BlockState w = want.get(p), step = Steps.next(level, p, level.getBlockState(p), w); ItemStack stack = new ItemStack(Steps.item(w)); breathe(); Planner.Click k;
				if (up == 0) { Planner.Flood safe = around(home, p, p); k = Planner.plan(level, mc.player, stack, p, step, now, safe, want.keySet(), bad.getOrDefault(p, Set.of()), this::breathe); }
				else { boolean free = true; for (int j = 1; j <= up + 1 && free; j++) free = level.getBlockState(home.above(j)).isAir() && !want.containsKey(home.above(j - 1)); if (!free || home.getX() == p.getX() && home.getZ() == p.getZ()) break; k = Planner.aimFrom(level, mc.player, stack, p, step, home, new Vec3(home.getX() + .5, home.getY() + up + Planner.CROUCH_EYE, home.getZ() + .5), Planner.PLAN_REACH, true); }
				if (k == null) continue; byHelp = up > 0; triedUp.add(p); if (up > 0) note("scaffold grows", p, "stays up: " + name(w) + " needs " + up + " more"); return p;
			}
			return null;
		}
		/** Back to the top of the pillar and down it, once. What was tried up here gets its chance again from below. */
		void downFromHere(String why) {
			settleSent(); note("comes down", feet(), why);
			List<BlockPos> high = new ArrayList<>(); Planner.Flood up = around(feet(), null, feet()); for (BlockPos b : kept) if (b.getY() - ground.getY() >= 2 && temporary.contains(b) && Planner.reach(level, mc.player, b, up, Set.of()) != null) high.add(b);
			if (!high.isEmpty()) { note("scaffold goes", high.getFirst(), high.size() + " blocks out of reach from below, while still up here"); high.sort(Comparator.comparingInt(b -> -b.getY())); kept.removeAll(high); String l = last; cleanup(high); last = l; }
			Planner.Flood now = around(feet(), null, home); boolean there = feet().equals(home) || walk(home, now) || walk(home, around(feet(), null, home));
			BlockPos top = home; home = ground; aloft = false; if (there) { raised = 99; lower(); } else { List<BlockPos> col = new ArrayList<>(); for (BlockPos b = top.below(); temporary.contains(b) && ours(level.getBlockState(b)); b = b.below()) col.add(b); note("scaffold goes", top, "the way back up is gone, the pillar is taken down from beside: " + col.size() + " blocks"); raised = 0; String l = last; if (!col.isEmpty()) cleanup(col); last = l; if (col.stream().anyMatch(b -> temporary.contains(b) && ours(level.getBlockState(b)))) problems.add("could not take down the pillar at " + top.toShortString()); } perch = null;
			for (BlockPos p : triedUp) { triedAt.remove(p); helpedAt.remove(p); bad.remove(p); } triedUp.clear(); failedUp.clear();
		}
		/** A block that needs a pillar, and a roof that will be stood on anyway comes close above it: up there first, it is done from there on the way. */
		private boolean roofFirst(BlockPos t) {
			if (oldHands || things == null || deck != null || aloft) return false; Things.Thing own = things.of.get(t);
			for (Things.Thing g : things.order) { if (g == own || g.kind != Things.Kind.PLATFORM || decked.contains(g)) continue; BlockPos at = null; for (BlockPos p : g.cells) if (p.getY() >= t.getY() && p.getY() <= t.getY() + 3 && level.getBlockState(p).canBeReplaced() && p.distSqr(t) < 60 && (at == null || p.distSqr(t) < at.distSqr(t))) at = p; if (at != null && climbOn(at)) return true; }
			return false;
		}
		/** For a platform above reach: one pillar beside it, up to its top side. From then on the top of the pillar counts as the way home, so every rule about getting away again holds up there too. */
		boolean climbOn(BlockPos t) {
			if (!decks || things == null || deck != null || aloft) return false; Things.Thing g = things.of.get(t); int y = t.getY(); if (g.kind != Things.Kind.PLATFORM || decked.contains(g)) return false;
			int left = 0; for (BlockPos p : g.cells) if (level.getBlockState(p).canBeReplaced()) left++; if (left < 6) return false;
			Planner.Flood now = around(feet(), null, t), safe = around(home, null, t); BlockPos best = null; boolean step = false; int cost = Integer.MAX_VALUE, dirt = Math.min(8, count(HELPER.asItem())); Set<BlockPos> in = new HashSet<>(g.cells);
			for (BlockPos p : g.cells) if (safe.contains(p.above())) return false; // it can be walked onto
			for (BlockPos c : now.prev.keySet()) {
				int up = y + 1 - c.getY(); if (up < 4 || up > dirt || !safe.contains(c) || !Planner.standable(level, c) || Planner.low(level, c)) continue; boolean free = true, beside = false, held = false; for (int i = 0; i < up + 2 && free; i++) free = level.getBlockState(c.above(i)).isAir() && !want.containsKey(c.above(i)); if (!free) continue; boolean wall = false;
				for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) { BlockPos p = c.atY(y).relative(d); if (!in.contains(p) || !want.get(p).isCollisionShapeFullBlock(level, p) && !(want.get(p).getBlock() instanceof SlabBlock) || !level.getBlockState(p.above()).isAir() || !level.getBlockState(p.above(2)).isAir()) continue; beside = true; held |= !level.getBlockState(p).canBeReplaced() || !level.getBlockState(p.below()).canBeReplaced(); wall |= !oldHands && level.getBlockState(p).isAir() && level.getBlockState(p.below()).isCollisionShapeFullBlock(level, p.below()); }
				int v = now.cost.get(c) + (held ? 0 : 12); if (beside && v < cost) { best = c; cost = v; step = wall; }
			}
			if (best == null) return false; decked.add(g); int up = y + (step ? 0 : 1) - best.getY(); /* onto the wall it goes straight across, and one block less is put up and taken down */ settleSent(); note("way up", best, "one pillar, " + up + " high, for " + left + " blocks of " + g);
			if (!walk(best, now)) return false; boolean ok = raise(up); if (!ok || !feet().equals(best.above(up))) { raised = 99; lower(); return false; }
			raised = 0; ground = home; home = perch = feet(); deck = g; return true;
		}
		/** Back to the pillar and down. */
		void comeDown() {
			settleSent(); Planner.Flood now = around(feet(), null, home); boolean there = feet().equals(home) || walk(home, now) || walk(home, around(feet(), null, home)); for (BlockPos p : deck.cells) { triedAt.remove(p); helpedAt.remove(p); bad.remove(p); }
			home = ground; deck = null; if (there) { raised = 99; lower(); perch = null; } else problems.add("could not get back to the pillar at " + perch.toShortString());
		}
		/** It was stopped on top of a platform: down the same pillar before anything else. */
		private void downAgain() {
			BlockPos p = perch; perch = null; if (p == null || !temporary.contains(p.below())) return; home = feet(); Planner.Flood now = around(feet(), null, p); if (now.contains(p) && walk(p, now)) { raised = 99; lower(); }
		}
		/** Back down by mining our own pillar from the top. */
		void lower() {
			if (raised == 0) return; int most = Math.min(raised, 12); raised = 0; releaseAll();
			for (int i = 0, again = 0; i < most; i++) {
				BlockPos b = feet().below(); if (!temporary.contains(b) || stairs.contains(b) || !ours(level.getBlockState(b))) break;
				turn(mc.player.getYRot(), 90, 30, .5); aimed(b, 3); mine(b);
				for (int n = 0; n < 20 && !mc.player.onGround(); n++) tick();
				if (!until(() -> level.getBlockState(b).isAir(), 40)) { if (++again > 3) break; i--; continue; } // a slow server: once more, not left standing half way down
				again = 0; temporary.remove(b); BlueprintMod.saveWork(); until(() -> feet().getY() <= b.getY() && mc.player.onGround(), 20);
			}
			tick(); until(() -> mc.player.onGround(), 5);
		}
		void mine(BlockPos b) {
			say("dig", "our own temporary block");
			if (!mc.player.isCreative()) { BlockState own = level.getBlockState(b); int t = miner.pick.tool(own), now = mc.player.getInventory().getSelectedSlot(); if (t >= 0 && t < 9 && t != now && Game.ticks(mc.player, mc.player.getInventory().getItem(t), own, level) + 4 < Game.ticks(mc.player, mc.player.getMainHandItem(), own, level)) { click(mc.options.keyHotbarSlots[t]); aimed(b, 2); } } // a shovel in the bar takes the dirt in a third of the time
			hold(mc.options.keyAttack);
			for (int n = 0; n < 120 && ours(level.getBlockState(b)) && mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(b); n++) tick();
			release(mc.options.keyAttack); settle(b);
		}

		private int inTheWay; final Set<BlockPos> clicked = new HashSet<>(); final Map<BlockPos, Integer> mended = new HashMap<>();
		/** One of our own blocks stands there the wrong way round and no click can set it right: take it out, so that it is placed again. Blocks that were there before, or of another kind, are left alone. */
		boolean mend() {
			for (BlockPos p : List.copyOf(clicked)) {
				BlockState w = want.get(p), s = level.getBlockState(p); if (w == null || s.getBlock() != w.getBlock() || Steps.same(s, w) || Steps.grown(s, w) || Steps.canGrow(s, w) || Steps.tune(s, w) != null || w.getBlock() instanceof LeavesBlock || s.hasBlockEntity() || mended.getOrDefault(p, 0) > 1) continue;
				boolean back = !s.requiresCorrectToolForDrops() && (s.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE) || s.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL)); if (count(w) == 0 && !back) { why.put(p, "stands the wrong way round, and there is no spare one to put in its place"); continue; }
				mended.merge(p, 1, Integer::sum); say("repair", name(s) + " at " + p.toShortString() + " is " + s + " instead of " + w); boolean seen = false; for (int i = 0; i < 4 && !seen; i++) seen = goLook(p);
				if (seen) { hold(mc.options.keyAttack); for (int n = 0; n < 300 && level.getBlockState(p).getBlock() == s.getBlock() && mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(p); n++) tick(); release(mc.options.keyAttack); settle(p); } lower();
				if (!level.getBlockState(p).isAir()) { why.put(p, "stands the wrong way round and could not be taken out: " + lookWhy); continue; }
				if (count(w) == 0) pickUp(Steps.item(w)); tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); lookBad.remove(p); return true;
			}
			return false;
		}

		/** The repair: everything the bill says is taken out, from the top, before anything is built. What stays is named with the reason. */
		private void takeOutWrong() {
			Repair.Bill bill = Repair.bill(level, pl, extras, s -> mc.player.isCreative() || !s.requiresCorrectToolForDrops() || miner.pick.tool(s) >= 0, this::breathe);
			BlueprintMod.LOG.info("Repair: {}", bill.line()); say("repair", bill.line()); bill.left().forEach((why, n) -> pr().problems.add("left alone, " + n + " x " + why));
			List<Cell> l = new ArrayList<>(); for (Restore.Fix f : List.of(Restore.Fix.REPLACE, Restore.Fix.CLEAR)) for (BlockPos p : bill.cells().getOrDefault(f, List.of())) l.add(Plot.cell(p));
			Set<Item> drops = new LinkedHashSet<>(); Mind.Run run = Mind.begin("take out", "wrong block", age); int out = 0;
			for (Cell c : Restore.out(l, Plot.cell(feet()))) { eat(); BlockPos p = Plot.pos(c); BlockState s = level.getBlockState(p); if (s.isAir()) continue; if (takeOut(p)) { out++; Salvage.Drop d = Excavate.natural(s) ? Salvage.of(Plot.id(s)) : null; if (d == null) drops.add(Steps.item(s)); else if (d.item() != null) drops.add(BlueprintAccounting.item(d.item())); } else why.put(p, "a different block is here and could not be taken out: " + lookWhy); }
			if (out > 0) { run.end(true, out, 0, age); if (!mc.player.isCreative()) for (Item i : drops) pickUp(i); recheckAll(); }
		}
		/** One block that is in the way, with the right tool, from a safe spot or a pillar. The caller decided that it may go. */
		boolean takeOut(BlockPos p) {
			BlockState s = level.getBlockState(p); if (s.isAir()) return true; say("repair", "takes out " + name(s) + " at " + p.toShortString());
			boolean seen = false; for (int i = 0; i < 4 && !seen; i++) seen = goLook(p);
			try {
				if (!seen) return false; int tool = mc.player.isCreative() ? -1 : miner.pick.tool(s); // only now: a pillar may have changed what is in the hand
				if (tool < 0 && s.requiresCorrectToolForDrops() && !mc.player.isCreative()) { lookWhy = "no tool for it"; return false; }
				if (tool >= 0 && tool != mc.player.getInventory().getSelectedSlot() && !miner.pick.take(tool)) { lookWhy = "the tool did not come to hand"; return false; }
				if (!aimed(p, 3)) { lookWhy = "the crosshair is on something else"; return false; }
				int limit = Math.min(900, Game.ticksNow(mc.player, mc.player.getMainHandItem(), s, level) * 2 + 60); hold(mc.options.keyAttack);
				try { for (int n = 0; n < limit && level.getBlockState(p).getBlock() == s.getBlock() && mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(p); n++) tick(); } finally { if (!dead) release(mc.options.keyAttack); }
				settle(p);
			} finally { if (!dead) lower(); }
			if (level.getBlockState(p).getBlock() == s.getBlock()) { lookWhy = "it did not break"; return false; }
			why.remove(p); tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); lookBad.remove(p); return true;
		}

		/** Ticks until the server answered for this block, or -1. A prediction on screen is not an answer. */
		int settle(BlockPos t) { for (int n = 0, most = Mind.patience(Latency.Kind.PLACE, 60); n < most; n++) { if (n > 0 && !pending(t)) return n; tick(); } return -1; }
		boolean pending(BlockPos p) { return Printer.pending(level, p); }

		/** A new neighbour is a new chance for the blocks next to it. */
		void did(BlockPos p) { built.add(p); clicked.add(p); for (var d : net.minecraft.core.Direction.values()) tries.remove(p.relative(d)); }

		// ---- the order of work ----
		final TreeMap<Integer, List<BlockPos>> rows = new TreeMap<>(); Item shortOf;
		/** How far in from the way out. Straight strips when the way out is at one side. */
		long inNext, inWalk, inPlan, inSweep, inWater;
		int depth(BlockPos p) { if (home.getX() < x0 || home.getX() > x1) return Math.abs(p.getX() - home.getX()); if (home.getZ() < z0 || home.getZ() > z1) return Math.abs(p.getZ() - home.getZ()); return Math.abs(p.getX() - home.getX()) + Math.abs(p.getZ() - home.getZ()); }
		int count(BlockState s) { return count(Steps.item(s)); }

		/** Only comes out right when looking up at it, so it goes in before plants fill the view, and before any piston its first blink could move. */
		static boolean upward(BlockState w) { return w.getBlock() instanceof ObserverBlock && w.getValue(ObserverBlock.FACING) == net.minecraft.core.Direction.UP; }
		static boolean plant(BlockState w) { return w.getBlock() instanceof SugarCaneBlock || w.getBlock() instanceof VegetationBlock; }
		/** Blocks that care where the character looks from first, while there is room around them; plants last. */
		long rank(BlockPos p, BlockState w) { return upward(w) ? 0 : tall(p, w) ? 2 : plant(w) ? 4 : w.getBlock() instanceof DirectionalBlock || w.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING) || w.getBlock() instanceof FenceGateBlock ? 1 : 3; } // a gate that is the last gap could only be set from inside, and a dispenser at the end of a lane only from within the lane
		/** A plant whose foot is above the eyes: planted from a step, while the inside is still open. */
		boolean tall(BlockPos p, BlockState w) { return inside != null && plant(w) && p.getY() >= inside.getY() + 2; }
		/** Measured: a jump from rest keeps the eyes more than half a block higher for nine ticks. */
		static final double LEAP = .95;
		final Map<BlockPos, Set<BlockPos>> badLeap = new HashMap<>();
		boolean leapTo(BlockPos t, BlockState w) {
			int slot = hotbar(Steps.item(w)); if (slot < 0) return false;
			ItemStack stack = mc.player.getInventory().getItem(slot).copy(); Planner.Flood now = around(feet(), null, t), safe = around(home, null, t); Planner.Click best = null; double top = 0; Set<BlockPos> no = badLeap.computeIfAbsent(t, k -> new HashSet<>());
			List<BlockPos> todo = new ArrayList<>(); for (BlockPos p : rows.getOrDefault(t.getY(), List.of())) if (p.distSqr(t) < 60 && (plant(want.get(p)) || wall(p) && things.of.get(p) == things.of.get(t)) && level.getBlockState(p).isAir() && ready(p)) todo.add(p);
			for (BlockPos c : now.prev.keySet()) {
				if (c.getY() != t.getY() - 2 || Math.abs(c.getX() - t.getX()) > 3 || Math.abs(c.getZ() - t.getZ()) > 3 || !safe.contains(c) || no.contains(c) || !Planner.standable(level, c) || Planner.low(level, c)) continue; boolean free = true; for (int i = 0; i < 4; i++) free &= level.getBlockState(c.above(i)).isAir(); if (!free) continue;
				Vec3 eye = new Vec3(c.getX() + .5, c.getY() + 1.62 + LEAP, c.getZ() + .5); breathe(); Planner.Click k = Planner.aimFrom(level, mc.player, stack, t, w, c, eye, Planner.PLAN_REACH, true); if (k == null) continue;
				int n = 0; for (BlockPos p : todo) if (Vec3.atBottomCenterOf(p).distanceTo(eye) < 3.8) n++; double v = (n + 1) / (now.cost.get(c) * 4.0 + 30 + 5 * n); if (v > top) { top = v; best = k; }
			}
			if (best == null) { badLeap.remove(t); return false; }
			no.add(best.stance()); Work job = new Work(t, w, false, best.stance(), best.hit().getLocation()); if (!walk(best.stance(), now, job)) return false;
			boolean any = false; for (int i = 0; i < 12 && leap(job); i++) any = true; aiming = false; return any || sent.containsKey(t);
		}
		/** One jump, with as many clicks as fit while the eyes are high enough. */
		boolean leap(Work job) {
			if (mc.options.keyShift.isDown()) { release(mc.options.keyShift); crouched(false, 2); } for (int i = 0; i < 10 && mc.player.getDeltaMovement().horizontalDistance() > .01; i++) tick();
			BlockPos base = feet(); leaping = true; lift = LEAP; Shot first; try { first = choose(job, base, null, base, false); } finally { lift = 0; }
			if (first == null) { leaping = false; return false; }
			say("jump and place", name(first.w) + " above eye level"); look(first.aim.yaw(), first.aim.pitch()); for (int i = 0; i < 12 && off() > 4; i++) tick();
			while (age < nextClick) tick(); atStart(); int got = 0; shot = null; hold(mc.options.keyJump);
			for (int i = 0; i < 20; i++) {
				if (i == 2) release(mc.options.keyJump); if (i > 3 && mc.player.onGround()) break;
				if (shot != null && !track()) shot = null;
				if (shot != null && onTarget()) { if (fire()) got++; } else half();
				if (shot == null && i > 0) { shot = choose(job, base, List.of(base), base, false); if (shot != null && !track()) shot = null; }
				tick();
			}
			release(mc.options.keyJump); shot = null; leaping = false; return got > 0;
		}
		/** One temporary block in the aisle to stand on, where most of the missing tall plants are in reach. */
		boolean stool(BlockPos t, BlockState w) {
			int slot = hotbar(Steps.item(w)); if (slot < 0 || count(HELPER.asItem()) == 0) return false;
			ItemStack stack = mc.player.getInventory().getItem(slot).copy(); Planner.Flood now = around(feet(), null, t), safe = around(home, null, t); BlockPos best = null; double top = 0;
			List<BlockPos> todo = new ArrayList<>(); for (BlockPos p : rows.get(t.getY())) if (p.distSqr(t) < 60 && plant(want.get(p)) && level.getBlockState(p).isAir() && ready(p)) todo.add(p);
			for (BlockPos c : now.prev.keySet()) {
				if (c.getY() != t.getY() - 2 || Math.abs(c.getX() - t.getX()) > 3 || Math.abs(c.getZ() - t.getZ()) > 3 || want.containsKey(c) || !safe.contains(c) || badHelp.getOrDefault(t, Set.of()).contains(c)) continue;
				if (!level.getBlockState(c).isAir() || !level.getBlockState(c.above()).isAir() || !level.getBlockState(c.above(2)).isAir()) continue;
				boolean up = false; for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) up |= now.contains(c.relative(d)) && Planner.standable(level, c.relative(d)) && !Planner.low(level, c.relative(d)); if (!up) continue;
				BlockPos s = c.above(); Vec3 eye = new Vec3(s.getX() + .5, s.getY() + Planner.CROUCH_EYE, s.getZ() + .5); breathe(); if (Planner.aimFrom(level, mc.player, stack, t, w, s, eye, Planner.PLAN_REACH, true) == null) continue;
				int n = 0; for (BlockPos p : todo) if (Vec3.atBottomCenterOf(p).distanceTo(eye) < 3.9) n++;
				double v = (n + 1) / (now.cost.get(c) * 4.0 + 120 + 2.5 * n); if (v > top) { top = v; best = c; }
			}
			if (best == null) { badHelp.remove(t); return false; }
			badHelp.computeIfAbsent(t, k -> new HashSet<>()).add(best); temporary.add(best); BlueprintMod.saveWork();
			if (!place(best, HELPER.defaultBlockState(), false)) { if (level.getBlockState(best).isAir()) { temporary.remove(best); BlueprintMod.saveWork(); } return false; }
			helpers++; boolean ok = place(t, w, true); cleanup(List.of(best)); return ok;
		}

		/** On top of a block of the build that stands: next to the work as well. */
		private boolean stacks(BlockPos p) { BlockPos b = p.below(); BlockState w = want.get(b); return !oldHands && !plant(want.get(p)) && w != null && Steps.same(level.getBlockState(b), w); }
		/** Never scattered: a block goes next to one already placed in its layer. Plants stand in rows with a gap, so they may skip one. */
		boolean touches(BlockPos p) {
			int far = plant(want.get(p)) ? 2 : 1;
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int i = 1; i <= far; i++) { BlockPos q = p.relative(d, i); BlockState w = want.get(q); if (w != null && (far == 1 || plant(w)) && Steps.same(level.getBlockState(q), w)) return true; }
			BlockPos b = p.below(); return far == 1 && wall(p) && things.of.get(b) == things.of.get(p) && Steps.same(level.getBlockState(b), want.get(b)); // up the same wall is next to it as well
		}

		private void layers() { if (rows.isEmpty()) for (BlockPos p : want.keySet()) rows.computeIfAbsent(p.getY() - (upward(want.get(p)) ? 1 : 0), k -> new ArrayList<>()).add(p); }
		/** For an errand with a placement: this one block of the blueprint, now, from a pillar or beside temporary blocks when it cannot be reached otherwise; those are taken away again. What it stands on must be there, and nothing of another kind in its place. True: it stands. Otherwise why.get(p) says what is wrong. */
		boolean put(BlockPos p) {
			BlockState w = want.get(p); if (w == null) return false; if (home == null) home = feet(); if (things == null && byThing) sortOut(); layers(); BlockState s = level.getBlockState(p); if (Placement.done(s, w)) return true;
			if (!Steps.source(w) && Steps.unsupported(w) || Placement.secondHalf(w)) { why.put(p, "not placed by hand"); return false; }
			boolean there = Steps.same(s, w) || Steps.till(s, w); if (!there && !s.canBeReplaced() && !Steps.canGrow(s, w)) { why.put(p, "a different block is here: " + s + ". Left alone"); return false; }
			if (!there && !Steps.source(w) && (!ready(p) || Steps.falls(level, p, w) || !w.canSurvive(level, p))) { why.put(p, "would not hold here yet"); return false; }
			boolean ok = Steps.source(w) ? pourable(p, true) && pour(p) : attempt(p, false) || attempt(p, true); String l = last;
			settleSent(); clearKept("done with it"); if (aloft) downFromHere("done with it"); lower(); last = l; BlockState now = level.getBlockState(p); return ok && (Placement.done(now, w) || Steps.same(now, w));
		}

		/** Layer by layer, farthest from the way out first. Stops and says so as soon as something runs out. */
		String build() {
			want.forEach((p, w) -> { if (Steps.unsupported(w) && !(w.getBlock() instanceof LiquidBlock) && !w.equals(level.getBlockState(p))) why.put(p, "Printer cannot place this (no item, or water in a block that cannot take a bucket)"); });
			layers(); int floor = Integer.MIN_VALUE; Things.Thing laidFor = null; planWays(); if (repair) takeOutWrong(); clockAt = age;
			creative(); while (supplied()) {
				confirm(); if (!meal.soon()) eat(); restock(); supply.topUp(); long dug = age; boolean more = clearAhead(false); clockAt += age - dug; if (more) continue; say("choose", "the next block"); BlockPos t = aloft && deck == null ? upHere() : null; if (aloft && deck == null && t == null) { downFromHere("nothing near is cheaper from up here: " + upWhy); continue; } if (t == null) t = early(); if (t == null) t = leftOver(); if (t == null) t = finish(() -> next(false, false, false), () -> next(true, false, false)); else byHelp = false; boolean helped = t != null && byHelp;
				if (t == null && !kept.isEmpty()) { // perhaps they are in the way now: without them everything near gets one more chance, but only when something was built since the last time
					List<BlockPos> was = List.copyOf(kept); settleSent(); clearKept("nothing more can be done with them"); if (clearedAt != built.size()) { clearedAt = built.size(); for (BlockPos p : want.keySet()) for (BlockPos b : was) if (b.distManhattan(p) <= 5) { triedAt.remove(p); helpedAt.remove(p); bad.remove(p); break; } } continue;
				}
				for (int round = 0; round < 8 && t == null; round++) { helped = round % 2 == 1; long b = System.nanoTime(); if (round == 4) { t = nextPour(false); if (t == null) t = nextPour(true); if (t != null) { helped = false; break; } } t = next(helped, round % 4 > 1, round > 3); inNext += System.nanoTime() - b; }
				if (!sent.isEmpty() && (t == null || (oldHands || WAITS) && t.getY() != floor || helped)) { settleSent(); continue; }
				if (!oldHands && deck != null && (t == null || things.of.get(t) != deck)) { BlockPos u = upHere(0); if (u != null) { t = u; helped = false; } } // whatever else can be had from up here, before it comes down
				if (deck != null && (t == null || things.of.get(t) != deck && (oldHands || !triedUp.contains(t)))) { clearKept("before coming down"); comeDown(); continue; }
				if (t != null && things != null && laidFor != null && things.of.get(t) != laidFor && between()) continue; // it was away: what comes next is chosen from where it stands now
				if (t != null && (t.getY() != floor || things != null && things.of.get(t) != laidFor)) layOut(); if (t != null) { floor = t.getY(); if (things != null) laidFor = things.of.get(t); }
				if (t == null && outs < 5 && !around(feet(), null, feet()).contains(home)) { outs++; boolean out = false; for (int i = 0; i < 4 && !out; i++) { out = escape(); if (!out) moved(5); } if (out) { triedAt.clear(); helpedAt.clear(); bad.clear(); continue; } }
				if (t == null && !lastly && mend()) continue; // nothing is taken out any more once the TNT stands
				if (t == null && inTheWay++ < 3) { // our own dirt stands where something belongs
					List<BlockPos> own = temporary.stream().filter(p -> want.containsKey(p) && ours(level.getBlockState(p)) && !want.get(p).is(HELPER)).toList(); if (!own.isEmpty()) { cleanup(own); for (BlockPos p : own) { tries.remove(p); triedAt.remove(p); helpedAt.remove(p); bad.remove(p); } continue; }
				}
				if (t == null && waitForThem()) continue; // only what somebody stands in is left, and the TNT
				if (t == null && tntTurn()) continue;
				if (t == null && clearAhead(true)) continue; // something only ground stood in the way of
				if (t == null && recheckedAt != built.size()) { recheckedAt = built.size(); if (recheckAll()) continue; } // before giving up: is a block that was done missing again?
				if (t == null) break; if (dropKept(t)) continue; if (climbOn(t)) continue; if (helped && roofFirst(t)) continue;
				Mind.Run run = Mind.begin("place", sort(want.get(t)), age); int had = placed + filled + sent.size();
				long started = System.nanoTime(); BlockState w = want.get(t), s = level.getBlockState(t); boolean up = upward(w) && !helped; climb = helped; boolean ok;
				if (Steps.source(w)) { long b = System.nanoTime(); ok = pour(t); inWater += System.nanoTime() - b; } else
				if (Steps.same(s, w) && Steps.tune(s, w) == net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED) { long b = System.nanoTime(); ok = fill(t); inWater += System.nanoTime() - b; }
				else if (w.getBlock() instanceof TntBlock && !quiet(t)) ok = fail(t, "power", lit(t) == null ? "pulses beside this TNT do not stop" : lit(t));
				else { if (!Steps.same(s, w) && !Steps.till(s, w) && count(w) == 0) { shortOf = Steps.item(w); continue; } ok = up ? place(t, w, true) || viaHelper(t, w) : s.isAir() && tall(t, w) && (leapTo(t, w) || stool(t, w)) || attempt(t, helped) || !helped && s.isAir() && last.equals("reach") && leapTo(t, w); }
				int put = Math.max(ok ? 1 : 0, placed + filled + sent.size() - had); if (put > 0 || age > run.from()) run.end(put > 0, put, 0, age); // the whole stop: planning, the walk, every block set from there
				if (ok && aloft) { settleSent(); BlockState n = level.getBlockState(t); if (Steps.same(n, w) && Steps.tune(n, w) != null && Steps.tune(n, w) != net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED) tune(t, w); } // a delay or a note is set while it can still be seen from up here
				if (ok) { why.remove(t); tries.remove(t); triedAt.remove(t); helpedAt.remove(t); bad.remove(t); ticks(feel().pause() == 0 ? 0 : rhythm.ticks(feel().pause(), 0, age)); }
				if ((System.nanoTime() - started) / 1000000000 > 4) BlueprintMod.LOG.info("slow: {} {} {} s, {} {}", t.toShortString(), name(w), (System.nanoTime() - started) / 1000000000, helped ? "with help" : "", ok ? "ok" : last);
				if (!strays.isEmpty()) { String l = last; cleanup(List.copyOf(strays)); strays.clear(); last = l; }
				if (!ok && (last.equals("walk") || last.equals("reach") && !way(feet(), home, null))) { String l = last; if (escape() && l.equals("reach")) { bad.clear(); last = "walk"; } else last = l; }
				if (!ok) BlueprintMod.LOG.info("not yet, tick {} ({} dirt, {} out): {} {}{}, {}: {} from {}", age, count(HELPER.asItem()), temporary.size(), t.toShortString(), name(w), helped ? " with help" : "", last, why.get(t), feet().toShortString());
				if (!ok && aloft) failedUp.add(t); if (!ok) { tries.merge(t, last.equals("reach") ? 0 : 1, Integer::sum); int at = last.equals("aim") || last.equals("walk") ? -1 : built.size(); triedAt.put(t, at); if (helped) helpedAt.put(t, at); if (somebody(t, w)) crowd.add(t); }
			}
			if (deck != null) { clearKept("before coming down"); comeDown(); } if (aloft) downFromHere("all done");
			settleSent(); stopClock(); if (shortOf == null) betters.forEach((t, b) -> { int n = putIn.getOrDefault(t, 0); if (n * 2 >= t.cells.size()) b.end(false, n, spent.getOrDefault(t, 0L)); }); betters.clear(); // worked on and never whole: that way did not do it
			current = null; writeNotes(); BlueprintMod.LOG.info("Printer time: {} clicks made on the move", onTheMove); BlueprintMod.LOG.info("Printer time: the server answers within: {}", Mind.timing.get().line()); BlueprintMod.LOG.info("Printer time: {} blocks waited {} ticks for the server to follow the look", headWaits, headTicks); BlueprintMod.LOG.info("Printer time: walking {} s, planning {} s, placing {} s, water {} s, choosing {} s", inWalk / 1000000000, inPlan / 1000000000, inSweep / 1000000000, inWater / 1000000000, inNext / 1000000000);
			if (shortOf == null) return summary();
			releaseAll(); return "needs more " + new ItemStack(shortOf).getHoverName().getString() + ": restock and press Start again" + supply.note();
		}
		/** Between two objects of the build, from the ground: the furnace and the field, when they are due. True: something was done there. Not counted as work on the object. */
		private boolean between() {
			if (mc.player.isCreative() || aloft || deck != null || raised > 0 || !sent.isEmpty()) return false;
			long from = age; boolean did = survival.tendIfDue(); clockAt += age - from; return did;
		}
		/** Nothing is short, or it was got: out of the ground that is to be dug, from the chests, from the land, from the shop. */
		private boolean supplied() {
			if (shortOf == null) return true; long from = age;
			try { return creative() || fromTheGround() || supply.fetch() || !mc.player.isCreative() && gather.fetch() || shop != null && shop.fetch(this); } finally { clockAt += age - from; }
		}
		/** The next block to place. Only the blocks still on each row's to-do list are looked at (rows and things that are finished are passed by), and the costly ready() only for the block whose turn it is, in order. */
		BlockPos next(boolean helped, boolean wide, boolean doors) {
			BlockPos me = feet(), far = null; Vec3 eye = mc.player.getEyePosition(); news();
			for (var row : things == null ? rows.entrySet() : lines) {
				Todo td = todo(row.getValue()); if (td.left.isEmpty()) continue; // every block of this row is done: as if it gave nothing, which is all it did before
				if (only != null && things.of.get(row.getValue().getFirst()) != only) continue;
				if (far != null && (row.getKey() > far.getY() + 2 || things != null && things.of.get(row.getValue().getFirst()) != things.of.get(far))) break;
				List<Map.Entry<Long, BlockPos>> order = new ArrayList<>(); Set<BlockPos> unasked = new HashSet<>(), notReady = new HashSet<>(); breathe();
				for (int i = td.left.nextSetBit(0); i >= 0 && i < td.size; i = td.left.nextSetBit(i + 1)) {
					BlockPos p = td.row.get(i); BlockState w = want.get(p), s = level.getBlockState(p); if (w.getBlock() instanceof TntBlock && !lastly) continue;
					if (Placement.done(s, w)) { td.left.clear(i); continue; } // off the list until the world says otherwise
					if (sent.containsKey(p) || Placement.secondHalf(w) || Steps.unsupported(w) || !doors && w.getBlock() instanceof DoorBlock) continue;
					boolean till = Steps.till(s, w), tune = till || Steps.same(s, w); if (tune && !till && Steps.tune(s, w) == null) continue;
					if (!tune && !s.canBeReplaced() && !Steps.canGrow(s, w)) { why.put(p, "a different block is here: " + s + ". Left alone"); continue; }
					if (tries.getOrDefault(p, 0) >= 12 || !changed(p, (helped ? helpedAt : triedAt).getOrDefault(p, -1), wide)) continue;
					if (!tune && covers(p)) { why.put(p, "waits until the water or lava below it is poured"); continue; }
					if (!tune && !(doors && wide)) unasked.add(p); // ready() is asked later, only when it is this block's turn
					if (w.getBlock() instanceof TntBlock && !tune && lit(p) != null) { why.put(p, lit(p)); continue; }
					if (!tune && Steps.falls(level, p, w)) { why.put(p, "would fall: nothing under it"); continue; }
					if (!tune && s.canBeReplaced() && !w.canSurvive(level, p)) { why.put(p, "would not hold here yet" + (w.getBlock() instanceof SugarCaneBlock ? ": no water beside its soil" : "")); continue; }
					if (!tune && !Steps.railSafe(level, p, w, want)) { why.put(p, "a rail here would bend towards the line beside it"); continue; }
					if (tune && Steps.wet(w) && !Steps.wet(s) && !Steps.sealed(level, p, want)) { why.put(p, "water put here would run out"); note("rim open", p, "not poured yet: water would run out"); continue; }
					long v = (w.getBlock() instanceof DoorBlock ? 1L << 50 : 0) + (tune ? 1L << 49 : 0) + (rank(p, w) << 40) + (tune || touches(p) ? 0 : 1L << 38) + 2L * (4095 - depth(p)) + p.distManhattan(me);
					order.add(Map.entry(v, p));
				}
				if (far != null) order.removeIf(o -> Vec3.atCenterOf(o.getValue()).distanceTo(eye) > 4 || !touches(o.getValue()) && level.getBlockState(o.getValue().below()).isAir());
				order.sort(Map.Entry.comparingByKey()); if (far == null && !helped && !wide && !doors && (only == null || only == current)) batch(order, me); // leftOver() asks for one certain block
				search: for (boolean strict : new boolean[]{true, false}) for (var o : order) { // the costly questions only for the block whose turn it is
					BlockPos p = o.getValue(); breathe(); if (notReady.contains(p)) continue; if (unasked.remove(p) && !ready(p)) { why.put(p, "waits for the block below it"); notReady.add(p); continue; } // asked once, in turn: what was not ready is left out, as before
					BlockState w = want.get(p); if (Steps.same(level.getBlockState(p), w) || Steps.till(level.getBlockState(p), w)) return p;
					if (!wide && shutsRoom(p, w)) { why.put(p, "waits for a piston or observer that is placed from in there"); continue; }
					if (!doors && lastWayIn(p, w)) { why.put(p, "waits until the inside is done"); note("exit kept", p, "waits until the inside is done"); continue; }
					if (!wide && sealsOff(p)) { why.put(p, "waits for the block behind it"); continue; }
					if (somebody(p, w)) { why.put(p, "somebody stands there"); crowd.add(p); continue; }
					if (strict && !w.getCollisionShape(level, p).isEmpty() && closesIn(p)) continue;
					if (wall(p) && far == null && !helped && !wide && !doors && Vec3.atCenterOf(p).distanceTo(eye) > 4) { far = p; break search; } // something higher up in reach first
					return working(p);
				}
			}
			return working(far);
		}

		/** Of the first few in the order: the one whose material and place get the most done is asked first (Batches). Never past another kind of work, and hardly nearer to the way out. */
		private void batch(List<Map.Entry<Long, BlockPos>> order, BlockPos me) {
			if (order.size() < 2) return; Better b = better(order.getFirst().getValue()); if (b != null && b.asListed()) return; long kind = order.getFirst().getKey() >> 38; if ((kind >> 11 & 1) != 0) return; // settings by a click need no material
			Map<Item, Integer> no = new HashMap<>(); Set<Integer> none = new HashSet<>(); List<Batches.Spot> l = new ArrayList<>(); long bar = 0;
			for (var o : order) {
				if (l.size() >= 40 || o.getKey() >> 38 != kind) break; BlockPos p = o.getValue(); Item a = Steps.item(want.get(p)); Integer k = no.get(a);
				if (k == null) { no.put(a, k = no.size()); if (slotOf(a) >= 0) bar |= 1L << k; else if (count(a) == 0) none.add(k); }
				l.add(new Batches.Spot(p.getX(), p.getY(), p.getZ(), k, depth(p), none.contains(k) ? 9999 : p.distManhattan(me)));
			}
			if (none.contains(l.getFirst().item())) return; // it has to be fetched first, as before
			int i = Batches.pick(l, no.getOrDefault(mc.player.getMainHandItem().getItem(), -1), bar); if (i > 0) order.addFirst(order.remove(i));
		}
		/** Of the spots near by from which t can be clicked: the one with the most other work in reach for the time it costs to get there. */
		Planner.Click busiest(ItemStack stack, BlockPos t, BlockState w, Planner.Flood now, Planner.Flood safe, Set<BlockPos> tried) {
			List<BlockPos> cells = new ArrayList<>(), todo = new ArrayList<>(); int y = t.getY();
			for (BlockPos c : now.prev.keySet()) if (Math.abs(c.getX() - t.getX()) <= 4 && Math.abs(c.getZ() - t.getZ()) <= 4 && Math.abs(c.getY() - y) <= 5 && !c.equals(t) && !c.above().equals(t) && !tried.contains(c) && safe.contains(c) && Planner.standable(level, c)) cells.add(c);
			for (BlockPos p : rows.getOrDefault(y, List.of())) if (p.distSqr(t) < 80 && level.getBlockState(p).canBeReplaced() && ready(p)) todo.add(p);
			if (!oldHands) { Set<BlockPos> soon = new HashSet<>(todo); for (int up = 1; up <= UP; up++) for (BlockPos p : rows.getOrDefault(y + up, List.of())) if (p.distSqr(t) < 80 && level.getBlockState(p).canBeReplaced() && (soon.contains(p.below()) || stacks(p) && ready(p))) { todo.add(p); soon.add(p); } }
			Map<BlockPos, Double> value = new HashMap<>(); Map<BlockPos, Integer> seen = new HashMap<>();
			Map<Item, Integer> no = new HashMap<>(); int[] of = new int[todo.size()]; for (int i = 0; i < of.length; i++) { Item a = Steps.item(want.get(todo.get(i))); Integer k = no.get(a); if (k == null) no.put(a, k = count(a) == 0 ? -1 : Math.min(63, no.size())); of[i] = k; } // materials by number; what is not in the bag cannot be placed from anywhere
			long bar = 0; for (var e : no.entrySet()) if (e.getValue() >= 0 && slotOf(e.getKey()) >= 0) bar |= 1L << e.getValue(); int mine = no.getOrDefault(Steps.item(w), -1); long own = mine < 0 ? 0 : 1L << mine;
			for (BlockPos c : cells) { Vec3 e = Planner.eye(level, c, 0); int n = 0; long kinds = 0; for (int i = 0; i < of.length; i++) { if (of[i] < 0) continue; BlockPos p = todo.get(i); double d = Math.hypot(p.getX() + .5 - e.x, p.getZ() + .5 - e.z), h = e.y - p.getY(); if (d * d + h * h < 16 && (h > .4 && h < 1 ? d < 3 : h > 0 || d < 2)) { n++; kinds |= 1L << of[i]; } } kinds &= ~own; value.put(c, Batches.stance(n, now.cost.get(c), Long.bitCount(kinds & bar), Long.bitCount(kinds & ~bar))); seen.put(c, n); }
			cells.sort(Comparator.comparingDouble(c -> -value.get(c)));
			List<Planner.Click> good = new ArrayList<>(); double least = 0; int vary = feel().vary();
			for (int i = 0; i < cells.size() && i < 60; i++) { BlockPos c = cells.get(i); if (!good.isEmpty() && (vary == 0 || good.size() >= 4 || value.get(c) < least)) break; breathe(); Planner.Click k = Planner.aimFrom(level, mc.player, stack, t, w, c, Planner.eye(level, c, 0), Planner.PLAN_REACH, true); if (k != null) { if (good.isEmpty()) least = value.get(c) / (1 + vary / 100.0); good.add(k); } }
			if (good.isEmpty()) return null; Planner.Click k = spot(good, c -> 1 / value.get(c)); BlockPos c = k.stance(); inReach = seen.get(c) + " missing blocks of this layer near " + c.toShortString() + ", " + now.cost.get(c) + " steps away, out of " + cells.size() + " spots"; return k;
		}
		String inReach = "";
		/** With p there, nobody could get away again from the spot where a missing piston next to it is placed from. */
		boolean traps(BlockPos p) { return traps(p, 4); }
		/** The same question for a whole room. Costs more, so only asked for the block whose turn it is. */
		boolean shutsRoom(BlockPos p, BlockState w) { return !w.getCollisionShape(level, p).isEmpty() && traps(p, 48); }
		boolean traps(BlockPos p, int far) {
			if (directed == null) { directed = new ArrayList<>(); want.forEach((q, w) -> { if (w.getBlock() instanceof DirectionalBlock && w.hasProperty(DirectionalBlock.FACING) && w.getValue(DirectionalBlock.FACING).getAxis().isHorizontal()) directed.add(q); }); }
			for (BlockPos q : directed) {
				BlockState w = want.get(q); if (q.equals(p) || q.distManhattan(p) > far || Steps.same(level.getBlockState(q), w) || staysOpen(p)) continue;
				var f = w.getValue(DirectionalBlock.FACING); if (w.getBlock() instanceof ObserverBlock) f = f.getOpposite(); BlockPos c = q.relative(f); if (Math.abs(c.getY() - p.getY()) > 1) continue;
				if (!Planner.standable(level, c)) c = c.below(); if (!Planner.standable(level, c) || !way(home, c, q)) continue;
				Planner.also = p; boolean out; try { out = way(home, c, q); } finally { Planner.also = null; } if (!out) return true;
			}
			return false;
		}
		List<BlockPos> directed;
		boolean staysOpen(BlockPos c) { BlockState w = want.get(c); return w == null || w.getCollisionShape(level, c).isEmpty(); }
		/** The cell from which a missing piston, dispenser or observer next to p has to be looked at: p would take that place. */
		boolean inFront(BlockPos p) {
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
				BlockPos q = p.relative(d); BlockState w = want.get(q); if (w == null || !(w.getBlock() instanceof DirectionalBlock) || !w.hasProperty(DirectionalBlock.FACING) || Steps.same(level.getBlockState(q), w)) continue;
				var f = w.getValue(DirectionalBlock.FACING); if (w.getBlock() instanceof ObserverBlock) f = f.getOpposite(); if (f == d.getOpposite()) return true;
			}
			return false;
		}
		/** For blocks a piston would move: everything that must stand first, because placing it makes an observer blink and fires that piston. */
		private Map<BlockPos, Set<BlockPos>> calm;
		boolean waitsForCalm(BlockPos p) {
			if (calm == null) calm = movable(); Set<BlockPos> first = calm.get(p); if (first == null) return false;
			for (BlockPos q : first) if (tries.getOrDefault(q, 0) < 12 && !Steps.same(level.getBlockState(q), want.get(q))) return true; return false;
		}
		private Map<BlockPos, Set<BlockPos>> movable() {
			Map<BlockPos, Set<BlockPos>> m = new HashMap<>();
			want.forEach((o, w) -> {
				if (!(w.getBlock() instanceof ObserverBlock)) return; BlockPos back = o.relative(w.getValue(ObserverBlock.FACING).getOpposite()); Set<BlockPos> near = new LinkedHashSet<>(List.of(back, back.below())), first = null; // the block behind it, and the one above a piston counts too
				if (want.containsKey(back) && want.get(back).isRedstoneConductor(level, back)) for (var d : net.minecraft.core.Direction.values()) { near.add(back.relative(d)); near.add(back.relative(d).below()); }
				for (BlockPos q : near) {
					BlockState v = want.get(q); if (v == null || !(v.getBlock() instanceof net.minecraft.world.level.block.piston.PistonBaseBlock)) continue; var f = v.getValue(DirectionalBlock.FACING); BlockPos t = q.relative(f);
					if (v.is(Blocks.STICKY_PISTON) && staysOpen(t) && !want.containsKey(t)) t = t.relative(f); BlockState x = want.get(t); // a sticky one also pulls from two away
					if (x == null || !net.minecraft.world.level.block.piston.PistonBaseBlock.isPushable(x, level, t, f, true, f)) continue;
					if (first == null) first = blinks(o); for (BlockPos k : first) if (!k.equals(t) && !(k.getX() == t.getX() && k.getZ() == t.getZ() && k.getY() > t.getY())) m.computeIfAbsent(t, y -> new LinkedHashSet<>()).add(k);
				}
			});
			return m;
		}
		/** Every wanted block whose placing can still make this observer blink: what it looks at, what changes the shape of that, and so on along a row of observers. */
		private Set<BlockPos> blinks(BlockPos o) {
			Set<BlockPos> s = new LinkedHashSet<>();
			for (int i = 0; i < 12 && want.containsKey(o) && s.add(o); i++) {
				BlockState w = want.get(o); if (!(w.getBlock() instanceof ObserverBlock)) { boolean joins = w.getBlock() instanceof WallBlock || w.getBlock() instanceof CrossCollisionBlock || w.is(Blocks.REDSTONE_WIRE) || w.getBlock() instanceof NoteBlock; if (joins) for (var d : net.minecraft.core.Direction.values()) if (want.containsKey(o.relative(d))) s.add(o.relative(d)); break; }
				o = o.relative(w.getValue(ObserverBlock.FACING));
			}
			return s;
		}
		/** TNT goes in when nothing else is missing, and only while nothing gives it power: a wire or torch can be live until its last neighbour stands. */
		boolean lastly; private String lit(BlockPos p) { return level.hasNeighborSignal(p) ? "TNT here would go off: there is power beside it" : null; }
		/** Nothing else is left to do: true once, when only the TNT is missing. Otherwise the TNT stays out and says why. */
		boolean tntTurn() {
			if (lastly || want.entrySet().stream().noneMatch(e -> e.getValue().getBlock() instanceof TntBlock && level.getBlockState(e.getKey()).isAir())) return false;
			long open = want.entrySet().stream().filter(e -> !(e.getValue().getBlock() instanceof TntBlock) && (Steps.source(e.getValue()) || !Steps.unsupported(e.getValue())) && !Steps.same(level.getBlockState(e.getKey()), e.getValue()) && !level.getBlockState(e.getKey()).equals(leftOut.get(e.getKey()))).count();
			if (open == 0) { say("wait", "until every pulse is over, then the TNT"); cleanup(List.copyOf(temporary)); List<BlockPos> tnt = want.entrySet().stream().filter(e -> e.getValue().getBlock() instanceof TntBlock).map(e -> e.getKey()).toList(); for (int calm = 0, i = 0; i < 20 && calm < 12; i++) { calm = tnt.stream().anyMatch(q -> lit(q) != null) ? 0 : calm + 1; tick(); } return lastly = true; }
			want.forEach((p, s) -> { if (s.getBlock() instanceof TntBlock) why.put(p, "TNT waits: " + open + " other blocks are still missing"); }); return false;
		}
		/** Waits until all movement and all pulses near the TNT are over. */
		boolean quiet(BlockPos p) { for (int calmFor = 0, i = 0; i < 100; i++) { if (lit(p) != null) calmFor = 0; else if (++calmFor >= 12) return true; tick(); } return false; }
		/** A torch that is dark in the blueprint would shine, and set things off, until the block it sits on has power. */
		boolean shines(BlockPos p, BlockState w) {
			if (!(w.getBlock() instanceof RedstoneTorchBlock) || w.getValue(RedstoneTorchBlock.LIT)) return false; var on = w.getBlock() instanceof RedstoneWallTorchBlock ? w.getValue(RedstoneWallTorchBlock.FACING).getOpposite() : net.minecraft.core.Direction.DOWN;
			return !level.hasSignal(p.relative(on), on);
		}
		/** Why this block had its turn now, for the log. */
		String order(BlockPos p, BlockState w) {
			if (w.getBlock() instanceof TntBlock) return "last of all: everything else stands and nothing beside it has power";
			if (w.getBlock() instanceof DoorBlock) return "late: a door shuts the way in";
			if (w.getBlock() instanceof RedstoneTorchBlock && !w.getValue(RedstoneTorchBlock.LIT)) return "after the power that keeps it dark, so it never shines";
			Set<BlockPos> first = calm == null ? null : calm.get(p); if (first != null) return "after " + first.size() + " blocks that make an observer blink: the piston beside this would have moved it";
			if (upward(w)) return "before its layer: it must be looked at from below"; if (plant(w)) return "after its soil and water";
			if (w.getBlock() instanceof DirectionalBlock) return "early in its layer: needs room to stand on the side it is placed from";
			return "layer by layer from below, beside what is there";
		}
		/** What holds it up is there. Otherwise building over a gap would hide the gap. */
		boolean ready(BlockPos p) { if (inFront(p) || traps(p) || covers(p) || waitsForCalm(p) || shines(p, want.get(p))) return false; BlockPos b = p.below(); BlockState w = want.get(b); return w == null || w.getBlock() instanceof DoorBlock || upward(want.get(p)) || Steps.same(level.getBlockState(b), w) || Steps.unsupported(w); }
		int inner(BlockPos p) { return Math.min(Math.min(p.getX() - x0, x1 - p.getX()), Math.min(p.getZ() - z0, z1 - p.getZ())); }
		private Planner.Flood outer; private int outerAt = -1;
		/** The inside is shut already and p would cover a missing block that can only still be reached past p. */
		boolean sealsOff(BlockPos p) {
			if (inside == null || p.getY() < inside.getY() || staysOpen(p)) return false; boolean asked = false;
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
				BlockPos q = p.relative(d); if (staysOpen(q) || !level.getBlockState(q).canBeReplaced()) continue;
				if (!asked) { if (way(home, inside, null)) return false; asked = true; if (outerAt != built.size()) { outer = around(home, null, home); outerAt = built.size(); } }
				boolean seen = false;
				for (var e : net.minecraft.core.Direction.Plane.HORIZONTAL) { BlockPos n = q.relative(e); if (n.equals(p)) continue; for (int k = 0; k < 4 && !seen && level.getBlockState(n.below(k)).getCollisionShape(level, n.below(k)).isEmpty(); k++) seen = outer.contains(n.below(k)); }
				if (!seen) return true;
			}
			return false;
		}
		/** Would p shut in a neighbour that is still missing? */
		boolean closesIn(BlockPos p) {
			if (sealsOff(p)) return true;
			BlockState w = want.get(p); boolean flat = w.isCollisionShapeFullBlock(level, p) || w.getBlock() instanceof SlabBlock || w.getBlock() instanceof HopperBlock;
			for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
				BlockPos q = p.relative(d); if (!want.containsKey(q) || !level.getBlockState(q).canBeReplaced()) continue; boolean open = false;
				for (var e : net.minecraft.core.Direction.Plane.HORIZONTAL) { BlockPos n = q.relative(e); open |= !n.equals(p) && level.getBlockState(n).getCollisionShape(level, n).isEmpty(); }
				if (!open) return true;
				if (!flat && Planner.standable(level, q) && !way(home, q, p)) return true; // nobody can stand on a hopper to reach over it
			}
			return false;
		}

		/** Gaps planned ahead in the walls of rooms that would have no way in once they stand, and the work inside each one waits for; how much of that work was seen done. */
		private Map<BlockPos, List<BlockPos>> gaps = Map.of(); private final Map<List<BlockPos>, Integer> gapAt = new IdentityHashMap<>();
		/** Before the first block: which rooms of the finished building can only be got into through a wall, and where that wall stays open until the machines and loose parts inside are done (Corridor). And the ways to the marked chests. */
		private void planWays() {
			gaps = Map.of(); gapAt.clear(); planSupply(); if (things == null || trips != null) return; boolean any = false; for (Things.Thing t : things.order) any |= (t.kind == Things.Kind.MACHINE || t.kind == Things.Kind.PART) && !t.cells.isEmpty(); if (!any) return;
			Corridor.Finished f = new Corridor.Finished() {
				@Override public boolean solid(Cell c) { BlockPos p = Plot.pos(c); if (!level.hasChunkAt(p)) return true; BlockState s = then(p); return !(s.getBlock() instanceof DoorBlock) && (!s.getFluidState().isEmpty() || !s.getCollisionShape(level, p).isEmpty()); }
				@Override public boolean floor(Cell c) { BlockPos p = Plot.pos(c); if (!level.hasChunkAt(p)) return false; BlockState s = then(p); return s.isFaceSturdy(level, p, net.minecraft.core.Direction.UP) || s.isCollisionShapeFullBlock(level, p); }
				@Override public boolean closes(Cell c) { BlockPos p = Plot.pos(c); BlockState w = want.get(p); return w != null && level.getBlockState(p).canBeReplaced() && w.isCollisionShapeFullBlock(level, p) && !Steps.unsupported(w) && !Steps.wet(w) && !Steps.directional(w) && !(w.getBlock() instanceof FallingBlock) && things.of.get(p).kind != Things.Kind.MACHINE; }
			};
			BlockPos me = home; Cell low = new Cell(Math.min(x0, me.getX()) - 3, rows.firstKey() - 3, Math.min(z0, me.getZ()) - 3), high = new Cell(Math.max(x1, me.getX()) + 3, rows.lastKey() + 3, Math.max(z1, me.getZ()) + 3);
			Corridor.Plan plan = Corridor.plan(Plot.cell(me), f, c -> insideWork(Plot.pos(c)), low, high, 12000, this::breathe); if (plan.waits().isEmpty()) return;
			Map<List<Cell>, List<BlockPos>> same = new IdentityHashMap<>(); gaps = new HashMap<>();
			plan.waits().forEach((c, work) -> gaps.put(Plot.pos(c), same.computeIfAbsent(work, k -> k.stream().map(Plot::pos).toList())));
			for (Corridor.Gate g : plan.gates()) if (!g.cells().isEmpty() && gaps.containsKey(Plot.pos(g.cells().getFirst()))) note("way in", Plot.pos(g.cells().getFirst()), "stays open until " + gaps.get(Plot.pos(g.cells().getFirst())).size() + " blocks inside are done");
		}
		/** The cell as it will be when everything stands. */
		private BlockState then(BlockPos p) { BlockState w = want.get(p); return w != null ? w : digFirst && pl.air.contains(p) ? Blocks.AIR.defaultBlockState() : level.getBlockState(p); }
		private boolean insideWork(BlockPos p) {
			BlockState w = want.get(p); if (w == null || w.getBlock() instanceof TntBlock || w.getBlock() instanceof DoorBlock || Placement.secondHalf(w) || Steps.unsupported(w) && !Steps.source(w)) return false; Things.Kind k = things.of.get(p).kind;
			return (k == Things.Kind.MACHINE || k == Things.Kind.PART) && !Placement.done(level.getBlockState(p), w);
		}
		private boolean keptOpen(BlockPos p) {
			List<BlockPos> work = gaps.get(p); if (work == null) return false;
			for (int i = gapAt.getOrDefault(work, 0); i < work.size(); i++) {
				BlockPos q = work.get(i); BlockState v = want.get(q), n = level.getBlockState(q); if (Placement.done(n, v) || Steps.same(n, v) || hopeless(q, v) || tries.getOrDefault(q, 0) >= 12) continue;
				gapAt.put(work, i); return true;
			}
			gapAt.put(work, work.size()); return false;
		}
		/** The way from home to each marked chest that leads through cells the blueprint fills: a solid block there is only put in when another way is left, or nothing has to be fetched any more. */
		private final Map<BlockPos, List<BlockPos>> supplyWay = new HashMap<>(); private final Set<BlockPos> onWay = new HashSet<>(); private final Map<BlockPos, Integer> cutAt = new HashMap<>(); private int tripsAt = -999; private boolean trips2;
		private void planSupply() {
			supplyWay.clear(); onWay.clear(); cutAt.clear(); if (mc.player.isCreative() || trips != null) return; List<BlockPos> l = new ArrayList<>(supplies); l.sort(Comparator.comparingDouble(c -> c.distSqr(home)));
			for (BlockPos c : l.subList(0, Math.min(4, l.size()))) { if (!level.hasChunkAt(c) || c.distSqr(home) > 48 * 48) continue; List<BlockPos> w = wayTo(c, null); if (w != null) supplyWay.put(c, w); }
			indexWays();
		}
		private void indexWays() { onWay.clear(); for (List<BlockPos> w : supplyWay.values()) for (BlockPos c : w) { if (want.containsKey(c)) onWay.add(c); if (want.containsKey(c.above())) onWay.add(c.above()); } }
		private List<BlockPos> wayTo(BlockPos chest, BlockPos blocked) {
			Planner.Flood f = Planner.flood(level, home, Math.min(Math.min(home.getX(), chest.getX()), x0) - 6, Math.max(Math.max(home.getX(), chest.getX()), x1) + 6, Math.min(Math.min(home.getZ(), chest.getZ()), z0) - 6, Math.max(Math.max(home.getZ(), chest.getZ()), z1) + 6, blocked, 1, this::breathe);
			BlockPos best = null; for (BlockPos c : f.prev.keySet()) if (c.distSqr(chest) <= 9 && (best == null || f.cost.get(c) < f.cost.get(best))) best = c; return best == null ? null : f.path(best);
		}
		/** It stands in a way to a chest, and is no floor one simply steps onto. */
		private boolean crosses(BlockPos p, BlockState w) {
			if (!onWay.contains(p) || w.getCollisionShape(level, p).isEmpty()) return false; if (!w.isCollisionShapeFullBlock(level, p) || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) return true;
			for (int i = 1; i <= 2; i++) if (!level.getBlockState(p.above(i)).getCollisionShape(level, p.above(i)).isEmpty()) return true; return false;
		}
		private boolean cutsSupply(BlockPos p, BlockState w) {
			if (aloft || deck != null || !crosses(p, w)) return false; Integer at = cutAt.get(p); if (at != null && at == built.size()) return true;
			for (BlockPos c : List.copyOf(supplyWay.keySet())) {
				boolean on = false; for (BlockPos k : supplyWay.get(c)) on |= k.equals(p) || k.above().equals(p); if (!on) continue;
				List<BlockPos> other = wayTo(c, p); if (other != null) { supplyWay.put(c, other); indexWays(); continue; } // round it
				if (!moreTrips() || wayTo(c, null) == null) { supplyWay.remove(c); indexWays(); continue; } // not needed any more, or shut already
				cutAt.put(p, built.size()); note("exit kept", p, "left out for now: it would shut the way to the chest at " + c.toShortString()); return true;
			}
			return false;
		}
		/** Is anything still missing that is not in the bag? */
		private boolean moreTrips() {
			if (Math.abs(built.size() - tripsAt) < 64) return trips2; tripsAt = built.size(); Map<Item, Integer> need = new HashMap<>(); int n = 0;
			for (Todo t : todoList) for (int i = t.left.nextSetBit(0); i >= 0 && i < t.size; i = t.left.nextSetBit(i + 1)) { if ((++n & 1023) == 0) breathe(); BlockState w = want.get(t.row.get(i)); if (!Placement.secondHalf(w) && !Steps.unsupported(w)) need.merge(Steps.item(w), 1, Integer::sum); }
			need.remove(Items.AIR); trips2 = false; for (var e : need.entrySet()) trips2 |= e.getValue() > count(e.getKey()); return trips2;
		}

		int outs; final List<BlockPos> strays = new ArrayList<>();
		final Map<BlockPos, BlockPos> waitsFor = new HashMap<>();
		/** Its support is there and it still would not stay: cane beside a slab that cannot hold water. */
		boolean hopeless(BlockPos q, BlockState v) { BlockState under = want.get(q.below()); return plant(v) && (under == null || Steps.same(level.getBlockState(q.below()), under)) && !v.canSurvive(level, q) || plant(v) && under != null && plant(under) && !Steps.same(level.getBlockState(q.below()), under) && hopeless(q.below(), under); }
		/** Would this solid block shut off the inside while something in there is still missing? */
		boolean lastWayIn(BlockPos p, BlockState w) {
			if (keptOpen(p) || cutsSupply(p, w)) return true;
			BlockPos still = waitsFor.get(p); if (still != null && tries.getOrDefault(still, 0) < 12 && !hopeless(still, want.get(still)) && !Placement.done(level.getBlockState(still), want.get(still)) && !Steps.same(level.getBlockState(still), want.get(still))) return true;
			if (inside == null || p.getY() < inside.getY() || w.getCollisionShape(level, p).isEmpty() || way(home, inside, p) || !way(home, inside, null)) return false;
			Set<BlockPos> lost = new HashSet<>(around(home, null, p).prev.keySet()); lost.removeAll(around(home, p, p).prev.keySet());
			for (var row : rows.tailMap(inside.getY() - 2).values()) for (BlockPos q : row) {
				if (q.getY() > p.getY() + 3 || Math.abs(q.getX() - p.getX()) + Math.abs(q.getZ() - p.getZ()) <= 2 || tries.getOrDefault(q, 0) >= 12) continue;
				BlockState v = want.get(q), n = level.getBlockState(q); if (Placement.done(n, v) || Steps.same(n, v) || hopeless(q, v)) continue;
				for (BlockPos c : lost) if (Math.abs(c.getX() - q.getX()) + Math.abs(c.getZ() - q.getZ()) <= 2 && Math.abs(c.getY() - q.getY()) < 4) { waitsFor.put(p, q); return true; }
			}
			return false;
		}

		/** A temporary dirt staircase beside the build, so that the way home also works from the upper floors. */
		boolean steps(int top, int needed, Planner.Flood safe) { return steps(top, needed, safe, false); }
		/** roof: the rooms are shut and the last gaps are closed from on top of the walls. */
		boolean steps(int top, int needed, Planner.Flood safe, boolean roof) {
			if (roof) top = Math.min(top, rows.lastKey()); else if (inside != null) top = Math.min(top, inside.getY());
			int had = stairs.stream().mapToInt(BlockPos::getY).max().orElse(Integer.MIN_VALUE); if (!roof) top = had == Integer.MIN_VALUE ? Math.min(top, needed) : Math.min(top, had + 2); // only as high as needed now; one more when that was not enough
			int h = top - home.getY(), y = home.getY(); for (BlockPos c : safe.prev.keySet()) if (c.getY() >= needed && c.getX() >= x0 && c.getX() <= x1 && c.getZ() >= z0 && c.getZ() <= z1) { note("way up", c.atY(needed), "height " + (needed - y) + " can be walked to already, at " + c.toShortString() + ": no stairs built"); return false; }
			if (had >= top - 1) { note("way up", stairs.iterator().next().atY(top), "our own stairs are there already"); return false; }
			List<BlockPos> feet = null; int best = Integer.MAX_VALUE;
			for (int side : new int[]{x0 - 1, x1 + 1}) for (int z = z0; z <= z1; z++) for (int dir = -1; dir <= 1; dir += 2) {
				List<BlockPos> f = new ArrayList<>(); boolean ok = z + dir * (h - 1) >= z0 && z + dir * (h - 1) <= z1; int d = stairs.contains(new BlockPos(side, y, z)) ? 0 : Math.abs(side - home.getX()) + Math.abs(z - home.getZ()) + 1; if (!ok || d >= best) continue;
				for (int i = 0; i < h && ok; i++) { BlockPos c = new BlockPos(side, y, z + dir * i); ok = stairs.contains(c) || Planner.standable(level, c) && safe.contains(c) && !c.equals(home); for (int j = 0; j < i + 4 && ok; j++) ok = (level.getBlockState(c.above(j)).isAir() || stairs.contains(c.above(j)) && j <= i) && !want.containsKey(c.above(j)); f.add(c); }
				if (d == 0 && ok) for (BlockPos b : stairs) ok &= f.stream().anyMatch(c -> c.getX() == b.getX() && c.getZ() == b.getZ()); // the same stairs, one step longer
				if (ok) { best = d; feet = f; }
			}
			if (feet == null) { problems.add("no room for stairs"); return false; }
			int dirt = 0; for (int i = 0; i < h; i++) for (int j = 0; j <= i; j++) if (!stairs.contains(feet.get(i).above(j))) dirt++;
			if (count(HELPER.asItem()) < dirt) gather();
			int all = h * (h + 1) / 2; // everything temporary out again, these stairs too, and then built anew
			if (count(HELPER.asItem()) < dirt && deck == null && !temporary.isEmpty() && count(HELPER.asItem()) + temporary.size() >= all) { say("dig", "temporary blocks are needed elsewhere"); BlueprintMod.LOG.info("takes back {} temporary blocks: {} dirt is not enough for stairs of {}", temporary.size(), count(HELPER.asItem()), all); dirt = all; stairs.clear(); cleanup(List.copyOf(temporary)); gather(); }
			if (count(HELPER.asItem()) < dirt) { problems.add("stairs need " + dirt + " dirt, there are " + count(HELPER.asItem())); shortOf = HELPER.asItem(); shortBy = dirt; return true; }
			note("way up", feet.get(0).above(h), had == Integer.MIN_VALUE ? "builds stairs, " + h + " high" : "the stairs grow to " + h + " high");
			for (int j = 0; j < h; j++) for (int i = j; i < h; i++) {
				BlockPos b = feet.get(i).above(j); if (stairs.contains(b) && ours(level.getBlockState(b))) continue; temporary.add(b); stairs.add(b); BlueprintMod.saveWork(); boolean ok = false;
				for (int n = 0; n < 4 && !ok; n++) ok = place(b, HELPER.defaultBlockState(), false);
				if (!ok) { if (level.getBlockState(b).isAir()) { temporary.remove(b); BlueprintMod.saveWork(); } problems.add("could not finish the stairs at " + b.toShortString() + ": " + last); return false; }
				helpers++;
			}
			return true;
		}

		// ---- loose water and lava ----
		/** Water or lava still has to come right below, or under a little air: the roof over a whole channel waits, not only the block over the source, or no bucket could reach it. */
		boolean covers(BlockPos p) { if (want.get(p).getBlock() instanceof LiquidBlock) return false; for (int k = 1; k <= 4; k++) { BlockPos q = p.below(k); BlockState w = want.get(q); if (w != null) return (Steps.source(w) && !Steps.source(level.getBlockState(q)) || w.getBlock() instanceof LiquidBlock && level.getBlockState(q).getBlock() != w.getBlock()) && !gaveUp(); } return false; }
		/** Every pouring that is left was tried after the last block was placed, and failed: then the rest is built all the same. */
		boolean gaveUp() { if (pools == null) return false; for (BlockPos q : pools) if (!Steps.source(level.getBlockState(q)) && triedAt.getOrDefault(q, -1) < built.size() && tries.getOrDefault(q, 0) < 12) return false; return true; }
		/** May it go in now? Only when it stays where the blueprint wants it. */
		boolean pourable(BlockPos p, boolean wide) {
			BlockState s = level.getBlockState(p); if (!s.isAir() && !s.canBeReplaced()) { why.put(p, "a different block is here: " + s + ". Left alone"); return false; }
			if (tries.getOrDefault(p, 0) >= 12 || !changed(p, triedAt.getOrDefault(p, -1), wide)) return false; breathe();
			BlockPos leak = Steps.run(level, p, want.get(p), want).leak(); if (leak != null) { why.put(p, name(want.get(p)) + " put here would run out at " + leak.toShortString()); return false; } return true;
		}
		private List<BlockPos> pools;
		/** Water that does not wait for the end, as soon as its rim is closed: a closed channel can be poured before whatever is built around or above it shuts the spot away. */
		BlockPos early() {
			if (pools == null) { pools = new ArrayList<>(); want.forEach((p, w) -> { if (Steps.source(w)) pools.add(p); }); }
			if (pools.isEmpty() || count(Items.WATER_BUCKET) == 0) return null;
			for (BlockPos p : pools) { if (!want.get(p).is(Blocks.WATER) || Steps.source(level.getBlockState(p)) || tries.getOrDefault(p, 0) >= 12 || !changed(p, triedAt.getOrDefault(p, -1), false)) continue; Steps.Run r = Steps.run(level, p, want.get(p), want); if (r.leak() == null && pourable(p, false)) return p; }
			return null;
		}
		/** Everything else that can be done is done. Water before lava, low before high, next to what is there, far from the way out first. */
		BlockPos nextPour(boolean wide) {
			if (pools == null) { pools = new ArrayList<>(); want.forEach((p, w) -> { if (Steps.source(w)) pools.add(p); }); }
			BlockPos me = feet(); List<Map.Entry<Long, BlockPos>> order = new ArrayList<>();
			for (BlockPos p : pools) { if (Steps.source(level.getBlockState(p))) continue; order.add(Map.entry((want.get(p).is(Blocks.LAVA) ? 1L << 50 : 0) + ((p.getY() + 2048L) << 32) + (besideSource(p) ? 0 : 1L << 30) + p.distManhattan(me), p)); }
			order.sort(Map.Entry.comparingByKey()); for (var o : order) if (pourable(o.getValue(), wide)) return o.getValue(); return null;
		}
		boolean besideSource(BlockPos p) { for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) if (level.getBlockState(p.relative(d)).getBlock() == want.get(p).getBlock() && Steps.source(level.getBlockState(p.relative(d)))) return true; return false; }
		/** One bucket of water or lava, and then every other source that can be reached from the same spot. The character never stands where it will run. */
		boolean pour(BlockPos t) {
			BlockState w = want.get(t); Item full = Steps.bucket(w); say("plan", "where to stand to pour " + name(w) + " at " + t.toShortString());
			if (count(full) == 0 && !(full == Items.WATER_BUCKET && refill())) { shortOf = full; return fail(t, "item", full == Items.WATER_BUCKET ? "needs water: carry buckets, with a pool of at least 2x2 that can be walked to" : "no " + new ItemStack(full).getHoverName().getString() + " in your inventory"); }
			Set<BlockPos> tried = bad.computeIfAbsent(t, k -> new HashSet<>()); Planner.Flood now; Planner.Click plan = null; int up = 0; Planner.flooded = Steps.run(level, t, w, want).cells();
			try {
				now = around(feet(), null, t); var safe = around(home, t, t); List<BlockPos> cells = new ArrayList<>(); // around() keeps out of the cells that will be flooded
				for (BlockPos c : now.prev.keySet()) if (c.distSqr(t) < 36 && safe.contains(c) && !tried.contains(c) && Planner.standable(level, c) && !Planner.flooded.contains(c)) cells.add(c);
				cells.sort(Comparator.comparingInt(now.cost::get)); for (BlockPos c : cells) { breathe(); plan = Planner.pourFrom(level, mc.player, t, w, c, Planner.eye(level, c, 0), Planner.PLAN_REACH); if (plan != null) break; }
				if (plan == null) { var h = Planner.high(level, t, now, safe, tried, Math.min(8, count(HELPER.asItem())), this::breathe, (c, eye) -> Planner.pourFrom(level, mc.player, t, w, c, eye, Planner.PLAN_REACH)); if (h != null) { plan = h.click(); up = h.up(); } }
			} finally { Planner.flooded = Set.of(); }
			if (plan == null) { bad.remove(t); return fail(t, "reach", "no safe place to stand to pour it"); }
			tried.add(plan.stance()); if (!walk(plan.stance(), now)) return fail(t, "walk", "could not walk to the spot");
			if (up > 0 && !raise(up, " to pour at " + t.toShortString())) { lower(); return fail(t, "walk", "could not climb"); }
			boolean ok = pourHere(t); String l = last;
			if (ok) for (BlockPos p = t; p != null && count(full) > 0; ) { // the nearest next one in reach from here
				BlockPos best = null; for (BlockPos q : want.keySet()) if (want.get(q) == w && q.distSqr(feet()) < 30 && !Steps.source(level.getBlockState(q)) && (best == null || q.distSqr(p) < best.distSqr(p))) { var k = Planner.pourFrom(level, mc.player, q, w, feet(), mc.player.getEyePosition(), Planner.REACH); if (k != null && pourable(q, true) && leavesUsDry(q)) best = q; breathe(); }
				if (best == null || !pourHere(best)) break; p = best;
			}
			if (up > 0) lower(); last = l; return ok;
		}
		/** Not onto our own feet, and the way home stays open. */
		boolean leavesUsDry(BlockPos q) { Planner.flooded = Steps.run(level, q, want.get(q), want).cells(); try { BlockPos f = feet(); if (Planner.flooded.contains(f)) return false; return raised > 0 || way(f, home, q); } finally { Planner.flooded = Set.of(); } }
		boolean pourHere(BlockPos t) {
			last = ""; BlockState w = want.get(t); if (!select(Steps.bucket(w))) return fail(t, "item", "the bucket is gone");
			say("pour", name(w) + ", crouched, so that it goes beside the block"); hold(mc.options.keyShift); crouched(true, 2); for (int i = 0; i < 12; i++) { Vec3 was = mc.player.position(); tick(); if (was.distanceTo(mc.player.position()) < .002) break; }
			Planner.Click aim = Planner.pourFrom(level, mc.player, t, w, feet(), mc.player.getEyePosition(), Planner.REACH); if (aim == null) return fail(t, "aim", "no clear view to pour it from the spot");
			double err = turn(aim.yaw(), aim.pitch(), 60, .12); aimed(r -> r.getBlockPos().relative(r.getDirection()).equals(t), 3);
			if (!(mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK || !h.getBlockPos().relative(h.getDirection()).equals(t)) { retries++; record(t, w, aim, null, err, 0, "crosshair is on something else"); return fail(t, "aim", "the crosshair was blocked"); }
			if (Steps.run(level, t, w, want).leak() != null) return fail(t, "aim", "it would run out now");
			clicks++; long t0 = System.nanoTime(); click(mc.options.keyUse); for (int i = 0, most = Mind.patience(Latency.Kind.PLACE, 40); i < most && (pending(t) || i < 3); i++) tick(); boolean ok = Steps.source(level.getBlockState(t)) && level.getBlockState(t).getBlock() == w.getBlock();
			record(t, w, aim, h, err, (System.nanoTime() - t0) / 1e6, ok ? null : "became " + level.getBlockState(t)); if (!ok) { retries++; return fail(t, "server", "the bucket did not empty here: " + level.getBlockState(t)); }
			filled++; did(t); stands(t); why.remove(t); tries.remove(t); triedAt.remove(t); bad.remove(t); return true;
		}
		/** Until water and lava have stopped running: lava takes a step every 30 ticks, and may pause for longer. */
		void settleFlow() {
			List<BlockPos> runs = new ArrayList<>(); boolean lava = false; for (var e : want.entrySet()) if (e.getValue().getBlock() instanceof LiquidBlock) { runs.add(e.getKey()); lava |= e.getValue().is(Blocks.LAVA); } if (runs.isEmpty()) return;
			say("wait", "until the water or lava has stopped running"); int still = 0, need = lava ? 130 : 30; Map<BlockPos, BlockState> was = new HashMap<>();
			for (int i = 0; i < 1200 && still < need; i += 5) { ticks(5); boolean same = true, right = true; for (BlockPos p : runs) { BlockState s = level.getBlockState(p); same &= s == was.put(p, s); right &= s == want.get(p); } still = same ? still + 5 : 0; if (right && still >= 10) return; }
		}

		/** Water into placed blocks, as many as can be reached from one spot. */
		boolean fill(BlockPos t) {
			if (count(Items.WATER_BUCKET) == 0 && !refill()) { shortOf = Items.WATER_BUCKET; return fail(t, "item", "needs water: carry buckets, with a pool of at least 2x2 that can be walked to"); }
			Planner.Flood now = around(feet(), null, t); Set<BlockPos> no = lookBad.getOrDefault(t, Set.of()); Planner.Click k = wettest(t, now, no); if (k == null) k = Planner.reach(level, mc.player, t, now, no);
			if (k == null) { lookBad.remove(t); return steps(t.getY() + 1, t.getY() + 1, around(home, null, t)) ? fail(t, "aim", "stairs were needed first") : fail(t, "reach", "no spot with a clear view to pour water"); }
			lookBad.computeIfAbsent(t, q -> new HashSet<>()).add(k.stance()); if (!select(Items.WATER_BUCKET)) return fail(t, "item", "no water bucket");
			Work job = new Work(t, want.get(t), true, k.stance(), k.hit().getLocation());
			if (!walk(k.stance(), now, job)) return fail(t, "walk", "could not walk to the spot");
			if (mc.options.keyShift.isDown()) { say("stand up", "crouched, the water goes beside the block"); release(mc.options.keyShift); crouched(false, 2); }
			stand(job);
			return sent.containsKey(t) || Steps.wet(level.getBlockState(t)) || fail(t, "server", "the water did not go in");
		}
		/** The spot with the most dry blocks in view for the time it takes to get there. */
		Planner.Click wettest(BlockPos t, Planner.Flood now, Set<BlockPos> no) {
			List<BlockPos> dry = new ArrayList<>(); for (BlockPos p : rows.get(t.getY())) if (p.distSqr(t) < 80 && Steps.wet(want.get(p)) && !Steps.wet(level.getBlockState(p))) dry.add(p);
			record At(BlockPos c, double v) {} List<At> l = new ArrayList<>();
			for (BlockPos c : now.prev.keySet()) { if (c.distSqr(t) > 25 || no.contains(c) || !Planner.standable(level, c)) continue; Vec3 e = new Vec3(c.getX() + .5, Planner.floorY(level, c) + 1.62, c.getZ() + .5); int n = 0; for (BlockPos p : dry) if (Vec3.atCenterOf(p).distanceTo(e) < 4) n++; l.add(new At(c, (n + 1) / (now.cost.get(c) * 4.0 + 20 + 3 * n))); }
			l.sort(Comparator.comparingDouble(a -> -a.v));
			for (int i = 0; i < l.size() && i < 40; i++) { breathe(); BlockPos c = l.get(i).c; Planner.Click k = Planner.line(level, mc.player, t, c, new Vec3(c.getX() + .5, Planner.floorY(level, c) + 1.62, c.getZ() + .5)); if (k != null) return k; }
			return null;
		}
		/** Fills empty buckets at an endless pool: a still source with two still neighbours comes back by itself. */
		boolean refill() {
			if (count(Items.BUCKET) == 0) return false;
			Planner.Flood now = around(feet(), null, home); BlockPos stand = null, water = null;
			for (BlockPos c : now.prev.keySet()) if (Planner.standable(level, c) && !Planner.low(level, c) && (stand == null || now.cost.get(c) < now.cost.get(stand))) for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) { BlockPos q = c.relative(d).below(); if (source(q) && level.getBlockState(q.above()).isAir()) { int n = 0; for (var e : net.minecraft.core.Direction.Plane.HORIZONTAL) if (source(q.relative(e))) n++; if (n > 1) { stand = c; water = q; } } }
			if (stand == null || !walk(stand, now)) return false;
			say("fill buckets", "at the pool"); release(mc.options.keyShift); crouched(false, 2);
			for (int i = 0; i < 90 && count(Items.BUCKET) > 0 && !(supply.any() && i > 0 && supply.free() == 0 && count(Items.BUCKET) > 1); i++) { // a filled bucket without a slot would fall on the ground
				int have = count(Items.WATER_BUCKET); if (!select(Items.BUCKET)) break; BlockPos q = null; double turn = 999; Vec3 eye = mc.player.getEyePosition();
				for (int n = 0; n < 20 && q == null; n++) {
					for (BlockPos c : BlockPos.betweenClosed(water.offset(-2, 0, -2), water.offset(2, 0, 2))) {
						Vec3 v = new Vec3(c.getX() + .5, c.getY() + .85, c.getZ() + .5).subtract(eye); if (!source(c) || v.length() > Planner.REACH || !level.getBlockState(c.above()).isAir()) continue; int by = 0; for (var e : net.minecraft.core.Direction.Plane.HORIZONTAL) if (source(c.relative(e))) by++; if (by < 2) continue;
						double a = Math.hypot(Mth.wrapDegrees(yaw(v.x, v.z) - mc.player.getYRot()), pitch(v) - mc.player.getXRot()); if (a < turn) { turn = a; q = c.immutable(); }
					}
					if (q == null) tick();
				}
				if (q == null) break; Vec3 v = new Vec3(q.getX() + .5, q.getY() + .85, q.getZ() + .5).subtract(eye); turn((float) yaw(v.x, v.z), (float) pitch(v), 60, .5);
				clicks++; click(mc.options.keyUse); for (int n = 0; n < 10 && count(Items.WATER_BUCKET) == have; n++) tick();
			}
			return count(Items.WATER_BUCKET) > 0;
		}
		boolean source(BlockPos p) { BlockState s = level.getBlockState(p); return s.is(Blocks.WATER) && s.getFluidState().isSource(); }

		/** Farmland and paths: a right-click with a hoe or a shovel on the dirt that lies there. */
		boolean till(BlockPos t, BlockState w) {
			boolean hoe = w.is(Blocks.FARMLAND); int at = find(i -> i.is(hoe ? net.minecraft.tags.ItemTags.HOES : net.minecraft.tags.ItemTags.SHOVELS)); if (at < 0) { tell(hoe ? "farmland needs a hoe: carry one" : "paths need a shovel: carry one"); return fail(t, "item", "no " + (hoe ? "hoe" : "shovel") + " in the bag"); }
			if (!level.getBlockState(t.above()).isAir()) return fail(t, "tune", "something stands on it"); Item tool = bag().get(at).getItem(); say("till", tool + " on the dirt");
			for (int i = 0; i < 6; i++) { if (!goLook(t)) continue; if (!select(tool)) return fail(t, "item", "the tool is gone"); holds(tool); if (!(mc.hitResult instanceof BlockHitResult h) || !h.getBlockPos().equals(t) || h.getDirection() == net.minecraft.core.Direction.DOWN) continue; clicks++; click(mc.options.keyUse); settle(t); for (int k = 0; k < 10 && !level.getBlockState(t).is(w.getBlock()); k++) tick(); if (level.getBlockState(t).is(w.getBlock())) { did(t); why.remove(t); return true; } }
			return fail(t, "reach", "cannot work this ground: " + lookWhy);
		}
		/** Settings made by right-clicking a placed block: repeater delay, comparator mode, open doors and gates. */
		/** A full cauldron: the empty one stands, now its bucket goes in. Pours only with the crosshair on the cauldron itself and standing up (crouched, a bucket empties beside the block), so lava never lands outside it. */
		boolean fillCauldron(BlockPos t, BlockState w) {
			Item b = Steps.fillBucket(w); if (count(b) == 0 && !(b == Items.WATER_BUCKET && refill())) { shortOf = b; return fail(t, "item", "needs a " + new ItemStack(b).getHoverName().getString() + " for the cauldron"); }
			say("fill", name(w) + " at " + t.toShortString());
			try { for (int i = 0; i < 8; i++) {
				if (Placement.done(level.getBlockState(t), w)) return true; if (!Steps.fills(level.getBlockState(t), w)) return fail(t, "tune", "the cauldron is not empty: " + name(level.getBlockState(t)));
				if (!goLook(t)) { if (i < 4) continue; return fail(t, "reach", "cannot reach the cauldron: " + lookWhy); }
				release(mc.options.keyShift); crouched(false, 3); Planner.Click up = Planner.line(level, mc.player, t, feet(), mc.player.getEyePosition()); if (up != null) { turn(up.yaw(), up.pitch(), 60, .12); aimed(t, 3); }
				if (!select(b)) return fail(t, "item", "the bucket is gone"); holds(b);
				if (mc.player.isCrouching() || !(mc.hitResult instanceof BlockHitResult h) || !h.getBlockPos().equals(t)) { lookWhy = "crosshair not on the cauldron"; continue; }
				clicks++; click(mc.options.keyUse); settle(t); for (int k = 0; k < 10 && !Placement.done(level.getBlockState(t), w); k++) tick();
			} } finally { if (!dead) lower(); }
			return Placement.done(level.getBlockState(t), w) || fail(t, "tune", "the bucket did not go into the cauldron");
		}
		boolean tune(BlockPos t, BlockState w) {
			if (Steps.fills(level.getBlockState(t), w)) return fillCauldron(t, w);
			try { if (Steps.tune(level.getBlockState(t), w) == net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED) { rows.computeIfAbsent(t.getY(), k -> new ArrayList<>(List.of(t))); boolean ok = fill(t); shortOf = null; return ok; }
				for (int i = 0; i < 30; i++) { // a note block goes round through 25 tones
				BlockState s = level.getBlockState(t);
				if (Steps.tune(s, w) == null) return true;
				if (!goLook(t)) { if (i < 4) continue; return fail(t, "reach", "cannot reach it to set " + Steps.tune(s, w).getName() + ": " + lookWhy); }
				release(mc.options.keyShift); crouched(false, 3);
				Planner.Click up = Planner.line(level, mc.player, t, feet(), mc.player.getEyePosition()); // standing up raised the eyes
				if (up != null) { turn(up.yaw(), up.pitch(), 60, .12); aimed(t, 3); } else lookWhy = "view blocked when standing at " + feet().toShortString();
				if (!(mc.hitResult instanceof BlockHitResult h) || !h.getBlockPos().equals(t)) { lower(); continue; }
				BlockState before = s; clicks++; click(mc.options.keyUse); settle(t); until(() -> Steps.tune(level.getBlockState(t), w) == null || level.getBlockState(t) != before, 6);
			} } finally { if (!dead) lower(); }
			return Steps.tune(level.getBlockState(t), w) == null || fail(t, "tune", "right-clicking did not set it");
		}
		/** Opening a gate from behind turns it round. */
		boolean turnsGate(BlockPos b, BlockPos from) {
			BlockState w = want.get(b); if (w == null || !(w.getBlock() instanceof FenceGateBlock) || !level.getBlockState(b).is(w.getBlock())) return false;
			return net.minecraft.core.Direction.fromYRot(yaw(b.getX() - from.getX(), b.getZ() - from.getZ())) == w.getValue(FenceGateBlock.FACING).getOpposite() || b.getX() == from.getX() && b.getZ() == from.getZ() || Math.abs(b.getX() - from.getX()) == Math.abs(b.getZ() - from.getZ());
		}
		boolean goLook(BlockPos b) {
			Planner.Flood now = around(feet(), null, b);
			if (raised > 0) now = null; // already up here
			if (now != null) {
				Set<BlockPos> no = new HashSet<>(lookBad.getOrDefault(b, Set.of())); { var safe = around(home, b, b); if (safe.contains(feet())) for (BlockPos c : now.prev.keySet()) if (!safe.contains(c)) no.add(c); } for (BlockPos c : now.prev.keySet()) if (turnsGate(b, c)) no.add(c);
				Planner.Click k = Planner.reach(level, mc.player, b, now, no); int up = 0;
				if (k == null) { var h = Planner.high(level, b, now, now, lookBad.getOrDefault(b, Set.of()), Math.min(8, count(HELPER.asItem())), this::breathe, (c, eye) -> Planner.line(level, mc.player, b, c, eye)); if (h != null) { k = h.click(); up = h.up(); } }
				if (k == null) { lookBad.remove(b); lookWhy = "no spot with a clear view from " + feet().toShortString() + " among " + now.prev.size(); return false; }
				lookBad.computeIfAbsent(b, q -> new HashSet<>()).add(k.stance());
				if (!walk(k.stance(), now)) { lookWhy = "could not walk to " + k.stance().toShortString(); return false; }
				if (up > 0 && !raise(up, " to see " + name(level.getBlockState(b)) + " at " + b.toShortString())) { lower(); return false; }
			}
			Planner.Click a = Planner.line(level, mc.player, b, feet(), mc.player.getEyePosition());
			if (a == null) { lookWhy = "view blocked at " + feet().toShortString(); return false; }
			turn(a.yaw(), a.pitch(), 60, .12); aimed(b, 3); lookWhy = "crosshair on " + mc.hitResult.getType() + " from " + feet().toShortString();
			return mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(b);
		}

		/** Picks up dirt that lies around the build, by walking over it. Nothing else is fetched. */
		void gather() { pickUp(HELPER.asItem()); }
		void pickUp(Item it) {
			Set<Integer> no = new HashSet<>();
			for (int i = 0; i < 24; i++) {
				Planner.Flood now = around(feet(), null, feet()), safe = around(home, null, home); BlockPos best = null; int id = 0;
				for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(x0 - 5, home.getY() - 2, z0 - 5, x1 + 6, home.getY() + 60, z1 + 6))) {
					if (!e.getItem().is(it) || no.contains(e.getId())) continue; BlockPos c = e.blockPosition();
					if (!now.prev.containsKey(c) || !safe.contains(c) || !Planner.standable(level, c)) continue; if (best == null || now.cost.get(c) < now.cost.get(best)) { best = c; id = e.getId(); }
				}
				if (best == null) return; no.add(id); int had = count(it); say("gather", "our " + new ItemStack(it).getHoverName().getString() + " at " + best.toShortString()); walk(best, now); for (int k = 0; k < 12 && count(it) == had; k++) tick();
			}
		}
		private final Set<BlockPos> freed = new HashSet<>();
		/** Cells a standing observer looks at: a temporary block there would make it blink twice, when it comes and when it goes. */
		Set<BlockPos> watched() { Set<BlockPos> s = new HashSet<>(); want.forEach((p, w) -> { if (w.getBlock() instanceof ObserverBlock && Steps.same(level.getBlockState(p), w)) s.add(p.relative(w.getValue(ObserverBlock.FACING))); }); return s; }
		boolean viaHelper(BlockPos t, BlockState w) {
			int slot = hotbar(Steps.item(w)); if (slot < 0) return false;
			ItemStack stack = mc.player.getInventory().getItem(slot).copy();
			Set<BlockPos> no = badHelp.getOrDefault(t, Set.of()), eyes = watched(); if (!eyes.isEmpty()) { eyes.addAll(no); no = eyes; }
			List<BlockPos> col = Planner.scaffoldFor(level, mc.player, stack, t, w, around(feet(), null, t), around(home, t, t), want.keySet(), no, this::breathe);
			if (col != null && col.stream().anyMatch(eyes::contains)) col = null;
			if (col == null && eyes.size() > 0 && !(w.getBlock() instanceof TntBlock)) col = Planner.scaffoldFor(level, mc.player, stack, t, w, around(feet(), null, t), around(home, t, t), want.keySet(), badHelp.getOrDefault(t, Set.of()), this::breathe); // better a blink than no block, but never beside TNT
			if (col != null && col.size() > count(HELPER.asItem()) && !kept.isEmpty()) { clearKept("the dirt is needed elsewhere"); return viaHelper(t, w); }
			if (col == null) { badHelp.remove(t); return false; }
			badHelp.computeIfAbsent(t, k -> new HashSet<>()).add(col.get(col.size() - 1));
			for (BlockPos s : col) {
				temporary.add(s); BlueprintMod.saveWork(); // on disk before the click, so a crash cannot orphan it
				boolean put = place(s, HELPER.defaultBlockState(), false); for (int n = 0; n < 2 && !put && last.equals("aim") && level.getBlockState(s).isAir(); n++) put = place(s, HELPER.defaultBlockState(), false);
				if (put) { helpers++; continue; }
				String l = last;
				if (level.getBlockState(s).isAir()) { temporary.remove(s); BlueprintMod.saveWork(); }
				for (BlockPos b : col) if (temporary.contains(b)) kept.add(b); // the next try goes on from here
				return fail(t, l, l.equals("item") ? "needs a temporary block: carry some dirt" : "could not place a temporary block");
			}
			kept.addAll(col); holding = true; try { return place(t, w, true); } finally { holding = false; }
		}
		/** Temporary blocks beside the build: they stay as long as something near may need them, and go all together. */
		final Set<BlockPos> kept = new LinkedHashSet<>(); private boolean holding; private int clearedAt = -1;
		void clearKept(String reason) { if (kept.isEmpty()) return; String l = last; note("scaffold goes", kept.iterator().next(), kept.size() + " blocks, " + reason); List<BlockPos> all = kept.stream().filter(temporary::contains).sorted(Comparator.comparingInt(b -> -b.getY())).toList(); kept.clear(); cleanup(all); last = l; }
		/** Is it time to take them down? Also before later blocks close one in. */
		boolean dropKept(BlockPos t) {
			if (kept.isEmpty()) return false; kept.removeIf(b -> !ours(level.getBlockState(b)) || !temporary.contains(b)); BlockState w = t == null ? null : want.get(t); Things.Thing g = t == null || things == null ? null : things.of.get(t);
			if (w != null && (Steps.source(w) || Steps.wet(w))) { clearKept("water and lava need the real walls"); return true; }
			boolean needed = false; for (BlockPos q : g == null ? want.keySet() : g.cells) { if (needed) break; if (Placement.done(level.getBlockState(q), want.get(q)) || sent.containsKey(q)) continue; for (BlockPos b : kept) if (b.distManhattan(q) <= 4 && q.getY() >= b.getY() - 1) { needed = true; break; } }
			if (!needed) { boolean any = !kept.isEmpty(); clearKept("nothing near needs them any more"); return any; }
			List<BlockPos> shut = new ArrayList<>(); for (BlockPos b : kept) { int open = 0; for (var d : net.minecraft.core.Direction.values()) if (!b.relative(d).equals(t) && level.getBlockState(b.relative(d)).getCollisionShape(level, b.relative(d)).isEmpty()) open++; if (open < 2) shut.add(b); }
			if (shut.isEmpty()) return false; note("scaffold goes", shut.getFirst(), "before it is closed in"); kept.removeAll(shut); cleanup(shut); return true;
		}
		/** Dirt can turn to grass while it stands. */
		private boolean ours(BlockState s) { return s.is(HELPER) || s.is(Blocks.GRASS_BLOCK); }
		/** The nearest other one of these that can be dug from where it stands, but never what it stands on. */
		private BlockPos alsoInView(Collection<BlockPos> which) {
			BlockPos best = null; double turn = 1e9; for (BlockPos q : which) { if (!temporary.contains(q) || !ours(level.getBlockState(q)) || q.getX() == feet().getX() && q.getZ() == feet().getZ()) continue; Planner.Click k = Planner.line(level, mc.player, q, feet(), mc.player.getEyePosition()); if (k == null) continue; double a = Math.hypot(Mth.wrapDegrees(k.yaw() - mc.player.getYRot()), k.pitch() - mc.player.getXRot()); if (a < turn) { turn = a; best = q; } }
			return best;
		}
		/** Mines only recorded temporary blocks, and only while they are still ours. */
		boolean cleanup(Collection<BlockPos> which) {
			boolean all = true;
			for (BlockPos b : List.copyOf(which)) {
				for (int i = 0; i < 8 && ours(level.getBlockState(b)); i++) {
					if (goLook(b)) { mine(b); for (BlockPos q; (q = alsoInView(which)) != null; ) { Planner.Click k = Planner.line(level, mc.player, q, feet(), mc.player.getEyePosition()); turn(k.yaw(), k.pitch(), 60, .12); aimed(q, 3); if (!(mc.hitResult instanceof BlockHitResult h) || !h.getBlockPos().equals(q)) break; mine(q); if (!level.getBlockState(q).isAir()) break; } } else BlueprintMod.LOG.info("temporary block {} try {}: {}", b.toShortString(), i, lookWhy);
					lower();
				}
				BlockState end = level.getBlockState(b);
				if (!level.hasChunkAt(b) || ours(end)) { all = false; if (which == temporary) problems.add(b.toShortString() + " temporary block still there: " + lookWhy); continue; }
				if (!end.isAir()) problems.add(b.toShortString() + " temporary spot now holds " + name(end) + ": left alone");
				temporary.remove(b); BlueprintMod.saveWork();
			}
			return all;
		}

		void record(BlockPos t, BlockState w, Planner.Click k, BlockHitResult h, double err, double ms, String fail) {
			JsonObject o = new JsonObject(); var p = mc.player; boolean loaded = level.hasChunkAt(t);
			o.addProperty("t", clock.getAsLong()); o.addProperty("pos", t.toShortString()); o.addProperty("intended", w.toString()); o.addProperty("observed", level.getBlockState(t).toString()); o.addProperty("chunkLoaded", loaded);
			o.addProperty("stance", k.stance().toShortString()); o.addProperty("x", p.getX()); o.addProperty("y", p.getY()); o.addProperty("z", p.getZ()); o.addProperty("yaw", p.getYRot()); o.addProperty("pitch", p.getXRot()); o.addProperty("aimErrorDeg", err); o.addProperty("reach", k.reach());
			if (h != null) { o.addProperty("clicked", h.getBlockPos().toShortString()); o.addProperty("face", h.getDirection().toString()); o.addProperty("hit", h.getLocation().toString()); }
			o.addProperty("input", ms > 0 ? "use" : "none"); o.addProperty("ackMs", ms); o.addProperty("inputsSoFar", inputs); o.addProperty("retriesSoFar", retries); o.addProperty("helper", !want.containsKey(t)); o.addProperty("order", want.containsKey(t) ? order(t, want.get(t)) : "temporary: something to click on or stand on");
			if (extra != null) extra.accept(o); if (fail != null) o.addProperty("failure", fail);
			try { Files.createDirectories(log.getParent()); Files.writeString(log, new GsonBuilder().disableHtmlEscaping().create().toJson(o) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
			catch (java.io.IOException e) { BlueprintMod.LOG.warn("placement log", e); }
		}
	}

	static String name(BlockState s) { return s == null ? "?" : s.getBlock().getName().getString(); }
	/** Has the server not answered yet for a click of ours at this block? */
	static boolean pending(ClientLevel level, BlockPos p) { try { return ((Map<?, ?>) VERIFY.get(PREDICT.get(level))).containsKey(p.asLong()); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	private static final Field PREDICT, VERIFY;
	static {
		try {
			PREDICT = ClientLevel.class.getDeclaredField("blockStatePredictionHandler"); PREDICT.setAccessible(true);
			VERIFY = PREDICT.getType().getDeclaredField("serverVerifiedStates"); VERIFY.setAccessible(true);
		} catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}
}
