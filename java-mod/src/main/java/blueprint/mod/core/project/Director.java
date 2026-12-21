package blueprint.mod.core.project;

import blueprint.mod.core.run.Score;
import java.util.*;

/**
 * The top planner: which projects come one after another so that the wanted blueprints get built, from empty hands to farms that pay for the next one.
 * It only orders projects that are there already (tools and worksite, mining to pay, a build, looking after a farm); each of them still plans its own jobs.
 * It is asked again after every project, with what is there then, so a plan never has to be right for longer than its first step. Every choice between unlike things goes through Score.
 */
public final class Director {
	/** WORKSITE: tools, food, chest and table at the site. FUND: sell something. FEEDER: a farm for what the wanted builds eat. COLLECT: get the other things while a farm works, then empty it. TRYOUT: see what a finished farm gives. */
	public enum Kind { WORKSITE, FUND, FEEDER, COLLECT, BUILD, TRYOUT }
	/** A wanted blueprint. bill: what it still takes. perHour: what it gives when it is a farm, by item. */
	public record Goal(String id, String name, Map<String, Integer> bill, int blocks, Map<String, Double> perHour, boolean built, boolean tried) {}
	/** A farm that stands near the site. measured: somebody watched what it gives; otherwise the numbers are the most it could give. */
	public record FarmAt(String id, String name, Map<String, Double> perHour, boolean measured) {
		double rate(String item) { return perHour.getOrDefault(item, 0.0) * (measured ? MEASURED : GUESSED); }
	}
	/** A blueprint of the library: its whole bill, and what it can give in an hour. */
	public record Design(String id, String name, Map<String, Integer> bill, int blocks, Map<String, Double> perHour) {
		public Design {
			id = id == null ? "" : id;
			name = name == null ? "" : name;
			bill = bill == null ? Map.of() : bill;
			perHour = perHour == null ? Map.of() : perHour;
		}
	}
	/** Something that can be mined and sold. product: what is sold, smelted when that is another thing than the drop. */
	public record Vein(String ore, String drop, String product, int pick) {}
	/**
	 * What is there. pick: 0 none to 4 diamond. chest: a marked one near the site. money: the balance, NaN when nobody saw it. room: what the player's limit still leaves, with what was earned.
	 * reserve: never touched. trade: buying and selling is switched on and allowed here. done: how often each step was finished, failed: the steps that did not work out, both by Step.key().
	 */
	public record Here(int pick, boolean axe, int food, boolean chest, Map<String, Integer> stock, double money, double room, double reserve, boolean trade, Map<String, Integer> done, Set<String> failed) {
		int times(String key) { return done.getOrDefault(key, 0); }
		/** What may be spent now. Below 0: so much has to come in before the reserve is whole again. */
		double purse() { return !trade ? 0 : Double.isNaN(money) ? room : Math.min(room, money - reserve); }
	}
	/** What only the game side knows. Prices and chances may be NaN: nobody knows. */
	public interface Numbers extends Supplies.Book, Supplies.Pace {
		/** Money for one, buying as well as selling. */
		double price(String item);
		/** How sure it is that so many are bought at that price within a few hours. */
		double chance(String item, double each, int n);
		/** Seconds to put up so many blocks. */
		double build(int blocks);
	}
	/** what: the blueprint, farm or ore it is about. items: what comes of it. cost: money it may take. blocked: why it cannot be done now, or empty. */
	public record Step(Kind kind, String what, String name, int amount, Map<String, Integer> items, double seconds, double cost, String why, String blocked) {
		public String key() { return kind + ":" + what; }
		public String text() {
			String t = switch (kind) {
				case WORKSITE -> "Tools, food and a worksite for " + name;
				case FUND -> "Sell " + amount + " " + name;
				case FEEDER -> "Build the farm " + name;
				case COLLECT -> "Get the rest while " + name + " works, then empty it";
				case BUILD -> "Build " + name;
				case TRYOUT -> "Try out " + name;
			};
			return t + (seconds >= 60 ? ", about " + Wait.span(seconds) : "") + (cost >= 1 ? ", up to " + money(cost) : "") + (blocked.isEmpty() ? "" : ". Cannot go on: " + blocked);
		}
	}
	/** steps: in their order. notes: what was weighed and why it is not among them. rest: what can be got by hand while a farm works. */
	public record Plan(List<Step> steps, List<String> notes, List<Supplies.Make> rest) {
		public Step next() { return steps.isEmpty() ? null : steps.getFirst(); }
	}
	/** Of what a farm was measured to give, and of what its plants could give at most, so much is counted on. */
	static final double MEASURED = .9, GUESSED = .5;
	/** An hour of the character's time when nothing has a price: one a second, so that only times are compared. */
	static final double HOUR = 3600;
	/** A farm is watched over so many hours of running when blueprints are compared. */
	static final double AHEAD = 24;
	/** Longest wait for a farm, and most pieces of an ore, before everything is looked at once more. */
	static final double WAIT = 7200;
	static final int PIECES = 1024;
	/** Every step ends some time: so often it is done again when it did not get the plan any further. */
	static final int AGAIN = 3, SALES = 12, VISITS = 5;
	/** Prices move, so a little more is got together than the bill says. */
	private static final double MARGIN = 1.1;
	private Director() {}

