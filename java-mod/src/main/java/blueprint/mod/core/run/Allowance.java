package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * What plugins have used of the limit the player set for a build. A purchase takes its whole cap before it starts, and gives back what it did not cost once that is known:
 * so many small purchases can never add up to more than the limit, also when the game ends in the middle of one.
 */
public final class Allowance {
	private static final class Saved { Map<String, Double> used = new TreeMap<>(); Map<String, Double> seen = new TreeMap<>(); }
	public record Ticket(String build, double cap) {}
	private final Path file;
	private final Saved now;

	/** file: null keeps it in memory only. */
	public Allowance(Path file) {
		this.file = file;
		Saved s = file == null ? null : Disk.read(file, Saved.class);
		if (s == null) s = new Saved();
		if (s.used == null) s.used = new TreeMap<>();
		if (s.seen == null) s.seen = new TreeMap<>();
		now = s;
	}
	/** What is left of the limit, given what the shop itself has booked as spent. When that went down, the player began a new limit. */
	public double left(String build, double limit, double spent) {
		if (spent < now.seen.getOrDefault(build, 0.0) - 1e-6) now.used.remove(build);
		now.seen.put(build, spent);
		double v = limit - spent - used(build);
		return v > 0 ? v : 0;
	}
	public double used(String build) { return now.used.getOrDefault(build, 0.0); }
	/** Written down before anything is spent: when that fails, nothing may be spent. */
	public Ticket take(String build, double cap) throws IOException {
		if (!(cap > 0) || Double.isInfinite(cap)) throw new IllegalArgumentException("a cap above 0 is needed");
		double was = used(build);
		now.used.put(build, was + cap);
		try { save(); } catch (IOException e) { now.used.put(build, was); throw e; }
		return new Ticket(build, cap);
	}
	/** What it really cost; NaN when nobody saw it: then the whole cap stays used. */
	public void settle(Ticket t, double cost) throws IOException {
		if (t == null || Double.isNaN(cost)) return; // no ticket: it belonged to another world's book, where the whole cap stays used
		double back = t.cap - Math.clamp(cost, 0, t.cap);
		if (back <= 0) return;
		now.used.put(t.build, Math.max(0, used(t.build) - back));
		save();
	}
	private void save() throws IOException { if (file != null) Disk.write(file, Disk.GSON.toJson(now)); }
}
