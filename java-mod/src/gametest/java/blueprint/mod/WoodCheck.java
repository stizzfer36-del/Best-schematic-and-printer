package blueprint.mod;

import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static blueprint.mod.BlueprintMod.*;

/** Wood is wood, Survive works from wherever it stands, and the night is no reason to give up. Trees are the game's own; the player starts with nothing. */
public record WoodCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Check check) {
	@FunctionalInterface public interface Check { void is(String name, boolean ok, Object detail); }
	private static final int Y = -50;

	private void cmd(String... l) { for (String c : l) w.getServer().runCommand(c); }
	private int has(Predicate<ItemStack> p) { return ctx.computeOnClient(c -> c.player.getInventory().getNonEquipmentItems().stream().filter(p).mapToInt(ItemStack::getCount).sum()); }
	private String bag() { return ctx.computeOnClient(c -> c.player.getInventory().getNonEquipmentItems().stream().filter(s -> !s.isEmpty()).toList().toString()); }
	private void ticks(int n) { for (int i = 0; i < n; i++) ctx.waitTick(); }
	/** Fresh ground, 10 deep, nothing in the bag, nothing marked. */
	private void ground(int time) {
		ctx.runOnClient(c -> { Tasks.reset(); Gather.reset(); });
		for (int x = -48; x < 48; x += 32) for (int z = -48; z < 48; z += 32) {
			cmd("fill " + x + " -60 " + z + " " + (x + 31) + " -52 " + (z + 31) + " dirt", "fill " + x + " -51 " + z + " " + (x + 31) + " -51 " + (z + 31) + " grass_block");
			cmd("fill " + x + " -50 " + z + " " + (x + 31) + " -30 " + (z + 31) + " air", "fill " + x + " -29 " + z + " " + (x + 31) + " -10 " + (z + 31) + " air");
		}
		cmd("kill @e[type=!player]", "clear @a", "time set " + time, "gamemode survival @a", "effect give @a saturation 1 10", "effect give @a instant_health 1 10", "tp @a 0.5 " + Y + " 0.5 0 0");
		w.getConnection().waitForChunksRender();
		ticks(30);
	}
	private void finish(int most, String why) {
		for (int i = 0; i < most && (printer.on() || Tasks.running); i++) ctx.waitTick();
		if (printer.on() || Tasks.running) ctx.runOnClient(c -> { Tasks.running = false; printer.stop(why); });
		ticks(5);
	}

