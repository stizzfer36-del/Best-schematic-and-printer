package blueprint.mod;

import blueprint.mod.core.run.Latency;
import blueprint.mod.shop.*;
import blueprint.mod.shop.View.Field;
import java.util.*;
import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.events.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.dialog.*;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.client.input.*;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.*;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.*;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.dialog.input.*;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.scores.*;

/**
 * The learner's eyes and hands in the real game. Reads whatever screen is open into the one description, and answers it only with what a player can do there: click a slot, a button or a link, type, close.
 * Runs on the Printer's worker in step with the game ticks, so a permission taken back and the Stop key end it before any next action.
 */
final class ShopHands implements Hands {
	private final Minecraft mc = Minecraft.getInstance(); /** Null while it only watches the player. */ Printer.Job j; private final BiConsumer<String, String> log;
	private final List<String> lines = new ArrayList<>(); private record Link(int line, Component text, String say, ClickEvent does) {} private final List<Link> links = new ArrayList<>(); private Map<String, String> names;
	ShopHands(BiConsumer<String, String> log) { this.log = log; }

	// ---- what the server says ----
	/** System messages, the action bar and titles. What other players write never counts: anybody could type a price or "click here". */
	void hear(Component c, boolean chat) {
		String s = c.getString(); if (s.isBlank()) return; if (lines.size() > 5000) return; for (String l : s.split("\n")) if (!l.isBlank()) lines.add(l); if (!chat) return;
		StringBuilder before = new StringBuilder(); ClickEvent[] now = {null}; StringBuilder text = new StringBuilder(); Runnable end = () -> { if (now[0] != null && !text.toString().isBlank()) links.add(new Link(lines.size() - 1, Component.literal(text.toString()), before.toString().trim() + " " + text, now[0])); before.setLength(now[0] != null ? 0 : before.length()); text.setLength(0); now[0] = null; };
		McShop.pieces(c, (style, t) -> { ClickEvent e = style.getClickEvent(); if (!Objects.equals(e, now[0])) { end.run(); now[0] = e; } if (e != null) text.append(t); else for (String p : t.split("(?<=\n)")) { before.append(p.replace("\n", " ")); if (p.endsWith("\n")) before.setLength(0); } }); end.run();
	}
	void fresh() { guess = null; lines.clear(); links.clear(); }
	@Override public int heard() { return lines.size(); }
	@Override public List<String> heard(int from) { return List.copyOf(lines.subList(Math.clamp(from, 0, lines.size()), lines.size())); }

