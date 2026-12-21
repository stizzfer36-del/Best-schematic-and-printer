package blueprint.mod;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The numbers the miner works with, read from mining-plan.json in the mod. Missing numbers keep the values below. */
record MinePlan(int level, int between, int length, boolean joined, double perHour, String from, int followTicks) {
	MinePlan(int level, int between, int length, boolean joined, double perHour, String from) { this(level, between, length, joined, perHour, from, 800); }
	/** First results of the lab on 12,736 chunks: the yield is the same from -59 to -50, but there is hardly any lava from -53 up. Its height is for diamond and redstone: for other ores without a lab plan, Miner takes the height from Game.level. */
	static final MinePlan FIRST = new MinePlan(-53, 5, 48, true, 0, "built-in numbers");
	/** The same plan at another tunnel height. */
	MinePlan at(int y, String why) { return new MinePlan(y, between, length, joined, perHour, why, followTicks); }
	private static JsonObject file;
	static JsonObject file() {
		if (file != null) return file; try (InputStream in = MinePlan.class.getResourceAsStream("/mining-plan.json")) { file = in == null ? new JsonObject() : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject(); }
		catch (IOException | RuntimeException e) { BlueprintMod.LOG.warn("mining-plan.json", e); file = new JsonObject(); } return file;
	}
	private static int num(JsonObject o, String k, int d) { return o.has(k) ? o.get(k).getAsInt() : d; }
	/** The plan for this ore and kind of pickaxe (iron, diamond, ...): "ore/tool", else "ore", else the numbers above. */
	static MinePlan of(Ore ore, String tool) {
		JsonObject all = file().has("plans") && file().get("plans").isJsonObject() ? file().getAsJsonObject("plans") : new JsonObject(); JsonObject o = null; for (String k : new String[]{ore.key() + "/" + tool, ore.key()}) if (o == null && all.has(k)) o = all.getAsJsonObject(k); if (o == null) return FIRST;
		return new MinePlan(num(o, "level", FIRST.level), num(o, "between", FIRST.between), num(o, "length", FIRST.length), !o.has("joined") || o.get("joined").getAsBoolean(), o.has("perHour") ? o.get("perHour").getAsDouble() : 0, "lab", num(o, "followTicks", 800));
	}
}
