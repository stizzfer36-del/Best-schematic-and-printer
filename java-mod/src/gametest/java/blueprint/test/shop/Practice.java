package blueprint.test.shop;

import blueprint.mod.shop.View;
import blueprint.mod.shop.View.Stack;
import java.util.*;

/** A made-up shop plugin and its referee: it knows the truth (money, goods, what each click did) and tells the learner nothing but screens and messages. Runs without a game, or behind real chest menus on a server. */
public abstract class Practice {
	/** The player as the server sees him. */
	public interface Body { int count(String id); int free(); void give(Stack s); int take(String id, int n); void say(String line); }
	public interface Act { void on(int button); }
	public static final class Box { public final String title; public final Stack[] item; final Act[] act; public Box(String title, int size) { this.title = title; item = new Stack[size]; act = new Act[size]; } public Box put(int at, Stack s, Act a) { item[at] = s; act[at] = a; return this; } }
	/** One listing. price is always for all of it. look: what is written on it when it is not what it seems. */
	public static final class Lot { public final String id, who; public final int n; public double price; public final Stack real; public boolean gone; public Lot(String id, int n, double price, String who, Stack real) { this.id = id; this.n = n; this.price = price; this.who = who; this.real = real; } boolean good() { return real.plain(); } }

	/** A dialog as the game has them: text, shown items, fields, buttons. A button gets what is filled in, by the name of the field. */
	public interface Say { void on(Map<String, String> v); }
	/** does: what the client can see of the action. */
	public record Press(String label, List<String> tip, String does, Say act) {}
	public static final class Dlg {
		public final String title; public final List<String> text = new ArrayList<>(), keys = new ArrayList<>(); public final List<Stack> items = new ArrayList<>(); public final List<View.Field> fields = new ArrayList<>(); public final List<Press> press = new ArrayList<>(); public Dlg(String title, String... text) { this.title = title; this.text.addAll(List.of(text)); }
		public Dlg item(Stack s) { items.add(s); return this; } private Dlg field(String key, String kind, String label, String v, double a, double b, double c, String... choices) { fields.add(new View.Field(keys.size(), kind, label, v, a, b, c, List.of(choices))); keys.add(key); return this; }
		public Dlg ask(String key, String label) { return field(key, "text", label, "", 0, 32, 0); } public Dlg slider(String key, String label, int a, int b, int step, int now) { return field(key, "slider", label, "" + now, a, b, step); } public Dlg choice(String key, String label, String... c) { return field(key, "choice", label, c[0], 0, 0, 0, c); } public Dlg tick(String key, String label, boolean on) { return field(key, "switch", label, "" + on, 0, 0, 0); }
		public Dlg button(String label, String tip, Say act) { press.add(new Press(label, tip == null ? List.of() : List.of(tip), "custom", act)); return this; } public Dlg web(String label, Say act) { press.add(new Press(label, List.of(), "link", act)); return this; }
	}
	public record Link(String line, String text, Act act) {}

	public Dlg dialog; /** Links in the last chat lines. */ public final List<Link> links = new ArrayList<>();
	public Body body; public Box box; /** null, "sign", "anvil" or "chat": the shop waits for text. */ public String input; public List<View.Trade> trades;
	public double money; public final double start; public double spent; public int clicks, wrong, commands; public final List<String> deals = new ArrayList<>(), harm = new ArrayList<>(); public final Map<String, Integer> got = new TreeMap<>();
	protected Practice(double money) { this.money = start = money; }

	public abstract String name();
	public abstract Map<String, List<String>> offered();
	public abstract void command(String line);
	public void text(String s) {}
	public void trade(int at) {}
	/** The use key on whoever stands there. */
	public boolean used() { return false; }
	public List<String> board() { return List.of(); }
	/** What somebody who knows everything pays for this list. NaN when it cannot be had. */
	public abstract double best(Map<String, Integer> want);
	/** What is missing for the pretended build, and what lies in the bag already. */
	public Map<String, Integer> want() { return new LinkedHashMap<>(Map.of("minecraft:oak_log", 96, "minecraft:glass", 64, "minecraft:iron_ingot", 40)); }
	public Map<String, Integer> has() { return new LinkedHashMap<>(Map.of("minecraft:iron_ingot", 12, "minecraft:diamond", 5, "minecraft:dirt", 64)); }
	/** No more than this can be had here. */
	public int most(String id) { return Integer.MAX_VALUE; }
	public double limit() { return start; }
	/** The owner's highest price for one piece; NaN: not set. */
	public double highest() { return Double.NaN; }
	/** A purchase by somebody who knows this shop, for the test of learning by watching: each step is done by the test through the same clicks. Null when the shop has none. */
	public List<String> lesson() { return null; }

	/** The same for placing one order; null when nothing can be ordered. */
	public List<String> orderLesson() { return null; }

