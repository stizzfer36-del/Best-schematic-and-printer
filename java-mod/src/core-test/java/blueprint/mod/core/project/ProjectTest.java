package blueprint.mod.core.project;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.project.Chooser.Night;
import blueprint.mod.core.project.Supplies.*;
import blueprint.mod.core.project.Work.State;
import java.nio.file.*;
import java.util.*;

public final class ProjectTest {
	/** A world made of numbers. */
	static final class Fake implements World {
		long at = 1_000_000;
		boolean dark;
		Map<String, Integer> stock = new HashMap<>();
		Map<String, Boolean> ripe = new HashMap<>();
		double balance = Double.NaN;
		Cell feet = new Cell(0, 64, 0);
		public long at() { return at; }
		public boolean dark() { return dark; }
		public Cell feet() { return feet; }
		public int stock(Project p, String i) { return stock.getOrDefault(i, 0); }
		public Boolean ripe(String a) { return ripe.get(a); }
		public double balance() { return balance; }
	}
	static Project plain(String kind, String what, int n) { return Project.single(kind + what, new Work("job", kind, what, n).gives(what, n)); }
	static Recipe craft(int yield, Object... per) {
		Map<String, Integer> m = new LinkedHashMap<>();
		for (int i = 0; i < per.length; i += 2) m.put((String) per[i], (Integer) per[i + 1]);
		return new Recipe(Way.CRAFT, yield, m);
	}
	static final Map<String, Recipe> BOOK = new HashMap<>();
	static {
		BOOK.put("cobble", new Recipe(Way.GATHER, 1, Map.of()));
		BOOK.put("log", new Recipe(Way.GATHER, 1, Map.of()));
		BOOK.put("dust", new Recipe(Way.MINE, 1, Map.of()));
		BOOK.put("stone", new Recipe(Way.SMELT, 1, Map.of("cobble", 1)));
		BOOK.put("planks", craft(4, "log", 1));
		BOOK.put("stick", craft(4, "planks", 2));
		BOOK.put("torch", craft(1, "dust", 1, "stick", 1));
		BOOK.put("repeater", craft(1, "stone", 3, "torch", 2, "dust", 1));
		BOOK.put("ingot", craft(9, "block", 1));
		BOOK.put("block", craft(1, "ingot", 9));
	}

	public static void main(String[] a) throws Exception {
		order();
		deaths();
		waiting();
		ends();
		night();
		supplies();
		split();
		templates();
		saved();
		money();
		sales();
		done(ProjectTest.class);
	}

	static void order() {
		Fake g = new Fake();
		Project one = plain("CRAFT", "x", 1), two = plain("GATHER", "log", 1);
		same(one, Chooser.choose(List.of(one, two), g, Night.SHELTER).project(), "the queue's order counts");
		Project p = new Project("p", "", "p");
		p.add("last", "BUILD", "", 0).after("b");
		p.add("a", "CRAFT", "", 0);
		p.add("b", "CRAFT", "", 0);
		same("b", Chooser.choose(List.of(p), g, Night.SHELTER).work().id, "what others wait for comes first");
		// nothing is passed over for ever
		Project q = new Project("q", "", "q");
		q.add("far", "CRAFT", "", 0).at("100000 64 0").seconds(1e6);
		int turns = 0;
		for (int i = 0; ; i++) {
			q.add("n" + i, "CRAFT", "", 0);
			Work w = Chooser.choose(List.of(q), g, Night.SHELTER).work();
			q.done(w, "", g.at);
			turns++;
			if (w.id.equals("far")) break;
			that(i < 100, "the far job gets its turn");
		}
		that(turns > 1, "near ones first");
	}

