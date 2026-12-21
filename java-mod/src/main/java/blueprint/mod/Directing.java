package blueprint.mod;

import blueprint.mod.core.Disk;
import blueprint.mod.core.machine.*;
import blueprint.mod.core.machine.sim.Dir;
import blueprint.mod.core.machine.sim.Pos;
import blueprint.mod.core.project.*;
import blueprint.mod.core.project.Director.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import static blueprint.mod.BlueprintMod.printer;

/**
 * The game side of core.project.Director: looks what is there, asks it for the next project, puts that into the queue and starts it, and does the same again when it is over.
 * Only the player's word starts it (the button in the task screen or @plan start). The Stop key and the Pause button hold it like everything else; it never takes more money than the limit given with it.
 */
final class Directing {
	private Directing() {}
	private static final Mind.Local<State> memory = new Mind.Local<>("director.json", Directing::load, Directing::save);
	private static State load(Path f) {
		State s = f == null ? null : Disk.read(f, State.class);
		return s == null ? new State() : s.mend();
	}
	private static void save(State s, Path f) throws IOException {
		if (!s.wants.isEmpty() || !s.shelf.isEmpty()) Disk.write(f, Disk.GSON.toJson(s));
	}
	/** Money and the project at work are written down at once: a crash must not make the limit larger. */
	private static void keep() {
		if (Mind.here == null) return;
		try { save(memory.get(), Mind.here.resolve("director.json")); }
		catch (IOException e) { BlueprintMod.LOG.warn("plan not saved: {}", e.getMessage()); }
	}

	/** Farms count when they stand this near: their chests are looked into and emptied on the way. */
	private static final int NEAR = 96;
	/** Files of the folder that are looked into for one plan, how large they may be, and for how long. The others get their turn with the next plan. */
	private static final int FILES = 40, CELLS = 200_000;
	private static final long BYTES = 4 << 20, READING = 60_000_000_000L;

	/** What the errand worked out. project null: nothing to start, note says why. done: everything stands. */
	private record Answer(Project project, String key, String step, String note, boolean done) {}
	/** The player's word in this session. After a restart or the Stop key the plan is still there, but does nothing before the player goes on. */
	private static boolean live;
	private static boolean thinking;
	private static Answer answer;
	private static Project step;
	private static Object level;
	/** The project whose failure was told already. */
	private static Project told;
	private static String status = "";

