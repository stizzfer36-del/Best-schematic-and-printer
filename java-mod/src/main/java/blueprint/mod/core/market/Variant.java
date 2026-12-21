package blueprint.mod.core.market;

import com.google.gson.*;
import java.util.*;

/**
 * Which kind of a thing a stack is: a plain one, a worn or enchanted one, or something a server or player made of it. Each has a short key that stays the same from day to day,
 * so that "Magic Gunpowder" never counts as gunpowder. The key of a plain thing is its id; of all others the id with the differences behind it: "minecraft:diamond_sword [sharpness 5, worn 1/4]".
 */
public final class Variant {
	/** ENCHANTED: also potions with a brew. CUSTOM: another name, note, look, content or data of its own. */
	public enum Kind { PLAIN, WORN, ENCHANTED, CUSTOM }
	/** marks: enchantments and brews, "sharpness 5". wear: the part of its life that is used up, 0 to 1. parts: whatever else is not as on a new one, by name, with its value as text. */
	public record Thing(String id, Collection<String> marks, double wear, Map<String, String> parts) {}
	/** One offer as it was written down. key: see key(Thing), of what is certain. own: the game's name for it, null in older records. name: what is written on it. data: hash of the server's own data on it, or null. note: it has a line that the others of its page do not have. */
	public record Row(String id, String key, String own, String name, String data, boolean note) {}
	private static final String CUSTOM = "custom ", WORN = "worn ";
	/** Fewer offers than this do not show what is usual on a server. */
	private static final int FEW = 4;
	private Variant() {}

	public static String key(Thing t) {
		List<String> l = new ArrayList<>(new TreeSet<>(t.marks()));
		if (t.wear() > 0) l.add(WORN + Math.clamp((int) Math.ceil(t.wear() * 4), 1, 4) + "/4");
		if (!t.parts().isEmpty()) l.add(CUSTOM + hash(new TreeMap<>(t.parts()).toString()));
		return l.isEmpty() ? t.id() : t.id() + " [" + String.join(", ", l) + "]";
	}
	/** Read from the key, so that it needs no place of its own in a record. */
	public static Kind kind(String key) {
		List<String> l = marks(key);
		if (l.isEmpty()) return Kind.PLAIN;
		if (l.stream().anyMatch(x -> x.startsWith(CUSTOM))) return Kind.CUSTOM;
		return l.stream().allMatch(x -> x.startsWith(WORN)) ? Kind.WORN : Kind.ENCHANTED;
	}
	private static List<String> marks(String key) {
		int from = key.indexOf(" [");
		return from < 0 || !key.endsWith("]") ? List.of() : List.of(key.substring(from + 2, key.length() - 1).split(", "));
	}
	/** The same thing with one more difference that makes it a custom one. */
	static String custom(String key, String why) {
		List<String> l = new ArrayList<>(marks(key));
		String had = l.stream().filter(x -> x.startsWith(CUSTOM)).findFirst().orElse("");
		l.remove(had);
		l.add(CUSTOM + hash(had + why));
		int from = key.indexOf(" [");
		return (from < 0 ? key : key.substring(0, from)) + " [" + String.join(", ", l) + "]";
	}
	/** Eight letters for a long text. Numbers that only tell one piece from the next (UUIDs, times, places in memory) are left out: two alike have the same. */
	public static String hash(String text) {
		String s = text.replaceAll("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", "#").replaceAll("@[0-9a-f]+\\b", "#").replaceAll("-?\\d{5,}", "#");
		return String.format(Locale.ROOT, "%08x", s.hashCode());
	}

	/**
	 * The key of every offer on the saved pages of this server; whoever takes numbers from the pages goes by it. Offers from before variants were written down keep the key they had, but worn, filled and dyed ones
	 * are no plain ones, and neither are those with another name, as soon as a later offer of the same thing told what the game calls it.
	 */
	public static Map<JsonObject, String> keys(List<JsonObject> scans, String server) {
		Map<JsonObject, Row> rows = new IdentityHashMap<>();
		Map<JsonObject, String> kinds = new IdentityHashMap<>();
		Map<String, House> houses = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		for (JsonObject c : scans) {
			if (!text(c, "server").equals(server) || !c.has("items")) continue;
			String kind = text(c, "kind");
			List<JsonObject> page = new ArrayList<>();
			List<List<String>> lore = new ArrayList<>();
			for (JsonElement e : c.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject();
				List<String> l = new ArrayList<>();
				if (o.has("lore")) o.getAsJsonArray("lore").forEach(x -> l.add(x.getAsString()));
				page.add(o);
				lore.add(l);
			}
			boolean[] notes = notes(lore);
			House h = houses.computeIfAbsent(kind, k -> new House());
			for (int i = 0; i < page.size(); i++) {
				JsonObject o = page.get(i);
				String id = text(o, "item"), extra = text(o, "extra");
				boolean told = o.has("variant") && o.has("own");
				String key = told ? text(o, "variant") : extra.isEmpty() ? id : id + " [" + extra + "]", odd = told ? "" : Resale.variant(text(o, "components"));
				Row r = new Row(id, odd.isEmpty() ? key : custom(key, odd), told ? text(o, "own") : null, text(o, "name"), o.has("data") ? text(o, "data") : null, notes[i]);
				if (told) names.put(kind + "|" + id, r.own());
				h.see(r);
				rows.put(o, r);
				kinds.put(o, kind);
			}
		}
		Map<JsonObject, String> m = new IdentityHashMap<>();
		rows.forEach((o, r) -> {
			String own = r.own() != null || r.name().isEmpty() ? r.own() : names.get(kinds.get(o) + "|" + r.id());
			m.put(o, houses.get(kinds.get(o)).key(new Row(r.id(), r.key(), own, r.name(), r.data(), r.note())));
		});
		return m;
	}
	private static String text(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }

	/** Which offers of one page have a line of a kind that hardly any other has: "Soulbound" on one of forty. The seller's name can stand on most of them; when many have such lines they say nothing. */
	public static boolean[] notes(List<List<String>> page) {
		boolean[] r = new boolean[page.size()];
		if (page.size() < FEW) return r;
		Map<String, Integer> n = new HashMap<>();
		for (List<String> l : page) l.stream().map(Variant::head).distinct().forEach(h -> n.merge(h, 1, Integer::sum));
		int rare = Math.max(1, page.size() / 10), noted = 0;
		for (int i = 0; i < r.length; i++) {
			r[i] = page.get(i).stream().map(Variant::head).anyMatch(h -> !h.isEmpty() && n.get(h) <= rare);
			if (r[i]) noted++;
		}
		return noted * 10 <= r.length * 3 ? r : new boolean[r.length];
	}
	/** What kind of line it is: "Seller: Bob" and "Seller: Ann" are the same, "Listed by Bob" and "Listed by Ann" too. */
	private static String head(String line) {
		String s = line.replaceAll("§.", "").toLowerCase(Locale.ROOT).strip();
		int c = s.indexOf(':');
		if (c > 0) return s.substring(0, c).replaceAll("\\d+", "0");
		String[] w = s.split("\\s+");
		return (w.length > 1 ? w[0] + " ..." : s).replaceAll("[\\d.,]+", "0");
	}

	/**
	 * What a server does to everything it shows. Many put data of their own on each offer, some write each name in their own way: that does not make gunpowder another thing.
	 * What stands on some only does. With too few offers to tell, data alone changes nothing, but another name does.
	 */
	public static final class House {
		private int rows, data, without;
		private final Set<String> ids = new HashSet<>();
		private final Map<String, Integer> ways = new HashMap<>();
		private final Map<String, Map<String, Integer>> called = new HashMap<>();
		public void see(Row r) {
			if (r.own() == null) return;
			rows++;
			ids.add(r.id());
			if (r.data() != null) data++;
			String way = way(r);
			if (way == null) without++; else ways.merge(way, 1, Integer::sum);
			called.computeIfAbsent(r.id(), k -> new HashMap<>()).merge(bare(r.name()), 1, Integer::sum);
		}
		/** The key with everything counted in. Older records have only what they say themselves. */
		public String key(Row r) {
			if (r.own() == null) return r.key();
			String k = r.key();
			if (renamed(r)) k = custom(k, "name " + bare(r.name()));
			if (r.note()) k = custom(k, "note");
			if (r.data() != null && rows >= FEW && data * 2 <= rows) k = custom(k, "data " + r.data());
			return k;
		}
		private boolean renamed(Row r) {
			String way = way(r);
			if ("#".equals(way)) return false;
			if (rows < FEW || ids.size() < 3) return true;
			if (without * 2 > rows) { // names in another language: only one that is unlike the others of its kind is another thing
				Map<String, Integer> m = called.getOrDefault(r.id(), Map.of());
				return m.getOrDefault(bare(r.name()), 0) < Collections.max(m.values());
			}
			return way == null || ways.getOrDefault(way, 0) * 2 <= rows;
		}
		/** The name with # in place of the game's own: "[shop] #"; null when that is not in it. */
		private static String way(Row r) {
			String own = bare(r.own()), name = bare(r.name());
			return name.equals(own) ? "#" : own.isEmpty() || !name.contains(own) ? null : name.replace(own, "#");
		}
		/** Without colours, signs and how many there are of it. */
		private static String bare(String s) {
			return s.replaceAll("§.", "").toLowerCase(Locale.ROOT).replaceAll("(?<![\\p{L}\\d])(\\d+\\s?x|x\\s?\\d+)(?![\\p{L}\\d])", " ").replaceAll("[^\\p{L}\\d]+", " ").strip();
		}
	}
}
