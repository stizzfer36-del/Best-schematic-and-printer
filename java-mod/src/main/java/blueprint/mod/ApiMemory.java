package blueprint.mod;

import blueprint.mod.api.MemoryApi;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.Disk;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Named places of this world (one small file in its folder), the measured skills and the books. */
final class ApiMemory implements MemoryApi {
	private static final class Saved { Map<String, PlaceView> places = new TreeMap<>(); }
	private static Saved saved = new Saved();
	private static Path savedIn;
	private final ApiContext c;
	ApiMemory(ApiContext c) { this.c = c; }

	private static Map<String, PlaceView> known() {
		Path f = Mind.here == null ? null : Mind.here.resolve("places.json");
		if (f != null && !f.equals(savedIn)) {
			savedIn = f;
			Saved s = Disk.read(f, Saved.class);
			saved = s == null ? new Saved() : s;
			if (saved.places == null) saved.places = new TreeMap<>();
			saved.places.values().removeIf(p -> p == null || p.at() == null);
		}
		return saved.places;
	}
	private static void write() { if (savedIn != null) try { Disk.write(savedIn, Disk.GSON.toJson(saved)); } catch (IOException e) { BlueprintMod.LOG.warn("places not saved: {}", e.getMessage()); } }
	private static String name(String s) {
		String n = s == null ? "" : s.trim();
		ApiKit.in(n.length(), 1, 80, "the length of a name");
		return n;
	}

	@Override public void remember(String name, Position at, String note) {
		String n = name(name);
		c.player();
		if (!known().containsKey(n)) ApiKit.in(known().size(), 0, 255, "the number of places already kept");
		String text = note == null ? "" : note.length() > 400 ? note.substring(0, 400) : note;
		known().put(n, new PlaceView(ApiKit.pos(ApiKit.at(at)), c.mc.level.dimension().identifier().toString(), text, System.currentTimeMillis()));
		write();
	}
	@Override public PlaceView place(String name) { c.check(); return known().get(name(name)); }
	@Override public Map<String, PlaceView> places() { c.check(); return Map.copyOf(known()); }
	@Override public void forget(String name) { c.check(); if (known().remove(name(name)) != null) write(); }

	@Override public SkillView skill(String skill, String about) {
		c.check();
		var g = Mind.meter.guess(name(skill), about);
		return g == null ? null : new SkillView(g.perPiece(), g.worked(), g.cost(), g.runs(), g.sure());
	}
	@Override public Map<String, SkillView> skills() { c.check(); return table(); }
	static Map<String, SkillView> table() {
		Map<String, SkillView> m = new TreeMap<>();
		for (String k : Mind.meter.all().keySet()) {
			int i = k.indexOf('|');
			var g = i < 0 ? Mind.meter.guess(k, "") : Mind.meter.guess(k.substring(0, i), k.substring(i + 1));
			if (g != null) m.put(k, new SkillView(g.perPiece(), g.worked(), g.cost(), g.runs(), g.sure()));
		}
		return Collections.unmodifiableMap(m);
	}
	@Override public void measured(String skill, String about, boolean ok, double pieces, double seconds, double cost) {
		c.check();
		ApiKit.in(pieces, 0, 1e9, "pieces");
		ApiKit.in(seconds, 0, 1e7, "seconds");
		ApiKit.in(cost, -1e15, 1e15, "cost");
		String a = about == null ? "" : about.length() > 120 ? about.substring(0, 120) : about;
		Mind.meter.add(c.owner() + ": " + name(skill).replace('|', '/'), a, ok, pieces, seconds, cost, System.currentTimeMillis());
	}
	@Override public double seconds(String skill, String about, double n, double estimate) { c.check(); return Mind.meter.seconds(name(skill), about, ApiKit.in(n, 0, 1e9, "n"), estimate); }
	@Override public BooksView books(long sinceMillis) { c.check(); return books(Mind.ledger, sinceMillis); }
	static BooksView books(blueprint.mod.core.market.Ledger ledger, long since) {
		double in = 0, out = 0;
		int lines = 0;
		Map<String, Integer> n = new TreeMap<>();
		for (var e : ledger.since(since)) {
			lines++;
			if (e.kind() != blueprint.mod.core.market.Ledger.Kind.BALANCE) { if (e.money() > 0) in += e.money(); else out -= e.money(); }
			if (e.n() != 0 && e.item() != null && !e.item().isEmpty()) n.merge(e.item(), e.n(), Integer::sum);
		}
		return new BooksView(lines, in, out, n);
	}
}