	// ---- things ----
	private static final Set<DataComponentType<?>> LOOKS = Set.of(DataComponents.CUSTOM_NAME, DataComponents.ITEM_NAME, DataComponents.LORE, DataComponents.CUSTOM_DATA, DataComponents.TOOLTIP_DISPLAY, DataComponents.TOOLTIP_STYLE, DataComponents.ENCHANTMENT_GLINT_OVERRIDE, DataComponents.MAX_STACK_SIZE, DataComponents.RARITY, DataComponents.REPAIR_COST);
	static View.Stack stack(ItemStack s) {
		if (s.isEmpty()) return null; List<String> odd = new ArrayList<>(), lore = new ArrayList<>(); ItemStack plain = new ItemStack(s.getItem());
		if (s.isEnchanted() || !s.getOrDefault(DataComponents.STORED_ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).isEmpty()) odd.add("enchanted"); if (s.isDamaged()) odd.add("damaged");
		if (s.has(DataComponents.CUSTOM_NAME)) odd.add(View.Stack.NAMED);
		// whatever else differs from a new one: filled boxes, potions, another model, written books
		for (String p : parts(s, plain).keySet()) odd.add("other " + p.replace('_', ' '));
		lore(s, lore); return new View.Stack(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), s.getMaxStackSize(), plain.getHoverName().getString(), s.getHoverName().getString(), lore, odd);
	}
	/** What differs from a plain new one besides name, lore, server data, enchantments and wear: the part's name with its value as text. */
	static Map<String, String> parts(ItemStack s, ItemStack plain) {
		Map<String, String> m = new LinkedHashMap<>();
		for (TypedDataComponent<?> c : s.getComponents()) if (!LOOKS.contains(c.type()) && !c.type().equals(DataComponents.ENCHANTMENTS) && !c.type().equals(DataComponents.STORED_ENCHANTMENTS) && !c.type().equals(DataComponents.DAMAGE) && !Objects.equals(c.value(), plain.get(c.type()))) m.put(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(c.type()).getPath(), String.valueOf(c.value()));
		return m;
	}
	private static void lore(ItemStack s, List<String> to) { var l = s.get(DataComponents.LORE); if (l != null) for (Component c : l.lines()) to.add(c.getString()); }
	@Override public List<View.Stack> bag() { return guessing() ? bagBefore : carried(); }
	private List<View.Stack> carried() { List<View.Stack> l = new ArrayList<>(); Inventory i = mc.player.getInventory(); for (int k = 0; k < 36; k++) l.add(stack(i.getItem(k))); return l; }
	@Override public Map<String, String> names() {
		if (names == null) { names = new HashMap<>(); for (Item i : BuiltInRegistries.ITEM) if (i != Items.AIR) names.putIfAbsent(Shopper.key(new ItemStack(i).getHoverName().getString()), BuiltInRegistries.ITEM.getKey(i).toString()); names.remove(""); } return names;
	}

	// ---- the screen ----
	private static Object field(Object of, Class<?> in, String name) { try { var f = in.getDeclaredField(name); f.setAccessible(true); return f.get(of); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed: " + in.getSimpleName() + "." + name, e); } }
	private static View.Stack bare(String id, Component name, List<String> lore, boolean leaves) { return new View.Stack(id, 1, 1, "", name.getString(), lore, leaves ? List.of("link") : List.of()); }
	/** Opens something outside, or puts text where the player did not ask for it. */
	private static boolean leaves(ClickEvent e) { return !(e instanceof ClickEvent.RunCommand || e instanceof ClickEvent.Custom || e instanceof ClickEvent.ShowDialog || e instanceof ClickEvent.ChangePage); }
	/** A click into a chest is first shown as the game itself would do it: the thing hangs on the mouse until the server answers. That is no news. Until then, or until enough time passed for an answer, it looks as it was before the click. */
	private View before, guess; private List<View.Stack> bagBefore; private long until; /** The wait for the answer to a click just ran out: what shows then is no answer. */ private boolean ranOut;
	private boolean guessing() { if (guess == null) return false; if (j != null && j.age > until) ranOut = true; if (j == null || j.age > until || !guess.same(now()) || !guess.slots().equals(now().slots())) { guess = null; return false; } return true; }
	@Override public View look() { return guessing() ? before : now(); }
	private View now() {
		Screen s = mc.gui.screen(); String kind = View.NONE, title = ""; List<View.Slot> slots = new ArrayList<>(); View.Stack cursor = null; List<View.Trade> trades = List.of(); List<String> text = new ArrayList<>(); List<Field> fields = new ArrayList<>();
		if (s instanceof MerchantScreen m) { kind = View.TRADES; title = s.getTitle().getString(); trades = new ArrayList<>(); int at = 0; for (var o : m.getMenu().getOffers()) trades.add(new View.Trade(at++, stack(o.getCostA()), stack(o.getCostB()), stack(o.getResult()), o.isOutOfStock() ? 0 : o.getMaxUses() - o.getUses())); }
		else if (s instanceof AnvilScreen) { kind = View.ANVIL; title = s.getTitle().getString(); }
		else if (s instanceof AbstractSignEditScreen) kind = View.SIGN;
		else if (s instanceof BookViewScreen b) {
			kind = View.BOOK; var a = (BookViewScreen.BookAccess) field(b, BookViewScreen.class, "bookAccess"); int at = (int) field(b, BookViewScreen.class, "currentPage"); title = "Page " + (at + 1) + "/" + a.getPageCount(); if (at < a.getPageCount()) { for (String l : a.getPage(at).getString().split("\n")) text.add(l); int k = 0; for (Link l : spans(a.getPage(at))) slots.add(new View.Slot(k++, false, bare(View.LINK, l.text, List.of(l.say), leaves(l.does)))); } if (McShop.shown((AbstractWidget) field(b, BookViewScreen.class, "forwardButton"))) slots.add(new View.Slot(900, false, bare(View.BUTTON, Component.literal(">"), List.of(), false)));
		}
		else if (s instanceof AbstractContainerScreen<?> c && !(s instanceof InventoryScreen)) { kind = View.BOX; title = s.getTitle().getString(); for (Slot x : c.getMenu().slots) { boolean own = x.container instanceof Inventory; slots.add(new View.Slot(x.index, own, stack(x.getItem()))); } cursor = stack(c.getMenu().getCarried()); }
		else if (s instanceof DialogScreen<?> d) { kind = View.DIALOG; Dialog g = (Dialog) field(d, DialogScreen.class, "dialog"); title = g.common().title().getString(); dialog(d, g, slots, text, fields); }
		else if (s != null && !(s instanceof WaitingForResponseScreen)) { kind = View.OTHER; title = s.getTitle().getString(); }
		for (int i = Math.max(0, links.size() - 60); i < links.size(); i++) { Link l = links.get(i); if (l.line >= lines.size() - 12) slots.add(new View.Slot(View.CHAT + i, false, bare(View.LINK, l.text, List.of(l.say), leaves(l.does)))); }
		return new View(kind, title, slots, cursor, trades, board(), text, fields);
	}
	private static List<Link> spans(Component page) { List<Link> r = new ArrayList<>(); StringBuilder line = new StringBuilder(); McShop.pieces(page, (st, t) -> { if (st.getClickEvent() == null) { int n = t.lastIndexOf('\n'); if (n >= 0) { line.setLength(0); line.append(t.substring(n + 1)); } else line.append(t); } else { Link was = r.isEmpty() ? null : r.getLast(); if (was != null && was.does.equals(st.getClickEvent())) r.set(r.size() - 1, new Link(0, Component.literal(was.text.getString() + t), was.say + t, was.does)); else r.add(new Link(0, Component.literal(t), line + t, st.getClickEvent())); line.setLength(0); } }); return r; }

	/** The numbers beside the screen: scoreboard, head and foot of the player list. */
	private List<String> board() {
		List<String> l = new ArrayList<>(); if (mc.level == null) return l; Scoreboard b = mc.level.getScoreboard(); Objective o = b.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (o != null) { l.add(o.getDisplayName().getString()); b.listPlayerScores(o).stream().filter(e -> !e.isHidden()).sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed()).limit(15).forEach(e -> { String n = PlayerTeam.formatNameForTeam(b.getPlayersTeam(e.owner()), e.display() != null ? e.display() : Component.literal(e.owner())).getString(); l.add(n.chars().anyMatch(Character::isDigit) ? n : n + ": " + e.value()); }); }
		for (String f : new String[]{"header", "footer"}) if (field(mc.gui.hud.getTabList(), PlayerTabOverlay.class, f) instanceof Component c) for (String x : c.getString().split("\n")) if (!x.isBlank()) l.add(x); return l;
	}

	// ---- dialogs: the data says what there is, the widgets hold what is filled in ----
	private static void all(Collection<? extends GuiEventListener> in, List<AbstractWidget> to) { for (GuiEventListener g : in) { if (g instanceof ContainerEventHandler c && !(g instanceof AbstractSelectionList)) all(c.children(), to); else if (g instanceof AbstractWidget w) to.add(w); } }
	private static boolean input(AbstractWidget w) { return w instanceof EditBox || w instanceof MultiLineEditBox || McShop.choice(w) || w instanceof Checkbox || w instanceof AbstractSliderButton; }
	static List<AbstractWidget> inputs(Screen s) { List<AbstractWidget> l = new ArrayList<>(); all(s.children(), l); l.removeIf(w -> !input(w)); return l; }
	/** The buttons with words on them, in their order. The sign with the exclamation mark is the game's own. */
	static List<AbstractWidget> buttons(Screen s) { List<AbstractWidget> l = new ArrayList<>(); all(s.children(), l); l.removeIf(w -> input(w) || !(w instanceof AbstractButton) || !McShop.shown(w) || w instanceof ImageButton || w.getMessage().getString().isBlank()); return l; }
	private static List<ActionButton> actions(Dialog g) { List<ActionButton> l = new ArrayList<>(); switch (g) { case SimpleDialog d -> l.addAll(d.mainActions()); case MultiActionDialog d -> l.addAll(d.actions()); default -> { } } if (g instanceof ButtonListDialog b) b.exitAction().ifPresent(l::add); return l; }
	private void dialog(DialogScreen<?> d, Dialog g, List<View.Slot> slots, List<String> text, List<Field> fields) {
		List<ActionButton> acts = actions(g); int at = 0; for (AbstractWidget w : buttons(d)) {
			ActionButton a = null; for (ActionButton x : acts) if (x.button().label().getString().equals(w.getMessage().getString())) { a = x; acts.remove(x); break; }
			boolean out = a == null ? g instanceof ServerLinksDialog : a.action().orElse(null) instanceof StaticAction x && leaves(x.value()); List<String> tip = a == null || a.button().tooltip().isEmpty() ? List.of() : List.of(a.button().tooltip().get().getString().split("\n")); slots.add(new View.Slot(at++, false, bare(View.BUTTON, w.getMessage(), tip, out)));
		}
		int n = View.SHOWN; for (DialogBody b : g.common().body()) { if (b instanceof PlainMessage p) text.addAll(List.of(p.contents().getString().split("\n"))); else if (b instanceof ItemBody i) { slots.add(new View.Slot(n++, false, stack(i.item().create()))); i.description().ifPresent(p -> text.addAll(List.of(p.contents().getString().split("\n")))); } }
		List<AbstractWidget> w = inputs(d); List<Input> in = g.common().inputs(); for (int i = 0; i < Math.min(w.size(), in.size()); i++) fields.add(switch (in.get(i).control()) {
			case TextInput t -> new Field(i, "text", t.label().getString(), w.get(i) instanceof EditBox e ? e.getValue() : w.get(i) instanceof MultiLineEditBox m ? m.getValue() : "", 0, 0, 0, List.of());
			case SingleOptionInput o -> new Field(i, "choice", o.label().getString(), McShop.chosen(w.get(i)) instanceof SingleOptionInput.Entry e ? e.displayOrDefault().getString() : "", 0, 0, 0, o.entries().stream().map(e -> e.displayOrDefault().getString()).toList());
			case BooleanInput b -> new Field(i, "switch", b.label().getString(), "" + (w.get(i) instanceof Checkbox c && c.selected()), 0, 0, 0, List.of());
			case NumberRangeInput r -> new Field(i, "slider", r.label().getString(), slider(w.get(i)), Math.min(r.rangeInfo().start(), r.rangeInfo().end()), Math.max(r.rangeInfo().start(), r.rangeInfo().end()), r.rangeInfo().step().orElse(0f), List.of());
			default -> new Field(i, "other", "", "", 0, 0, 0, List.of()); });
	}
	private static String slider(AbstractWidget w) { try { var m = w.getClass().getDeclaredMethod("stringValueToSend"); m.setAccessible(true); return (String) m.invoke(w); } catch (ReflectiveOperationException e) { return ""; } }
	/** A click of the left button on this spot of the widget, as from the mouse. */
	private static void mouse(AbstractWidget w, double across) { var e = new MouseButtonEvent(w.getX() + across, w.getY() + w.getHeight() / 2.0, new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)); w.mouseClicked(e, false); w.mouseReleased(e); }

	// ---- doing: each on the game thread in this very tick ----
	/** A link or button with a command that the server did not announce: the game asks once more whether to run it. That belongs to the same click. Commands that need an operator are never confirmed. */
	private void confirm(Screen from) { for (int i = 0; i < 3 && question(mc.gui.screen()); i++) { run(() -> asked(from)); j.ticks(1); } }
	/** The window in which the game asks whether a command may be run that is not known here. */
	static boolean question(Screen s) { return s instanceof ConfirmScreen c && ((Component) field(c, ConfirmScreen.class, "message")).getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().startsWith("multiplayer.confirm_command."); }
	private static void asked(Screen from) {
		Minecraft mc = Minecraft.getInstance(); if (!(mc.gui.screen() instanceof ConfirmScreen c) || c == from) return; Component m = (Component) field(c, ConfirmScreen.class, "message"); AbstractWidget yes = (AbstractWidget) field(c, ConfirmScreen.class, "yesButton");
		if (m.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().equals("multiplayer.confirm_command.parse_errors") && yes != null && yes.active) mouse(yes, yes.getWidth() / 2.0); else mc.gui.setScreen(from);
	}
	private void run(Runnable r) { ranOut = false; j.input(); Screen s = mc.gui.screen(); j.later(() -> { if (mc.gui.screen() == s) r.run(); }); j.half(); }
	@Override public void rest(int n) { j.ticks(n); }
	@Override public int patience(int most) { return Mind.patience(Latency.Kind.SHOP, most); }
	@Override public void answered(int ticks) { if (!ranOut) Mind.timing.get().answered(Latency.Kind.SHOP, ticks); }
	@Override public void aim() { j.ticks(j.rhythm.ticks(Math.max(3, j.pr().feel.bag()), 3, j.age)); }
	@Override public boolean once(BooleanSupplier still, Runnable act) { j.input(); if (!still.getAsBoolean()) return false; act.run(); return true; }
	@Override public Map<String, List<String>> commands() {
		Map<String, List<String>> m = new TreeMap<>(); for (var n : McShop.commands().getRoot().getChildren()) { if (!(n instanceof com.mojang.brigadier.tree.LiteralCommandNode<?>)) continue; var t = n.getRedirect() != null ? n.getRedirect() : n; m.put(n.getName(), t.getChildren().stream().map(c -> c instanceof com.mojang.brigadier.tree.LiteralCommandNode<?> ? c.getName() : "<" + c.getName() + ">").toList()); } return m;
	}
	@Override public void command(String l) { run(() -> mc.getConnection().sendCommand(l)); }
	@Override public void click(int at, int button) {
		Screen from = mc.gui.screen(); run(() -> {
			Screen s = mc.gui.screen(); if (at >= View.CHAT) { if (at - View.CHAT < links.size()) Game.click(links.get(at - View.CHAT).does, s); }
			else if (s instanceof BookViewScreen b) { if (at == 900) mouse((AbstractWidget) field(b, BookViewScreen.class, "forwardButton"), 3); else { var a = (BookViewScreen.BookAccess) field(b, BookViewScreen.class, "bookAccess"); var l = spans(a.getPage((int) field(b, BookViewScreen.class, "currentPage"))); if (at < l.size()) Game.click(l.get(at).does, s); } }
			else if (s instanceof DialogScreen<?> d) { var l = buttons(d); if (at < l.size()) { mouse(l.get(at), l.get(at).getWidth() / 2.0); asked(s); } }
			else if (s instanceof AbstractContainerScreen<?> c && mc.player.containerMenu == c.getMenu() && at < c.getMenu().slots.size()) { View was = now(); bagBefore = carried(); mc.gameMode.handleContainerInput(c.getMenu().containerId, at, button, ContainerInput.PICKUP, mc.player); View is = now(); if (!is.same(was) || !is.slots().equals(was.slots())) { before = was; guess = is; var me = mc.getConnection().getPlayerInfo(mc.player.getUUID()); until = j.age + Math.max(patience(20), 20 + (me == null ? 0 : Math.clamp(me.getLatency() / 25, 0, 40))); } }
		}); confirm(from);
	}
	/** Reaches the protected way in which every screen of the game handles a link. */
	private static final class Game extends Screen { private Game() { super(Component.empty()); } static void click(ClickEvent e, Screen from) {
			if (leaves(e)) return; Minecraft mc = Minecraft.getInstance(); defaultHandleGameClickEvent(e, mc, from); asked(from);
		} }
	@Override public void set(int at, String v) {
		if (!(mc.gui.screen() instanceof DialogScreen<?> d)) return; var l = inputs(d); if (at >= l.size()) return; AbstractWidget w = l.get(at);
		if (w instanceof EditBox e) run(() -> { d.setFocused(null); e.setValue(v); }); else if (w instanceof MultiLineEditBox e) run(() -> { d.setFocused(null); e.setValue(v); }); /* no focus: a Space held to talk writes nothing into it */ else if (w instanceof Checkbox c) { if (c.selected() != Boolean.parseBoolean(v)) run(() -> mouse(c, 5)); }
		else if (McShop.choice(w)) { for (int i = 0; i < 64 && !(McShop.chosen(w) instanceof SingleOptionInput.Entry e && e.displayOrDefault().getString().equals(v)); i++) { run(() -> mouse(w, w.getWidth() / 2.0)); j.ticks(3); } }
		else if (w instanceof AbstractSliderButton) { Field f = look().fields().get(at); var r = ((NumberRangeInput) ((Dialog) field(d, DialogScreen.class, "dialog")).common().inputs().get(at).control()).rangeInfo(); double to = (Double.parseDouble(v) - r.start()) / (r.end() - r.start()); run(() -> mouse(w, 4 + to * (w.getWidth() - 8))); }
		j.ticks(2 + (w instanceof EditBox ? v.length() : 0));
	}
	@Override public void trade(int at) {
		if (!(mc.gui.screen() instanceof MerchantScreen m)) return; // choose the trade, look whether the result is what it said, take it with a shift-click
		run(() -> { McShop.trade(m, at); }); ItemStack want = m.getMenu().getOffers().get(at).getResult(); j.until(() -> { ItemStack r = m.getMenu().getSlot(2).getItem(); return ItemStack.isSameItemSameComponents(want, r) && r.getCount() == want.getCount(); }, patience(10)); ItemStack is = m.getMenu().getSlot(2).getItem(); if (!ItemStack.isSameItemSameComponents(want, is) || is.getCount() != want.getCount()) return;
		run(() -> mc.gameMode.handleContainerInput(m.getMenu().containerId, 2, 0, ContainerInput.PICKUP, mc.player)); j.until(() -> !m.getMenu().getCarried().isEmpty(), 4); int free = -1; for (Slot s : m.getMenu().slots) if (s.container instanceof Inventory && (s.getItem().isEmpty() && free < 0 || ItemStack.isSameItemSameComponents(s.getItem(), m.getMenu().getCarried()) && s.getItem().getCount() + m.getMenu().getCarried().getCount() <= s.getItem().getMaxStackSize())) free = s.index; int to = free; if (to >= 0) run(() -> mc.gameMode.handleContainerInput(m.getMenu().containerId, to, 0, ContainerInput.PICKUP, mc.player)); j.until(() -> to < 0 || m.getMenu().getCarried().isEmpty(), 4);
		for (int k = 0; k < 2; k++) if (m.getMenu().getSlot(k).hasItem()) { int from = k; run(() -> mc.gameMode.handleContainerInput(m.getMenu().containerId, from, 0, ContainerInput.QUICK_MOVE, mc.player)); j.until(() -> !m.getMenu().getSlot(from).hasItem(), 2); } // what was too much goes back
	}
	/** An answer in chat, where others could read it: only when the server asked for one and nothing is open. Who calls it has checked that. */
	@Override public void say(String t) { if (mc.gui.screen() != null) return; j.ticks(2 + t.length()); run(() -> mc.getConnection().sendChat(t)); }
	/** Into what is open now: a sign or an anvil. When that shuts in the meantime nothing is written anywhere. */
	@Override public void type(String t) {
		Screen s = mc.gui.screen(); j.ticks(2 + t.length()); if (mc.gui.screen() != s) return;
		if (s instanceof AbstractSignEditScreen g) { run(() -> { g.setFocused(null); McShop.sign(g, 0, t); }); j.ticks(2); run(g::onClose); }
		else if (s instanceof AnvilScreen a) { run(() -> { a.setFocused(null); ((EditBox) field(a, AnvilScreen.class, "name")).setValue(t); }); j.until(() -> a.getMenu().getSlot(2).hasItem() && a.getMenu().getSlot(2).getItem().getHoverName().getString().equals(t), 8); if (a.getMenu().getSlot(2).hasItem()) run(() -> mc.gameMode.handleContainerInput(a.getMenu().containerId, 2, 0, ContainerInput.PICKUP, mc.player)); }
	}
	@Override public void close() { run(this::shut); }
	/** The learner gave up: nothing is left open. */ void leave() { if (mc.gui.screen() != null) { close(); j.until(() -> mc.gui.screen() == null, 3); } } /** The Printer stopped: on the game thread. */ void away() { shut(); }
	void shut() { Screen s = mc.gui.screen(); if (s == null) return; if (s instanceof AbstractContainerScreen<?>) mc.player.closeContainer(); else if (s instanceof DialogScreen<?> || s instanceof ConfirmScreen) mc.gui.setScreen(null); /* Escape would press one of the buttons of a dialog, and that may be "Pay" */ else s.onClose(); }
	@Override public boolean use() { if (!(mc.hitResult instanceof EntityHitResult)) return false; j.click(mc.options.keyUse); return true; }
	@Override public void note(String what, String why) { log.accept(what, why); if (j != null) j.say("shop " + what, why); }

	// ---- while the player shows it ----
	/** What was written on it. */
	String sign(AbstractSignEditScreen g) { for (String l : (String[]) field(g, AbstractSignEditScreen.class, "messages")) if (!l.isBlank()) return l.trim(); return ""; }
	/** The place under his mouse. -1: none. */
	int under(Screen s, double x, double y) {
		if (s instanceof AbstractContainerScreen<?> c) { Slot w = McShop.under(c, x, y); return w == null ? -1 : w.index; }
		if (s instanceof DialogScreen<?> d) { var l = buttons(d); for (int i = 0; i < l.size(); i++) if (l.get(i).isMouseOver(x, y)) return i; } return -1;
	}
}