	// ---- the player's word ----
	private static String dim(Minecraft mc) { return mc.level.dimension().identifier().toString(); }
	/** There is a plan for this dimension. */
	static boolean on(Minecraft mc) { return mc.level != null && Mind.here != null && memory.get().on && memory.get().dim.equals(dim(mc)); }
	/** A plan for the loaded blueprint; when one is there already, this blueprint is wanted too. money: what it may take of the player's own. Null: it begins, otherwise why not. */
	static String start(Minecraft mc, double money) {
		if (mc.level == null || mc.player == null || Mind.here == null) return "No world";
		if (!(money >= 0) || Double.isInfinite(money)) return "Money: 0 or more";
		Placement pl = BlueprintMod.placement;
		if (pl == null || pl.visible.isEmpty()) return "Load and position a blueprint first";
		if (pl.file == null) return "This blueprint has no file";
		if (BlueprintMod.busy()) return "Something else is running: stop it first";
		State s = memory.get();
		Spot spot = Projects.spot(pl);
		if (!on(mc)) {
			if (!s.project.isEmpty()) Tasks.queue.removeIf(t -> t.project.id.equals(s.project)); // what the plan before left: its money belonged to that plan
			s.begin(spot, money, dim(mc));
			step = told = null;
			Projects.changed();
		}
		else {
			s.want(spot);
			s.limit = money;
		}
		return next(mc);
	}
	/** Goes on after a stop, a restart or a failure. */
	static String next(Minecraft mc) {
		if (!on(mc)) return "There is no plan here: start one";
		State s = memory.get();
		Project p = ours(s);
		if (p != null && p.over()) over(s, p); // it failed, and the player wants it looked at anew
		else if (p != null && !Tasks.running) Tasks.more();
		else if (p == null) s.project = s.key = s.step = "";
		live = true;
		tell(p != null && !p.over() ? "goes on with " + p : "looking what comes next");
		keep();
		return null;
	}
	static void stop(Minecraft mc) {
		if (!on(mc)) return;
		State s = memory.get();
		if (thinking) {
			thinking = false;
			printer.stop("the plan was stopped");
		}
		if (!s.project.isEmpty() && Tasks.running) Tasks.pause();
		s.on = live = false;
		tell("stopped. What was begun is still in the queue");
		keep();
	}
	/** Everything was stopped: nothing new begins by itself. The step at work stays in the queue, and with Run the plan goes on too. */
	static void hold() { live = false; }
	private static void tell(String s) {
		status = s;
		MenuScreen.say(List.of("Plan: " + s));
		CommandInbox.log("plan: " + s);
	}
	/** The plan in words, for the command inbox. */
	static List<String> why(Minecraft mc) {
		if (mc.level == null || Mind.here == null) return List.of("no world");
		State s = memory.get();
		List<String> l = new ArrayList<>();
		l.add(on(mc) ? (live ? "on" : "waits for you") + (s.step.isEmpty() ? "" : ": " + s.step) : "no plan here");
		if (!status.isEmpty()) l.add(status);
		if (!s.wants.isEmpty()) l.add("own money " + Math.round(s.limit) + ", earned " + Math.round(s.earned) + ", spent " + Math.round(s.spent));
		l.addAll(s.lines);
		l.addAll(s.notes);
		return l;
	}
	/** For plugins: they read it, they do not steer it. */
	static blueprint.mod.api.PluginValues.PlanView view(Minecraft mc) {
		boolean on = on(mc);
		State s = Mind.here == null ? new State() : memory.get();
		return new blueprint.mod.api.PluginValues.PlanView(on, on && live, on ? s.step : "", on ? s.lines : List.of(), on ? s.notes : List.of(), status, s.limit, s.earned, s.spent);
	}

	// ---- one step after the other ----
	/** The project of the step at work, also right after it left the queue. */
	private static Project ours(State s) {
		if (s.project.isEmpty()) return null;
		if (step == null || !step.id.equals(s.project)) step = Tasks.queue.stream().map(t -> t.project).filter(p -> p.id.equals(s.project)).findFirst().orElse(null);
		return step;
	}
	/** Every client tick, after the queue of this world was read. */
	static void tick(Minecraft mc) {
		if (mc.level == null || mc.player == null || Mind.here == null) return;
		if (level != mc.level) {
			level = mc.level;
			live = thinking = false;
			answer = null;
			step = told = null;
		}
		if (thinking) {
			if (printer.on()) return;
			thinking = false;
			Answer a = answer;
			answer = null;
			if (a != null && live && on(mc)) take(a);
			else if (a == null) { live = false; tell("not worked out: " + printer.status); }
			return;
		}
		if (!on(mc) || !Projects.same()) return;
		State s = memory.get();
		Project p = ours(s);
		if (p != null) {
			if (!p.over()) {
				if (Tasks.running) live = true;
				else if (Tasks.queue.stream().noneMatch(t -> t.project == p)) {
					s.on = live = false;
					tell("stopped: you took \"" + p + "\" off the queue");
					keep();
				}
				return;
			}
			if (!s.passes(p)) {
				if (told != p) tell("waits: \"" + p + "\" stopped. " + p.trouble() + ". Run tries it again, @plan next plans anew");
				told = p;
				live = false;
				return;
			}
			over(s, p);
		}
		if (!live || !s.project.isEmpty() || BlueprintMod.busy() || mc.gui.screen() != null || !mc.player.isAlive() || !mc.player.onGround()) return;
		thinking = printer.errand(null, Directing::think);
		if (!thinking) { live = false; tell("not started: " + printer.status); }
	}
	private static void over(State s, Project p) {
		s.ended(p);
		if (!p.ok()) Tasks.queue.removeIf(t -> t.project == p);
		step = told = null;
		Projects.changed();
		keep();
	}
	private static void take(Answer a) {
		State s = memory.get();
		if (a.project == null) {
			live = false;
			if (a.done) s.on = false;
			tell(a.note);
			keep();
			return;
		}
		s.project = a.project.id;
		s.key = a.key;
		s.step = a.step;
		step = a.project;
		a.project.created = System.currentTimeMillis();
		Tasks.add(Tasks.Task.of(a.project, 1));
		keep();
		Tasks.more();
		tell(a.step);
	}

