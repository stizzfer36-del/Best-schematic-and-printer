package blueprint.mod.core.project;

import java.util.*;

/** The ready-made projects, laid out for what the player has now. What is there already is left out; the supplies of each build are planned by its STAGE job when its turn comes. */
public final class Templates {
	/** pick: 0 none, 1 wood, 2 stone, 3 iron, 4 diamond or better. food: pieces of food in the bag. chests: marked ones. far: blocks to the site. */
	public record Facts(int pick, boolean axe, int food, int chests, double far) {
		boolean equipped(int need) { return pick >= need && axe; }
	}
	private Templates() {}

	private static String equip(Project p, Facts f, int need) {
		if (f.equipped(need)) return "";
		return p.add("equip", "EQUIP", "", need).label("Tools and first food").outside().recheck().seconds(300).most(4).id;
	}
	private static String food(Project p, Facts f, int n, String... after) {
		if (f.food >= n) return "";
		return p.add("food", "FOOD", "", n).total().label("Food for the way").after(after).outside().optional().recheck().seconds(120).most(2).id;
	}
	private static String stage(Project p, int spot, String... after) {
		return p.add("stage" + spot, "STAGE", "" + spot, 0).label("Supplies for " + p.spots.get(spot)).after(after).recheck().seconds(60).id;
	}
	private static String build(Project p, int spot, String... after) {
		return p.add("build" + spot, "BUILD", "" + spot, 0).label("Build " + p.spots.get(spot)).after(after).outside().at(p.spots.get(spot).origin).recheck().id;
	}

	/** From where the player stands to a place with tools, food, a chest, a table, and the supplies for the build (when there is one). */
	public static Project worksite(String id, Facts f, String site, Spot build) {
		Project p = new Project(id, "WORKSITE", "Worksite" + (build == null ? "" : " for " + build));
		String equip = equip(p, f, 2), food = food(p, f, 8, equip), chest = "", way = "";
		if (f.chests == 0) chest = p.add("chest", "CRAFT", "minecraft:chest", 1).total().label("A chest to carry along").after(equip).seconds(60).id;
		if (f.far > 12) way = p.add("travel", "TRAVEL", "", 0).label("To the site").after(equip, chest).ended(food).at(site).outside().recheck().seconds(f.far / 4).id;
		String station = p.add("station", "STATION", "", 0).label("Chest and table at the site").after(equip, chest, way).ended(food).at(site).recheck().seconds(30).id;
		p.add("store", "STORE", "", 0).label("Put away what is not needed").after(station).optional().seconds(20);
		if (build != null) {
			p.spots.add(build);
			stage(p, 0, station);
		}
		return p;
	}

	/** All of it: the way there with tools and food, a chest and a table, the supplies within the budget, and the build. What it is worth is looked at afterwards: see Finish. */
	public static Project deliver(String id, Facts f, String site, Spot build, double budget) {
		Project p = worksite(id, f, site, build);
		p.template = "DELIVER";
		p.name = "Finished " + build;
		p.budget = Math.max(0, budget);
		build(p, 0, "stage0");
		return p;
	}

	/** Plants the field first; while the wheat grows, the builds are supplied and built. field: the area of the beds. beds: how many. */
	public static Project farm(String id, Facts f, Spot field, String area, int beds, List<Spot> builds, double growSeconds) {
		Project p = new Project(id, "FARM", "Wheat field" + (builds.isEmpty() ? "" : ", then " + builds.size() + (builds.size() == 1 ? " build" : " builds")));
		p.spots.add(field);
		p.spots.addAll(builds);
		String sow = p.add("sow", "BUILD", "0", 0).label("Plant the field").after(equip(p, f, 1)).outside().at(field.origin).seconds(30 + beds * 4).id;
		String cut = p.add("harvest", "HARVEST", "minecraft:wheat", beds).label("Harvest the field").after(sow).outside().at(area).optional().gives("minecraft:wheat", beds).seconds(beds * 3).alone(growSeconds).id;
		if (beds >= 3) p.add("bread", "CRAFT", "minecraft:bread", beds / 3).label("Bread from it").after(cut).optional().gives("minecraft:bread", beds / 3).seconds(30).most(1);
		String last = sow, staged = sow;
		for (int i = 1; i <= builds.size(); i++) {
			staged = stage(p, i, staged);
			last = build(p, i, staged, last);
		}
		return p;
	}

