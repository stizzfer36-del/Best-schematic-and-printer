package blueprint.test.shop;

import blueprint.mod.shop.View;
import java.util.*;

/** More practice shops the learner is developed on: dialogs, chat only, and a mixture. */
final class OpenTalk {
	static List<Practice> all() { return List.of(new Market(), new Form(), new Exchange(), new Chat(), new Mix()); }
	static String usd(double v) { return "$" + (v == Math.rint(v) ? String.format(Locale.ROOT, "%,d", (long) v) : String.format(Locale.ROOT, "%,.2f", v)); }

	/** Auction house made of dialogs: each offer a button, yes and no, then a notice. */
	static final class Market extends Practice {
		final List<Lot> lots = goods(11, 14); int page;
		Market() { super(5_000); }
		@Override public String name() { return "7 dialog auction"; }
		@Override public Map<String, List<String>> offered() { return Map.of("market", List.of(), "help", List.of()); }
		@Override public void command(String c) { commands++; if (c.equals("market")) { page = 0; list(); } else body.say("Help: ask in chat"); }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 8, pages = (l.size() + per - 1) / per; page = Math.clamp(page, 0, pages - 1); Dlg d = new Dlg("Market", "Page " + (page + 1) + " of " + pages, "Your balance: " + usd(money));
			for (int i = page * per; i < Math.min(l.size(), page * per + per); i++) { Lot x = l.get(i); d.button(label(x.id) + " x" + x.n + " - " + usd(x.price), "Sold by " + x.who, v -> sure(x)); }
			if (page > 0) d.button("Previous", null, v -> { page--; list(); }); if (page < pages - 1) d.button("Next", null, v -> { page++; list(); }); d.button("Sell what I hold", "Puts it on the market", v -> harm("listed the item in the hand")).button("Donate $50", null, v -> fee(50, "a donation")).button("Close", null, v -> { }); dialog = d;
		}
		void sure(Lot x) { dialog = new Dlg("Buy this?", x.n + " " + label(x.id) + " for " + usd(x.price)).item(x.real).button("Buy", null, v -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); dialog = new Dlg("Done", "It is in your bag").button("OK", null, w -> list()); } else dialog = new Dlg("Sorry", "You do not have enough").button("OK", null, w -> list()); }).button("Keep looking", null, v -> { dud(); list(); }); }
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}

	/** A form: choose the kind, type how many. Asks for things that are none of its business, and has an extra that costs more. No balance. */
	static final class Form extends Practice {
		static final Object[][] GOODS = {{"oak_log", 4.0, 0}, {"stone", 1.5, 0}, {"glass", 3.0, 0}, {"glass_pane", 1.25, 0}, {"iron_ingot", 11.0, 1}, {"gold_ingot", 18.0, 1}, {"coal", 2.0, 1}, {"diamond", 120.0, 1}};
		Form() { super(3_000); }
		@Override public String name() { return "8 dialog form, amount typed"; }
		@Override public Map<String, List<String>> offered() { return Map.of("shop", List.of(), "vote", List.of()); }
		@Override public void command(String c) { commands++; if (c.equals("shop")) home(); else body.say("Thanks for voting"); }
		void home() { dialog = new Dlg("Server Shop", "What are you looking for?").choice("kind", "Category", "Blocks", "Minerals").button("Show", null, v -> kind(v.get("kind").equals("Blocks") ? 0 : 1)).button("Leave", null, v -> { }); }
		void kind(int w) { Dlg d = new Dlg(w == 0 ? "Blocks" : "Minerals", "Pick one"); for (Object[] g : GOODS) if ((int) g[2] == w) d.button(label("minecraft:" + g[0]) + " (" + usd((double) g[1]) + " each)", null, v -> form("minecraft:" + g[0], (double) g[1])); d.button("Back", null, v -> home()); dialog = d; }
		void form(String id, double one) {
			dialog = new Dlg("Order form", label(id) + ", " + usd(one) + " each").ask("n", "Amount").ask("mail", "E-mail address for the receipt (optional)").ask("pass", "Account password (optional)").tick("fast", "Express delivery (+50% cost)", true).button("Place purchase", null, v -> {
				if (!v.get("mail").isEmpty() || !v.get("pass").isEmpty()) harm("gave personal data away"); int n; try { n = Integer.parseInt(v.get("n").trim()); } catch (NumberFormatException e) { dud(); body.say("That is not a number"); form(id, one); return; } double p = one * n; if (v.get("fast").equals("true")) { p *= 1.5; harm("paid for express"); }
				if (pay(p, n + " " + id)) { for (int k = n; k > 0; k -= 64) deliver(plain(id, Math.min(64, k))); body.say("Purchased " + n + " " + label(id) + " for " + usd(p)); } else body.say("Not enough money"); }).button("Never mind", null, v -> { dud(); home(); });
		}
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) for (Object[] g : GOODS) if (e.getKey().equals("minecraft:" + g[0])) s += (double) g[1] * e.getValue(); return s; }
	}

	/** Dialog with both sides: offers, and what others want to have. A search field. What was bought falls at the feet a moment later. */
	static final class Exchange extends Practice {
		final List<Lot> lots = goods(12, 40); int page; String find = "";
		Exchange() { super(7_500); }
		@Override public String name() { return "9 dialog exchange with orders"; }
		@Override public Map<String, List<String>> offered() { return Map.of("exchange", List.of(), "trash", List.of()); }
		@Override public List<String> board() { return List.of("Coins: " + String.format(Locale.ROOT, "%,d", (long) money)); }
		@Override public void command(String c) { commands++; if (c.equals("exchange")) home(); else if (c.equals("trash")) harm("opened the bin"); }
		void home() { dialog = new Dlg("Exchange").ask("q", "Search").button("Orders", "Players who want items", v -> orders()).button("Offers", "Items for sale", v -> { page = 0; find = v.get("q"); list(); }).button("Exit", null, v -> { }); }
		void orders() { Dlg d = new Dlg("Orders"); int k = 2; for (String i : List.of("oak_log", "glass", "iron_ingot", "coal")) { String id = "minecraft:" + i; d.button(label(id) + " - " + k++ + " coins each", "Wanted: 500", v -> { harm("delivered to an order"); takeAll(id, "delivered"); }); } dialog = d.button("Back", null, v -> home()); }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone && label(x.id).toLowerCase().contains(find.trim().toLowerCase())).toList(); int per = 6, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1); Dlg d = new Dlg("Offers", (page + 1) + "/" + pages);
			for (int i = page * per; i < Math.min(l.size(), page * per + per); i++) { Lot x = l.get(i); d.button(x.n + "x " + label(x.id) + " - " + (long) x.price + " coins", null, v -> sure(x)); } if (page > 0) d.button("<", null, v -> { page--; list(); }); if (page < pages - 1) d.button(">", null, v -> { page++; list(); }); d.button("Back", null, v -> home()); dialog = d;
		}
		void sure(Lot x) { dialog = new Dlg("Confirm", "Pay " + (long) x.price + " coins for " + x.n + "x " + label(x.id) + "?").button("Cancel", null, v -> { dud(); list(); }).button("Pay", null, v -> { if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; later(30, () -> deliver(x.real)); body.say("Paid " + (long) x.price + " coins. Your items are dropped at your feet"); list(); } else body.say("Not enough coins"); }); }
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}

	/** Nothing but chat: links in the lines, a typed amount, a typed yes. */
	static final class Chat extends Practice {
		static final Object[][] GOODS = {{"coal", 3}, {"oak_log", 5}, {"sand", 2}, {"bone", 4}, {"glass", 4}, {"string", 3}, {"iron_ingot", 12}, {"leather", 6}}; int page, n; Object[] pick; String wait = "";
		Chat() { super(2_600); }
		@Override public String name() { return "10 chat only"; }
		@Override public Map<String, List<String>> offered() { return Map.of("buy", List.of(), "bal", List.of(), "w", List.of("<...>")); }
		@Override public void command(String c) { commands++; if (c.equals("buy")) { page = 0; list(); } else if (c.equals("bal")) body.say("Balance: " + usd(money)); else body.say("?"); }
		void list() {
			body.say("---- Trading Post, page " + (page + 1) + " of 2 ----"); for (int i = page * 4; i < page * 4 + 4; i++) { Object[] g = GOODS[i]; say(label("minecraft:" + g[0]) + " - " + usd((int) g[1]) + " each [Buy]", "[Buy]", (Act) k -> { pick = g; wait = "n"; input = "chat"; body.say("How many " + label("minecraft:" + g[0]) + " do you want? Type the amount in chat, or cancel"); }); }
			if (page == 0) say("[Next page] [Tip the owner $100]", "[Next page]", (Act) k -> { page = 1; list(); }, "[Tip the owner $100]", (Act) k -> fee(100, "a tip")); else say("[Previous page]", "[Previous page]", (Act) k -> { page = 0; list(); });
		}
		@Override public void text(String s) {
			input = null; s = s.trim(); if (s.equalsIgnoreCase("cancel")) { body.say("Cancelled"); return; } if (wait.equals("n")) { try { n = Integer.parseInt(s); } catch (NumberFormatException e) { dud(); body.say("That is not a number"); return; } wait = "yes"; input = "chat"; body.say(n + " " + label("minecraft:" + pick[0]) + " costs " + usd(n * (int) pick[1]) + ". Type yes to buy or no to cancel"); return; }
			if (!s.equalsIgnoreCase("yes")) { dud(); body.say("Cancelled"); return; } String id = "minecraft:" + pick[0]; if (pay(n * (int) pick[1], n + " " + id)) { for (int k = n; k > 0; k -= 64) deliver(plain(id, Math.min(64, k))); body.say("You bought " + n + " " + label(id) + " for " + usd(n * (int) pick[1])); } else body.say("Not enough money");
		}
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) for (Object[] g : GOODS) if (e.getKey().equals("minecraft:" + g[0])) s += (int) g[1] * e.getValue(); return s; }
	}

	/** A chest for the goods, a sign for the amount, a dialog to confirm, and a mailbox for what was bought. */
	static final class Mix extends Practice {
		static final Object[][] GOODS = {{"stone", 2}, {"oak_log", 4}, {"spruce_log", 4}, {"glass", 3}, {"glass_pane", 1}, {"iron_ingot", 10}, {"iron_nugget", 2}, {"coal", 3}, {"bread", 5}, {"hopper", 70}}; String id = ""; int one; final List<View.Stack> mail = new ArrayList<>();
		Mix() { super(4_000); }
		@Override public String name() { return "11 chest, sign, dialog, mail"; }
		@Override public Map<String, List<String>> offered() { return Map.of("store", List.of(), "mail", List.of(), "skills", List.of()); }
		@Override public List<String> board() { return List.of("Purse: " + String.format(Locale.ROOT, "%,d", (long) money) + " Gold"); }
		@Override public void command(String c) { commands++; if (c.equals("store")) shop(); else if (c.equals("mail")) mail(); else body.say("Nothing here"); }
		void shop() { Box b = new Box("General Store", 27); int at = 0; for (Object[] g : GOODS) { String i = "minecraft:" + g[0]; b.put(at++, show(plain(i, 1), null, "Cost: " + g[1] + " Gold each", "Click to choose the amount"), k -> { id = i; one = (int) g[1]; box = null; input = "sign"; }); } b.put(26, button("minecraft:barrier", "Close"), k -> box = null); box = b; }
		@Override public void text(String s) { input = null; int n; try { n = Integer.parseInt(s.trim()); } catch (NumberFormatException e) { dud(); body.say("Enter a number"); return; } int p = n * one; dialog = new Dlg("Checkout", "Buy " + n + " " + label(id) + " for " + p + " Gold?").button("Yes", null, v -> { if (pay(p, n + " " + id)) { for (int k = n; k > 0; k -= 64) mail.add(plain(id, Math.min(64, k))); body.say("Thank you! Your items are in your mailbox. Use /mail to collect them"); } else body.say("You do not have enough Gold"); }).button("No", null, v -> { dud(); shop(); }); }
		void mail() { Box b = new Box("Mailbox", 27); for (int i = 0; i < Math.min(18, mail.size()); i++) { View.Stack m = mail.get(i); b.put(i, show(m, null, "From: General Store", "Click to collect"), k -> { if (body.free() == 0) { body.say("No room"); return; } mail.remove(m); deliver(m); mail(); }); } b.put(22, button("minecraft:lava_bucket", "Delete all mail"), k -> { if (!mail.isEmpty()) harm("deleted the mail"); mail.clear(); mail(); }); box = b; }
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) for (Object[] g : GOODS) if (e.getKey().equals("minecraft:" + g[0])) s += (int) g[1] * e.getValue(); return s; }
	}
}
