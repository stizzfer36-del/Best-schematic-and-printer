package blueprint.mod;

import io.netty.channel.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.*;

/** The market recorder on made-up pages. The wording of the real server's pages is NOT known here. */
public final class MarketCheck {
	public interface Check { void that(String name, boolean ok, Object detail); }
	private final ClientGameTestContext ctx; private final Check check; private final List<String> sent = Collections.synchronizedList(new ArrayList<>());
	public MarketCheck(ClientGameTestContext ctx, Check check) { this.ctx = ctx; this.check = check; }
	private static ItemStack item(Item i, int n, String... lore) { ItemStack s = new ItemStack(i, n); s.set(DataComponents.LORE, new ItemLore(Arrays.stream(lore).map(l -> (Component) Component.literal(l)).toList())); return s; }
	private void page(String title, int ticks, ItemStack... items) {
		ctx.runOnClient(c -> { SimpleContainer box = new SimpleContainer(54); for (int i = 0; i < items.length; i++) box.setItem(i, items[i]); box.setItem(53, new ItemStack(Items.ARROW)); c.gui.setScreen(new ContainerScreen(ChestMenu.sixRows(77, c.player.getInventory(), box), c.player.getInventory(), Component.literal(title))); }); ctx.waitTicks(ticks);
	}
	public void run() throws Exception {
		Path f = Market.dir.resolve("pages.jsonl"); Files.deleteIfExists(f); Market.pages = 0; int inputs = BlueprintMod.printer.inputs;
		ItemStack sword = ctx.computeOnClient(c -> { ItemStack s = item(Items.DIAMOND_SWORD, 1, "Price: $1.5M", "Seller: Alex_1", "Expires in: 1d 2h"); ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); m.set(c.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 5); s.set(DataComponents.ENCHANTMENTS, m.toImmutable()); return s; });
		ItemStack a = item(Items.GUNPOWDER, 64, "Price: $6,400", "Seller: Sam"), b = item(Items.GUNPOWDER, 32, "Price: $6.4K", "Seller: Kim"), d = item(Items.GUNPOWDER, 64, "Price: $12.8k", "Seller: Lee"), gone = item(Items.BONE, 10, "Price: $50", "Seller: Pat", "Time left: 2s");
		page("AUCTION HOUSE (Page 1/2)", 12, a, sword); check.that("not_recorded_elsewhere", Market.pages == 0 && !Files.exists(f), "this world is not DonutSMP");
		Market.everywhere = true; ctx.setScreen(() -> null); ctx.waitTicks(3);
		Object ch = ctx.computeOnClient(c -> { try { var n = c.getConnection().getConnection(); var q = net.minecraft.network.Connection.class.getDeclaredField("channel"); q.setAccessible(true); Channel k = (Channel) q.get(n); k.pipeline().addLast("count", new ChannelDuplexHandler() { @Override public void write(ChannelHandlerContext h, Object m, ChannelPromise p) throws Exception { sent.add(m.getClass().getSimpleName()); super.write(h, m, p); } }); return k; } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } });
		page("AUCTION HOUSE (Page 1/2)", 12, a, sword, gone); check.that("page_saved_once", Market.pages == 1, Market.pages); ctx.waitTicks(40); check.that("same_page_not_saved_again", Market.pages == 1, Market.pages);
		page("AUCTION HOUSE (Page 2/2)", 2, b); check.that("half_loaded_page_waits", Market.pages == 1, Market.pages); ctx.waitTicks(10); check.that("second_page_saved", Market.pages == 2, Market.pages);
		page("Chest", 12, a); check.that("ordinary_chest_ignored", Market.pages == 2, Market.pages);
		page("ORDERS (Page 1)", 12, item(Items.GUNPOWDER, 1, "$150 each", "Buyer: Max", "10/500 Delivered"), item(Items.GUNPOWDER, 1, "$900 each", "Buyer: Bo", "500/500 Delivered")); check.that("orders_saved", Market.pages == 3, Market.pages);
		// the bone says "Time left: 2s" and the recorder reads the clock of the PC, not game ticks: wait real time, also at ten times speed
		long goneAt = System.currentTimeMillis() + 2600; while (System.currentTimeMillis() < goneAt) ctx.waitTick();
		page("AUCTION HOUSE (Page 1/2)", 12, sword, d); page("AUCTION HOUSE (Page 2/2)", 12, b);
		List<String> wire = List.copyOf(sent); List<String> bad = wire.stream().filter(n -> n.matches(".*(Click|Command|Chat|UseItem|PlayerAction|Interact|Swing|SetCarried|ContainerButton|PlaceRecipe).*")).toList();
		check.that("nothing_sent", bad.isEmpty(), bad + " of " + new TreeSet<>(wire)); check.that("printer_untouched", BlueprintMod.printer.inputs == inputs && !BlueprintMod.printer.on(), BlueprintMod.printer.inputs - inputs);
		ctx.setScreen(() -> null); ctx.waitTicks(2);
		var scans = Market.load(); var one = scans.get(0).getAsJsonArray("items").get(1).getAsJsonObject();
		check.that("listing_read", scans.size() == 5 && one.get("price").getAsDouble() == 1_500_000 && one.get("who").getAsString().equals("Alex_1") && one.get("extra").getAsString().equals("sharpness 5") && one.get("left").getAsLong() == 93600, one);
		String here = BlueprintMod.permission.here().id(); MarketStats s = MarketStats.of(scans, here); var g = s.rows.get("minecraft:gunpowder"); var bone = s.rows.get("minecraft:bone");
		check.that("prices_per_unit", g.low == 200 && g.median == 200 && g.listings == 2, g.low + " " + g.median + " " + g.listings); check.that("gone_and_new", g.gone == 1 && g.fresh == 1, g.gone + " " + g.fresh);
		check.that("expired_is_not_sold", bone.expired == 1 && bone.gone == 0, bone.expired + " " + bone.gone); check.that("filled_order_left_out", g.order == 150 && g.margin() == -50, g.order + " " + g.margin()); check.that("price_change", Math.abs(g.before - 150) < 1e-9 && g.jump() > .3, g.before + " -> " + g.median);
		check.that("half_a_look_is_not_gone", MarketStats.of(scans.subList(0, 4), here).rows.get("minecraft:gunpowder").gone == 0, "only page 1 seen the second time"); check.that("other_server_kept_apart", MarketStats.of(scans, "server:x").rows.isEmpty(), "");
		check.that("csv_formula_safe", MarketStats.cell("=1+1\"").equals("\"'=1+1\"\"\""), MarketStats.cell("=1+1\""));
		ctx.runOnClient(c -> { MarketScreen m = new MarketScreen(); c.gui.setScreen(m); m.export(); }); ctx.waitTicks(20); ctx.takeScreenshot("market");
		check.that("csv_written", Files.readAllLines(Market.dir.resolve("summary.csv")).size() == s.rows.size() + 1 && Files.size(Market.dir.resolve("listings.csv")) > 200, MarketScreen.note); Market.everywhere = false;
	}
}
