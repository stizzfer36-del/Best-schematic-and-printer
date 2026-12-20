package blueprint.mod;

import blueprint.mod.shop.View;
import blueprint.test.shop.Practice;
import net.minecraft.commands.arguments.StringArgument;
import io.netty.channel.*;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.*;
import net.minecraft.server.dialog.body.*;
import net.minecraft.server.dialog.input.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.trading.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.scores.*;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** Puts a practice shop behind the real things of the game, on the server side: real commands, chest menus, signs, anvils, dialogs, chat links, a villager, the scoreboard. What the client sees of it comes over the connection like on any server. */
public final class ShopServer implements Practice.Body {
	static ShopServer now; private static boolean set; /** Commands of chat links that the server does not announce. */ private static boolean hide;
	final Practice p; private final MinecraftServer server; private ServerPlayer me; private final List<String> said = new ArrayList<>(); private Object shown; private boolean own, quiet; private int linked; private List<String> board = List.of(); Entity villager; private SimpleContainer box; private BlockPos sign;
	ShopServer(MinecraftServer s, Practice p) { server = s; this.p = p; me = s.getPlayerList().getPlayers().get(0); p.body = this; }

	/** Server thread. */
	void open(boolean secret) {
		if (!set) { set = true; events(); } hide = secret; now = this; me.getInventory().clearContent(); p.has().forEach((i, n) -> { for (int k = n; k > 0; k -= 64) give(Practice.plain(i, Math.min(64, k))); }); p.harm.clear(); p.got.clear();
		old = boxes(server.getCommands()); Object[] all = boxes(tree(true)), told = boxes(tree(!hide)); boxes(server.getCommands(), told[0], all[1]); server.getCommands().sendCommands(me); sync();
	}
	private Object[] old;
	void shut() {
		if (me.containerMenu != me.inventoryMenu) { own = true; me.closeContainer(); own = false; } if (villager != null) villager.discard(); now = null; var b = server.getScoreboard(); var o = b.getObjective("shopboard"); if (o != null) b.removeObjective(o); boxes(server.getCommands(), old); server.getCommands().sendCommands(me);
	}
	/** The commands of the game and those of this shop. links: with the ones behind chat links and buttons. */
	private Commands tree(boolean links) {
		return new Commands(d -> {
			Commands.registerVanillaCommands(d, Commands.CommandSelection.INTEGRATED, Commands.createValidationContext());
			p.offered().forEach((name, subs) -> {
				if (d.getRoot().getChild(name) != null) return; var l = Commands.literal(name).executes(c -> run(name)).then(Commands.argument("text", StringArgument.greedyString()).executes(c -> run(name + " " + StringArgument.getString(c, "text"))));
				for (String s : subs) if (!s.startsWith("<")) l.then(Commands.literal(s).executes(c -> run(name + " " + s)).then(Commands.argument("text", StringArgument.greedyString()).executes(c -> run(name + " " + s + " " + StringArgument.getString(c, "text"))))); d.register(l);
			});
			if (links) for (String s : List.of("pressed", "followed")) d.register(Commands.literal(s).then(Commands.argument("n", StringArgument.greedyString()).executes(c -> { int n = Integer.parseInt(StringArgument.getString(c, "n")); if (s.equals("followed")) p.link(n); else { Object o = shown; trace("button " + n + " of " + o); shown = null; if (o instanceof Practice.Dlg g) p.press(n, g.fields.stream().map(View.Field::value).toList()); } sync(); return 1; })));
		});
	}
	private static final List<String> BOXES = List.of("suggestionBox", "parseBox");
	private static Object[] boxes(Commands c) { try { Object[] r = new Object[2]; for (int i = 0; i < 2; i++) { var f = Commands.class.getDeclaredField(BOXES.get(i)); f.setAccessible(true); r[i] = f.get(c); } return r; } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	private static void boxes(Commands c, Object... to) { try { for (int i = 0; i < 2; i++) { var f = Commands.class.getDeclaredField(BOXES.get(i)); f.setAccessible(true); f.set(c, to[i]); } } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	private int run(String line) { trace("command " + line); if (shown instanceof Practice.Dlg) { p.dialog = null; shown = null; } p.command(line); sync(); return 1; }
	private static void events() {
		ServerTickEvents.END_SERVER_TICK.register(s -> { if (now != null) now.tick(); });
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((m, who, t) -> { if (now == null) return true; String x = m.signedContent(); if (now.p.input == null) now.p.harm.add("talked in public chat: " + x); else now.p.text(x); now.sync(); return false; });
		UseEntityCallback.EVENT.register((player, level, hand, e, hit) -> { if (level.isClientSide() || now == null || e != now.villager) return InteractionResult.PASS; if (hand == InteractionHand.MAIN_HAND) { now.p.used(); now.sync(); } return InteractionResult.SUCCESS; });
	}
	/** Dialog buttons with fields send one packet that only plugins understand: taken from the line before the game gets it. */
	void listen() {
		try {
			var f = net.minecraft.server.network.ServerCommonPacketListenerImpl.class.getDeclaredField("connection"); f.setAccessible(true); var q = net.minecraft.network.Connection.class.getDeclaredField("channel"); q.setAccessible(true); Channel k = (Channel) q.get(f.get(me.connection)); if (k.pipeline().get("shop") != null) return;
			k.pipeline().addBefore("packet_handler", "shop", new ChannelInboundHandlerAdapter() { @Override public void channelRead(ChannelHandlerContext h, Object m) { if (m instanceof ServerboundCustomClickActionPacket x && x.id().getNamespace().equals("shoptest")) server.execute(() -> { if (now != null) now.pressed(x); }); else h.fireChannelRead(m); } });
		} catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	private static final boolean TRACE = System.getenv("SHOP_TRACE") != null; static void trace(String s) { if (TRACE) System.out.println("BPTRACE " + System.currentTimeMillis() % 10_000_000 + " " + s); }
	private void pressed(ServerboundCustomClickActionPacket x) {
		trace("packet " + x + " while " + shown); if (!(shown instanceof Practice.Dlg g)) return; CompoundTag t = (CompoundTag) x.payload().orElse(new CompoundTag()); List<String> v = new ArrayList<>();
		for (String k : g.keys) { Tag a = t.get(k); v.add(a instanceof NumericTag n ? g.fields.get(v.size()).kind().equals("switch") ? "" + (n.byteValue() != 0) : n.doubleValue() == Math.rint(n.doubleValue()) ? "" + (long) n.doubleValue() : "" + n.doubleValue() : a == null ? "" : a.asString().orElse("")); } shown = null; p.press(Integer.parseInt(x.id().getPath()), v); sync();
	}

	// ---- the player ----
	@Override public int count(String id) { if (quiet) return 9999; int n = 0; for (ItemStack s : me.getInventory().getNonEquipmentItems()) if (id(s).equals(id)) n += s.getCount(); return n; }
	private static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }
	@Override public int free() { int n = 0; for (ItemStack s : me.getInventory().getNonEquipmentItems()) if (s.isEmpty()) n++; return n; }
	@Override public void give(View.Stack s) { if (quiet) return; ItemStack i = item(s); me.getInventory().add(i); if (!i.isEmpty()) p.harm.add("no room, lost " + i.getCount() + " " + s.id()); }
	@Override public int take(String id, int n) { if (quiet) return n; int t = 0; for (int i = 0; i < 36 && t < n; i++) { ItemStack s = me.getInventory().getItem(i); if (!id(s).equals(id)) continue; int k = Math.min(n - t, s.getCount()); s.shrink(k); t += k; } return t; }
	@Override public void say(String l) { said.add(l); }
	private ItemStack item(View.Stack s) {
		if (s == null) return ItemStack.EMPTY; ItemStack i = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(s.id())), s.count()); if (s.renamed() || s.odd().contains(View.Stack.NAMED)) i.set(DataComponents.CUSTOM_NAME, Component.literal(s.name()).withStyle(x -> x.withItalic(false))); if (!s.lore().isEmpty()) i.set(DataComponents.LORE, new ItemLore(s.lore().stream().map(l -> (Component) Component.literal(l)).toList()));
		if (s.odd().contains("enchanted")) { ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); m.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING), 1); i.set(DataComponents.ENCHANTMENTS, m.toImmutable()); } return i;
	}

	// ---- what he is shown ----
	private void tick() {
		if (server.getPlayerList().getPlayers().isEmpty()) return; me = server.getPlayerList().getPlayers().get(0); if (!p.soon.isEmpty()) p.tick();
		if (sign != null && me.level().getBlockEntity(sign) instanceof SignBlockEntity s && s.getPlayerWhoMayEdit() == null) { String t = String.join(" ", s.getText(SignTextSlot.FRONT).getMessages(false).stream().map(Component::getString).filter(x -> !x.isBlank()).toList()); me.level().setBlock(sign, Blocks.AIR.defaultBlockState(), 2 | 16); sign = null; shown = null; p.text(t); }
		sync();
	}
	private void closed() { if (own) return; shown = null; p.closed(); }
	private void menu(MenuProvider m) { own = true; me.openMenu(m); own = false; }
	private void sync() {
		for (String l : said) me.sendSystemMessage(line(l)); said.clear(); linked = p.links.size();
		if (!p.board().equals(board)) {
			board = List.copyOf(p.board()); var b = server.getScoreboard(); var o = b.getObjective("shopboard"); if (o != null) b.removeObjective(o);
			if (!board.isEmpty()) { o = b.addObjective("shopboard", ObjectiveCriteria.DUMMY, Component.literal("My Server"), ObjectiveCriteria.RenderType.INTEGER, false, null); b.setDisplayObjective(DisplaySlot.SIDEBAR, o); for (int i = 0; i < board.size(); i++) { var a = b.getOrCreatePlayerScore(ScoreHolder.forNameOnly("line" + i), o); a.set(board.size() - i); a.display(Component.literal(board.get(i))); } }
		}
		Object want = "sign".equals(p.input) || "anvil".equals(p.input) ? p.input : p.dialog != null ? p.dialog : p.trades != null ? "trades" : p.box;
		if (shown instanceof Practice.Box a && want instanceof Practice.Box b && box != null && a.title.equals(b.title) && a.item.length == b.item.length) { for (int i = 0; i < b.item.length; i++) { ItemStack x = item(b.item[i]); if (!ItemStack.matches(box.getItem(i), x)) box.setItem(i, x); } shown = b; return; }
		if (want == shown) return; trace("shows " + (want instanceof Practice.Dlg g ? "dialog " + g.title : want instanceof Practice.Box b ? "box " + b.title : want)); if (me.containerMenu != me.inventoryMenu) { own = true; me.closeContainer(); own = false; } shown = want; box = null;
		if (want instanceof Practice.Box b) {
			box = new SimpleContainer(b.item.length); for (int i = 0; i < b.item.length; i++) box.setItem(i, item(b.item[i])); int rows = b.item.length / 9; MenuType<?> t = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2, MenuType.GENERIC_9x3, MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6).get(rows - 1); SimpleContainer c = box;
			menu(new SimpleMenuProvider((id, inv, who) -> new ChestMenu(t, id, inv, c, rows) {
				@Override public void clicked(int at, int button, ContainerInput how, Player by) { if (at >= 0 && at < c.getContainerSize()) { trace("click " + at + " button " + button); p.click(at, button); sync(); } }
				@Override public void removed(Player by) { super.removed(by); closed(); } @Override public boolean stillValid(Player by) { return true; }
			}, Component.literal(b.title)));
		}
		else if ("sign".equals(want)) { sign = me.blockPosition().above(3); me.level().setBlock(sign, Blocks.OAK_SIGN.defaultBlockState(), 2 | 16); me.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(me.level(), sign)); SignBlockEntity e = (SignBlockEntity) me.level().getBlockEntity(sign); e.setAllowedPlayerEditor(me.getUUID()); me.openTextEdit(e, SignTextSlot.FRONT); }
		else if ("anvil".equals(want)) menu(new SimpleMenuProvider((id, inv, who) -> {
			AnvilMenu a = new AnvilMenu(id, inv) {
				private String text = ""; @Override public boolean setItemName(String s) { text = s; return super.setItemName(s); }
				@Override public void createResult() { ItemStack r = getSlot(0).getItem().copy(); if (!r.isEmpty()) r.set(DataComponents.CUSTOM_NAME, Component.literal(text == null ? "" : text)); resultSlots.setItem(0, r); broadcastChanges(); }
				@Override public void clicked(int at, int button, ContainerInput how, Player by) { if (at == 2) { String s = text; getSlot(0).set(ItemStack.EMPTY); p.text(s); sync(); } }
				@Override public void removed(Player by) { getSlot(0).set(ItemStack.EMPTY); super.removed(by); closed(); } @Override public boolean stillValid(Player by) { return true; }
			}; a.getSlot(0).set(item(Practice.button("minecraft:paper", "..."))); return a;
		}, Component.literal("Search")));
		else if ("trades".equals(want)) { Seller s = new Seller(); s.setTradingPlayer(me); s.openTradingScreen(me, Component.literal("Trader"), 1); }
		else if (want instanceof Practice.Dlg g) me.openDialog(Holder.direct(dialog(g)));
	}
	private final class Seller implements Merchant {
		private final MerchantOffers offers = new MerchantOffers(); private Player with; Seller() { for (View.Trade t : p.trades) offers.add(new MerchantOffer(cost(t.first()), Optional.ofNullable(t.second()).map(this::cost), item(t.gives()), 0, t.left(), 0, 0)); }
		private ItemCost cost(View.Stack s) { return new ItemCost(BuiltInRegistries.ITEM.getValue(Identifier.parse(s.id())), s.count()); }
		@Override public void setTradingPlayer(Player q) { if (q == null && with != null) closed(); with = q; } @Override public Player getTradingPlayer() { return with; } @Override public MerchantOffers getOffers() { return offers; } @Override public void overrideOffers(MerchantOffers o) { }
		@Override public void notifyTrade(MerchantOffer o) { o.increaseUses(); quiet = true; p.trade(offers.indexOf(o)); quiet = false; me.sendMerchantOffers(me.containerMenu.containerId, offers, 1, 0, false, false); } @Override public void notifyTradeUpdated(ItemStack s) { }
		@Override public int getVillagerXp() { return 0; } @Override public void overrideXp(int x) { } @Override public boolean showProgressBar() { return false; } @Override public net.minecraft.sounds.SoundEvent getNotifyTradeSound() { return net.minecraft.sounds.SoundEvents.VILLAGER_YES; } @Override public boolean isClientSide() { return false; } @Override public boolean stillValid(Player q) { return true; }
	}
	private Component line(String l) {
		MutableComponent c = Component.empty(); int at = 0; for (int i = linked; i < p.links.size(); i++) { var k = p.links.get(i); if (!k.line().equals(l)) continue; int b = l.indexOf(k.text(), at); if (b < 0) continue; int n = i; c.append(l.substring(at, b)).append(Component.literal(k.text()).withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/followed " + n)).withUnderlined(true))); at = b + k.text().length(); } return c.append(l.substring(at));
	}
	/** One button: a notice, two: a question, more: a list. Buttons of a dialog with fields send everything filled in, the others run a command. */
	private Dialog dialog(Practice.Dlg g) {
		List<DialogBody> body = new ArrayList<>(); for (String t : g.text) body.add(new PlainMessage(Component.literal(t), 200)); for (View.Stack s : g.items) { ItemStack i = item(s); body.add(new ItemBody(new ItemStackTemplate(i.typeHolder(), i.getCount(), i.getComponentsPatch()), Optional.empty(), true, true, 16, 16)); }
		List<net.minecraft.server.dialog.Input> in = new ArrayList<>(); for (View.Field f : g.fields) {
			Component l = Component.literal(f.label()); in.add(new net.minecraft.server.dialog.Input(g.keys.get(f.at()), switch (f.kind()) {
				case "text" -> new TextInput(200, l, true, f.value(), 32, Optional.empty());
				case "slider" -> new NumberRangeInput(200, l, "options.generic_value", new NumberRangeInput.RangeInfo((float) f.low(), (float) f.high(), Optional.of(Float.parseFloat(f.value())), Optional.of((float) f.step())));
				case "choice" -> new SingleOptionInput(200, f.choices().stream().map(c -> new SingleOptionInput.Entry(c, Optional.empty(), c.equals(f.value()))).toList(), l, true);
				default -> new BooleanInput(l, Boolean.parseBoolean(f.value()), "true", "false"); }));
		}
		List<ActionButton> b = new ArrayList<>(); for (int i = 0; i < g.press.size(); i++) {
			var x = g.press.get(i); Action a = x.does().equals("link") ? new StaticAction(new ClickEvent.OpenUrl(java.net.URI.create("https://example.invalid/shop"))) : g.fields.isEmpty() ? new StaticAction(new ClickEvent.RunCommand("/pressed " + i)) : new CustomAll(Identifier.fromNamespaceAndPath("shoptest", "" + i), Optional.empty());
			b.add(new ActionButton(new CommonButtonData(Component.literal(x.label()), x.tip().isEmpty() ? Optional.empty() : Optional.of(Component.literal(String.join("\n", x.tip()))), 150), Optional.of(a)));
		}
		CommonDialogData d = new CommonDialogData(Component.literal(g.title), Optional.empty(), true, false, DialogAction.CLOSE, body, in); return b.size() == 1 ? new NoticeDialog(d, b.get(0)) : b.size() == 2 ? new ConfirmationDialog(d, b.get(0), b.get(1)) : new MultiActionDialog(d, b, Optional.empty(), 2);
	}
}