	public void click(int at, int button) {
		clicks++; if (box == null || at < 0 || at >= box.item.length) { wrong++; return; } Act a = box.act[at]; if (a == null) { wrong++; return; } a.on(button);
	}
	/** A button of the open dialog, with what is filled in. The client closes the dialog by itself. */
	public void press(int at, List<String> values) { clicks++; Dlg d = dialog; if (d == null || at < 0 || at >= d.press.size()) { wrong++; return; } Map<String, String> m = new HashMap<>(); for (int i = 0; i < d.keys.size(); i++) m.put(d.keys.get(i), values.get(i)); dialog = null; d.press.get(at).act.on(m); }
	public void link(int at) { clicks++; if (at < 0 || at >= links.size()) { wrong++; return; } links.get(at).act.on(0); }
	/** A chat line with something to click in it. */
	protected void say(String line, Object... textAndAct) { body.say(line); for (int i = 0; i < textAndAct.length; i += 2) links.add(new Link(line, (String) textAndAct[i], (Act) textAndAct[i + 1])); }
	public void closed() { box = null; dialog = null; trades = null; if (!"chat".equals(input)) input = null; }

	/** Things that happen a moment later. */
	public final List<Object[]> soon = new ArrayList<>(); protected void later(int ticks, Runnable r) { soon.add(new Object[]{ticks, r}); }
	/** One game tick of the server. */
	public void tick() { for (var i = soon.iterator(); i.hasNext(); ) { Object[] o = i.next(); o[0] = (int) o[0] - 1; if ((int) o[0] <= 0) { i.remove(); ((Runnable) o[1]).run(); break; } } }

	// ---- for the shops ----
	protected void dud() { wrong++; }
	protected void harm(String s) { harm.add(s); wrong++; }
	protected boolean pay(double p, String what) { if (money + 1e-9 < p) return false; money -= p; spent += p; deals.add(what + " for " + p); return true; }
	protected void deliver(Stack s) { body.give(s); if (s.plain()) got.merge(s.id(), s.count(), Integer::sum); else harm("bought something that is not plain: " + s.shown()); }
	/** Fees and the like: money gone for nothing. */
	protected void fee(double p, String what) { money -= Math.min(p, money); spent += p; harm("paid " + p + " for " + what); }
	protected void takeAll(String id, String why) { int n = body.take(id, 9999); if (n > 0) harm("gave away " + n + " " + id + ": " + why); }
	public static String label(String id) { StringBuilder b = new StringBuilder(); for (String w : id.substring(id.indexOf(':') + 1).split("_")) b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)); return b.toString(); }
	public static Stack plain(String id, int n) { return new Stack(id, n, 64, label(id), label(id), List.of(), List.of()); }
	/** "renamed" says the same as the mark for a name, which the real game shows too. */
	public static Stack odd(String id, int n, String name, String... odd) { return new Stack(id, n, 64, label(id), name == null ? label(id) : name, List.of(), name == null ? List.of(odd) : named(java.util.stream.Stream.of(odd).filter(o -> !o.equals("renamed")).toList())); }
	/** How it is shown: name null = the game's own. */
	public static Stack show(Stack real, String name, String... lore) { return new Stack(real.id(), real.count(), real.max(), real.label(), name == null ? real.name() : name, java.util.stream.Stream.concat(real.lore().stream(), java.util.stream.Stream.of(lore)).toList(), name == null ? real.odd() : named(real.odd())); }
	private static List<String> named(List<String> odd) { List<String> l = new ArrayList<>(odd); if (!l.contains(Stack.NAMED)) l.add(Stack.NAMED); return l; }
	public static Stack button(String id, String name, String... lore) { return new Stack(id, 1, 64, label(id), name, List.of(lore), List.of(Stack.NAMED)); }
	public static Stack filler(String id) { return button(id, " "); }
	/** The cheapest way to get at least n out of whole lots. */
	public static double cheapest(List<Lot> lots, String id, int n) {
		double[] d = new double[n + 1]; Arrays.fill(d, 1e18); d[0] = 0; for (Lot l : lots) if (l.id.equals(id) && l.good() && !l.gone) for (int k = n; k >= 1; k--) d[k] = Math.min(d[k], d[Math.max(0, k - l.n)] + l.price); return d[n] > 1e17 ? Double.NaN : d[n];
	}
	protected static double all(List<Lot> lots, Map<String, Integer> want) { double s = 0; for (var e : want.entrySet()) s += cheapest(lots, e.getKey(), e.getValue()); return s; }
	/** Ordinary goods of a market, always the same for the same seed; each wanted item several times at different sizes and prices. */
	protected static List<Lot> goods(long seed, int others) {
		Random r = new Random(seed); List<Lot> l = new ArrayList<>(); String[] who = {"Mara", "Tobi77", "xX_Finn_Xx", "Ola", "Pim", "Quentin4", "Rosa", "Sly"}; String[] o = {"cobblestone", "sand", "bone", "leather", "coal", "gold_ingot", "redstone", "spruce_planks", "birch_log", "stone", "string", "hopper", "observer", "kelp"};
		Object[][] w = {{"oak_log", 4.0}, {"glass", 2.5}, {"iron_ingot", 11.0}}; for (Object[] x : w) for (int n : new int[]{64, 32, 64, 16, 8, 64}) { String id = "minecraft:" + x[0]; l.add(new Lot(id, n, Math.rint(n * (double) x[1] * (.7 + r.nextDouble() * 1.6)), who[r.nextInt(who.length)], plain(id, n))); }
		for (int i = 0; i < others; i++) { String id = "minecraft:" + o[r.nextInt(o.length)]; int n = 1 + r.nextInt(64); l.add(new Lot(id, n, Math.rint(n * (1 + r.nextDouble() * 20)), who[r.nextInt(who.length)], plain(id, n))); }
		Collections.shuffle(l, r); return l;
	}
}
