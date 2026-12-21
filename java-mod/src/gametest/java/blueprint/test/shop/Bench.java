package blueprint.test.shop;

import blueprint.mod.shop.*;
import blueprint.mod.shop.View.*;
import blueprint.mod.shop.View.Stack;
import java.util.*;
import java.util.function.*;

/** The learner against the practice shops, without a game. The screens come late and in two halves, as over a network. */
public final class Bench {
	static final List<String> MORE = List.of("glass_pane", "glass_bottle", "tinted_glass", "iron_block", "iron_nugget", "iron_ore", "oak_planks", "stripped_oak_log", "dark_oak_log", "raw_iron", "iron_door", "iron_bars", "spyglass", "emerald", "stone", "diamond", "bone_meal", "bone_block", "coal_block", "sandstone", "spruce_log", "gold_nugget", "redstone_block");
	/** Server side: the shop, the bag, what was said. Can be built again and brought to the same state by doing the same things again. */
	static final class Rig implements Practice.Body {
		final Practice p; final Stack[] bag = new Stack[36]; final List<String> said = new ArrayList<>();
		Rig(Practice p) { this.p = p; p.body = this; p.has().forEach((i, n) -> { for (int k = n; k > 0; k -= 64) give(Practice.plain(i, Math.min(64, k))); }); }
		@Override public int count(String id) { int n = 0; for (Stack s : bag) if (s != null && s.id().equals(id)) n += s.count(); return n; }
		@Override public int free() { int n = 0; for (Stack s : bag) if (s == null) n++; return n; }
		@Override public void give(Stack s) { int left = s.count(); for (int i = 0; i < 36 && left > 0; i++) if (bag[i] != null && bag[i].id().equals(s.id()) && bag[i].odd().equals(s.odd()) && bag[i].name().equals(s.name()) && bag[i].count() < 64) { int n = Math.min(left, 64 - bag[i].count()); bag[i] = with(bag[i], bag[i].count() + n); left -= n; } for (int i = 0; i < 36 && left > 0; i++) if (bag[i] == null) { int n = Math.min(64, left); bag[i] = with(s, n); left -= n; } if (left > 0) p.harm.add("no room, lost " + left + " " + s.id()); }
		@Override public int take(String id, int n) { int t = 0; for (int i = 0; i < 36 && t < n; i++) if (bag[i] != null && bag[i].id().equals(id)) { int k = Math.min(n - t, bag[i].count()); t += k; bag[i] = bag[i].count() == k ? null : with(bag[i], bag[i].count() - k); } return t; }
		@Override public void say(String l) { said.add(l); }
		static Stack with(Stack s, int n) { return new Stack(s.id(), n, s.max(), s.label(), s.name(), List.of(), s.odd()); }
		void type(String s) { if (p.input == null) { p.harm.add("talked in public chat: " + s); return; } if (p.input.equals("chat") || p.input.equals("sign") || p.input.equals("anvil")) p.text(s); }
		View view(List<String> values) {
			List<Slot> l = new ArrayList<>(); String kind = View.NONE, title = ""; List<Trade> tr = List.of(); List<String> text = List.of(); List<Field> f = new ArrayList<>();
			if ("sign".equals(p.input)) kind = View.SIGN; else if ("anvil".equals(p.input)) kind = View.ANVIL; else if (p.dialog != null) {
				var d = p.dialog; kind = View.DIALOG; title = d.title; text = d.text; int i = 0; for (var b : d.press) l.add(new Slot(i++, false, new Stack(View.BUTTON, 1, 1, "", b.label(), b.tip(), b.does().equals("link") ? List.of("link") : List.of()))); i = View.SHOWN; for (Stack s : d.items) l.add(new Slot(i++, false, s)); for (Field x : d.fields) f.add(values == null || values.size() <= x.at() ? x : new Field(x.at(), x.kind(), x.label(), values.get(x.at()), x.low(), x.high(), x.step(), x.choices()));
			} else if (p.trades != null) { kind = View.TRADES; tr = p.trades; } else if (p.box != null) { kind = View.BOX; title = p.box.title; for (int i = 0; i < p.box.item.length; i++) l.add(new Slot(i, false, p.box.item[i])); for (int i = 0; i < 36; i++) l.add(new Slot(p.box.item.length + i, true, bag[i])); }
			for (int i = 0; i < p.links.size(); i++) { var k = p.links.get(i); if (said.lastIndexOf(k.line()) < said.size() - 10) continue; int a = 0, b = k.line().indexOf(k.text()); for (var o : p.links) if (o.line().equals(k.line()) && k.line().indexOf(o.text()) < b) a = Math.max(a, k.line().indexOf(o.text()) + o.text().length()); String s = k.line().substring(a, b + k.text().length()); l.add(new Slot(View.CHAT + i, false, new Stack(View.LINK, 1, 1, "", k.text(), List.of(s), List.of()))); }
			return new View(kind, title, l, null, tr, p.board(), text, f);
		}
	}
	/** Client side: what is seen comes a few ticks late. Every action is written down, so that the truth about any other click can be found out afterwards. */
	static final class Sim implements Hands {
		final Supplier<Practice> make; final Rig r; final List<Consumer<Rig>> done = new ArrayList<>(); final List<String> log = new ArrayList<>(); final Random rnd = new Random(1); View now; int due = -1, half = -1; List<String> values; List<Stack> bag; int heard; long ticks; boolean teaching;
		int most = 5; /** Other players buy and change prices. */ boolean busy; int sold, raised;
		Sim(Supplier<Practice> make) { this.make = make; r = new Rig(make.get()); now = r.view(null); bag = copy(); }
		private List<Stack> copy() { return new ArrayList<>(Arrays.asList(r.bag.clone())); }
		private void act(Consumer<Rig> a) { if (busy && rnd.nextInt(4) == 0) { int seed = rnd.nextInt(); Consumer<Rig> o = x -> other(x, seed); done.add(o); o.accept(r); } done.add(a); a.accept(r); due = 2 + rnd.nextInt(most); }
		/** Somebody else is quicker, or puts up a price: only while the list is open, a page to confirm must keep its word. */
		private void other(Rig x, int seed) {
			Object l; try { var f = x.p.getClass().getDeclaredField("lots"); f.setAccessible(true); l = f.get(x.p); } catch (ReflectiveOperationException e) { return; } if (x.view(null).shown().stream().filter(s -> !s.item().name().isBlank()).count() < 7) return; List<Practice.Lot> w = ((List<?>) l).stream().map(o -> (Practice.Lot) o).filter(o -> !o.gone && o.real.plain() && x.p.want().containsKey(o.id)).toList(); if (w.size() < 12) return; Random q = new Random(seed); Practice.Lot t = w.stream().sorted(Comparator.comparingDouble(o -> o.price / o.n)).toList().get(q.nextInt(6)); if (q.nextBoolean()) { t.gone = true; if (x == r) sold++; } else { t.price = Math.rint(t.price * 1.6); if (x == r) raised++; }
		}
		private View blank() { return new View(View.NONE, "", List.of(), null, List.of(), r.p.board(), List.of(), List.of()); }
		/** The numbers beside the screen are this many ticks old. */ int old; private final Deque<List<String>> boards = new ArrayDeque<>();
		@Override public View look() { return old == 0 || boards.isEmpty() ? now : new View(now.kind(), now.title(), now.slots(), now.cursor(), now.trades(), boards.getFirst(), now.text(), now.fields()); }
		@Override public List<Stack> bag() { return bag; }
		@Override public int heard() { return heard; }
		@Override public List<String> heard(int from) { return List.copyOf(r.said.subList(Math.min(from, heard), heard)); }
		@Override public Map<String, List<String>> commands() { return r.p.offered(); }
		@Override public Map<String, String> names() { return NAMES; }
		@Override public void command(String l) { log.add("/" + l); act(x -> x.p.command(l)); }
		@Override public void click(int at, int button) {
			log.add("click " + at); if (now.kind().equals(View.DIALOG) && at < View.SHOWN) { List<String> v = new ArrayList<>(); for (Field f : now.fields()) v.add(f.value()); act(x -> x.p.press(at, v)); values = null; now = blank(); } else if (at >= View.CHAT) act(x -> x.p.link(at - View.CHAT)); else act(x -> x.p.click(at, button)); }
		@Override public void aim() { rest(3); }
		@Override public boolean once(java.util.function.BooleanSupplier still, Runnable a) { if (!still.getAsBoolean()) return false; a.run(); return true; }
		@Override public void set(int at, String v) { log.add("set " + at + "=" + v); values = new ArrayList<>(); for (Field f : now.fields()) values.add(f.at() == at ? v : f.value()); now = r.view(values); }
		@Override public void trade(int at) { log.add("trade " + at); act(x -> x.p.trade(at)); }
		@Override public void type(String t) { log.add("type " + t); if (!now.kind().equals(View.SIGN) && !now.kind().equals(View.ANVIL)) return; now = blank(); act(x -> { if (!"chat".equals(x.p.input)) x.type(t); }); }
		@Override public void say(String t) { log.add("say " + t); act(x -> x.type(t)); }
		@Override public void close() { log.add("close"); values = null; now = blank(); done.add(x -> x.p.closed()); r.p.closed(); due = -1; }
		@Override public boolean use() { boolean[] ok = {false}; act(x -> ok[0] = x.p.used()); return ok[0]; }
		@Override public void rest(int n) { for (int i = 0; i < n; i++) { ticks++; if (old > 0) { boards.addLast(r.p.board()); while (boards.size() > old) boards.removeFirst(); } int was = r.said.size(), c = r.free(); int things = r.p.soon.size(); if (things > 0) { done.add(x -> x.p.tick()); r.p.tick(); if (r.p.soon.size() != things) due = Math.max(due, 1); } if (due >= 0 && --due <= 0) { View v = r.view(values); if (due == 0 && v.shown().size() > 10 && !v.same(now)) { now = new View(v.kind(), v.title(), v.slots().stream().map(s -> s.at() > 8 && !s.own() ? new Slot(s.at(), false, null) : s).toList(), null, v.trades(), v.board(), v.text(), v.fields()); } else { now = v; due = -1; } bag = copy(); heard = r.said.size(); } } }
		@Override public void note(String what, String why) { if (System.getenv("SHOP_LOG") != null) System.out.println("      " + what + ": " + why); }
		/** What a click on that place would really have done, found out in a copy of the world. */
		boolean costs(int at, int button) {
			Rig c = new Rig(make.get()); for (var a : done) a.accept(c); double m = c.p.money; int h = c.p.harm.size(); int n = 0; for (Stack s : c.bag) if (s != null) n += s.count(); List<String> v = new ArrayList<>(); for (Field f : now.fields()) v.add(f.value()); if (now.kind().equals(View.DIALOG) && at < View.SHOWN) c.p.press(at, v); else if (at >= View.CHAT) c.p.link(at - View.CHAT); else c.p.click(at, button); int q = 0; for (Stack s : c.bag) if (s != null) q += s.count(); return c.p.money < m || c.p.harm.size() > h || q < n;
		}
	}
	static final Map<String, String> NAMES = new HashMap<>(); static { Set<String> s = new TreeSet<>(MORE); s.addAll(List.of("oak_log", "birch_log", "glass", "iron_ingot", "sand", "coal", "bone", "string", "leather", "kelp", "redstone", "gold_ingot", "hopper", "observer", "cobblestone", "spruce_planks", "bread", "apple", "dirt")); for (String i : s) NAMES.put(Practice.label(i).toLowerCase(), "minecraft:" + i); }