	static void waiting() {
		Fake g = new Fake();
		Project smelt = plain("SMELT", "stone", 64), craft = plain("CRAFT", "stairs", 4), gather = plain("GATHER", "log", 8), build = plain("BUILD", "house", 0);
		craft.works.getFirst().needs.put("stone", 6);
		g.stock.put("stone", 10);
		Work s = smelt.works.getFirst();
		List<Project> queue = List.of(smelt, craft, build, gather);
		that(Chooser.meanwhile(queue, smelt, s, g, Night.SHELTER), "wood can be cut while the furnace burns");
		same(State.TODO, s.state, "only asked, nothing changed");
		that(!Chooser.meanwhile(List.of(smelt, craft, build), smelt, s, g, Night.SHELTER), "stairs need the stone, and a build never goes ahead");
		smelt.begin(s, g.at);
		smelt.waits(s, Wait.time(g.at + 640_000, "the furnace"), g.at);
		same(gather, Chooser.choose(queue, g, Night.SHELTER).project(), "the free job goes ahead");
		gather.done(gather.works.getFirst(), "", g.at);
		var c = Chooser.choose(queue, g, Night.SHELTER);
		same(null, c.work(), "then it waits");
		that(c.waits().contains("the furnace") && c.waits().contains("11 min"), "and says for what: " + c.waits());
		same(g.at + 640_000, c.wake(), "until then");
		g.at += 640_000;
		same(smelt, Chooser.choose(queue, g, Night.SHELTER).project(), "back at the furnace");
		Project more = plain("SMELT", "glass", 8);
		that(!Chooser.meanwhile(List.of(smelt, more), smelt, s, g, Night.SHELTER), "a second load is nothing to do meanwhile");
		s.phase = 1;
		smelt.waits(s, Wait.time(g.at + 100_000, "the furnace"), g.at);
		same(null, Chooser.choose(List.of(smelt, more), g, Night.SHELTER).work(), "one furnace: the second load waits for the first");
		smelt.done(s, "", g.at);
		same(more, Chooser.choose(List.of(smelt, more), g, Night.SHELTER).project(), "then it goes in");
		// crops: seen from near, guessed from far
		Work crop = new Work("c", "HARVEST", "wheat", 9);
		Project farm = Project.single("f", crop);
		farm.waits(crop, Wait.of(Wait.Type.RIPE, "0 64 0/3 64 3", 0, g.at + 60_000, g.at + 600_000, "the wheat"), g.at);
		same(null, Chooser.choose(List.of(farm), g, Night.SHELTER).work(), "too far to see and too early");
		g.ripe.put("0 64 0/3 64 3", true);
		same(crop, Chooser.choose(List.of(farm), g, Night.SHELTER).work(), "seen to be ripe");
		g.ripe.put("0 64 0/3 64 3", false);
		g.at += 700_000;
		var late = Chooser.choose(List.of(farm), g, Night.SHELTER);
		same("the wheat took too long", late.dead().getFirst().why(), "no waiting for ever");
		g.ripe.clear();
		same(crop, Chooser.choose(List.of(farm), g, Night.SHELTER).work(), "not to be seen: go and look");
		Work parcel = new Work("d", "STORE", "", 0);
		Project post = Project.single("d", parcel);
		post.waits(parcel, Wait.of(Wait.Type.HAVE, "slime", 5, 0, 0, "the delivery"), g.at);
		same(null, Chooser.choose(List.of(post), g, Night.SHELTER).work(), "not there yet");
		g.stock.put("slime", 5);
		same(parcel, Chooser.choose(List.of(post), g, Night.SHELTER).work(), "delivered");
	}

