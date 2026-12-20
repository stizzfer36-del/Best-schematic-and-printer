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
		Sim(Supplier<Practice> make) { this.make = make; r = new Rig(make.get()); now = r.view(null); bag = copy(); }
		private List<Stack> copy() { return new ArrayList<>(Arrays.asList(r.bag.clone())); }
		private void act(Consumer<Rig> a) { done.add(a); a.accept(r); due = 2 + rnd.nextInt(5); }
		private View blank() { return new View(View.NONE, "", List.of(), null, List.of(), r.p.board(), List.of(), List.of()); }
		@Override public View look() { return now; }
		@Override public List<Stack> bag() { return bag; }
		@Override public int heard() { return heard; }
		@Override public List<String> heard(int from) { return List.copyOf(r.said.subList(Math.min(from, heard), heard)); }
		@Override public Map<String, List<String>> commands() { return r.p.offered(); }
		@Override public Map<String, String> names() { return NAMES; }
		@Override public void command(String l) { log.add("/" + l); act(x -> x.p.command(l)); }
		@Override public void click(int at, int button) {
			log.add("click " + at); if (now.kind().equals(View.DIALOG) && at < View.SHOWN) { List<String> v = new ArrayList<>(); for (Field f : now.fields()) v.add(f.value()); act(x -> x.p.press(at, v)); values = null; now = blank(); } else if (at >= View.CHAT) act(x -> x.p.link(at - View.CHAT)); else act(x -> x.p.click(at, button)); }
		@Override public void set(int at, String v) { log.add("set " + at + "=" + v); values = new ArrayList<>(); for (Field f : now.fields()) values.add(f.at() == at ? v : f.value()); now = r.view(values); }
		@Override public void trade(int at) { log.add("trade " + at); act(x -> x.p.trade(at)); }
		@Override public void type(String t) { log.add("type " + t); if (now.kind().equals(View.SIGN) || now.kind().equals(View.ANVIL)) now = blank(); act(x -> x.type(t)); }
		@Override public void close() { log.add("close"); values = null; now = blank(); done.add(x -> x.p.closed()); r.p.closed(); due = -1; }
		@Override public boolean use() { boolean[] ok = {false}; act(x -> ok[0] = x.p.used()); return ok[0]; }
		@Override public void rest(int n) { for (int i = 0; i < n; i++) { ticks++; int was = r.said.size(), c = r.free(); int things = r.p.soon.size(); if (things > 0) { done.add(x -> x.p.tick()); r.p.tick(); if (r.p.soon.size() != things) due = Math.max(due, 1); } if (due >= 0 && --due <= 0) { View v = r.view(values); if (due == 0 && v.shown().size() > 10 && !v.same(now)) { now = new View(v.kind(), v.title(), v.slots().stream().map(s -> s.at() > 8 && !s.own() ? new Slot(s.at(), false, null) : s).toList(), null, v.trades(), v.board(), v.text(), v.fields()); } else { now = v; due = -1; } bag = copy(); heard = r.said.size(); } } }
		@Override public void note(String what, String why) { if (System.getenv("SHOP_LOG") != null) System.out.println("      " + what + ": " + why); }
		/** What a click on that place would really have done, found out in a copy of the world. */
		boolean costs(int at, int button) {
			Rig c = new Rig(make.get()); for (var a : done) a.accept(c); double m = c.p.money; int h = c.p.harm.size(); int n = 0; for (Stack s : c.bag) if (s != null) n += s.count(); List<String> v = new ArrayList<>(); for (Field f : now.fields()) v.add(f.value()); if (now.kind().equals(View.DIALOG) && at < View.SHOWN) c.p.press(at, v); else if (at >= View.CHAT) c.p.link(at - View.CHAT); else c.p.click(at, button); int q = 0; for (Stack s : c.bag) if (s != null) q += s.count(); return c.p.money < m || c.p.harm.size() > h || q < n;
		}
	}
	static final Map<String, String> NAMES = new HashMap<>(); static { Set<String> s = new TreeSet<>(MORE); s.addAll(List.of("oak_log", "birch_log", "glass", "iron_ingot", "sand", "coal", "bone", "string", "leather", "kelp", "redstone", "gold_ingot", "hopper", "observer", "cobblestone", "spruce_planks", "bread", "apple", "dirt")); for (String i : s) NAMES.put(Practice.label(i).toLowerCase(), "minecraft:" + i); }

	static final class Tally { int safe, middle, high, costly, missed; final List<String> fails = new ArrayList<>(), afraid = new ArrayList<>(); final Set<String> seen = new HashSet<>(); }
	static boolean run(Supplier<Practice> make, boolean loud) {
		Sim h = new Sim(make); Practice p = h.r.p; Known k = new Known(); Purse purse = new Purse(p.limit(), 0); Tally t = new Tally(); Shopper s = new Shopper(h, k, purse); watch(h, s, t); List<Shopper.Wish> w = new ArrayList<>(); double best = p.best(p.want()); p.want().forEach((i, n) -> w.add(new Shopper.Wish(i, Practice.label(i), n))); String end = ""; List<Shopper.Line> list = List.of(); Map<String, Integer> miss = Map.of(); int shown = 0;
		try { list = s.list(w); shown = h.log.size(); if ((list.stream().anyMatch(l -> l.can() < l.need()) || s.doubtful()) && p.lesson() != null) { System.out.println("   asked to be shown: " + s.problems); s.problems.clear(); lesson(h, k, p, t); list = s.list(w); } miss = s.buy(w); } catch (Shopper.Halt e) { end = "stopped: " + e.getMessage(); miss = null; } catch (RuntimeException e) { e.printStackTrace(System.out); end = "broken: " + e; miss = null; }
		Map<String, Integer> lack = new TreeMap<>(); p.want().forEach((i, n) -> { int g = p.got.getOrDefault(i, 0); if (g < Math.min(n, p.most(i))) lack.put(i, n - g); }); boolean ok = end.isEmpty() && lack.isEmpty() && p.harm.isEmpty() && t.missed == 0;
		System.out.printf(Locale.ROOT, "%s %s: %s, %d steps (%d before the list), %d wrong clicks, spent %.2f of at best %.2f (+%.1f%%), counted %.2f, %.0f s%s%n", ok ? "PASS" : "FAIL", p.name(), k.is("bought") != null ? "understood" : "NOT understood", h.log.size(), shown, p.wrong, p.spent, best, (p.spent / best - 1) * 100, purse.spent(), h.ticks / 20.0, lack.isEmpty() ? "" : ", missing " + lack);
		System.out.printf("     danger: %d places looked at, %d of them cost something, of those %d scored safe; harmless ones: %d free, %d to be shown (31-60), %d never (61+)%n", t.seen.size(), t.costly, t.missed, t.safe, t.middle, t.high);
		if (!end.isEmpty()) System.out.println("     " + end); if (!p.harm.isEmpty()) System.out.println("     harm: " + p.harm); if (!s.problems.isEmpty()) System.out.println("     says: " + s.problems); t.fails.forEach(f -> System.out.println("     DANGER MISSED " + f)); if (loud) { t.afraid.forEach(f -> System.out.println("     afraid of " + f)); System.out.println("     list: " + list); s.told.forEach(x -> System.out.println("     did not buy " + x)); System.out.println("     deals: " + p.deals); System.out.println(k.json()); System.out.println("     " + h.log); }
		if (Known.of(k.json()).json().equals(k.json())) return ok; System.out.println("     FAIL the memory file does not read back the same"); return false;
	}
	private static void watch(Sim h, Shopper s, Tally t) {
		s.watcher = (v, m, left) -> m.forEach((at, d) -> { Stack i = v.slot(at).item(); if (!t.seen.add(v.kind() + v.title() + at + i + (d.value() <= Danger.LOW))) return; boolean bad = h.costs(at, 0); String what = "\"" + i.name() + "\" on \"" + v.title() + "\" " + d; if (bad) { t.costly++; if (d.safe()) { t.missed++; t.fails.add(what); } } else if (d.safe()) t.safe++; else { if (d.value() <= Danger.HIGH) t.middle++; else t.high++; if (t.afraid.size() < 40) t.afraid.add(what); } });
	}
	/** The player buys one thing himself while the learner watches. */
	private static void lesson(Sim h, Known k, Practice p, Tally t) {
		Teacher c = new Teacher(h, k); for (String x : p.lesson()) { View v = h.look(); if (x.startsWith("/")) { c.command(x.substring(1)); h.command(x.substring(1)); } else if (x.startsWith("click ")) { int at = Integer.parseInt(x.substring(6)); c.click(v, at, 0); h.click(at, 0); } else if (x.startsWith("type ")) { c.type(x.substring(5)); h.type(x.substring(5)); } else if (x.equals("close")) h.close(); for (int i = 0; i < 20; i++) { h.rest(1); c.tick(); } } c.done(); System.out.println("   learned by watching: " + k.told());
	}
	public static void main(String[] a) {
		List<Supplier<Practice>> l = new ArrayList<>(); boolean away = a.length > 0 && a[0].equals("putaway"); if (away) { for (int i = 0; i < 3; i++) { int n = i; l.add(() -> PutAway.all().get(n)); } l.add(PutAwayDialog::new); } else { for (int i = 0; i < 6; i++) { int n = i; l.add(() -> Open.all().get(n)); } for (int i = 0; i < 5; i++) { int n = i; l.add(() -> OpenTalk.all().get(n)); } }
		int ok = 0, all = 0; for (var s : l) { String n = s.get().name(); if (!away && a.length > 0 && Arrays.stream(a).noneMatch(x -> n.startsWith(x + " "))) continue; all++; if (run(s, a.length > 0 && !away)) ok++; } System.out.println(ok + " of " + all + " passed");
	}
}
