package blueprint.mod;

import com.google.gson.*;
import java.util.*;
import java.util.function.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import static blueprint.mod.BlueprintMod.*;

/**
 * The same few jobs, block for block and seed for seed, so that two versions can be compared. Times are exact game ticks. Planning takes no game time here (slice), so a busy computer changes nothing;
 * how much it would have taken is written down apart ("late"). Beside the time it keeps what a person could not do: clicks in any second, blocks gone in any second, degrees in any tick.
 */
public record BenchCheck(ClientGameTestContext ctx, TestSingleplayerContext w, WoodCheck.Check check, JsonObject out) {
	private static final int Y = -50;
	private void cmd(String... l) { for (String c : l) w.getServer().runCommand(c); }
	private int has(Predicate<ItemStack> p) { return ctx.computeOnClient(c -> c.player.getInventory().getNonEquipmentItems().stream().filter(p).mapToInt(ItemStack::getCount).sum()); }
	private boolean wears(String id) { return ctx.computeOnClient(c -> { for (var s : net.minecraft.world.entity.EquipmentSlot.values()) if (c.player.getItemBySlot(s).getItem().toString().contains(id)) return true; return false; }); }
	private void ticks(int n) { for (int i = 0; i < n; i++) ctx.waitTick(); }
	private void ground() {
		ctx.runOnClient(c -> { Tasks.reset(); Gather.reset(); Sight.forget(); placement = null; });
		for (int x = -48; x < 48; x += 32) for (int z = -48; z < 48; z += 32) {
			cmd("fill " + x + " -60 " + z + " " + (x + 31) + " -52 " + (z + 31) + " dirt", "fill " + x + " -51 " + z + " " + (x + 31) + " -51 " + (z + 31) + " grass_block");
			cmd("fill " + x + " -50 " + z + " " + (x + 31) + " -30 " + (z + 31) + " air", "fill " + x + " -29 " + z + " " + (x + 31) + " -10 " + (z + 31) + " air");
		}
		cmd("kill @e[type=!player]", "clear @a", "time set 1000", "gamemode survival @a", "effect give @a saturation 1 10", "effect give @a instant_health 1 10", "tp @a 0.5 " + Y + " 0.5 0 0");
		w.getConnection().waitForChunksRender(); ticks(30);
	}

