package blueprint.mod;

import blueprint.mod.core.market.Demand;
import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.market.Seen;
import blueprint.mod.core.market.Traces;
import blueprint.mod.core.market.Variant;
import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Writes down the auction and order pages the player opens, nothing else. It only reads the screen that is already there:
 * it has no click, command or packet in it and does not know the Printer.
 */
public final class Market {
	/** Switched on by hand for places that are not DonutSMP. */
	public static boolean everywhere;
	public static int pages;
	static Path dir;
	private static String asked = "", last = "", seen = ""; private static long askedAt; private static int still;
	private static final Pattern AUCTION = Pattern.compile("(?i)\\b(auctions?|auction house|ah)\\b"), ORDERS = Pattern.compile("(?i)\\borders?\\b");
	private static final String NUM = "\\$?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kmbt])?(?![a-z0-9])";
	private static final Pattern PRICE = Pattern.compile("(?i)\\b(?:price|cost|buy ?now|worth|pays?|reward)\\b[^0-9$]{0,12}" + NUM), DOLLAR = Pattern.compile("(?i)\\$\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kmbt])?(?![a-z0-9])"),
		EACH = Pattern.compile("(?i)\\b(each|per item|per unit|/ ?ea|apiece)\\b"), WHO = Pattern.compile("(?i)\\b(?:seller|sold by|listed by|buyer|ordered by|owner|by)\\b\\s*:?\\s*([A-Za-z0-9_.]{2,20})"),
		DONE = Pattern.compile("(?i)([0-9][0-9,.]*\\s*[kmbt]?)\\s*/\\s*([0-9][0-9,.]*\\s*[kmbt]?)\\s*(?:delivered|filled|items?)?"), PAGE = Pattern.compile("(?i)(?:page\\s*)?(\\d+)\\s*(?:/|of)\\s*(\\d+)|page\\s*(\\d+)"),
		LEFT = Pattern.compile("(?i)(?:expires?|time left|ends?|remaining)[^0-9]{0,12}((?:\\d+\\s*[dhms][a-z]*\\s*)+)"), UNIT = Pattern.compile("(?i)(\\d+)\\s*([dhms])");

	static void register(Path folder) {
		dir = folder;
		Mind.demand = new Demand() {
			@Override public double perHour(String id) { return seen().perHour(id); }
			@Override public double chance(String id, double each, int amount, double hours) { return seen().chance(id, each, amount, hours); }
			@Override public double stands() { return seen().stands(); }
		};
		// what the player typed names the page when the title does not; only listened to
		ClientSendMessageEvents.COMMAND.register(c -> { String k = c.trim().toLowerCase(Locale.ROOT).split("\\s+")[0]; if (k.equals("ah") || k.startsWith("auction")) { asked = "auction"; askedAt = System.currentTimeMillis(); } else if (k.equals("order") || k.equals("orders")) { asked = "orders"; askedAt = System.currentTimeMillis(); } else asked = ""; });
	}
	static String kind(String title) { return ORDERS.matcher(title).find() ? "orders" : AUCTION.matcher(title).find() ? "auction" : System.currentTimeMillis() - askedAt < 5000 ? asked : ""; }
	static double num(String n, String unit) { double v = Double.parseDouble(n.replace(",", "")); return unit == null ? v : v * switch (Character.toLowerCase(unit.charAt(0))) { case 'k' -> 1e3; case 'm' -> 1e6; case 'b' -> 1e9; default -> 1e12; }; }

