package blueprint.mod.core.plan;

import blueprint.mod.core.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** What each marked chest held when it was last open, remembered for one world. Somebody may have been there since, so this says where to look first and never that something is missing. */
public final class StoreBook {
	public static final class Chest { public Map<String, Integer> items = new TreeMap<>(); public long at; }
	private static final class Saved { int version = 1; Map<String, Chest> chests = new TreeMap<>(); }
	private final Path file;
	private final Map<Cell, Chest> all = new TreeMap<>();
	public StoreBook(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s != null && s.chests != null) s.chests.forEach((k, v) -> {
			try { if (v != null && v.items != null) all.put(Cell.of(k), v); } catch (RuntimeException e) { /* not a place */ }
		});
	}
	/** Returns whether it was any different from before. */
	public synchronized boolean saw(Cell at, Map<String, Integer> items, long now) {
		Chest c = new Chest(), was = all.get(at);
		items.forEach((i, n) -> { if (n > 0) c.items.put(i, n); });
		c.at = now;
		all.put(at, c);
		boolean other = was == null || !was.items.equals(c.items);
		if (other) save();
		return other;
	}
	/** Something was being moved when it was cut off: what is known of it says where to look, but it has to be looked at again. */
	public synchronized void doubt(Cell at) { Chest c = all.get(at); if (c != null && c.at != 0) { c.at = 0; save(); } }
	public synchronized void gone(Cell at) { if (all.remove(at) != null) save(); }
	/** Null when it was never open. */
	public synchronized Map<String, Integer> in(Cell at) { Chest c = all.get(at); return c == null ? null : Map.copyOf(c.items); }
	public synchronized long at(Cell at) { Chest c = all.get(at); return c == null ? 0 : c.at; }
	/** All of these chests together. */
	public synchronized Map<String, Integer> total(Collection<Cell> which) {
		Map<String, Integer> m = new TreeMap<>();
		for (Cell c : new LinkedHashSet<>(which)) if (all.containsKey(c)) all.get(c).items.forEach((i, n) -> m.merge(i, n, Integer::sum));
		return m;
	}
	private void save() {
		if (file == null) return;
		Saved s = new Saved();
		all.forEach((k, v) -> s.chests.put(k.toString(), v));
		try { Disk.write(file, Disk.GSON.toJson(s)); } catch (IOException e) { /* the next visit writes it */ }
	}
}
