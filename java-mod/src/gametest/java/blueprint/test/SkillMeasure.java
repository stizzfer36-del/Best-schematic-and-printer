package blueprint.test;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** What a skill did, read from the server's world. Used in the client test (SkillTest) and on the test server (SkillServer). All calls on the server thread. */
final class SkillMeasure {
	final ServerLevel level; final BlockPos o; private final JsonArray watch; int clock; private final Map<String, int[]> seen = new HashMap<>(); private final Map<String, Boolean> was = new HashMap<>();
	SkillMeasure(ServerLevel level, BlockPos o, JsonObject skill) { this.level = level; this.o = o; watch = skill.has("watch") ? skill.getAsJsonArray("watch") : new JsonArray(); }
	private BlockPos at(JsonElement a) { JsonArray l = a.getAsJsonArray(); return o.offset(l.get(0).getAsInt(), l.get(1).getAsInt(), l.get(2).getAsInt()); }
	/** {x,y,z} is a place in the fixture. */
	static String put(String c, BlockPos o) { var m = java.util.regex.Pattern.compile("\\{(-?[\\d.]+),(-?[\\d.]+),(-?[\\d.]+)\\}").matcher(c); return m.replaceAll(r -> { StringBuilder b = new StringBuilder(); int[] k = {o.getX(), o.getY(), o.getZ()}; for (int i = 0; i < 3; i++) { String v = r.group(i + 1); b.append(i == 0 ? "" : " ").append(v.contains(".") ? String.valueOf(k[i] + Double.parseDouble(v)) : String.valueOf(k[i] + Integer.parseInt(v))); } return b.toString(); }); }
	private int entities(JsonObject q) {
		JsonArray b = q.getAsJsonArray("box"); AABB box = new AABB(o.getX() + b.get(0).getAsDouble(), o.getY() + b.get(1).getAsDouble(), o.getZ() + b.get(2).getAsDouble(), o.getX() + b.get(3).getAsDouble(), o.getY() + b.get(4).getAsDouble(), o.getZ() + b.get(5).getAsDouble()); String k = q.get("entity").getAsString(); int n = 0;
		for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, box)) { if (!BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals(k)) continue; if (q.has("item")) { if (e instanceof net.minecraft.world.entity.item.ItemEntity i && BuiltInRegistries.ITEM.getKey(i.getItem().getItem()).getPath().equals(q.get("item").getAsString())) n += i.getItem().getCount(); } else n++; } return n;
	}
	/** One tick later: counts how often a thing started to be true, and when first. */
	void tick() {
		clock++; for (JsonElement e : watch) { JsonObject q = e.getAsJsonObject(); String id = q.get("id").getAsString(); boolean now = q.has("entity") ? entities(q) > 0 : ModTest.matches(level.getBlockState(at(q.get("block"))), q.get("is").getAsString(), q.has("exact")); if (now && !was.getOrDefault(id, false)) { int[] v = seen.computeIfAbsent(id, k -> new int[]{0, clock}); v[0]++; } was.put(id, now); }
	}
	/** Moves a lever with the game's own code, so that everything round the block it sits on hears of it. */
	String pull(JsonElement place) { BlockPos p = at(place); BlockState s = level.getBlockState(p); if (!(s.getBlock() instanceof net.minecraft.world.level.block.LeverBlock b)) return "NO lever at " + place; b.pull(s, level, p, null); return ""; }
	/** The measured value in words; starts with "NO " when it is not what it should be. */
	String test(JsonObject q) {
		if (q.has("pull")) return pull(q.get("pull"));
		if (q.has("any")) { String r = "NO "; for (JsonElement e : q.getAsJsonArray("any")) { String one = test(e.getAsJsonObject()); if (!one.startsWith("NO ")) return one; r += "[" + one + "] "; } return r; } // which of them comes first is chance
		String what; int v; int min = q.has("min") ? q.get("min").getAsInt() : 1, max = q.has("max") ? q.get("max").getAsInt() : Integer.MAX_VALUE;
		if (q.has("watch")) { int[] c = seen.getOrDefault(q.get("watch").getAsString(), new int[]{0, -1}); v = c[0]; what = q.get("watch").getAsString() + " " + v + " times, first at tick " + c[1]; if (q.has("after") && c[1] < q.get("after").getAsInt()) return "NO " + what; }
		else if (q.has("entity")) { v = entities(q); what = v + " x " + (q.has("item") ? q.get("item") : q.get("entity")).getAsString() + " in the box"; }
		else if (q.has("in")) { String k = q.get("item").getAsString(); v = 0; if (level.getBlockEntity(at(q.get("in"))) instanceof Container c) for (int i = 0; i < c.getContainerSize(); i++) if (k.equals("*") ? !c.getItem(i).isEmpty() : BuiltInRegistries.ITEM.getKey(c.getItem(i).getItem()).getPath().equals(k)) v += c.getItem(i).getCount(); what = v + " x " + k + " in the container at " + q.get("in"); }
		else { BlockState b = level.getBlockState(at(q.get("block"))); boolean ok = ModTest.matches(b, q.get("is").getAsString(), q.has("exact")); return (ok ? "" : "NO ") + q.get("block") + (ok ? " is " + q.get("is").getAsString() : " should be " + q.get("is").getAsString() + ", is " + b); }
		return (v >= min && v <= max ? "" : "NO ") + what;
	}
}