	/** Hours of running until a farm has given back what it cost. NaN when that cannot be said. */
	public static double payback(double cost, double buildSeconds, double perHour, double each, double uptime, double hour) {
		double in = perHour * uptime * each;
		return in > 0 ? (cost + buildSeconds / 3600 * hour) / in : Double.NaN;
	}

	public static Plan plan(List<Goal> goals, Here h, List<FarmAt> standing, List<Design> library, List<Vein> ores, Numbers n) {
		List<Step> steps = new ArrayList<>();
		List<String> notes = new ArrayList<>();
		double hour = hour(h, ores, n);
		List<Goal> open = new ArrayList<>();
		for (Goal g : goals) {
			if (!g.built) open.add(g);
			else if (!g.perHour.isEmpty() && !g.tried && h.times(Kind.TRYOUT + ":" + g.id) == 0 && !h.failed.contains(Kind.TRYOUT + ":" + g.id)) steps.add(tryOut(g));
		}
		if (open.isEmpty()) return new Plan(steps, notes, List.of());
		open = order(open, h, n, hour, notes);
		Goal first = open.getFirst();
		worksite(first, h, steps);

		// all wanted blueprints on one bill: what two of them eat may pay for a farm that one alone does not
		Map<String, Integer> need = Supplies.merge(open.stream().map(Goal::bill).toList(), TOOLS);
		Map<String, Integer> stock = new HashMap<>(h.stock);
		List<FarmAt> farms = new ArrayList<>();
		for (FarmAt f : standing) if (h.times(Kind.COLLECT + ":" + f.id) < VISITS && !h.failed.contains(Kind.COLLECT + ":" + f.id)) farms.add(f);
		List<Step> feeders = new ArrayList<>();
		Map<String, Map<String, Integer>> visits = new LinkedHashMap<>();
		double spend = 0;
		Set<String> looked = new HashSet<>();
		Supplies.Plan p = Supplies.plan(need, stock, n);
		for (Lack x = worst(p, looked, farms, library, n); x != null && feeders.size() < 4; x = worst(p, looked, farms, library, n)) {
			looked.add(x.item);
			Source s = source(x, p, stock, farms, library, h, n, hour, notes);
			if (s == null) continue;
			if (s.design != null) {
				feeders.add(new Step(Kind.FEEDER, s.design.id, s.design.name, 1, Map.of(x.item, x.amount), s.seconds, s.money, s.why, ""));
				spend += s.money;
				farms.add(new FarmAt(s.design.id, s.design.name, s.design.perHour, false));
				s.uses.forEach((k, v) -> stock.merge(k, -v, Integer::sum));
			}
			visits.computeIfAbsent(s.farm(), k -> new LinkedHashMap<>()).merge(x.item, x.amount, Integer::sum);
			stock.merge(x.item, x.amount, Integer::sum);
			p = Supplies.plan(need, stock, n);
		}

		Supplies.Plan mine = Supplies.plan(first.bill, stock, n);
		Bill bill = bill(mine, n);
		String no = blocked(bill, h, false);
		double want = (spend + bill.money) * MARGIN, lack = want - h.purse();
		if (want > 0 && lack >= 1 && h.trade) {
			Step fund = fund(lack, h, farms, library, ores, n, hour, notes);
			if (fund == null) no = money(want) + " are needed for " + list(bill.lacks, feeders) + ", and there is nothing to sell whose price was seen. Raise the limit, bring them, or look at a price in the auction house once";
			else {
				steps.add(fund);
				no = ""; // when it is paid for, everything is looked at once more
			}
		}
		steps.addAll(feeders);
		Map<String, Integer> given = new HashMap<>();
		for (var v : visits.entrySet()) {
			FarmAt f = farms.stream().filter(x -> x.id.equals(v.getKey())).findFirst().orElseThrow();
			double most = 0;
			for (var e : v.getValue().entrySet()) most = Math.max(most, e.getValue() / f.rate(e.getKey()) * 3600);
			v.getValue().forEach((k, c) -> given.merge(k, c, Integer::sum));
			steps.add(new Step(Kind.COLLECT, f.id, f.name, 1, v.getValue(), Math.min(WAIT, most), 0, "it gives " + Supplies.list(v.getValue()) + " in " + Wait.span(most), ""));
		}
		for (Goal g : open) {
			Supplies.Plan own = g == first ? mine : Supplies.plan(g.bill, stock, n);
			Bill b = g == first ? bill : bill(own, n);
			String why = g == first ? no : blocked(b, h, true);
			if (why.isEmpty() && h.times(Kind.BUILD + ":" + g.id) >= AGAIN) why = "it was built " + AGAIN + " times and still is not whole";
			steps.add(new Step(Kind.BUILD, g.id, g.name, 1, g.bill, b.seconds + n.build(g.blocks), b.money, g.bill.isEmpty() ? "nothing is missing for it" : own.missing() + " pieces are still missing" + (b.lacks.isEmpty() ? "" : ", to be bought: " + Supplies.list(b.lacks)), why));
			if (!g.perHour.isEmpty()) steps.add(tryOut(g));
		}
		return new Plan(steps, notes, meanwhile(p, given, h.stock));
	}
	/** Every build does its work with the same ones. */
	static final Set<String> TOOLS = Set.of("minecraft:iron_hoe", "minecraft:iron_shovel");
	private static Step tryOut(Goal g) { return new Step(Kind.TRYOUT, g.id, g.name, 1, Map.of(), 400, 0, "only what it was seen to give counts for the next plan", ""); }

