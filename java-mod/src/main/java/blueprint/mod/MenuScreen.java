package blueprint.mod;

import static blueprint.mod.BlueprintMod.*;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;

/** One page: import, move, layers, checks, capture, printer. */
public final class MenuScreen extends Screen {
	private static int file;
	private static List<String> info = List.of();
	public MenuScreen() { super(BlueprintMod.t("title")); }
	@Override public boolean isPauseScreen() { return false; }
	public static List<String> info() { return info; }

	private void b(int x, int y, int w, String key, boolean on, Runnable r, Object... a) {
		Button b = Button.builder(BlueprintMod.t(key, a), q -> { r.run(); rebuild(); }).bounds(x, y, w, 18).build();
		b.active = on; addRenderableWidget(b);
	}
	private void rebuild() { if (minecraft.gui.screen() == this) { clearWidgets(); init(); } }
	private void move(Direction d) { placement.origin = placement.origin.relative(d); changed(); }
	private static String set(BlockPos p) { return p == null ? "-" : "ok"; }
	private static String low(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT).replace('_', ' '); }

	@Override protected void init() {
		final int x = 8, r = 20; int y = 22; List<Path> f = files(); file = f.isEmpty() ? 0 : Math.floorMod(file, f.size());
		Placement p = placement; boolean has = p != null;
		b(x, y, 18, "prev", f.size() > 1, () -> file--); b(x + 20, y, 150, "file", false, () -> {}, f.isEmpty() ? "-" : f.get(file).getFileName().toString()); b(x + 172, y, 18, "next", f.size() > 1, () -> file++);
		b(x + 194, y, 60, "import", !f.isEmpty(), () -> importFile(f.get(file))); y += r;
		b(x, y, 30, "x-", has, () -> move(Direction.WEST)); b(x + 32, y, 30, "x+", has, () -> move(Direction.EAST)); b(x + 64, y, 30, "y-", has, () -> move(Direction.DOWN));
		b(x + 96, y, 30, "y+", has, () -> move(Direction.UP)); b(x + 128, y, 30, "z-", has, () -> move(Direction.NORTH)); b(x + 160, y, 30, "z+", has, () -> move(Direction.SOUTH));
		b(x + 194, y, 60, "here", has, () -> { placement.origin = minecraft.player.blockPosition(); changed(); }); y += r;
		b(x, y, 94, "rotate", has, () -> { placement.rotation = placement.rotation.getRotated(Rotation.CLOCKWISE_90); changed(); }, has ? p.rotation.ordinal() * 90 : 0);
		b(x + 96, y, 94, "mirror", has, () -> { placement.mirror = Mirror.values()[(placement.mirror.ordinal() + 1) % 3]; changed(); }, has ? low(p.mirror) : "-");
		b(x + 194, y, 60, "clear", has, () -> { printer.stop("the blueprint was cleared"); placement = null; saveWork(); info = List.of(); }); y += r;
		b(x, y, 94, "layers", has, () -> { placement.layers = Placement.Layers.values()[(placement.layers.ordinal() + 1) % 3]; changed(); }, has ? low(p.layers) + (p.layers == Placement.Layers.ALL ? "" : " " + p.layer) : "-");
		b(x + 96, y, 46, "layer-", has, () -> { placement.layer = Math.max(0, placement.layer - 1); changed(); }); b(x + 144, y, 46, "layer+", has, () -> { placement.layer++; changed(); });
		b(x + 194, y, 60, "region", has && p.bp.regions.size() > 1, this::nextRegion, !has || p.hidden.isEmpty() ? "all" : "one"); y += r;
		b(x, y, 94, "materials", has, this::materials); b(x + 96, y, 94, "verify", has, this::verify);
		b(x + 194, y, 60, "part", has && (p.partA != null || cornerA != null && cornerB != null), () -> { boolean on = placement.partA != null; placement.partA = on ? null : cornerA; placement.partB = on ? null : cornerB; changed(); }, has && p.partA != null ? "area" : "all"); y += r;
		b(x, y, 62, "corner1", true, () -> cornerA = minecraft.player.blockPosition(), set(cornerA)); b(x + 64, y, 62, "corner2", true, () -> cornerB = minecraft.player.blockPosition(), set(cornerB));
		boolean c = cornerA != null && cornerB != null;
		b(x + 128, y, 62, "savelm", c, () -> save(".litematic")); b(x + 194, y, 60, "savenbt", c, () -> save(".nbt")); y += r + 4;
		Checkbox box = Checkbox.builder(BlueprintMod.t("allowed"), font).pos(x, y).selected(permission.allowed()).onValueChange((q, v) -> { permission.set(v); if (!v) printer.stop("permission was removed"); rebuild(); }).build();
		box.active = permission.here() != null; addRenderableWidget(box); y += r;
		b(x, y, 94, "start", has && permission.allowed() && !printer.on(), () -> { onClose(); begin = true; }); b(x + 96, y, 94, "stop", true, () -> printer.stop("Stop button"));
		b(x + 194, y, 60, "speed", !printer.on(), () -> printer.pick(Feel.Profile.values()[(printer.feel.profile().ordinal() + 1) % 4]), printer.feel.profile().name().toLowerCase(Locale.ROOT)); y += r;
		addRenderableWidget(Button.builder(BlueprintMod.t("market"), q -> minecraft.gui.setScreen(new MarketScreen())).bounds(x, y, 94, 18).build());
		b(x, y + r, 94, "guard", permission.allowed() && !printer.on() && care.fight() && OwnPlace.yes(), () -> { onClose(); watch = true; }); b(x + 96, y + r, 94, "fight", true, () -> care.fight(!care.fight()), care.fight() ? "on" : "off");
		BlockPos chest = Supply.inView(minecraft); boolean known = Supply.marked(minecraft, printer.supplies, chest) != null;
		b(x + 96, y, 94, known ? "unmark" : "mark", chest != null, () -> { mark(chest); chests(); }); b(x + 194, y, 60, "chests", !printer.supplies.isEmpty(), this::chests, printer.supplies.size());
	}
	private void chests() {
		List<String> l = new ArrayList<>(); l.add("Supply chests: " + printer.supplies.size()); printer.supplies.forEach(c -> l.add("  " + c.toShortString() + (!minecraft.level.hasChunkAt(c) ? " (far away)" : Supply.chest(minecraft.level.getBlockState(c)) ? "" : " (no chest there now)"))); info = l;
	}

	private void importFile(Path f) {
		try { load(f); List<String> l = new ArrayList<>(); l.add("Loaded " + placement.bp.cells.size() + " blocks"); l.addAll(placement.bp.warnings); info = l; }
		catch (Exception e) { LOG.warn("import", e); info = List.of("Not loaded: " + e.getMessage()); }
	}
	/** all, first only, second only, ..., all */
	private void nextRegion() {
		Placement p = placement; int n = p.bp.regions.size(), show = 0;
		if (!p.hidden.isEmpty()) { while (p.hidden.contains(show)) show++; show++; }
		p.hidden.clear(); if (show < n) for (int i = 0; i < n; i++) if (i != show) p.hidden.add(i);
		changed();
	}
	private void materials() {
		List<String> l = new ArrayList<>();
		placement.materials(minecraft.level).forEach((i, n) -> {
			int have = 0; for (ItemStack s : minecraft.player.getInventory().getNonEquipmentItems()) if (s.is(i)) have += s.getCount();
			l.add((have >= n ? "  " : "! ") + new ItemStack(i).getHoverName().getString() + ": " + have + " / " + n);
		});
		if (l.isEmpty()) l.add("Nothing left to place");
		info = l;
	}
	private void verify() {
		List<String> l = new ArrayList<>();
		placement.verify(minecraft.level).forEach((d, q) -> { l.add(low(d) + ": " + q.size()); if (d != Placement.Diff.CORRECT && d != Placement.Diff.MISSING) q.stream().limit(3).forEach(k -> l.add("   " + k.toShortString())); });
		printer.problems.stream().limit(8).forEach(l::add); info = l;
	}
	private void save(String ext) {
		try { info = List.of("Saved " + capture(ext).getFileName()); } catch (Exception e) { LOG.warn("capture", e); info = List.of("Not saved: " + e.getMessage()); }
	}

	@Override public void extractRenderState(GuiGraphicsExtractor g) {
		super.extractRenderState(g); g.text(font, title, 8, 8, 0xFFFFFFFF); int y = 40; final int x = 270; var here = permission.here();
		g.text(font, "Here: " + (here == null ? "unknown" : here.id() + (here.remembered() ? "" : " (this visit only)")), x, 8, 0xFFAAAAAA);
		g.text(font, "Printer: " + printer.status, x, 24, printer.on() ? 0xFFFF5555 : 0xFFFFFFFF);
		for (String l : info) { g.text(font, l, x, y, l.startsWith("!") ? 0xFFFFAA00 : 0xFFDDDDDD); y += 10; if (y > height - 12) break; }
	}
}
