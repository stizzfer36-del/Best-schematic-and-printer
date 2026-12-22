package blueprint.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Blueprint vs bag vs stored-chest accounting, shared by the workflow, storage sizing, shop scanning and economy. */
public final class BlueprintAccounting {
	private BlueprintAccounting() {}

	public static String id(Item i) { return BuiltInRegistries.ITEM.getKey(i).toString(); }
	public static Item item(String id) { return BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id)); }
	public static String name(Item i) { return new ItemStack(i).getHoverName().getString(); }

	/** Materials still needed for the full visible blueprint, by item id. Water is handled as a bucket need separately. */
	public static Map<String, Integer> need(Minecraft mc, Placement p) {
		Map<String, Integer> m = new LinkedHashMap<>();
		if (mc.level == null || p == null) return m;
		p.materials(mc.level).forEach((i, n) -> { if (i != Items.WATER_BUCKET && n > 0) m.merge(id(i), n, Integer::sum); });
		return m;
	}

	public static Map<String, Integer> bag(Minecraft mc) {
		Map<String, Integer> m = new LinkedHashMap<>();
		if (mc.player == null) return m;
		for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (!s.isEmpty()) m.merge(id(s.getItem()), s.getCount(), Integer::sum);
		return m;
	}

	public static Map<String, Integer> deficits(Map<String, Integer> need, Map<String, Integer> bag, Map<String, Integer> stored) {
		Map<String, Integer> m = new LinkedHashMap<>();
		for (var e : need.entrySet()) {
			int have = bag.getOrDefault(e.getKey(), 0) + stored.getOrDefault(e.getKey(), 0);
			int miss = e.getValue() - have; if (miss > 0) m.put(e.getKey(), miss);
		}
		for (String tool : List.of("_hoe", "_shovel")) if (m.containsKey("minecraft:iron" + tool) && (holds(bag, tool) || holds(stored, tool))) m.remove("minecraft:iron" + tool); // any will do
		return m;
	}
	private static boolean holds(Map<String, Integer> l, String tool) { for (var e : l.entrySet()) if (e.getValue() > 0 && e.getKey().endsWith(tool)) return true; return false; }
	/** Does this stack serve for the needed item? For ground that is worked with a tool any hoe or shovel does. */
	static boolean serves(ItemStack s, Item need) { return s.is(need) || need == Items.IRON_HOE && s.is(net.minecraft.tags.ItemTags.HOES) || need == Items.IRON_SHOVEL && s.is(net.minecraft.tags.ItemTags.SHOVELS); }

	/** The same, where an empty bucket that nothing else asks for counts as a water bucket: it is filled at the pool. */
	public static Map<String, Integer> deficitsWithBuckets(Map<String, Integer> need, Map<String, Integer> bag, Map<String, Integer> stored) {
		Map<String, Integer> m = deficits(need, bag, stored); String water = id(Items.WATER_BUCKET), empty = id(Items.BUCKET); Integer miss = m.get(water);
		if (miss == null) return m;
		int spare = Math.max(0, bag.getOrDefault(empty, 0) + stored.getOrDefault(empty, 0) - need.getOrDefault(empty, 0));
		if (miss <= spare) m.remove(water); else m.put(water, miss - spare);
		return m;
	}

	/** What is left over beyond the need and beyond what anybody holds (Mind.reserve): only this may be sold. */
	public static Map<String, Integer> surplus(Map<String, Integer> need, Map<String, Integer> bag, Map<String, Integer> stored) {
		Map<String, Integer> m = new LinkedHashMap<>();
		Map<String, Integer> have = new LinkedHashMap<>(bag);
		stored.forEach((k, v) -> have.merge(k, v, Integer::sum));
		for (var e : have.entrySet()) {
			int extra = e.getValue() - Math.max(need.getOrDefault(e.getKey(), 0), Mind.reserve.byOthers(null, e.getKey()));
			if (extra > 0) m.put(e.getKey(), extra);
		}
		return m;
	}

	public static int stacks(Map<String, Integer> need) {
		int n = 0;
		for (var e : need.entrySet()) {
			Item i = item(e.getKey()); int max = Math.max(1, new ItemStack(i).getMaxStackSize());
			n += (e.getValue() + max - 1) / max;
		}
		return n;
	}

	public static int count(Minecraft mc, Item i) {
		if (mc.player == null) return 0; int n = 0;
		for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (s.is(i)) n += s.getCount();
		return n;
	}
}
