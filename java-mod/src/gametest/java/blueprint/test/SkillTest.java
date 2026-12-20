package blueprint.test;

import blueprint.mod.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Builds each small machine of fixtures/skills.json with the Printer, side by side in one world, then starts it by command and measures what it does. */
final class SkillTest {
	private final ModTest t; private TestSingleplayerContext w; private BlockPos o; private final Map<String, int[]> seen = new HashMap<>(); private final Map<String, Boolean> was = new HashMap<>(); private int clock;
	SkillTest(ModTest t) { this.t = t; }

	void run() throws Exception {
		Set<String> only = new HashSet<>(Arrays.asList(ModTest.env("BP_PART", "").split(","))); only.remove(""); JsonArray all = JsonParser.parseString(Files.readString(t.fixtures.resolve("skills.json"))).getAsJsonArray(), table = new JsonArray(); t.result.add("skills", table); int n = 0;
		try (TestSingleplayerContext world = t.world()) {
			w = world; for (String c : List.of("gamerule random_tick_speed 0", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false")) w.getServer().runCommand(c);
			BlockPos start = t.ctx.computeOnClient(c -> c.player.blockPosition());
			for (JsonElement e : all) {
				JsonObject s = e.getAsJsonObject(); String name = s.get("name").getAsString(); if (!only.isEmpty() && !only.contains(name)) continue; JsonObject row = new JsonObject(); row.addProperty("skill", name); table.add(row);
				try { one(s, name, row, start.offset(n % 4 * 48, 0, n / 4 * 48)); } catch (Throwable x) { row.addProperty("result", "fail"); row.addProperty("ran", "test error: " + x); x.printStackTrace(); if (BlueprintMod.printer.on()) BlueprintMod.printer.stop("test error"); }
				n++; System.out.println("BPSKILL " + row); t.check("skill_" + name, !row.get("result").getAsString().equals("fail"), row);
			}
		}
	}

	private void one(JsonObject s, String name, JsonObject row, BlockPos plot) throws Exception {
		Printer pr = BlueprintMod.printer; String file = "skill-" + name + ".litematic"; Map<BlockPos, String> want = new LinkedHashMap<>();
		t.tp(w, plot); w.getConnection().waitForChunksRender(); w.getServer().runCommand("clear @a"); t.importIt(file, false); o = BlueprintMod.placement.origin; int[] hi = {0, 0, 0};
		for (String l : Files.readAllLines(t.fixtures.resolve("skill-" + name + "-expected.tsv"))) { String[] c = l.split("\t"); int[] p = {Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2])}; for (int i = 0; i < 3; i++) hi[i] = Math.max(hi[i], p[i]); want.put(o.offset(p[0], p[1], p[2]), c[3]); }
		BlockPos home = o.offset(-4, 0, 1); boolean wet = want.values().stream().anyMatch(v -> v.startsWith("water") || v.startsWith("bubble") || v.contains("waterlogged=true"));
		if (wet) { BlockPos pool = home.offset(-4, -1, 0); w.getServer().runCommand("fill " + ModTest.xyz(pool) + " " + ModTest.xyz(pool.offset(1, 0, 1)) + " minecraft:water"); w.getServer().runCommand("give @a minecraft:bucket 4"); }
		t.give(w, 0); w.getServer().runCommand("give @a minecraft:dirt 40"); t.tp(w, home); t.menu(); if (!pr.fast) t.press("Speed"); if (!BlueprintMod.permission.allowed()) t.press("I've confirmed"); t.press("Start Printer"); long began = System.nanoTime(); clock = 0; seen.clear(); was.clear();
		AABB box = new AABB(o).expandTowards(hi[0], hi[1], hi[2]).inflate(8); int moves = 0, primed = 0;
		for (int i = 0; i < 4800 && pr.on(); i++) {
			t.ctx.waitTick(); int[] v = w.getServer().computeOnServer(x -> { ServerLevel l = w.getConnection().getServerLevel(); int m = 0; for (var p : want.keySet()) { BlockState b = l.getBlockState(p); if (b.is(net.minecraft.world.level.block.Blocks.MOVING_PISTON) || b.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.EXTENDED) && b.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.EXTENDED)) m++; } return new int[]{m, l.getEntitiesOfClass(net.minecraft.world.entity.item.PrimedTnt.class, box).size()}; });
			if (v[0] > 0) moves++; primed = Math.max(primed, v[1]);
		}
		if (pr.on()) { t.ctx.getInput().pressKey(BlueprintMod.stopKey); t.ctx.waitTicks(3); } t.ctx.waitTicks(20); double sec = Math.round((System.nanoTime() - began) / 1e8) / 10.0;
		List<String> bad = compare(want, hi); boolean right = bad.isEmpty(); t.look(); t.ctx.takeScreenshot("skill-" + name);
		row.addProperty("built", want.size() - bad.stream().filter(x -> !x.startsWith("extra")).count() + "/" + want.size()); row.addProperty("seconds", sec); row.addProperty("printer", pr.status + " " + pr.problems.stream().limit(4).toList()); row.addProperty("ticksWithAPistonOutWhileBuilding", moves); row.addProperty("tntLitWhileBuilding", primed); if (!right) row.addProperty("wrong", bad.stream().limit(12).toList().toString());
		if (s.has("run") && !s.get("run").getAsBoolean()) { // dupers: the owner wants them understood and built, not judged
			t.ctx.waitTicks(100); List<String> later = compare(want, hi); row.addProperty("ran", "built to design, not run (owner's wish)"); if (right && !later.isEmpty()) row.addProperty("wrong", "changed after the build: " + later.stream().limit(6).toList());
			row.addProperty("result", right && later.isEmpty() && primed == 0 && moves == 0 ? "built to design" : "fail"); return;
		}
		if (!right) { row.addProperty("ran", "not run: the build is not right"); row.addProperty("result", "fail"); return; }
		List<String> got = new ArrayList<>(); boolean ok = primed == 0; clock = 0; JsonArray watch = s.has("watch") ? s.getAsJsonArray("watch") : new JsonArray(); if (primed > 0) got.add("TNT was lit while building");
		t.tp(w, home.offset(-14, 0, 0)); // out of the way of what is started now
		for (JsonElement e : s.getAsJsonArray("feed")) {
			if (e.isJsonObject()) { String r = test(e.getAsJsonObject()); ok &= !r.startsWith("NO "); got.add(r); }
			else if (e.getAsJsonPrimitive().isNumber()) for (int i = 0; i < e.getAsInt(); i++) { t.ctx.waitTick(); clock++; sample(watch); }
			else w.getServer().runCommand(put(e.getAsString()));
		}
		row.addProperty("ran", String.join("; ", got)); row.addProperty("result", ok ? "pass" : "fail"); t.ctx.takeScreenshot("skill-" + name + "-ran"); for (String k : List.of("item", "tnt", "minecart", "hopper_minecart", "arrow")) w.getServer().runCommand("kill @e[type=minecraft:" + k + "]");
	}

	private List<String> compare(Map<BlockPos, String> want, int[] hi) {
		List<String> bad = new ArrayList<>(); want.forEach((p, n) -> { BlockState b = t.server(w, p); if (!ModTest.matches(b, n, false)) bad.add(p.subtract(o).toShortString() + " want " + n + " got " + b); });
		for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, 0, -3), o.offset(hi[0] + 3, hi[1] + 3, hi[2] + 3))) if (!want.containsKey(p) && !t.server(w, p).isAir()) bad.add("extra " + p.subtract(o).toShortString() + " " + t.server(w, p)); return bad;
	}
	private BlockPos at(JsonElement a) { JsonArray l = a.getAsJsonArray(); return o.offset(l.get(0).getAsInt(), l.get(1).getAsInt(), l.get(2).getAsInt()); }
	/** {x,y,z} is a place in the fixture. */
	private String put(String c) { var m = java.util.regex.Pattern.compile("\\{(-?[\\d.]+),(-?[\\d.]+),(-?[\\d.]+)\\}").matcher(c); return m.replaceAll(r -> { StringBuilder b = new StringBuilder(); int[] k = {o.getX(), o.getY(), o.getZ()}; for (int i = 0; i < 3; i++) { String v = r.group(i + 1); b.append(i == 0 ? "" : " ").append(v.contains(".") ? String.valueOf(k[i] + Double.parseDouble(v)) : String.valueOf(k[i] + Integer.parseInt(v))); } return b.toString(); }); }
	private int entities(JsonObject q) { return w.getServer().computeOnServer(x -> { JsonArray b = q.getAsJsonArray("box"); AABB box = new AABB(o.getX() + b.get(0).getAsDouble(), o.getY() + b.get(1).getAsDouble(), o.getZ() + b.get(2).getAsDouble(), o.getX() + b.get(3).getAsDouble(), o.getY() + b.get(4).getAsDouble(), o.getZ() + b.get(5).getAsDouble()); String k = q.get("entity").getAsString(); int n = 0;
		for (var e : w.getConnection().getServerLevel().getEntitiesOfClass(net.minecraft.world.entity.Entity.class, box)) { if (!BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals(k)) continue; if (q.has("item")) { if (e instanceof net.minecraft.world.entity.item.ItemEntity i && BuiltInRegistries.ITEM.getKey(i.getItem().getItem()).getPath().equals(q.get("item").getAsString())) n += i.getItem().getCount(); } else n++; } return n; }); }
	/** Counts how often a thing started to be true, and when first. */
	private void sample(JsonArray watch) {
		for (JsonElement e : watch) { JsonObject q = e.getAsJsonObject(); String id = q.get("id").getAsString(); boolean now = q.has("entity") ? entities(q) > 0 : ModTest.matches(t.server(w, at(q.get("block"))), q.get("is").getAsString(), false); if (now && !was.getOrDefault(id, false)) { int[] v = seen.computeIfAbsent(id, k -> new int[]{0, clock}); v[0]++; } was.put(id, now); }
	}
	private String test(JsonObject q) {
		String what; int v; int min = q.has("min") ? q.get("min").getAsInt() : 1, max = q.has("max") ? q.get("max").getAsInt() : Integer.MAX_VALUE;
		if (q.has("watch")) { int[] c = seen.getOrDefault(q.get("watch").getAsString(), new int[]{0, -1}); v = c[0]; what = q.get("watch").getAsString() + " " + v + " times, first after " + c[1] + " ticks"; if (q.has("after") && c[1] < q.get("after").getAsInt()) return "NO " + what; }
		else if (q.has("entity")) { v = entities(q); what = v + " x " + (q.has("item") ? q.get("item") : q.get("entity")).getAsString() + " in the box"; }
		else if (q.has("in")) { String k = q.get("item").getAsString(); v = w.getServer().computeOnServer(x -> { int n = 0; if (w.getConnection().getServerLevel().getBlockEntity(at(q.get("in"))) instanceof Container c) for (int i = 0; i < c.getContainerSize(); i++) if (k.equals("*") ? !c.getItem(i).isEmpty() : BuiltInRegistries.ITEM.getKey(c.getItem(i).getItem()).getPath().equals(k)) n += c.getItem(i).getCount(); return n; }); what = v + " x " + k + " in the container at " + q.get("in"); }
		else { BlockState b = t.server(w, at(q.get("block"))); boolean ok = ModTest.matches(b, q.get("is").getAsString(), false); return (ok ? "" : "NO ") + q.get("block") + (ok ? " is " + q.get("is").getAsString() : " should be " + q.get("is").getAsString() + ", is " + b); }
		return (v >= min && v <= max ? "" : "NO ") + what;
	}
}