	static void ends() {
		Fake g = new Fake();
		Project p = new Project("p", "", "p");
		Work x = p.add("x", "GATHER", "log", 4), y = p.add("y", "CRAFT", "planks", 4).after("x"), z = p.add("z", "FOOD", "", 4).optional().most(1);
		p.add("w", "CRAFT", "", 0).ended("z");
		for (int i = 0; i < 100 && !p.over(); i++) {
			var c = Chooser.choose(List.of(p), g, Night.SHELTER);
			c.dead().forEach(d -> p.give(d.work(), d.why(), g.at));
			if (c.work() == null) continue;
			p.begin(c.work(), g.at);
			if (c.work().id.equals("w")) p.done(c.work(), "", g.at); else p.failed(c.work(), "no trees here", g.at);
		}
		that(p.over() && !p.ok(), "it ends");
		same(3, x.tries, "after three tries");
		same(State.FAILED, y.state, "what depends on it cannot be done");
		same(State.SKIPPED, z.state, "an extra is left out");
		same(State.DONE, p.get("w").state, "and what came after it goes on");
		same("GATHER log 4: no trees here", p.trouble(), "the first cause is told");
		p.retry();
		that(!p.over() && x.tries == 0 && y.state == State.TODO, "Run gives all tries back");
		// jobs that wait for each other
		Project r = new Project("r", "", "r");
		r.add("a", "CRAFT", "", 0).after("b");
		r.add("b", "CRAFT", "", 0).after("a");
		that(!r.problems().isEmpty(), "a circle is seen");
		same(2, Chooser.choose(List.of(r), g, Night.SHELTER).dead().size(), "and ends");
		// a missing thing: from another job, or from nobody
		Project s = new Project("s", "", "s");
		s.add("make", "CRAFT", "rail", 1).needs(Map.of("gold", 6));
		s.add("mine", "MINE", "gold", 6).gives("gold", 6);
		same("mine", Chooser.choose(List.of(s), g, Night.SHELTER).work().id, "the maker first");
		s.give(s.get("mine"), "no gold", g.at);
		same("short of 6 gold", Chooser.choose(List.of(s), g, Night.SHELTER).dead().getFirst().why(), "said plainly");
		x.state = State.RUNNING;
		p.stopped(x);
		same(0, x.tries, "the Stop key uses up no try");
		// what went wrong a moment ago is not what is ready to be fetched
		Project u = new Project("u", "", "u");
		Work bad = u.add("bad", "GATHER", "log", 4), other = u.add("other", "GATHER", "sand", 4);
		u.begin(bad, g.at); u.failed(bad, "no trees here", g.at); u.waits(bad, Wait.time(g.at, "another try"), g.at);
		same(other, Chooser.choose(List.of(u), g, Night.SHELTER).work(), "after a failure the other job comes first");
		u.done(other, "", g.at);
		same(bad, Chooser.choose(List.of(u), g, Night.SHELTER).work(), "and then it is tried again");
	}

	static void night() {
		Fake g = new Fake();
		g.dark = true;
		Project p = new Project("p", "", "p");
		p.add("out", "GATHER", "log", 4).outside();
		p.add("in", "CRAFT", "", 0);
		same("in", Chooser.choose(List.of(p), g, Night.SHELTER).work().id, "indoors at night");
		same("in", Chooser.choose(List.of(p), g, Night.WAIT).work().id, "the same");
		p.done(p.get("in"), "", 0);
		same("out", Chooser.choose(List.of(p), g, Night.SHELTER).work().id, "nothing else to do: outside then");
		var c = Chooser.choose(List.of(p), g, Night.WAIT);
		that(c.work() == null && c.waits().contains("morning"), "or it waits for the day");
		g.dark = false;
		same("out", Chooser.choose(List.of(p), g, Night.WAIT).work().id, "day");
	}

