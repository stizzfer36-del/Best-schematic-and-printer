package blueprint.mod;

import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.Block;
import static blueprint.mod.BlueprintMod.*;

/** Mining in an untouched natural world, from the surface and back. The blocks the server has are used for counting afterwards only. BP_PART: ore, or ore-branch, ore-cave. BP_MINE_TICKS: how long at most. */
public record WildMine(ClientGameTestContext ctx, TestSingleplayerContext w, GatherCheck.Check check) {
	void cmd(String... l) { for (String c : l) w.getServer().runCommand(c); }
	public void run() {
		String[] part = System.getenv().getOrDefault("BP_PART", "diamond").split("-"); Ore ore = Ore.valueOf(part[0].toUpperCase(Locale.ROOT)); int most = Integer.parseInt(System.getenv().getOrDefault("BP_MINE_TICKS", "36000"));
		cmd("give @a iron_pickaxe 4", "give @a iron_shovel", "give @a iron_sword", "give @a torch 64", "give @a torch 64", "give @a cobblestone 64", "give @a cooked_beef 32", "item replace entity @a armor.head with iron_helmet", "item replace entity @a armor.chest with iron_chestplate", "item replace entity @a armor.legs with iron_leggings", "item replace entity @a armor.feet with iron_boots", "item replace entity @a weapon.offhand with totem_of_undying"); ctx.waitTicks(60); float[] low = {20}; int[] deep = {999, -1};
		ctx.runOnClient(c -> { Sight.forget(); Miner.plan0 = null; Miner.target = ore; Miner.method = part.length > 1 ? Miner.Way.valueOf(part[1].toUpperCase(Locale.ROOT)) : Miner.Way.BEST; Miner.amount = 999; Miner.back = true; Miner.others = true; System.out.println("BPMINE start " + c.player.blockPosition().toShortString() + " " + c.level.getBiome(c.player.blockPosition()).unwrapKey()); printer.mine(); }); long from = Speed.now();
		for (int i = 0; i < most + 12000 && printer.on(); i += 10) {
			ctx.waitTicks(10); int n = i; ctx.runOnClient(c -> { low[0] = Math.min(low[0], c.player.getHealth()); deep[0] = Math.min(deep[0], c.player.getBlockY()); Miner m = Miner.last; if (m != null && deep[1] < 0 && m.rows + m.length > 0) deep[1] = n; if (n == most) Miner.amount = 0; if (n % 1200 == 0 && m != null) System.out.println("BPMINE +" + n + " " + c.player.blockPosition().toShortString() + " health " + c.player.getHealth() + " " + printer.doing + " | " + m.lines()); });
		}
		long game = (Speed.now() - from) / 1_000_000_000; if (printer.on()) ctx.runOnClient(c -> printer.stop("timeout")); Set<BlockPos> dug = ctx.computeOnClient(c -> new HashSet<>(Miner.last.pick.dug)); Set<BlockPos> sealed = ctx.computeOnClient(c -> new HashSet<>(Miner.last.pick.filled));
		String left = w.getServer().computeOnServer(s -> { var l = w.getConnection().getServerLevel(); Map<Ore, Set<BlockPos>> open = new EnumMap<>(Ore.class), near = new EnumMap<>(Ore.class); for (BlockPos p : dug) for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, -2, -2), p.offset(2, 2, 2))) { Ore o = Ore.of(l.getBlockState(q)); if (o == null) continue; near.computeIfAbsent(o, k -> new HashSet<>()).add(q.immutable()); if (q.distManhattan(p) == 1) open.computeIfAbsent(o, k -> new HashSet<>()).add(q.immutable()); } StringBuilder b = new StringBuilder("left beside the tunnels:"); open.forEach((o, x) -> b.append(' ').append(o.key()).append(' ').append(x.size()).append(x.size() < 4 ? x.stream().map(BlockPos::toShortString).toList() : "")); b.append("; left within two blocks:"); near.forEach((o, x) -> b.append(' ').append(o.key()).append(' ').append(x.size())); return b.toString(); });
		String end = ctx.computeOnClient(c -> { Miner m = Miner.last; return printer.status + " | " + m.got(ore) + " " + ore.key() + " in " + game + " game s (" + String.format(Locale.ROOT, "%.1f", m.got(ore) * 3600.0 / Math.max(1, game)) + " an hour over all), at the level after tick " + deep[1] + ", tunnels " + m.rows + ", " + m.length + " blocks, dug " + m.pick.broken + ", torches " + m.pick.torches + ", plugs " + m.pick.plugs + ", leaks " + m.leaks + ", caves " + m.caves + ", alarms " + m.alarms + " | " + c.player.blockPosition().toShortString() + " | " + m.log; });
		System.out.println("BPINFO wild " + end); System.out.println("BPINFO truth " + left);
		check.is("wild_alive", low[0] > 0 && !end.contains("stopped"), "lowest health " + low[0]); check.is("wild_level", deep[0] <= -53 || part.length > 1 || ore != Ore.DIAMOND, "lowest " + deep[0]); check.is("wild_home", end.contains("home again"), end.split("\\|")[0]); check.is("wild_found", ctx.computeOnClient(c -> Miner.last.got(ore)) > 0, ore.key());
	}
}
