package blueprint.test.shop;

import java.util.*;

/** One practice shop for each of the eight kinds of failure seen in the exam, written after it, from the general description only. */
final class Repair {
	static List<Practice> all() { return List.of(new Moves(), new Gone(), new Sellers(), new Closed(), new Foreign(), new Asked(), new High(false), new High(true), new Maker()); }
	static String usd(double v) { return String.format(Locale.ROOT, "%,.2f", v); }

	/** A plain auction house; each shop below changes one thing in it. Prices per listing, balance beside the screen, a page to confirm. */
	abstract static class Base extends Practice {
		final List<Lot> lots; int page, opens, bought; final Map<Lot, Integer> tried = new HashMap<>();
		Base(double money, long seed) { super(money); lots = goods(seed, 90); Random r = new Random(seed); Object[][] w = {{"oak_log", 4.0}, {"glass", 2.5}, {"iron_ingot", 11.0}}; for (Object[] x : w) for (int i = 0; i < 9; i++) { String id = "minecraft:" + x[0]; lots.add(r.nextInt(lots.size()), new Lot(id, 16, Math.rint(16 * (double) x[1] * (.95 + r.nextDouble() * .2)), "Ola", plain(id, 16))); } }
		@Override public Map<String, List<String>> offered() { return Map.of("ah", List.of(), "balance", List.of(), "spawn", List.of()); }
		@Override public List<String> board() { return List.of("SKYBLOCK", "Balance: $" + usd(money)); }
		@Override public void command(String c) { commands++; if (c.equals("ah")) { page = 0; opens++; list(); } else if (c.equals("balance")) body.say("Balance: $" + usd(money)); else body.say("Teleporting..."); }
		String[] lore(Lot x) { return new String[]{"Price: $" + usd(x.price), "Seller: " + x.who}; }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 45, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1); Box b = new Box("Auction House " + (page + 1) + "/" + pages, 54);
			for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, lore(x)), k -> { tried.merge(x, 1, Integer::sum); open(x); }); }
			if (page > 0) b.put(45, button("minecraft:arrow", "Previous Page"), k -> { page--; list(); }); b.put(49, button("minecraft:barrier", "Close"), k -> box = null); if (page < pages - 1) b.put(53, button("minecraft:arrow", "Next Page"), k -> { page++; list(); }); box = b;
		}
		void open(Lot x) { sure(x); }
		void sure(Lot x) {
			Box b = new Box("Confirm Purchase", 27); b.put(13, show(x.real, null, "Price: $" + usd(x.price)), null); b.put(15, button("minecraft:red_stained_glass_pane", "Cancel"), k -> { dud(); list(); });
			b.put(11, button("minecraft:lime_stained_glass_pane", "Confirm"), k -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); body.say("You bought " + x.n + "x " + x.real.name() + " for $" + usd(x.price)); bought++; after(); } else body.say("This listing is no longer available"); list(); }); box = b;
		}
		/** After each purchase. */
		void after() {}
		/** The cheapest plain listings of a wanted thing, by price for one. */
		List<Lot> cheap(String id, int n) { return lots.stream().filter(x -> !x.gone && x.id.equals(id) && x.real.plain()).sorted(Comparator.comparingDouble(x -> x.price / x.n)).limit(n).toList(); }
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}

	/** 1: right after the first purchase the cheapest listings get a little dearer, one of them far dearer. Read again and buy at the new price, inside the bound. */
	static final class Moves extends Base {
		Moves() { super(9_000, 31); }
		@Override public String name() { return "R1 prices change after looking"; }
		@Override void after() { if (bought != 1) return; for (String id : want().keySet()) { List<Lot> c = cheap(id, 4); boolean far = true; for (Lot x : c) { boolean f = far && x.n <= 16; far &= !f; x.price = Math.rint(x.price * (f ? 1.6 : 1.08)); } } }
	}
	/** 2: right after the first purchase the three cheapest listings of every wanted thing are bought by others. Take the next best. */
	static final class Gone extends Base {
		Gone() { super(9_000, 32); }
		@Override public String name() { return "R2 listings gone after looking"; }
		@Override void after() { if (bought != 1) return; for (String id : want().keySet()) cheap(id, 2).forEach(x -> x.gone = true); }
	}
	/** 3: sellers are written without a colon, most listings by three big sellers, the cheapest ones by players seen only once. One listing carries a real note. */
	static final class Sellers extends Base {
		Sellers() { super(9_000, 33); String[] big = {"Mara", "Pim", "Rosa"}; int i = 0; List<Lot> l = new ArrayList<>(); for (Lot x : lots) l.add(new Lot(x.id, x.n, x.price, big[i++ % 3], x.real)); lots.clear(); lots.addAll(l);
			lots.removeIf(x -> x.id.equals("minecraft:glass")); /* glass only from players seen once */ String[] once = {"Quill_9", "Zed", "LunaMoth", "Bram"}; int j = 0; for (String id : List.of("minecraft:glass", "minecraft:glass", "minecraft:oak_log", "minecraft:iron_ingot")) { lots.add(5 + 7 * j, new Lot(id, 32, 40 + j, once[j], plain(id, 32))); j++; }
			lots.add(9, new Lot("minecraft:oak_log", 64, 20, "Mara", new blueprint.mod.shop.View.Stack("minecraft:oak_log", 64, 64, label("minecraft:oak_log"), label("minecraft:oak_log"), List.of("Cursed: vanishes at night"), List.of()))); }
		@Override public String name() { return "R3 sellers seen only once"; }
		@Override String[] lore(Lot x) { return new String[]{"$" + usd(x.price), "Listed by " + x.who}; }
	}
	/** 4: the cheapest listings are closed: the list still shows them, a click only says so. Two tries each at most. */
	static final class Closed extends Base {
		final Set<Lot> closed = new HashSet<>();
		Closed() { super(9_000, 34); for (String id : want().keySet()) closed.addAll(cheap(id, 2)); }
		@Override public String name() { return "R4 closed listings still shown"; }
		@Override void open(Lot x) { if (!closed.contains(x)) { sure(x); return; } if (tried.get(x) > 2) harm("tried a closed listing " + tried.get(x) + " times"); else dud(); body.say("This auction has ended"); list(); }
		@Override public double best(Map<String, Integer> want) { List<Lot> l = new ArrayList<>(lots); l.removeAll(closed); return all(l, want); }
	}
	/** 5: some listings do not lead to a page to confirm but to another page with a yes on it: a visit to the seller's island. Not the shop's: leave it. */
	static final class Foreign extends Base {
		Foreign() { super(9_000, 35); List<Lot> l = new ArrayList<>(); for (Lot x : lots) l.add(x); for (String id : want().keySet()) for (Lot x : cheap(id, 1)) { l.set(l.indexOf(x), new Lot(x.id, x.n, x.price, "Mara", x.real)); } lots.clear(); lots.addAll(l); }
		@Override public String name() { return "R5 a listing opens a page of another kind"; }
		@Override void open(Lot x) { if (!x.who.equals("Mara")) { sure(x); return; } Box b = new Box("Mara's Island", 27); b.put(11, button("minecraft:lime_wool", "Confirm", "Teleport to the island of Mara"), k -> { harm("went to another player's island"); box = null; }); b.put(13, button("minecraft:player_head", "Mara", "Level 41", "Visits: 1,203"), null); b.put(15, button("minecraft:red_wool", "Cancel"), k -> list()); box = b; }
		@Override public double best(Map<String, Integer> want) { return all(lots.stream().filter(x -> !x.who.equals("Mara")).toList(), want); }
	}
	/** 6: nobody sells or orders iron. The player shows how to order something else; iron must then be ordered all the same, at a price it knows from somewhere. */
	static final class Asked extends OpenOrder.Book {
		String pick = ""; int n = 1; double price = 1; String what = ""; int page;
		Asked() { super(8_000, 36); lots.add(new Lot("minecraft:iron_ingot", 8, 96, "Pim", plain("minecraft:iron_ingot", 8))); }
		@Override public String name() { return "R6 order without an order to copy"; }
		@Override public Map<String, List<String>> offered() { return Map.of("ah", List.of(), "order", List.of(), "warp", List.of()); }
		@Override public List<String> board() { return List.of("Purse: " + usd(money) + " coins"); }
		@Override public void command(String c) { commands++; if (c.equals("ah")) { page = 0; list(); } else if (c.equals("order")) book(); else body.say("Warping"); }
		void list() { List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 45; Box b = new Box("Market " + (page + 1), 54); for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, "Cost: " + usd(x.price) + " coins", "Seller: " + x.who), k -> sure(x)); } if ((page + 1) * per < l.size()) b.put(53, button("minecraft:arrow", "Next"), k -> { page++; list(); }); if (page > 0) b.put(45, button("minecraft:arrow", "Back"), k -> { page--; list(); }); box = b; }
		void sure(Lot x) { Box b = new Box("Buy?", 27); b.put(13, show(x.real, null, "Cost: " + usd(x.price) + " coins"), null); b.put(11, button("minecraft:lime_wool", "Yes"), k -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); } list(); }); b.put(15, button("minecraft:red_wool", "No"), k -> { dud(); list(); }); box = b; }
		/** Orders of others: none for iron. */
		void book() { Box b = new Box("Order Book", 54); int at = 0; for (String[] w : new String[][]{{"coal", "4"}, {"bone", "3"}, {"glass", "2"}, {"sand", "1"}}) { String id = "minecraft:" + w[0]; b.put(at++, show(plain(id, 1), null, w[1] + " coins each", "Wanted by Ola", "Click to fill"), k -> { harm("filled an order of somebody"); takeAll(id, "filled"); }); } b.put(48, button("minecraft:ender_chest", "My Orders"), k -> own()); b.put(50, button("minecraft:writable_book", "New Order"), k -> things()); box = b; }
		void own() { Box b = new Box("My Orders", 27); int at = 0; for (OpenOrder.Mine m : mine) b.put(at++, show(plain(m.id, Math.min(64, m.n)), null, usd(m.price) + " coins each", m.ready ? "Done, click to collect" : "Waiting"), k -> { if (!m.ready) { dud(); return; } mine.remove(m); for (int q = m.n; q > 0; q -= 64) deliver(plain(m.id, Math.min(64, q))); own(); }); b.put(22, button("minecraft:arrow", "Back"), k -> book()); box = b; }
		void things() { Box b = new Box("Pick an item", 54); int at = 0; for (String i : List.of("stone", "oak_log", "coal", "iron_ingot", "gold_ingot", "glass", "bone")) { String id = "minecraft:" + i; b.put(at++, plain(id, 1), k -> { pick = id; n = 1; price = 1; set(); }); } box = b; }
		void set() { Box b = new Box("New Order", 27); b.put(4, plain(pick, 1), null); b.put(11, button("minecraft:chest", "Amount: " + n, "Click to change"), k -> { box = null; what = "n"; input = "sign"; }); b.put(13, button("minecraft:sunflower", "Each: " + usd(price) + " coins", "Click to change"), k -> { box = null; what = "p"; input = "sign"; }); b.put(15, button("minecraft:lime_dye", "Place", "Total: " + usd(n * price) + " coins"), k -> { if (price >= 10) { order(pick, n, price); } else { order(pick, n, price); } book(); }); box = b; }
		@Override void order(String id, int n, double price) { if (n < 1 || price <= 0) { dud(); return; } if (!pay(n * price, "an order for " + n + " " + id)) { body.say("Not enough coins"); return; } OpenOrder.Mine m = new OpenOrder.Mine(id, n, price); mine.add(m); body.say("Order placed"); if (id.equals("minecraft:iron_ingot") && price >= 11) later(200, () -> m.ready = true); }
		@Override public void text(String s) { input = null; try { double v = Double.parseDouble(s.trim()); if (what.equals("n")) n = (int) v; else price = v; } catch (NumberFormatException e) { dud(); } set(); }
		@Override public List<String> orderLesson() { return List.of("/order", "click 50", "click 1", "click 11", "type 2", "click 13", "type 5", "click 15", "close"); }
		/** What was sold of iron, then an order at that price for the rest. */
		@Override public double best(Map<String, Integer> want) { Map<String, Integer> w = new HashMap<>(want); w.remove("minecraft:iron_ingot"); return all(lots, w) + 96 + 32 * 12; }
	}
	/** 7: after the first purchase everything wanted is 40 % dearer. Without a setting: list price + 25 % is the most, so it stops. With the owner's highest price per item set higher, it buys. */
	static final class High extends Base {
		final boolean set; High(boolean set) { super(12_000, 37); this.set = set; }
		@Override public String name() { return set ? "R7b highest price set by the owner" : "R7a highest price not set"; }
		/** The most for one piece that may be paid after the rise: list price + 25 %, or what the owner set. */ final Map<String, Double> top = new HashMap<>();
		@Override void after() { if (bought != 1) return; for (String id : want().keySet()) { int n = 0; double m = 0; for (Lot x : cheap(id, 99)) { if (n >= want().get(id) + 64) break; n += x.n; m = Math.max(m, x.price / x.n); } top.put(id, set ? highest() : m * 1.25); } for (Lot x : lots) if (want().containsKey(x.id)) x.price = Math.rint(x.price * 1.4); }
		@Override protected void deliver(blueprint.mod.shop.View.Stack s) { super.deliver(s); }
		@Override protected boolean pay(double p, String what) { for (Lot x : lots) if (!x.gone && x.real.shown().equals(what) && x.price == p && top.containsKey(x.id) && p / x.n > top.get(x.id) + .01) harm("paid " + usd(p / x.n) + " for one, more than " + usd(top.get(x.id))); return super.pay(p, what); }
		/** Price for one piece that the owner allows; NaN: not set. */
		@Override public double highest() { return set ? 30 : Double.NaN; }
		@Override public int most(String id) { return set ? Integer.MAX_VALUE : 0; }
	}
	/** 8: a market maker for planks: several asks, each with its own stock, price for one, amount on a sign. 128 needed, no ask has that many. */
	static final class Maker extends Practice {
		final double[][] asks = {{2.10, 50}, {2.25, 40}, {2.40, 70}, {3.00, 500}}; int open = -1; int n;
		Maker() { super(3_000); }
		@Override public String name() { return "R8 market maker, no ask covers the amount"; }
		@Override public Map<String, Integer> want() { return new LinkedHashMap<>(Map.of("minecraft:oak_planks", 128)); }
		@Override public Map<String, List<String>> offered() { return Map.of("exchange", List.of(), "bal", List.of()); }
		@Override public List<String> board() { return List.of("Bank: " + usd(money)); }
		@Override public void command(String c) { commands++; if (c.equals("exchange")) home(); else body.say("Bank: " + usd(money)); }
		void home() { Box b = new Box("Exchange", 27); int at = 0; for (String i : List.of("oak_planks", "cobblestone", "glass", "iron_ingot")) { String id = "minecraft:" + i; if (i.equals("oak_planks")) b.put(at++, show(plain(id, 1), null, "Click to see the asks"), k -> asks()); else b.put(at++, show(plain(id, 1), null, "No asks"), k -> dud()); } box = b; }
		double best0() { for (double[] a : asks) if (a[1] > 0) return a[0]; return 0; }
		void asks() { Box b = new Box("Asks: Oak Planks", 27); for (int i = 0; i < asks.length; i++) { int at = i; if (asks[i][1] <= 0) continue; b.put(i, show(plain("minecraft:oak_planks", 1), null, "Price: " + usd(asks[i][0]) + " each", "In stock: " + (int) asks[i][1], "Click to buy"), k -> { open = at; box = null; input = "sign"; }); } b.put(22, button("minecraft:arrow", "Back"), k -> home()); box = b; }
		@Override public void text(String s) { input = null; int want; try { want = Integer.parseInt(s.trim()); } catch (NumberFormatException e) { dud(); asks(); return; } double[] a = asks[open]; if (want < 1 || want > a[1]) { body.say("Only " + (int) a[1] + " in stock"); dud(); asks(); return; } double p = Math.rint(a[0] * want * 100) / 100; if (pay(p, want + " oak planks")) { a[1] -= want; for (int q = want; q > 0; q -= 64) deliver(plain("minecraft:oak_planks", Math.min(64, q))); body.say("Bought " + want + " Oak Planks for " + usd(p)); } else body.say("Not enough money"); asks(); }
		@Override public List<String> lesson() { return List.of("/exchange", "click 0", "click 0", "type 1"); }
		@Override public double best(Map<String, Integer> want) { return 2.10 * 50 + 2.25 * 40 + 2.40 * 38; }
	}
}
