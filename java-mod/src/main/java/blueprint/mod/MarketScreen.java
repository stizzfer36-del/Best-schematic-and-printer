package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;

/** What the saved auction and order pages add up to. */
public final class MarketScreen extends Screen {
	static List<MarketStats.Row> rows = List.of(); static String note = ""; private static int sort;
	private static final String[] SORTS = {"profit", "jump", "gone", "name"};
	public MarketScreen() { super(BlueprintMod.t("market")); }
	@Override public boolean isPauseScreen() { return false; }
	private static final String[][] HEAD = {{"Item", "item"}, {"Low", "low"}, {"Order", "order"}, {"Gain", "gain"}, {"Median", "median"}, {"Change", "change"}, {"Gone", "gone"}, {"Hours", "hours"}};
	private Button b(String key, Runnable r, Object... a) { return Button.builder(BlueprintMod.t(key, a), q -> { r.run(); if (minecraft.gui.screen() == this) anew(); }).tooltip(Tooltip.create(BlueprintMod.t(key + ".tip"))).size(10, 18).build(); }
	private void anew() { clearWidgets(); init(); }
	private <T extends AbstractWidget> T put(T w, int x, int y) { w.setPosition(x, y); return addRenderableWidget(w); }
	/** For each piece after fees, by whole lots and only for what the orders still take; where nothing is to be earned, the bare difference shows by how much. Worked out once for a list. */
	private static final Map<MarketStats.Row, Double> gains = new WeakHashMap<>();
	private static double gain(MarketStats.Row q) { return gains.computeIfAbsent(q, k -> { double g = k.net(blueprint.mod.core.market.Fees.ASSUMED), bare = k.margin(); return g > 0 || Double.isNaN(bare) ? g : Math.min(bare, 0); }); }
	private static final Map<MarketStats.Row, List<String>> again = new WeakHashMap<>(); private static java.util.function.Function<MarketStats.Row, blueprint.mod.core.market.Resale> resale = q -> null;
	private static List<String> again(MarketStats.Row q) { return again.computeIfAbsent(q, k -> { var x = resale.apply(k); return x == null ? List.of() : x.lines(56); }); }
	private static String[] texts(MarketStats.Row q) { return new String[]{q.item.replace("minecraft:", "").replace('_', ' '), n(q.low), n(q.order), n(gain(q)), n(q.median), q.before == 0 ? "-" : Math.round(q.jump() * 100) + "%", "" + q.gone, n(q.hours)}; }
	@Override protected void init() {
		load(); final int m = 8, in = width - 2 * m; put(new Parts.Label(font, title.getString(), in, 10, 0xFFFFFFFF, 0, false), m, 5);
		List<Button> l = List.of(b("mback", () -> minecraft.gui.setScreen(new MenuScreen())), b("msort", () -> sort = (sort + 1) % 4, SORTS[sort]), b("mcsv", this::export), b("mwatch", () -> Market.everywhere = !Market.everywhere, Market.everywhere ? "any server" : "DonutSMP only"));
		int[] share = {44, 70, 60, 122}; int x = m, all = Math.min(in - 6, 420); for (int i = 0, sum = 0; i < 4; i++) { sum += share[i]; int to = m + i * 2 + all * sum / 296; l.get(i).setWidth(to - x); put(l.get(i), x, 18); x = to + 2; }
		int y = 41; for (var t : font.split(net.minecraft.network.chat.Component.literal(note), in)) { StringBuilder b = new StringBuilder(); t.accept((i, st, c) -> { b.appendCodePoint(c); return true; }); put(new Parts.Label(font, b.toString(), in, 10, 0xFFAAB2BC, 0, false), m, y); y += 10; }
		// as many columns as fit, the most useful first; pointing at a row shows all of them
		int name = Math.clamp(in / 3, 110, 220), cols = Math.min(7, (in - 24 - name) / 42), w = (in - 24 - name) / cols; y += 4;
		for (int i = 0; i <= cols; i++) { Parts.Label h = new Parts.Label(font, HEAD[i][0], i == 0 ? name - 4 : w - 4, 10, 0xFF8FDCFF, i == 0 ? 0 : 2, false); h.setTooltip(Tooltip.create(BlueprintMod.t("mh." + HEAD[i][1]))); put(h, m + 4 + (i == 0 ? 0 : name + (i - 1) * w), y); }
		put(new Parts.ListArea(in, height - y - 18, rows.size(), 18, title, (g, r, rx, ry, rw, over) -> {
			MarketStats.Row q = rows.get(r); String[] v = texts(q); if (over) g.fill(rx - 2, ry, rx + rw, ry + 18, 0x30FFFFFF); var id = net.minecraft.resources.Identifier.tryParse(q.item.replaceAll(" \\[.*", "")); if (id != null) g.item(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id)), rx, ry + 1);
			for (int i = 0; i <= cols; i++) { String s = HudPanel.cut(font, v[i], i == 0 ? name - 24 : w - 4); int c = i == 3 && gain(q) > 0 ? 0xFF8FE08F : i == 5 && Math.abs(q.jump()) >= .25 ? 0xFFFFC91F : 0xFFDDE3EA; g.text(font, s, i == 0 ? rx + 20 : rx + name + i * w - 4 - font.width(s), ry + 5, c); }
			if (over) { List<net.minecraft.network.chat.Component> t = new ArrayList<>(); for (int i = 0; i < 8; i++) t.add(net.minecraft.network.chat.Component.literal(i == 0 ? v[0] : HEAD[i][0] + ": " + v[i])); for (String more : again(q)) t.add(net.minecraft.network.chat.Component.literal(more)); g.setComponentTooltipForNextFrame(font, t, Mc.mouseX(g), Mc.mouseY(g)); }
		}), m, y + 12);
	}
	/** What the pages add up to, the place and the size of the file it was worked out for, and why it could not be. Worked out beside the game: there can be thousands of pages. */
	private static volatile MarketStats all; private static volatile String allFor = "", trouble = ""; private static String asking = "";
	private void read(String id, String as) {
		if (!asking.isEmpty()) return;
		asking = as; var mc = minecraft;
		java.util.concurrent.CompletableFuture.runAsync(() -> {
			MarketStats s = null; String no = "";
			try { s = MarketStats.of(Market.load(), id); } catch (java.io.IOException | RuntimeException e) { BlueprintMod.LOG.warn("market", e); no = "Could not read the saved pages: " + e.getMessage(); }
			all = s; trouble = no; allFor = as;
		}).whenCompleteAsync((v, e) -> mc.execute(() -> { asking = ""; if (mc.gui.screen() instanceof MarketScreen m && allFor.equals(as)) m.anew(); }));
	}
	private void load() {
		try {
			var here = BlueprintMod.permission.here(); String id = here == null ? "" : here.id(), as = id + "|" + Market.size(); if (!as.equals(allFor)) read(id, as);
			MarketStats s = allFor.startsWith(id + "|") ? all : null; if (s == null) { rows = List.of(); if (!note.startsWith("Saved")) note = as.equals(allFor) ? trouble : "Reading the saved pages..."; return; } List<MarketStats.Row> l = new ArrayList<>(s.rows.values());
			Comparator<MarketStats.Row> c = switch (sort) { case 0 -> Comparator.comparingDouble(q -> Double.isNaN(gain(q)) ? Double.MAX_VALUE : -gain(q)); case 1 -> Comparator.comparingDouble(q -> -Math.abs(q.jump())); case 2 -> Comparator.comparingInt(q -> -q.gone); default -> Comparator.comparing(q -> q.item); }; l.sort(c); rows = l; resale = Exposed.resales(minecraft);
			if (!note.startsWith("Saved")) note = s.scans == 0 ? "Nothing saved here yet. Open /ah or /orders yourself and look through the pages." : s.scans + " pages saved. \"Gone\" needs every page looked at twice; it can mean sold, cancelled or removed.";
		} catch (RuntimeException e) { BlueprintMod.LOG.warn("market", e); rows = List.of(); note = "Could not read the saved pages: " + e.getMessage(); }
	}
	void export() {
		try { List<com.google.gson.JsonObject> all = Market.load(); var here = BlueprintMod.permission.here(); Files.createDirectories(Market.dir); Files.writeString(Market.dir.resolve("summary.csv"), MarketStats.of(all, here == null ? "" : here.id()).csv(Exposed.resales(minecraft))); Files.writeString(Market.dir.resolve("listings.csv"), MarketStats.listings(all)); note = "Saved summary.csv and listings.csv in config/blueprint-market"; }
		catch (java.io.IOException | RuntimeException e) { BlueprintMod.LOG.warn("market", e); note = "Not saved: " + e.getMessage(); }
	}
	private static String n(double v) { if (Double.isNaN(v) || v == 0) return "-"; double a = Math.abs(v); return a >= 1e9 ? String.format(Locale.ROOT, "%.2fB", v / 1e9) : a >= 1e6 ? String.format(Locale.ROOT, "%.2fM", v / 1e6) : a >= 1e4 ? String.format(Locale.ROOT, "%.1fK", v / 1e3) : String.format(Locale.ROOT, "%.2f", v); }
}
