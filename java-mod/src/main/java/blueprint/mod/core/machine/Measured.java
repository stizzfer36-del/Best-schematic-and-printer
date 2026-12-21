package blueprint.mod.core.machine;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** What every finished farm was measured to give, kept with the world it stands in. */
public final class Measured {
	/** at: when. item: what most of the output is. used, room: items in the storage that was looked into and what fits in all. */
	public static final class Entry { public long at; public String farm = "", verdict = "", text = "", item = ""; public double perHour, expected, used, room; public int seconds;
		/** Money for the material of one more, by the prices seen then; 0: not known. */ public double cost; }
	private static final class Saved { int version = 1; Map<String, Entry> farms = new TreeMap<>(); }
	private final Path file; private final Saved all;
	/** file: null keeps it in memory only. */
	public Measured(Path file) { this.file = file; Saved s = file == null ? null : Disk.read(file, Saved.class); all = s == null || s.farms == null ? new Saved() : s; all.farms.values().removeIf(e -> e == null || e.farm == null || e.text == null || e.item == null); }
	public synchronized void put(Entry e) throws IOException { all.farms.put(e.farm, e); if (file != null) Disk.write(file, Disk.GSON.toJson(all)); }
	public synchronized Entry get(String farm) { return all.farms.get(farm); }
	public synchronized List<Entry> all() { return List.copyOf(all.farms.values()); }
}
