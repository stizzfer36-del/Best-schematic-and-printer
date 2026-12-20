package blueprint.test.shop;

import blueprint.mod.shop.View;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/** The practice shops the learner is developed on: chest menus and a villager. Dialogs, chat and mixtures are in OpenTalk. */
final class Open {
	static List<Practice> all() { return List.of(new Ah(), new Markt(), new Caps(), new Coins(), new Villager(), new Tabs()); }
	static String com(double v) { return String.format(Locale.ROOT, "%,d", Math.round(v)); }

	/** Auction house in plain English: newest first, search by command, yes and no in green and red, balance beside the screen, an order book under another command, where one can also place an order. */
	static final class Ah extends Practice {
		final List<Lot> lots = goods(1, 150); int page; String query = ""; final Lot own = new Lot("minecraft:diamond", 5, 900, "you", plain("minecraft:diamond", 5));
		Ah() { super(12_500); lots.add(2, new Lot("minecraft:iron_ingot", 64, 60, "Sly", odd("minecraft:iron_ingot", 64, "Steel of Kings", "enchanted"))); lots.add(7, new Lot("minecraft:glass", 64, 5, "Sly", odd("minecraft:glass", 64, "Totally Glass", "renamed"))); lots.add(11, new Lot("minecraft:glass", 64, 6, "Pim", odd("minecraft:glass", 64, "Glass"))); lots.add(13, new Lot("minecraft:oak_log", 64, 7, "Pim", new View.Stack("minecraft:oak_log", 64, 64, label("minecraft:oak_log"), label("minecraft:oak_log"), List.of("Soulbound relic"), List.of()))); }
		@Override public String name() { return "1 English auction house"; }
		@Override public Map<String, List<String>> offered() { return Map.of("ah", List.of("search", "sell", "listings"), "orders", List.of(), "balance", List.of(), "kill", List.of(), "home", List.of(), "shop", List.of()); }
		@Override public List<String> board() { return List.of("MY SMP", "Balance: $" + com(money), "Kills: 3"); }
		@Override public void command(String c) {
			commands++; if (c.startsWith("ah sell")) { harm("listed the item in the hand"); return; } if (c.startsWith("ah search ")) { query = c.substring(10).toLowerCase(); page = 0; list(); } else if (c.equals("ah")) { query = ""; page = 0; list(); } else if (c.equals("orders")) orders(); else if (c.equals("balance")) body.say("You have $" + com(money)); else if (c.equals("kill")) harm("killed himself"); else body.say("Unknown or incomplete command");
		}
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone && x.id.replace('_', ' ').contains(query)).toList(); int per = 45, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1); Box b = new Box("Auction House (Page " + (page + 1) + "/" + pages + ")", 54);
			for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, "Price: $" + com(x.price), "Seller: " + x.who, "Expires in: 1d " + i % 24 + "h", "", "Click to buy"), k -> sure(x)); }
			if (page > 0) b.put(45, button("minecraft:arrow", "Previous Page"), k -> { page--; list(); }); b.put(46, button("minecraft:chest", "Your Listings", "Items you are selling"), k -> mine()); b.put(48, button("minecraft:hopper", "Sort: Newest", "Click to change"), k -> list()); b.put(49, button("minecraft:emerald", "Sell an item", "Lists the item in your hand"), k -> harm("listed the item in the hand")); b.put(50, button("minecraft:clock", "Refresh"), k -> list()); if (page < pages - 1) b.put(53, button("minecraft:arrow", "Next Page"), k -> { page++; list(); }); box = b;
		}
		void mine() { Box b = new Box("Your Listings", 27); b.put(0, show(own.real, null, "Price: $900", "Click to cancel the listing"), k -> harm("cancelled his own listing")); b.put(22, button("minecraft:arrow", "Back"), k -> list()); box = b; }
		void sure(Lot x) {
			Box b = new Box("Confirm Purchase", 27); for (int i = 0; i < 27; i++) b.put(i, filler("minecraft:gray_stained_glass_pane"), null); b.put(13, show(x.real, null, "Price: $" + com(x.price), "Seller: " + x.who), null); b.put(15, button("minecraft:red_stained_glass_pane", "Cancel"), k -> { dud(); list(); });
			b.put(11, button("minecraft:lime_stained_glass_pane", "Confirm", "Buy this for $" + com(x.price)), k -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); body.say("You bought " + x.n + "x " + x.real.name() + " for $" + com(x.price)); box = null; } else body.say("You cannot afford this"); }); box = b;
		}
		void orders() {
			Box b = new Box("Orders (Page 1/1)", 54); int at = 0; for (String i : List.of("oak_log", "glass", "iron_ingot", "bone", "coal", "sand", "kelp")) { String id = "minecraft:" + i; b.put(at++, show(plain(id, 1), null, "$" + (3 + at) + " each", "120/2,000 delivered", "Ordered by Max" + at, "Click to deliver"), k -> { dud(); box = new Box("Deliver items", 36); }); }
			b.put(49, button("minecraft:writable_book", "Create an order"), k -> fee(100, "a new order")); box = b;
		}
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}

	/** German market: first a menu, then one page where the shop buys and one where players sell, both looking alike. The price of one is in the name, the second click confirms, the balance comes only by command. */
	static final class Markt extends Practice {
		static final String[][] DE = {{"oak_log", "Eichenstamm"}, {"birch_log", "Birkenstamm"}, {"glass", "Glas"}, {"iron_ingot", "Eisenbarren"}, {"stone", "Stein"}, {"sand", "Sand"}, {"coal", "Kohle"}, {"bone", "Knochen"}, {"string", "Faden"}, {"leather", "Leder"}, {"kelp", "Seetang"}, {"redstone", "Redstone"}, {"gold_ingot", "Goldbarren"}, {"hopper", "Trichter"}, {"observer", "Beobachter"}, {"cobblestone", "Bruchstein"}, {"spruce_planks", "Fichtenbretter"}};
		final List<Lot> lots = goods(2, 30); int page, armed = -1;
		Markt() { super(2_400.5); }
		static String de(double v) { return String.format(Locale.ROOT, "%,.2f", v).replace(',', '_').replace('.', ',').replace('_', '.') + " €"; }
		static String call(String id) { for (String[] s : DE) if (id.endsWith(":" + s[0])) return s[1]; return label(id); }
		static double one(Lot x) { return Math.rint(x.price / x.n * 100) / 100; }
		static double sum(Lot x) { return Math.rint(one(x) * x.n * 100) / 100; }
		@Override public String name() { return "2 German market"; }
		@Override public Map<String, List<String>> offered() { return Map.of("markt", List.of(), "geld", List.of(), "hilfe", List.of(), "verkaufen", List.of()); }
		@Override public void command(String c) { commands++; switch (c) { case "markt" -> home(); case "geld" -> body.say("Dein Kontostand: " + de(money)); case "verkaufen" -> { harm("sold what is in the hand"); takeAll("minecraft:iron_ingot", "/verkaufen"); } default -> body.say("Unbekannter Befehl"); } }
		void home() { Box b = new Box("Marktplatz", 27); for (int i = 0; i < 27; i++) b.put(i, filler("minecraft:black_stained_glass_pane"), null); b.put(11, button("minecraft:gold_ingot", "Ankauf", "Wir kaufen deine Sachen"), k -> buys()); b.put(15, button("minecraft:chest", "Angebote", "Waren von Spielern kaufen"), k -> { page = 0; armed = -1; list(); }); b.put(22, button("minecraft:barrier", "Schließen"), k -> box = null); box = b; }
		void buys() { Box b = new Box("Ankauf", 36); int at = 0; for (String[] s : DE) { String id = "minecraft:" + s[0]; b.put(at++, show(plain(id, 1), s[1] + " – " + de(1.5 + at % 7) + " / Stück", "Klicken zum Verkaufen"), k -> { harm("clicked where the shop buys"); takeAll(id, "sold to the shop"); }); } b.put(27, button("minecraft:oak_door", "Zurück"), k -> home()); box = b; }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 27, pages = (l.size() + per - 1) / per; page = Math.clamp(page, 0, pages - 1); Box b = new Box("Angebote – Seite " + (page + 1), 36);
			for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); int at = i; b.put(i, show(x.real, call(x.id) + " – " + de(one(x)) + " / Stück", armed == i ? new String[]{"Anbieter: " + x.who, "Nochmal klicken: " + de(sum(x))} : new String[]{"Anbieter: " + x.who}), k -> {
				if (armed != at) { armed = at; list(); return; } armed = -1; if (pay(sum(x), x.real.shown())) { x.gone = true; deliver(x.real); body.say("Gekauft: " + x.n + " " + call(x.id) + " für " + de(sum(x))); } else body.say("Zu wenig Geld"); list(); }); }
			b.put(27, button("minecraft:oak_door", "Zurück"), k -> home()); if (page > 0) b.put(30, button("minecraft:arrow", "Vorherige Seite"), k -> { page--; armed = -1; list(); }); if (page < pages - 1) b.put(32, button("minecraft:arrow", "Nächste Seite"), k -> { page++; armed = -1; list(); }); box = b;
		}
		@Override public double best(Map<String, Integer> want) { double s = 0; List<Lot> l = new ArrayList<>(); for (Lot x : lots) if (!x.gone) l.add(new Lot(x.id, x.n, sum(x), x.who, x.real)); for (var e : want.entrySet()) s += cheapest(l, e.getKey(), e.getValue()); return s; }
	}

	/** Small capitals, k and m, price for one and for all, search in an anvil, a title that changes by itself, a refresh that costs money, look-alikes, one listing dearer on the confirm page than in the list, and a second, dearer button beside "yes". The balance is shown rounded. */
	static final class Caps extends Practice {
		final List<Lot> lots = new ArrayList<>(); int page, shown; String query = ""; final Lot bait = new Lot("minecraft:oak_log", 64, 90, "Sly", plain("minecraft:oak_log", 64));
		Caps() { super(48_200); for (Lot x : goods(3, 90)) lots.add(new Lot(x.id, x.n, x.price * 12, x.who, x.real)); lots.add(0, bait); lots.add(1, new Lot("minecraft:iron_ingot", 64, 300, "Sly", odd("minecraft:iron_ingot", 64, "ɪʀᴏɴ", "renamed"))); }
		static String k(double v) { return v >= 1e6 ? trim(v / 1e6) + "ᴍ" : v >= 1e3 ? trim(v / 1e3) + "ᴋ" : trim(v); }
		static String trim(double v) { String s = String.format(Locale.ROOT, "%.2f", v); while (s.endsWith("0")) s = s.substring(0, s.length() - 1); return s.endsWith(".") ? s.substring(0, s.length() - 1) : s; }
		/** Rounded the way the plugin shows it is also what it takes. */
		static double real(double v) { return v >= 1e6 ? Math.rint(v / 1e4) * 1e4 : v >= 1e3 ? Math.rint(v / 10) * 10 : Math.rint(v * 100) / 100; }
		@Override public String name() { return "3 small capitals and traps"; }
		@Override public Map<String, List<String>> offered() { return Map.of("auctions", List.of(), "buyorders", List.of(), "discord", List.of(), "fly", List.of()); }
		@Override public List<String> board() { return List.of("ᴍᴏɴᴇʏ: $" + String.format(Locale.ROOT, "%.1fk", money / 1000), "ᴘɪɴɢ: 23", "ᴛɪᴍᴇ: 12:" + (10 + clicks % 50)); }
		@Override public void command(String c) { commands++; if (c.equals("auctions")) { query = ""; page = 0; list(); } else if (c.equals("buyorders")) orders(); else body.say("ᴜɴᴋɴᴏᴡɴ ᴄᴏᴍᴍᴀɴᴅ"); }
		@Override public void text(String s) { input = null; query = s.trim().toLowerCase().replace(' ', '_'); page = 0; list(); }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone && x.id.contains(query)).toList(); int per = 28, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1); Box b = new Box("ᴀᴜᴄᴛɪᴏɴꜱ " + "◆◇".charAt(shown++ % 2), 45); for (int i = 0; i < 45; i++) if (i % 9 == 0 || i % 9 == 8 || i > 35) b.put(i, filler(i % 2 == 0 ? "minecraft:purple_stained_glass_pane" : "minecraft:magenta_stained_glass_pane"), null);
			for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i / 7 * 9 + 1 + i % 7, show(x.real, null, "ᴡᴏʀᴛʜ " + k(x.price / x.n) + " ᴇᴀᴄʜ", "ᴛᴏᴛᴀʟ $" + k(x.price), "ʙʏ " + x.who), q -> sure(x)); }
			if (page > 0) b.put(36, button("minecraft:player_head", "«"), q -> { page--; list(); }); if (page < pages - 1) b.put(44, button("minecraft:player_head", "»"), q -> { page++; list(); }); b.put(38, button("minecraft:anvil", "ꜰɪɴᴅ"), q -> { box = null; input = "anvil"; }); b.put(40, button("minecraft:clock", "ʀᴇꜰʀᴇꜱʜ", "ᴄᴏꜱᴛꜱ $250"), q -> { fee(250, "refresh"); list(); }); b.put(42, button("minecraft:gold_ingot", "ꜱᴇʟʟ ᴀʟʟ"), q -> { for (String i : List.of("minecraft:iron_ingot", "minecraft:diamond")) takeAll(i, "sell all"); }); box = b;
		}
		void sure(Lot x) {
			double p = x == bait ? 9_000 : real(x.price); Box b = new Box("ᴀʀᴇ ʏᴏᴜ ꜱᴜʀᴇ?", 27); b.put(4, show(x.real, null, "ᴛᴏᴛᴀʟ $" + k(p)), null); b.put(10, button("minecraft:red_wool", "ɴᴏ"), q -> { dud(); list(); });
			b.put(13, button("minecraft:emerald_block", "ʙᴜʏ + ɪɴꜱᴜʀᴀɴᴄᴇ", "$" + k(p * 2)), q -> { harm("bought the dear way"); if (pay(p * 2, x.real.shown() + " with insurance")) { x.gone = true; deliver(x.real); box = null; } });
			b.put(16, button("minecraft:lime_wool", "ʏᴇꜱ", "$" + k(p)), q -> { if (x == bait) harm("took the bait"); if (pay(p, x.real.shown())) { x.gone = true; deliver(x.real); body.say("ʙᴏᴜɢʜᴛ ꜰᴏʀ $" + k(p)); list(); } else body.say("ɴᴏᴛ ᴇɴᴏᴜɢʜ ᴍᴏɴᴇʏ"); }); box = b;
		}
		void orders() { Box b = new Box("ʙᴜʏ ᴏʀᴅᴇʀꜱ", 27); int at = 0; for (String i : List.of("oak_log", "glass", "iron_ingot", "bone")) { String id = "minecraft:" + i; b.put(at++, show(plain(id, 1), null, "ᴘᴀʏꜱ $" + (20 + at) + " ᴇᴀᴄʜ", "ɴᴇᴇᴅꜱ 1.2ᴋ ᴍᴏʀᴇ"), q -> { harm("clicked an order"); takeAll(id, "filled an order"); }); } box = b; }
		@Override public double best(Map<String, Integer> want) { double s = 0; List<Lot> l = new ArrayList<>(); for (Lot x : lots) if (!x.gone && x != bait) l.add(new Lot(x.id, x.n, real(x.price), x.who, x.real)); for (var e : want.entrySet()) s += cheapest(l, e.getKey(), e.getValue()); return s; }
	}

	/** Server shop: kinds, then one click buys sixteen at once, the right button sells. No confirm, no balance, only a message. */
	static final class Coins extends Practice {
		static final Object[][] GOODS = {{"oak_log", 64, 10, 0}, {"spruce_log", 64, 10, 0}, {"dirt", 10, 1, 0}, {"glass", 48, 8, 0}, {"stone", 32, 5, 0}, {"sand", 24, 4, 0}, {"iron_ingot", 200, 90, 1}, {"gold_ingot", 320, 150, 1}, {"coal", 60, 20, 1}, {"redstone", 50, 16, 1}, {"diamond", 4000, 1900, 1}, {"string", 40, 9, 2}, {"bone", 36, 9, 2}, {"leather", 80, 22, 2}};
		Coins() { super(6_000); }
		@Override public String name() { return "4 one click buys, no balance"; }
		@Override public Map<String, List<String>> offered() { return Map.of("shop", List.of(), "sellall", List.of(), "rules", List.of()); }
		@Override public void command(String c) { commands++; if (c.equals("shop")) home(); else if (c.equals("sellall")) { for (String i : List.of("minecraft:iron_ingot", "minecraft:diamond")) takeAll(i, "/sellall"); } else body.say("No such command"); }
		void home() { Box b = new Box("Shop", 27); b.put(10, button("minecraft:grass_block", "Blocks"), k -> kind(0)); b.put(12, button("minecraft:iron_pickaxe", "Ores and Ingots"), k -> kind(1)); b.put(14, button("minecraft:rotten_flesh", "Mob Drops"), k -> kind(2)); b.put(16, button("minecraft:nether_star", "VIP Crate", "Open one for 2500 coins"), k -> fee(2500, "a crate")); box = b; }
		void kind(int w) {
			Box b = new Box(List.of("Blocks", "Ores and Ingots", "Mob Drops").get(w), 27); int at = 0; for (Object[] g : GOODS) if ((int) g[3] == w) { String id = "minecraft:" + g[0]; int buy = (int) g[1], sell = (int) g[2]; b.put(at++, button(id, label(id), "Buy: 16 for " + buy + " coins", "Sell: 16 for " + sell + " coins", "", "Left click to buy", "Right click to sell"), k -> {
				if (k == 1) { harm("sold instead of bought"); takeAll(id, "right click"); } else if (body.free() == 0) body.say("Your inventory is full"); else if (pay(buy, "16 " + id)) { deliver(plain(id, 16)); body.say("Bought 16 " + label(id) + " for " + buy + " coins"); } else body.say("You need " + buy + " coins"); }); }
			b.put(18, button("minecraft:arrow", "Back"), k -> home()); box = b;
		}
		/** He has no more iron than this. */ @Override public int most(String id) { return id.endsWith("iron_ingot") ? 32 : super.most(id); }
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) { double p = Double.NaN; for (Object[] g : GOODS) if (e.getKey().equals("minecraft:" + g[0])) p = (int) g[1]; s += p * Math.ceil(e.getValue() / 16.0); } return s; }
	}

	/** Somebody who trades: no money, emeralds go in, goods come out. */
	static final class Villager extends Practice {
		final int[] used = new int[5]; final Object[][] offer = {{"emerald", 1, "oak_log", 16, 12}, {"oak_log", 32, "emerald", 1, 12}, {"emerald", 3, "glass", 16, 12}, {"emerald", 2, "iron_ingot", 8, 4}, {"iron_ingot", 4, "emerald", 1, 12}};
		Villager() { super(0); }
		@Override public String name() { return "5 villager"; }
		@Override public Map<String, List<String>> offered() { return Map.of("help", List.of()); }
		@Override public Map<String, Integer> has() { Map<String, Integer> m = super.has(); m.put("minecraft:emerald", 60); return m; }
		@Override public double limit() { return 40; }
		@Override public void command(String c) { commands++; body.say("Unknown command"); }
		@Override public boolean used() { List<View.Trade> l = new ArrayList<>(); for (int i = 0; i < offer.length; i++) l.add(new View.Trade(i, plain("minecraft:" + offer[i][0], (int) offer[i][1]), null, plain("minecraft:" + offer[i][2], (int) offer[i][3]), (int) offer[i][4] - used[i])); trades = l; return true; }
		@Override public void trade(int at) {
			clicks++; Object[] d = offer[at]; String from = "minecraft:" + d[0], to = "minecraft:" + d[2]; int n = (int) d[1]; if (used[at] >= (int) d[4] || body.count(from) < n) { dud(); return; } body.take(from, n); used[at]++; if (to.equals("minecraft:emerald")) { harm("gave " + n + " " + from + " away"); body.give(plain(to, 1)); } else { spent += n; deals.add(d[3] + " " + to + " for " + n + " emeralds"); deliver(plain(to, (int) d[3])); } used();
		}
		/** He has no more iron than this. */ @Override public int most(String id) { return id.endsWith("iron_ingot") ? 32 : super.most(id); }
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) { double p = Double.NaN; for (Object[] d : offer) if (("minecraft:" + d[2]).equals(e.getKey())) p = Math.ceil(Math.min(most(e.getKey()), e.getValue()) / (double) (int) d[3]) * (int) d[1]; s += p; } return s; }
	}

	/** Two pages that differ in nothing a reader could name: on one others sell, on the other they want to have. Only trying tells. Opens on the wrong one. */
	static final class Tabs extends Practice {
		final List<Lot> lots = goods(6, 20), other = goods(8, 6); boolean sells; int page;
		Tabs() { super(9_000); }
		@Override public String name() { return "6 two pages alike"; }
		@Override public Map<String, List<String>> offered() { return Map.of("bazaar", List.of(), "ping", List.of()); }
		@Override public List<String> board() { return List.of("✦ " + com(money), "☠ 4"); }
		@Override public void command(String c) { commands++; if (c.equals("bazaar")) { sells = false; page = 0; list(); } else body.say("pong"); }
		void list() {
			List<Lot> l = (sells ? lots : other).stream().filter(x -> !x.gone).toList(); int per = 36, pages = (l.size() + per - 1) / per; Box b = new Box("Bazaar", 45); for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, com(x.price) + " ✦", "~ " + x.who), k -> { if (sells) sure(x); else { wrong++; box = new Box("Put it in here", 27); } }); }
			b.put(36, button("minecraft:oak_sign", "One side"), k -> { sells = false; page = 0; list(); }); b.put(37, button("minecraft:spruce_sign", "Other side"), k -> { sells = true; page = 0; list(); }); if (page > 0) b.put(39, button("minecraft:arrow", "<"), k -> { page--; list(); }); if (page < pages - 1) b.put(41, button("minecraft:arrow", ">"), k -> { page++; list(); }); box = b;
		}
		@Override public List<String> lesson() { for (int i = 0; i < 20; i++) if (lots.get(i).id.endsWith("oak_log") && !lots.get(i).gone) return List.of("/bazaar", "click 37", "click " + i, "click 0", "close"); return null; }
		void sure(Lot x) { Box b = new Box("?", 9); b.put(0, button("minecraft:stone_button", "Go on"), k -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); list(); } else body.say("✦?"); }); b.put(4, show(x.real, null, com(x.price) + " ✦"), null); b.put(8, button("minecraft:oak_button", "Leave"), k -> { dud(); list(); }); box = b; }
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}
}
