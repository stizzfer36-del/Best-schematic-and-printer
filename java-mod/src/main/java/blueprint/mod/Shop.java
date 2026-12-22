package blueprint.mod;

import blueprint.mod.core.market.*;
import blueprint.mod.shop.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.*;
import net.fabricmc.fabric.api.client.screen.v1.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;

/**
 * Buys missing material in the shops of the player's own server, with his money in the game and never for more than he said. Off until he switches it on, per server.
 * The learning is in the package shop, the eyes and hands in ShopHands; here are the settings, the limit of each build, what is remembered per server, and the gates.
 */
public final class Shop {
	private final Path dir, log; private final Printer printer; private String server = ""; private JsonObject file = new JsonObject(); private Known known = new Known();
	private final ShopHands hands = new ShopHands(this::write); private Shopper shopper; private String shopperFor = ""; private long listed; private List<Shopper.Line> list = List.of(); private Teacher teacher; private boolean hearing;
	/** What the last run has to say, for the menu. */
	public List<String> answer = List.of(); /** Opens the menu again when a run that was started there is over. */ private boolean back; /** Starts after the menu is really gone. */ private Runnable next;

	Shop(Path dir, Path log, Printer printer) { this.dir = dir; this.log = log; this.printer = printer; }

	// ---- settings, per server ----
	private String here() { var p = BlueprintMod.permission.here(); return p == null ? "" : p.id(); }
	private void open() {
		String id = here(); if (id.equals(server)) return; server = id; file = new JsonObject(); known = new Known(); shopper = null; list = List.of(); teacher = null; answer = List.of(); if (id.isEmpty()) return; Path f = path();
		try { if (Files.exists(f)) { file = JsonParser.parseString(Files.readString(f)).getAsJsonObject(); if (file.has("shop")) known = Known.of(file.getAsJsonObject("shop")); } } catch (Exception e) { BlueprintMod.LOG.warn("Could not read {}: the shop is off and has to be learned again", f, e); file = new JsonObject(); known = new Known(); file.addProperty("unreadable", true); try { Files.copy(f, f.resolveSibling(f.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING); } catch (java.io.IOException x) { BlueprintMod.LOG.warn("copy", x); } }
	}
	private Path path() { return dir.resolve(server.replaceAll("[^A-Za-z0-9._-]", "_") + ".json"); }
	/** A limit that cannot be written down must not be spent. */
	private void save() {
		file.add("shop", known.json()); try { Files.createDirectories(dir); Path f = path(), t = f.resolveSibling(f.getFileName() + ".tmp"); Files.writeString(t, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(file)); Files.move(t, f, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
		catch (java.io.IOException e) { BlueprintMod.LOG.error("Could not save the shop file", e); throw new Shopper.Halt("the file with the limit cannot be written: " + e.getMessage()); }
	}
	private void put(String key, boolean v) { open(); if (server.isEmpty()) return; file.addProperty(key, v); try { save(); } catch (Shopper.Halt e) { file.remove(key); answer = List.of("Not saved: " + e.getMessage()); } }
	private boolean get(String key) { open(); return file.has(key) && file.get(key).getAsBoolean(); }
	/** May it use shops here at all? */
	public boolean on() { return get("on"); } public void on(boolean yes) { if (!yes && printer.shopping()) printer.stop("the shop was switched off"); put("on", yes); if (!yes) showing(false); }
	/** Buy by itself when something runs out while building, within the same limit. */
	public boolean restock() { return get("restock"); } public void restock(boolean yes) { put("restock", yes); }
	/** Place orders for what nobody sells? */
	public boolean orders() { return get("orders"); } public void orders(boolean yes) { put("orders", yes); }
	/** The orders that are out in this world. The settings of older versions held them for each build; they are taken over once. */
	static final Mind.Local<OrderBook> book = new Mind.Local<>("orders.json", OrderBook::load, OrderBook::save);
	/** Ordered for this build and counted on, by item. */
	private Map<String, Integer> outstanding() { old(); Map<String, Integer> m = book.get().coming(job(), System.currentTimeMillis()); tell(m); return m; }
	private void old() {
		JsonObject b = build(false); if (b == null || !b.has("ordered")) return;
		try { for (var e : b.getAsJsonObject("ordered").entrySet()) book.get().adopt(job(), e.getKey(), e.getValue().getAsInt(), System.currentTimeMillis()); b.remove("ordered"); save(); }
		catch (java.io.IOException | RuntimeException e) { BlueprintMod.LOG.warn("older orders not taken over: {}", e.toString()); }
	}
	private final Set<String> told = new HashSet<>();
	/** What is on its way to the loaded build is not to be got or bought once more by anybody else for it; what has come or will not come is no longer counted on. */
	private void tell(Map<String, Integer> coming) {
		Placement p = BlueprintMod.placement;
		if (p == null || p.file == null) return;
		String who = Projects.site(Projects.spot(p)), at = "order " + who + " ";
		told.removeIf(id -> { if (id.startsWith(at) && !coming.containsKey(id.substring(at.length()))) { Mind.reserve.over(id); return true; } return false; });
		coming.forEach((id, n) -> { Mind.reserve.expect(at + id, who, id, n, System.currentTimeMillis() + 7 * 86_400_000L); told.add(at + id); });
	}
	/** The orders are kept in their book and outlast the game: said once more before somebody plans with what is coming. */
	void tellOrders() { outstanding(); }
	/** Fetches what earlier orders brought. */
	private void collect(Shopper s) {
		old(); OrderBook b = book.get(); String job = job(); Map<String, Integer> o = b.open(job); if (o.isEmpty()) return; Map<String, Integer> came = s.collect(o);
		try { b.fetched(job, came, System.currentTimeMillis()); outstanding(); /* it is in the bag now and no longer on its way */ } catch (java.io.IOException e) { throw new Shopper.Halt("the file with the orders cannot be written: " + e.getMessage()); }
	}
	/** Every order goes into the book before the click that pays for it. until: when it is needed, 0 when it does not matter. */
	private Shopper ordering(Shopper s, long until) {
		OrderBook b = book.get(); String job = job(); OrderBook.Order[] sent = {null}; Orders.Order[] of = {null}; // one that failed before its last click must not take an unsure one before it out of the book
		s.sending = o -> { of[0] = o; try { sent[0] = b.send(job, o.id(), o.n(), o.price(), o.total(), System.currentTimeMillis(), until); } catch (java.io.IOException e) { throw new Shopper.Halt("the file with the orders cannot be written: " + e.getMessage()); } };
		s.dropped = o -> { if (of[0] != o) return; try { b.drop(sent[0]); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); } sent[0] = null; };
		s.ordered = o -> { try { b.stands(sent[0]); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); } sent[0] = null; Mind.ledger.add(System.currentTimeMillis(), Ledger.Kind.ORDER, o.id(), o.n(), -o.total(), "", "shop", 0, "paid in advance, " + Shopper.money(o.price()) + " each"); };
		return s;
	}
	/** For the workflow: what it can count on, whether it is time to look for it, and that nothing else is left to do. */
	Map<String, Integer> coming() { return outstanding(); }
	boolean due(long gap) { return why() == null && book.get().due(job(), System.currentTimeMillis(), gap); }
	void hurry(long until) { book.get().hurry(job(), until); }
	/** Orders of this build that the player should look after, in words. */
	List<String> late() { long now = System.currentTimeMillis(); return book.get().flagged(job(), now).stream().map(o -> OrderBook.say(o, called(o.item), now)).toList(); }
	/** Money that went without the shop, for an order from the console: it counts on the limit of the build as well. False: that cannot be written down, so nothing may be paid. */
	boolean count(String job, double v) {
		open(); JsonObject all = file.getAsJsonObject("builds"), b = all == null ? null : all.getAsJsonObject(job); if (b == null) return true;
		double was = b.has("spent") ? b.get("spent").getAsDouble() : 0; b.addProperty("spent", Math.max(0, was + v));
		try { save(); return true; } catch (Shopper.Halt e) { b.addProperty("spent", was); BlueprintMod.LOG.warn("shop: {}", e.getMessage()); return false; }
	}
	/** The balance told how an order ended whose end was not seen: the book and the limit of its build follow. */
	static void settled(String build, String id, int n, double each, long at, boolean made, boolean counted) {
		try { if (book.get().settle(build, id, n, each, at, made) && counted) BlueprintMod.shop.count(build, made ? n * each : -n * each); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); }
		BlueprintMod.shop.outstanding();
	}
	/** The name of something that was ordered; an order from the console may be for a name nobody knows. */
	private static String called(String id) { var i = net.minecraft.resources.Identifier.tryParse(id); return i == null || !BuiltInRegistries.ITEM.containsKey(i) ? id : name(id); }
	/** A line of the server about an own order. */
	static void heard(String line) {
		try { OrderBook.Order o = book.get().told(line, Shop::called, System.currentTimeMillis()); if (o != null) CommandInbox.log("order for " + o.n + " " + called(o.item) + ": " + (o.open() ? "filled, to be fetched" : "over")); if (o != null) BlueprintMod.shop.outstanding(); }
		catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); }
	}
	/** Goes through the places where filled orders are kept. Costs nothing. */
	boolean gather() {
		showing(false); String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; } answer = List.of();
		boolean ok = printer.errand(null, j -> { begin(j); try { Shopper s = new Shopper(hands, known, new Purse(0, 0)); s.gate = this::why; Map<String, Integer> before = book.get().open(job()); collect(s); Map<String, Integer> left = book.get().open(job()); List<String> l = new ArrayList<>(); before.forEach((i, n) -> l.add((n - left.getOrDefault(i, 0)) + " of " + n + " " + called(i))); answer = List.of("Orders brought " + String.join(", ", l)); return answer.getFirst(); } catch (Shopper.Halt e) { hands.leave(); answer = List.of("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); } finally { end(); } });
		if (!ok) answer = List.of("Cannot start: " + printer.status); return ok;
	}
	/** Null when an order can be placed here: the player allows it and showed how. */
	String noOrder() { String no = why(); return no != null ? no : !orders() ? "orders are switched off" : known().is("order way") == null ? "nobody showed me how to order" : null; }
	/** Orders this for the loaded build, within its limit. until: from then on it is not waited for. */
	boolean order(String id, int n, double each, long until) {
		showing(false); double all = Math.round(each * n * 100) / 100.0; String no = noOrder(); if (no == null && (all > room() || each > highest())) no = "over the limit"; if (no == null && outstanding().containsKey(id)) no = "it is ordered already";
		if (no != null) { answer = List.of("Not possible: " + no); return false; } answer = List.of(); Orders.Order o = new Orders.Order(id, name(id), n, each, all);
		boolean ok = printer.errand(null, j -> { begin(j); try { Shopper s = ordering(new Shopper(hands, known, purse(all + .01, true)), until); s.gate = this::why; boolean made = s.order(o); answer = List.of(made ? "Ordered " + n + " " + o.name() + " at " + Shopper.money(each) + " each" + (s.problems.isEmpty() ? "" : ", " + String.join(", ", s.problems)) : String.join(", ", s.problems)); return answer.getFirst(); } catch (Shopper.Halt e) { hands.leave(); answer = List.of("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); } finally { end(); } });
		if (!ok) answer = List.of("Cannot start: " + printer.status); return ok;
	}
	/** How far the player trusts it with this build. */
	public double limit() { JsonObject b = build(false); return b == null || !b.has("limit") ? 0 : b.get("limit").getAsDouble(); }
	/** The owner's highest price for one piece of anything, for this build; NaN: not set, then the price on the list + 25 %. */
	public double highest() { JsonObject b = build(false); return b == null || !b.has("highest") ? Double.NaN : b.get("highest").getAsDouble(); }
	public void highest(String s) { JsonObject b = build(true); if (b == null) return; double v = parse(s); if (s.isBlank() || v <= 0) b.remove("highest"); else b.addProperty("highest", v); try { save(); } catch (Shopper.Halt e) { answer = List.of(e.getMessage()); } }
	public void limit(double v) { JsonObject b = build(true); if (b == null) return; b.addProperty("limit", Math.max(0, v)); try { save(); } catch (Shopper.Halt e) { b.addProperty("limit", 0); answer = List.of(e.getMessage()); } }
	public double spent() { JsonObject b = build(false); return b == null || !b.has("spent") ? 0 : b.get("spent").getAsDouble(); }
	/** Begins a new limit for this build: what was spent before does not count any more, only what is still tied up in orders. */
	public void again() { JsonObject b = build(true); if (b != null && !printer.on()) { double tied = book.get().tied(job(), System.currentTimeMillis()); b.addProperty("spent", tied); if (tied > 0) answer = List.of(Shopper.money(tied) + " of the new limit is in orders that did not come yet"); try { save(); } catch (Shopper.Halt e) { answer = List.of(e.getMessage()); } } }
	/** The name of the loaded build in the settings and in the book of orders. */
	static String job() { Placement p = BlueprintMod.placement; return p == null || p.file == null ? "" : p.file.getFileName() + " at " + p.origin.toShortString(); }
	/** The limit belongs to a blueprint in its place. */
	private JsonObject build(boolean make) {
		open(); Placement p = BlueprintMod.placement; if (server.isEmpty() || p == null) return null; String k = job(); if (!file.has("builds")) { if (!make) return null; file.add("builds", new JsonObject()); } JsonObject all = file.getAsJsonObject("builds"); if (!all.has(k)) { if (!make) return null; all.add(k, new JsonObject()); } return all.getAsJsonObject(k);
	}
	/** Null when it may buy here, otherwise why not. */
	public String why() { if (!on()) return "the shop is switched off"; if (!BlueprintMod.permission.allowed()) return "the Printer is not allowed here"; return null; }
	public List<String> learned() { open(); return known.told(); } Known known() { open(); return known; } Shopper shopper() { return shopper; } ShopHands hands() { return hands; }
	public void forget() { open(); known = new Known(); shopper = null; list = List.of(); save(); }

	/** Only for tests: this is missing, whatever the blueprint says. */ List<Shopper.Wish> pretend; /** Only for tests: no order is on its way. */ void noOrders() { outstanding(); try { book.get().forget(job(), null, System.currentTimeMillis()); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); } }

	// ---- the book, and what others may know ----
	private int booked;
	/** Every purchase goes into the book the moment it is counted. job: what it was for; the same job can be asked for later. */
	private Shopper booking(Shopper s, String job) {
		s.till = (id, n, cost, seen) -> Mind.ledger.add(System.currentTimeMillis(), n > 0 ? Ledger.Kind.BUY : Ledger.Kind.LOSS, id, n, -cost, "shop-" + System.currentTimeMillis() + "-" + ++booked, job, 0, n > 0 ? seen ? "" : "price not seen to go, the worst case" : id.isEmpty() ? "the balance fell by this much more than was counted" : "paid for, nothing came");
		return s;
	}
	private static void balance(Double v, Shopper s) { if (v != null) MarketActions.balance(v, s.step, s.sure, "read by the shop"); }
	/** How the last purchase of a workflow ended. spent: worst case where it was not seen. trouble: why it stopped, or empty. */
	record Report(String job, Map<String, Integer> got, double spent, Double before, Double after, String trouble) {}
	private volatile Report report; /** Null while the purchase of this job has not ended, or never began. */ Report report(String job) { Report r = report; return r != null && r.job.equals(job) ? r : null; }
	/** What the last look of a workflow found of this thing; null when it was not looked for. */
	Quote quote(String id) {
		Shopper s = shopper; Shopper.Seen w = s == null || !shopperFor.equals("remote:" + server) ? null : s.looked(id); if (w == null) return null;
		return new Quote(id, s.shown(id).stream().map(x -> new Lot(x.count(), x.price(), x.shelf(), x.stock())).toList(), s.lookedAt, w.pages(), w.end(), w.cheapest(), s.each());
	}
	/** Looks through the places where a shop keeps what it could not hand over, and takes what was paid for. Costs nothing. */
	boolean claim(String id, int n) {
		showing(false); String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; } answer = List.of();
		boolean ok = printer.errand(null, j -> { begin(j); try { Shopper s = new Shopper(hands, known, new Purse(0, 0)); s.gate = this::why; int came = s.collect(Map.of(id, n)).getOrDefault(id, 0); answer = List.of("Fetched " + came + " " + name(id)); return answer.getFirst(); } catch (Shopper.Halt e) { hands.leave(); answer = List.of("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); } finally { end(); } });
		if (!ok) answer = List.of("Cannot start: " + printer.status); return ok;
	}

	// ---- the two buttons ----
	/** What is missing for the visible part of the blueprint, less what he carries. */
	private List<Shopper.Wish> missing() {
		Map<String, Integer> way = outstanding(); if (pretend != null) return pretend.stream().map(x -> new Shopper.Wish(x.id(), x.name(), x.need() - way.getOrDefault(x.id(), 0))).filter(x -> x.need() > 0).toList();
		Minecraft mc = Minecraft.getInstance(); List<Shopper.Wish> l = new ArrayList<>(); BlueprintMod.placement.materials(mc.level).forEach((i, n) -> { int have = 0; for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (BlueprintAccounting.serves(s, i)) have += s.getCount(); String id = BuiltInRegistries.ITEM.getKey(i).toString(); have += way.getOrDefault(id, 0); if (n > have && i != Items.WATER_BUCKET) l.add(new Shopper.Wish(id, new ItemStack(i).getHoverName().getString(), n - have)); }); return l;
	}
	/** Looks what is for sale. Costs nothing. */
	public boolean find() { return errand(false); }
	/** Buys what is on the list that was shown. */
	public boolean buy() { if (!ready()) { answer = List.of("Look for prices first"); return false; } return errand(true); }
	/** There is a list for this blueprint, and it is fresh. */
	public boolean ready() { return shopper != null && shopperFor.equals(key()) && System.currentTimeMillis() - listed < 600_000 && (list.stream().anyMatch(l -> l.can() > 0) || !shopper.orders.isEmpty()) && limit() > spent(); }
	private String key() { Placement p = BlueprintMod.placement; return p == null ? "" : server + p.file + p.origin; }
	public List<Shopper.Line> list() { return list; }

	private boolean errand(boolean buy) {
		String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; } if (BlueprintMod.placement == null) { answer = List.of("Load a blueprint first"); return false; } if (buy && limit() <= spent()) { answer = List.of("The limit for this build is used up"); return false; } showing(false); List<Shopper.Wish> w = missing(); if (w.isEmpty() && (buy || book.get().open(job()).isEmpty())) { answer = List.of(outstanding().isEmpty() ? "Nothing is missing" : "Everything that is missing is ordered"); return false; }
		answer = List.of(); boolean ok = printer.errand(BlueprintMod.placement, j -> buy ? buying(j, w) : looking(j)); if (!ok) answer = List.of(printer.status); back = ok; return ok;
	}
	/** What may still be spent for the loaded build; without a limit of the player nothing is in the way here, and whoever buys brings a cap of his own. */
	double room() { double l = limit(); return l > 0 ? Math.max(0, l - spent()) : Double.POSITIVE_INFINITY; }
	private Purse purse() { return purse(limit()); }
	/** Counts on the loaded build, up to this sum. The place where it is written down stays the same to the end. */
	private Purse purse(double most) { JsonObject b = build(true); return new Purse(most, spent()) { private double told = spent(); @Override protected void save() { if (b == null) throw new Shopper.Halt("there is no build to count the money for"); /* only what this purse took: an order may have been counted beside it */ b.addProperty("spent", Math.max(0, (b.has("spent") ? b.get("spent").getAsDouble() : 0) + spent() - told)); told = spent(); Shop.this.save(); } }; }
	/** forBuild: it counts on the limit of the loaded build as every purchase from the menu does, and takes no more than is left of that. Otherwise only the cap holds. */
	private Purse purse(double cap, boolean forBuild) { double most = Math.max(0, cap); return forBuild ? purse(spent() + Math.min(most, room())) : new Purse(most, 0); }
	private void begin(Printer.Job j) { hands.j = j; hands.fresh(); hearing = true; }
	private void end() { hearing = false; hands.j = null; remember(); }
	/** What was learned goes into the file of this server. */
	void remember() { if (!server.isEmpty() && known.dirty()) try { save(); known.saved(); } catch (Shopper.Halt e) { BlueprintMod.LOG.warn("shop: {}", e.getMessage()); } }
	private String looking(Printer.Job j) {
		begin(j); shopper = ordering(booking(new Shopper(hands, known, purse()), "shop"), 0); shopper.highest = highest(); shopper.gate = this::why; shopper.ordering = orders(); shopperFor = key(); try { collect(shopper); List<Shopper.Wish> w = missing(); list = shopper.list(w); balance(shopper.balance, shopper); listed = System.currentTimeMillis(); answer = text(w); return "prices found, see the list in the menu"; } catch (Shopper.Halt e) { hands.leave(); list = List.of(); answer = List.of("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); } finally { end(); }
	}
	private String buying(Printer.Job j, List<Shopper.Wish> w) {
		begin(j); List<String> l = new ArrayList<>(); try { double had = spent(); shopper.purse(purse()); shopper.highest = highest(); shopper.ordering = orders(); /* all may have changed since the list was made: a limit, a purchase while building, the switch for orders */ Map<String, Integer> left = shopper.buy(w); balance(shopper.after, shopper); l.add("Bought for " + Shopper.money(spent() - had) + ", " + Shopper.money(limit() - spent()) + " of the limit left"); shopper.got.forEach((i, n) -> l.add("  " + name(i) + ": " + n)); shopper.placed.forEach(o -> l.add("  ordered: " + o.n() + " " + o.name() + " at " + Shopper.money(o.price()) + " each. Look for prices again later, then I fetch it")); left.forEach((i, n) -> l.add("! " + name(i) + ": " + n + " still missing")); shopper.problems.forEach(p -> l.add("! " + p)); l.addAll(shopper.held); if (shopper.before != null) l.add("Balance: " + Shopper.money(shopper.before) + " before" + (shopper.after != null ? ", " + Shopper.money(shopper.after) + " after" : "")); return l.getFirst().toLowerCase(Locale.ROOT); }
		catch (Shopper.Halt e) { hands.leave(); l.add("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); } finally { answer = l; list = List.of(); end(); }
	}
	/** For the local command inbox: check the balance using the same Shopper code the shop uses, without needing a blueprint. */
	public boolean remoteBalance() {
		showing(false); String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; }
		answer = List.of();
		boolean ok = printer.errand(null, j -> {
			begin(j);
			try {
				Shopper s = new Shopper(hands, known, new Purse(0, 0)); shopper = s; s.gate = this::why;
				Double b = s.readBalance(); balance(b, s); answer = List.of(b == null ? "Balance not seen" : "Balance: " + Shopper.money(b)); write("balance", answer.getFirst()); return answer.getFirst();
			} catch (Shopper.Halt e) { hands.leave(); answer = List.of("Stopped: " + e.getMessage()); return "shop: " + e.getMessage(); }
			finally { end(); }
		});
		if (!ok) answer = List.of("Cannot start: " + printer.status); return ok;
	}
	/** For the local command inbox: run the mod's own price lookup and buying for these wishes, independent of a blueprint, within cap. */
	public boolean remote(List<Shopper.Wish> wishes, boolean buy, double cap) { return remote(wishes, buy, cap, false); }
	/** forBuild: it is for the loaded blueprint. Then it counts on the limit of that build besides the cap, and keeps to the highest price of the player. Not for somebody who counts it on the same limit himself. */
	boolean remote(List<Shopper.Wish> wishes, boolean buy, double cap, boolean forBuild) { return remote(wishes, buy, cap, forBuild, buy && !forBuild ? Exposed.goods(Minecraft.getInstance()) : null); }
	/** share: what is not for the running build may take less of each thing; null when nothing holds it back. */
	boolean remote(List<Shopper.Wish> wishes, boolean buy, double cap, boolean forBuild, Exposed share) {
		showing(false); String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; }
		if (wishes.isEmpty()) { answer = List.of("No item to look for"); return false; }
		if (buy && forBuild && room() <= 0) { answer = List.of("The limit for this build is used up"); return false; }
		answer = List.of(); list = List.of(); shopperFor = ""; // what a look that ends early has seen is not a price list
		boolean ok = printer.errand(null, j -> {
			begin(j); List<String> l = new ArrayList<>(); Purse p = purse(cap, forBuild); double had = p.spent();
			try {
				Shopper s = booking(new Shopper(hands, known, p), "remote"); shopper = s; s.highest = forBuild ? highest() : Double.NaN; s.gate = this::why; s.ordering = false;
				List<Shopper.Line> priced = s.list(wishes); balance(s.balance, s); list = priced; listed = System.currentTimeMillis(); shopperFor = "remote:" + server;
				l.add((s.balance == null ? "Balance not seen" : "Balance: " + Shopper.money(s.balance)) + ", order cap " + Shopper.money(cap) + ": cap covers " + s.fitTotal + " / " + s.needTotal + " items for about " + Shopper.money(s.fitCost));
				for (Shopper.Line x : priced) l.add((x.can() >= x.need() ? "  " : "! ") + x.name() + ": " + x.can() + " / " + x.need() + (x.can() == 0 ? "" : " for " + Shopper.money(x.cost()) + ", one at most " + Shopper.money(x.highest())));
				if (buy) {
					if (forBuild) { double gone = p.spent() - had; p = purse(cap - gone, true); had = p.spent() - gone; s.purse(p); } // the balance may just have told how an earlier order ended
					List<String> cut = new ArrayList<>(); List<Shopper.Wish> some = wishes;
					if (share != null) { double most = share.cap(wishes, cap); if (most < cap && !forBuild) s.purse(p = purse(most, false)); some = share.cut(wishes, this::quote, cap, cut); }
					Map<String, Integer> left = some.isEmpty() ? Map.of() : s.buy(some); balance(s.after, s);
					l.add("Bought for " + Shopper.money(p.spent() - had) + ", " + Shopper.money(p.left()) + " of the cap left"); l.addAll(cut);
					s.got.forEach((i, n) -> l.add("  " + name(i) + ": " + n));
					left.forEach((i, n) -> l.add("! " + name(i) + ": " + n + " still missing"));
					s.problems.forEach(pb -> l.add("! " + pb));
					if (s.before != null) l.add("Balance: " + Shopper.money(s.before) + " before" + (s.after != null ? ", " + Shopper.money(s.after) + " after" : ""));
					write("remote buy", String.join(" | ", l));
				}
				answer = List.copyOf(l); return buy ? l.getFirst().toLowerCase(Locale.ROOT) : "prices found";
			} catch (Shopper.Halt e) { hands.leave(); l.add("Stopped: " + e.getMessage()); answer = List.copyOf(l); return "shop: " + e.getMessage(); }
			finally { end(); }
		});
		if (!ok) answer = List.of("Cannot start: " + printer.status); return ok;
	}
	/** Buys from the lots of the last remote price scan, without browsing the market again unless a listing changed. */
	public boolean remoteBuy(List<Shopper.Wish> wishes, double cap) { return remoteBuy(wishes, cap, "remote", false); }
	/** job: under this name it stands in the book, and report() tells how it ended. forBuild: as in remote(). */
	boolean remoteBuy(List<Shopper.Wish> wishes, double cap, String job, boolean forBuild) {
		showing(false); String no = why(); if (no != null) { answer = List.of("Not possible: " + no); return false; }
		if (wishes.isEmpty()) { answer = List.of("No item to buy"); return false; }
		if (forBuild && room() <= 0) { answer = List.of("The limit for this build is used up"); return false; }
		answer = List.of(); report = null;
		Shopper cached = shopper; boolean reuse = cached != null && shopperFor.equals("remote:" + server) && wishes.stream().allMatch(w -> cached.knows(w.id()));
		boolean ok = printer.errand(null, j -> {
			begin(j); List<String> l = new ArrayList<>(); Purse p = purse(cap, forBuild); double had = p.spent(); Shopper s = reuse ? cached : new Shopper(hands, known, p); booking(s, job); String trouble = "";
			try {
				s.gate = this::why; s.ordering = false; s.highest = forBuild ? highest() : Double.NaN;
				if (reuse) { s.purse(p); s.freshReport(); s.before = s.after = null; }
				else { shopper = s; shopperFor = ""; s.list(wishes); shopperFor = "remote:" + server; }
				Map<String, Integer> left = s.buy(wishes);
				l.add("Bought for " + Shopper.money(p.spent() - had) + ", " + Shopper.money(p.left()) + " of the cap left");
				s.got.forEach((i, n) -> l.add("  " + name(i) + ": " + n));
				left.forEach((i, n) -> l.add("! " + name(i) + ": " + n + " still missing"));
				s.problems.forEach(pb -> l.add("! " + pb));
				if (s.before != null) l.add("Balance: " + Shopper.money(s.before) + " before" + (s.after != null ? ", " + Shopper.money(s.after) + " after" : ""));
				answer = List.copyOf(l); return l.getFirst().toLowerCase(Locale.ROOT);
			} catch (Shopper.Halt e) { hands.leave(); trouble = e.getMessage(); l.add("Stopped: " + trouble); answer = List.copyOf(l); return "shop: " + e.getMessage(); }
			finally { if (!j.dead) { report = new Report(job, new TreeMap<>(s.got), p.spent() - had, s.before, s.after, trouble); balance(s.after, s); } end(); }
		});
		if (!ok) answer = List.of("Cannot start: " + printer.status);
		return ok;
	}
	/** While building: something ran out. Only inside the same limit. True when some came. */
	boolean fetch(Printer.Job j) {
		Item i = j.shortOf; if (i == null) return false; if (!restock() || why() != null || limit() <= spent() || i == Items.WATER_BUCKET) return false; String id = BuiltInRegistries.ITEM.getKey(i).toString(); int had = j.count(i); j.settleSent(); j.releaseAll(); boolean cared = j.caring; begin(j); j.caring = j.shopping = true;
		try { Shopper s = booking(new Shopper(hands, known, purse()), "restock"); s.highest = highest(); s.gate = this::why; collect(s); List<Shopper.Wish> w = new ArrayList<>(missing()); w.removeIf(x -> !x.id().equals(id)); if (!w.isEmpty()) { s.list(w); s.buy(w); } else if (j.count(i) <= had) s.problems.add(name(id) + " is ordered and has not come yet"); s.problems.forEach(p -> printer.problems.add("shop: " + p)); s.held.forEach(p -> printer.problems.add("shop: " + p.trim())); } catch (Shopper.Halt e) { hands.leave(); printer.problems.add("shop: " + e.getMessage()); write("stopped", e.getMessage()); } finally { j.caring = cared; j.shopping = false; end(); } if (j.count(i) <= had) return false; j.shortOf = null; j.shortBy = 0; printer.problems.removeIf(s -> s.startsWith("stairs need")); return true;
	}
	private static String name(String id) { return new ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id))).getHoverName().getString(); }
	private List<String> text(List<Shopper.Wish> w) {
		List<String> l = new ArrayList<>(); double all = 0; long need = 0, can = 0;
		for (Shopper.Line x : list) {
			all += x.cost(); need += x.need(); can += x.can(); double pct = x.need() == 0 ? 0 : 100.0 * x.can() / x.need();
			l.add((x.can() >= x.need() ? "  " : "! ") + x.name() + ": " + x.can() + " / " + x.need() + " (" + String.format(Locale.ROOT, "%.0f", pct) + "%)" + (x.can() == 0 ? "" : " for " + Shopper.money(x.cost()) + ", one at most " + Shopper.money(x.highest())));
		}
		for (Orders.Order o : shopper.orders) { all += o.total(); l.add("  order: " + o.n() + " " + o.name() + " at " + Shopper.money(o.price()) + " each, " + Shopper.money(o.total()) + " in advance"); } outstanding().forEach((i, n) -> l.add("  on its way: " + n + " " + called(i))); late().forEach(x -> l.add("! " + x));
		int volume = BlueprintMod.placement == null ? 0 : BlueprintMod.placement.visible.size(); double money = Math.max(0, limit() - spent());
		String bal = shopper.balance == null ? "balance not seen" : "balance " + Shopper.money(shopper.balance);
		l.addFirst("For sale now, altogether " + Shopper.money(all) + ". Build volume: " + volume + " blocks in view, " + need + " missing items across " + list.size() + " materials; this list covers " + can + " (" + String.format(Locale.ROOT, "%.0f", need == 0 ? 0 : 100.0 * can / need) + "%) for " + Shopper.money(all) + ". " + Character.toUpperCase(bal.charAt(0)) + bal.substring(1) + ", your limit leaves " + Shopper.money(money) + ", spent " + Shopper.money(spent()) + ": the money covers " + shopper.fitTotal + " / " + need + " missing items (" + String.format(Locale.ROOT, "%.0f", need == 0 ? 0 : 100.0 * shopper.fitTotal / need) + "%) for about " + Shopper.money(shopper.fitCost)); shopper.problems.forEach(p -> l.add("! " + p)); l.addAll(shopper.held); return l;
	}

	// ---- the log: everything with its reason, at once ----
	private void write(String what, String why) {
		JsonObject o = new JsonObject(); o.addProperty("t", System.currentTimeMillis()); o.addProperty("shop", what); o.addProperty("why", why); o.addProperty("server", server); o.addProperty("limit", limit()); o.addProperty("spent", spent());
		try { Files.createDirectories(log.getParent()); Files.writeString(log, o + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("decision log", e); }
	}

	// ---- being shown ----
	public boolean showing() { return teacher != null; }
	/** Watches the player buy one thing himself. Does nothing on its own meanwhile. */
	public void showing(boolean yes) {
		if (!yes && teacher != null) keep(teacher); open(); if (!yes) { if (teacher != null) { teacher = null; hearing = false; } return; } if (why() != null || printer.on()) { answer = List.of("Not possible: " + (why() != null ? why() : "the Printer is on")); return; } hands.j = null; hands.fresh(); hearing = true; teacher = new Teacher(hands, known); answer = List.of("Buy one cheap item. Shop commands, menu labels, clicks and recognised form values are saved locally.");
	}

	/** Everything he did while it watched goes into the file of this server, the last five times. */
	private void keep(Teacher t) {
		if (t.log().isEmpty() || server.isEmpty()) return; JsonArray all = file.has("watched") && file.get("watched").isJsonArray() ? file.getAsJsonArray("watched") : new JsonArray(); JsonObject o = new JsonObject(); o.addProperty("at", java.time.Instant.now().toString()); o.addProperty("learned", t.learned()); o.addProperty("inputs", t.log().size()); o.add("log", t.log().deepCopy()); all.add(o); while (all.size() > 5) all.remove(0); file.add("watched", all);
		try { save(); } catch (Shopper.Halt e) { BlueprintMod.LOG.warn("shop: {}", e.getMessage()); }
	}
	/** The screen whose opening and closing was last written down; a screen is set up again when the window changes size. */ private Screen seenOpen, seenShut;

	// ---- which screens are its own ----
	/** A screen the server opened because of what the shopping did. The player's own ones are not: they stop it. */
	boolean owns(Screen s) { return hearing && teacher == null && (s instanceof AbstractContainerScreen<?> && !(s instanceof InventoryScreen) && !(s instanceof CreativeModeInventoryScreen) || s instanceof DialogScreen<?> || ShopHands.question(s) || s instanceof net.minecraft.client.gui.screens.dialog.WaitingForResponseScreen || s instanceof AbstractSignEditScreen || s instanceof BookViewScreen); }
	void abandon() { Minecraft mc = Minecraft.getInstance(); if (hearing && hands.j != null) { Screen s = mc.gui.screen(); boolean mine = owns(s); hearing = false; hands.j = null; write("stopped", printer.status); if (mine && mc.isSameThread() && mc.player != null) hands.away(); } }
	void register() {
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { if (hearing) hands.hear(m, !overlay); }); ClientReceiveMessageEvents.TITLE.register(m -> { if (hearing) hands.hear(m, false); }); ClientReceiveMessageEvents.SUBTITLE.register(m -> { if (hearing) hands.hear(m, false); });
		ClientSendMessageEvents.COMMAND.register(c -> { if (teacher != null) teacher.command(c); });
		ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
			ScreenKeyboardEvents.allowKeyPress(screen).register((s, k) -> !Talk.uses(k) && !printer.interrupt(s, BlueprintMod.stopKey.matches(k) ? "Stop key" : "a key was pressed while the shop was open"));
			ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> { if (printer.interrupt(s, "the mouse was clicked while the shop was open")) return false; if (teacher != null) { View v = hands.look(); int at = hands.under(s, e.x(), e.y()); if (at >= 0) { if (s instanceof DialogScreen<?>) v.fields().forEach(f -> teacher.set(f.label(), f.value())); teacher.click(v, at, e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT ? 0 : e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT ? 1 : 2, mc.hasShiftDown()); } } return true; });
			if (screen instanceof AbstractSignEditScreen g) ScreenEvents.remove(screen).register(s -> { if (teacher != null) teacher.type(hands.sign(g)); });
			if (teacher != null && screen != seenOpen) { seenOpen = screen; teacher.opened(screen.getTitle().getString(), screen.getClass().getSimpleName()); }
			String title = screen.getTitle().getString(); ScreenEvents.remove(screen).register(s -> { if (teacher != null && s != seenShut) { seenShut = s; teacher.closed(title); } });
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.player == null || mc.level == null) { showing(false); return; }
			if (teacher != null) { if (why() != null) showing(false); else { teacher.tick(); if (teacher.learned()) { int n = teacher.log().size(); keep(teacher); teacher = null; hearing = false; List<String> l = new ArrayList<>(List.of("Understood. This is what I learned:")); l.addAll(known.told()); l.add("The shop steps I recorded (" + n + ") is kept in the shop file of this server"); answer = l; save(); mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Blueprint Mod: understood how to buy here")); } } }
			if (next != null && mc.gui.screen() == null) { Runnable r = next; next = null; r.run(); if (!printer.on() && !answer.isEmpty()) { MenuScreen.say(answer); mc.gui.setScreen(new MenuScreen()); } }
			if (back && !printer.on()) { back = false; if (mc.gui.screen() == null && !answer.isEmpty()) { MenuScreen.say(answer); mc.gui.setScreen(new MenuScreen()); } }
		});
		MenuScreen.more.add(this::menu);
	}

	// ---- a few buttons; the menu may arrange them nicer ----
	static double parse(String s) { try { String t = s.trim().toLowerCase(Locale.ROOT).replace(",", "").replace(" ", ""); double f = t.endsWith("k") ? 1e3 : t.endsWith("m") ? 1e6 : t.endsWith("b") ? 1e9 : 1; double v = Double.parseDouble(f > 1 ? t.substring(0, t.length() - 1) : t) * f; return v >= 0 && v < 1e15 ? v : 0; } catch (NumberFormatException e) { return 0; } }
	private void menu(MenuScreen m) {
		boolean has = BlueprintMod.placement != null, may = why() == null; EditBox box = new EditBox(Minecraft.getInstance().font, 10, 18, BlueprintMod.t("shop.limit")); box.setValue(limit() == 0 ? "" : plain(limit())); box.setHint(BlueprintMod.t("shop.limit")); box.setTooltip(Tooltip.create(BlueprintMod.t("shop.limit.tip"))); box.active = has && may; box.setEditable(has && may);
		EditBox high = new EditBox(Minecraft.getInstance().font, 10, 18, BlueprintMod.t("shop.highest")); high.setValue(Double.isNaN(highest()) ? "" : plain(highest())); high.setHint(BlueprintMod.t("shop.highest")); high.setTooltip(Tooltip.create(BlueprintMod.t("shop.highest.tip"))); high.active = has && may; high.setEditable(has && may); high.setResponder(this::highest);
		MenuScreen.Cell buy = m.b(1, "shop.buy", ready() && !printer.on(), () -> { next = this::buy; Minecraft.getInstance().gui.setScreen(null); }, Shopper.money(Math.max(0, limit() - spent()))); box.setResponder(s -> { limit(parse(s)); buy.w().setMessage(BlueprintMod.t("shop.buy", Shopper.money(Math.max(0, limit() - spent())))); buy.w().active = ready() && !printer.on(); });
		m.group("g.shop").row(m.toggle(1, "shop.on", this::on, this::on), m.toggle(1, "shop.restock", this::restock, this::restock), m.toggle(1, "shop.orders", this::orders, this::orders)).row(new MenuScreen.Cell(1, box), new MenuScreen.Cell(1, high), m.b(1, "shop.again", has && spent() > 0 && !printer.on(), this::again, Shopper.money(spent())))
			.row(m.b(1, "shop.find", has && may && !printer.on(), () -> { next = this::find; Minecraft.getInstance().gui.setScreen(null); }), buy).row(m.toggle(1, "shop.show", this::showing, this::showing), m.b(1, "shop.known", !server.isEmpty(), () -> MenuScreen.say(learned().isEmpty() ? List.of("Nothing learned here yet") : learned())), m.b(1, "shop.forget", !learned().isEmpty() && !printer.on(), this::forget));
	}
	private static String plain(double v) { return v == Math.rint(v) ? "" + (long) v : "" + v; }
}