	public void run(String part) {
		cmd("gamerule spawn_mobs false", "gamerule advance_weather false", "weather clear");
		if (part.isEmpty() || part.contains("jungle")) jungle();
		if (part.isEmpty() || part.contains("survive")) survive();
		if (part.isEmpty() || part.contains("night")) night();
		if (part.isEmpty() || part.contains("tops")) tops();
	}
	/** "Gather oak log" among jungle trees and one birch: what happened to the owner on 2026-12-21. A box marked somewhere else must not matter. */
	private void jungle() {
		ground(1000);
		cmd("place feature minecraft:jungle_tree 8 " + Y + " 6", "place feature minecraft:jungle_tree -9 " + Y + " 9", "place feature minecraft:mega_jungle_tree 14 " + Y + " -10", "place feature minecraft:birch -6 " + Y + " -8");
		ticks(20);
		ctx.runOnClient(c -> {
			Gather.a = new BlockPos(100, Y, 100); Gather.b = new BlockPos(101, Y, 101);
			Tasks.add(new Tasks.Task(Tasks.Kind.GATHER, "oak_log", 12, 0, 1, null)); Tasks.running = true;
		});
		finish(5000, "jungle budget");
		int logs = has(s -> s.is(ItemTags.LOGS)), oak = has(s -> s.is(Items.OAK_LOG));
		check.is("any_wood", logs >= 12 && oak == 0, ctx.computeOnClient(c -> Tasks.status) + " " + bag());
		check.is("box_kept", ctx.computeOnClient(c -> Gather.a != null && Gather.a.getX() == 100), "the marked corners are as they were");
	}
	/** Empty hands, the only trees (spruce) 30 blocks off, stone and iron beyond: tools without anybody pointing at anything. */
	private void survive() {
		ground(1000);
		cmd("place feature minecraft:spruce 27 " + Y + " 14", "place feature minecraft:spruce 31 " + Y + " 9", "place feature minecraft:spruce 24 " + Y + " 20");
		cmd("fill 34 -50 -4 40 -49 0 stone", "fill 36 -50 1 38 -50 1 iron_ore", "summon cow 20 " + Y + " 4", "summon cow 22 " + Y + " 6");
		ticks(20);
		ctx.runOnClient(c -> { Gather.a = new BlockPos(100, Y, 100); printer.survive(null); });
		finish(14000, "survive budget");
		System.out.println("BPINFO flow " + Flow.on + " " + Flow.marks);
		String s = ctx.computeOnClient(c -> printer.status);
		check.is("survive_tools", has(x -> x.is(ItemTags.PICKAXES)) > 0 && has(x -> x.is(Items.STONE_PICKAXE) || x.is(Items.IRON_PICKAXE)) > 0, s + " " + bag());
		check.is("survive_iron", has(x -> x.is(Items.IRON_PICKAXE)) > 0, s + " " + bag());
		check.is("survive_food", has(x -> x.is(Items.BEEF) || x.is(Items.COOKED_BEEF)) > 0, s + " " + bag());
		ticks(5); String here = bag(), there = w.getServer().computeOnServer(s0 -> s0.getPlayerList().getPlayers().getFirst().getInventory().getNonEquipmentItems().stream().filter(x -> !x.isEmpty()).toList().toString());
		check.is("bag_as_on_the_server", here.equals(there), here + " / server " + there);
	}
	/** Trees somebody left without trunks, one or two logs high up in their leaves, and whole trees further on: the whole ones first, no pillar for nothing. */
	private void tops() {
		ground(1000);
		for (int[] p : new int[][]{{7, 7}, {-9, 5}, {5, -10}, {-8, -8}, {11, -2}}) cmd("fill " + (p[0] - 1) + " " + (Y + 6) + " " + (p[1] - 1) + " " + (p[0] + 1) + " " + (Y + 6) + " " + (p[1] + 1) + " jungle_leaves[distance=1]", "setblock " + p[0] + " " + (Y + 9) + " " + p[1] + " jungle_leaves[distance=1]", "fill " + p[0] + " " + (Y + 7) + " " + p[1] + " " + p[0] + " " + (Y + 8) + " " + p[1] + " jungle_log");
		for (int x : new int[]{16, 20}) cmd("fill " + (x - 1) + " " + (Y + 3) + " 11 " + (x + 1) + " " + (Y + 5) + " 13 oak_leaves", "fill " + x + " " + Y + " 12 " + x + " " + (Y + 4) + " 12 oak_log");
		cmd("give @a dirt 16", "give @a stone_axe"); ticks(20);
		ctx.runOnClient(c -> { Tasks.add(new Tasks.Task(Tasks.Kind.GATHER, "oak_log", 16, 0, 1, null)); Tasks.running = true; });
		int n = 0; while (n < 6000 && ctx.computeOnClient(c -> Tasks.running || printer.on())) { ctx.waitTick(); n++; }
		int logs = has(s -> s.is(ItemTags.LOGS)); long stray = ctx.computeOnClient(c -> BlockPos.betweenClosedStream(new BlockPos(-12, Y, -12), new BlockPos(24, Y + 12, 16)).filter(q -> c.level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.DIRT)).count());
		check.is("tops_too", logs >= 16 && stray == 0, logs + " logs in " + n + " ticks, dirt left " + stray + ", " + Tasks.status + ", " + ctx.computeOnClient(c -> printer.status) + " " + bag());
		ctx.runOnClient(c -> { Tasks.reset(); if (printer.on()) printer.stop("tops done"); });
	}
	/** Night, empty hands, no roof and no tree in reach of the eye: into the ground, and in the morning on with it. */
	private void night() {
		ground(14000);
		cmd("place feature minecraft:acacia 26 " + Y + " 8", "place feature minecraft:acacia 30 " + Y + " 16");
		ticks(20);
		ctx.runOnClient(c -> printer.survive(null));
		boolean in = false;
		for (int i = 0; i < 1500 && !in && printer.on(); i++) { ctx.waitTick(); in = ctx.computeOnClient(c -> printer.on() && c.player.getY() < Y - 2 && !c.level.canSeeSky(c.player.blockPosition()) && shut(c)); }
		check.is("night_dug_in", in, ctx.computeOnClient(c -> printer.status + " at " + c.player.blockPosition().toShortString() + ", saw the sky " + c.level.canSeeSky(c.player.blockPosition())));
		check.is("night_still_on", ctx.computeOnClient(c -> printer.on()), ctx.computeOnClient(c -> printer.status));
		ticks(200);
		cmd("time set 1000");
		for (int i = 0; i < 6000 && printer.on() && has(x -> x.is(ItemTags.AXES)) == 0; i++) ctx.waitTick();
		check.is("morning_went_on", has(x -> x.is(ItemTags.AXES)) > 0, ctx.computeOnClient(c -> printer.status + " at " + c.player.blockPosition().toShortString()) + " " + bag());
		if (printer.on()) ctx.runOnClient(c -> printer.stop("night done"));
		ticks(5);
	}
	/** Nothing can walk in: the four cells beside the feet and the head are blocks. */
	private static boolean shut(net.minecraft.client.Minecraft c) {
		BlockPos p = c.player.blockPosition();
		for (int y = 0; y < 2; y++) for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) if (c.level.getBlockState(p.above(y).relative(d)).getCollisionShape(c.level, p).isEmpty()) return false;
		return true;
	}
}
