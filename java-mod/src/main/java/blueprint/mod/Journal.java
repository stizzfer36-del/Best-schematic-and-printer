package blueprint.mod;

import blueprint.mod.core.Disk;
import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.project.*;
import blueprint.mod.core.run.Checkpoints;
import blueprint.mod.core.run.Checkpoints.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;

/**
 * The game side of core.run.Checkpoints: steps whose end can be missed (a listing, a sale, an order paid in advance, a loaded furnace, a chest that was being changed) and the job that was running, written down for this world.
 * What an earlier job or session left open is settled here as soon as the bag or the balance tells. Purchases have their own: core.market.Delivery for the workflow, Project.paying for the queue.
 */
final class Journal {
	static final String LIST = "list", SELL = "sell", ORDER = "order", FURNACE = "furnace", CHEST = "chest", JOB = "job";
	private static final Mind.Local<Checkpoints> book = new Mind.Local<>("checkpoints.jsonl", Checkpoints::new, (c, f) -> {}); // each line is on disk at once
	private Journal() {}

	private static long now() { return System.currentTimeMillis(); }
	private static String begin(String kind, String about, Map<String, Fact> before, Map<String, String> notes) {
		Checkpoints c = book.get();
		String id = c.id(kind, now());
		c.begin(id, kind, about, now(), before, notes);
		if (!c.trouble.isEmpty()) BlueprintMod.LOG.warn("checkpoints: {}", c.trouble);
		return id;
	}
	static void done(String id, String result) { if (!id.isEmpty()) book.get().done(id, result, now()); }
	static void undone(String id, String why) { if (!id.isEmpty()) book.get().undone(id, why, now()); }
	static List<Open> open(String kind) { return book.get().open(kind); }
	static boolean unsettled(String kind, String about) { return open(kind).stream().anyMatch(o -> o.about().equals(about)); }
	private static void tell(Open o, Result r, String what) {
		BlueprintMod.LOG.info("checkpoint {} {}: {} ({}), {}", o.kind(), o.about(), r.outcome(), r.why(), what);
		CommandInbox.log(what);
	}

	// ---- goods and money ----
	/** The balance as it was last read for sure, and how exactly it was told. */
	private static double known = Double.NaN, step;
	private static long knownAt;
	private static java.nio.file.Path knownFor;
	/** What it must be now. When somebody booked what was in it already and wrote it down once more, only what came after that counts. */
	private static double money() {
		double sum = 0;
		for (Ledger.Entry e : Mind.ledger.since(knownAt)) if (e.kind() != Ledger.Kind.BALANCE) sum += e.money(); else if (e.money() == known) sum = 0;
		return known + sum;
	}
	/** What went into the book since then, balances left out. */
	private static double booked(long since) {
		double sum = 0;
		for (Ledger.Entry e : Mind.ledger.since(since)) if (e.kind() != Ledger.Kind.BALANCE) sum += e.money();
		return sum;
	}
	private static int count(Minecraft mc, String id) { Item it = BlueprintAccounting.item(id); return it == null ? 0 : BlueprintAccounting.count(mc, it); }

	/** Right before the click that puts goods into the auction house: they lie in its window already and are not in the bag. */
	static String listing(Minecraft mc, String item, int n, double price) {
		int bag = count(mc, item) + n;
		goods(id -> id.equals(item) ? bag : count(mc, id)); // an earlier one first: its goods are in the bag again or they are gone
		Tasks.Task t = Tasks.active;
		boolean ours = t != null && t.work != null && t.kind == Tasks.Kind.SELL;
		return begin(LIST, item, Map.of("bag", new Fact(bag, -n, 0, true)), Map.of("n", "" + n, "price", "" + price, "text", Sell.plain(price), "for", ours ? t.project.id + "/" + t.work.id : ""));
	}
	/** Right before the goods in the /sell window are confirmed. */
	static String sale(Minecraft mc, String item, int n, double balance, double told) {
		double was = balance == known && Objects.equals(knownFor, Mind.here) ? money() : balance; // a listing may have been sold since it was read
		return begin(SELL, item, Map.of("bag", new Fact(count(mc, item) + n, -n, 0, true), "money", new Fact(was, Double.POSITIVE_INFINITY, told, false)), Map.of("n", "" + n));
	}
	/** Right before an order is created, which is paid at once. id, build: as it stands in the book of orders. counted: on the limit of that build. */
	static String order(String name, String id, String build, boolean counted, int n, double price) {
		boolean seen = !Double.isNaN(known) && Objects.equals(knownFor, Mind.here) && now() - knownAt < 30 * 60_000L;
		Map<String, Fact> before = seen ? Map.of("money", new Fact(money(), -n * price, step, true)) : Map.of();
		return begin(ORDER, name, before, Map.of("n", "" + n, "price", "" + price, "text", Sell.plain(price), "id", id, "build", build, "counted", counted ? "yes" : ""));
	}

