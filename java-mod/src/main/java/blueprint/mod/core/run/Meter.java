package blueprint.mod.core.run;

import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * Measures what every skill really takes: seconds per piece, how often it works, what it costs. Kept over sessions, newer runs count more.
 * skill: "mine", "craft", "walk", "place", "buy"... about: what of it ("minecraft:raw_iron", "iron_pickaxe:stone"). An estimate falls back from skill+about to the skill alone.
 */
public final class Meter {
	/** Older runs fade: each new run counts this much of what is known. */
	static final double NEW = .15;
	public static final class Stat { public int runs; public double seconds, perPiece, worked, cost, spread; public long last; }
	/** perPiece: seconds. worked: 0 to 1. sure: 0 to 1, how far the numbers may be trusted (runs and how much they differ). */
	public record Guess(double perPiece, double worked, double cost, int runs, double sure) {
		/** Seconds for n pieces, with the tries that will fail counted in. */
		public double seconds(double n) { return perPiece * n / Math.max(.05, worked); }
	}
	private final Path file; private final Map<String, Stat> all = new TreeMap<>(); private boolean dirty;
	private static final class Saved { int version = 1; Map<String, Stat> skills = new TreeMap<>(); }
	/** file: null keeps it in memory only. */
	public Meter(Path file) { this.file = file; Saved s = file == null ? null : Disk.read(file, Saved.class); if (s != null && s.skills != null) s.skills.forEach((k, v) -> { if (k != null && v != null) all.put(k, v); }); }
	private static String key(String skill, String about) { return about == null || about.isEmpty() ? skill : skill + "|" + about; }
	/** One finished run. pieces: how many came of it (0 when it failed). seconds: all the time it took, waiting and walking included. */
	public synchronized void add(String skill, String about, boolean ok, double pieces, double seconds, double cost, long at) {
		if (!(seconds >= 0) || !(pieces >= 0) || Double.isInfinite(seconds) || Double.isInfinite(pieces)) return;
		for (String k : new LinkedHashSet<>(List.of(key(skill, about), skill))) {
			Stat s = all.computeIfAbsent(k, q -> new Stat()); double w = Math.max(NEW, 1.0 / (s.runs + 1)); s.runs++; s.last = at; s.seconds += seconds;
			s.worked += w * ((ok ? 1 : 0) - s.worked);
			if (pieces > 0) { double per = seconds / pieces, d = per - s.perPiece; if (s.perPiece == 0) { s.perPiece = per; s.cost = cost / pieces; } else { s.perPiece += w * d; s.spread += w * (Math.abs(d) - s.spread); s.cost += w * (cost / pieces - s.cost); } }
		}
		dirty = true;
	}
	/** Null when neither this nor the skill as a whole was ever measured to give anything. */
	public synchronized Guess guess(String skill, String about) {
		Stat s = all.get(key(skill, about)); double less = 1; if (s == null || s.perPiece <= 0) { s = all.get(skill); less = .3; } if (s == null || s.perPiece <= 0) return null;
		return new Guess(s.perPiece, s.worked, s.cost, s.runs, less * s.runs / (s.runs + 4.0) / (1 + s.spread / s.perPiece));
	}
	/** The measured seconds for n, or the given estimate, mixed by how sure the measurement is. */
	public double seconds(String skill, String about, double n, double estimate) { Guess g = guess(skill, about); if (g == null) return estimate; double m = g.seconds(n); return Double.isFinite(estimate) ? g.sure * m + (1 - g.sure) * estimate : m; }
	public synchronized Map<String, Stat> all() { return new TreeMap<>(all); }
	public synchronized void save() throws IOException { if (file == null || !dirty) return; Saved s = new Saved(); s.skills.putAll(all); Disk.write(file, Disk.GSON.toJson(s)); dirty = false; }
}
