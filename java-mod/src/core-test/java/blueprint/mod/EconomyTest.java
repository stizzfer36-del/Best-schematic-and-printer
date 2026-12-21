package blueprint.mod;

import static blueprint.mod.core.Check.*;
import java.util.*;

public final class EconomyTest {
	private static Economy.Task first(String id, int need, double cost, int can, double balance, double perHour, Set<String> cannot) {
		return Economy.plan(Map.of(id, need), Map.of(id, cost / can), Map.of(id, cost), Map.of(id, can), Map.of(), Map.of(), Set.of(), balance, perHour, cannot, true, Set.of()).getFirst();
	}
	public static void main(String[] a) {
		for (String s : List.of("minecraft:dirt", "minecraft:cobblestone", "minecraft:oak_log", "minecraft:dark_oak_planks", "minecraft:stone_brick_slab", "minecraft:spruce_trapdoor", "minecraft:glass")) that(Economy.gathered(s), s);
		for (String s : List.of("minecraft:redstone", "minecraft:glowstone", "minecraft:lodestone", "minecraft:grindstone", "minecraft:stonecutter", "minecraft:redstone_torch", "minecraft:tinted_glass", "minecraft:nautilus_shell", "minecraft:end_stone", "minecraft:iron_ingot")) that(!Economy.gathered(s), s);
		// the reported fault: a dear lot of cobblestone that only the balance would have stopped
		same(Economy.Kind.HARVEST, first("minecraft:cobblestone", 640, 90_000, 640, 1_000_000, 0, Set.of()).kind(), "no known income: dig it");
		same(Economy.Kind.HARVEST, first("minecraft:dirt", 64, 500, 64, 1_000_000, 20_000, Set.of()).kind(), "51 s of digging is worth 284, not 500");
		same(Economy.Kind.BUY, first("minecraft:dirt", 64, 200, 64, 1_000_000, 20_000, Set.of()).kind(), "but it is worth 200");
		same(Economy.Kind.BUY, first("minecraft:oak_log", 64, 900, 64, 1_000_000, 0, Set.of("minecraft:oak_log")).kind(), "tried and not to be had: bought");
		same(Economy.Kind.BUY, first("minecraft:redstone", 64, 900, 64, 1_000_000, 0, Set.of()).kind(), "redstone is not stone");
		same(Economy.Kind.HARVEST, first("minecraft:redstone", 64, 900, 64, 5_500, 0, Set.of()).kind(), "the reserve stays");
		near(0, Economy.perHour(100_000, 5), 0, "five seconds at the sell screen are no hourly income");
		near(298_755, Economy.perHour(100_000, 1_205), 1, "20 minutes of work and 5 seconds of selling");
		done(EconomyTest.class);
	}
}
