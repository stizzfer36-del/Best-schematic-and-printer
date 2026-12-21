package blueprint.mod.core.market;

import blueprint.mod.core.Disk;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * One book for everything that was earned, spent, made and used up. It only grows: a line is never changed, a mistake gets a line of its own.
 * Money: positive comes in, negative goes out. n: positive pieces came, negative went.
 */
public final class Ledger {
	public enum Kind { BUY, SELL, LIST, ORDER, CANCEL, FEE, GATHER, CRAFT, SMELT, USE, LOSS, BALANCE, NOTE }
	/** id: of the action that caused it, so that the same thing is never booked twice; may be empty. job: the project it was for. seconds: time it took, everything counted. */
	public record Entry(long at, Kind kind, String item, int n, double money, String id, String job, double seconds, String note) {}
	private final Path file; private final List<Entry> all = new ArrayList<>(); private final Set<String> ids = new HashSet<>(); public String trouble = "";
	/** file: a .jsonl; null keeps it in memory only. */
	public Ledger(Path file) {
		this.file = file; if (file == null) return;
		try { for (JsonObject o : Disk.lines(file)) try { keep(Disk.GSON.fromJson(o, Entry.class)); } catch (RuntimeException e) { trouble = "a line could not be read"; } } catch (IOException e) { trouble = "" + e.getMessage(); }
	}
	private void keep(Entry e) { if (e == null || e.kind == null) return; all.add(e); if (e.id != null && !e.id.isEmpty()) ids.add(e.kind + ":" + e.id); }
	/** False: this id was booked before with this kind, nothing is added. */
	public synchronized boolean add(Entry e) {
		if (e.id != null && !e.id.isEmpty() && ids.contains(e.kind + ":" + e.id)) return false;
		keep(e); if (file != null) try { Disk.append(file, Disk.GSON.toJsonTree(e).getAsJsonObject()); } catch (IOException x) { trouble = "not written: " + x.getMessage(); } return true;
	}
	public boolean add(long at, Kind kind, String item, int n, double money, String id, String job, double seconds, String note) { return add(new Entry(at, kind, item, n, money, id == null ? "" : id, job == null ? "" : job, seconds, note == null ? "" : note)); }
	public synchronized List<Entry> since(long at) { return all.stream().filter(e -> e.at >= at).toList(); }
	public synchronized List<Entry> all() { return List.copyOf(all); }
	public synchronized int size() { return all.size(); }
	/** The balance as the server last said it, or NaN. */
	public synchronized double balance() { for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).kind == Kind.BALANCE) return all.get(i).money; return Double.NaN; }
	/** What must be there now: the balance as it was last said, and all that was booked since. NaN when it was never said. */
	public synchronized double money() { double sum = 0; for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).kind == Kind.BALANCE) return all.get(i).money + sum; else sum += all.get(i).money; return Double.NaN; }
}