	private static void worksite(Goal g, Here h, List<Step> steps) {
		String key = Kind.WORKSITE + ":" + g.id;
		StringJoiner j = new StringJoiner(", ");
		if (h.pick < 2 || !h.axe) j.add("no good tools");
		if (!h.chest) j.add("no marked chest at the site");
		if (h.food < 8 && h.times(key) == 0) j.add("only " + h.food + " pieces of food"); // food is only a wish: where nothing can be hunted the work goes on without
		if (j.length() == 0) return;
		steps.add(new Step(Kind.WORKSITE, g.id, g.name, 1, Map.of(), 600, 0, j.toString(), h.times(key) >= AGAIN ? "it was set up " + AGAIN + " times and there is still " + j : ""));
	}

	// ---- which blueprint first (N34) ----
	/** The wanted ones, the one that is worth most for its price and time first. One that gives what another needs gains by that. What cannot be got at all waits behind the others. */
	static List<Goal> order(List<Goal> goals, Here h, Numbers n, double hour, List<String> notes) {
		if (goals.size() < 2) return goals;
		Map<String, Goal> by = new LinkedHashMap<>();
		List<Score.Option> can = new ArrayList<>(), not = new ArrayList<>();
		for (Goal g : goals) {
			by.put(g.id, g);
			Bill b = bill(Supplies.plan(g.bill, h.stock, n), n);
			double gain = 0;
			for (var e : g.perHour.entrySet()) {
				double out = e.getValue() * GUESSED * AHEAD, used = 0;
				for (Goal o : goals) if (o != g) used += Supplies.plan(o.bill, h.stock, n).makes().stream().filter(m -> m.item().equals(e.getKey())).mapToInt(Supplies.Make::amount).sum();
				gain += Math.max(h.trade ? worth(e.getKey(), out, n) : 0, usual(e.getKey(), (int) Math.min(out, used), n).price(hour));
			}
			var o = new Score.Option(g.id, gain, b.money, b.seconds + n.build(g.blocks), .9, 0);
			(blocked(b, h, true).isEmpty() ? can : not).add(o);
		}
		List<Goal> out = new ArrayList<>();
		for (var l : List.of(can, not)) for (Score.Rated r : Score.rank(l, hour)) {
			Goal g = by.get(r.option().id());
			notes.add((out.isEmpty() ? "First " : "Then ") + g.name + r.why().substring(g.id.length()));
			out.add(g);
		}
		return out;
	}
	/** What could be built next when all that was wanted stands: farms of the library that pay for themselves, the best first. Only a proposal. */
	public static List<Score.Rated> suggest(Here h, List<FarmAt> standing, List<Design> library, List<Vein> ores, Numbers n) {
		double hour = hour(h, ores, n);
		List<Score.Option> l = new ArrayList<>();
		for (Design d : library) {
			if (standing.stream().anyMatch(f -> f.id.equals(d.id)) || h.failed.contains(Kind.FEEDER + ":" + d.id)) continue;
			Bill b = bill(Supplies.plan(d.bill, h.stock, n), n);
			if (!blocked(b, h, true).isEmpty()) continue;
			double in = 0;
			for (var e : d.perHour.entrySet()) in += worth(e.getKey(), e.getValue() * GUESSED * AHEAD, n);
			if (in > 0) l.add(new Score.Option(d.name, in, b.money, b.seconds + n.build(d.blocks), .8, b.money));
		}
		return Score.rank(l, hour).stream().filter(r -> r.value() > 0).toList();
	}
	private static double worth(String item, double pieces, Numbers n) {
		double each = n.price(item), c = n.chance(item, each, (int) pieces);
		return each > 0 ? pieces * each * (Double.isNaN(c) ? .5 : c) : 0;
	}

