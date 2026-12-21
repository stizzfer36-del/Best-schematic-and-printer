package blueprint.mod.core.machine.sim;


import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Inventory of a container minecart (hopper minecart 5 slots, chest minecart 27). Moves follow
 * HopperBlockEntity.addItem: slots are tried in order, an empty slot takes the whole stack, a matching stack is
 * topped up to its maximum. Stack sizes come from {@link SimContainer#maxStack}.
 */
public final class CartInventory {
	final String[] ids;
	final int[] counts;

	public CartInventory(int size) { ids = new String[size]; counts = new int[size]; }

	public int size() { return ids.length; }
	public String id(int slot) { return ids[slot]; }
	public int count(int slot) { return counts[slot]; }
	public boolean isEmpty() { for (int c : counts) if (c > 0) return false; return true; }
	public int total() { int t = 0; for (int c : counts) t += c; return t; }

	public boolean isFull() {
		for (int i = 0; i < ids.length; i++) if (counts[i] == 0 || counts[i] < SimContainer.maxStack(ids[i])) return false;
		return true;
	}

	static String norm(String id) { return id.contains(":") ? id : "minecraft:" + id; }

	/** HopperBlockEntity.addItem(container, stack): slot order, whole stack into an empty slot. Returns what is left. */
	public int add(String id, int n) {
		id = norm(id);
		int max = SimContainer.maxStack(id);
		for (int i = 0; i < ids.length && n > 0; i++) {
			if (counts[i] == 0) { int k = Math.min(n, max); ids[i] = id; counts[i] = k; n -= k; }
			else if (ids[i].equals(id) && counts[i] < max) { int k = Math.min(n, max - counts[i]); counts[i] += k; n -= k; }
		}
		return n;
	}

	/** Removes one item from the first non-empty slot whose item {@code accept} takes; returns its id or null. */
	String takeOne(java.util.function.Predicate<String> accept) {
		for (int i = 0; i < ids.length; i++) {
			if (counts[i] == 0 || !accept.test(ids[i])) continue;
			String id = ids[i];
			if (--counts[i] == 0) ids[i] = null;
			return id;
		}
		return null;
	}

	public void clear() { Arrays.fill(ids, null); Arrays.fill(counts, 0); }

	public Map<String, Integer> asMap() {
		TreeMap<String, Integer> m = new TreeMap<>();
		for (int i = 0; i < ids.length; i++) if (counts[i] > 0) m.merge(ids[i], counts[i], Integer::sum);
		return Collections.unmodifiableMap(m);
	}

	/** AbstractContainerMenu.getRedstoneSignalFromContainer: floor(14 * fullness) + 1 when not empty. */
	public int signal() {
		float f = 0; boolean any = false;
		for (int i = 0; i < ids.length; i++) if (counts[i] > 0) { f += counts[i] / (float) Math.min(64, SimContainer.maxStack(ids[i])); any = true; }
		if (!any) return 0;
		f /= ids.length;
		return (int) Math.floor(f * 14.0F) + 1;
	}
}