	/** Digs out the slabs from the top, counts what came down, gets only the rest, and builds. recovered: what is expected to come down, by slab. */
	public static Project rebuild(String id, Facts f, List<String> slabs, List<Map<String, Integer>> recovered, List<Integer> blocks, Spot build) {
		Project p = new Project(id, "REBUILD", "Dig out, then build " + build);
		p.spots.add(build);
		String last = equip(p, f, 2);
		for (int i = 0; i < slabs.size(); i++) {
			Work dig = p.add("dig" + i, "EXCAVATE", "", 0).label("Dig out" + (slabs.size() == 1 ? "" : " part " + (i + 1) + " of " + slabs.size())).after(last).at(slabs.get(i)).outside().seconds(blocks.get(i) * .7);
			recovered.get(i).forEach(dig::gives); // never dug a second time after a restart: by then the build may stand there
			last = dig.id;
			if (f.chests > 0) last = p.add("store" + i, "STORE", "", 0).label("Put away what came down").after(last).optional().seconds(20).id;
		}
		build(p, 0, stage(p, 0, last));
		return p;
	}

	/** Mines, smelts when that is worth more, sells what no build needs, buys what is missing with it, and builds. product: what is sold. */
	public static Project fund(String id, Facts f, String ore, int amount, String drop, String product, int pick, Spot build, double budget) {
		Project p = new Project(id, "FUND", "Sell " + Chooser.plain(product) + (build == null ? "" : " for " + build));
		p.budget = Math.max(0, budget);
		String last = p.add("mine", "MINE", ore, amount).label("Mine " + amount + " " + Chooser.plain(drop)).after(equip(p, f, pick)).gives(drop, amount).seconds(amount * 20).id;
		if (!product.equals(drop)) {
			Work smelt = p.add("smelt", "SMELT", product, amount).label("Smelt " + Chooser.plain(product)).after(last).needs(Map.of(drop, 1)).gives(product, amount).seconds(60).alone(10.0 * Math.min(64, amount));
			last = smelt.id;
		}
		String sell = p.add("sell", "SELL", product, amount).label("Sell " + Chooser.plain(product)).after(last).needs(Map.of(product, 1)).seconds(60).id;
		if (build != null) {
			p.spots.add(build);
			build(p, 0, stage(p, 0, sell));
		}
		return p;
	}

	/** Compares, gets what the repair takes, takes out what is wrong, puts in what is missing, and compares again. extras: what stands in the blueprint's own air goes too. */
	public static Project restore(String id, Spot build, boolean extras) {
		Project p = new Project(id, "RESTORE", "Restore " + build);
		p.spots.add(build);
		String look = p.add("look", "CHECK", "0", 0).label("See what is damaged").at(build.origin).outside().seconds(20).id;
		String last = build(p, 0, stage(p, 0, look));
		p.get(last).repair(extras);
		p.add("proof", "CHECK", "0", 1).label("Compare once more").after(last).at(build.origin).outside().seconds(10).most(2);
		for (Work w : p.works) w.extras = extras; // the comparisons count them too then
		return p;
	}

	/** Looks at a farm or a machine that stands already. kind: COMMISSION or PARTS. */
	public static Project look(String id, Spot build, String kind) {
		Project p = new Project(id, "TRYOUT", "Try out " + build);
		p.spots.add(build);
		p.works.add(tryOut("try0", 0, build, kind));
		return p;
	}
	static Work tryOut(String id, int spot, Spot build, String kind) {
		return new Work(id, kind, "" + spot, 0).label((kind.equals("PARTS") ? "See whether every part moves in " : "See what comes out of ") + build).at(build.origin).seconds(kind.equals("PARTS") ? 180 : 400).outside().most(2);
	}
	/** After this build of a farm or a machine: does it work? Once for each build; nothing waits for the answer. */
	public static void tryOut(Project p, Work build, String kind) {
		List<Integer> l = spots(build);
		if (l.isEmpty() || l.getFirst() >= p.spots.size() || p.get("try-" + build.id) != null) return;
		p.add(tryOut("try-" + build.id, l.getFirst(), p.spots.get(l.getFirst()), kind).after(build.id));
	}
	/** The same farm once more, at another place. It is tried out like every farm, and only that measurement says whether a third one would pay. */
	public static Project module(String id, Facts f, Spot build) {
		Project p = new Project(id, "MODULE", "One more " + build);
		p.spots.add(build);
		build(p, 0, stage(p, 0, equip(p, f, 2)));
		return p;
	}