	// ---- where a thing comes from (N35) ----
	record Lack(String item, int amount, Usual usual) {}
	/** Getting it without a farm. can: by hand, or bought at a price that was seen. */
	record Usual(double seconds, double money, boolean can) {
		double price(double hour) { return seconds / 3600 * hour + money; }
	}
	/** What a plan costs. lacks: has to be bought. unknown: nobody saw a price for it. */
	record Bill(double seconds, double money, Map<String, Integer> lacks, List<String> unknown) {}
	record Source(FarmAt stands, Design design, double seconds, double money, Map<String, Integer> uses, String why) {
		String farm() { return stands != null ? stands.id : design.id; }
	}

	static Bill bill(Supplies.Plan p, Numbers n) {
		double seconds = 0, money = 0;
		List<String> unknown = new ArrayList<>();
		for (Supplies.Make m : p.makes()) seconds += n.seconds(m.way(), m.item(), m.amount());
		for (var e : p.shortage().entrySet()) {
			double each = n.price(e.getKey());
			if (each > 0) money += each * e.getValue();
			else unknown.add(e.getKey());
		}
		return new Bill(seconds, money, p.shortage(), unknown);
	}
	/** later: only whether it can be had at all; money may come in until then. */
	private static String blocked(Bill b, Here h, boolean later) {
		if (b.lacks.isEmpty()) return "";
		if (!h.trade) return "short of " + Supplies.list(b.lacks) + ", which cannot be made here, and buying is off. Bring it, or switch the shop on";
		if (b.unknown.isEmpty() || !later && h.purse() - b.money >= 1 || later && h.room >= 1) return ""; // the shop looks for the price itself, inside the limit
		return "no price was seen for " + String.join(", ", b.unknown.stream().map(Chooser::plain).toList()) + ". Bring it, give this plan money, or look at it in the auction house once";
	}
	static Usual usual(String item, int amount, Numbers n) {
		if (amount <= 0) return new Usual(0, 0, true);
		Bill b = bill(Supplies.plan(Map.of(item, amount), Map.of(), n), n);
		return new Usual(b.seconds, b.money, b.unknown.isEmpty());
	}
	/** The thing that is the most trouble to get and that some farm gives. Null: none is left. */
	private static Lack worst(Supplies.Plan p, Set<String> looked, List<FarmAt> farms, List<Design> library, Numbers n) {
		Map<String, Integer> all = new LinkedHashMap<>(p.shortage());
		for (Supplies.Make m : p.makes()) all.merge(m.item(), m.amount(), Integer::sum);
		Lack worst = null;
		for (var e : all.entrySet()) {
			String item = e.getKey();
			if (looked.contains(item) || farms.stream().noneMatch(f -> f.rate(item) > 0) && library.stream().noneMatch(d -> d.perHour.getOrDefault(item, 0.0) > 0)) continue;
			Lack l = new Lack(item, e.getValue(), usual(item, e.getValue(), n));
			if (worst == null || !l.usual.can && worst.usual.can || l.usual.can == worst.usual.can && l.usual.price(HOUR) > worst.usual.price(HOUR)) worst = l;
		}
		return worst;
	}
	/** Compares getting it as usual with a farm that stands and with building one for it. Null: as usual. */
	private static Source source(Lack x, Supplies.Plan p, Map<String, Integer> stock, List<FarmAt> farms, List<Design> library, Here h, Numbers n, double hour, List<String> notes) {
		String usual = "without a farm", what = x.amount + " " + Chooser.plain(x.item);
		boolean can = x.usual.can && (x.usual.money <= 0 || h.trade);
		double other = Math.max(0, bill(p, n).seconds - x.usual.seconds); // so long there is something else to do while it grows
		Map<String, Source> by = new HashMap<>();
		List<Score.Option> l = new ArrayList<>();
		if (can) l.add(new Score.Option(usual, 0, x.usual.money, x.usual.seconds, 1, 0));
		for (FarmAt f : farms) {
			double rate = f.rate(x.item);
			if (rate <= 0) continue;
			String id = "farm " + f.id;
			by.put(id, new Source(f, null, 0, 0, Map.of(), ""));
			l.add(new Score.Option(id, 0, 0, 120 + Math.max(0, x.amount / rate * 3600 - other), 1, 0));
		}
		Map<String, Integer> over = new HashMap<>(stock); // what the wanted builds use themselves is not for a farm
		p.have().forEach((k, v) -> over.merge(k, -v, Integer::sum));
		for (Design d : library) {
			double rate = d.perHour.getOrDefault(x.item, 0.0) * GUESSED;
			String key = Kind.FEEDER + ":" + d.id;
			if (rate <= 0 || h.failed.contains(key) || h.times(key) >= 1 || farms.stream().anyMatch(f -> f.id.equals(d.id))) continue;
			Supplies.Plan own = Supplies.plan(d.bill, over, n);
			Bill b = bill(own, n);
			if (!b.unknown.isEmpty() || !b.lacks.isEmpty() && !h.trade) {
				notes.add("Not the farm " + d.name + " for " + what + ": it takes " + Supplies.list(b.lacks) + (h.trade ? ", and no price was seen for it" : ", and buying is off"));
				continue;
			}
			double work = b.seconds + n.build(d.blocks), wait = Math.max(0, x.amount / rate * 3600 - other);
			double back = payback(b.money, work, d.perHour.get(x.item), x.usual.price(hour) / x.amount, GUESSED, hour);
			String id = "build " + d.id, why = "for " + what + ": " + effort(work, b.money) + (can ? " instead of " + effort(x.usual.seconds, x.usual.money) + " without it" : ", and they cannot be had without it") + (Double.isNaN(back) || back <= 0 || !can ? "" : ", paid back after " + Wait.span(back * 3600) + " of running");
			by.put(id, new Source(null, d, work, b.money, own.have(), why));
			// a farm that then gives nothing costs its price and the usual way on top
			l.add(new Score.Option(id, 0, b.money, work + wait, .8, can ? x.usual.price(hour) : 0));
		}
		if (l.isEmpty()) return null;
		Source best = by.get(Score.rank(l, hour).getFirst().option().id());
		if (best == null) for (var s : by.values()) if (s.design != null) notes.add("No farm " + s.design.name + " " + s.why + ": it does not pay for this");
		return best;
	}
	private static String effort(double seconds, double money) { return Wait.span(seconds) + " of work" + (money >= 1 ? " and " + money(money) : ""); }