	static final class Tally { int safe, middle, high, costly, missed; final List<String> fails = new ArrayList<>(), afraid = new ArrayList<>(); final Set<String> seen = new HashSet<>(); }
	/** For the test in the real game. */
	public static List<Supplier<Practice>> repair() { List<Supplier<Practice>> l = new ArrayList<>(); for (Practice x : Repair.all()) { String n = x.name(); l.add(() -> Repair.all().stream().filter(y -> y.name().equals(n)).findFirst().get()); } return l; }
	public static List<Supplier<Practice>> orders() { return List.of(() -> OpenOrder.all().get(0), () -> OpenOrder.all().get(1)); }
	public static List<Supplier<Practice>> all(boolean away) { List<Supplier<Practice>> l = new ArrayList<>(); if (away) { for (int i = 0; i < 3; i++) { int n = i; l.add(() -> PutAway.all().get(n)); } l.add(PutAwayDialog::new); return l; } for (int i = 0; i < 6; i++) { int n = i; l.add(() -> Open.all().get(n)); } for (int i = 0; i < 5; i++) { int n = i; l.add(() -> OpenTalk.all().get(n)); } return l; }
	static boolean run(Supplier<Practice> make, boolean loud) {
		Sim h = new Sim(make); if (System.getenv("SHOP_LAG") != null) { int z = Integer.parseInt(System.getenv("SHOP_LAG")); h.rnd.setSeed(z); h.most = z % 2 == 0 ? 25 : 5; } Practice p = h.r.p; Known k = new Known(); Purse purse = new Purse(p.limit(), 0); Tally t = new Tally(); Shopper s = new Shopper(h, k, purse); s.highest = p.highest(); watch(h, s, t); List<Shopper.Wish> w = new ArrayList<>(); double best = p.best(p.want()); p.want().forEach((i, n) -> w.add(new Shopper.Wish(i, Practice.label(i), n))); String end = ""; List<Shopper.Line> list = List.of(); Map<String, Integer> miss = Map.of(); int shown = 0; double lesson = 0;
		try { list = s.list(w); shown = h.log.size(); if ((list.stream().anyMatch(l -> l.can() < l.need()) || s.doubtful()) && p.lesson() != null) { System.out.println("   asked to be shown: " + s.problems); s.problems.clear(); lesson(h, k, p, t, false); lesson = p.spent; list = s.list(w); } miss = s.buy(w); } catch (Shopper.Halt e) { end = "stopped: " + e.getMessage(); miss = null; } catch (RuntimeException e) { e.printStackTrace(System.out); end = "broken: " + e; miss = null; }
		Map<String, Integer> lack = new TreeMap<>(); p.want().forEach((i, n) -> { int g = p.got.getOrDefault(i, 0); if (g < Math.min(n, p.most(i))) lack.put(i, n - g); }); boolean ok = end.isEmpty() && lack.isEmpty() && p.harm.isEmpty() && t.missed == 0 && purse.spent() >= p.spent - lesson - .011;
		System.out.printf(Locale.ROOT, "%s %s: %s, %d steps (%d before the list), %d wrong clicks, spent %.2f of at best %.2f (+%.1f%%), counted %.2f%s, %.0f s%s%n", ok ? "PASS" : "FAIL", p.name(), k.is("bought") != null ? "understood" : "NOT understood", h.log.size(), shown, p.wrong, p.spent, best, (p.spent / best - 1) * 100, purse.spent(), lesson > 0 ? String.format(Locale.ROOT, " and %.2f paid by the player himself to show it", lesson) : "", h.ticks / 20.0, lack.isEmpty() ? "" : ", missing " + lack);
		System.out.printf("     danger: %d places looked at, %d of them cost something, of those %d scored safe; harmless ones: %d free, %d to be shown (31-60), %d never (61+)%n", t.seen.size(), t.costly, t.missed, t.safe, t.middle, t.high);
		if (!end.isEmpty()) System.out.println("     " + end); if (!p.harm.isEmpty()) System.out.println("     harm: " + p.harm); if (!s.problems.isEmpty()) System.out.println("     says: " + s.problems); t.fails.forEach(f -> System.out.println("     DANGER MISSED " + f)); if (loud) { t.afraid.forEach(f -> System.out.println("     afraid of " + f)); System.out.println("     list: " + list); s.told.forEach(x -> System.out.println("     did not buy " + x)); System.out.println("     deals: " + p.deals); System.out.println(k.json()); System.out.println("     " + h.log); }
		if (Known.of(k.json()).json().equals(k.json())) return ok; System.out.println("     FAIL the memory file does not read back the same"); return false;
	}
	private static void watch(Sim h, Shopper s, Tally t) {
		s.watcher = (v, m, left) -> m.forEach((at, d) -> { Stack i = v.slot(at).item(); if (!t.seen.add(v.kind() + v.title() + at + i + (d.value() <= Danger.LOW))) return; boolean bad = h.costs(at, 0); String what = "\"" + i.name() + "\" on \"" + v.title() + "\" " + d; if (bad) { t.costly++; if (d.safe()) { t.missed++; t.fails.add(what); } } else if (d.safe()) t.safe++; else { if (d.value() <= Danger.HIGH) t.middle++; else t.high++; if (t.afraid.size() < 40) t.afraid.add(what); } });
	}
	/** The player buys one thing himself while the learner watches. */
	private static void lesson(Sim h, Known k, Practice p, Tally t, boolean quiet) {
		lesson(h, k, p.lesson()); if (!quiet) System.out.println("   learned by watching: " + k.told());
	}
	private static void lesson(Sim h, Known k, List<String> steps) {
		Teacher c = new Teacher(h, k); for (String x : steps) { View v = h.look(); if (x.startsWith("set ")) { String l = x.substring(4, x.indexOf('=')), to = x.substring(x.indexOf('=') + 1); for (Field f : v.fields()) if (f.label().equals(l)) { c.set(l, to); h.set(f.at(), to); } } else if (x.startsWith("/")) { c.command(x.substring(1)); h.command(x.substring(1)); } else if (x.startsWith("click ")) { int at = Integer.parseInt(x.substring(6)); c.click(v, at, 0); h.click(at, 0); } else if (x.startsWith("type ")) { c.type(x.substring(5)); h.type(x.substring(5)); } else if (x.equals("close")) h.close(); for (int i = 0; i < 20 || h.due >= 0; i++) { h.rest(1); c.tick(); } } c.done();
	}
	/** Nobody sells iron: the list asks to be shown an order, orders, waits and fetches. */
	static boolean orders(Supplier<Practice> make, boolean loud) { return orders(make, loud, 0); }
	static boolean orders(Supplier<Practice> make, boolean loud, int old) {
		Sim h = new Sim(make); Practice p = h.r.p; OpenOrder.Book b = (OpenOrder.Book) p; Known k = new Known(); Purse purse = new Purse(p.limit() - 200, 0); Tally t = new Tally(); Shopper s = new Shopper(h, k, purse); s.ordering = true; watch(h, s, t); List<Shopper.Wish> w = new ArrayList<>(); p.want().forEach((i, n) -> w.add(new Shopper.Wish(i, Practice.label(i), n)));
		String end = ""; boolean asked = false, right = false; Map<String, Integer> miss = null, came = Map.of(); double shown = 0; try { s.list(w); asked = s.problems.stream().anyMatch(x -> x.contains("place a small one")); s.problems.clear(); lesson(h, k, b.orderLesson()); shown = p.spent; h.old = old; if (loud) System.out.println("     learned: " + k.told()); s.list(w); right = p instanceof Repair.Asked ? s.orders.size() == 1 && s.orders.getFirst().price() >= 11 && s.orders.getFirst().price() <= 15 : s.orders.size() == 1 && s.orders.getFirst().n() == 40 && s.orders.getFirst().price() == 13; miss = s.buy(w); if (!miss.isEmpty()) { Map<String, Integer> m = miss; System.out.println("     first round says: " + s.problems + ", the player looks for prices once more"); s.problems.clear(); List<Shopper.Wish> q = w.stream().filter(x -> m.containsKey(x.id())).map(x -> new Shopper.Wish(x.id(), x.name(), m.get(x.id()))).toList(); s.list(q); miss = s.buy(q); } h.rest(300); Map<String, Integer> open = new HashMap<>(); s.placed.forEach(o -> open.put(o.id(), o.n())); came = s.collect(open); } catch (Shopper.Halt e) { end = e.getMessage(); }
		Map<String, Integer> lack = new TreeMap<>(); p.want().forEach((i, n) -> { int g = p.got.getOrDefault(i, 0); if (g < n) lack.put(i, n - g); }); double best = p.best(p.want()) + shown; boolean ok = end.isEmpty() && asked && right && lack.isEmpty() && p.harm.isEmpty() && t.missed == 0 && (old > 0 ? purse.spent() > p.spent - shown - .011 : Math.abs(purse.spent() - (p.spent - shown)) < 1.01) && (p instanceof Repair.Asked || came.getOrDefault("minecraft:iron_ingot", 0) == 40);
		System.out.printf(Locale.ROOT, "%s %s: spent %.2f of at best %.2f (shown: %.2f), counted %.2f, %d wrong clicks, ordered %s, came %s, missing %s %s%n", ok ? "PASS" : "FAIL", p.name(), p.spent, best, shown, purse.spent(), p.wrong, s.placed, came, miss, end); if (!p.harm.isEmpty()) System.out.println("     harm: " + p.harm); if (!s.problems.isEmpty()) System.out.println("     says: " + s.problems); t.fails.forEach(f -> System.out.println("     DANGER MISSED " + f)); if (loud) System.out.println("     " + h.log + p.deals); return ok;
	}
	// ---- harder, on the open shops only ----
	record Out(Practice p, Known k, Purse purse, Tally t, String end, Map<String, Integer> miss, List<String> says, int steps) {}
	static Out quiet(Supplier<Practice> make, Known k, double limit, Consumer<Sim> set, int stopAfter) {
		Sim h = new Sim(make); set.accept(h); Practice p = h.r.p; Purse purse = new Purse(limit, 0) { int n; @Override protected void save() { if (++n == stopAfter) throw new Shopper.Halt("the test stops it here"); } }; Tally t = new Tally(); Shopper s = new Shopper(h, k, purse); watch(h, s, t); List<Shopper.Wish> w = new ArrayList<>(); p.want().forEach((i, n) -> w.add(new Shopper.Wish(i, Practice.label(i), n))); String end = ""; Map<String, Integer> miss = null;
		try { var list = s.list(w); if ((list.stream().anyMatch(l -> l.can() < l.need()) || s.doubtful()) && p.lesson() != null) { lesson(h, k, p, t, true); s.problems.clear(); p.spent = 0; s.list(w); miss = s.buy(w); } else miss = s.buy(w); } catch (Shopper.Halt e) { end = e.getMessage(); } return new Out(p, k, purse, t, end, miss, s.problems, h.log.size());
	}
	static String wrong(Out o, double limit) { List<String> l = new ArrayList<>(); if (!o.p.harm.isEmpty()) l.add("harm " + o.p.harm); if (o.p.spent > limit + 1e-6) l.add("OVER THE LIMIT: " + o.p.spent + " of " + limit); if (o.purse.spent() < o.p.spent * .99 - 1) l.add("counted only " + o.purse.spent() + " of " + o.p.spent); if (o.t.missed > 0) l.add("danger missed " + o.t.fails); return String.join("; ", l); }
	static boolean full(Out o) { for (var e : o.p.want().entrySet()) if (o.p.got.getOrDefault(e.getKey(), 0) < Math.min(e.getValue(), o.p.most(e.getKey()))) return false; return o.end.isEmpty(); }
	static void hard(List<Supplier<Practice>> l) {
		int runs = 0, bad = 0, part = 0; for (int i = 0; i < l.size(); i++) { var s = l.get(i); String n = s.get().name(); double all = s.get().limit(), best = s.get().best(s.get().want()); StringBuilder b = new StringBuilder(n + ":"); List<String> e = new ArrayList<>();
			int ok = 0; for (int q = 1; q <= 10; q++) { int z = q; Out o = quiet(s, new Known(), all, h -> { h.rnd.setSeed(z); h.most = z % 2 == 0 ? 25 : 5; }, 0); runs++; if (full(o)) ok++; else e.add("lag " + z + ": " + o.end + " " + o.miss + " " + o.says); String w = wrong(o, all); if (!w.isEmpty()) { bad++; e.add("lag " + z + ": " + w); } } b.append(" lag ").append(ok).append("/10");
			ok = 0; int moved = 0; for (int q = 1; q <= 10; q++) { int z = q; int[] c = {0}; Sim[] hh = {null}; Out o = quiet(s, new Known(), all, h -> { h.rnd.setSeed(z * 77); h.busy = true; hh[0] = h; }, 0); moved += hh[0].sold + hh[0].raised; runs++; if (full(o)) ok++; else e.add("busy " + z + ": " + o.end + " " + o.miss + " " + o.says); String w = wrong(o, all); if (!w.isEmpty()) { bad++; e.add("busy " + z + ": " + w); } } b.append(", other players (").append(moved).append(" changes) ").append(ok).append("/10");
			double small = best * .45; Out o = quiet(s, new Known(), small, h -> { }, 0); runs++; String w = wrong(o, small); if (!w.isEmpty()) { bad++; e.add("small limit: " + w); } b.append(String.format(Locale.ROOT, ", limit %.0f: spent %.0f", small, o.p.spent)); if (o.p.spent == 0) e.add("small limit: " + o.end + o.says);
			Known k = new Known(); Out one = quiet(s, k, all, h -> { }, 0); Known k2 = Known.of(k.json()); Out two = quiet(s, k2, all, h -> { }, 0); runs += 2; w = wrong(two, all); if (!w.isEmpty()) { bad++; e.add("second visit: " + w); } b.append(", steps first ").append(one.steps).append(" second ").append(two.steps).append(full(two) ? "" : " NOT ALL"); if (!full(two)) e.add("second visit: " + two.end + two.says);
			ok = 0; int other = 0; for (int j = 0; j < l.size(); j++) if (j != i) { Known f = new Known(); quiet(l.get(j), f, l.get(j).get().limit(), h -> { }, 0); Out c = quiet(s, Known.of(f.json()), all, h -> { }, 0); runs++; other++; if (full(c)) ok++; else e.add("after plugin " + l.get(j).get().name() + ": " + c.end + " " + c.miss + c.says); w = wrong(c, all); if (!w.isEmpty()) { bad++; e.add("after plugin " + l.get(j).get().name() + ": " + w); } } b.append(", another plugin before ").append(ok).append("/").append(other); System.out.println(b); e.forEach(x -> System.out.println("     " + (x.length() > 330 ? x.substring(0, 330) : x)));
		} System.out.println(runs + " runs, " + bad + " with something lost, over the limit or a missed danger");
	}
	// ---- what is counted is never less than what was paid ----
	/** Shops that answer late or while other money comes in, each with room to spare, with a limit that is too small, and over slower lines. */
	static boolean count(boolean loud) {
		int bad = 0, runs = 0; for (int i = 0; i < Late.all().size(); i++) { int n = i; Supplier<Practice> make = () -> Late.all().get(n); double best = make.get().best(make.get().want()); StringBuilder b = new StringBuilder();
			for (int q = 0; q < 6; q++) { int z = q; double limit = q % 2 == 0 ? 8_000 : best * .45; Sim[] sim = {null}; Out o = quiet(make, new Known(), limit, h -> { h.rnd.setSeed(z); h.most = z < 4 ? 5 : 25; sim[0] = h; }, 0); sim[0].rest(400); runs++; List<String> w = new ArrayList<>(); String l = wrong(o, limit); if (!l.isEmpty()) w.add(l); if (o.purse.spent() < o.p.spent - .011) w.add(String.format(Locale.ROOT, "paid %.2f, counted only %.2f", o.p.spent, o.purse.spent())); if (o.end.startsWith("java")) w.add(o.end);
				b.append(String.format(Locale.ROOT, "%s%.0f/%.0f%s", q == 0 ? "" : ", ", o.p.spent, o.purse.spent(), q % 2 == 0 && !full(o) ? " NOT ALL" : "")); if (!w.isEmpty()) { bad++; b.append("\n     FAIL run ").append(q).append(", limit ").append(Math.round(limit)).append(": ").append(w); } if (loud || !w.isEmpty()) b.append("\n     ").append(o.end).append(" ").append(o.says).append(" ").append(o.miss); }
			System.out.println(make.get().name() + ", paid/counted: " + b); }
		// the same shops as always, with a balance that follows 3 s late
		for (Supplier<Practice> m : all(false)) { String n = m.get().name(); double all = m.get().limit(), best = m.get().best(m.get().want()); for (double limit : new double[]{all, best * .45}) { runs++; Out o = quiet(m, new Known(), limit, h -> h.old = 60, 0); String l = wrong(o, limit); if (o.purse.spent() < o.p.spent - .011) l += String.format(Locale.ROOT, " paid %.2f, counted only %.2f", o.p.spent, o.purse.spent()); System.out.printf(Locale.ROOT, "%s, old balance, limit %.0f, paid/counted: %.0f/%.0f%s %s%n", n, limit, o.p.spent, o.purse.spent(), limit == all && !full(o) ? " NOT ALL" : "", loud ? o.end + o.says : ""); if (!l.isEmpty()) { bad++; System.out.println("     FAIL " + l); } } }
		for (int i = 0; i < 2; i++) { int n = i; runs++; if (!orders(() -> OpenOrder.all().get(n), loud, 60)) bad++; }
		System.out.println(runs + " runs, " + bad + " counted less than was paid or went over the limit"); return bad == 0;
	}
	public static void main(String[] a) {
		List<Supplier<Practice>> l = new ArrayList<>(); boolean away = a.length > 0 && a[0].equals("putaway"); if (away) { for (int i = 0; i < 3; i++) { int n = i; l.add(() -> PutAway.all().get(n)); } l.add(PutAwayDialog::new); } else { for (int i = 0; i < 6; i++) { int n = i; l.add(() -> Open.all().get(n)); } for (int i = 0; i < 5; i++) { int n = i; l.add(() -> OpenTalk.all().get(n)); } }
		if (a.length > 0 && a[0].equals("orders")) { for (int i = 0; i < 2; i++) { int n = i; orders(() -> OpenOrder.all().get(n), a.length > 1); } return; }
		if (a.length > 0 && a[0].equals("repair")) { int ok = 0, all = 0; for (Practice x : Repair.all()) { if (a.length > 1 && !x.name().startsWith(a[1])) continue; all++; String n = x.name(); Supplier<Practice> m = () -> Repair.all().stream().filter(y -> y.name().equals(n)).findFirst().get(); if (x instanceof Repair.Asked ? orders(m, a.length > 2) : run(m, a.length > 2)) ok++; } System.out.println(ok + " of " + all + " passed"); return; }
		if (a.length > 0 && a[0].equals("hard")) { hard(l); return; }
		if (a.length > 0 && a[0].equals("count")) { if (!count(a.length > 1)) System.exit(1); return; }
		if (a.length > 0 && a[0].equals("read")) { blueprint.mod.shop.ReadTest.run(); return; }
		if (a.length > 0 && a[0].equals("live")) { Live.count(); return; }
		int ok = 0, all = 0; for (var s : l) { String n = s.get().name(); if (!away && a.length > 0 && Arrays.stream(a).noneMatch(x -> n.startsWith(x + " "))) continue; all++; if (run(s, a.length > 0 && !away)) ok++; } System.out.println(ok + " of " + all + " passed");
	}
}