	/** Listings whose end was not seen, settled by the bag. When it cannot tell they count as listed: nothing is put up twice. */
	static void goods(Minecraft mc) {
		if (open(LIST).isEmpty() || mc.player == null || !mc.player.isAlive() || mc.gui.screen() != null) return;
		boolean empty = true;
		for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) empty &= s.isEmpty();
		if (!empty) goods(id -> count(mc, id)); // an empty bag is that of a waiting room or of somebody who just died
	}
	private static void goods(java.util.function.ToIntFunction<String> bag) {
		for (Open o : open(LIST)) {
			Result r = Checkpoints.settle(o, Map.of("bag", (double) bag.applyAsInt(o.about())));
			int n = (int) number(o, "n");
			if (r.outcome() == Outcome.NOT_DONE) {
				tell(o, r, n + " " + o.about() + " were not put up for sale after all");
				undone(o.id(), r.why());
				continue;
			}
			boolean sure = r.outcome() == Outcome.DONE;
			Mind.ledger.add(now(), Ledger.Kind.LIST, o.about(), -n, 0, o.id(), "market", 0, (sure ? "" : "perhaps ") + "listed for " + o.note("text") + ", seen afterwards");
			String[] ours = o.note("for").split("/", 2);
			if (ours.length == 2) for (Tasks.Task t : Tasks.queue) if (t.project.id.equals(ours[0])) {
				Work w = t.project.get(ours[1]);
				if (w == null || w.over()) continue;
				t.project.asked += number(o, "price");
				w.gained += n;
				Projects.changed();
			}
			tell(o, r, n + " " + o.about() + (sure ? " are" : " are perhaps") + " up for sale for " + o.note("text"));
			done(o.id(), r.why());
		}
	}
	/** Called with every balance that is read for sure, before it goes into the book: what a sale or an order really came to. */
	static void money(Minecraft mc, double balance, double told) {
		for (Open o : open(SELL)) {
			if (Workflow.selling()) break; // it is still at it and reckons for itself
			double is = balance - booked(o.at());
			Result r = Checkpoints.settle(o, mc.player == null ? Map.of("money", is) : Map.of("money", is, "bag", (double) count(mc, o.about())));
			int n = (int) number(o, "n");
			Fact was = o.before().get("money");
			if (r.outcome() == Outcome.DONE && was != null) {
				double in = is - was.before();
				if (Mind.ledger.add(now(), Ledger.Kind.SELL, o.about(), -n, in, o.id(), "market", 0, "/sell, seen afterwards")) Workflow.earned(in);
				tell(o, r, n + " " + o.about() + " were sold for " + Sell.plain(Math.floor(in * 100) / 100));
				done(o.id(), r.why());
			} else if (r.outcome() == Outcome.NOT_DONE) {
				tell(o, r, n + " " + o.about() + " were not sold after all");
				undone(o.id(), r.why());
			} else {
				Mind.ledger.add(now(), Ledger.Kind.NOTE, o.about(), -n, 0, o.id(), "market", 0, "went into /sell, and what it brought is not known: " + r.why());
				tell(o, r, "What " + n + " " + o.about() + " brought in /sell is not known");
				done(o.id(), "given up: " + r.why());
			}
		}
		for (Open o : open(ORDER)) {
			if (MarketActions.busy()) break; // the server may still answer
			Result r = Checkpoints.paid(o, balance - booked(o.at()), told);
			int n = (int) number(o, "n");
			String text = n + " " + o.about() + " at " + o.note("text") + " each";
			if (r.outcome() == Outcome.DONE) Mind.ledger.add(now(), Ledger.Kind.ORDER, o.about(), n, -n * number(o, "price"), o.id(), "market", 0, "paid in advance, " + o.note("text") + " each, seen in the balance");
			if (r.outcome() != Outcome.UNKNOWN && !o.note("id").isEmpty()) Shop.settled(o.note("build"), o.note("id"), n, number(o, "price"), o.at(), r.outcome() == Outcome.DONE, o.note("counted").equals("yes"));
			if (r.outcome() == Outcome.UNKNOWN) Mind.ledger.add(now(), Ledger.Kind.NOTE, o.about(), n, 0, o.id(), "market", 0, "perhaps ordered at " + o.note("text") + " each: " + r.why());
			tell(o, r, r.outcome() == Outcome.DONE ? "The order for " + text + " stands" : r.outcome() == Outcome.NOT_DONE ? "The order for " + text + " was not created" : "Whether the order for " + text + " stands is not known: look at your orders");
			if (r.outcome() == Outcome.NOT_DONE) undone(o.id(), r.why()); else done(o.id(), r.why());
		}
		known = balance;
		step = told;
		knownAt = now() + 1; // the balance itself and what was settled by it are in the book by then
		knownFor = Mind.here;
	}
	private static double number(Open o, String key) { try { return Double.parseDouble(o.note(key)); } catch (NumberFormatException e) { return 0; } }

	// ---- furnaces and chests ----
	/** Right before the first piece goes into a furnace. Survival.adopt() finds it again. */
	static String furnace(BlockPos at, BlockPos feet, Item result, int n) {
		return begin(FURNACE, BlueprintAccounting.id(result), Map.of(), Map.of("at", Projects.text(at), "feet", Projects.text(feet), "n", "" + n, "dim", dimension(Minecraft.getInstance())));
	}
	static int pieces(Open o) { return Math.clamp((int) number(o, "n"), 1, 64); }
	/** In the dimension the player is in. */
	static boolean near(Open o, Minecraft mc) { return o.note("dim").equals(dimension(mc)); }
	/** Right before the first piece is moved at a chest: until its contents are read again, what is remembered of it is not to be trusted. */
	static String chest(BlockPos at) { return begin(CHEST, Projects.text(at), Map.of(), Map.of()); }

	private static Object level;
	private static int here;
	/** Every client tick, after the queue of this world was read. Once a second, and not before the bag is really there. */
	static void tick(Minecraft mc) {
		if (mc.level == null || mc.player == null || Mind.here == null) return;
		if (level != mc.level) { level = mc.level; here = 0; }
		if (++here < 100 || here % 20 != 0 || MarketActions.busy() || BlueprintMod.printer.on()) return;
		goods(mc);
	}

	// ---- the job that was running ----
	private static String job = "";
	private static long noted;
	private static String dimension(Minecraft mc) { return mc.level == null ? "" : mc.level.dimension().identifier().toString(); }
	/** A job began. what: how it could be put into the queue once more; null when it is in the queue already or cannot be. The workflow has a file of its own. */
	static void started(String text, Saved.Entry what) {
		for (Open o : open(JOB)) if (near(o, Minecraft.getInstance())) done(o.id(), "another job was begun");
		job = "";
		if (WorkflowPlugins.active()) return;
		job = begin(JOB, text, Map.of(), Map.of("dim", dimension(Minecraft.getInstance()), "entry", what == null ? "" : Disk.GSON.toJson(what)));
		noted = 0;
	}
	/** Which object it is at. Not more often than every ten seconds: it goes back and forth between them. */
	static void at(String object) {
		if (job.isEmpty() || now() - noted < 10_000) return;
		noted = now();
		book.get().note(job, "object", object, noted);
	}
	/** It came to an end by itself, or the player stopped it. When the connection or the world went away it stays open, as after a crash. */
	static void ended(String why) {
		if (!job.isEmpty() && !Set.of("disconnected", "the world changed", "joined a server").contains("" + why)) done(job, why);
		job = "";
	}
	/** After the queue of this world was read: the job that was cut off. It goes into the queue when it is not in there, and like all of that it waits for Run. Null: there was none. */
	static String cutOff(Minecraft mc) {
		String said = null;
		for (Open o : open(JOB)) {
			if (o.id().equals(job) || !near(o, mc)) continue;
			said = o.about() + (o.note("object").isEmpty() ? "" : ", object " + o.note("object"));
			if (!o.note("entry").isEmpty()) try {
				Tasks.Task t = Tasks.Task.of(Disk.GSON.fromJson(o.note("entry"), Saved.Entry.class));
				if (Tasks.queue.stream().noneMatch(q -> q.kind == t.kind && Objects.equals(q.a, t.a) && Objects.equals(q.b, t.b) && (q.spot == null ? t.spot == null : t.spot != null && q.spot.key().equals(t.spot.key())))) Tasks.queue.addFirst(t);
			} catch (RuntimeException e) { BlueprintMod.LOG.warn("the last job cannot be put into the queue: {}", e.getMessage()); }
			done(o.id(), "told and offered in the queue");
			Projects.changed();
		}
		return said;
	}
	static Saved.Entry build(Placement p) {
		Saved.Entry e = new Saved.Entry();
		e.kind = Tasks.Kind.BUILD.name();
		e.spot = Projects.spot(p);
		return e.spot.file.isEmpty() ? null : e;
	}
	static Saved.Entry dig(BlockPos a, BlockPos b) {
		Saved.Entry e = new Saved.Entry();
		e.kind = Tasks.Kind.EXCAVATE.name();
		e.a = Projects.text(a);
		e.b = Projects.text(b);
		return e;
	}
}
