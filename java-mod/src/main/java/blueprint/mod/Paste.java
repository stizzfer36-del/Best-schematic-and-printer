package blueprint.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Paste: the whole blueprint appears at once, like /fill or a structure block would do it.
 * Only in the player's own single-player world and only in Creative, where he could do the same with commands.
 * Never on a server, a Realm or a LAN world that others joined. Lowest layer first, so that sand and water land as planned; a few thousand blocks per tick, so the game does not freeze.
 */
public final class Paste {
	private Paste() { }
	static final int PER_TICK = 4000; private static volatile Runnable job; private static boolean hooked;
	/** Null when it may paste here, otherwise why not. */
	public static String why(Minecraft mc) {
		if (mc.player == null || mc.level == null) return "no world is open";
		if (mc.getSingleplayerServer() == null) return "only in your own single-player world";
		if (mc.getSingleplayerServer().isPublished()) return "not while the world is open to LAN";
		if (!mc.player.isCreative()) return "only in Creative";
		return null;
	}
	/** Starts the paste on the server of this world. The answer comes as a menu line. */
	public static String start(Minecraft mc, Placement p) {
		String no = why(mc); if (no != null) return "Paste: " + no; if (p == null || p.visible.isEmpty()) return "Paste: import a blueprint first";
		BlueprintMod.printer.stop("pasted instead");
		List<Map.Entry<BlockPos, BlockState>> all = new ArrayList<>(p.visible.entrySet()); for (BlockPos a : p.air) all.add(Map.entry(a, Blocks.AIR.defaultBlockState()));
		all.sort(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()).thenComparing(e -> e.getValue().isAir() ? 0 : 1));
		var server = mc.getSingleplayerServer(); var dim = mc.level.dimension(); int total = all.size();
		if (!hooked) { hooked = true; net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(s -> { Runnable r = job; if (r != null) r.run(); }); }
		int[] at = {0}, skipped = {0};
		job = () -> {
			ServerLevel l = server.getLevel(dim); if (l == null) { job = null; return; }
			for (int n = 0; n < PER_TICK && at[0] < total; n++, at[0]++) { var e = all.get(at[0]); if (l.isLoaded(e.getKey())) l.setBlock(e.getKey(), e.getValue(), 2 | 16); else skipped[0]++; }
			if (at[0] >= total) { job = null; int left = skipped[0]; mc.execute(() -> MenuScreen.say(List.of("Pasted " + (total - left) + " blocks." + (left > 0 ? " " + left + " lie in chunks that are not loaded: stand closer and paste again." : "")))); }
		};
		return "Pasting " + total + " blocks...";
	}
}
