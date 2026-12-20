package blueprint.mod;

import com.google.gson.*;
import java.nio.file.*;

/** Made-up market pages, only to have something to show in a picture. */
public final class LookMarket {
	private static final String[] ITEMS = {"gunpowder", "bone", "sugar_cane", "diamond_sword", "enchanted_golden_apple", "netherite_upgrade_smithing_template", "spawner", "shulker_box", "elytra", "totem_of_undying", "beacon", "obsidian", "hopper", "observer", "sticky_piston", "slime_block", "redstone_block", "emerald_block", "iron_ingot", "gold_ingot", "cooked_beef", "ender_pearl", "firework_rocket", "experience_bottle", "oak_log", "waxed_lightly_weathered_cut_copper_stairs"};
	public static void fill() throws Exception {
		StringBuilder b = new StringBuilder(); String here = BlueprintMod.permission.here().id(); long t = System.currentTimeMillis() - 9_000_000;
		for (int look = 0; look < 3; look++) for (String kind : new String[]{"auction", "orders"}) {
			JsonObject c = new JsonObject(); c.addProperty("t", t + look * 3_000_000L); c.addProperty("server", here); c.addProperty("kind", kind); c.addProperty("title", kind); c.addProperty("page", 1); c.addProperty("pages", 1); JsonArray a = new JsonArray(); int n = 0;
			for (String i : ITEMS) { if (++n % 4 == look) continue; JsonObject o = new JsonObject(); o.addProperty("slot", n); o.addProperty("item", "minecraft:" + i); o.addProperty("name", i); o.addProperty("count", 1 + n % 3); o.addProperty("price", Math.pow(n, 4.2) * (kind.equals("orders") ? 1.1 : 1) * (1 + look * .2 * (n % 3 - 1))); o.addProperty("each", true); o.addProperty("extra", i.endsWith("sword") ? "fire_aspect 2, looting 3, sharpness 5" : ""); o.addProperty("who", "Seller" + n); a.add(o); }
			c.add("items", a); b.append(c).append('\n');
		}
		Files.createDirectories(Market.dir); Files.writeString(Market.dir.resolve("pages.jsonl"), b.toString());
	}
}