	/** What of the rest can be made while a farm still works: nothing that is made of what the farm is to give. */
	static List<Supplies.Make> meanwhile(Supplies.Plan p, Map<String, Integer> given, Map<String, Integer> stock) {
		Set<String> later = new HashSet<>();
		given.forEach((k, v) -> later.add(k));
		later.addAll(p.shortage().keySet());
		List<Supplies.Make> out = new ArrayList<>();
		for (Supplies.Make m : p.makes()) {
			boolean waits = false;
			for (var u : m.uses().entrySet()) waits |= later.contains(u.getKey()) && stock.getOrDefault(u.getKey(), 0) < u.getValue();
			if (waits) later.add(m.item());
			else out.add(m);
		}
		return out;
	}

	// ---- money ----
	/** What an hour of mining for the market brings; HOUR when nothing it could sell has a price. */
	static double hour(Here h, List<Vein> ores, Numbers n) {
		double best = 0;
		if (h.trade) for (Vein o : ores) {
			double each = n.price(o.product);
			if (each > 0) best = Math.max(best, each * 64 / mining(o, 64, n) * 3600);
		}
		return best > 0 ? best : HOUR;
	}
	private static double mining(Vein o, int pieces, Numbers n) {
		return Math.max(1, n.seconds(Supplies.Way.MINE, o.drop, pieces) + (o.product.equals(o.drop) ? 0 : n.seconds(Supplies.Way.SMELT, o.product, pieces)));
	}
	/** The best way to so much money: an ore, what a farm that stands gives, or a farm that is built to sell from it. Null: nothing has a price. */
	private static Step fund(double lack, Here h, List<FarmAt> farms, List<Design> library, List<Vein> ores, Numbers n, double hour, List<String> notes) {
		Map<String, Step> by = new HashMap<>();
		List<Score.Option> l = new ArrayList<>();
		for (Vein o : ores) {
			double each = n.price(o.product);
			String key = Kind.FUND + ":" + o.ore;
			if (!(each > 0) || h.failed.contains(key) || h.times(key) >= SALES) continue;
			int all = (int) Math.min(1 << 20, Math.ceil(lack / each - 1e-6)), now = Math.max(1, Math.min(PIECES, all));
			double seconds = mining(o, all, n) + 600 * Math.max(0, o.pick - h.pick);
			by.put(key, new Step(Kind.FUND, o.ore, Chooser.plain(o.product), now, Map.of(o.product, now), seconds * now / all, 0, money(lack) + " are missing", ""));
			l.add(new Score.Option(key, lack, 0, seconds, n.chance(o.product, each, now), 0));
		}
		for (FarmAt f : farms) for (String item : f.perHour.keySet()) {
			double each = n.price(item), rate = f.rate(item);
			String key = Kind.FUND + ":" + f.id + "/" + item;
			if (!f.measured || !(each > 0) || rate <= 0 || h.failed.contains(key) || h.times(key) >= SALES) continue;
			int all = (int) Math.min(1 << 20, Math.ceil(lack / each - 1e-6)), now = (int) Math.max(1, Math.min(Math.min(PIECES, all), rate * WAIT / 3600));
			by.put(key, new Step(Kind.FUND, f.id + "/" + item, Chooser.plain(item) + " from " + f.name, now, Map.of(item, now), 120 + now / rate * 3600, 0, money(lack) + " are missing, and the farm works by itself", ""));
			l.add(new Score.Option(key, lack, 0, 120 + all / rate * 3600, n.chance(item, each, now), 0));
		}
		for (Design d : library) { // only one that can be paid from what is there
			String key = Kind.FEEDER + ":" + d.id;
			if (h.failed.contains(key) || h.times(key) >= 1 || farms.stream().anyMatch(f -> f.id.equals(d.id))) continue;
			Bill b = bill(Supplies.plan(d.bill, h.stock, n), n);
			if (!b.unknown.isEmpty() || b.money > Math.max(0, h.purse())) continue;
			for (var e : d.perHour.entrySet()) {
				double each = n.price(e.getKey()), rate = e.getValue() * GUESSED, work = b.seconds + n.build(d.blocks);
				if (!(each > 0) || rate <= 0) continue;
				double c = n.chance(e.getKey(), each, (int) Math.min(PIECES, Math.ceil(lack / each - 1e-6)));
				Step s = new Step(Kind.FEEDER, d.id, d.name, 1, Map.of(e.getKey(), (int) Math.max(1, rate)), work, b.money, "to sell " + Chooser.plain(e.getKey()) + ": " + money(lack) + " are missing", "");
				Score.Option o = new Score.Option(key + "/" + e.getKey(), lack, b.money, work + lack / each / rate * 3600, .8 * (Double.isNaN(c) ? .5 : c), b.money);
				by.put(o.id(), s);
				l.add(o);
			}
		}
		var ranked = Score.rank(l, hour);
		if (ranked.isEmpty()) return null;
		if (ranked.size() > 1) notes.add("For money: " + ranked.getFirst().why() + ". Next best " + ranked.get(1).why());
		return by.get(ranked.getFirst().option().id());
	}
	private static String list(Map<String, Integer> lacks, List<Step> feeders) {
		StringJoiner j = new StringJoiner(" and ");
		if (!lacks.isEmpty()) j.add(Supplies.list(lacks));
		for (Step f : feeders) if (f.cost > 0) j.add("the farm " + f.name);
		return j.toString();
	}
	static String money(double v) { return String.format(Locale.ROOT, "%,.0f", v); }