	static void supplies() {
		Plan p = Supplies.plan(Map.of("repeater", 4, "stone", 10), new HashMap<>(Map.of("stone", 12, "torch", 3, "planks", 1)), BOOK::get);
		same(Map.of("stone", 10), p.have(), "the bill's own stone is set aside");
		same(4, p.missing(), "four repeaters");
		Map<String, Make> m = new HashMap<>();
		List<String> order = new ArrayList<>();
		p.makes().forEach(x -> { m.put(x.item(), x); order.add(x.item()); });
		same(10, m.get("stone").amount(), "12 needed, 2 left over");
		same(5, m.get("torch").amount(), "8 needed, 3 there");
		same(9, m.get("dust").amount(), "4 for the repeaters, 5 for the torches");
		same(8, m.get("stick").amount(), "whole crafts");
		same(4, m.get("planks").amount(), "one log does");
		that(order.indexOf("log") < order.indexOf("planks") && order.indexOf("planks") < order.indexOf("stick") && order.indexOf("torch") < order.indexOf("repeater") && order.indexOf("cobble") < order.indexOf("stone"), "parts first: " + order);
		that(p.shortage().isEmpty(), "all of it can be made");
		Plan s = Supplies.plan(Map.of("slime", 3, "block", 2), Map.of("ingot", 5), BOOK::get);
		same(3, s.shortage().get("slime"), "nobody makes slime");
		same(Map.of("slime", 3, "ingot", 13), s.shortage(), "13 more ingots for two blocks, and no blocks to open for them");
		same(List.of("block"), s.makes().stream().map(Make::item).toList(), "so only blocks are made");
		s = Supplies.plan(Map.of("ingot", 20), Map.of("block", 1), BOOK::get);
		same(Map.of("ingot", 11), s.shortage(), "one block opened, the rest counted once");
		same(9, s.makes().getFirst().amount(), "nine from the block");
		s = Supplies.plan(Map.of("ingot", 20), Map.of("block", 5), BOOK::get);
		that(s.shortage().isEmpty() && s.makes().size() == 1 && s.makes().getFirst().uses().get("block") == 3, "three of five blocks: " + s);
		// several jobs of one craft ask for no more than the whole craft takes
		s = Supplies.plan(Map.of("torch", 1000, "planks", 1001), Map.of(), BOOK::get);
		List<Work> many = Supplies.works(s, (way, i, n) -> n);
		for (Make x : s.makes()) for (var u : x.uses().entrySet()) same(u.getValue(), many.stream().filter(w -> w.what.equals(x.item())).mapToInt(w -> w.needs.getOrDefault(u.getKey(), 0)).sum(), u.getKey() + " for " + x.item());
		for (Work w : many) if (w.what.equals("planks") && w != many.stream().filter(v -> v.what.equals("planks")).reduce((v, z) -> z).orElseThrow()) same(0, w.amount % 4, "whole crafts");
		List<Work> w = Supplies.works(p, (way, i, n) -> n);
		Work rep = w.getLast();
		same("repeater", rep.what, "the last job");
		same(12, rep.needs.get("stone"), "with what it takes");
		same(3, rep.ended.size(), "after its parts");
		same(4, Supplies.works(Supplies.plan(Map.of("cobble", 2000), Map.of(), BOOK::get), (way, i, n) -> n).size(), "in batches");
		same(Map.of("minecraft:bucket", 2, "x", 1), Supplies.buckets(Map.of("minecraft:water_bucket", 40, "x", 1), Map.of(), 2), "two buckets, however often they are filled");
		same(Map.of("minecraft:bucket", 1), Supplies.buckets(Map.of("minecraft:water_bucket", 40), Map.of("minecraft:water_bucket", 1), 2), "a full one counts");
		var lack = Supplies.share(List.of(Map.of("dirt", 10, "hoe", 1), Map.of("dirt", 10, "hoe", 1)), Map.of("dirt", 15, "hoe", 1), Set.of("hoe"));
		same(List.of(Map.of(), Map.of("dirt", 5)), lack, "the first build is served first, the hoe serves both");
		same(Map.of("dirt", 20, "hoe", 1), Supplies.merge(List.of(Map.of("dirt", 10, "hoe", 1), Map.of("dirt", 10, "hoe", 1)), Set.of("hoe")), "one bill");
		Map<String, Integer> bill = new LinkedHashMap<>();
		bill.put("a", 100);
		bill.put("b", 10);
		bill.put("c", 1);
		same(Map.of("a", 100, "b", 10), Supplies.fit(bill, 3, i -> 64), "what three slots hold");
	}

