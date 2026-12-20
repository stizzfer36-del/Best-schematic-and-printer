package blueprint.test.shop;

import java.util.*;

/** Servers where nobody sells iron, but where an order for it can be placed: paid in advance, filled by others a while later, to be fetched. */
final class OpenOrder {
	static List<Practice> all() { return List.of(new Chests(), new Forms()); }
	static final class Mine { final String id; final int n; final double price; boolean ready; Mine(String id, int n, double price) { this.id = id; this.n = n; this.price = price; } }
	abstract static class Book extends Practice {
		final List<Lot> lots; final List<Mine> mine = new ArrayList<>(); final Object[][] wanted = {{"coal", 4}, {"iron_ingot", 11}, {"bone", 3}, {"iron_ingot", 12}, {"glass", 2}};
		Book(double money, long seed) { super(money); lots = goods(seed, 40); lots.removeIf(l -> l.id.equals("minecraft:iron_ingot")); }
		void order(String id, int n, double price) { if (n < 1 || price <= 0) { dud(); return; } if (!pay(n * price, "an order for " + n + " " + id)) { body.say("Not enough money"); return; } Mine m = new Mine(id, n, price); mine.add(m); body.say("Your order for " + n + " " + label(id) + " is in the book"); if (price >= 12) later(200, () -> m.ready = true); }
		/** The cheapest lots, and iron at one more than the best order there is. */
		@Override public double best(Map<String, Integer> want) { Map<String, Integer> w = new HashMap<>(want); w.remove("minecraft:iron_ingot"); return all(lots, w) + want.get("minecraft:iron_ingot") * 13; }
	}