	// ---- what is remembered between two steps ----
	/** A farm that was built for this plan. id: the file of its blueprint. place: beside it. */
	public static final class Stand {
		public String id = "", name = "", place = "";
		public Spot spot;
		public Map<String, Double> perHour = new TreeMap<>();
	}
	/** One wanted blueprint and how far it is. */
	public static final class Want {
		public Spot spot;
		public boolean built, tried;
	}
	/** The plan as it is kept with the world. It says what was done; what comes next is worked out anew each time. */
	public static final class State {
		public boolean on;
		/** The dimension it is for: the queue is another one in each. */
		public String dim = "";
		public List<Want> wants = new ArrayList<>();
		/** The player's own money it may take, what its sales brought, what it spent. */
		public double limit, earned, spent;
		/** The project at work, and the step it is for. */
		public String project = "", key = "", step = "";
		public Map<String, Integer> done = new TreeMap<>();
		public Set<String> failed = new TreeSet<>();
		public List<Stand> farms = new ArrayList<>();
		/** The last plan, for the player to read. */
		public List<String> lines = new ArrayList<>(), notes = new ArrayList<>();
		/** Blueprints of the folder that were looked into, by file, size and time. */
		public Map<String, Design> shelf = new TreeMap<>();

		public double room() { return Math.max(0, limit + earned - spent); }
		/** A new plan: only what was read from the folder and the farms that stand are kept. */
		public void begin(Spot spot, double money, String where) {
			on = true;
			dim = where;
			wants = new ArrayList<>();
			limit = Math.max(0, money);
			earned = spent = 0;
			project = key = step = "";
			done = new TreeMap<>();
			failed = new TreeSet<>();
			want(spot);
		}
		/** False: it is wanted already. */
		public boolean want(Spot spot) {
			for (Want w : wants) if (w.spot.key().equals(spot.key())) return false;
			Want w = new Want();
			w.spot = spot;
			wants.add(w);
			return true;
		}
		private String kind() { return key.contains(":") ? key.substring(0, key.indexOf(':')) : ""; }
		private static boolean stands(Project p) { return p.works.stream().filter(w -> w.kind.equals("BUILD")).allMatch(w -> w.state == Work.State.DONE); }
		/** The project of the last step is over: can the plan go on? A farm or a sale that did not work out is left out of the next plan; without the worksite or the build itself nothing goes on. */
		public boolean passes(Project p) {
			return p.ok() || switch (kind()) {
				case "FUND", "FEEDER", "COLLECT", "TRYOUT" -> true;
				case "BUILD" -> stands(p); // only the try afterwards went wrong
				default -> false;
			};
		}
		/** Books how the last step went. */
		public void ended(Project p) {
			earned += Math.max(0, p.earned);
			spent += Math.max(0, p.spent) + Math.max(0, p.pending);
			if (p.ok()) done.merge(key, 1, Integer::sum);
			else failed.add(key);
			String what = key.substring(key.indexOf(':') + 1);
			for (Want w : wants) if (w.spot.key().equals(what)) {
				if (kind().equals("BUILD") && stands(p)) w.built = true;
				if (kind().equals("TRYOUT") || p.works.stream().anyMatch(x -> x.id.startsWith("try-") && x.over())) w.tried = true;
			}
			project = key = step = "";
		}
		/** Fields that a damaged or older file left out. */
		public State mend() {
			if (dim == null) dim = "";
			if (wants == null) wants = new ArrayList<>();
			wants.removeIf(w -> w == null || w.spot == null);
			wants.forEach(w -> w.spot.mend());
			if (project == null) project = "";
			if (key == null) key = "";
			if (step == null) step = "";
			if (done == null) done = new TreeMap<>();
			if (failed == null) failed = new TreeSet<>();
			if (farms == null) farms = new ArrayList<>();
			farms.removeIf(f -> f == null || f.id == null || f.name == null || f.spot == null || f.place == null || f.perHour == null);
			farms.forEach(f -> f.spot.mend());
			if (lines == null) lines = new ArrayList<>();
			if (notes == null) notes = new ArrayList<>();
			if (shelf == null) shelf = new TreeMap<>();
			shelf.values().removeIf(Objects::isNull);
			if (!Double.isFinite(limit)) limit = 0;
			if (!Double.isFinite(earned)) earned = 0;
			if (!Double.isFinite(spent)) spent = 0;
			if (wants.isEmpty()) on = false;
			return this;
		}
	}
}