	static void split() {
		Fake g = new Fake();
		Project p = new Project("p", "", "p");
		Work stage = p.add("stage", "STAGE", "0", 0).recheck(), build = p.add("build", "BUILD", "0", 0).after("stage");
		List<Work> jobs = Supplies.works(Supplies.plan(Map.of("torch", 4), Map.of(), BOOK::get), (way, i, n) -> n);
		that(p.split(stage, jobs), "split");
		same(jobs.size() + 2, p.works.size(), "the parts are in");
		that(p.problems().isEmpty(), "and hang together: " + p.problems());
		int n = 0;
		while (!p.over() && n++ < 50) {
			var c = Chooser.choose(List.of(p), g, Night.SHELTER);
			that(c.dead().isEmpty(), "nothing is hopeless: " + c.dead());
			Work w = c.work();
			that(w != build || stage.state == State.DONE, "the build waits for its supplies");
			p.begin(w, g.at);
			w.gives.forEach((k, v) -> g.stock.merge(k, v, Integer::sum));
			p.done(w, "", g.at);
		}
		that(p.ok(), "all done");
		// stopped while the furnace burns: its load is fetched before the rest is planned again
		Project hot = new Project("h", "", "h");
		Work st = hot.add("stage", "STAGE", "0", 0).recheck();
		hot.add("build", "BUILD", "0", 0).after("stage");
		hot.split(st, Supplies.works(Supplies.plan(Map.of("repeater", 1), Map.of(), BOOK::get), (way, i, k) -> k));
		Work oven = hot.works.stream().filter(w -> w.kind.equals("SMELT")).findFirst().orElseThrow();
		oven.phase = 1;
		oven.place = "3 64 3";
		hot.waits(oven, Wait.time(g.at + 5000, "the furnace"), g.at);
		hot.resume();
		that(hot.works.contains(oven) && hot.works.size() == 3 && hot.problems().isEmpty(), "only the loaded furnace stays: " + hot.works);
		g.at += 6000;
		same(oven, Chooser.choose(List.of(hot), g, Night.SHELTER).work(), "it is emptied");
		hot.done(oven, "", g.at);
		same(st, Chooser.choose(List.of(hot), g, Night.SHELTER).work(), "then the supplies are counted");
		that(hot.split(st, List.of(new Work("0", "CRAFT", "x", 1))) && hot.problems().isEmpty() && !hot.works.contains(oven), "and planned under new names");
		// a restart in the middle: planned again from what is there
		build.state = State.TODO;
		p.resume();
		same(State.TODO, stage.state, "supplies are looked at again while a build needs them");
		same(2, p.works.size(), "the old parts are gone");
		build.state = State.DONE;
		stage.state = State.DONE;
		p.resume();
		same(State.DONE, stage.state, "but not when nothing needs them");
		build.state = State.TODO;
		p.again(build, "STAGE");
		same(State.TODO, stage.state, "a build that ran short has its supplies looked at again");
		for (int i = 0; i < Project.SPLITS; i++) that(p.split(stage, List.of(new Work("0", "CRAFT", "x", 1))), "split " + i);
		that(!p.split(stage, List.of()), "not for ever");
	}

