package blueprint.test.shop;

import java.util.*;

/**
 * An auction house that answers late, silently, or while other money comes in. Whatever it does, what the learner counts must never be less than what was really paid.
 * shows: ticks until the number beside the screen follows the money, -1: it stands nowhere. brings: ticks until the goods come. takes: ticks until the money goes. income: comes in with every purchase, as a share of its price. off: the share it takes less than it says.
 */
final class Late extends Practice {
	private final String name; private final int shows, brings, takes; private final boolean silent, once; private final double income, off;
	private final List<Lot> lots = goods(41, 20); private double shown; private int page;
	private Late(String name, int shows, int brings, int takes, boolean silent, boolean once, double income, double off) { super(9_000); this.name = name; this.shows = shows; this.brings = brings; this.takes = takes; this.silent = silent; this.once = once; this.income = income; this.off = off; shown = money; }
	static List<Practice> all() {
		return List.of(
			new Late("L1 balance follows after 2 s", 40, 0, 0, false, false, 0, 0),
			new Late("L2 balance follows after 5 s", 100, 0, 0, false, false, 0, 0),
			new Late("L3 one click, goods after 4 s, not a word", 0, 80, 0, true, true, 0, 0),
			new Late("L4 one click, goods after 4 s, no balance anywhere", -1, 80, 0, true, true, 0, 0),
			new Late("L5 one click, all of it late", 100, 80, 0, true, true, 0, 0),
			new Late("L6 something is sold meanwhile", 0, 0, 0, false, false, .6, 0),
			new Late("L7 as much comes in as goes out", 0, 0, 0, false, false, 1, 0),
			new Late("L8 confirmed, goods after 4 s, no balance, not a word", -1, 80, 0, true, false, 0, 0),
			new Late("L9 the whole server is 4 s behind", 0, 0, 80, true, false, 0, 0),
			new Late("L10 cheaper than it says", 0, 0, 0, false, false, 0, .1),
			new Late("L11 one click, the whole server is 5 s behind", 0, 0, 100, true, true, 0, 0),
			new Late("L12 all late and money comes in", 30, 40, 0, true, false, .5, 0));
	}
	@Override public String name() { return name; }
	@Override public Map<String, List<String>> offered() { return Map.of("ah", List.of(), "spawn", List.of()); }
	@Override public List<String> board() { return shows < 0 ? List.of("SURVIVAL") : List.of("SURVIVAL", "Balance: $" + Repair.usd(shown)); }
	@Override public void command(String c) { commands++; if (c.equals("ah")) { page = 0; list(); } else body.say("Teleporting..."); }
	private void after(int ticks, Runnable r) { if (ticks <= 0) r.run(); else later(ticks, r); }
	private void list() {
		List<Lot> l = lots.stream().filter(x -> !x.gone).toList(); int per = 45, pages = Math.max(1, (l.size() + per - 1) / per); page = Math.clamp(page, 0, pages - 1); Box b = new Box("Auction House " + (page + 1) + "/" + pages, 54);
		for (int i = 0; i < per && page * per + i < l.size(); i++) { Lot x = l.get(page * per + i); b.put(i, show(x.real, null, "Price: $" + Repair.usd(x.price), "Seller: " + x.who, "Click to buy"), k -> { if (once) buy(x); else sure(x); }); }
		if (page > 0) b.put(45, button("minecraft:arrow", "Previous Page"), k -> { page--; list(); }); if (page < pages - 1) b.put(53, button("minecraft:arrow", "Next Page"), k -> { page++; list(); }); box = b;
	}
	private void sure(Lot x) { Box b = new Box("Confirm Purchase", 27); b.put(13, show(x.real, null, "Price: $" + Repair.usd(x.price)), null); b.put(15, button("minecraft:red_stained_glass_pane", "Cancel"), k -> { dud(); list(); }); b.put(11, button("minecraft:lime_stained_glass_pane", "Confirm"), k -> buy(x)); box = b; }
	private void buy(Lot x) {
		after(takes, () -> {
			double cost = Math.round(x.price * (1 - off) * 100) / 100.0; if (x.gone || !pay(cost, x.real.shown())) { if (!silent) body.say("This listing is no longer available"); return; }
			x.gone = true; money += Math.round(cost * income * 100) / 100.0; double now = money; after(shows, () -> shown = now); after(brings, () -> deliver(x.real)); if (!silent) body.say("You bought " + x.n + "x " + x.real.name()); if (takes > 0 && box != null) list();
		});
		if (takes == 0) list();
	}
	@Override public double best(Map<String, Integer> want) { return all(lots, want); }
}
