package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * Slot inventory of a container block entity (chest, barrel, hopper, dropper, dispenser, shulker box).
 * Items stack to their own maximum (64 for most, 16 for pearls/snowballs/eggs/signs/buckets, 1 for tools).
 * Changes notify the world so comparators next to the container re-read it.
 */
public final class SimContainer {
	final String[] ids;
	final int[] counts;
	Runnable onChange = () -> {};

	public SimContainer(int size) { ids = new String[size]; counts = new int[size]; }

	public int size() { return ids.length; }
	public String id(int slot) { return ids[slot]; }
	public int count(int slot) { return counts[slot]; }
	public boolean isEmpty() { for (int c : counts) if (c > 0) return false; return true; }
	public boolean isFull() {
		for (int i = 0; i < ids.length; i++) if (counts[i] == 0 || counts[i] < maxStack(ids[i])) return false;
		return true;
	}

	/** Adds items, filling matching stacks then empty slots; returns how many did not fit. */
	public int add(String id, int n) {
		id = norm(id);
		int max = maxStack(id);
		for (int i = 0; i < ids.length && n > 0; i++) if (counts[i] > 0 && ids[i].equals(id) && counts[i] < max) {
			int k = Math.min(n, max - counts[i]); counts[i] += k; n -= k;
		}
		for (int i = 0; i < ids.length && n > 0; i++) if (counts[i] == 0) {
			int k = Math.min(n, max); ids[i] = id; counts[i] = k; n -= k;
		}
		onChange.run();
		return n;
	}

	/** Inserts one item the way HopperBlockEntity.tryMoveInItem does (first slot that takes it). */
	boolean insertOne(String id) {
		id = norm(id);
		int max = maxStack(id);
		for (int i = 0; i < ids.length; i++) {
			if (counts[i] == 0) { ids[i] = id; counts[i] = 1; onChange.run(); return true; }
			if (ids[i].equals(id) && counts[i] < max) { counts[i]++; onChange.run(); return true; }
		}
		return false;
	}

	/** Would one more of this go in? */
	boolean fits(String id) {
		id = norm(id);
		for (int i = 0; i < ids.length; i++) if (counts[i] == 0 || ids[i].equals(id) && counts[i] < maxStack(id)) return true;
		return false;
	}

	/** Sets one slot. */
	public void put(int slot, String id, int count) { ids[slot] = count > 0 ? norm(id) : null; counts[slot] = Math.max(0, count); onChange.run(); }

	/** Removes one item from a slot; returns its id or null. */
	String removeOne(int slot) {
		if (counts[slot] == 0) return null;
		String id = ids[slot];
		if (--counts[slot] == 0) ids[slot] = null;
		onChange.run();
		return id;
	}

	/** Puts an item back into a slot after a failed move (no change event). */
	void restoreOne(int slot, String id) { if (counts[slot] == 0) ids[slot] = id; counts[slot]++; }

	public void clear() { Arrays.fill(ids, null); Arrays.fill(counts, 0); onChange.run(); }

	public int total() { int t = 0; for (int c : counts) t += c; return t; }

	public Map<String, Integer> asMap() {
		TreeMap<String, Integer> m = new TreeMap<>();
		for (int i = 0; i < ids.length; i++) if (counts[i] > 0) m.merge(ids[i], counts[i], Integer::sum);
		return Collections.unmodifiableMap(m);
	}

	/** The same for a container in several parts (a double chest). */
	static int signal(java.util.List<SimContainer> parts) {
		if (parts.size() == 1) return parts.getFirst().signal();
		float f = 0; int size = 0; boolean any = false;
		for (SimContainer c : parts) { size += c.size(); for (int i = 0; i < c.size(); i++) if (c.counts[i] > 0) { f += c.counts[i] / (float) Math.min(64, maxStack(c.ids[i])); any = true; } }
		return any ? (int) Math.floor(f / size * 14.0F) + 1 : 0;
	}

	/** Comparator signal: floor(14 * fullness) + 1 when anything is inside (AbstractContainerMenu.getRedstoneSignalFromContainer). */
	public int signal() {
		float f = 0; boolean any = false;
		for (int i = 0; i < ids.length; i++) if (counts[i] > 0) { f += counts[i] / (float) Math.min(64, maxStack(ids[i])); any = true; }
		if (!any) return 0;
		f /= ids.length;
		return (int) Math.floor(f * 14.0F) + 1;
	}

	static String norm(String id) { return id.contains(":") ? id : "minecraft:" + id; }

	private static final Set<String> STACK16 = Set.of("ender_pearl", "snowball", "egg", "bucket", "honey_bottle", "armor_stand", "written_book");
	private static final Set<String> STACK1 = Set.of("water_bucket", "lava_bucket", "milk_bucket", "potion", "totem_of_undying", "shield",
			"bow", "crossbow", "trident", "elytra", "saddle", "minecart", "hopper_minecart", "chest_minecart", "tnt_minecart", "furnace_minecart", "shears", "flint_and_steel",
			"splash_potion", "lingering_potion", "powder_snow_bucket", "cake", "brush", "fishing_rod", "bundle", "mushroom_stew", "beetroot_soup", "rabbit_stew", "suspicious_stew");

	public static int maxStack(String id) {
		if (id == null) return 64;
		String s = id.startsWith("minecraft:") ? id.substring(10) : id;
		if (STACK16.contains(s) || s.endsWith("_sign") || s.endsWith("_banner")) return 16;
		if (STACK1.contains(s) || s.endsWith("_sword") || s.endsWith("_pickaxe") || s.endsWith("_axe") || s.endsWith("_shovel") || s.endsWith("_hoe")
				|| s.endsWith("_helmet") || s.endsWith("_chestplate") || s.endsWith("_leggings") || s.endsWith("_boots") || s.endsWith("shulker_box") || s.endsWith("_boat") || s.endsWith("_raft") || s.endsWith("_bed") || s.startsWith("music_disc_")) return 1;
		return 64;
	}
}
