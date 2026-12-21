package blueprint.mod;

import java.util.*;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * State machines for the server's dialog-driven market commands:
 *   /order: Orders -> Your Orders -> New Order -> Choose Item -> How many? -> Price per item? -> Review Order -> Create Order
 *   /ah GUI listing: /ah -> Your Items -> List -> Insert Item -> Type price -> Continue
 * Replies/outcomes go into the command inbox reply log.
 */
final class MarketActions {
	private static boolean registered;
	private static final List<String> MSGS = new ArrayList<>();
	private static String kind = "", state = "", itemName = "", itemId = "", lastStatus = "idle";
	private static int amount, wait, startMsg;
	private static double price;

	private MarketActions() {}
	private static int discarded;
    static void cancel(String reason){
        if(!busy())return;
        kind=state=""; wait=0; lastStatus="Cancelled: "+reason;
    }
    static boolean busy() { return !kind.isEmpty(); }
	static String status() { return lastStatus; }

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { synchronized (MSGS) { MSGS.add(m == null ? "" : m.getString()); if (MSGS.size() > 300) {MSGS.remove(0);discarded++;} } });
	}
	private static List<String> since(int n) { synchronized (MSGS) { return new ArrayList<>(MSGS.subList(Math.clamp(n-discarded, 0, MSGS.size()), MSGS.size())); } }
	private static int count() { synchronized (MSGS) { return discarded+MSGS.size(); } }

	static void order(String itemName, int amount, double price) {
		if (busy()) { CommandInbox.log("! market action already running: " + kind + "/" + state); return; }
		kind = "order"; state = "close"; MarketActions.itemName = itemName; MarketActions.amount = amount; MarketActions.price = price; wait = 0; startMsg = count(); lastStatus = "order started " + amount + " x " + itemName + " at " + price;
		CommandInbox.log(lastStatus);
	}

	static void ahList(String itemId, double price) {
		if (busy()) { CommandInbox.log("! market action already running: " + kind + "/" + state); return; }
		kind = "ahlist"; state = "close"; MarketActions.itemId = itemId; MarketActions.price = price; wait = 0; startMsg = count(); lastStatus = "ahlist started " + itemId + " at " + price;
		CommandInbox.log(lastStatus);
	}

	private static void done(Minecraft mc, boolean ok, String why) {
		String msg = (ok ? "OK " : "FAIL ") + kind + ": " + why + " | msgs=" + since(startMsg) + " | screen=" + ScreenControl.dump(mc);
		if (msg.length() > 1600) msg = msg.substring(0, 1600) + "...";
		lastStatus = msg; CommandInbox.log(msg); kind = ""; state = ""; closeAll(mc);
	}

	private static void closeAll(Minecraft mc) {
		for (int i = 0; i < 8 && mc.gui.screen() != null; i++) ScreenControl.closeOne(mc);
	}

	static void tick(Minecraft mc) {
		if (kind.isEmpty() || mc.player == null || mc.level == null) return;
		if (mc.gui.screen() != null && !(mc.gui.screen() instanceof AbstractContainerScreen<?>) && state.equals("close")) { /* dialog from earlier */ }
		if (state.equals("close")) {
			if (mc.gui.screen() != null) { ScreenControl.closeOne(mc); return; }
			state = kind.equals("order") ? "order_open" : "ah_open"; wait = 0; return;
		}
		if (kind.equals("order")) tickOrder(mc); else tickAhList(mc);
	}

	private static void tickOrder(Minecraft mc) {
		switch (state) {
			case "order_open" -> {
				if (wait == 0) { mc.getConnection().sendCommand("order"); wait = 1; return; }
				if (++wait < 20) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().startsWith("Orders")) { done(mc, false, "Orders screen did not open"); return; }
				if (!ScreenControl.clickSlotNamed(mc, "Your Orders")) { done(mc, false, "no Your Orders button"); return; }
				state = "your_wait"; wait = 0;
			}
			case "your_wait" -> {
				if (++wait < 20) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().contains("Your Orders")) { done(mc, false, "Your Orders screen did not open"); return; }
				if (!ScreenControl.clickSlotNamed(mc, "New Order")) { done(mc, false, "no New Order button"); return; }
				state = "choose_wait"; wait = 0;
			}
			case "choose_wait" -> {
				if (++wait < 20) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Choose Item")) { done(mc, false, "Choose Item dialog did not open"); return; }
				if (!ScreenControl.setText(mc.gui.screen(), itemName)) { done(mc, false, "no search field in Choose Item"); return; }
				state = "search_click"; wait = 0;
			}
			case "search_click" -> {
				if (++wait < 3) return; wait = 0;
				if (!ScreenControl.clickButton(mc, "Search")) { done(mc, false, "no Search button in Choose Item"); return; }
				state = "pick_wait"; wait = 0;
			}
			case "pick_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null) { done(mc, false, "dialog closed during search"); return; }
				if (!ScreenControl.clickItemButton(mc, itemName)) { done(mc, false, "item button not found after search: " + itemName + " screen=" + ScreenControl.dump(mc)); return; }
				state = "amount_wait"; wait = 0;
			}
			case "amount_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("How many?")) { done(mc, false, "How many? dialog did not open: " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString())); return; }
				if (!ScreenControl.setText(mc.gui.screen(), Integer.toString(amount))) { done(mc, false, "no amount field"); return; }
				state = "next_click"; wait = 0;
			}
			case "next_click" -> {
				if (++wait < 3) return; wait = 0;
				if (!ScreenControl.clickButton(mc, "Next")) { done(mc, false, "no Next button"); return; }
				state = "price_wait"; wait = 0;
			}
			case "price_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Price per item?")) { done(mc, false, "Price dialog did not open: " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString())); return; }
				if (!ScreenControl.setText(mc.gui.screen(), Sell.plain(price))) { done(mc, false, "no price field"); return; }
				state = "review_click"; wait = 0;
			}
			case "review_click" -> {
				if (++wait < 3) return; wait = 0;
				if (!ScreenControl.clickButton(mc, "Review Order")) { done(mc, false, "no Review Order button"); return; }
				state = "review_wait"; wait = 0;
			}
			case "review_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Review Order")) { done(mc, false, "Review Order dialog did not open"); return; }
				startMsg = count();
				if (!ScreenControl.clickButton(mc, "Create Order")) { done(mc, false, "no Create Order button"); return; }
				state = "create_wait"; wait = 0;
			}
			case "create_wait" -> {
				if (++wait < 25) return; wait = 0;
				List<String> msgs = since(startMsg); boolean ok = false; for (String l : msgs) if (Sell.success(l) && !Sell.failed(l)) ok = true;
				done(mc, ok, "Create Order clicked"); closeAll(mc);
			}
			default -> done(mc, false, "unknown state " + state);
		}
	}

	private static void tickAhList(Minecraft mc) {
		switch (state) {
			case "ah_open" -> {
				if (wait == 0) { mc.getConnection().sendCommand("ah"); wait = 1; return; }
				if (++wait < 20) return; wait = 0;
				String title = mc.gui.screen() == null ? "" : mc.gui.screen().getTitle().getString();
				if (!title.startsWith("Auction")) { done(mc, false, "Auction screen did not open: " + title); return; }
				if (!ScreenControl.clickSlotNamed(mc, "Your Items")) { done(mc, false, "no Your Items button"); return; }
				state = "items_wait"; wait = 0;
			}
			case "items_wait" -> {
				if (++wait < 18) return; wait = 0;
				String title = mc.gui.screen() == null ? "" : mc.gui.screen().getTitle().getString();
				if (!title.contains("Your Items")) { done(mc, false, "Your Items screen did not open: " + title); return; }
				if (!ScreenControl.clickSlotNamed(mc, "List")) { done(mc, false, "no List button"); return; }
				state = "insert_wait"; wait = 0;
			}
			case "insert_wait" -> {
				if (++wait < 18) return; wait = 0;
				if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> c) || !c.getTitle().getString().equalsIgnoreCase("Insert Item")) { done(mc, false, "Insert Item screen did not open: " + (mc.gui.screen() == null ? "none" : mc.gui.screen().getTitle().getString())); return; }
				Item want = BlueprintAccounting.item(itemId); int own = -1;
				for (var sl : c.getMenu().slots) if (sl.container instanceof net.minecraft.world.entity.player.Inventory && !sl.getItem().isEmpty()) {
					ItemStack st = sl.getItem(); String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
					if (id.equals(itemId) || st.getHoverName().getString().equalsIgnoreCase(itemId)) { own = sl.index; break; }
				}
				if (own < 0) { done(mc, false, "item not in inventory: " + itemId); return; }
				ScreenControl.clickSlot(mc, own, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
				state = "insert_place"; wait = 0;
			}
			case "insert_place" -> {
				if (++wait < 5) return; wait = 0;
				ScreenControl.clickSlot(mc, 2, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
				state = "insert_confirm"; wait = 0;
			}
			case "insert_confirm" -> {
				if (++wait < 8) return; wait = 0;
				ScreenControl.clickSlot(mc, 4, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
				state = "price_wait"; wait = 0;
			}
			case "price_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Type price")) { done(mc, false, "Type price dialog did not open: " + ScreenControl.dump(mc)); return; }
				if (!ScreenControl.setText(mc.gui.screen(), Sell.plain(price))) { done(mc, false, "no price field"); return; }
				state = "continue_click"; wait = 0;
			}
			case "continue_click" -> {
				if (++wait < 3) return; wait = 0;
				startMsg = count();
				if (!ScreenControl.clickButton(mc, "Continue")) { done(mc, false, "no Continue button"); return; }
				state = "listing_wait"; wait = 0;
			}
			case "listing_wait" -> {
				if (++wait < 18) return; wait = 0;
				String title = mc.gui.screen() == null ? "" : mc.gui.screen().getTitle().getString();
				if (title.contains("Are you sure")) {
					if (!ScreenControl.clickButton(mc, "Yes")) { done(mc, false, "no Yes button on listing confirmation"); return; }
					state = "listing_yes"; return;
				}
				List<String> msgs = since(startMsg); boolean ok = false; for (String l : msgs) if (Sell.success(l) && !Sell.failed(l)) ok = true;
				done(mc, ok, "listing flow done"); closeAll(mc);
			}
			case "listing_yes" -> {
				if (++wait < 20) return; wait = 0;
				List<String> msgs = since(startMsg); boolean failed = false, listed = false;
				for (String l : msgs) {
					if (Sell.failed(l)) failed = true;
					String lo = l.toLowerCase(Locale.ROOT);
					if (lo.contains("listed") || lo.contains("for sale") || lo.contains("you put")) listed = true;
				}
				String title = mc.gui.screen() == null ? "" : mc.gui.screen().getTitle().getString();
				boolean dialogGone = mc.gui.screen() == null || !title.toLowerCase(Locale.ROOT).contains("are you sure");
				done(mc, !failed && (listed || dialogGone), "listing confirmed" + (failed ? " (error in chat)" : ""));
			}
			default -> done(mc, false, "unknown state " + state);
		}
	}
}
