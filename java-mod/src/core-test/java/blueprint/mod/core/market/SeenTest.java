package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

public final class SeenTest {
	static final long H = 3_600_000L, T = 1_800_000_000_000L;
	static JsonObject scan(long t, String kind, String title, int page, int pages, JsonObject... items) {
		JsonObject o = new JsonObject();
		o.addProperty("t", t);
		o.addProperty("server", "s");
		o.addProperty("kind", kind);
		o.addProperty("title", title);
		if (page > 0) { o.addProperty("page", page); o.addProperty("pages", pages); }
		JsonArray a = new JsonArray();
		for (JsonObject i : items) a.add(i);
		o.add("items", a);
		return o;
	}
	static JsonObject thing(String who, int count, double price, long left) {
		JsonObject o = new JsonObject();
		o.addProperty("item", "x");
		o.addProperty("extra", "");
		o.addProperty("count", count);
		o.addProperty("price", price);
		o.addProperty("each", false);
		if (!who.isEmpty()) o.addProperty("who", who);
		if (left > 0) o.addProperty("left", left);
		return o;
	}
	/** With all that is written down now; and as it was before variants. */
	static JsonObject told(String name, String variant) {
		JsonObject o = thing("bob", 64, 640, 5 * 86_400 + 1);
		o.addProperty("name", name);
		o.addProperty("variant", variant);
		o.addProperty("own", "X");
		if (variant.contains("sharpness")) o.addProperty("extra", "sharpness 5");
		return o;
	}
	static JsonObject old(String name, String components) {
		JsonObject o = thing("bob", 64, 640, 5 * 86_400 + 1);
		o.addProperty("name", name);
		o.addProperty("components", components);
		return o;
	}
	static JsonObject order(String who, double price, double done, double wanted) {
		JsonObject o = thing(who, 1, price, 0);
		o.addProperty("done", done);
		o.addProperty("wanted", wanted);
		return o;
	}
	static JsonObject ah(long t, JsonObject... items) { return scan(t, "auction", "Auctions 1/1", 1, 1, items); }
	static Traces traces(JsonObject... s) { return Traces.of(List.of(s), "s", "me", List.of()); }
	static Seen seen(long now, JsonObject... s) { Seen x = new Seen(); x.clock = () -> now; x.learn(traces(s)); return x; }

