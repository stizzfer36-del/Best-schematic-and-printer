package blueprint.mod;

import blueprint.mod.api.BagApi;
import blueprint.mod.api.PluginValues.ItemView;
import java.util.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;

/** The backpack: read as it is, changed with the same clicks as the mod's own care for it. */
final class ApiBag implements BagApi {
	private final ApiContext c;
	ApiBag(ApiContext c) { this.c = c; }

	private List<ItemStack> all() { return c.player().getInventory().getNonEquipmentItems(); }
	private static int slot(int i, String what) { return ApiKit.in(i, 0, 35, what); }
	private int held(Item it) { int n = 0; for (ItemStack s : all()) if (s.is(it)) n += s.getCount(); return n; }

	// ---- reading ----
	@Override public List<ItemView> stacks() {
		List<ItemView> l = new ArrayList<>();
		List<ItemStack> in = all();
		for (int i = 0; i < in.size(); i++) if (!in.get(i).isEmpty()) l.add(ApiKit.view(i, in.get(i)));
		return List.copyOf(l);
	}
	@Override public ItemView slot(int slot) { return ApiKit.view(slot(slot, "slot"), all().get(slot)); }
	@Override public Map<String, Integer> totals() { c.player(); return Map.copyOf(BlueprintAccounting.bag(c.mc)); }
	@Override public int count(String id) { return held(ApiKit.item(id)); }
	@Override public List<Integer> find(String id) {
		Item it = ApiKit.item(id);
		List<Integer> l = new ArrayList<>();
		List<ItemStack> in = all();
		for (int i = 0; i < in.size(); i++) if (in.get(i).is(it)) l.add(i);
		return List.copyOf(l);
	}
	@Override public int freeSlots() { int n = 0; for (ItemStack s : all()) if (s.isEmpty()) n++; return n; }
	@Override public int selected() { return c.player().getInventory().getSelectedSlot(); }
	@Override public int halfStacks() {
		Map<Item, Integer> n = new HashMap<>();
		int more = 0;
		for (ItemStack s : all()) if (!s.isEmpty() && s.getCount() < s.getMaxStackSize() && n.merge(s.getItem(), 1, Integer::sum) > 1) more++;
		return more;
	}
	@Override public int heldByOthers(String id) { c.check(); return Mind.reserve.byOthers(c.owner(), ApiKit.id(ApiKit.item(id))); }
	@Override public int free(String id) { return Mind.reserve.free(c.owner(), ApiKit.id(ApiKit.item(id)), count(id)); }
	@Override public Map<String, Integer> spare() { return Map.copyOf(Mind.reserve.spare(totals())); }
	@Override public Map<String, Integer> reserved() { c.check(); return Map.copyOf(Mind.reserve.all().getOrDefault(c.owner(), Map.of())); }