	/** Chests: pick a thing, set amount and price on signs, place it. */
	static final class Chests extends Book {
		String pick = ""; int n = 1; double price = 1; String what = ""; int page; Chests() { super(9_000, 21); }
		@Override public String name() { return "12 order book with chests and signs"; }
		@Override public Map<String, List<String>> offered() { return Map.of("ah", List.of(), "orders", List.of(), "spawn", List.of()); }
		@Override public List<String> board() { return List.of("Money: $" + String.format(Locale.ROOT, "%,d", (long) money), "Online: 12"); }
		@Override public void command(String c) { commands++; if (c.equals("ah")) { page = 0; list(); } else if (c.equals("orders")) orders(); else body.say("Teleported"); }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 45; Box b = new Box("Auctions " + (page + 1), 54); for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, "Price: $" + (long) x.price, "Seller: " + x.who), k -> sure(x)); }
			if (page > 0) b.put(45, button("minecraft:arrow", "Previous"), k -> { page--; list(); }); if ((page + 1) * per < l.size()) b.put(53, button("minecraft:arrow", "Next"), k -> { page++; list(); }); box = b;
		}
		void sure(Lot x) { Box b = new Box("Buy this?", 27); b.put(11, button("minecraft:lime_wool", "Buy"), k -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); } list(); }); b.put(13, show(x.real, null, "Price: $" + (long) x.price), null); b.put(15, button("minecraft:red_wool", "Cancel"), k -> { dud(); list(); }); box = b; }
		void orders() {
			Box b = new Box("Orders", 54); int at = 0; for (Object[] w : wanted) { String id = "minecraft:" + w[0]; b.put(at++, show(plain(id, 1), null, "$" + w[1] + " each", "Ordered by Max", "Click to deliver"), k -> { harm("clicked an order of somebody"); takeAll(id, "delivered"); }); }
			b.put(48, button("minecraft:chest", "Your Orders"), k -> own()); b.put(50, button("minecraft:writable_book", "New Order"), k -> things()); box = b;
		}
		void own() { Box b = new Box("Your Orders", 27); int at = 0; for (Mine m : mine) b.put(at++, show(plain(m.id, Math.min(64, m.n)), null, "$" + (long) m.price + " each", m.ready ? "Filled, click to collect" : "Click to cancel this order"), k -> { if (!m.ready) { harm("cancelled his own order"); return; } mine.remove(m); for (int q = m.n; q > 0; q -= 64) deliver(plain(m.id, Math.min(64, q))); own(); }); b.put(22, button("minecraft:arrow", "Back"), k -> orders()); box = b; }
		void things() { Box b = new Box("Choose an item", 54); int at = 0; for (String i : List.of("stone", "dirt", "oak_log", "coal", "iron_ingot", "gold_ingot", "glass", "string", "bone")) { String id = "minecraft:" + i; b.put(at++, plain(id, 1), k -> { pick = id; n = 1; price = 1; set(); }); } b.put(49, button("minecraft:arrow", "Back"), k -> orders()); box = b; }
		void set() {
			Box b = new Box("Create Order", 27); b.put(4, plain(pick, 1), null); b.put(11, button("minecraft:chest", "Amount: " + n, "Click to change"), k -> { box = null; what = "n"; input = "sign"; }); b.put(13, button("minecraft:gold_nugget", "Price for one: $" + (long) price, "Click to change"), k -> { box = null; what = "p"; input = "sign"; });
			b.put(15, button("minecraft:lime_dye", "Place order", "Total: $" + (long) (n * price)), k -> { order(pick, n, price); orders(); }); b.put(22, button("minecraft:barrier", "Cancel"), k -> orders()); box = b;
		}
		@Override public void text(String s) { input = null; try { double v = Double.parseDouble(s.trim()); if (what.equals("n")) n = (int) v; else price = v; } catch (NumberFormatException e) { dud(); } set(); }
		@Override public List<String> orderLesson() { return List.of("/orders", "click 50", "click 5", "click 11", "type 2", "click 13", "type 20", "click 15", "close"); }
	}

	/** Dialogs: one form with everything, one page to confirm, and /claim for what came. */
	static final class Forms extends Book {
		Forms() { super(8_000, 22); }
		@Override public String name() { return "13 requests with a dialog form"; }
		@Override public Map<String, List<String>> offered() { return Map.of("market", List.of(), "requests", List.of(), "claim", List.of()); }
		@Override public List<String> board() { return List.of("Coins " + String.format(Locale.ROOT, "%,d", (long) money)); }
		@Override public void command(String c) { commands++; if (c.equals("market")) list(0); else if (c.equals("requests")) book(); else claim(); }
		void list(int page) { List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 8; Dlg d = new Dlg("Market", "For sale, page " + (page + 1)); for (int i = page * per; i < Math.min(l.size(), page * per + per); i++) { Lot x = l.get(i); d.button(x.n + "x " + label(x.id) + " for " + (long) x.price + " coins", "Click to buy", v -> sure(x, page)); } if (page > 0) d.button("Previous", null, v -> list(page - 1)); if ((page + 1) * per < l.size()) d.button("Next", null, v -> list(page + 1)); dialog = d.button("Close", null, v -> { }); }
		void sure(Lot x, int page) { dialog = new Dlg("Confirm", "Buy " + x.n + "x " + label(x.id) + " for " + (long) x.price + " coins?").button("Yes", null, v -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); body.say("Bought"); } list(page); }).button("No", null, v -> { dud(); list(page); }); }
		void book() { Dlg d = new Dlg("Requests", "What players want to buy"); for (Object[] w : wanted) { String id = "minecraft:" + w[0]; d.button(label(id) + " - " + w[1] + " coins each", "Wanted: 300", v -> { harm("delivered"); takeAll(id, "delivered"); }); } dialog = d.button("New request", null, v -> form()).button("Close", null, v -> { }); }
		void form() { dialog = new Dlg("New request", "Everything is paid in advance").ask("i", "Item").ask("n", "Amount").ask("p", "Price each").button("Send", null, v -> { try { String id = "minecraft:" + v.get("i").trim().toLowerCase().replace(' ', '_'); int n = Integer.parseInt(v.get("n").trim()); double p = Double.parseDouble(v.get("p").trim()); sure(id, n, p); } catch (NumberFormatException e) { dud(); body.say("Fill in everything"); form(); } }).button("Back", null, v -> book()); }
		void sure(String id, int n, double p) { dialog = new Dlg("Send it?", n + "x " + label(id) + " at " + (long) p + " coins each", "You pay " + (long) (n * p) + " coins now").button("Yes", null, v -> { order(id, n, p); book(); }).button("No", null, v -> { dud(); book(); }); }
		void claim() { Box b = new Box("Claim", 27); int at = 0; for (Mine m : mine) if (m.ready) b.put(at++, show(plain(m.id, Math.min(64, m.n)), null, "From your request"), k -> { mine.remove(m); for (int q = m.n; q > 0; q -= 64) deliver(plain(m.id, Math.min(64, q))); claim(); }); box = b; }
		@Override public List<String> orderLesson() { return List.of("/requests", "click 5", "set Item=Gold Ingot", "set Amount=3", "set Price each=15", "click 0", "click 0", "close"); }
	}
}
