package blueprint.mod;

import static blueprint.mod.BlueprintMod.*;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.world.item.*;

/** The small panel at the top left: how far it is, what it does, what is missing, how long it still takes. Worked out twice a second, drawn from finished text. */
final class HudPanel {
	private static final int PAD = 4, LINE = 10, WHITE = 0xFFFFFFFF, GREY = 0xFFB8C0CC, AMBER = 0xFFFFC91F;
	private record Text(String s, int color) {}
	private record Need(ItemStack item, String n) {}
	private int wait, changes = -1, done, all; private boolean known, on; private String head = "", right = "", bar = "", needs = ""; private final List<Text> lines = new ArrayList<>(); private final List<Need> icons = new ArrayList<>();
	private int food, totems; private float health; // how the player is, shown while ON
	private Placement of; private int version; private int[] left = {}; private int bottom;
	// the real pace: blocks that became right, over the time the Printer was on
	private final ArrayDeque<long[]> pace = new ArrayDeque<>(); private long busy, last;

	/** Every client tick. */
	void tick(Minecraft mc) {
		long now = System.nanoTime(); boolean running = printer.on(); if (running && on) busy += now - last; last = now; if (running != on) wait = 0; on = running; if (--wait > 0) return; wait = 10;
		Placement p = placement; if (p == null && !on && !Tasks.running || mc.player == null) { known = false; return; }
		if (p != of || p != null && p.version != version) { of = p; version = p == null ? 0 : p.version; pace.clear(); busy = 0; changes = -1; }
		work(mc, p); known = true;
	}
	private static void state(GuiGraphicsExtractor g, Font f, String icon, String s, boolean low, int x, int y) { Mc.sprite(g, net.minecraft.resources.Identifier.withDefaultNamespace(icon), x, y - 1, 9, 9); g.text(f, s, x + 12, y, low ? AMBER : WHITE); }
	private static int count(net.minecraft.world.Container c, Item item) { int n = 0; for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount(); return n; }
	private static String n(int v) { return String.format(Locale.ROOT, "%,d", v); }
	private static String small(int v) { return v < 1000 ? "" + v : v < 10_000 ? String.format(Locale.ROOT, "%.1fk", v / 1000.0) : v / 1000 + "k"; }
	static String cut(Font f, String s, int w) { return f.width(s) <= w ? s : f.plainSubstrByWidth(s, w - f.width("...")) + "..."; }