	// ---- changing ----
	/** Null in creative: there the bag is another screen. */
	private Printer.Job hands() { Printer.Job j = c.act(); return j.mc.player.isCreative() ? null : j; }
	/** Nothing stays on the cursor. */
	private static void close(Printer.Job j) {
		LocalPlayer p = j.mc.player;
		for (int i = 35; i >= 0 && !p.inventoryMenu.getCarried().isEmpty(); i--) if (j.bag().get(i).isEmpty()) j.bagClick(Printer.Job.place(i), 0, ContainerInput.PICKUP);
		j.closeBag();
	}
	@Override public boolean select(String id) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(id);
		return j.select(it) && j.holds(it);
	}
	@Override public boolean selectSlot(int hotbar) {
		Printer.Job j = c.act();
		ApiKit.in(hotbar, 0, 8, "hotbar");
		if (selected() != hotbar) j.click(j.mc.options.keyHotbarSlots[hotbar]);
		return selected() == hotbar;
	}
	@Override public boolean move(int from, int to) {
		slot(from, "from");
		slot(to, "to");
		Printer.Job j = hands();
		if (j == null || from == to || j.bag().get(from).isEmpty() || !j.openBag("a plugin moves a stack")) return false;
		ItemStack what = j.bag().get(from).copy();
		if (to < 9 || from < 9) j.bagClick(Printer.Job.place(to < 9 ? from : to), to < 9 ? to : from, ContainerInput.SWAP);
		else {
			j.bagClick(Printer.Job.place(from), 0, ContainerInput.PICKUP);
			j.bagClick(Printer.Job.place(to), 0, ContainerInput.PICKUP);
			if (!j.mc.player.inventoryMenu.getCarried().isEmpty()) j.bagClick(Printer.Job.place(from), 0, ContainerInput.PICKUP);
		}
		close(j);
		return ItemStack.isSameItemSameComponents(j.bag().get(to), what);
	}
	@Override public boolean moveSome(int from, int to, int amount) {
		slot(from, "from");
		slot(to, "to");
		ApiKit.in(amount, 1, 64, "amount");
		Printer.Job j = hands();
		if (j == null || from == to) return false;
		ItemStack s = j.bag().get(from), t = j.bag().get(to);
		int have = s.getCount(), had = t.isEmpty() ? 0 : t.getCount();
		if (s.isEmpty() || amount > have || !t.isEmpty() && (!ItemStack.isSameItemSameComponents(s, t) || had + amount > t.getMaxStackSize())) return false;
		if (!j.openBag("a plugin splits a stack")) return false;
		int a = Printer.Job.place(from), b = Printer.Job.place(to);
		if (amount == (have + 1) / 2) { // a right click takes the larger half
			j.bagClick(a, 1, ContainerInput.PICKUP);
			j.bagClick(b, 0, ContainerInput.PICKUP);
		} else {
			boolean most = amount > have / 2; // whichever needs fewer clicks: put the wanted ones down one by one, or the others back
			j.bagClick(a, 0, ContainerInput.PICKUP);
			for (int i = most ? have - amount : amount; i > 0; i--) j.bagClick(most ? a : b, 1, ContainerInput.PICKUP);
			j.bagClick(most ? b : a, 0, ContainerInput.PICKUP);
		}
		close(j);
		return j.bag().get(to).getCount() == had + amount;
	}
	@Override public int merge() {
		Printer.Job j = hands();
		if (j == null || halfStacks() == 0) return 0;
		int before = freeSlots();
		if (!j.openBag("a plugin joins half stacks")) return 0;
		List<ItemStack> l = j.bag();
		for (int i = l.size() - 1; i > 0; i--) for (int k = 0; k < i; k++) {
			ItemStack s = l.get(i), t = l.get(k);
			if (s.isEmpty() || s.getCount() >= s.getMaxStackSize()) break;
			if (t.isEmpty() || t.getCount() >= t.getMaxStackSize() || !ItemStack.isSameItemSameComponents(s, t)) continue;
			j.bagClick(Printer.Job.place(i), 0, ContainerInput.PICKUP);
			j.bagClick(Printer.Job.place(k), 0, ContainerInput.PICKUP);
			if (!j.mc.player.inventoryMenu.getCarried().isEmpty()) j.bagClick(Printer.Job.place(i), 0, ContainerInput.PICKUP);
		}
		close(j);
		return Math.max(0, freeSlots() - before);
	}
	@Override public int hotbar(List<String> ids) {
		Set<Item> want = new LinkedHashSet<>();
		for (String s : ApiKit.most(ids, 9, "ids")) want.add(ApiKit.item(s));
		Printer.Job j = hands();
		if (j == null) return 0;
		boolean lacking = false;
		for (Item it : want) lacking |= j.slotOf(it) < 0 && j.count(it) > 0;
		if (lacking && j.openBag("a plugin lays out the hotbar")) {
			for (Item it : want) {
				if (j.slotOf(it) >= 0 || j.count(it) == 0) continue;
				int to = -1;
				for (int k = 0; k < 9 && to < 0; k++) if (j.bag().get(k).isEmpty()) to = k;
				for (int k = 8; k >= 0 && to < 0; k--) if (!want.contains(j.bag().get(k).getItem())) to = k;
				if (to < 0) break;
				j.bagClick(Printer.Job.place(j.find(s -> s.is(it))), to, ContainerInput.SWAP);
			}
			close(j);
		}
		int n = 0;
		for (Item it : want) if (j.slotOf(it) >= 0) n++;
		return n;
	}
	@Override public int dropJunk() {
		Printer.Job j = hands();
		if (j == null) return 0;
		int n = 0;
		for (ItemStack s : j.bag()) if (BlueprintMod.care.isJunk(s)) n++;
		if (n == 0) return 0;
		j.releaseAll();
		j.turn(j.mc.player.getYRot(), -20, 40, 3); // thrown far enough not to be picked up again at once
		if (!j.openBag("a plugin throws out marked junk")) return 0;
		for (int i = 0; i < j.bag().size(); i++) if (BlueprintMod.care.isJunk(j.bag().get(i))) j.bagClick(Printer.Job.place(i), 1, ContainerInput.THROW);
		close(j);
		for (ItemStack s : j.bag()) if (BlueprintMod.care.isJunk(s)) n--;
		return Math.max(0, n);
	}
	@Override public boolean wearArmour() {
		Printer.Job j = hands();
		if (j == null || j.piece() == null) return false;
		var was = j.piece();
		j.armour();
		return !was.equals(j.piece());
	}
	@Override public boolean holdTotem() {
		Printer.Job j = hands();
		if (j == null) return false;
		if (!Care.saves(j.mc.player.getOffhandItem())) j.totem();
		return Care.saves(j.mc.player.getOffhandItem());
	}
	@Override public boolean offhand(int slot) {
		slot(slot, "slot");
		Printer.Job j = hands();
		if (j == null) return false;
		ItemStack what = j.bag().get(slot).copy();
		if (!j.openBag("a plugin fills the other hand")) return false;
		j.bagClick(Printer.Job.place(slot), 40, ContainerInput.SWAP);
		close(j);
		return ItemStack.isSameItemSameComponents(j.mc.player.getOffhandItem(), what);
	}
	@Override public void reserve(Map<String, Integer> items) {
		c.act();
		Map<String, Integer> m = new TreeMap<>();
		if (items != null) {
			ApiKit.in(items.size(), 0, 256, "the number of items");
			items.forEach((id, n) -> m.put(ApiKit.id(ApiKit.item(id)), ApiKit.in(n == null ? 0 : n, 0, 100_000, "a reserve")));
		}
		Mind.reserve.hold(c.owner(), m);
	}
}
