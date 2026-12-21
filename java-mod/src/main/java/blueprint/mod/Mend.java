package blueprint.mod;

import blueprint.mod.core.plan.Upkeep;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;

/** Worn tools: two plain ones joined in the small crafting grid where that is cheaper than a new one (core Upkeep). Enchanted and named ones stay as they are and are kept aside once they are worn. */
final class Mend {
	private Mend() {}
	/** The world whose grid did not join two tools: not tried there again. */ private static Object refused;
	/** Joining would destroy something: a name, or an enchantment that is not a curse. */
	static boolean dear(ItemStack s) {
		if (s.has(DataComponents.CUSTOM_NAME)) return true;
		for (var e : s.getEnchantments().entrySet()) if (!e.getKey().getRegisteredName().endsWith("_curse")) return true;
		return false;
	}
	static double spare(ItemStack s) { return s.isDamageableItem() ? Upkeep.spare(s.getMaxDamage() - s.getDamageValue(), s.getMaxDamage(), dear(s)) : 0; }
	private static List<Upkeep.Tool> tools(Printer.Job j, Predicate<ItemStack> kind) {
		List<Upkeep.Tool> l = new ArrayList<>();
		var bag = j.bag();
		for (int i = 0; i < bag.size(); i++) {
			ItemStack s = bag.get(i);
			if (!s.isEmpty() && s.isDamageableItem() && kind.test(s)) l.add(new Upkeep.Tool(i, Recall.id(s.getItem()), s.getMaxDamage() - s.getDamageValue(), s.getMaxDamage(), dear(s)));
		}
		return l;
	}
	/**
	 * Before a new tool is made or fetched: joins worn ones while that is the better deal. True when the bag then holds one of the kind for so many uses, so that no new one is needed now.
	 * fresh: the tool that would be made, null when none can be. seconds: what it takes to have it.
	 */
	static boolean instead(Printer.Job j, Predicate<ItemStack> kind, int wanted, Item fresh, double seconds) {
		if (refused == j.level || j.mc.player.getAbilities().instabuild) return false;
		int uses = fresh == null ? 0 : new ItemStack(fresh).getMaxDamage();
		for (int n = 0; n < 4; n++) {
			Upkeep.Choice c = Upkeep.choose(tools(j, kind), wanted, Mind.meter.seconds("join tools", "", 1, 3), uses, seconds, j.supply.free() < 2);
			if (c.what() == Upkeep.Do.USE) return n > 0;
			if (c.what() != Upkeep.Do.JOIN) return false;
			j.say("mend", c.pair().a().id() + ": " + c.why());
			Mind.Run run = Mind.begin("join tools", "", j.age);
			boolean ok = join(j, c.pair());
			run.end(ok, ok ? 1 : 0, 0, j.age);
			if (!ok) return false;
		}
		return false;
	}
	/** Both into the small grid, the one that comes out into the bag. What the grid does not take goes back when the bag shuts. */
	private static boolean join(Printer.Job j, Upkeep.Pair p) {
		Item it = j.bag().get(p.a().at()).getItem();
		int had = j.count(it);
		if (!j.openBag("two worn tools into one")) return false;
		var m = j.mc.player.inventoryMenu;
		try {
			if (!m.getCarried().isEmpty()) return false;
			for (int s = 1; s <= 4; s++) if (!m.getSlot(s).getItem().isEmpty()) return false;
			int cell = 1;
			for (int at : new int[]{p.a().at(), p.b().at()}) {
				int from = Printer.Job.place(at);
				if (!m.getSlot(from).getItem().is(it) || dear(m.getSlot(from).getItem())) return false;
				j.bagClick(from, 0, ContainerInput.PICKUP);
				j.bagClick(cell++, 0, ContainerInput.PICKUP);
				if (!m.getCarried().isEmpty()) { j.bagClick(from, 0, ContainerInput.PICKUP); return false; }
			}
			// no result, or not a better tool: this server does not join them
			if (!j.until(() -> m.getSlot(0).getItem().is(it), 20) || left(m.getSlot(0).getItem()) <= Math.max(p.a().left(), p.b().left())) { refused = j.level; j.say("mend", "the grid does not join them here"); return false; }
			j.bagClick(0, 0, ContainerInput.QUICK_MOVE);
		} finally { if (!j.dead) j.closeBag(); }
		return j.until(() -> j.count(it) == had - 1, 20);
	}
	private static int left(ItemStack s) { return s.getMaxDamage() - s.getDamageValue(); }
}