	public static void main(String[] a) throws Exception {
		// orders: what was filled between two looks
		Traces t = traces(scan(T, "orders", "Orders", 0, 0, order("bob", 10, 100, 1000), order("me", 10, 0, 500)), scan(T + 2 * H, "orders", "Orders", 0, 0, order("bob", 10, 612, 1000), order("me", 10, 400, 500)));
		same(1, t.sales.size(), "the player's own order is no demand of others");
		same(512, t.sales.getFirst().n(), "filled in between");
		near(1, t.sales.getFirst().sure(), 0, "sure");
		t = traces(scan(T, "orders", "Orders", 0, 0, order("bob", 10, 100, 1000), order("bob", 10, 5, 1000)), scan(T + H, "orders", "Orders", 0, 0, order("bob", 10, 500, 1000)));
		same(0, t.sales.size(), "two that look alike, then one: nobody can say which");
		t = traces(scan(T, "orders", "Orders", 0, 0, order("bob", 10, 900, 1000)), scan(T + H, "orders", "Orders", 0, 0, order("bob", 10, 50, 1000)));
		same(0, t.sales.size() + t.watched.size(), "a new order of the same kind");

		// listings that went
		long day = 86_400;
		t = traces(ah(T, thing("bob", 64, 640, day + 60), thing("al", 64, 640, day + 60)), ah(T + H, thing("al", 64, 640, day - 3540)));
		same(1, t.sales.size(), "bob's is gone");
		near(Traces.GONE, t.sales.getFirst().sure(), 1e-9, "only in part");
		near((day + 60) / 3600.0, t.stands, 1e-9, "how long one stands");
		same(0, traces(ah(T, thing("bob", 64, 640, 1800), thing("al", 64, 640, 1800)), ah(T + H, thing("al", 64, 640, 60))).sales.size(), "it ran out");
		t = traces(ah(T, thing("bob", 64, 640, 0), thing("al", 64, 640, 0)), ah(T + H, thing("al", 64, 640, 0)));
		same(0, t.sales.size() + t.watched.size(), "no time told and nobody knows how old it was: nothing is learned, not even that nothing was sold");
		t = traces(ah(T, thing("al", 64, 640, 0)), ah(T + H, thing("al", 64, 640, 0), thing("bob", 64, 640, 0)), ah(T + 2 * H, thing("al", 64, 640, 0)));
		same(1, t.sales.size(), "it was new, so it cannot have run out");
		same(0, traces(ah(T, thing("al", 64, 640, 0)), ah(T + H, thing("al", 64, 640, 0), thing("bob", 64, 640, 0)), ah(T + 30 * H, thing("al", 64, 640, 0))).sales.size(), "it was new, but that is long ago");
		same(0, traces(ah(T, thing("bob", 64, 640, 5 * day + 1)), ah(T + H, thing("bob", 64, 600, 5 * day + 1))).sales.size(), "put up again at another price");
		same(0, traces(ah(T, thing("me", 64, 640, 5 * day + 1)), ah(T + H, thing("al", 64, 640, 5 * day + 1))).sales.size(), "his own stands in the book");
		var both = List.of(ah(T, thing("bob", 64, 640, 5 * day + 1), thing("al", 64, 640, 5 * day + 1)), ah(T + H, thing("al", 64, 640, 5 * day + 1)));
		same(0, Traces.of(both, "s", "me", List.of(new Ledger.Entry(T + H / 2, Ledger.Kind.BUY, "x", 64, -640, "", "", 0, ""))).sales.size(), "he bought it himself");
		same(0, Traces.of(both, "other", "me", List.of()).sales.size(), "another server");

		// only plain ones: nothing custom, worn or enchanted says anything about the plain thing
		for (JsonObject odd : List.of(told("Magic X", "x"), told("X", "x [custom 12345678]"), told("X", "x [worn 2/4]"), told("X", "x [sharpness 5]"), old("X", "{minecraft:damage=>12}"), old("Magic X", "{}"))) {
			JsonObject plain = told("X", "x"), asked = odd.deepCopy(), more = odd.deepCopy();
			String what = odd.get("name") + " " + odd.get("variant") + " " + odd.get("components");
			same("x", Variant.keys(List.of(ah(T, plain, odd)), "s").get(plain), what);
			that(Variant.kind(Variant.keys(List.of(ah(T, plain, odd)), "s").get(odd)) != Variant.Kind.PLAIN, what);
			t = traces(ah(T, plain, odd), ah(T + H, told("X", "x")));
			same(0, t.sales.size(), "it went, but is no sale of a plain one: " + what);
			for (JsonObject o : List.of(asked, more)) { o.addProperty("wanted", 1000); o.addProperty("done", o == more ? 600 : 100); }
			same(0, traces(scan(T, "orders", "Orders", 0, 0, plain, asked), scan(T + H, "orders", "Orders", 0, 0, plain, more)).sales.size(), "nor is an order for it: " + what);
		}
		JsonObject before = old("X", "{minecraft:custom_name=>X}");
		same("x", Variant.keys(List.of(ah(T, before), ah(T + H, told("X", "x"))), "s").get(before), "an older record of a plain one stays plain");
		same("x", Variant.keys(List.of(ah(T, old("Magic X", "{}"))), "s").values().iterator().next(), "with nothing later to go by too");
		same(0, traces(scan(T, "auction", "Auctions", 0, 0, thing("bob", 64, 640, 5 * day + 1)), scan(T + H, "auction", "Auctions", 0, 0, thing("al", 64, 640, 5 * day + 1))).sales.size(), "not every page was seen");
		// the same listing on two lists
		JsonObject bob = thing("bob", 64, 640, 5 * day + 1), al = thing("al", 64, 640, 5 * day + 1);
		same(1, traces(ah(T, bob, al), scan(T + 1000, "auction", "Search: x 1/1", 1, 1, bob, al), ah(T + H, al), scan(T + H + 1000, "auction", "Search: x 1/1", 1, 1, al)).sales.size(), "counted once");
		t = traces(ah(T, bob, al), ah(T + H, thing("al", 64, 640, 5 * day + 1)), ah(T + H + 1, al));
		same(1, t.sales.size(), "");
		JsonObject dear = thing("bob", 64, 1280, 5 * day + 1);
		near(Traces.GONE / 4, traces(ah(T, dear, al, thing("cy", 64, 640, 5 * day + 1)), ah(T + H, al)).sales.stream().filter(s -> s.each() == 20).findFirst().orElseThrow().sure(), 1e-9, "twice the usual price: likely taken down");

		// what follows from it
		Seen none = new Seen();
		that(Double.isNaN(none.perHour("x")) && Double.isNaN(none.chance("x", 10, 64, 6)) && Double.isNaN(none.stands()), "nothing seen, nothing said");
		JsonObject[] busy = {scan(T, "orders", "Orders", 0, 0, order("bob", 10, 0, 100_000)), scan(T + 4 * H, "orders", "Orders", 0, 0, order("bob", 10, 6400, 100_000))};
		Seen s = seen(T + 4 * H, busy);
		near(1600, s.perHour("x"), 250, "6400 in four hours");
		that(s.chance("x", 10, 64, 6) > .9, "one stack goes: " + s.chance("x", 10, 64, 6));
		that(s.chance("x", 10, 64, 6) <= .95, "never sure");
		that(s.chance("x", 10, 64_000, 6) < .2, "a thousand stacks do not");
		that(s.chance("x", 20, 3200, 6) < s.chance("x", 12, 3200, 6) && s.chance("x", 12, 3200, 6) < s.chance("x", 10, 3200, 6), "the dearer, the less likely");
		that(s.chance("x", 10, 6400, 1) < s.chance("x", 10, 6400, 8), "the longer, the likelier");
		that(Double.isNaN(s.perHour("y")), "nothing about others");
		Seen quiet = seen(T + 10 * H, ah(T, al), ah(T + 10 * H, al));
		near(0, quiet.perHour("x"), 1e-9, "nothing was sold in ten hours");
		that(quiet.chance("x", 10, 64, 6) < .25, "so it is not likely now: " + quiet.chance("x", 10, 64, 6));
		Seen brief = seen(T + 60_000, scan(T, "orders", "Orders", 0, 0, order("bob", 10, 0, 1000)), scan(T + 60_000, "orders", "Orders", 0, 0, order("bob", 10, 640, 1000)));
		that(Double.isNaN(brief.perHour("x")), "one minute says nothing");
		double fresh = s.perHour("x");
		s.clock = () -> T + 28 * 24 * H;
		that(s.perHour("x") < fresh || Double.isNaN(s.perHour("x")), "old things count less");
		s.clock = () -> T + 4 * H;

		// learned again from the same pages: nothing doubles; older things stay when the pages are gone
		s.learn(traces(busy));
		near(fresh, s.perHour("x"), 1e-9, "the same pages twice");
		s.learn(traces(ah(T + 5 * H, al)));
		near(fresh, s.perHour("x"), 1e-9, "what the lost pages said stays");
		s.learn(Traces.of(List.of(), "s", "me", List.of()));
		near(fresh, s.perHour("x"), 1e-9, "no pages at all");

		// the file
		Path d = Files.createTempDirectory("seen"), f = d.resolve("demand.json");
		s.save(f);
		Seen back = Seen.load(f);
		back.clock = s.clock;
		near(fresh, back.perHour("x"), 1e-9, "read back");
		near(s.stands(), back.stands(), 1e-9, "");
		Files.delete(f);
		back.save(f);
		that(!Files.exists(f), "nothing new, nothing written");
		Files.writeString(f, "{\"sales\":[null,{\"item\":\"x\"},{}]}");
		that(Double.isNaN(Seen.load(f).perHour("x")), "missing fields");
		Files.writeString(f, "{");
		that(Double.isNaN(Seen.load(f).perHour("x")) && Double.isNaN(Seen.load(null).perHour("x")), "a broken file, no file");

		// the player's own listings
		Ledger book = new Ledger(null);
		Seen mine = new Seen();
		mine.clock = () -> T + 100 * H;
		mine.own(book);
		that(Double.isNaN(mine.chance("x", 10, 64, 6)), "no listings");
		for (int i = 0; i < 4; i++) {
			long at = T + i * 5 * H;
			book.add(at, Ledger.Kind.LIST, "x", -64, 0, "", "market", 0, "listed for 640");
			that(Listings.book(book, new Listings.Sale(Listings.open(book.all(), at).getFirst(), 640), "it says so", "market", at + H), "");
		}
		book.add(T + 20 * H, Ledger.Kind.SELL, "y", -64, 640, "", "", 0, "/sell");
		mine.own(book);
		that(mine.chance("x", 10, 64, 6) > .7, "four of four sold: " + mine.chance("x", 10, 64, 6));
		that(mine.chance("x", 15, 64, 6) < .1, "but not at this price");
		near(4 * 64 / 4.5, mine.perHour("x"), 3, "one stack an hour while they stood");
		that(Double.isNaN(mine.perHour("y")), "the server's shop is no buyer");
		for (int i = 0; i < 4; i++) book.add(T + (30 + i) * H, Ledger.Kind.LIST, "z", -64, 0, "", "market", 0, "listed for 640");
		mine.own(book);
		that(mine.chance("z", 10, 64, 6) < .2, "four that nobody wants: " + mine.chance("z", 10, 64, 6));
		near(0, mine.perHour("z"), 0, "");

		near(1 - Math.pow(.5, 1), Seen.atLeast(1, 1, 1, 1), 1e-9, "geometric");
		near(Seen.atLeast(2000, 300, 1, 6.5), Seen.atLeast(2001, 300, 1, 6.5), .1, "both ways agree");
		done(SeenTest.class);
	}
}
