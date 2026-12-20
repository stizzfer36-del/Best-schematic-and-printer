package blueprint.mod;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;

/** How long the Printer thinks about a goal that only building reaches, and about one that nothing reaches: ticks, and the longest single tick in ms. The building itself needs a server. */
final class Pillar {
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig r = new Rig(); Path dir = Files.createTempDirectory("rig"); Permission perm = new Permission(dir.resolve("p.json")); perm.arrive(new Permission.Place("rig", true)); perm.set(true); BlueprintMod.care = new Care(dir.resolve("care.json"));
		Printer pr = new Printer(perm, dir.resolve("log.jsonl")); for (String s : Courses.CLEAR) r.cmd(s); r.level.fill(-70, -61, -70, 70, -61, 70, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState()); // as wide as a real field
		for (int t = 0; t < 4; t++) for (int dirt : new int[]{64, 0}) {
			r.keys(0); r.place(.5, -60, .5); r.mc.player.getInventory().setItem(5, dirt > 0 ? new ItemStack(Items.DIRT, dirt) : ItemStack.EMPTY); for (int i = 0; i < 5; i++) r.tick(); pr.go(new BlockPos(0, -56, 0), true); long worst = 0, all = System.nanoTime(); int n = 0;
			while (pr.on() && n < 3000 && !pr.doing.startsWith("pillar") && !pr.doing.startsWith("way")) { long s = System.nanoTime(); pr.tick(r.mc, true); r.tick(); pr.tick(r.mc, false); worst = Math.max(worst, System.nanoTime() - s); n++; }
			System.out.printf(Locale.ROOT, "dirt %d: thought for %d ticks, %.0f ms, longest tick %.0f ms, then: %s / %s%n", dirt, n, (System.nanoTime() - all) / 1e6, worst / 1e6, pr.doing, pr.status); if (pr.on()) pr.stop("enough");
		}
	}
}
