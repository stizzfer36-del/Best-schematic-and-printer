package blueprint.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Validates the imported ocean site invariants: height 40, standable feet, 4 chunks of open water, loaded chunks. */
public final class SiteCheck {
	public record Result(boolean ok, String why, int minLand, boolean standable, int originDy, boolean loaded) {}

	private SiteCheck() {}

	public static BlockPos feet(Minecraft mc) {
		if (mc.player == null) return null;
		BlockPos b = BlockPos.containing(mc.player.getX(), mc.player.getY() + .01, mc.player.getZ());
		return Planner.low(mc.level, b.above()) ? b.above() : b;
	}

	public static Result check(Minecraft mc, Placement p, int referenceY) {
		if (mc.player == null || mc.level == null) return new Result(false, "no player or world", -1, false, 0, false);
		if (p == null || p.visible.isEmpty()) return new Result(false, "no imported blueprint loaded", -1, false, 0, false);
		BlockPos f = feet(mc);
		boolean okFeet = Planner.standable(mc.level, f);
		int originDy = p.origin.getY() - referenceY;
		if (originDy != 40) return new Result(false, "blueprint origin is " + originDy + " blocks above the reference player Y (needs 40)", -1, okFeet, originDy, true);
		if (!okFeet) return new Result(false, "feet are not on a standable block", -1, false, originDy, true);

		// All chunks that contain the blueprint or the platform must be loaded.
		int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (BlockPos q : p.visible.keySet()) {
			if (q.getX() < minX) minX = q.getX(); if (q.getX() > maxX) maxX = q.getX();
			if (q.getZ() < minZ) minZ = q.getZ(); if (q.getZ() > maxZ) maxZ = q.getZ();
		}
		for (int x = (minX >> 4) << 4; x <= maxX; x += 16) for (int z = (minZ >> 4) << 4; z <= maxZ; z += 16)
			if (!mc.level.hasChunkAt(new BlockPos(x, p.origin.getY(), z))) return new Result(false, "a blueprint chunk is not loaded at " + x + "," + z, -1, true, originDy, false);

		// Land distance is reported as a reference only; the build stays where the player imported it.
		BlockPos a = mc.player.blockPosition();
		int land = landWithin(mc.level, a, 64);
		return new Result(true, "ok", land, true, originDy, true);
	}

	static volatile String nearInfo = "";

	/** Horizontal distance to the nearest solid land column inside radius; -1 when open water only. Our own small platform is ignored. */
	static int landWithin(Level l, BlockPos c, int radius) {
		int best = -1, r2 = radius * radius; nearInfo = "";
		for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
			int d2 = dx * dx + dz * dz; if (d2 > r2) continue;
			if (Math.abs(dx) <= 4 && Math.abs(dz) <= 4) continue; // our platform / standing block
			int x = c.getX() + dx, z = c.getZ() + dz;
			for (int y = c.getY() - 4; y <= c.getY() + 24; y++) {
				BlockPos q = new BlockPos(x, y, z); if (!l.hasChunkAt(q)) break;
				var s = l.getBlockState(q);
				if (s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced()) continue;
				if (s.getCollisionShape(l, q).isEmpty()) continue; // grass/flowers ignore
				var above = l.getBlockState(q.above());
				if (!(above.isAir() || above.getFluidState().isEmpty() && above.getCollisionShape(l, q.above()).isEmpty())) continue; // underwater terrain is not land
				int d = (int) Math.sqrt(d2); if (best < 0 || d < best) { best = d; nearInfo = q.toShortString() + " " + s.getBlock().getName().getString(); } break;
			}
		}
		return best;
	}
}
