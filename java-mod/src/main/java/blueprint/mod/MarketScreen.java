package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;

/** What the saved auction and order pages add up to. */
public final class MarketScreen extends Screen {
	static List<MarketStats.Row> rows = List.of(); static String note = ""; private static int sort, from;
	private static final String[] SORTS = {"profit", "jump", "gone", "name"};
	public MarketScreen() { super(BlueprintMod.t("market")); }
	@Override public boolean isPauseScreen() { return false; }
	private void b(int x, int w, String key, Runnable r, Object... a) { addRenderableWidget(Button.builder(BlueprintMod.t(key, a), q -> { r.run(); clearWidgets(); init(); }).bounds(x, 22, w, 18).build()); }
	@Override protected void init() {
		load(); b(8, 90, "msort", () -> { sort = (sort + 1) % 4; from = 0; }, SORTS[sort]); b(100, 90, "mcsv", this::export); b(192, 20, "prev", () -> from = Math.max(0, from - 10)); b(214, 20, "next", () -> { if (from + 10 < rows.size()) from += 10; });
		b(236, 130, "mwatch", () -> Market.everywhere = !Market.everywhere, Market.everywhere ? "any server" : "DonutSMP only");
	}
	private void load() {
		try {
			var here = BlueprintMod.permission.here(); MarketStats s = MarketStats.of(Market.load(), here == null ? "" : here.id()); List<MarketStats.Row> l = new ArrayList<>(s.rows.values());
			Comparator<MarketStats.Row> c = switch (sort) { case 0 -> Comparator.comparingDouble(q -> Double.isNaN(q.margin()) ? Double.MAX_VALUE : -q.margin()); case 1 -> Comparator.comparingDouble(q -> -Math.abs(q.jump())); case 2 -> Comparator.comparingInt(q -> -q.gone); default -> Comparator.comparing(q -> q.item); }; l.sort(c); rows = l;
			if (!note.startsWith("Saved")) note = s.scans == 0 ? "Nothing saved here yet. Open /ah or /orders yourself and look through the pages." : s.scans + " pages saved. \"Gone\" needs every page looked at twice; it can mean sold, cancelled or removed.";
		} catch (java.io.IOException | RuntimeException e) { BlueprintMod.LOG.warn("market", e); rows = List.of(); note = "Could not read the saved pages: " + e.getMessage(); }
	}
	void export() {
		try { List<com.google.gson.JsonObject> all = Market.load(); var here = BlueprintMod.permission.here(); Files.createDirectories(Market.dir); Files.writeString(Market.dir.resolve("summary.csv"), MarketStats.of(all, here == null ? "" : here.id()).csv()); Files.writeString(Market.dir.resolve("listings.csv"), MarketStats.listings(all)); note = "Saved summary.csv and listings.csv in config/blueprint-market"; }
		catch (java.io.IOException | RuntimeException e) { BlueprintMod.LOG.warn("market", e); note = "Not saved: " + e.getMessage(); }
	}
	private static String n(double v) { if (Double.isNaN(v) || v == 0) return "-"; double a = Math.abs(v); return a >= 1e9 ? String.format(Locale.ROOT, "%.2fB", v / 1e9) : a >= 1e6 ? String.format(Locale.ROOT, "%.2fM", v / 1e6) : a >= 1e4 ? String.format(Locale.ROOT, "%.1fK", v / 1e3) : String.format(Locale.ROOT, "%.2f", v); }
	@Override public void extractRenderState(GuiGraphicsExtractor g) {
		super.extractRenderState(g); g.text(font, title, 8, 8, 0xFFFFFFFF); g.text(font, note, 8, 44, 0xFFAAAAAA); int y = 58; String[] h = {"item", "low", "median", "change", "order", "gain", "gone", "hours"}; int k = Math.clamp((width - 16) / 3, 100, 170), w = (width - 16 - k) / 7; int[] x = new int[8]; x[0] = 8; for (int i = 1; i < 8; i++) x[i] = 8 + k + (i - 1) * w;
		for (int i = 0; i < h.length; i++) g.text(font, h[i], x[i], y, 0xFFFFFF55);
		for (MarketStats.Row q : rows.subList(Math.min(from, rows.size()), rows.size())) { y += 11; if (y > height - 10) break; String[] v = {font.plainSubstrByWidth(q.item.replace("minecraft:", ""), k - 6), n(q.low), n(q.median), q.before == 0 ? "-" : Math.round(q.jump() * 100) + "%", n(q.order), n(q.margin()), "" + q.gone, n(q.hours)}; for (int i = 0; i < v.length; i++) g.text(font, v[i], x[i], y, i == 5 && q.margin() > 0 ? 0xFF55FF55 : i == 3 && Math.abs(q.jump()) >= .25 ? 0xFFFFAA00 : 0xFFDDDDDD); }
	}
}
