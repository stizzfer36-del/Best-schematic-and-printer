package blueprint.mod;

import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.BlockPos;
import static blueprint.mod.BlueprintMod.*;

/** Small scenes for seeing, digging and mining, inside a block of stone on the flat test world. Parts by name in BP_PART, separated by commas. */
public record MineCheck(ClientGameTestContext ctx, TestSingleplayerContext w, GatherCheck.Check check) {
	void cmd(String... l) { for (String c : l) w.getServer().runCommand(c); }
	/** A block of stone with the character in it, night and day without meaning, everything else gone. */
	void stone() {
		ctx.runOnClient(c -> { if (printer.on()) printer.stop("next scene"); Gather.reset(); });
		cmd("gamerule spawn_mobs false", "kill @e[type=!player]", "clear @a", "effect clear @a", "tp @a 0.5 -20 0.5 0 0", "fill -16 -60 -16 16 -45 16 stone", "fill -16 -60 17 16 -45 40 stone", "fill -16 -44 -16 16 -30 40 air", "effect give @a instant_health 1 5", "effect give @a saturation 1 5", "kill @e[type=item]");
	}
	void go() { w.getConnection().waitForChunksRender(); ctx.waitTicks(25); ctx.runOnClient(c -> Sight.forget()); }
	void tp(double x, double y, double z, int yaw, int pitch) { cmd("tp @a " + x + " " + y + " " + z + " " + yaw + " " + pitch); ctx.waitTicks(4); }
	void look(int ticks) { for (int i = 0; i < ticks; i++) { ctx.waitTick(); ctx.runOnClient(c -> Sight.of(c).look(c)); } }
	boolean knows(int x, int y, int z) { return ctx.computeOnClient(c -> Sight.of(c).knows(new BlockPos(x, y, z))); }
	boolean ore(int x, int y, int z) { return ctx.computeOnClient(c -> Sight.of(c).ores.containsKey(new BlockPos(x, y, z))); }
	String here() { return ctx.computeOnClient(c -> c.player.position() + ", " + printer.status + " " + printer.doing + ", " + printer.problems); }

	public void run() {
		List<String> parts = List.of((System.getenv().getOrDefault("BP_PART", "").isBlank() ? "sight" : System.getenv("BP_PART")).split(","));
		for (String p : parts) { long from = Speed.now(); switch (p) { case "sight" -> sight(); default -> check.is("part_" + p, false, "unknown part"); } System.out.println("BPINFO part " + p + " " + (Speed.now() - from) / 1_000_000_000 + " game s"); }
	}

	void sight() {
		stone(); // a small lit room, a long hall to the south, a side cave that no line reaches, a dark end
		cmd("fill -1 -55 -1 1 -53 1 air", "setblock -1 -54 0 wall_torch[facing=east]", "fill 0 -55 2 0 -53 2 air", "fill -4 -55 3 4 -51 20 air", "setblock 0 -55 19 torch", "setblock 0 -55 8 torch",
			"setblock 3 -54 0 diamond_ore", // behind the wall, one block of stone between
			"setblock 2 -56 0 diamond_ore", // below the corner of the floor: no face open
			"setblock 0 -53 21 diamond_ore", // across the hall, 20 blocks away
			"setblock 0 -54 -2 iron_ore", // behind the back
			"fill -12 -55 5 -8 -53 9 air", "setblock -10 -55 7 torch", "setblock -13 -54 7 diamond_ore", // open to air and lit, in a cave of its own
			"setblock 5 -54 12 gold_ore", // in the side wall of the hall, only seen from inside it
			"fill 8 -55 -1 14 -53 1 air", "setblock 15 -54 0 lapis_ore"); // a dark room
		go(); tp(.5, -55, -.5, 0, 0); ctx.runOnClient(c -> Sight.forget()); look(20);
		check.is("sight_far", ore(0, -53, 21), "diamond 21 blocks away across the lit hall; " + stats());
		check.is("sight_hidden", !knows(3, -54, 0) && !knows(2, -56, 0), "one block of stone in front of it");
		check.is("sight_other_cave", !knows(-13, -54, 7) && !knows(-10, -55, 7), "open and lit, but no line of sight");
		check.is("sight_behind", !knows(0, -54, -2), "behind the back");
		check.is("sight_side", !knows(5, -54, 12), "in the side wall, hidden by the door");
		tp(.5, -55, -.5, 180, 0); look(10); check.is("sight_turned", ore(0, -54, -2), "after turning round");
		tp(.5, -55, 6.5, -50, 0); look(10); check.is("sight_inside", ore(5, -54, 12), "from inside the hall");
		tp(9.5, -55, .5, -90, 0); look(20); check.is("sight_dark", !knows(15, -54, 0), "no light at all");
		cmd("setblock 12 -55 1 torch"); ctx.waitTicks(10); look(10); check.is("sight_lit", ore(15, -54, 0), "with a torch");
		// everything known must really have been open to some line: no known cell is shut in on all six sides by unknown or solid cells the character cannot see through
		String bad = ctx.computeOnClient(c -> { Sight s = Sight.of(c); int n = 0; String first = ""; for (long k : s.cells.keySet()) { BlockPos p = BlockPos.of(k); if (s.get(p).isAir()) continue; boolean open = false; for (var d : net.minecraft.core.Direction.values()) open |= !c.level.getBlockState(p.relative(d)).isSolidRender(); if (!open) { n++; first = p.toShortString() + " " + s.get(p); } } return n + " " + first; });
		check.is("sight_no_shut_in", bad.startsWith("0 "), bad + "; " + stats());
	}
	String stats() { return ctx.computeOnClient(c -> { Sight s = Sight.of(c); return s.cells.size() + " cells known, sees " + (int) Sight.far(c) + " blocks, " + (s.rays == 0 ? 0 : s.cost / s.rays) + " ns per ray"; }); }
}