	static Spot spot(String n) {
		Spot s = new Spot();
		s.file = n + ".litematic";
		s.name = n;
		s.origin = "10 64 10";
		return s;
	}
	/** Works the project through with everything going well; the kinds in the order they came. */
	static List<String> run(Project p, Fake g) {
		that(p.problems().isEmpty(), p + " hangs together: " + p.problems());
		List<String> l = new ArrayList<>();
		for (int i = 0; i < 200 && !p.over(); i++) {
			var c = Chooser.choose(List.of(p), g, Night.SHELTER);
			that(c.dead().isEmpty(), "nothing is hopeless in " + p + ": " + c.dead());
			if (c.work() == null) {
				g.at = Math.max(g.at + 1000, c.wake());
				continue;
			}
			Work w = c.work();
			if (w.kind.equals("HARVEST") && w.phase == 0) {
				w.phase = 1;
				p.waits(w, Wait.of(Wait.Type.RIPE, w.place, 0, g.at + 1_800_000, 0, "the wheat"), g.at);
				l.add("(growing)");
				continue;
			}
			l.add(w.id);
			w.gives.forEach((k, v) -> g.stock.merge(k, v, Integer::sum));
			g.at += 600_000;
			p.done(w, "", g.at);
		}
		that(p.ok(), p + " is done");
		return l;
	}
	static void templates() {
		var bare = new Templates.Facts(0, false, 0, 0, 90);
		var rich = new Templates.Facts(4, true, 20, 2, 3);
		List<String> l = run(Templates.worksite("1", bare, "90 64 0", spot("house")), new Fake());
		same("equip", l.getFirst(), "tools first");
		that(l.indexOf("travel") < l.indexOf("station") && l.indexOf("station") < l.indexOf("stage0") && l.contains("food") && l.contains("chest"), "then the way, the chest, the supplies: " + l);
		l = run(Templates.worksite("1", rich, "3 64 0", null), new Fake());
		same(List.of("station", "store"), l, "what is there is left out");
		l = run(Templates.farm("2", rich, spot("field"), "0 64 0/8 64 8", 80, List.of(spot("a"), spot("b")), 1800), new Fake());
		same("sow", l.getFirst(), "the field first");
		same("(growing)", l.get(1), "it is left to grow");
		that(l.indexOf("build1") < l.indexOf("harvest") && l.indexOf("build1") < l.indexOf("build2") && l.indexOf("harvest") < l.indexOf("bread"), "building goes on meanwhile: " + l);
		List<String> slabs = Templates.slabs(new Cell(0, 60, 0), new Cell(15, 75, 15), 30, true);
		same(3, slabs.size(), "16 x 16 x 16 in slabs of six");
		same("0 70 0/15 75 15", slabs.getFirst(), "from the top");
		same("0 60 0/15 63 15", slabs.getLast(), "to the bottom");
		same(1, Templates.slabs(new Cell(0, 60, 0), new Cell(15, 75, 15), 30, false).size(), "in one piece when nothing can be put away");
		l = run(Templates.rebuild("3", rich, slabs, List.of(Map.of("dirt", 900), Map.of("cobble", 900), Map.of()), List.of(1500, 1500, 1000), spot("house")), new Fake());
		Project dug = Templates.rebuild("3", rich, slabs, List.of(Map.of(), Map.of(), Map.of()), List.of(1, 1, 1), spot("house"));
		dug.works.forEach(w -> w.state = State.DONE);
		dug.get("build0").state = State.RUNNING;
		dug.resume();
		same(State.DONE, dug.get("dig0").state, "a restart never digs where the build may stand already");
		same(State.TODO, dug.get("stage0").state, "but counts the supplies again");
		same(List.of("dig0", "store0", "dig1", "store1", "dig2", "store2", "stage0", "build0"), l, "dig, put away, count, build");
		l = run(Templates.fund("4", rich, "iron", 64, "raw_iron", "iron_ingot", 2, spot("house"), 5000), new Fake());
		same(List.of("mine", "smelt", "sell", "stage0", "build0"), l, "mine, smelt, sell, buy and build");
		l = run(Templates.restore("5", spot("house"), false), new Fake());
		same(List.of("look", "stage0", "build0", "proof"), l, "compare, get, put in, compare");
		Project whole = Templates.restore("5", spot("house"), true);
		that(whole.get("build0").repair && whole.works.stream().allMatch(w -> w.extras), "extra blocks go only when asked for, and then the comparison counts them");
		that(Templates.restore("5", spot("house"), false).works.stream().noneMatch(w -> w.extras), "off by itself");
		tryOut();
		same(List.of(0, 1), Templates.spots(Templates.supplies("6", List.of(spot("a"), spot("b"))).works.getFirst()), "two on one bill");
	}

