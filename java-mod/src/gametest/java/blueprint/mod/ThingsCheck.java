package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** logs/split.sh <file> ... : how a blueprint is split into things, without starting the game. */
final class ThingsCheck {
	public static void main(String[] files) throws Exception {
		net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap();
		for (String f : files) {
			Placement p = new Placement(Formats.read(Path.of(f)), Path.of(f), BlockPos.ZERO); p.update(); Map<BlockPos, BlockState> want = new HashMap<>(p.visible); Things t = new Things(want, () -> {});
			System.out.println(Path.of(f).getFileName() + ": " + want.size() + " blocks, " + t.order.size() + " things"); if (t.order.size() > 1) for (Things.Thing x : t.order) { Map<String, Integer> m = new TreeMap<>(); for (BlockPos c : x.cells) m.merge(want.get(c).getBlock().getName().getString(), 1, Integer::sum); System.out.println("    " + (x.number + 1) + " " + x + " " + m); }
		}
	}
}
