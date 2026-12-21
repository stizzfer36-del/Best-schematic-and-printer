package blueprint.mod.core.market;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.market.Variant.*;
import java.util.*;

public final class VariantTest {
	static final String G = "minecraft:gunpowder", S = "minecraft:diamond_sword";
	static String key(String id, List<String> marks, double wear, Map<String, String> parts) { return Variant.key(new Thing(id, marks, wear, parts)); }
	static Row row(String id, String own, String name, String data) { return new Row("minecraft:" + id, "minecraft:" + id, own, name, data, false); }
	static House house(Row... r) { House h = new House(); for (Row x : r) h.see(x); return h; }
	static Kind kind(House h, Row r) { return Variant.kind(h.key(r)); }
	public static void main(String[] a) {
		same(G, key(G, List.of(), 0, Map.of()), "a plain one is its id"); same(Kind.PLAIN, Variant.kind(G), "");
		same(S + " [sharpness 5]", key(S, List.of("sharpness 5"), 0, Map.of()), "as older records have it"); same(Kind.ENCHANTED, Variant.kind(S + " [sharpness 5]"), "");
		same(key(S, List.of("looting 3", "sharpness 5"), 0, Map.of()), key(S, List.of("sharpness 5", "looting 3"), 0, Map.of()), "in any order");
		same(S + " [worn 1/4]", key(S, List.of(), .001, Map.of()), "used once"); same(S + " [worn 4/4]", key(S, List.of(), 1, Map.of()), "nearly gone"); same(Kind.WORN, Variant.kind(S + " [worn 3/4]"), "");
		same(Kind.ENCHANTED, Variant.kind(key(S, List.of("sharpness 5"), .5, Map.of())), "worn and enchanted");
		String box = key("minecraft:shulker_box", List.of(), 0, Map.of("container", "[64 cobblestone]")); same(Kind.CUSTOM, Variant.kind(box), "a filled box");
		that(!box.equals(key("minecraft:shulker_box", List.of(), 0, Map.of("container", "[64 diamond]"))), "filled with something else");
		same(Kind.CUSTOM, Variant.kind(key(S, List.of("sharpness 5"), .5, Map.of("custom model data", "7"))), "a look of its own counts most");
		same(Variant.hash("{id:\"0b5c9f3e-1111-2222-3333-444455556666\",t:1734812345678,k:\"sam\"}"), Variant.hash("{id:\"ffffffff-1111-2222-3333-444455550000\",t:1734899999999,k:\"sam\"}"), "numbers of one piece");
		same(Variant.hash("Contents@1a2b3c"), Variant.hash("Contents@99"), "places in memory"); that(!Variant.hash("level 1").equals(Variant.hash("level 2")), "small numbers count"); same(8, Variant.hash("").length(), "");
		// few offers: another name is another thing, data alone is not
		House few = house(row("gunpowder", "Gunpowder", "Gunpowder", "aa"));
		same(Kind.PLAIN, kind(few, row("gunpowder", "Gunpowder", "Gunpowder", "aa")), "data on the only one says nothing"); same(Kind.CUSTOM, kind(few, row("gunpowder", "Gunpowder", "Magic Gunpowder", null)), "");
		same(Kind.PLAIN, kind(few, row("gunpowder", "Gunpowder", "§a64x §lGUNPOWDER", null)), "colours and the amount are no name"); same(Kind.PLAIN, kind(few, new Row(G, G, null, "Magic", null, false)), "an older record stays as it was");
		same(S + " [sharpness 5]", few.key(new Row(S, S + " [sharpness 5]", null, "x", null, false)), "with its old key");
		// a server that puts data on all, and one that does not
		Row[] all = {row("bone", "Bone", "Bone", "a"), row("dirt", "Dirt", "Dirt", "b"), row("sand", "Sand", "Sand", "c"), row("sand", "Sand", "Sand", "d")};
		same(Kind.PLAIN, kind(house(all), all[0]), "everything has it"); all[1] = row("dirt", "Dirt", "Dirt", null); all[2] = row("sand", "Sand", "Sand", null); all[3] = all[2];
		same(Kind.CUSTOM, kind(house(all), all[0]), "only this one has it"); same(Kind.PLAIN, kind(house(all), all[1]), "");
		// names in the server's own way
		House shop = house(row("bone", "Bone", "[Shop] Bone", null), row("dirt", "Dirt", "[Shop] Dirt", null), row("sand", "Sand", "[Shop] Sand", null), row("dirt", "Dirt", "Compressed Dirt", null));
		same(Kind.PLAIN, kind(shop, row("bone", "Bone", "[Shop] Bone", null)), "all are written so"); same(Kind.CUSTOM, kind(shop, row("dirt", "Dirt", "Compressed Dirt", null)), "");
		House foreign = house(row("bone", "Bone", "Knochen", null), row("dirt", "Dirt", "Erde", null), row("sand", "Sand", "Sand", null), row("dirt", "Dirt", "Erde", null), row("dirt", "Dirt", "Zaubererde", null));
		same(Kind.PLAIN, kind(foreign, row("dirt", "Dirt", "Erde", null)), "another language"); same(Kind.CUSTOM, kind(foreign, row("dirt", "Dirt", "Zaubererde", null)), "unlike the others");
		same(Kind.CUSTOM, kind(house(row("dirt", "Dirt", "Magic Dirt", null), row("dirt", "Dirt", "Magic Dirt", null), row("dirt", "Dirt", "Magic Dirt", null), row("dirt", "Dirt", "Magic Dirt", null)), row("dirt", "Dirt", "Magic Dirt", null)), "a page full of one custom thing is no house style");
		String two = house(all).key(new Row(S, S + " [sharpness 5]", "Diamond Sword", "Doom", "z", false)); same(Kind.CUSTOM, Variant.kind(two), ""); that(two.startsWith(S + " [sharpness 5, custom ") && two.indexOf("custom") == two.lastIndexOf("custom"), "one word for all of it: " + two);
		// lines
		List<List<String>> page = new ArrayList<>(); for (int i = 0; i < 9; i++) page.add(List.of("Price: $" + i, "Seller: P" + i)); page.add(List.of("Price: $5", "Seller: Sam", "Soulbound"));
		boolean[] n = Variant.notes(page); that(n[9] && !n[0], "Soulbound on one of ten"); same(Kind.CUSTOM, kind(few, new Row(G, G, "Gunpowder", "Gunpowder", null, true)), "");
		for (int i = 0; i < 9; i++) page.set(i, List.of("$" + i, "Player" + (char) ('a' + i))); that(!Variant.notes(page)[0] && !Variant.notes(page)[9], "bare names stand on all"); that(!Variant.notes(page.subList(8, 10))[1], "two offers show nothing");
		done(VariantTest.class);
	}
}
