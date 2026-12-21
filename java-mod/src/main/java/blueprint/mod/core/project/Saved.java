package blueprint.mod.core.project;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** The task queue of one world and dimension as a file. Fields may be missing: older files load too. */
public final class Saved {
	public static final class Entry {
		public String kind = "", item = "", ore = "", a = "", b = "", origin = "";
		public int amount = 1, priority = 1, reps = 1, goal;
		public Spot spot;
		/** The jobs: of a project, or the one job of a task that is waiting for its furnace. */
		public Project project;
		boolean mend() {
			if (kind == null || kind.isEmpty()) return false;
			if (item == null) item = "";
			if (ore == null) ore = "";
			if (a == null) a = "";
			if (b == null) b = "";
			if (origin == null) origin = "";
			amount = Math.clamp(amount, 1, 4096);
			priority = Math.clamp(priority, 0, 2);
			reps = Math.clamp(reps, 1, 99);
			if (spot != null) spot.mend();
			if (project == null) return true;
			if (!project.mend()) return false;
			project.resume();
			return true;
		}
	}
	public int version = 1;
	public List<Entry> queue = new ArrayList<>();
	public String home = "", speed = "", night = "";
	public int radius, free, depth = -999, gap, tools;
	/** A file from before has no such line, and then it is on as for a new queue. */
	public boolean tryOut = true;
	/** Off unless the player switched it on. keep: the items the player wants to have always, and how many. */
	public boolean restock;
	public Map<String, Integer> keep = new LinkedHashMap<>();
	/** Its own tables and furnaces are taken along when a build is finished. */
	public boolean takeStations;

	public void write(Path file) throws IOException { Disk.write(file, Disk.GSON.toJson(this)); }
	/** Never null. What cannot be used is left out; lost says how many entries that were. */
	public static Saved read(Path file) {
		Saved s = Disk.read(file, Saved.class);
		if (s == null) return new Saved();
		if (s.queue == null) s.queue = new ArrayList<>();
		if (s.home == null) s.home = "";
		if (s.speed == null) s.speed = "";
		if (s.night == null) s.night = "";
		if (s.keep == null) s.keep = new LinkedHashMap<>();
		s.keep.values().removeIf(n -> n == null || n < 1);
		s.keep.replaceAll((k, n) -> Math.min(n, 4096));
		int had = s.queue.size();
		s.queue.removeIf(e -> e == null || !e.mend());
		s.lost = had - s.queue.size();
		return s;
	}
	public transient int lost;
}