	/** One build of a larger plan, with its supplies. */
	public static Project build(String id, Facts f, Spot build, String name) {
		Project p = new Project(id, "BUILD", name);
		p.spots.add(build);
		build(p, 0, stage(p, 0, equip(p, f, 2)));
		return p;
	}
	/** Waits for a farm, does something useful meanwhile, and then looks what lies in its chests. place: beside the farm. until: when it should have given enough. sell: how many of item to sell, 0 for none. */
	public static Project collect(String id, String farm, String place, long now, long until, List<Work> meanwhile, String item, int sell) {
		Project p = new Project(id, "COLLECT", (sell > 0 ? "Sell from " : "Fetch from ") + farm);
		meanwhile.forEach(p::add);
		Work look = p.add("look", "TRAVEL", LOOK, 0).label("See what " + farm + " has given").at(place).seconds(60);
		p.waits(look, Wait.time(until, "what " + farm + " gives"), now);
		if (sell > 0) p.add("sell", "SELL", item, sell).label("Sell " + Chooser.plain(item)).after(look.id).needs(Map.of(item, 1)).seconds(60);
		return p;
	}
	/** A TRAVEL job that looks into the marked chests when it is there. */
	public static final String LOOK = "LOOK";

	/** Only the supplies, for one build or for several on one bill. */
	public static Project supplies(String id, List<Spot> builds) {
		Project p = new Project(id, "STAGE", "Supplies for " + (builds.size() == 1 ? builds.getFirst().toString() : builds.size() + " builds"));
		p.spots.addAll(builds);
		StringJoiner all = new StringJoiner(",");
		for (int i = 0; i < builds.size(); i++) all.add("" + i);
		p.add("stage", "STAGE", all.toString(), 0).label(p.name).recheck().seconds(60);
		return p;
	}
	/** The kind of project that only fills the stock up again. */
	public static final String RESTOCK = "RESTOCK";
	/** Fills the stock up again. equip: no good tools. food, coal: pieces to get, 0 for none. items: how many of each there should be in all. Nothing in it is worth stopping the queue for. */
	public static Project restock(String id, Facts f, boolean equip, int food, int coal, Map<String, Integer> items) {
		Project p = new Project(id, RESTOCK, "Restock");
		String tools = equip ? equip(p, f, 2) : "";
		if (food > 0) p.add("food", "FOOD", "", f.food + food).total().label("Food").after(tools).outside().recheck().seconds(120).most(2);
		if (coal > 0) p.add("fuel", "MINE", "minecraft:coal", coal).label("Coal").after(tools).gives("minecraft:coal", coal).seconds(coal * 20).most(2);
		if (!items.isEmpty()) {
			Work w = p.add("items", "STAGE", "", 0).label(Supplies.list(items)).after(tools).recheck().seconds(60).most(1);
			w.gives.putAll(items);
		}
		String[] all = p.works.stream().map(w -> w.id).toArray(String[]::new);
		if (f.chests > 0 && all.length > 0) p.add("store", "STORE", "", 0).label("Put it away").ended(all).seconds(20);
		for (Work w : p.works) w.optional = true;
		return p;
	}
	/** Which blueprints a job is about: "0" or "0,2". */
	public static List<Integer> spots(Work w) {
		List<Integer> l = new ArrayList<>();
		for (String s : w.what.split(",")) if (s.matches("\\d{1,4}")) l.add(Integer.parseInt(s));
		return l;
	}
	/** Cuts a box into slabs from the top, each small enough that what comes down fits in the free slots. "x y z/x y z". */
	public static List<String> slabs(blueprint.mod.core.Cell a, blueprint.mod.core.Cell b, int freeSlots, boolean chests) {
		int x0 = Math.min(a.x(), b.x()), x1 = Math.max(a.x(), b.x()), y0 = Math.min(a.y(), b.y()), y1 = Math.max(a.y(), b.y()), z0 = Math.min(a.z(), b.z()), z1 = Math.max(a.z(), b.z());
		int layer = (x1 - x0 + 1) * (z1 - z0 + 1), high = chests ? Math.max(1, Math.max(4, freeSlots - 6) * 64 / layer) : y1 - y0 + 1;
		List<String> out = new ArrayList<>();
		for (int top = y1; top >= y0; top -= high) out.add(new blueprint.mod.core.Cell(x0, Math.max(y0, top - high + 1), z0) + "/" + new blueprint.mod.core.Cell(x1, top, z1));
		return out;
	}
}