	// ---- in the errand: what is there, and what comes next ----
	private static String think(Printer.Job j) {
		j.shopping = j.caring = false;
		j.home = j.feet();
		j.say("plan", "looking what comes next");
		try { answer = work(j); }
		catch (IllegalArgumentException e) { answer = new Answer(null, "", "", "waits: " + e.getMessage(), false); }
		return "plan: " + (answer.project == null ? answer.note : answer.step);
	}
	private static Answer work(Printer.Job j) {
		State s = memory.get();
		Project all = new Project("plan", "", "");
		for (Want w : s.wants) all.spots.add(w.spot); // what is held for these builds is theirs to use
		Map<String, Want> wants = new LinkedHashMap<>();
		Map<String, Placement> at = new LinkedHashMap<>();
		List<Goal> goals = new ArrayList<>();
		Map<String, Integer> stock = Projects.mine(j.mc, all);
		for (Want w : s.wants) {
			Placement pl = Projects.placement(j, w.spot);
			Map<String, Integer> bill = w.built ? Map.of() : Supplies.buckets(Projects.toGet(j, all, w.spot), stock, Tasks.WATER_BUCKETS);
			String id = w.spot.key();
			wants.put(id, w);
			at.put(id, pl);
			goals.add(new Goal(id, w.spot.toString(), bill, Math.min(pl.visible.size(), bill.values().stream().mapToInt(Integer::intValue).sum()), gives(j, pl), w.built, w.tried || !Tasks.tryOut));
		}
		Want first = s.wants.stream().filter(w -> !w.built).findFirst().orElse(s.wants.getFirst());
		BlockPos site = Projects.beside(at.get(first.spot.key()));
		var numbers = new Known(j);
		boolean trade = BlueprintMod.shop.why() == null;
		if (trade) { // the prices are read beside the game
			var here = BlueprintMod.permission.here();
			if (here != null) { Market.past(here.id()); j.until(() -> !Market.reading(), 200); }
		}
		List<Design> library = library(j, s);
		library.removeIf(d -> d.perHour().isEmpty() || s.wants.stream().anyMatch(w -> !w.built && w.spot.file.equals(d.id())));
		Map<String, String> places = new HashMap<>();
		List<FarmAt> farms = farms(s, site, places);
		List<Vein> ores = new ArrayList<>();
		for (Ore o : Ore.values()) ores.add(ore(o));
		var bag = j.bag();
		int food = 0;
		for (ItemStack i : bag) if (!i.isEmpty() && Care.plain(i) && Care.worth(i, 16, 0) > 0) food += i.getCount();
		var facts = new Templates.Facts(Projects.pick(bag), Projects.axe(bag), food, printer.supplies.size(), Tasks.dist(j.feet(), site));
		boolean chest = printer.supplies.stream().anyMatch(c -> Tasks.dist(c, site) <= 48);
		for (int tries = 0; tries < 6; tries++) {
			var here = new Here(facts.pick(), facts.axe(), food, chest, stock, Projects.world(j.mc).balance(), s.room(), Economy.RESERVE, trade, s.done, s.failed);
			Plan plan = Director.plan(goals, here, farms, library, ores, numbers);
			s.lines = new ArrayList<>();
			for (Step x : plan.steps()) s.lines.add((s.lines.size() + 1) + ". " + x.text() + " (" + x.why() + ")");
			s.notes = new ArrayList<>(plan.notes());
			Step n = plan.next();
			if (n == null) {
				var more = Director.suggest(here, farms, library, ores, numbers);
				for (var r : more.subList(0, Math.min(3, more.size()))) s.notes.add("Could be next: " + r.why());
				return new Answer(null, "", "", "everything stands" + (more.isEmpty() ? "" : ". Worth building next: " + more.getFirst().option().id()), true);
			}
			if (!n.blocked().isEmpty()) return new Answer(null, "", "", "waits: " + n.text(), false);
			Project p = project(j, s, n, plan, facts, wants, at, places, at.get(first.spot.key()));
			if (p != null) return new Answer(p, n.key(), n.text(), n.why(), false);
			s.failed.add(n.key()); // no place for this farm: planned again without it
		}
		return new Answer(null, "", "", "waits: no step could be begun", false);
	}
	/** The step as a project of the queue. Null: there is no place for it. */
	private static Project project(Printer.Job j, State s, Step n, Plan plan, Templates.Facts facts, Map<String, Want> wants, Map<String, Placement> at, Map<String, String> places, Placement goal) {
		String id = Projects.id();
		Want w = wants.get(n.what());
		long now = System.currentTimeMillis(), until = now + (long) (n.seconds() * 1000);
		return switch (n.kind()) {
			case WORKSITE -> Templates.worksite(id, facts, Projects.text(Projects.beside(at.get(n.what()))), null);
			case FUND -> {
				int cut = n.what().lastIndexOf('/');
				if (cut >= 0) { String farm = n.what().substring(0, cut); yield Templates.collect(id, farm, places.get(farm), now, until, List.of(), n.what().substring(cut + 1), n.amount()); }
				Vein o = ore(Ore.valueOf(n.what().toUpperCase(Locale.ROOT)));
				yield Templates.fund(id, facts, o.ore(), n.amount(), o.drop(), o.product(), o.pick(), null, 0);
			}
			case FEEDER -> {
				Spot spot = place(j, s, n.what(), at, goal);
				if (spot == null) { j.say("plan", "no free place for the farm " + n.name()); yield null; }
				Project p = Templates.build(id, facts, spot, "Farm " + n.name());
				p.budget = Math.min(s.room(), Math.ceil(n.cost() * 1.1));
				yield p;
			}
			case COLLECT -> Templates.collect(id, n.name(), places.get(n.what()), now, until, Supplies.works(new Supplies.Plan(Map.of(), Map.of(), plan.rest(), Map.of()), Projects::pace), "", 0);
			case BUILD -> {
				Project p = Templates.build(id, facts, w.spot, "Build " + n.name());
				p.budget = s.room();
				yield p;
			}
			case TRYOUT -> Templates.look(id, w.spot, "COMMISSION");
		};
	}
	private static Vein ore(Ore o) {
		Item product = o.drop;
		for (var e : Tasks.raw.entrySet()) if (e.getValue() == o.drop) product = e.getKey();
		int pick = switch (o) { case COAL -> 1; case IRON, COPPER, LAPIS -> 2; default -> 3; };
		return new Vein(o.key(), BlueprintAccounting.id(o.drop), BlueprintAccounting.id(product), pick);
	}
	/** Recipes, times and prices, each asked for once in a plan. */
	private static final class Known implements Numbers {
		private final Printer.Job j;
		private final Supplies.Book book;
		private final Map<String, Optional<Supplies.Recipe>> recipes = new HashMap<>();
		private final Map<String, Double> prices = new HashMap<>();
		Known(Printer.Job j) {
			this.j = j;
			book = Projects.book(j);
		}
		@Override public Supplies.Recipe of(String item) {
			var r = recipes.get(item);
			if (r == null) {
				j.breathe();
				recipes.put(item, r = Optional.ofNullable(book.of(item)));
			}
			return r.orElse(null);
		}
		@Override public double seconds(Supplies.Way way, String item, int n) { return Projects.pace(way, item, n); }
		@Override public double price(String item) {
			return prices.computeIfAbsent(item, k -> { double v = Projects.price(k); return v > 0 ? v : Double.NaN; });
		}
		@Override public double chance(String item, double each, int n) { return Mind.demand.chance(item, each, n, 3); }
		@Override public double build(int blocks) { return ApiBlueprint.seconds(blocks); }
	}