	/** Once per game tick. A page is written when it has stood unchanged for five ticks, and once only. */
	static void tick(Minecraft mc) {
		if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> s)) { last = seen = ""; return; }
		var here = BlueprintMod.permission.here(); String server = here == null ? "unknown" : here.id(); if (!everywhere && !server.contains("donutsmp")) return;
		String title = s.getTitle().getString(), kind = kind(title); if (kind.isEmpty()) return; if (kind.equals(asked)) askedAt = System.currentTimeMillis();
		try {
			JsonArray items = new JsonArray(); for (Slot q : s.getMenu().slots) if (q.container != mc.player.getInventory() && !q.getItem().isEmpty()) { JsonObject o = read(q.getItem()); if (o != null) { o.addProperty("slot", q.index); items.add(o); } }
			String now = title + items; if (!now.equals(last)) { last = now; still = 0; return; } if (++still < 5 || items.isEmpty() || now.equals(seen)) return; seen = now;
			JsonObject scan = new JsonObject(); scan.addProperty("t", System.currentTimeMillis()); scan.addProperty("server", server); scan.addProperty("kind", kind); scan.addProperty("title", title);
			Matcher p = PAGE.matcher(title); if (p.find()) { scan.addProperty("page", Integer.parseInt(p.group(1) != null ? p.group(1) : p.group(3))); if (p.group(2) != null) scan.addProperty("pages", Integer.parseInt(p.group(2))); }
			scan.add("items", items); Files.createDirectories(dir); Files.writeString(dir.resolve("pages.jsonl"), scan + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); pages++;
		} catch (IOException | RuntimeException e) { seen = last; BlueprintMod.LOG.warn("market page not saved", e); }
	}
	/** One listing, or null for buttons and fillers, which show no price. */
	static JsonObject read(ItemStack s) {
		var lore = s.get(DataComponents.LORE); if (lore == null) return null; List<String> lines = lore.lines().stream().map(c -> c.getString().trim()).filter(l -> !l.isEmpty()).toList();
		Double price = null; boolean each = false; for (Pattern w : List.of(PRICE, DOLLAR)) for (String l : lines) { Matcher m = w.matcher(l); if (price == null && m.find()) { price = num(m.group(1), m.group(2)); each = EACH.matcher(l).find(); } }
		if (price == null) return null;
		JsonObject o = new JsonObject(); o.addProperty("item", BuiltInRegistries.ITEM.getKey(s.getItem()).toString()); o.addProperty("name", s.getHoverName().getString()); o.addProperty("count", s.getCount()); o.addProperty("price", price); o.addProperty("each", each);
		SortedSet<String> extra = new TreeSet<>(); for (var t : List.of(DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS)) { ItemEnchantments e = s.get(t); if (e != null) for (var k : e.entrySet()) extra.add(k.getKey().getRegisteredName().replace("minecraft:", "") + " " + k.getIntValue()); }
		var potion = s.get(DataComponents.POTION_CONTENTS); if (potion != null) potion.potion().ifPresent(h -> extra.add(h.getRegisteredName().replace("minecraft:", ""))); o.addProperty("extra", String.join(", ", extra)); variant(s, extra, o);
		for (String l : lines) {
			Matcher m = WHO.matcher(l); if (!o.has("who") && m.find()) o.addProperty("who", m.group(1));
			m = DONE.matcher(l); if (!o.has("wanted") && m.find()) { o.addProperty("done", amount(m.group(1))); o.addProperty("wanted", amount(m.group(2))); }
			m = LEFT.matcher(l); if (!o.has("left") && m.find()) { long sec = 0; Matcher u = UNIT.matcher(m.group(1)); while (u.find()) sec += Long.parseLong(u.group(1)) * switch (Character.toLowerCase(u.group(2).charAt(0))) { case 'd' -> 86400; case 'h' -> 3600; case 'm' -> 60; default -> 1; }; o.addProperty("left", sec); }
		}
		JsonArray raw = new JsonArray(); lines.forEach(raw::add); o.add("lore", raw); String data = s.getComponentsPatch().forget(t -> t == DataComponents.LORE).toString(); o.addProperty("components", data.length() > 2000 ? data.substring(0, 2000) : data); return o;
	}
	/** What sets it apart from a plain new one. Whether its name and the server's data on it do is told later, from all pages: some servers mark everything they show. */
	private static void variant(ItemStack s, Collection<String> marks, JsonObject o) {
		ItemStack plain = new ItemStack(s.getItem());
		Map<String, String> parts = ShopHands.parts(s, plain);
		if (!marks.isEmpty()) parts.remove("potion_contents"); // the brew is among the marks
		double wear = s.isDamaged() ? s.getDamageValue() / (double) Math.max(1, s.getMaxDamage()) : 0;
		o.addProperty("variant", Variant.key(new Variant.Thing(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), marks, wear, parts)));
		o.addProperty("own", plain.getHoverName().getString());
		var data = s.get(DataComponents.CUSTOM_DATA);
		if (data != null) o.addProperty("data", Variant.hash(data.toString()));
	}
	private static double amount(String s) { s = s.replaceAll("\\s", ""); char c = s.charAt(s.length() - 1); return Character.isLetter(c) ? num(s.substring(0, s.length() - 1), "" + c) : num(s, null); }
	/** What others buy in this world, from the saved pages and the book. */
	private static final Mind.Local<Seen> bought = new Mind.Local<>("demand.json", Seen::load, Seen::save);
	private static Seen seen() {
		var here = BlueprintMod.permission.here();
		if (here != null) past(here.id()); // read again beside the game when that is due
		Seen s = bought.get();
		s.own(Mind.ledger);
		return s;
	}
	private static volatile Map<String, blueprint.mod.core.market.Past> past = Map.of(); private static volatile String pastOf = "", reading = ""; private static volatile long pastAt;
	/** The pages and the book as they were when they were last gone through; only that thread asks. */
	private static volatile String readAs = "";
	/** The pages seen are being gone through beside the game. */
	static boolean reading() { return !reading.isEmpty(); }
	/** What the saved pages of this server say about each thing, as last worked out. Asks for a newer look when it is older than two minutes; that is done beside the game, for the file can be large, and only when something was added. */
	static Map<String, blueprint.mod.core.market.Past> past(String server) {
		if (reading.isEmpty() && (!pastOf.equals(server) || System.currentTimeMillis() - pastAt > 120_000) && dir != null) {
			reading = server; Seen into = bought.get(); List<Ledger.Entry> book = Mind.ledger.all(); var mc = Minecraft.getInstance(); String me = mc.player == null ? "" : mc.player.getName().getString(); Thread t = new Thread(() -> {
				try { String as = server + "|" + size() + "|" + book.size(); if (as.equals(readAs) && pastOf.equals(server)) { pastAt = System.currentTimeMillis(); return; } readAs = ""; List<JsonObject> all = load(); Map<String, blueprint.mod.core.market.Past> m = MarketStats.of(all, server).past(); past = m; pastOf = server; pastAt = System.currentTimeMillis(); try { into.learn(Traces.of(all, server, me, book)); } catch (RuntimeException e) { BlueprintMod.LOG.warn("demand not learned", e); } readAs = as; }
				catch (IOException | RuntimeException e) { BlueprintMod.LOG.warn("market pages", e); past = Map.of(); pastOf = server; pastAt = System.currentTimeMillis(); } finally { reading = ""; }
			}, "blueprint-market"); t.setDaemon(true); t.start();
		}
		return pastOf.equals(server) ? past : Map.of();
	}
	/** How large the file with the pages is: it only grows. 0: there is none. */
	static long size() { try { Path f = dir.resolve("pages.jsonl"); return Files.exists(f) ? Files.size(f) : 0; } catch (IOException e) { return -1; } }
	static List<JsonObject> load() throws IOException {
		Path f = dir.resolve("pages.jsonl"); List<JsonObject> l = new ArrayList<>(); if (!Files.exists(f)) return l;
		try (var lines = Files.lines(f)) { lines.forEach(x -> { try { l.add(JsonParser.parseString(x).getAsJsonObject()); } catch (RuntimeException e) { BlueprintMod.LOG.warn("a broken market line was skipped"); } }); } return l;
	}
}