	private void work(Minecraft mc, Placement p) {
		lines.clear(); if (WorkflowPlugins.active() || !printer.on() && !Tasks.running && !WorkflowPlugins.statusText().equals("idle")) lines.add(new Text(WorkflowPlugins.statusLine(), WorkflowPlugins.failed() ? AMBER : 0xFF8FDCFF)); if (Tasks.running) for (String s : Tasks.hudLines()) lines.add(new Text(s, WHITE)); health = mc.player.getHealth(); food = mc.player.getFoodData().getFoodLevel(); totems = count(mc.player.getInventory(), Items.TOTEM_OF_UNDYING); if (p == null) { head = on ? "Printer ON" : "Task queue"; needs = ""; icons.clear(); Miner m = printer.miner(); right = m == null ? "" : "Stop: " + stopKey.getTranslatedKeyMessage().getString(); if (m != null) { head = "Mining"; needs = ""; icons.clear(); for (String s : m.lines()) lines.add(new Text(s, WHITE)); String d = printer.doing; if (!d.isEmpty()) lines.add(new Text(Character.toUpperCase(d.charAt(0)) + d.substring(1), GREY)); } return; }
		if (changes != ghost.changes) {
			changes = ghost.changes; done = ghost.count(Placement.Diff.CORRECT); all = p.visible.size(); bottom = p.minY; left = new int[Math.max(0, p.maxY - p.minY + 1)]; for (int i = 0; i < left.length; i++) left[i] = ghost.missingAt(bottom + i);
		}
		head = on ? "Printer ON" : p.file.getFileName().toString(); right = on ? "Stop: " + stopKey.getTranslatedKeyMessage().getString() : ""; bar = n(done) + " / " + n(all) + "  " + (all == 0 ? 0 : done == all ? 100 : Math.min(99, (int) (100L * done / all))) + "%";
		if (on) { if (things()) lines.add(new Text("Object " + printer.thing, 0xFF8FDCFF)); String d = printer.doing; if (!d.isEmpty()) lines.add(new Text(Character.toUpperCase(d.charAt(0)) + d.substring(1), WHITE)); }
		else if (!printer.status.equals("off")) lines.add(new Text("Printer " + printer.status, printer.status.equals("complete") ? 0xFF8FE08F : AMBER));
		int wrong = ghost.count(Placement.Diff.WRONG), turned = ghost.count(Placement.Diff.STATE), extra = ghost.count(Placement.Diff.EXTRA), far = ghost.count(Placement.Diff.UNVERIFIED);
		if (!on && wrong + turned + extra > 0) lines.add(new Text((wrong > 0 ? n(wrong) + " wrong  " : "") + (turned > 0 ? n(turned) + " turned  " : "") + (extra > 0 ? n(extra) + " extra" : ""), AMBER));
		if (!on && far > 0) lines.add(new Text(n(far) + " too far away to check", GREY));
		if (on) {
			pace.addLast(new long[]{busy, done}); while (pace.size() > 2 && busy - pace.peekFirst()[0] > 300_000_000_000L) pace.removeFirst(); long[] a = pace.peekFirst(); double sec = (busy - a[0]) / 1e9; long got = done - a[1];
			lines.add(new Text(sec < 30 || got < 10 ? "Time left: measuring" : "About " + time((all - done) / (got / sec)) + " left", GREY));
		}
		needs(mc);
	}
	private static boolean things() { String t = printer.thing; return on() && t != null && !t.isEmpty(); }
	private static boolean on() { return printer.on() && printer.byThing; }
	private static String time(double s) { long m = Math.round(s / 60); return m < 1 ? "1 min" : m < 90 ? m + " min" : m < 48 * 60 ? m / 60 + " h " + m % 60 + " min" : m / 1440 + " days"; }
	/** Goes up layer by layer from the one being built until something runs out. */
	private void needs(Minecraft mc) {
		icons.clear(); needs = ""; int low = 0; while (low < left.length && left[low] == 0) low++; if (low == left.length) return;
		int at = on && ghost.lastDone >= bottom + low && ghost.lastDone < bottom + left.length && left[ghost.lastDone - bottom] > 0 ? ghost.lastDone - bottom : low;
		boolean whole = things(); if (whole) at = left.length - 1; // objects go across layers: then what all the rest needs
		Map<Item, Integer> have = new HashMap<>(), sum = new LinkedHashMap<>(); for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) have.merge(s.getItem(), s.getCount(), Integer::sum);
		for (int y = whole ? 0 : at; y < left.length; y++) {
			ghost.needAt(bottom + y).forEach((i, c) -> { if (i != Items.WATER_BUCKET) sum.merge(i, c, Integer::sum); }); List<Map.Entry<Item, Integer>> l = new ArrayList<>(); sum.forEach((i, c) -> { int m = c - have.getOrDefault(i, 0); if (m > 0) l.add(Map.entry(i, m)); });
			if (l.isEmpty() || whole && y < at) continue; l.sort((a, b) -> b.getValue() - a.getValue()); for (var e : l) icons.add(new Need(new ItemStack(e.getKey()), small(e.getValue())));
			needs = whole ? "All the rest still needs:" : (y == at ? "Layer " + (at + 1) : "Up to layer " + (y + 1)) + " of " + left.length + ", still needs:"; return;
		}
		needs = "You carry all that is left to place";
	}

	void draw(GuiGraphicsExtractor g, Minecraft mc) {
		if (!known || mc.gui.screen() != null && !on || mc.getDebugOverlay().showDebugScreen()) return;
		Font f = mc.font; int sw = g.guiWidth(), sh = g.guiHeight(), w = Math.min(190, sw / 2 - 12), in = w - 2 * PAD, most = sh / 2 - 14; // clear of the crosshair, and of the chat below it
		List<Text> text = new ArrayList<>(); for (Text t : lines) { String s = t.s; if (f.width(s) > in && text.size() < 4) { String a = f.plainSubstrByWidth(s, in); int k = a.lastIndexOf(' '); if (k > 0) a = a.substring(0, k); text.add(new Text(a, t.color)); s = s.substring(a.length()).trim(); } text.add(new Text(cut(f, s, in), t.color)); }
		String talk = on || Tasks.running ? Talk.line() : null; if (talk != null) text.add(0, new Text(talk, talk.startsWith("L") ? 0xFFFF8F92 : 0xFF8FE08F)); int fixed = 2 * PAD + 12 + (of == null ? 0 : 13) + (on ? 11 : 0), want = needs.isEmpty() ? 0 : icons.isEmpty() ? LINE : LINE + 19; while (text.size() > 1 && fixed + want + text.size() * LINE > most) text.removeLast();
		int h = fixed + text.size() * LINE + want, x = 4, y = 4; g.fill(x, y, x + w, y + h, 0xA8101418); g.fill(x, y, x + w, y + 14, on ? 0xE0B02A18 : 0xC02A3440); g.outline(x, y, w, h, 0x50FFFFFF);
		int r = right.isEmpty() ? 0 : f.width(right) + 6; g.text(f, cut(f, head, in - r), x + PAD, y + 3, WHITE); if (r > 0) { g.fill(x + w - r - 2, y + 2, x + w - 2, y + 13, 0xFFFFFFFF); g.text(f, right, x + w - r + 1, y + 4, 0xFF801408, false); }
		y += 17; x += PAD;
		if (of != null) { g.fill(x, y, x + in, y + 11, 0xFF05070A); if (all > 0) g.fill(x + 1, y + 1, x + 1 + (int) ((in - 2L) * done / all), y + 10, 0xFF2C7FB8); g.centeredText(f, f.width(bar) > in - 4 ? bar.substring(bar.lastIndexOf(' ') + 1) : bar, x + in / 2, y + 2, WHITE); y += 14; }
		if (on) { int third = in / 3; state(g, f, "hud/heart/full", "" + (int) Math.ceil(health), health <= 8, x, y); state(g, f, "hud/food_full", "" + food, food <= 6, x + third, y); var m = g.pose(); m.pushMatrix(); m.translate(x + 2 * third, y - 1); m.scale(.625f, .625f); g.item(new ItemStack(Items.TOTEM_OF_UNDYING), 0, 0); m.popMatrix(); g.text(f, "" + totems, x + 2 * third + 12, y, WHITE); y += 11; }
		for (Text t : text) { g.text(f, t.s, x, y, t.color); y += LINE; }
		if (want > 0) g.text(f, cut(f, needs, in), x, y, icons.isEmpty() ? 0xFF8FE08F : GREY); y += LINE;
		int fit = in / 30; for (int i = 0; i < icons.size() && i < fit; i++) { int ix = x + i * (in / fit); if (i == fit - 1 && icons.size() > fit) { g.text(f, "+" + (icons.size() - i), ix + 4, y + 5, GREY); break; } g.item(icons.get(i).item, ix + 2, y); g.itemDecorations(f, icons.get(i).item, ix + 2, y, icons.get(i).n); }
	}
}
