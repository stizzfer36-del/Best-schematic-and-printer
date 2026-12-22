package blueprint.mod;

import static blueprint.mod.BlueprintMod.*;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.layouts.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;

/**
 * One page: titled groups in as many columns as fit, scrolling when they do not, and the Printer's own controls always in view at the bottom.
 * To add a row: call row(...) inside a group, or start a new group(...). Widths and places follow by themselves.
 */
public final class MenuScreen extends McScreen {
	private static int file;
	private static List<String> info = List.of();
	public MenuScreen() { super(BlueprintMod.t("title")); }
	@Override public boolean isPauseScreen() { return false; }
	public static List<String> info() { return info; }
	/** For other parts of the mod: what they have to tell. */ static void say(List<String> l) { info = List.copyOf(l); }

	// ---- building blocks ----
	record Cell(double share, AbstractWidget w) {}
	final class Group { final String title; final List<List<Cell>> rows = new ArrayList<>(); Group(String t) { title = t; } Group row(Cell... c) { rows.add(List.of(c)); return this; } int high() { int h = 11; for (List<Cell> r : rows) h += 2 + r.getFirst().w.getHeight(); return h; } }
	private final List<Group> groups = new ArrayList<>(); private ScrollableLayout area; private double at; private boolean open;
	private static final int ROW = 18, GAP = 2, SPLIT = 8, NARROW = 188, WIDE = 220;
	Group group(String key) { Group g = new Group(key); groups.add(g); return g; }
	/** A button that takes its share of the row. Its tooltip is the text "blueprintmod.KEY.tip". */
	Cell b(double share, String key, boolean on, Runnable r, Object... a) {
		Button b = Button.builder(BlueprintMod.t(key, a), q -> { List<String> was = info; r.run(); if (info != was) open = info.size() > 1; rebuild(); }).size(10, ROW).build(); b.active = on;
		if (Language.getInstance().has("blueprintmod." + key + ".tip")) b.setTooltip(Tooltip.create(BlueprintMod.t(key + ".tip"))); return new Cell(share, b);
	}
	private Cell label(double share, String s) { return new Cell(share, new Parts.Label(font, s, 10, ROW, 0xFFFFFFFF, 1, true) ); }
	/** One of the four profiles; the chosen one is yellow. */
	private Cell profile(Feel.Profile p) { Cell c = b(1, "p." + low(p), true, () -> printer.pick(p)); if (printer.feel.profile() == p) c.w.setMessage(c.w.getMessage().copy().withStyle(net.minecraft.ChatFormatting.YELLOW, net.minecraft.ChatFormatting.UNDERLINE)); return c; }
	/** An on/off button: the text "blueprintmod.KEY" has one %s for the state. */
	Cell toggle(double share, String key, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set) { return b(share, key, true, () -> set.accept(!get.getAsBoolean()), get.getAsBoolean() ? "on" : "off"); }
	/** A slider for a number between low and high; the text "blueprintmod.KEY" has one %s for the value. */
	Cell slider(double share, String key, int low, int high, int step, java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
		AbstractSliderButton a = new AbstractSliderButton(0, 0, 10, ROW, BlueprintMod.t(key, get.getAsInt()), (get.getAsInt() - low) / (double) (high - low)) {
			private int now() { return low + (int) Math.round(value * (high - low) / step) * step; }
			@Override protected void updateMessage() { setMessage(BlueprintMod.t(key, now())); }
			@Override protected void applyValue() { set.accept(now()); }
			@Override public void onRelease(net.minecraft.client.input.MouseButtonEvent e) { super.onRelease(e); rebuild(); } // other buttons may show the change
		};
		if (Language.getInstance().has("blueprintmod." + key + ".tip")) a.setTooltip(Tooltip.create(BlueprintMod.t(key + ".tip"))); return new Cell(share, a);
	}
	/** Groups of other parts of the mod : each entry calls m.group("g.NAME").row(m.toggle(...), m.slider(...)). They stand after "Look after me". */
	static final List<java.util.function.Consumer<MenuScreen>> more = new ArrayList<>();
	/** Marks the item in the player's hand as junk, or takes the mark off. */
	private Cell junk() { var i = minecraft.player.getMainHandItem().getItem(); boolean some = i != net.minecraft.world.item.Items.AIR, yes = some && care.junk().contains(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).toString()); return b(1, "junk", some, () -> care.junk(i, !yes), !some ? "-" : yes ? "yes" : "no"); }
	private static int widths(List<Cell> row, int w) { double all = 0, sum = 0; for (Cell c : row) all += c.share; int in = w - GAP * (row.size() - 1), x = 0; for (Cell c : row) { sum += c.share; int to = (int) Math.round(in * sum / all); c.w.setWidth(to - x); x = to; } return w; }
	private static LinearLayout line(List<Cell> row, int w) { widths(row, w); LinearLayout l = LinearLayout.horizontal().spacing(GAP); for (Cell c : row) l.addChild(c.w); return l; }
	private LinearLayout column(List<Group> of, int w) {
		LinearLayout c = LinearLayout.vertical().spacing(SPLIT); for (Group g : of) { LinearLayout l = LinearLayout.vertical().spacing(GAP); Parts.Title t = new Parts.Title(font, BlueprintMod.t(g.title), w); t.deep = g.high(); l.addChild(t); for (List<Cell> r : g.rows) l.addChild(line(r, w)); c.addChild(l); } return c;
	}
	private void add(LayoutElement l, int x, int y) { l.setPosition(x, y); if (l instanceof Layout a) a.arrangeElements(); l.visitWidgets(this::addRenderableWidget); }
	private void rebuild() { if (minecraft.gui.screen() == this) { if (area != null) at = Mc.scroll(area); clearWidgets(); init(); } }
	private void move(Direction d) { placement.origin = placement.origin.relative(d, minecraft.hasShiftDown() ? 10 : 1); changed(); }
	/** An open menu stops the Printer: closes it, and then this starts. */
	private void after(Runnable r) { onClose(); Tasks.soon(r); }
	/** The block under the crosshair, or null. */
	private BlockPos aimed() { return minecraft.hitResult instanceof net.minecraft.world.phys.BlockHitResult h && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? h.getBlockPos().immutable() : null; }
	private static int siteAt; private static boolean extras;
	private static String set(BlockPos p) { return p == null ? "-" : "ok"; }
	private static String low(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT).replace('_', ' '); }

	@Override protected void init() {
		List<Path> f = files(); file = f.isEmpty() ? 0 : Math.floorMod(file, f.size()); Placement p = placement; boolean has = p != null; groups.clear();
		group("g.file").row(b(1, "prev", f.size() > 1, () -> file--), label(8, f.isEmpty() ? "-" : f.get(file).getFileName().toString()), b(1, "next", f.size() > 1, () -> file++))
			.row(b(1, "import", !f.isEmpty(), () -> importFile(f.get(file))), b(1.2, "region", has && p.bp.regions.size() > 1, this::nextRegion, !has || p.hidden.isEmpty() ? "all" : "one"), b(1, "clear", has, () -> { printer.stop("the blueprint was cleared"); placement = null; saveWork(); info = List.of(); }));
		group("g.place").row(b(1, "x-", has, () -> move(Direction.WEST)), b(1, "x+", has, () -> move(Direction.EAST)), b(1, "y-", has, () -> move(Direction.DOWN)), b(1, "y+", has, () -> move(Direction.UP)), b(1, "z-", has, () -> move(Direction.NORTH)), b(1, "z+", has, () -> move(Direction.SOUTH)))
			.row(b(1, "here", has, () -> { placement.origin = minecraft.player.blockPosition(); changed(); }), b(1.4, "rotate", has, () -> { placement.rotation = placement.rotation.getRotated(Rotation.CLOCKWISE_90); changed(); }, has ? p.rotation.ordinal() * 90 : 0),
				b(1.3, "mirror", has, () -> { placement.mirror = Mirror.values()[(placement.mirror.ordinal() + 1) % 3]; changed(); }, !has || p.mirror == Mirror.NONE ? "off" : p.mirror == Mirror.FRONT_BACK ? "X" : "Z"));
		group("g.check").row(b(1, "materials", has, this::materials), b(1, "verify", has, this::verify), b(1, "paste", has && Paste.why(minecraft) == null, () -> { info = List.of(Paste.start(minecraft, placement)); rebuild(); })).row(new Cell(1, new Parts.Legend(font, 10)));
		boolean free = permission.allowed() && !BlueprintMod.busy(); var sites = Plot.found(); siteAt = sites.isEmpty() ? 0 : Math.floorMod(siteAt, sites.size());
		Group site = group("g.site").row(b(1, "siteFind", has && free, () -> after(() -> Plot.compare(placement, Plot.RADIUS))), b(1, "siteGround", has && free, () -> after(() -> printer.prepare(placement))));
		if (!sites.isEmpty()) site.row(b(1, "site-", sites.size() > 1, () -> siteAt--), label(8, (siteAt + 1) + "/" + sites.size() + " " + sites.get(siteAt).line()), b(1, "site+", sites.size() > 1, () -> siteAt++)).row(b(1, "siteUse", free && !sites.get(siteAt).present(), () -> info = List.of(Plot.use(siteAt + 1))));
		site.row(b(1, "repair", has && free, () -> { boolean all = extras; extras = false; after(() -> printer.repair(placement, all)); }), toggle(1, "extras", () -> extras, v -> extras = v));
		group("g.farm").row(b(1, "farmCheck", has && free, () -> after(() -> printer.tryOut(placement))), b(1, "farmParts", has && free, () -> after(() -> printer.tryParts(placement, 120))))
			.row(b(1, "farmTrace", free && aimed() != null, () -> { BlockPos from = aimed(); after(() -> printer.follow(placement, from, null)); }), b(1, "farmScale", has, () -> info = List.of(Commission.scale(placement, "", Double.NaN, Commission.AWAY).text())))
			.row(b(1, "farms", true, () -> { List<String> l = new ArrayList<>(List.of("Farms measured here:")); l.addAll(Commission.known()); info = l.size() > 1 ? l : List.of("No farm was measured here yet"); }));
		group("g.area").row(b(2, "layers", has, () -> { placement.layers = Placement.Layers.values()[(placement.layers.ordinal() + 1) % 3]; changed(); }, has ? low(p.layers) + (p.layers == Placement.Layers.ALL ? "" : " " + p.layer) : "-"),
				b(1, "layer-", has, () -> { placement.layer = Math.max(0, placement.layer - 1); changed(); }), b(1, "layer+", has, () -> { placement.layer++; changed(); }))
			.row(b(1, "corner1", true, () -> cornerA = minecraft.player.blockPosition(), set(cornerA)), b(1, "corner2", true, () -> cornerB = minecraft.player.blockPosition(), set(cornerB)),
				b(1, "excavate", cornerA != null && cornerB != null && permission.allowed() && !printer.on(), () -> { onClose(); excavate = true; }))
			.row(b(1, "part", has && (p.partA != null || cornerA != null && cornerB != null), () -> { boolean on = placement.partA != null; placement.partA = on ? null : cornerA; placement.partB = on ? null : cornerB; changed(); }, has && p.partA != null ? "area" : "all"));
		Feel q = printer.feel; Cell slips = b(1, "mistakes", true, () -> q.mistakes(!q.mistakes()), q.mistakes() ? "on" : "off");
		group("g.speed").row(profile(Feel.Profile.CALM), profile(Feel.Profile.NORMAL), profile(Feel.Profile.FAST), profile(Feel.Profile.OWN))
			.row(b(1, "gait", true, () -> q.gait((q.gait() + 1) % 3), new String[]{"walk", "sprint", "sprint+jump"}[q.gait()]), slider(1, "turn", 60, 1440, 20, q::turn, q::turn))
			.row(slider(1, "smooth", 0, 250, 10, q::smooth, q::smooth), slider(1, "click", 0, 20, 1, q::click, q::click))
			.row(slider(1, "pause", 0, 40, 1, q::pause, q::pause), slider(1, "ahead", 0, 6, 1, q::ahead, q::ahead))
			.row(slider(1, "vary", 0, 50, 1, q::vary, q::vary), slider(1, "bag", 1, 20, 1, q::bag, q::bag)).row(slips);
		group("g.care").row(toggle(1, "eat", care::eat, care::eat), toggle(1, "totem", care::totem, care::totem))
			.row(toggle(1, "armour", care::armour, care::armour), toggle(1, "sort", care::sort, care::sort))
			.row(toggle(1, "rest", care::rest, care::rest), slider(1, "restat", 2, 18, 1, care::restAt, care::restAt)).row(toggle(1, "fight", care::fight, care::fight), b(1, "guard", permission.allowed() && !printer.on() && care.fight(), () -> { onClose(); watch = true; })).row(junk(), slider(1, "goonat", 3, 20, 1, care::goOnAt, care::goOnAt));
		more.forEach(m -> m.accept(this));
		boolean c = cornerA != null && cornerB != null;
		BlockPos chest = Supply.inView(minecraft); boolean known = Supply.marked(minecraft, printer.supplies, chest) != null;
		group("g.gather")
			.row(b(1,"survive",permission.allowed()&&!printer.on(),()->{onClose();survive=true;}),toggle(1,"recover",()->true,v->Survival.recover=true)).row(toggle(1,"flow",()->Flow.on,v->Flow.on=v))
			.row(toggle(1,"safeExplore",()->Gather.safety,v->Gather.safety=v),b(1,"predict",!printer.on(),()->{
				if(minecraft.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK)
					say(printer.track.model(minecraft).machine(hit.getBlockPos()));
				else say(List.of("Aim at a rail, machine, crop or TNT"));
			}))
			.row(b(1, "digA", !printer.on(), () -> Gather.mark(minecraft, true), set(Gather.a)), b(1, "digB", !printer.on(), () -> Gather.mark(minecraft, false), set(Gather.b)))
			.row(toggle(1,"digFirst", () -> printer.digFirst, v -> printer.digFirst = v)).row(toggle(1,"autoDig", () -> Gather.auto, v -> Gather.auto = v),toggle(1,"patch", () -> Gather.patch, v -> Gather.patch = v))
			.row(b(1,"quarry",permission.allowed() && !printer.on() && Gather.ready(), () -> { onClose(); quarry = true; }, Gather.volume()));
		group("g.tasks").row(b(1,"workflowStart",placement!=null&&permission.allowed()&&!BlueprintMod.busy(),()->{onClose(); BlueprintMod.workflowStart=true;})).row(b(1,"tasks",true,()->minecraft.gui.setScreen(new TaskScreen())));
		group("g.mine").row(b(1, "mineOre", true, () -> Miner.target = Ore.values()[(Miner.target.ordinal() + 1) % Ore.values().length], Miner.target.key()), b(1, "mineWay", true, () -> Miner.method = Miner.Way.values()[(Miner.method.ordinal() + 1) % 3], low(Miner.method)))
			.row(slider(1, "mineAmount", 1, 128, 1, () -> Miner.amount, v -> Miner.amount = v)).row(toggle(1, "mineOthers", () -> Miner.others, v -> Miner.others = v), toggle(1, "mineBack", () -> Miner.back, v -> Miner.back = v))
			.row(b(1.4, "mine", permission.allowed() && !printer.on(), () -> { onClose(); mine = true; }), b(1, "mineHome", permission.allowed() && !printer.on() && Miner.lastHome != null, () -> { onClose(); mineHome = true; }));
		group("g.chests").row(b(1, known ? "unmark" : "mark", chest != null, () -> { mark(chest); chests(); }), b(1, "chests", !printer.supplies.isEmpty(), this::chests, printer.supplies.size()))
			.row(b(1, "placed", minecraft.player != null, this::placed))
			.row(b(1, "chestSort", printer.supplies.size() > 1 && permission.allowed() && !BlueprintMod.busy(), () -> after(() -> Sorting.start(true))));
		group("g.save").row(b(1.2, "savelm", c, () -> save(".litematic")), b(1, "savenbt", c, () -> save(".nbt")));
		group("g.market").row(b(1, "market", true, () -> minecraft.gui.setScreen(new MarketScreen())));
		place();
	}
	/** Puts everything where it belongs for this window. */
	private void place() {
		final int m = 8, in = width - 2 * m; var here = permission.here(); String where = "Here: " + (here == null ? "unknown" : here.id() + (here.remembered() ? "" : " (this visit only)")); int t = font.width(title);
		add(new Parts.Label(font, title.getString(), t, 10, 0xFFFFFFFF, 0, false), m, 5); int w = Math.min(font.width(where), in - t - 16); add(new Parts.Label(font, where, w, 10, 0xFFAAB2BC, 2, false), width - m - w, 5);
		// the Printer, always in view
		Checkbox box = Checkbox.builder(BlueprintMod.t("allowed"), font).selected(permission.allowed()).onValueChange((q, v) -> { permission.set(v); if (!v) printer.stop("permission was removed"); rebuild(); }).build(); box.active = here != null; box.setTooltip(Tooltip.create(BlueprintMod.t("allowed.tip")));
		Cell start = b(1.6, "start", placement != null && permission.allowed() && !BlueprintMod.busy(), () -> { onClose(); begin = true; }), stop = b(1, "stop", true, () -> { BlueprintMod.stopAll("Stop button"); });
		int tick = box.getWidth(), y; boolean one = in >= tick + 12 + 150; foot = height - (one ? 41 : 61); y = foot + 5; String say = info.size() == 1 ? info.getFirst() : "", status = WorkflowPlugins.active() || !printer.on() && !WorkflowPlugins.statusText().equals("idle") ? WorkflowPlugins.statusLine() : "Printer: " + printer.status; int half = say.isEmpty() ? in : Math.min(font.width(status), in / 2 - 4);
		add(new Parts.Label(font, status, half, 10, printer.on() ? 0xFFFF7766 : 0xFFDDE3EA, 0, false), m, y); if (!say.isEmpty()) add(new Parts.Label(font, say, in - half - 8, 10, say.startsWith("Not ") ? 0xFFFFC91F : 0xFF8FE08F, 2, false), m + half + 8, y);
		y += 13; add(box, m, y); if (one) add(line(List.of(start, stop), Math.min(220, in - tick - 12)), width - m - Math.min(220, in - tick - 12), y); else add(line(List.of(start, stop), in), m, y + 20);
		// the groups, and beside them the last list when there is room for it
		int top = 20, high = foot - top - 4, bar = 10; boolean side = in >= 2 * NARROW + 3 * 12 + 170 + bar; boolean show = side || open; int free = in - bar - (side ? 170 + 12 : 0), cols = show && !side ? 1 : Math.clamp((free + 12) / (NARROW + 12), 1, 3); if (show && in < NARROW + 190) cols = 0;
		int list = !show ? 0 : cols == 0 ? in : Math.max(170, in - bar - cols * (Math.min(WIDE, (free + 12) / cols - 12) + 12)), each = cols == 0 ? 0 : Math.min(cols == 1 && !show ? in - bar : WIDE, (in - bar - (show ? list + 12 : 0) - 12 * (cols - 1)) / cols);
		int spare = side ? Math.max(0, list - 400) : 0; list -= spare; spare /= 2; // on a wide screen everything stays together in the middle
		if (cols > 0) {
			LinearLayout all = LinearLayout.horizontal().spacing(12); int sum = groups.stream().mapToInt(g -> g.high() + SPLIT).sum(), so = 0, from = 0;
			for (int i = 0, k = 1; i <= groups.size(); i++) { if (i == groups.size() || k < cols && so + groups.get(i).high() / 2 > sum / cols) { all.addChild(column(groups.subList(from, i), each)); from = i; so = 0; k++; } if (i < groups.size()) so += groups.get(i).high() + SPLIT; }
			LinearLayout pad = LinearLayout.vertical(); pad.addChild(SpacerElement.height(3)); pad.addChild(all); pad.addChild(SpacerElement.height(3)); LinearLayout wide = LinearLayout.horizontal(); wide.addChild(SpacerElement.width(3)); wide.addChild(pad); wide.addChild(SpacerElement.width(3));
			area = Mc.scrolling(minecraft, wide, high, ROW + GAP); area.arrangeElements(); area.setMaxHeight(high); area.arrangeElements(); int x = show ? m - 3 + spare : (width - area.getWidth()) / 2; area.setPosition(Math.max(0, x), top); area.visitWidgets(this::addRenderableWidget); Mc.scroll(area, at);
		} else area = null;
		if (show) list(width - m - list - spare, top, list, high, !side);
	}
	private int foot;
	/** The last answer, one line per entry. */
	private void list(int x, int y, int w, int h, boolean close) {
		record Row(String s, ItemStack item) {} List<Row> l = new ArrayList<>(); boolean items = !pictures.isEmpty(); List<String> say = info.isEmpty() ? List.of(BlueprintMod.t("list.empty").getString()) : info;
		for (String s : say) if (pictures.containsKey(s)) l.add(new Row(s, pictures.get(s))); else font.getSplitter().splitLines(s, w - 18, net.minecraft.network.chat.Style.EMPTY).forEach(q -> l.add(new Row(Mc.text(q), null)));
		add(new Parts.ListArea(w, close ? h - 20 : h, l.size(), items ? 18 : 10, BlueprintMod.t("list"), (g, i, rx, ry, rw, over) -> {
			Row q = l.get(i); int c = q.s.startsWith("!") ? 0xFFFFC91F : 0xFFDDE3EA; if (q.item == null) { g.text(font, q.s, rx, ry + (items ? 4 : 0), c); return; }
			int k = q.s.lastIndexOf(": "); String name = q.s.substring(2, k), n = q.s.substring(k + 2); int nw = font.width(n); g.item(q.item, rx, ry); g.text(font, HudPanel.cut(font, name, rw - 24 - nw), rx + 20, ry + 4, c); g.text(font, n, rx + rw - nw, ry + 4, c); if (over) g.setTooltipForNextFrame(Component.literal(name + ": you have " + n.replace(" / ", ", it needs ")), Mc.mouseX(g), Mc.mouseY(g));
		}), x, y);
		if (close) { Button b = Button.builder(BlueprintMod.t("close"), q -> { open = false; rebuild(); }).size(w, ROW).tooltip(Tooltip.create(BlueprintMod.t("close.tip"))).build(); add(b, x, y + h - ROW); }
	}
	/** Pictures for the lines of the material list. */
	private static final Map<String, ItemStack> pictures = new HashMap<>();

	/** Where its tables and furnaces and the marked chests stand in this world and dimension, the nearest first. */
	private void placed() {
		record At(String what, BlockPos p) {} List<At> l = new ArrayList<>(); BlockPos me = minecraft.player.blockPosition(); pictures.clear();
		for (String kind : List.of("table", "furnace")) for (var s : Survival.stood().of(kind)) l.add(new At((kind.equals("table") ? "Crafting table" : "Furnace") + (s.own() ? "" : " (not its own)"), Survival.pos(s.at())));
		printer.supplies.forEach(c -> l.add(new At("Chest", c))); l.sort(Comparator.comparingDouble(a -> a.p.distSqr(me)));
		List<String> out = new ArrayList<>(List.of("Placed or used here: " + l.size())); for (At a : l) out.add("  " + a.what + " at " + a.p.toShortString() + ", " + Math.round(Math.sqrt(a.p.distSqr(me))) + " blocks away"); info = l.isEmpty() ? List.of("Nothing was placed in this world yet") : out;
	}
	private void chests() {
		List<String> l = new ArrayList<>(); pictures.clear(); l.add("Supply chests: " + printer.supplies.size()); printer.supplies.forEach(c -> l.add("  " + c.toShortString() + (!minecraft.level.hasChunkAt(c) ? " (far away)" : Supply.chest(minecraft.level.getBlockState(c)) ? "" : " (no chest there now)"))); info = l;
	}	private void importFile(Path f) {
		try { load(f); List<String> l = new ArrayList<>(); l.add("Loaded " + placement.bp.cells.size() + " blocks"); l.addAll(placement.bp.warnings); info = l; }
		catch (OutOfMemoryError e) { LOG.warn("import", e); info = List.of("Not loaded: too large for the memory this game was given"); }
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
		List<String> l = new ArrayList<>(); pictures.clear();
		placement.materials(minecraft.level).forEach((i, n) -> {
			int have = 0; for (ItemStack s : minecraft.player.getInventory().getNonEquipmentItems()) if (BlueprintAccounting.serves(s, i)) have += s.getCount();
			l.add((have >= n ? "  " : "! ") + new ItemStack(i).getHoverName().getString() + ": " + have + " / " + n); pictures.put(l.getLast(), new ItemStack(i));
		});
		if (l.isEmpty()) l.add("Nothing left to place");
		info = l;
	}
	private void verify() {
		List<String> l = new ArrayList<>(); pictures.clear();
		placement.verify(minecraft.level).forEach((d, q) -> { l.add(low(d) + ": " + q.size()); if (d != Placement.Diff.CORRECT && d != Placement.Diff.MISSING) q.stream().limit(3).forEach(k -> l.add("   " + k.toShortString())); });
		printer.problems.stream().limit(8).forEach(l::add); info = l;
	}
	private void save(String ext) {
		try { info = List.of("Saved " + capture(ext).getFileName()); } catch (Exception e) { LOG.warn("capture", e); info = List.of("Not saved: " + e.getMessage()); }
	}

	@Override protected void under(GuiGraphicsExtractor g) { g.fill(0, foot, width, height, 0xD0101418); g.fill(0, foot, width, foot + 1, 0xFF2C7FB8); }
}
