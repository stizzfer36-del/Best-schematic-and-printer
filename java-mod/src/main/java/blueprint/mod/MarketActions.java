package blueprint.mod;

import blueprint.mod.core.market.*;
import blueprint.mod.shop.*;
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
    private static ItemStack listing=ItemStack.EMPTY;
    private static net.minecraft.world.inventory.AbstractContainerMenu insertMenu;
    private static boolean field(Minecraft mc,String title,String expected){
        var screen=mc.gui.screen();
        if(screen==null||!screen.getTitle().getString().equalsIgnoreCase(title))return false;
        var box=ScreenControl.findEditBox(screen);
        return box!=null && expected.equals(box.getValue());
    }
    private static boolean sameInsert(Minecraft mc){
        return mc.gui.screen() instanceof AbstractContainerScreen<?> c && c.getMenu()==insertMenu
            && mc.player.containerMenu==insertMenu && c.getTitle().getString().equalsIgnoreCase("Insert Item");
    }
    private static boolean matchesListing(ItemStack stack){
        return !listing.isEmpty() && stack.getCount()==listing.getCount() && ItemStack.isSameItemSameComponents(stack,listing);
    }
    private static void receipt(Minecraft mc,boolean order){
        wait++;
        String label=(order?itemName:listing.getHoverName().getString()).toLowerCase(Locale.ROOT);
        for(String line:since(startMsg)){
            String text=line.toLowerCase(Locale.ROOT);
            if(Sell.failed(line)){if(order && MONEY.matcher(text).find())sent(false);done(mc,false,"server refused or interrupted the transaction");return;}
            if(!java.util.regex.Pattern.compile("(?<![a-z0-9_])"+java.util.regex.Pattern.quote(label)+"(?![a-z0-9_])").matcher(text).find())continue;
            boolean ok=order?text.contains("order")&&(text.contains("created")||text.contains("placed")):
                text.contains("you listed "+listing.getCount()+" "+label+" for ")||text.contains(label+" listed for sale");
            if(ok){done(mc,true,order?"order acknowledged":"listing acknowledged");return;}
        }
        if(wait>=100)done(mc,false,"unconfirmed after 5 seconds. Check the market before retrying");
    }
	private static double price;
	/** The order that is being placed, from just before the click that pays; and whether its money counts on the limit of the build only from there. */
	private static OrderBook book; private static OrderBook.Order sent; private static boolean uncounted, counted;
	/** The refusal is about the order and not about something else that happened just then. */
	private static final java.util.regex.Pattern MONEY = java.util.regex.Pattern.compile("\\b(orders?|money|funds|coins|afford|balance)\\b|\\$");
	/** False: it cannot be written down, so it must not be paid. */
	private static boolean send() {
		String id = id();
		book = Shop.book.get();
		counted = uncounted && BlueprintMod.shop.limit() > 0;
		if (counted && !BlueprintMod.shop.count(Shop.job(), amount * price)) return false;
		try { sent = book.send(Shop.job(), id, amount, price, amount * price, System.currentTimeMillis(), 0); }
		catch (java.io.IOException e) {
			BlueprintMod.LOG.warn("orders", e);
			if (counted) BlueprintMod.shop.count(Shop.job(), -amount * price);
			return false;
		}
		return true;
	}
	private static String id() { return BlueprintMod.shop.hands().names().getOrDefault(blueprint.mod.shop.Shopper.key(itemName), itemName); }
	/** made: it stands; otherwise nothing was ordered. Never told: nobody knows, it stays in the book as unsure. */
	private static void sent(boolean made) {
		if (sent == null) return;
		try { if (made) book.stands(sent); else book.drop(sent); } catch (java.io.IOException e) { BlueprintMod.LOG.warn("orders", e); }
		if (!made && counted) BlueprintMod.shop.count(sent.build, -sent.paid);
		sent = null;
	}
	private static int exact;
	/** The click that cannot be taken back, in the Journal; empty before it. Cancelled after it, the bag or the balance tells later whether it went through. */
	private static String point = "";
	/** The screens of the running action that were compared with the last times. */
	private static Looks.Trip trip;
	/** Before a click that pays or gives something away. True when the open screen is not as it was the last times it worked: then this ends the action, and nothing is clicked. */
	private static boolean unlike(Minecraft mc, String screen, String name) {
		String why = trip.see(screen, BlueprintMod.shop.hands().look(), name);
		if (why == null) return false;
		done(mc, false, why);
		return true;
	}

	private MarketActions() {}
	private static int discarded;
    static void cancel(String reason){
        if(!busy())return;
        kind=state=point=""; sent=null; listing=ItemStack.EMPTY;insertMenu=null;wait=0; lastStatus="Cancelled: "+reason;
    }
    static boolean busy() { return !kind.isEmpty(); }
	static String status() { return lastStatus; }

	static void register() {
		if (registered) return; registered = true;
		ClientReceiveMessageEvents.GAME.register((m, overlay) -> { synchronized (MSGS) { MSGS.add(m == null ? "" : m.getString()); if (MSGS.size() > 300) {MSGS.remove(0);discarded++;} } if (m != null) { heard(m.getString()); Shop.heard(m.getString()); } });
	}
	/** Every balance that is read goes into the book here. What it rose by just the price of a listing was that listing being sold. sure: that number is the balance and no guess, and nothing else is being sold just now. */
	static synchronized void balance(double now, double step, boolean sure, String note) {
		long at = System.currentTimeMillis();
		if (sure) Journal.money(Minecraft.getInstance(), now, step); // what was cut off before it ended first
		if (sure && !Workflow.selling()) for (Listings.Sale x : Listings.shown(Mind.ledger.all(), now, step, at)) sold(x, "the balance rose by it", at);
		Mind.ledger.add(at, Ledger.Kind.BALANCE, "", 0, now, "", "", 0, note);
	}
	/** The server says that a listing was sold. */
	private static synchronized void heard(String line) {
		if (!Listings.about(line) || Workflow.selling() && line.toLowerCase(Locale.ROOT).contains(" sold ") && !line.toLowerCase(Locale.ROOT).contains("your")) return;
		long at = System.currentTimeMillis();
		Listings.Sale x = Listings.told(Listings.open(Mind.ledger.all(), at), line, id -> { Item it = BlueprintAccounting.item(id); return it == null ? id : BlueprintAccounting.name(it); });
		if (x != null) sold(x, "the server said so", at);
	}
	private static void sold(Listings.Sale x, String how, long at) {
		if (!Listings.book(Mind.ledger, x, how, "market", at)) return;
		Workflow.earned(x.money());
		CommandInbox.log("listing sold: " + x.open().n() + " " + x.open().item() + " for " + Sell.plain(x.money()) + ", " + how);
	}
	private static List<String> since(int n) { synchronized (MSGS) { return new ArrayList<>(MSGS.subList(Math.clamp(n-discarded, 0, MSGS.size()), MSGS.size())); } }
	private static int count() { synchronized (MSGS) { return discarded+MSGS.size(); } }

	static void order(String itemName, int amount, double price) { order(itemName, amount, price, false); }
	/** count: nobody counted its money yet. */
	static void order(String itemName, int amount, double price, boolean count) {
		if (busy()) { CommandInbox.log("! market action already running: " + kind + "/" + state); return; }
		if (Journal.unsettled(Journal.ORDER, itemName)) { CommandInbox.log(lastStatus = "FAIL order: whether the last one for " + itemName + " went through is not known, read the balance first"); return; }
		if (count && amount * price > BlueprintMod.shop.room() + .005) { CommandInbox.log(lastStatus = "FAIL order: it costs more than is left of the limit for this build"); return; }
		uncounted = count; sent = null; kind = "order"; state = "close"; MarketActions.itemName = itemName; MarketActions.amount = amount; MarketActions.price = price; wait = 0; startMsg = count(); lastStatus = "order started " + amount + " x " + itemName + " at " + price;
		CommandInbox.log(lastStatus);
	}

	static void ahList(String itemId, double price) { ahList(itemId, price, 0); }
	/** count: only a stack of just this size, for which the price was worked out; 0: the first one there is. */
	static void ahList(String itemId, double price, int count) {
		if (busy()) { CommandInbox.log("! market action already running: " + kind + "/" + state); return; }
		Journal.goods(Minecraft.getInstance());
		kind = "ahlist"; state = "close"; MarketActions.itemId = itemId; exact = count; MarketActions.price = price; wait = 0; startMsg = count(); lastStatus = "ahlist started " + itemId + " at " + price;
		CommandInbox.log(lastStatus);
	}

	private static void done(Minecraft mc, boolean ok, String why) {
		String msg = (ok ? "OK " : "FAIL ") + kind + ": " + why + " | msgs=" + since(startMsg) + " | screen=" + ScreenControl.dump(mc);
		if (msg.length() > 1600) msg = msg.substring(0, 1600) + "...";
		if (ok) sent(true); sent = null;
		if (ok && trip != null) trip.worked();
		trip = null; BlueprintMod.shop.remember();
		if (ok) { boolean order = kind.equals("order"); Mind.ledger.add(System.currentTimeMillis(), order ? Ledger.Kind.ORDER : Ledger.Kind.LIST, order ? itemName : itemId, order ? amount : -listing.getCount(), order ? -amount * price : 0, "", "market", wait / 20.0, order ? "paid in advance, " + Sell.plain(price) + " each" : "listed for " + Sell.plain(price)); }
		if (ok) Journal.done(point, why); else if (why.startsWith("no ")) Journal.undone(point, why); // else it stays open: a refusal can be about something else
		point = ""; lastStatus = msg; CommandInbox.log(msg); kind = ""; state = ""; listing=ItemStack.EMPTY;insertMenu=null;
	}

	static void tick(Minecraft mc) {
		if (kind.isEmpty() || mc.player == null || mc.level == null) return;
		if(mc.getConnection()==null || !mc.player.isAlive()){cancel("player unavailable");return;}
		if (state.equals("close")) {
			if (mc.gui.screen() != null) { if(++wait>12){cancel("screen would not close");return;} ScreenControl.closeOne(mc); return; }
			boolean order = kind.equals("order");
			trip = new Looks.Trip(BlueprintMod.shop.known(), order ? "/order" : "/ah listing", order ? Looks.ORDER : Looks.BUY);
			String off = trip.off();
			if (off != null) { done(mc, false, off); return; }
			state = order ? "order_open" : "ah_open"; wait = 0; return;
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
				if (!field(mc,"Choose Item",itemName) || !ScreenControl.clickButtonExact(mc, "Search")) { done(mc, false, "no Search button in Choose Item"); return; }
				state = "pick_wait"; wait = 0;
			}
			case "pick_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Choose Item")) { done(mc, false, "dialog changed during search"); return; }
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
				if (!field(mc,"How many?",Integer.toString(amount)) || !ScreenControl.clickButtonExact(mc, "Next")) { done(mc, false, "no Next button"); return; }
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
				if (!field(mc,"Price per item?",Sell.plain(price)) || !ScreenControl.clickButtonExact(mc, "Review Order")) { done(mc, false, "no Review Order button"); return; }
				state = "review_wait"; wait = 0;
			}
			case "review_wait" -> {
				if (++wait < 15) return; wait = 0;
				if (mc.gui.screen() == null || !mc.gui.screen().getTitle().getString().equalsIgnoreCase("Review Order")) { done(mc, false, "Review Order dialog did not open"); return; }
				if (unlike(mc, "review", itemName)) return;
				startMsg = count();
				if (!send()) { done(mc, false, "the file with the orders cannot be written"); return; }
				point = Journal.order(itemName, id(), Shop.job(), counted, amount, price);
				if (!ScreenControl.clickButtonExact(mc, "Create Order")) { sent(false); done(mc, false, "no Create Order button"); return; }
				state = "create_wait"; wait = 0;
			}
			case "create_wait" -> receipt(mc,true);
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
				insertMenu=c.getMenu();
                if(mc.player.containerMenu!=insertMenu || !insertMenu.getCarried().isEmpty() || insertMenu.slots.size()<5
                    || insertMenu.getSlot(2).container instanceof net.minecraft.world.entity.player.Inventory
                    || insertMenu.getSlot(4).container instanceof net.minecraft.world.entity.player.Inventory
                    || !insertMenu.getSlot(2).getItem().isEmpty()){done(mc,false,"unexpected insertion grid");return;}
                int own = -1;
				for (var sl : c.getMenu().slots) if (sl.container instanceof net.minecraft.world.entity.player.Inventory && !sl.getItem().isEmpty()) {
					ItemStack st = sl.getItem(); String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
					if (id.equals(itemId) && (exact == 0 || st.getCount() == exact) && ItemStack.isSameItemSameComponents(st,new ItemStack(st.getItem()))) { listing=st.copy();own = sl.index; break; }
				}
				if (own < 0) { done(mc, false, "item not in inventory: " + itemId); return; }
				ScreenControl.clickSlot(mc, own, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
				state = "insert_place"; wait = 0;
			}
			case "insert_place" -> {
				if (++wait < 5) return; wait = 0;
				if(!sameInsert(mc)||!matchesListing(insertMenu.getCarried())||!insertMenu.getSlot(2).getItem().isEmpty()){done(mc,false,"listing pickup changed");return;}
                ScreenControl.clickSlot(mc, 2, 0, net.minecraft.world.inventory.ContainerInput.PICKUP);
				state = "insert_confirm"; wait = 0;
			}
			case "insert_confirm" -> {
				if (++wait < 8) return; wait = 0;
				if(!sameInsert(mc)||!insertMenu.getCarried().isEmpty()||!matchesListing(insertMenu.getSlot(2).getItem())||insertMenu.getSlot(4).getItem().isEmpty()){done(mc,false,"inserted item unverified");return;}
				if (unlike(mc, "insert", listing.getHoverName().getString())) return;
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
				if (unlike(mc, "price", listing.getHoverName().getString())) return;
				startMsg = count();
				if (field(mc,"Type price",Sell.plain(price))) point = Journal.listing(mc, itemId, listing.getCount(), price);
				if (!field(mc,"Type price",Sell.plain(price)) || !ScreenControl.clickButtonExact(mc, "Continue")) { done(mc, false, "no Continue button"); return; }
				state = "listing_wait"; wait = 0;
			}
			case "listing_wait" -> {
				if (++wait < 18) return; wait = 0;
				String title = mc.gui.screen() == null ? "" : mc.gui.screen().getTitle().getString();
				if (title.toLowerCase(Locale.ROOT).startsWith("are you sure")) {
					if (unlike(mc, "sure", listing.getHoverName().getString())) return;
					if (!ScreenControl.clickButtonExact(mc, "Yes")) { done(mc, false, "no Yes button on listing confirmation"); return; }
					state = "listing_yes"; return;
				}
				state="listing_yes";wait=0;
            }
            case "listing_yes" -> receipt(mc,false);
            default -> done(mc, false, "unknown state " + state);
		}
	}
}