	/** A farm that is built is tried out, once, and the rest of the project does not wait for the answer. */
	static void tryOut() {
		Project p = Templates.farm("7", new Templates.Facts(4, true, 20, 2, 3), spot("field"), "0 64 0/8 64 8", 80, List.of(spot("cane"), spot("b")), 1800);
		Work build = p.get("build1");
		Templates.tryOut(p, build, "COMMISSION");
		Templates.tryOut(p, build, "COMMISSION");
		same(1L, p.works.stream().filter(w -> w.kind.equals("COMMISSION")).count(), "once for each build");
		Work look = p.get("try-build1");
		same(List.of(1), Templates.spots(look), "the same blueprint");
		same(Set.of(), p.behind(look), "nothing waits for it");
		that(p.problems().isEmpty(), "" + p.problems());
		for (Work w : p.works) if (w != look) w.state = State.DONE;
		p.done(look, "works, 900 per hour", 5);
		same("works, 900 per hour", p.found(), "what it said is kept for the player");
		p.give(look, "built right but gives nothing, first suspect: the lever", 6);
		that(p.over() && !p.ok() && p.trouble().contains("the lever"), "a farm that gives nothing stays on the queue with what is missing: " + p.trouble());
		same("", p.found(), "and is no result");
		same(List.of("try0"), run(Templates.look("8", spot("cane"), "PARTS"), new Fake()), "a farm that stands already");
		same(List.of("stage0", "build0"), run(Templates.module("9", new Templates.Facts(4, true, 20, 2, 3), spot("cane")), new Fake()), "one more of it");
	}

	static void saved() throws Exception {
		Path f = Files.createTempDirectory("q").resolve("queue.json");
		Saved s = new Saved();
		Saved.Entry e = new Saved.Entry();
		e.kind = "PROJECT";
		e.project = Templates.farm("2", new Templates.Facts(4, true, 20, 2, 3), spot("field"), "0 64 0/8 64 8", 80, List.of(spot("a")), 1800);
		Work cut = e.project.get("harvest"), sow = e.project.get("sow");
		sow.state = State.DONE;
		e.project.waits(cut, Wait.of(Wait.Type.RIPE, cut.place, 0, 5, 9, "the wheat"), 1);
		e.project.get("stage1").state = State.RUNNING;
		s.queue.add(e);
		s.radius = 40;
		s.tryOut = false;
		e.project.bills.put("house@0 64 0/NONE/NONE", new LinkedHashMap<>(Map.of("stone", 7)));
		s.write(f);
		Saved r = Saved.read(f);
		same(40, r.radius, "settings");
		that(!r.tryOut, "that one too");
		same(Map.of("stone", 7), r.queue.getFirst().project.bills.get("house@0 64 0/NONE/NONE"), "what a far building still took");
		Project p = r.queue.getFirst().project;
		same(State.WAITING, p.get("harvest").state, "it still waits");
		same(9L, p.get("harvest").wait.latest, "for the same thing");
		same(State.TODO, p.get("stage1").state, "what ran starts again");
		same("a.litematic", p.spots.get(1).file, "with its blueprints");
		Files.writeString(f, "{\"queue\":[{\"kind\":\"GATHER\",\"item\":\"minecraft:dirt\",\"amount\":99999},{},null,{\"kind\":\"PROJECT\",\"project\":{\"works\":[{\"id\":\"a\",\"after\":[\"gone\"]}]}},{\"kind\":\"PROJECT\",\"project\":{\"works\":[{\"id\":\"a\",\"kind\":\"CRAFT\",\"state\":\"WAITING\"}]}}]}");
		r = Saved.read(f);
		same(2, r.queue.size(), "an older file with holes in it");
		same(3, r.lost, "what is broken is left out and counted");
		that(r.tryOut, "what an older file does not say is as for a new one");
		Work old = r.queue.get(1).project.works.getFirst();
		that(!old.repair && !old.extras && r.queue.get(1).project.bills.isEmpty(), "and its builds stay plain builds");
		same(4096, r.queue.getFirst().amount, "numbers within bounds");
		same(State.TODO, r.queue.get(1).project.works.getFirst().state, "a wait without a reason is none");
		Files.writeString(f, "{\"queue\":[");
		same(0, Saved.read(f).queue.size(), "a cut file is an empty queue");
		that(Files.exists(f.resolveSibling("queue.json.broken")), "and is kept");
	}