	// ---- farms ----
	/** What a blueprint gives in an hour by itself: what one like it was measured to give, otherwise the most its plants can give. Empty when nothing in it is collected. */
	private static Map<String, Double> gives(Printer.Job j, Placement pl) {
		Map<String, Double> m = new TreeMap<>();
		if (pl.world.size() > CELLS || !"COMMISSION".equals(Commission.kind(pl, j::breathe))) return m;
		Yield.perHour(Machines.of(pl, j::breathe)).forEach((k, v) -> m.put("minecraft:" + k, v));
		for (Measured.Entry e : Commission.book().all()) if (e.farm.startsWith(pl.bp.name + "@") && !e.item.isEmpty() && e.perHour > 0) m.put(e.item, e.perHour);
		return m;
	}
	/** The farms near the site whose chests are marked, with the place beside each: the ones built for this plan, and all that were measured. */
	private static List<FarmAt> farms(State s, BlockPos site, Map<String, String> places) {
		List<FarmAt> l = new ArrayList<>();
		Set<String> had = new HashSet<>();
		for (Stand f : s.farms) {
			String key = f.name + "@" + f.spot.origin.replace(' ', ',');
			had.add(key);
			Measured.Entry e = Commission.book().get(key);
			if (e != null && (e.verdict.equals("NOTHING") || e.verdict.equals("NOT_BUILT")) || !near(f.spot.origin, site)) continue;
			boolean seen = e != null && e.perHour > 0 && !e.item.isEmpty();
			l.add(new FarmAt(f.id, f.name, seen ? Map.of(e.item, e.perHour) : f.perHour, seen));
			places.put(f.id, f.place);
		}
		for (Measured.Entry e : Commission.book().all()) {
			int cut = e.farm.lastIndexOf('@');
			if (cut < 0 || had.contains(e.farm) || !(e.perHour > 0) || e.item.isEmpty() || e.room <= 0 || e.farm.indexOf('/') >= 0) continue; // room: its chests are marked and were looked into
			String place = e.farm.substring(cut + 1).replace(',', ' ');
			if (!near(place, site)) continue;
			l.add(new FarmAt(e.farm, e.farm.substring(0, cut), Map.of(e.item, e.perHour), true));
			places.put(e.farm, place);
		}
		return l;
	}
	private static boolean near(String place, BlockPos site) {
		BlockPos p = Projects.pos(place);
		return p != null && Tasks.dist(p, site) <= NEAR;
	}
	/** After the build of a farm for the plan: it is written down, and the chests that its hoppers fill are marked, so that it can be watched and emptied like every other. In the job. */
	static void built(Printer.Job j, Project p, Placement pl) {
		State s = memory.get();
		if (!s.on || !p.id.equals(s.project)) return;
		if (!"COMMISSION".equals(Commission.kind(pl, j::breathe))) return;
		Stand f = new Stand();
		f.spot = Projects.spot(pl);
		s.farms.removeIf(x -> x.spot.key().equals(f.spot.key()));
		f.id = f.spot.file;
		f.name = pl.bp.name;
		f.place = Projects.text(Projects.beside(pl));
		f.perHour = gives(j, pl); // may be empty: then only measuring tells
		s.farms.add(f);
		Grid g = Machines.of(pl, j::breathe);
		List<Pos> hoppers = g.all(b -> b.shortName().equals("hopper"));
		Set<Pos> drains = new HashSet<>(hoppers);
		for (Pos h : hoppers) {
			String to = g.at(h).get("facing");
			if (to == null) continue;
			Pos c = h.offset(Dir.byId(to));
			BlockPos b = Machines.pos(c);
			if (drains.contains(c.down()) || !j.level.hasChunkAt(b) || !Supply.chest(j.level.getBlockState(b))) continue; // only where things end up
			j.later(() -> { if (Supply.marked(j.mc, printer.supplies, b) == null) { printer.supplies.add(b); BlueprintMod.saveWork(); } });
		}
		j.tick();
	}
	/** Null: it cannot be read. Beside the game: a large file takes a while. */
	private static Placement read(Printer.Job j, Path f, BlockPos origin) {
		var wait = CompletableFuture.supplyAsync(() -> {
			try { return new Placement(Formats.read(f), f, origin); }
			catch (Exception e) { return null; }
		});
		while (!wait.isDone()) j.tick();
		return wait.join();
	}
	/** The blueprints of the folder, each looked into once. */
	private static List<Design> library(Printer.Job j, State s) {
		Map<String, Design> now = new TreeMap<>();
		long until = System.nanoTime() + READING;
		int read = 0, left = 0;
		for (Path f : BlueprintMod.files()) {
			String key, name = f.getFileName().toString();
			long size;
			try { size = Files.size(f); key = name + "|" + size + "|" + Files.getLastModifiedTime(f).toMillis(); }
			catch (IOException e) { continue; }
			Design had = s.shelf.get(key);
			if (had == null) {
				if (size > BYTES) continue;
				if (read >= FILES || System.nanoTime() - until > 0) { left++; continue; }
				read++;
				had = design(j, f, name);
			}
			now.put(key, had);
		}
		s.shelf = now;
		if (left > 0) j.say("plan", left + " blueprints are looked into next time");
		return new ArrayList<>(now.values());
	}
	private static Design design(Printer.Job j, Path f, String name) {
		Placement pl = read(j, f, BlockPos.ZERO);
		if (pl == null || pl.world.size() > CELLS) return new Design(name, name, Map.of(), 0, Map.of());
		Map<Item, Integer> m = new LinkedHashMap<>();
		int n = 0;
		for (var b : pl.world.values()) {
			if ((++n & 1023) == 0) j.breathe();
			Tally.count(m, Blocks.AIR.defaultBlockState(), b);
		}
		Map<String, Integer> bill = new LinkedHashMap<>();
		m.forEach((i, c) -> bill.put(BlueprintAccounting.id(i), c));
		return new Design(name, pl.bp.name, Supplies.buckets(bill, Map.of(), Tasks.WATER_BUCKETS), pl.world.size(), gives(j, pl));
	}
	/** The best free place for a farm round the first build, clear of everything that is wanted or was built for this plan. Null: none. */
	private static Spot place(Printer.Job j, State s, String file, Map<String, Placement> at, Placement goal) {
		List<int[]> taken = new ArrayList<>();
		at.values().forEach(p -> taken.add(box(p, 2)));
		int[] g = box(goal, 4);
		Placement p = read(j, BlueprintMod.dir.resolve(file), new BlockPos(g[1], goal.minY, g[2]));
		if (p == null) return null;
		for (Stand f : s.farms) {
			try { taken.add(box(Projects.placement(j, f.spot), 2)); }
			catch (IllegalArgumentException e) { j.say("plan", e.getMessage()); } // its file is gone: the look at the ground still sees what stands there
		}
		for (Plot.Option o : Plot.options(j, p, 48, 24)) {
			if (!o.warning().isEmpty()) continue;
			p.origin = o.origin();
			p.rotation = o.rotation();
			p.mirror = o.mirror();
			p.update();
			int[] b = box(p, 0);
			if (taken.stream().noneMatch(t -> b[0] <= t[1] && b[1] >= t[0] && b[2] <= t[3] && b[3] >= t[2])) return Projects.spot(p);
			j.breathe();
		}
		return null;
	}
	/** x from, x to, z from, z to, with so many blocks round it. */
	private static int[] box(Placement p, int more) {
		int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = x0, z1 = x1;
		for (BlockPos b : p.world.keySet()) {
			x0 = Math.min(x0, b.getX());
			x1 = Math.max(x1, b.getX());
			z0 = Math.min(z0, b.getZ());
			z1 = Math.max(z1, b.getZ());
		}
		return new int[]{x0 - more, x1 + more, z0 - more, z1 + more};
	}
}
