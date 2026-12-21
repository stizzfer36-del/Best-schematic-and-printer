package blueprint.mod;

import blueprint.mod.core.plan.Minimums;
import blueprint.mod.core.project.Project;
import blueprint.mod.core.project.Templates;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.*;
import static blueprint.mod.BlueprintMod.printer;

/** Keeps the base supplied: between two tasks of the queue it counts what the player marked, and with a marked chest also food, tools and coal, and puts one ordinary project into the queue for what runs low. Only when it is switched on in the task settings. It never spends money. */
final class Restock {
	private Restock() {}
	private static final Mind.Local<Minimums> book = new Mind.Local<>("minimums.json", Minimums::load, Minimums::save);
	/** Milliseconds between two looks. */
	private static final long EVERY = 30_000;
	private static final String FOOD = "food", TOOLS = "tools", FUEL = "fuel", OWNER = "restock", COAL = "minecraft:coal", CHARCOAL = "minecraft:charcoal";
	private static long next;
	/** The project at hand and the tick it was asked for, to learn how long it takes. */
	private static Project mine;
	private static long from;

	/** On the game's thread, when no task runs. */
	static void look(Minecraft mc, long at) {
		if (!Tasks.restock || at < next && next - at <= EVERY || mc.player.isCreative()) return;
		next = at + EVERY;
		var wants = wants();
		if (wants.isEmpty()) return;
		Minimums m = book.get();
		var stock = stock(mc, wants.keySet(), at);
		stock.forEach((k, s) -> m.saw(k, s.there(), at));
		if (Tasks.queue.stream().anyMatch(t -> t.project.template.equals(Templates.RESTOCK))) return;
		m.takenOff(at);
		if (Tasks.queue.stream().anyMatch(t -> t.project.plain && t.goal != 0)) return; // in the middle of its runs: it counts what is in the bag
		var due = m.due(wants, stock, k -> Mind.meter.seconds("restock", k, 1, Double.NaN), at);
		if (due.isEmpty()) return;
		int food = 0, coal = 0;
		boolean tools = false, urgent = false;
		Map<String, Integer> items = new LinkedHashMap<>();
		for (var g : due) {
			urgent |= g.urgent();
			switch (g.item()) {
				case FOOD -> food = g.missing();
				case FUEL -> coal = g.missing();
				case TOOLS -> tools = true;
				default -> items.put(g.item(), g.upTo());
			}
		}
		var bag = mc.player.getInventory().getNonEquipmentItems();
		int chests = Tasks.queue.stream().anyMatch(t -> t.project.plain) ? 0 : printer.supplies.size(); // a task of the player's own may be about to use what is in the bag: nothing is put away then
		var facts = new Templates.Facts(Projects.pick(bag), Projects.axe(bag), food(bag), chests, 0);
		Project p = Templates.restock(Projects.id(), facts, tools, food, coal, items);
		if (p.works.isEmpty()) return;
		p.created = at;
		for (var g : due) m.asked(g.item(), stock.get(g.item()).there());
		mine = p;
		from = Mind.now();
		BlueprintMod.LOG.info("restock: {}", due);
		Tasks.add(Tasks.Task.of(p, urgent ? 2 : 1)); // what is below its minimum goes first, the rest when its turn comes
	}
	/** One of the queue's projects is over. */
	static void over(Project p) {
		if (!p.template.equals(Templates.RESTOCK)) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		long at = System.currentTimeMillis();
		Minimums m = book.get();
		stock(mc, m.asked(), at).forEach((k, s) -> {
			boolean came = m.over(k, s.there(), at);
			BlueprintMod.LOG.info("restock: {} {}", k, came ? "came" : "could not be got, tried again later");
			if (p == mine) Mind.meter.add("restock", k, came, came ? 1 : 0, (Mind.now() - from) / 20.0, 0, at);
		});
		mine = null;
	}

	private static Map<String, Minimums.Want> wants() {
		Map<String, Minimums.Want> m = new LinkedHashMap<>();
		if (!printer.supplies.isEmpty()) {
			m.put(TOOLS, new Minimums.Want(1, 1));
			m.put(FOOD, new Minimums.Want(16, 64));
			if (!Tasks.keep.containsKey(COAL)) m.put(FUEL, new Minimums.Want(16, 64));
		}
		Tasks.keep.forEach((id, n) -> {
			Item it = BlueprintAccounting.item(id);
			if (it == null || it == Items.AIR) return; // from a mod that is not there now
			boolean single = new ItemStack(it).getMaxStackSize() == 1;
			m.put(id, new Minimums.Want(n, single ? n : n + Math.min(3 * n, 512)));
		});
		return m;
	}
	/** Counted in the bag and in the marked chests as they were last seen. */
	private static Map<String, Minimums.Stock> stock(Minecraft mc, Collection<String> which, long at) {
		Map<String, Integer> all = Projects.all(mc);
		var bag = mc.player.getInventory().getNonEquipmentItems();
		Map<String, Minimums.Stock> m = new LinkedHashMap<>();
		for (String k : which) m.put(k, switch (k) {
			case TOOLS -> new Minimums.Stock(Projects.pick(bag) >= 2 && Projects.axe(bag) ? 1 : 0, 0, 0);
			case FOOD -> new Minimums.Stock(food(bag) + stored(), 0, 0);
			case FUEL -> new Minimums.Stock(all.getOrDefault(COAL, 0) + all.getOrDefault(CHARCOAL, 0), held(COAL) + held(CHARCOAL), coming(COAL, at) + coming(CHARCOAL, at));
			default -> new Minimums.Stock(all.getOrDefault(k, 0), held(k), coming(k, at));
		});
		return m;
	}
	private static int held(String id) { return Mind.reserve.byOthers(OWNER, id); }
	private static int coming(String id, long at) { return Mind.reserve.coming(Set.of(OWNER), id, at); }
	private static int food(List<ItemStack> l) {
		int n = 0;
		for (ItemStack s : l) if (!s.isEmpty() && Care.plain(s) && Care.worth(s, 16, 0) > 0) n += s.getCount();
		return n;
	}
	/** Pieces of food in the chests. */
	private static int stored() {
		int n = 0;
		for (var e : Projects.stored().entrySet()) {
			Item it = BlueprintAccounting.item(e.getKey());
			if (it != null && it != Items.AIR) n += food(List.of(new ItemStack(it))) * e.getValue();
		}
		return n;
	}
	/** The player marks an item. Returns what is wrong, or nothing. */
	static String mark(String id, String least) {
		var name = net.minecraft.resources.Identifier.tryParse(id.trim().toLowerCase(Locale.ROOT).replace(' ', '_'));
		if (name == null) return "Unknown item ID";
		Item it = BlueprintAccounting.item(name.toString());
		if (it == null || it == Items.AIR) return "Unknown item ID";
		try {
			int n = Integer.parseInt(least.trim());
			if (n < 1 || n > 4096) return "Amount 1–4096";
			Tasks.keep.put(BlueprintAccounting.id(it), n);
			return "";
		} catch (NumberFormatException e) { return "Use plain numbers"; }
	}
}