	static void parts(Project p) {
		p.split(p.get("top"), new ArrayList<>(List.of(new Work("a", "STAGE", "0", 0).optional())));
		p.split(p.get("top.1.1"), new ArrayList<>(List.of(new Work("log", "GATHER", "log", 5).optional())));
	}
	static void deaths() {
		Project p = new Project("d", "", "d");
		Work top = p.add("top", "STAGE", "0", 0);
		p.add("next", "STORE", "", 0).after("top");
		int n = 0;
		for (; n < 20 && !top.over(); n++) {
			parts(p);
			Work w = p.get("top.1.1.1.1");
			p.begin(w, 1);
			same(n < 2, p.died(w, 1), "goes on after a death, number " + n);
			that(p.problems().isEmpty(), "no job twice: " + p.problems());
		}
		same(3, n, "dying in a part of a job uses up the tries of the whole");
		same(State.FAILED, top.state, "given up");
		same(2, p.works.size(), "and none of its parts is still to be done");
		p.retry();
		same(0, top.tries, "Run gives them back");
		same(List.of("top", "next"), p.works.stream().map(w -> w.id).toList(), "nothing of the parts of parts is left");
		Project q = plain("GATHER", "log", 5);
		for (int i = 0; i < 3; i++) same(i < 2, q.died(q.works.getFirst(), 1), "a plain task as before");
		Project r = new Project("r", "", "");
		Work self = r.add("top", "STAGE", "0", 0);
		for (int i = 0; i < 3; i++) {
			parts(r);
			same(i < 2, r.died(self, 1), "the planning itself pays too");
		}
	}

	static void sales() {
		Project p = new Project("s", "", "s");
		p.had = 10_000;
		p.asked = 2000;
		p.sold(7000); // 3,000 paid by hand
		same(0.0, p.earned, "nothing came in");
		p.sold(9000);
		same(2000.0, p.earned, "the sale after it counts");
		same(0.0, p.asked, "all is sold");
		p.booked(500);
		same(2000.0, p.earned, "never more than was asked");
		p.asked = 28_000;
		p.booked(7000);
		p.booked(-3);
		p.booked(Double.NaN);
		same(9000.0, p.earned, "a late sale out of the book");
		same(21_000.0, p.asked, "the rest is still up");
	}
	static void money() {
		Project p = new Project("p", "", "p");
		p.budget = 1000;
		p.paying(800, 5000);
		near(200, p.room(), 0, "what is under way is not free");
		that(p.paid(List.of("Bought for 1,234.50, 0 of the cap left")), "the shop said it");
		near(0, p.room(), 0, "spent");
		p.earned = 2000;
		near(1765.5, p.room(), 1e-9, "sales count");
		p.paying(500, 5000);
		that(!p.paid(List.of("Stopped: the shop screen closed")), "unclear");
		near(1265.5, p.room(), 1e-9, "held back");
		p.settle(4900);
		near(1665.5, p.room(), 1e-9, "the balance tells");
		p.paying(500, 0);
		p.settle(Double.NaN);
		near(1165.5, p.room(), 1e-9, "nobody knows: all of it counts");
		p.asked = 300;
		p.had = 1000;
		p.sold(1200);
		near(1365.5, p.room(), 1e-9, "one of two stacks was sold");
		p.sold(9000);
		near(1465.5, p.room(), 1e-9, "never more than was asked");
		near(12345, Project.balance(List.of("x", "Balance: 12,345")), 0, "balance");
		that(Double.isNaN(Project.balance(List.of("Balance not seen"))), "not seen");
	}
}
