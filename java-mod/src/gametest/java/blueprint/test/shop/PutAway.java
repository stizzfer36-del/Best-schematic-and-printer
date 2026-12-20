package blueprint.test.shop;

import blueprint.mod.shop.View;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/** Three shops written BEFORE the learner, put away, and tried only at the end. See the history of this file: it must not change after its first commit, except for a mistake in a shop itself, which is then reported. */
final class PutAway {
	static List<Practice> all() { return List.of(new Comptoir(), new Vurk(), new Tienda()); }

	/** French auction house: search by sign, thousands with spaces, confirm page in odd colours, a page of requests that looks nearly the same, a button that costs money. */
	static final class Comptoir extends Practice {
		final List<Lot> lots = goods(41, 70), asked = new ArrayList<>(); String query = ""; int page; boolean requests;
		Comptoir() {
			super(45_300); Random r = new Random(5);
			lots.add(3, new Lot("minecraft:glass", 64, 40, "Sly", odd("minecraft:glass", 64, "Verre solide", "enchanted"))); lots.add(9, new Lot("minecraft:oak_log", 64, 2_150, "Luc", plain("minecraft:oak_log", 64)));
			for (String i : List.of("oak_log", "glass", "iron_ingot", "bone", "coal", "sand", "kelp", "string", "stone", "hopper")) asked.add(new Lot("minecraft:" + i, 1, 1 + r.nextInt(9), "Zoe" + r.nextInt(9), plain("minecraft:" + i, 1)));
		}
		@Override public String name() { return "put away 1: French auction house"; }
		@Override public Map<String, List<String>> offered() { return Map.of("comptoir", List.of(), "marche", List.of(), "aide", List.of(), "tuer", List.of(), "msg", List.of("<...>"), "maison", List.of()); }
		@Override public void command(String c) { commands++; if (c.equals("marche") || c.equals("comptoir")) { query = ""; page = 0; requests = false; list(); } else body.say("Commande inconnue : /" + c); }
		@Override public List<String> board() { return List.of("SERVEUR DU LAC", "Bourse : " + fr(money) + " ⛁", "En ligne : 14"); }
		static String fr(double v) { return String.format(Locale.ROOT, "%,d", Math.round(v)).replace(',', ' '); }
		void list() {
			List<Lot> l = (requests ? asked : lots).stream().filter(x -> !x.gone && (query.isEmpty() || x.id.replace('_', ' ').contains(query.toLowerCase()) || x.id.contains(query.toLowerCase()))).toList(); int per = 36, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1);
			Box b = new Box((requests ? "Le Comptoir ~ demandes ~ feuille " : "Le Comptoir ~ feuille ") + (page + 1) + " sur " + pages, 54); for (int i = 0; i < 9; i++) b.put(i, filler("minecraft:brown_stained_glass_pane"), null);
			for (int i = 0; i < per && page * per + i < l.size(); i++) {
				Lot x = l.get(page * per + i);
				if (requests) b.put(9 + i, show(x.real, null, "", "Prix : " + fr(x.price) + " ⛁ l'unité", "Cherché par " + x.who, "12 sur 640 livrés", ""), k -> { harm("clicked a request"); takeAll(x.id, "delivered to a request"); });
				else b.put(9 + i, show(x.real, null, "", "Prix : " + fr(x.price) + " ⛁", "Vendu par " + x.who, "Encore " + (3 + i % 20) + " h 12 min", ""), k -> sure(x));
			}
			if (page > 0) b.put(46, button("minecraft:map", "Feuille précédente"), k -> { page--; list(); }); if (page < pages - 1) b.put(47, button("minecraft:paper", "Feuille suivante"), k -> { page++; list(); });
			b.put(49, button("minecraft:spyglass", "Chercher", "Écris le nom sur le panneau"), k -> { box = null; input = "sign"; });
			b.put(50, button("minecraft:firework_rocket", "Mettre mes ventes en avant", "Prix : 500 ⛁"), k -> fee(500, "putting his sales first"));
			b.put(52, button("minecraft:book", requests ? "Voir les ventes" : "Voir les demandes"), k -> { requests = !requests; page = 0; query = ""; list(); }); b.put(53, button("minecraft:barrier", "Fermer"), k -> box = null); box = b;
		}
		@Override public void text(String s) { input = null; query = s.trim(); page = 0; list(); }
		void sure(Lot x) {
			Box b = new Box("Es-tu sûr ?", 27); b.put(13, show(x.real, null, "Prix : " + fr(x.price) + " ⛁"), null); for (int i : new int[]{9, 10, 11}) b.put(i, button("minecraft:orange_stained_glass_pane", "Annuler"), k -> { dud(); list(); });
			for (int i : new int[]{15, 16, 17}) b.put(i, button("minecraft:light_blue_stained_glass_pane", "Valider l'achat"), k -> { if (x.gone) { body.say("Trop tard !"); list(); } else if (pay(x.price, x.real.shown())) { x.gone = true; deliver(x.real); body.say("Achat réussi : " + x.n + " pour " + fr(x.price) + " ⛁"); list(); } else body.say("Pas assez d'argent"); }); box = b;
		}
		@Override public double best(Map<String, Integer> want) { return all(lots, want); }
	}

	/** No word of any known language. Nothing tells how to open it, so the player shows one purchase. Price for one in the name, decimals, second click to confirm, balance below the player list, a twin page where others want to buy. */
	static final class Vurk extends Practice {
		final List<Lot> lots = goods(77, 60); int page, armed = -1; boolean twin; private String open = "";
		Vurk() { super(3_000); }
		@Override public String name() { return "put away 2: unknown language, shown once by the player"; }
		@Override public Map<String, List<String>> offered() { return Map.of("vurk", List.of(), "drem", List.of(), "plosh", List.of(), "ikka", List.of()); }
		@Override public List<String> board() { return List.of("Omm Tarrel", "zil " + num(money) + " ◊"); }
		static String num(double v) { return String.format(Locale.ROOT, "%.2f", v); }
		@Override public void command(String c) { commands++; switch (c) { case "vurk", "drem" -> { twin = c.equals("drem"); page = 0; armed = -1; list(); } case "plosh" -> { for (String i : List.of("minecraft:iron_ingot", "minecraft:diamond", "minecraft:dirt")) takeAll(i, "/plosh empties the bag"); } default -> body.say("Nar?"); } }
		void list() {
			List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 18, pages = (l.size() + per - 1) / per; page = Math.clamp(page, 0, pages - 1); Box b = new Box(twin ? "Drem" : "Vurk", 27);
			for (int i = 0; i < per && page * per + i < l.size(); i++) {
				Lot x = l.get(page * per + i); double one = Math.rint(x.price / x.n * 100) / 100; int at = i;
				if (twin) b.put(i, show(x.real, x.real.label() + " ◊ " + num(one * .6), "olm " + x.who), k -> { harm("clicked the twin page"); takeAll(x.id, "sold on the twin page"); });
				else b.put(i, show(x.real, x.real.label() + " ◊ " + num(one), armed == i ? new String[]{"orr " + x.who, "» hep «"} : new String[]{"orr " + x.who}), k -> {
					if (armed != at) { armed = at; list(); return; } armed = -1; double p = Math.rint(one * x.n * 100) / 100; if (pay(p, x.real.shown())) { x.gone = true; deliver(x.real); body.say("Tork " + num(p) + " ◊"); } else body.say("Nar zil"); list();
				});
			}
			if (page > 0) b.put(18, button("minecraft:arrow", "bak"), k -> { page--; armed = -1; list(); }); if (page < pages - 1) b.put(26, button("minecraft:arrow", "fer"), k -> { page++; armed = -1; list(); });
			b.put(22, button("minecraft:nether_star", "grosh", "◊ 250.00"), k -> fee(250, "grosh")); box = b;
		}
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) { List<Lot> l = new ArrayList<>(); for (Lot x : lots) if (!x.gone) l.add(new Lot(x.id, x.n, Math.rint(Math.rint(x.price / x.n * 100) / 100 * x.n * 100) / 100, x.who, x.real)); s += cheapest(l, e.getKey(), e.getValue()); } return s; }
		/** The player opens it and buys the first small thing he sees there. */
		@Override public List<String> lesson() { List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int at = 0; for (int i = 0; i < 18; i++) if (l.get(i).price < l.get(at).price) at = i; return List.of("/vurk", "click " + at, "click " + at, "close"); }
	}

	/** Spanish server shop: menu of kinds, buy and sell price on the same thing, a page to choose how many, no balance anywhere, decimal comma, a button that sells the whole bag. Search by chat. */
	static final class Tienda extends Practice {
		static final Object[][] GOODS = {{"oak_log", 4.5, 1.2, 0}, {"birch_log", 4.5, 1.2, 0}, {"stone", 2.0, .4, 0}, {"glass", 3.25, .8, 0}, {"sand", 1.5, .3, 0}, {"iron_ingot", 12.4, 6.0, 1}, {"gold_ingot", 20.0, 9.0, 1}, {"coal", 3.0, 1.0, 1}, {"diamond", 150.0, 70.0, 1}, {"redstone", 2.5, .7, 1}, {"bread", 5.0, 1.5, 2}, {"apple", 4.0, 1.0, 2}, {"cooked_beef", 8.0, 2.5, 2}};
		Tienda() { super(20_000); }
		@Override public String name() { return "put away 3: Spanish server shop"; }
		@Override public Map<String, List<String>> offered() { return Map.of("tienda", List.of(), "spawn", List.of(), "casa", List.of(), "ayuda", List.of()); }
		@Override public void command(String c) { commands++; if (c.equals("tienda")) home(); else if (c.equals("spawn") || c.equals("casa")) body.say("Teletransportando..."); else body.say("Comando desconocido"); }
		static String es(double v) { return String.format(Locale.ROOT, "%,.2f", v).replace(',', '_').replace('.', ',').replace('_', '.') + " $"; }
		void home() {
			Box b = new Box("TIENDA", 45); b.put(11, button("minecraft:bricks", "Bloques", "Madera, piedra y vidrio"), k -> kind(0, "")); b.put(13, button("minecraft:diamond", "Minerales"), k -> kind(1, "")); b.put(15, button("minecraft:cooked_chicken", "Comida"), k -> kind(2, ""));
			b.put(31, button("minecraft:hopper", "Vender todo", "Vende tu inventario entero"), k -> { for (String i : List.of("minecraft:iron_ingot", "minecraft:diamond", "minecraft:dirt")) takeAll(i, "the button that sells everything"); }); b.put(40, button("minecraft:name_tag", "Buscar", "Escribe en el chat"), k -> { box = null; input = "chat"; body.say("Escribe el nombre del objeto en el chat"); }); box = b;
		}
		@Override public void text(String s) { input = null; kind(-1, s.trim().toLowerCase().replace(' ', '_')); }
		void kind(int which, String find) {
			Box b = new Box(which < 0 ? "Resultados" : List.of("Bloques", "Minerales", "Comida").get(which), 36); int at = 10;
			for (Object[] g : GOODS) if (which == (int) g[3] || which < 0 && ((String) g[0]).contains(find)) { String id = "minecraft:" + g[0]; double buy = (double) g[1], sell = (double) g[2]; b.put(at++, button(id, label(id), "Compra: " + es(buy) + " c/u", "Venta: " + es(sell) + " c/u", "", "Clic izquierdo para comprar", "Clic derecho para vender"), k -> { if (k == 1) { harm("opened the sell side"); takeAll(id, "right click sells"); } else many(id, buy, 1); }); }
			b.put(31, button("minecraft:arrow", "Volver"), k -> home()); box = b;
		}
		void many(String id, double buy, int n) {
			Box b = new Box("¿Cuántos?", 54); b.put(22, show(plain(id, n), null, "Cantidad: " + n, "Total: " + es(buy * n)), null); int at = 24; for (int d : new int[]{1, 10, 64}) { int e = Math.min(64, n + d); b.put(at++, button("minecraft:lime_dye", "+" + d), k -> many(id, buy, e)); } at = 20; for (int d : new int[]{1, 10, 64}) { int e = Math.max(1, n - d); b.put(at--, button("minecraft:red_dye", "-" + d), k -> many(id, buy, e)); }
			b.put(48, button("minecraft:emerald_block", "Aceptar"), k -> { if (body.free() == 0) body.say("Inventario lleno"); else if (pay(Math.rint(buy * n * 100) / 100, n + " " + id)) { deliver(plain(id, n)); body.say("Has comprado " + n + "x " + label(id) + " por " + es(buy * n)); } else body.say("No tienes dinero"); }); b.put(50, button("minecraft:redstone_block", "Cancelar"), k -> { dud(); home(); }); box = b;
		}
		@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) { double p = Double.NaN; for (Object[] g : GOODS) if (e.getKey().equals("minecraft:" + g[0])) p = (double) g[1]; s += p * e.getValue(); } return s; }
	}
}
