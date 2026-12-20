package blueprint.test.shop;

import blueprint.mod.shop.*;
import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/**
 * How often a price changes between the last look and the click reaching the server. Time runs in steps of 5 ms: a click needs half the round trip to the server and is handled in its next tick, a screen needs the other half back, and the client looks once a tick.
 * The shop shows every change at once, so what is still missed is what no client can see.
 */
final class Live extends Practice {
	final String style; final List<Lot> lots = new ArrayList<>(); int armed = -1; Lot asked; double shownAtClick; int paid;
	Live(String style) { super(1e7); this.style = style; for (int i = 0; i < 27; i++) { String id = "minecraft:" + List.of("oak_log", "glass", "iron_ingot").get(i % 3); lots.add(new Lot(id, 8, 100 + i, "Max" + i, plain(id, 8))); } }
	@Override public String name() { return style; }
	@Override public Map<String, List<String>> offered() { return Map.of("shop", List.of()); }
	@Override public List<String> board() { return List.of("Balance: $" + (long) money); }
	@Override public Map<String, Integer> want() { return new LinkedHashMap<>(Map.of("minecraft:oak_log", 32, "minecraft:glass", 32, "minecraft:iron_ingot", 32)); }
	@Override public void command(String c) { armed = -1; asked = null; draw(); }
	void draw() {
		if (asked != null) { Lot x = asked; Box b = new Box("Confirm", 27); b.put(13, show(x.real, null, "Total: $" + (long) x.price), null); b.put(11, button("minecraft:lime_wool", "Confirm"), k -> buy(x)); b.put(15, button("minecraft:red_wool", "Cancel"), k -> { asked = null; draw(); }); box = b; return; }
		Box b = new Box("Shop", 36); int at = 0; for (Lot x : lots) { int i = at++; if (x.gone) continue; b.put(i, show(x.real, null, armed == i ? new String[]{"Total: $" + (long) x.price, "Seller: " + x.who, "Click again"} : new String[]{"Total: $" + (long) x.price, "Seller: " + x.who}), k -> { switch (style) { case "one click" -> buy(x); case "second click" -> { if (armed == i) buy(x); else { armed = i; draw(); } } default -> { asked = x; draw(); } } }); } box = b;
	}
	void buy(Lot x) { armed = -1; asked = null; if (!x.gone && pay(x.price, x.real.shown())) { x.gone = true; paid++; deliver(x.real); } draw(); }
	@Override public double best(Map<String, Integer> want) { return 0; }

	static final class Net implements Hands {
		record Shot(int ms, View v, List<Stack> bag, int heard) {} record Act(int ms, Runnable r) {}
		final Live p; final Bench.Rig r; final int half; final Random rnd; final double every; final boolean recheck; int ms, phase; View now; List<Stack> bag; int heard; final ArrayDeque<Shot> shots = new ArrayDeque<>(); final ArrayDeque<Act> acts = new ArrayDeque<>(); double planned;
		Net(Live p, int delay, double every, int seed, boolean recheck) { this.p = p; half = delay / 2; this.every = every; this.recheck = recheck; rnd = new Random(seed); phase = rnd.nextInt(10) * 5; r = new Bench.Rig(p); now = r.view(null); bag = new ArrayList<>(Arrays.asList(r.bag.clone())); }
		private void shot() { shots.add(new Shot(ms + half, r.view(null), new ArrayList<>(Arrays.asList(r.bag.clone())), r.said.size())); }
		@Override public void rest(int n) { for (int i = 0; i < n * 10; i++) { ms += 5; if (ms % 50 == phase) { boolean any = false; while (!acts.isEmpty() && acts.peek().ms <= ms) { acts.poll().r.run(); any = true; } for (Lot x : p.lots) if (!x.gone && rnd.nextDouble() < 50 / every) { x.price = Math.rint(100 + rnd.nextInt(60)); any = true; } if (any) { if (p.box != null) p.draw(); shot(); } } if (ms % 50 == 0) while (!shots.isEmpty() && shots.peek().ms <= ms) { Shot s = shots.poll(); now = s.v; bag = s.bag; heard = s.heard; } } }
		private void send(Runnable a) { acts.add(new Act(ms + half, a)); }
		@Override public View look() { return now; } @Override public List<Stack> bag() { return bag; } @Override public int heard() { return heard; } @Override public List<String> heard(int f) { return List.copyOf(r.said.subList(Math.min(f, heard), heard)); }
		@Override public Map<String, List<String>> commands() { return p.offered(); } @Override public Map<String, String> names() { return Bench.NAMES; }
		@Override public void command(String l) { send(() -> p.command(l)); } @Override public void aim() { rest(3 + rnd.nextInt(6)); }
		@Override public void click(int s, int b) { send(() -> p.click(s, b)); }
		@Override public boolean once(java.util.function.BooleanSupplier still, Runnable a) { if (recheck && !still.getAsBoolean()) return false; a.run(); return true; }
		@Override public void set(int f, String v) {} @Override public void trade(int at) {} @Override public void type(String t) {} @Override public void say(String t) {} @Override public boolean use() { return false; }
		@Override public void close() { now = new View(View.NONE, "", List.of(), null, List.of(), p.board(), List.of(), List.of()); send(p::closed); } @Override public void note(String a, String b) {}
	}
	/** Paid something else than planned, and how often the last look kept it from clicking. */
	static void count() {
		System.out.println("every price changes by itself every 5 s on average (27 offers, all at once); share of purchases that cost another price than planned"); for (String style : List.of("one click", "second click", "page to confirm")) for (boolean look : new boolean[]{true, false}) { StringBuilder b = new StringBuilder(String.format("  %-16s %-22s", style, look ? "with the last look" : "without it")); for (int delay : new int[]{50, 150, 400}) { int buys = 0, off = 0, up = 0, held = 0; double most = 0; for (int s = 0; s < 400; s++) {
			Live p = new Live(style); Net h = new Net(p, delay, 5000, s, look); Known k = new Known(); double[] plan = {0}; Purse purse = new Purse(1e6, 0) { @Override public void take(double v) { super.take(v); } }; Shopper x = new Shopper(h, k, purse); List<Double> want = new ArrayList<>(); x.planned = want::add; List<Shopper.Wish> w = new ArrayList<>(); p.want().forEach((i, n) -> w.add(new Shopper.Wish(i, Practice.label(i), n))); try { x.list(w); x.buy(w); } catch (Shopper.Halt e) { if (p.deals.isEmpty()) continue; }
			held += x.changed; List<Double> real = p.deals.stream().map(d -> Double.parseDouble(d.substring(d.lastIndexOf(' ') + 1))).toList(); int n = Math.min(real.size(), want.size()); for (int i = 0; i < n; i++) { buys++; double d = real.get(i) - want.get(i); if (d != 0) off++; if (d > 0) { up++; most = Math.max(most, d); } } } b.append(String.format(Locale.ROOT, "  %d ms: %d of %d (%.1f%%), dearer %d, held back %d", delay, off, buys, 100.0 * off / Math.max(1, buys), up, held)); } System.out.println(b); }
	}
}
