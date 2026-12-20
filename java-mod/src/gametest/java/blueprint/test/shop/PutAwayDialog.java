package blueprint.test.shop;

import java.util.*;

/** The fourth shop put away, written before the learner knew anything about dialogs. Must not change after its first commit, except for a mistake in the shop itself, which is then reported. */
final class PutAwayDialog extends Practice {
	// price of one, and how many are left
	final Map<String, double[]> goods = new LinkedHashMap<>(); final List<Integer> waiting = new ArrayList<>(); final List<String> what = new ArrayList<>(); int page;
	PutAwayDialog() { super(1_850); Object[][] g = {{"oak_log", 3.75, 400}, {"birch_log", 3.5, 90}, {"glass", 2.4, 300}, {"glass_pane", .9, 500}, {"iron_ingot", 9.95, 250}, {"iron_block", 88, 12}, {"sand", 1.1, 700}, {"coal", 2.2, 300}, {"bread", 4, 60}, {"kelp", .5, 900}, {"hopper", 60, 20}}; for (Object[] x : g) goods.put("minecraft:" + x[0], new double[]{((Number) x[1]).doubleValue(), (int) x[2]}); }
	@Override public String name() { return "put away 4: Dutch dialogs, slider, goods to be fetched"; }
	@Override public Map<String, List<String>> offered() { return Map.of("winkel", List.of(), "afhalen", List.of(), "regels", List.of(), "weggooien", List.of()); }
	static String nl(double v) { return "€ " + String.format(Locale.ROOT, "%.2f", v).replace('.', ','); }
	@Override public void command(String c) { commands++; switch (c) { case "winkel" -> { page = 0; home(); } case "afhalen" -> fetch(); case "weggooien" -> { for (String i : List.of("minecraft:iron_ingot", "minecraft:diamond")) takeAll(i, "/weggooien"); } default -> body.say("Onbekend commando"); } }
	void home() {
		dialog = new Dlg("De Winkel", "Welkom! Saldo: " + nl(money)).ask("naam", "Naam van het product").button("Zoeken", null, v -> list(v.get("naam"))).button("Alles bekijken", null, v -> list("")).button("Loterij", "Een lot kost € 100,00", v -> fee(100, "a lottery ticket")).web("Website", v -> harm("opened a web link")).button("Sluiten", null, v -> { });
	}
	void list(String find) {
		List<String> l = goods.keySet().stream().filter(i -> label(i).toLowerCase().contains(find.trim().toLowerCase())).toList(); int per = 5; Dlg d = new Dlg("Aanbod", l.isEmpty() ? "Niets gevonden" : "Saldo: " + nl(money)); page = Math.clamp(page, 0, Math.max(0, (l.size() - 1) / per));
		for (int i = page * per; i < Math.min(l.size(), page * per + per); i++) { String id = l.get(i); d.button(label(id) + " – " + nl(goods.get(id)[0]) + " per stuk", "Nog " + (int) goods.get(id)[1] + " op voorraad", v -> many(id)); }
		if (page > 0) d.button("Vorige", null, v -> { page--; list(find); }); if ((page + 1) * per < l.size()) d.button("Volgende", null, v -> { page++; list(find); }); d.button("Terug", null, v -> { page = 0; home(); }); dialog = d;
	}
	void many(String id) { dialog = new Dlg("Hoeveel?", nl(goods.get(id)[0]) + " per stuk").item(plain(id, 1)).slider("aantal", "Aantal", 1, 64, 1, 1).button("Verder", null, v -> sure(id, (int) Double.parseDouble(v.get("aantal")))).button("Annuleren", null, v -> { dud(); home(); }); }
	void sure(String id, int n) {
		double p = Math.rint(goods.get(id)[0] * n * 100) / 100; dialog = new Dlg("Weet je het zeker?", n + " × " + label(id) + " voor " + nl(p)).button("Ja", null, v -> { if (pay(p, n + " " + id)) { goods.get(id)[1] -= n; what.add(id); waiting.add(n); body.say("Gekocht! Je bestelling ligt klaar: /afhalen"); } else body.say("Te weinig geld"); }).button("Nee", null, v -> { dud(); home(); });
	}
	void fetch() { Box b = new Box("Afhalen", 27); for (int i = 0; i < Math.min(26, what.size()); i++) { int at = i; b.put(i, show(plain(what.get(i), waiting.get(i)), null, "Klik om te pakken"), k -> { if (body.free() == 0) { body.say("Je tas is vol"); return; } deliver(plain(what.remove(at), waiting.remove(at))); fetch(); }); } b.put(26, button("minecraft:barrier", "Sluiten"), k -> box = null); box = b; }
	@Override public double best(Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) s += Math.rint(goods.get(e.getKey())[0] * e.getValue() * 100) / 100; return s; }
}
