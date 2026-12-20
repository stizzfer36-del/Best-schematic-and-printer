package blueprint.mod;

import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * The blocks that are placed by the head: piston, observer, dispenser, dropper, each in all six directions. The server hangs from the moment the camera turns
 * until just after the click, so that it handles look and click in one go. Once with the old rule (click when the look is sent), where blocks must come out wrong,
 * or the check proves nothing; once with the new one, where none may. And without any hanging, to see what the new rule costs.
 */
public final class TurnCheck {
	public interface Check { void is(String name, boolean ok, Object detail); }
	public interface Hand { void give(); void start(); void to(BlockPos p); }
	public static volatile boolean hang; private static boolean armed, set; private static int since, rest, clicks, after, hangs; private static float yaw;
	private final ClientGameTestContext ctx; private final TestSingleplayerContext w; private final Check check; private final Hand hand;
	public TurnCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Check check, Hand hand) { this.ctx = ctx; this.w = w; this.check = check; this.hand = hand; }

	private static void watch(Minecraft mc) {
		if (mc.player == null) return; Printer pr = BlueprintMod.printer; float now = mc.player.getYRot(); boolean turns = Math.abs(Mth.wrapDegrees(now - yaw)) > 2; yaw = now; if (rest > 0) rest--;
		if (!armed || !pr.on()) { hang = false; return; }
		if (!hang) { if (turns && rest == 0) { hang = true; since = 0; after = -1; clicks = pr.clicks; hangs++; } return; }
		since++; if (after < 0 && pr.clicks > clicks) after = since; if (after >= 0 && since > after + 1 || since > 40) { hang = false; rest = 45; } // long enough for a click that does not ask; then time for one that does
	}

	public void run() {
		if (!set) { set = true; ctx.runOnClient(c -> ClientTickEvents.END_CLIENT_TICK.register(TurnCheck::watch)); }
		BlockPos at = ctx.computeOnClient(c -> c.player.blockPosition()); Printer pr = BlueprintMod.printer;
		try {
			int wrongBefore = one("before", at.offset(0, 0, 0), true, true); check.is("hang_old_rule_turns_blocks_wrong", wrongBefore > 0, wrongBefore + " of 24 wrong: this is the fault itself, made on purpose");
			int wrong = one("now", at.offset(40, 0, 0), false, true); check.is("hang_new_rule", wrong == 0, wrong + " of 24 wrong, " + pr.headWaits + " waited " + pr.headTicks + " ticks");
			int a = one("plain before", at.offset(80, 0, 0), true, false), b = one("plain now", at.offset(120, 0, 0), false, false); check.is("no_hang_new_rule", b == 0, b + " of 24 wrong (old rule " + a + "), " + pr.headWaits + " waited " + pr.headTicks + " ticks");
		} finally { hang = armed = false; pr.trusting = false; }
	}

	private int one(String name, BlockPos o, boolean trusting, boolean slow) {
		Blueprint bp = new Blueprint("turned", ".nbt"); int region = bp.region("main"), n = 0; List<BlockPos> above = new ArrayList<>(); Map<BlockPos, BlockState> want = new LinkedHashMap<>();
		for (Block b : List.of(Blocks.PISTON, Blocks.OBSERVER, Blocks.DISPENSER, Blocks.DROPPER)) for (Direction d : Direction.values()) {
			boolean up = (b == Blocks.OBSERVER ? d : d.getOpposite()) == Direction.UP; BlockPos p = new BlockPos(n % 6 * 3, up ? 2 : 0, n / 6 * 3); n++; // placed looking up: it hangs under a stone
			BlockState s = b.defaultBlockState().setValue(BlockStateProperties.FACING, d); bp.cells.put(p, new Blueprint.Cell(s, region)); want.put(o.offset(p), s); if (up) above.add(o.offset(p).above());
		}
		hand.to(o.offset(-4, 0, 1)); w.getServer().runCommand("clear @a"); for (BlockPos p : above) w.getServer().runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:stone"); ctx.waitTicks(10);
		ctx.runOnClient(c -> BlueprintMod.placement = new Placement(bp, BlueprintMod.dir.resolve("turned.nbt"), o)); hand.give(); Printer pr = BlueprintMod.printer; ctx.runOnClient(c -> { pr.trusting = trusting; pr.pick(Feel.Profile.FAST); pr.headWaits = pr.headTicks = 0; });
		hand.start(); hangs = 0; armed = slow; long t = Speed.now(); Map<BlockPos, BlockState> first = new LinkedHashMap<>();
		for (int i = 0; i < 4800 && pr.on(); i++) { ctx.waitTick(); w.getServer().runOnServer(s -> { var l = w.getConnection().getServerLevel(); for (BlockPos p : want.keySet()) if (!first.containsKey(p) && !l.getBlockState(p).isAir()) first.put(p, l.getBlockState(p)); }); }
		armed = hang = false; if (pr.on()) ctx.runOnClient(c -> pr.stop("test: too long")); ctx.waitTicks(5); List<String> bad = new ArrayList<>(); int none = 0;
		for (var e : want.entrySet()) { BlockState s = first.get(e.getKey()); if (s == null) none++; else if (s.getBlock() != e.getValue().getBlock() || s.getValue(BlockStateProperties.FACING) != e.getValue().getValue(BlockStateProperties.FACING)) bad.add(e.getValue().getBlock().getName().getString() + " " + e.getValue().getValue(BlockStateProperties.FACING) + " became " + s.getValue(BlockStateProperties.FACING)); }
		System.out.println("BPTURN " + name + ": " + String.format(Locale.ROOT, "%.1f s, ", (Speed.now() - t) / 1e9) + hangs + " hangs, " + pr.headWaits + " waited " + pr.headTicks + " ticks, clicks " + pr.clicks + ", not placed " + none + ", wrong at first " + bad + ", " + pr.status + " " + pr.problems);
		if (!trusting || !slow) check.is((slow ? "hang_" : "no_hang_") + (trusting ? "old" : "new") + "_rule_all_placed", none == 0, (24 - none) + "/24, " + pr.status); return bad.size();
	}
}