	private static final class Watch { int ticks, clicks, still; final Deque<Integer> click = new ArrayDeque<>(); int most; double turn; float yaw = Float.NaN, pitch; int inputs; }
	/** Plays until it ends by itself, or this is true. Every tick is counted. */
	private Watch play(int most, BooleanSupplier done) {
		Watch t = new Watch(); boolean[] on = {true}; StringBuilder trace = new StringBuilder("tick\tx\ty\tz\tyaw\tpitch\tattack\tpause\tdigs\thit\tuse\tplaced\tscreen\tdoing\n");
		ctx.runOnClient(c -> { t.clicks = printer.clicks; });
		while (t.ticks < most && on[0]) {
			ctx.waitTick(); t.ticks++;
			ctx.runOnClient(c -> {
				int n = printer.clicks; t.click.addLast(n); if (t.click.size() > 21) t.click.removeFirst(); t.most = Math.max(t.most, n - t.click.getFirst());
				float y = c.player.getYRot(), p = c.player.getXRot(); if (!Float.isNaN(t.yaw)) { double d = Math.hypot(Mth.wrapDegrees(y - t.yaw), p - t.pitch); t.turn = Math.max(t.turn, d); if (d < .01 && c.player.getDeltaMovement().horizontalDistance() < .01 && !c.options.keyAttack.isDown() && printer.clicks == t.inputs) t.still++; } t.yaw = y; t.pitch = p; t.inputs = printer.clicks;
				String hit = c.hitResult instanceof net.minecraft.world.phys.BlockHitResult h && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? h.getBlockPos().toShortString().replace(", ", ",") + (c.level.getBlockState(h.getBlockPos()).isAir() ? "*" : "") : "-";
				trace.append(String.format(Locale.ROOT, "%d\t%.2f\t%.2f\t%.2f\t%.1f\t%.1f\t%s\t%d\t%s\t%s\t%s\t%d\t%s\t%s%n", t.ticks, c.player.getX(), c.player.getY(), c.player.getZ(), c.player.getYRot(), c.player.getXRot(), c.options.keyAttack.isDown() ? "A" : ".", pause(c), c.gameMode.isDestroying() ? "D" : ".", hit, c.options.keyUse.isDown() ? "U" : ".", printer.placed, c.gui.screen() == null ? "-" : c.gui.screen().getClass().getSimpleName(), printer.doing));
				on[0] = (printer.on() || Tasks.running) && !done.getAsBoolean();
			});
		}
		try { java.nio.file.Files.writeString(java.nio.file.Path.of(System.getenv("BP_RUN_DIR")).resolve("trace-" + ++traces[0] + ".tsv"), trace.toString().replace("\r", "")); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
		return t;
	}
	private static final int[] traces = {0};
	/** Ticks of the pause after a block that are left, read from the game, so that this file also fits versions without DigHand. */
	private static int pause(net.minecraft.client.Minecraft c) { try { var f = net.minecraft.client.multiplayer.MultiPlayerGameMode.class.getDeclaredField("destroyDelay"); f.setAccessible(true); return f.getInt(c.gameMode); } catch (ReflectiveOperationException e) { return -1; } }
	private void write(String name, long seed, boolean ok, Watch t, int units, String detail) {
		long late = ctx.computeOnClient(c -> printer.late); JsonObject o = new JsonObject();
		o.addProperty("ticks", t.ticks); o.addProperty("still", t.still); o.addProperty("clicks_in_a_second", t.most); o.addProperty("degrees_in_a_tick", Math.round(t.turn)); o.addProperty("late", late); o.addProperty("ok", ok); out.add(name + "_" + seed, o);
		System.out.printf(Locale.ROOT, "BPBENCH %s %d %s %d ticks, %.1f per block, still %d, clicks/s %d, deg/tick %.0f, late %d :: %s%n", name, seed, ok ? "ok" : "BAD", t.ticks, t.ticks / (double) Math.max(1, units), t.still, t.most, t.turn, late, detail);
		check.is(name + "_" + seed, ok, t.ticks + " ticks, " + detail);
		ctx.runOnClient(c -> { Tasks.running = false; Tasks.reset(); if (printer.on()) printer.stop("bench"); }); ticks(5);
	}

	public void run(String list, String seeds) throws Exception {
		cmd("gamerule spawn_mobs false", "gamerule advance_weather false", "gamerule advance_time false", "gamerule random_tick_speed 0", "weather clear");
		long was = printer.slice, seed0 = printer.seed;
		try {
			for (String s : seeds.split("[ ,]+")) for (String part : list.split("[ ,]+")) {
				long seed = Long.parseLong(s); ground(); ctx.runOnClient(c -> { printer.slice = 60_000_000_000L; printer.seed = seed; printer.late = 0; printer.feel.profile(Feel.Profile.FAST); });
				try { switch (part) { case "pit" -> pit(seed); case "trees" -> trees(seed); case "tools" -> tools(seed); case "armour" -> armour(seed); case "vein" -> vein(seed); default -> build(part, seed); } }
				catch (AssertionError | RuntimeException e) { e.printStackTrace(); check.is(part + "_" + seed, false, e); ctx.runOnClient(c -> { Tasks.running = false; if (printer.on()) printer.stop("bench"); }); }
			}
		} finally { ctx.runOnClient(c -> { printer.slice = was; printer.seed = seed0; }); }
	}
	/** Survive in a natural world from an empty bag: when each thing is in the bag for the first time. */
	public void wild(long seed, int most) {
		long was = printer.slice, seed0 = printer.seed; ctx.runOnClient(c -> { printer.slice = 60_000_000_000L; printer.seed = 1; printer.late = 0; printer.feel.profile(Feel.Profile.FAST); printer.survive(null); });
		Map<String, Integer> first = new LinkedHashMap<>(); int[] t0 = {0}, deaths = {0};
		Watch t = play(most, () -> {
			var p = net.minecraft.client.Minecraft.getInstance().player; t0[0]++; if (p.isDeadOrDying() && deaths[0]++ == 0) first.put("DIED", t0[0]);
			for (ItemStack s : p.getInventory().getNonEquipmentItems()) { if (s.isEmpty()) continue; String n = s.is(ItemTags.LOGS) ? "log" : s.getItem().toString().replace("minecraft:", ""); if (List.of("log", "wooden_pickaxe", "stone_pickaxe", "raw_iron", "iron_ingot", "iron_pickaxe", "diamond", "diamond_pickaxe", "shield", "iron_chestplate").contains(n) || s.has(net.minecraft.core.component.DataComponents.FOOD) && !first.containsKey("food")) first.putIfAbsent(s.has(net.minecraft.core.component.DataComponents.FOOD) ? "food" : n, t0[0]); }
			return p.isDeadOrDying();
		});
		String status = printer.status; write("wild", seed, first.containsKey("iron_pickaxe") && !first.containsKey("DIED"), t, 1, first + ", " + status + ", engine " + Flow.marks); ctx.runOnClient(c -> { printer.slice = was; printer.seed = seed0; });
	}
	private void build(String file, long seed) throws Exception {
		ctx.runOnClient(c -> { try { load(dir.resolve(file)); } catch (Exception e) { throw new IllegalStateException(e); } }); ticks(3);
		Map<Item, Integer> m = ctx.computeOnClient(c -> placement.materials(c.level)); Map<BlockPos, BlockState> want = ctx.computeOnClient(c -> Map.copyOf(placement.visible));
		cmd("give @a dirt 16"); m.forEach((i, n) -> cmd("give @a " + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i) + " " + n)); ticks(5);
		ctx.runOnClient(c -> printer.start(placement)); Watch t = play(20 * 600, () -> false); String status = printer.status; ticks(3);
		int wrong = w.getServer().computeOnServer(s -> { int n = 0; for (var e : want.entrySet()) if (!w.getConnection().getServerLevel().getBlockState(e.getKey()).equals(e.getValue())) n++; return n; });
		write(file.replaceAll("\\W.*", ""), seed, status.equals("complete") && wrong == 0, t, want.size(), want.size() + " blocks, wrong " + wrong + ", " + status + " " + printer.problems.stream().limit(3).toList());
	}
	/** 7 x 7, four deep: two layers of earth, two of stone. */
	private void pit(long seed) {
		cmd("fill 5 -54 5 11 -53 11 stone", "give @a iron_pickaxe", "give @a iron_shovel", "give @a dirt 16"); ticks(10);
		ctx.runOnClient(c -> { cornerA = new BlockPos(5, -54, 5); cornerB = new BlockPos(11, -51, 11); printer.excavate(); }); Watch t = play(9000, () -> false); String status = printer.status;
		int left = w.getServer().computeOnServer(s -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(5, -54, 5, 11, -51, 11)) if (!w.getConnection().getServerLevel().getBlockState(p).isAir()) n++; return n; });
		int got = has(x -> x.is(Items.COBBLESTONE)) + has(x -> x.is(Items.DIRT)) - 16; write("pit", seed, left <= 1 /* the last step in the corner is 4.62 blocks below the eye of whoever stands on the rim, and the reach is 4.5 */, t, 196, left + " of 196 left, picked up " + got + ", " + status);
		ctx.runOnClient(c -> { cornerA = cornerB = null; });
	}
	/** Six ordinary oaks, five logs each, a stone axe: 20 logs. */
	private void trees(long seed) {
		for (int[] p : new int[][]{{7, 7}, {-8, 6}, {4, -9}, {-7, -7}, {13, 0}, {12, 12}}) cmd("fill " + (p[0] - 1) + " " + (Y + 3) + " " + (p[1] - 1) + " " + (p[0] + 1) + " " + (Y + 5) + " " + (p[1] + 1) + " oak_leaves[distance=1]", "fill " + p[0] + " " + Y + " " + p[1] + " " + p[0] + " " + (Y + 4) + " " + p[1] + " oak_log");
		cmd("give @a stone_axe", "give @a dirt 16"); ticks(20);
		ctx.runOnClient(c -> { Tasks.add(new Tasks.Task(Tasks.Kind.GATHER, "oak_log", 20, 0, 1, null)); Tasks.running = true; }); Watch t = play(6000, () -> false); int logs = has(x -> x.is(ItemTags.LOGS)); write("trees", seed, logs >= 20, t, 20, logs + " logs, " + Tasks.status + ", " + printer.status);
	}
	/** Empty hands to an iron pickaxe: the scene of WoodCheck.survive, with trees that are the same every time. */
	private void tools(long seed) {
		for (int[] p : new int[][]{{27, 14}, {31, 9}, {24, 20}}) cmd("fill " + (p[0] - 1) + " " + (Y + 3) + " " + (p[1] - 1) + " " + (p[0] + 1) + " " + (Y + 6) + " " + (p[1] + 1) + " spruce_leaves[distance=1]", "fill " + p[0] + " " + Y + " " + p[1] + " " + p[0] + " " + (Y + 5) + " " + p[1] + " spruce_log");
		cmd("fill 34 -50 -4 40 -49 0 stone", "fill 36 -50 1 38 -50 1 iron_ore", "summon cow 20 " + Y + " 4", "summon cow 22 " + Y + " 6"); ticks(20);
		ctx.runOnClient(c -> { Gather.a = new BlockPos(100, Y, 100); printer.survive(null); });
		Watch t = play(14000, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory().getNonEquipmentItems().stream().anyMatch(x -> x.is(Items.IRON_PICKAXE))); boolean ok = has(x -> x.is(Items.IRON_PICKAXE)) > 0; write("tools", seed, ok, t, 1, "to the iron pickaxe, " + printer.status + ", engine " + Flow.marks);
	}
	/** Raw iron, stone, wood and coal in the bag: the four pieces of iron armour. */
	private void armour(long seed) {
		cmd("give @a raw_iron 24", "give @a cobblestone 64", "give @a coal 16", "give @a oak_planks 16"); ticks(10);
		ctx.runOnClient(c -> { for (String s : List.of("iron_chestplate", "iron_leggings", "iron_helmet", "iron_boots")) Tasks.add(new Tasks.Task(Tasks.Kind.CRAFT, s, 1, 0, 1, null)); Tasks.running = true; }); Watch t = play(9000, () -> false); int n = 0;
		for (Item i : List.of(Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_HELMET, Items.IRON_BOOTS)) if (has(x -> x.is(i)) > 0 || wears(i.toString())) n++; write("armour", seed, n == 4, t, 4, n + " of 4 pieces, " + Tasks.status + ", " + printer.status);
	}
	/** Six diamonds round two corners, coal and iron on the way, and back home. */
	private void vein(long seed) {
		cmd("fill -30 -60 -30 30 -56 30 stone", "fill -30 -55 -30 30 -51 30 stone", "fill 0 -56 0 0 -55 0 air", "setblock 1 -55 5 deepslate_diamond_ore", "setblock 2 -55 5 diamond_ore", "setblock 2 -55 6 diamond_ore", "setblock 2 -54 6 diamond_ore", "setblock 3 -54 6 diamond_ore", "setblock 3 -54 7 diamond_ore", "setblock 0 -57 9 coal_ore", "setblock 0 -54 11 iron_ore", "setblock 0 -53 11 iron_ore",
			"give @a iron_pickaxe", "give @a torch 64", "give @a cobblestone 32", "give @a bread 16", "item replace entity @a armor.head with iron_helmet", "item replace entity @a armor.chest with iron_chestplate", "item replace entity @a armor.legs with iron_leggings", "item replace entity @a armor.feet with iron_boots", "item replace entity @a weapon.offhand with shield", "give @a iron_sword", "tp @a 0.5 -56 0.5 0 0"); ticks(20);
		ctx.runOnClient(c -> { Miner.plan0 = new MinePlan(-56, 3, 12, true, 0, "test"); Miner.target = Ore.DIAMOND; Miner.amount = 6; Miner.back = true; Miner.others = true; printer.mine(); }); Watch t = play(6000, () -> false); int n = has(x -> x.is(Items.DIAMOND)); write("vein", seed, n == 6 && printer.status.contains("home again"), t, 6, n + " of 6 diamonds, " + printer.status);
	}
}
