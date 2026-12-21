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
		ctx.runOnClient(c -> { if (printer.on()) printer.stop("next scene"); Gather.reset(); Miner.fixtureScope=java.util.UUID.randomUUID()+"|"; });
		cmd("gamerule spawn_mobs false", "kill @e[type=!player]", "clear @a", "effect clear @a", "tp @a 0.5 -28.9 0.5 0 0", "fill -16 -60 -16 16 -45 16 stone", "fill -16 -60 17 16 -45 40 stone", "fill -16 -44 -16 16 -30 16 stone", "fill -16 -44 17 16 -30 40 stone", "fill -16 -29 -16 16 -10 40 air", "kill @e[type=item]");
	}
	void go() { cmd("effect give @a instant_health 1 5", "effect give @a saturation 1 5"); w.getConnection().waitForChunksRender(); ctx.waitTicks(25); ctx.runOnClient(c -> Sight.forget()); }
	void tp(double x, double y, double z, int yaw, int pitch) { cmd("tp @a " + x + " " + y + " " + z + " " + yaw + " " + pitch); ctx.waitTicks(4); }
	void look(int ticks) { for (int i = 0; i < ticks; i++) { ctx.waitTick(); ctx.runOnClient(c -> Sight.of(c).look(c)); } }
	boolean knows(int x, int y, int z) { return ctx.computeOnClient(c -> Sight.of(c).knows(new BlockPos(x, y, z))); }
	boolean ore(int x, int y, int z) { return ctx.computeOnClient(c -> Sight.of(c).ores.containsKey(new BlockPos(x, y, z))); }
	String here() { return ctx.computeOnClient(c -> c.player.position() + ", " + printer.status + " " + printer.doing + ", " + printer.problems); }

	public void run() {
		List<String> parts = List.of((System.getenv().getOrDefault("BP_PART", "").isBlank() ? "sight" : System.getenv("BP_PART")).split(","));
		for (String p : parts) { long from = Speed.now(); switch (p) { case "sight" -> sight(); case "down" -> down(); case "vein" -> vein(); case "lava" -> lava(); case "gravel" -> gravel(); case "water" -> water(); case "cave" -> cave(); case "mob" -> mob(); case "full" -> full(); case "iron" -> iron(); case "ready" -> { try { ready(); } catch (Exception e) { check.is("ready_error", false, e); } } default -> check.is("part_" + p, false, "unknown part"); } System.out.println("BPINFO part " + p + " " + (Speed.now() - from) / 1_000_000_000 + " game s"); }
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

	/** A small start chamber in the rock at the level of the tunnels, the character looking south, with what a miner carries. */
	void rock(String... more) { stone(); cmd("fill 0 -56 0 0 -55 0 air", "setblock 0 -55 0 air"); cmd(more); cmd("give @a iron_pickaxe", "give @a torch 64", "give @a cobblestone 32", "give @a bread 16", "item replace entity @a armor.head with iron_helmet", "item replace entity @a armor.chest with iron_chestplate", "item replace entity @a armor.legs with iron_leggings", "item replace entity @a armor.feet with iron_boots", "item replace entity @a weapon.offhand with totem_of_undying"); go(); tp(.5, -56, .5, 0, 20); }
	/** Mines with this plan until it ends by itself. */
	String mine(MinePlan plan, int amount, int ticks) { return mine(plan, amount, ticks, () -> { }); }
	String mine(MinePlan plan, int amount, int ticks, Runnable each) {
		long from = Speed.now(); ctx.runOnClient(c -> { Miner.plan0 = plan; Miner.target = Ore.DIAMOND; Miner.amount = amount; Miner.back = true; Miner.others = true; printer.mine(); }); String last = "";
		for (int i = 0; i < ticks && printer.on(); i += 5) { ctx.waitTicks(5); each.run(); if (i % 400 == 0) { String h = here(); if (!h.equals(last)) System.out.println("BPMINE +" + i + " " + h); last = h; } } if (printer.on()) ctx.runOnClient(c -> printer.stop("timeout"));
		return printer.status + " after " + (Speed.now() - from) / 1_000_000_000 + " game s, at " + ctx.computeOnClient(c -> c.player.blockPosition().toShortString() + ", health " + c.player.getHealth());
	}
	boolean server(java.util.function.Predicate<net.minecraft.server.level.ServerLevel> f) { return w.getServer().computeOnServer(q -> f.test(w.getConnection().getServerLevel())); }
	int has(net.minecraft.world.item.Item it) { return ctx.computeOnClient(c -> { int n = 0; for (var t : c.player.getInventory().getNonEquipmentItems()) if (t.is(it)) n += t.getCount(); return n; }); }
	float health() { return ctx.computeOnClient(c -> c.player.getHealth()); }
	static final MinePlan SMALL = new MinePlan(-56, 3, 12, true, 0, "test");

	void down() {
		stone(); for (int x = -14; x <= 14; x += 5) for (int z = -14; z <= 38; z += 5) cmd("setblock " + x + " -40 " + z + " lava", "setblock " + (x + 2) + " -46 " + (z + 2) + " water", "setblock " + (x + 1) + " -36 " + (z + 3) + " gravel");
		cmd("give @a iron_pickaxe", "give @a torch 64", "give @a cobblestone 32", "give @a bread 16", "item replace entity @a armor.head with iron_helmet", "item replace entity @a armor.chest with iron_chestplate", "item replace entity @a armor.legs with iron_leggings", "item replace entity @a armor.feet with iron_boots", "item replace entity @a weapon.offhand with totem_of_undying", "setblock 4 -53 16 diamond_ore"); go(); tp(.5, -29, .5, 0, 20); int[] low = {0}; float[] hurt = {20};
		String end = mine(new MinePlan(-56, 3, 12, true, 0, "test"), 64, 2400, () -> { low[0] = Math.min(low[0], ctx.computeOnClient(c -> c.player.getBlockY())); hurt[0] = Math.min(hurt[0], health()); if (low[0] <= -56) ctx.runOnClient(c -> Miner.amount = 0); });
		check.is("down_level", low[0] == -56, "lowest " + low[0] + "; " + end); check.is("down_unhurt", hurt[0] >= 20, "lowest health " + hurt[0]); check.is("down_back", end.contains("home again"), end);
	}
	void vein() {
		rock("setblock 1 -55 5 deepslate_diamond_ore", "setblock 2 -55 5 diamond_ore", "setblock 2 -55 6 diamond_ore", "setblock 2 -54 6 diamond_ore", "setblock 3 -54 6 diamond_ore", "setblock 3 -54 7 diamond_ore", // round two corners
			"setblock -3 -58 7 diamond_ore", "setblock 0 -59 5 diamond_ore", "setblock 0 -57 9 coal_ore", "setblock 0 -54 11 iron_ore", "setblock 0 -53 11 iron_ore");
		String end = mine(SMALL, 6, 4000); int n = has(net.minecraft.world.item.Items.DIAMOND); check.is("vein_whole", n == 6, n + " of 6 diamonds; " + end); check.is("vein_home", end.contains("home again"), end);
		check.is("vein_hidden_left", server(l -> l.getBlockState(new BlockPos(-3, -58, 7)).is(net.minecraft.world.level.block.Blocks.DIAMOND_ORE) && l.getBlockState(new BlockPos(0, -59, 5)).is(net.minecraft.world.level.block.Blocks.DIAMOND_ORE)), "two ores behind rock were not dug up");
	}
	/** No fluid in any cell that can be walked to from the start. */
	String dry() { return ctx.computeOnClient(c -> { var f = Planner.flood(c.level, new BlockPos(0, -56, 0), new BlockPos(0, -56, 0), 40, null, 1, () -> { }); int wet = 0; for (BlockPos p : f.prev.keySet()) for (var d : net.minecraft.core.Direction.values()) if (!c.level.getFluidState(p.relative(d)).isEmpty() || !c.level.getFluidState(p.above().relative(d)).isEmpty()) { wet++; break; } return wet + " of " + f.prev.size() + " cells touch a fluid"; }); }
	private void fluid(String name, String what) {
		rock("setblock 0 -56 5 " + what, "setblock 1 -55 9 " + what, "fill -1 -53 11 1 -53 13 " + what, "setblock -4 -56 8 " + what, "setblock 0 -55 10 diamond_ore", "setblock 0 -56 11 diamond_ore"); float[] hurt = {20}; String end = mine(SMALL, 2, 6000, () -> hurt[0] = Math.min(hurt[0], health()));
		check.is(name + "_unhurt", hurt[0] >= 20, "lowest health " + hurt[0] + "; " + end); check.is(name + "_mined", has(net.minecraft.world.item.Items.DIAMOND) == 2 && end.contains("home again"), end); ctx.waitTicks(80); String d = dry(); check.is(name + "_shut", d.startsWith("0 "), d);
	}
	void lava() { fluid("lava", "lava"); }
	void water() { fluid("water", "water"); }
	void gravel() {
		rock("fill 0 -56 5 0 -50 5 gravel", "fill -1 -54 8 1 -50 9 sand", "fill 0 -57 10 0 -57 11 gravel", "fill 0 -59 10 0 -58 11 air", "setblock -4 -55 4 diamond_ore"); float[] hurt = {20}; String end = mine(SMALL, 1, 5000, () -> hurt[0] = Math.min(hurt[0], health()));
		check.is("gravel", hurt[0] >= 20 && has(net.minecraft.world.item.Items.DIAMOND) == 1 && end.contains("home again"), "lowest health " + hurt[0] + "; " + end);
	}
	void cave() {
		rock("fill -6 -59 7 6 -50 12 air", "setblock -4 -55 4 diamond_ore"); float[] hurt = {20}; String end = mine(SMALL, 1, 6000, () -> hurt[0] = Math.min(hurt[0], health()));
		check.is("cave_unhurt", hurt[0] >= 20 && has(net.minecraft.world.item.Items.DIAMOND) == 1 && end.contains("home again"), "lowest health " + hurt[0] + "; " + end);
	}
	/** Iron in a cave: the miner for iron looks through caves it breaks into, and comes back. */
	void iron() {
		rock("fill -6 -59 7 6 -50 12 air", "fill 4 -59 12 4 -57 30 air", "setblock 5 -57 28 iron_ore", "setblock -6 -55 9 iron_ore"); float[] hurt = {20}; ctx.runOnClient(c -> Miner.method = Miner.Way.BEST);
		long from = Speed.now(); ctx.runOnClient(c -> { Miner.plan0 = SMALL; Miner.target = Ore.IRON; Miner.amount = 2; Miner.back = true; Miner.others = true; printer.mine(); }); for (int i = 0; i < 6000 && printer.on(); i += 5) { ctx.waitTicks(5); hurt[0] = Math.min(hurt[0], health()); } if (printer.on()) ctx.runOnClient(c -> printer.stop("timeout"));
		String end = printer.status; check.is("iron_cave", hurt[0] >= 20 && has(net.minecraft.world.item.Items.RAW_IRON) == 2 && end.contains("home again"), "lowest health " + hurt[0] + "; " + end + " after " + (Speed.now() - from) / 1_000_000_000 + " game s");
	}
	void mob() {
		rock("fill -6 -56 7 6 -52 12 air", "setblock 0 -56 10 torch", "setblock -4 -55 4 diamond_ore", "summon zombie 0.5 -56 11.5 {PersistenceRequired:1b}", "summon skeleton 3.5 -56 9.5 {PersistenceRequired:1b}"); float[] hurt = {20}; String end = mine(SMALL, 1, 6000, () -> hurt[0] = Math.min(hurt[0], health()));
		check.is("mob", hurt[0] >= 14 && has(net.minecraft.world.item.Items.DIAMOND) == 1 && end.contains("home again"), "lowest health " + hurt[0] + "; " + end); cmd("kill @e[type=!player]");
	}
	void full() {
		rock(); for (int i = 0; i < 28; i++) cmd("item replace entity @a container." + (4 + i) + " with poppy 64"); ctx.waitTicks(10); String end = mine(SMALL, 8, 7000); /* four free slots: ready to go. The rock it digs is thrown out again and again, so what ends the trip is the bag or the only pickaxe */ check.is("bag_full", (end.contains("bag is full") || end.contains("inventory full") || end.contains("the tools are only good for the way home") || end.contains("no pickaxe left")) && end.contains("home again") && has(net.minecraft.world.item.Items.POPPY) == 28 * 64, end);
	}
	/** Every chat line the client shows, with where it came from: SYSTEM_CLIENT is made on this PC, SYSTEM_SERVER came over the connection. */
	List<String> chat() {
		return ctx.computeOnClient(c -> {
			var state = c.gui.hud.getChat().storeState();
			try {
				var f = state.getClass().getDeclaredField("messages"); f.setAccessible(true);
				@SuppressWarnings("unchecked") List<net.minecraft.client.multiplayer.chat.GuiMessage> list = (List<net.minecraft.client.multiplayer.chat.GuiMessage>) f.get(state);
				return list.stream().map(m -> m.source() + " " + m.content().getString()).toList();
			} catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
		});
	}
	void clearChat() { ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true)); ctx.waitTick(); }
	List<String> said(String part) { return chat().stream().filter(x -> x.contains(part)).toList(); }
	/** Anything the player's client sends to the server as chat is caught here. */
	static final List<String> sent = new ArrayList<>();
	static void watchChat() {
		net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((m, who, t) -> { sent.add(m.signedContent()); return true; });
	}
	String panel() { return ctx.computeOnClient(c -> printer.status + " | " + printer.problems); }
	/** Starts mining and waits until it is over or the time is up. */
	void startMining(int amount, int ticks) {
		ctx.runOnClient(c -> { Miner.plan0 = SMALL; Miner.target = Ore.DIAMOND; Miner.amount = amount; Miner.others = true; Miner.back = true; printer.mine(); });
		for (int i = 0; i < ticks && printer.on(); i++) ctx.waitTick();
		if (printer.on()) ctx.runOnClient(c -> printer.stop("timeout"));
	}
	void ready() throws Exception {
		watchChat();
		// no pickaxe and nothing to make one from: it does not dig, it tries to get its kit together, goes home when nothing helps, and says so only on this screen
		rock(); cmd("clear @a iron_pickaxe"); ctx.waitTicks(10); clearChat();
		startMining(8, 600);
		List<String> pick = said("Still missing");
		boolean trying = printer.status.equals("stopped: timeout") || printer.status.contains("not ready to go mining, still missing: a pickaxe");
		check.is("no_pickaxe_keeps_trying_and_tells_only_you", trying && has(net.minecraft.world.item.Items.DIAMOND) == 0 && pick.stream().allMatch(x -> x.contains("a pickaxe")) && sent.isEmpty(), "panel: " + panel() + " chat: " + pick + ", sent: " + sent);
		// with the pickaxe it goes, and no totem is asked for
		rock("setblock 1 -55 5 diamond_ore"); cmd("item replace entity @a weapon.offhand with air"); ctx.waitTicks(10); clearChat();
		startMining(1, 4000);
		int diamonds = has(net.minecraft.world.item.Items.DIAMOND);
		check.is("pickaxe_given_it_goes", diamonds >= 1 && said("a pickaxe").isEmpty() && said("totem").isEmpty(), diamonds + " diamonds, " + printer.status);
		// a diamond block is crafted from 9 diamonds (3x3, at a crafting table)
		cmd("fill -6 -56 -6 12 -52 12 air");
		var want2 = new java.util.TreeMap<BlockPos, net.minecraft.world.level.block.state.BlockState>(); want2.put(new BlockPos(0, 0, 0), net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState());
		java.nio.file.Path file2 = Formats.write(BlueprintMod.dir, "ready-craft", ".nbt", want2, new BlockPos(3, 0, -3));
		ctx.runOnClient(c -> { try { BlueprintMod.load(file2); } catch (Exception e) { throw new IllegalStateException(e); } });
		cmd("give @a diamond 9", "give @a cobblestone 16", "give @a crafting_table", "give @a totem_of_undying"); ctx.waitTicks(10); clearChat();
		boolean craftStart = ctx.computeOnClient(c -> printer.start(placement));
		boolean crafted = false;
		for (int i = 0; i < 1200 && printer.on() && !crafted; i++) { ctx.waitTick(); if (i % 5 == 0) crafted = ctx.computeOnClient(c -> printer.placed > 0); }
		if (printer.on()) ctx.runOnClient(c -> printer.stop("test over")); crafted |= printer.placed > 0;
		check.is("diamond_block_crafted", craftStart && crafted, "started: " + craftStart + ", placed: " + printer.placed + ", " + printer.status + ", " + printer.problems);
	}
}
