package blueprint.mod;

import blueprint.mod.core.run.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * Breaks blocks of the work while the feet are still walking to it, as a player does: the button goes down as soon as the crosshair is on the block, and stays down until it is gone or the walk is over.
 * Only blocks it was given, only while the caller's own check allows each of them, and never one that the way goes over. It begins only when the block stays in reach and in view long enough, or when the walk ends where it can be reached.
 */
final class OnTheWay {
	/** Blocks looked at for one choice, and ticks looked ahead. */
	private static final int LOOKS = 12, AHEAD = 40;
	private final Printer.Job j;
	private List<BlockPos> targets, way;
	private Predicate<BlockPos> may;
	private BiConsumer<BlockPos, BlockState> gone;
	private Set<BlockPos> floor;
	private BlockPos now;
	private BlockState was;
	private int at, lost;
	/** The view, the button and the place in the hotbar, for as long as it is at a block. */
	private Inputs.Claim mine;
	private final Inputs.Told told = new Inputs.Told() {
		@Override public void lost(Set<Inputs.Channel> what, String by) { now = null; lost = 0; lostAt = j.age; j.release(j.mc.options.keyAttack); }
		@Override public void back() { lookAt = 0; } // everything is looked at again, at once
	};
	private long lookAt, began, lostAt;
	private boolean inside;
	/** Blocks broken like this in this job. */
	int broken;
	OnTheWay(Printer.Job j) { this.j = j; }

	/** After a walk: the block it had begun and not finished, with the button still down on it. Asked once; null when there is none. */
	BlockPos held() { BlockPos b = now; now = null; return b; }
	/**
	 * Walks there like Job.walk and breaks what it can on the way. may: asked again in every tick, before the button is down. gone: told about each block that is gone, with what it was.
	 * After it the button may still be down, on held(): the caller goes on with exactly that block, or lets go.
	 */
	boolean walk(BlockPos to, Planner.Flood f, List<BlockPos> blocks, Predicate<BlockPos> allowed, BiConsumer<BlockPos, BlockState> done) {
		List<BlockPos> path = f.path(to);
		if (now != null) drop();
		if (path == null) return false;
		if (blocks.isEmpty() || targets != null || inside) return j.walk(to, f);
		targets = new ArrayList<>(blocks);
		may = allowed;
		gone = done;
		way = new ArrayList<>(path);
		way.add(0, f.from);
		floor = new HashSet<>();
		for (BlockPos c : way) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) { // the straight line between two corners also goes over cells beside the way
			BlockPos q = c.offset(x, 0, z);
			if (x == 0 && z == 0 || f.contains(q)) floor.add(q.below());
		}
		at = lost = 0;
		lookAt = 0;
		boolean ok = false;
		try {
			ok = j.walk(to, f);
			return ok;
		} finally {
			BlockPos last = now;
			targets = null;
			end(); // a button that is still down belongs to the caller now
			if (!j.dead && !(ok && last != null && j.gather.hit(last) && allowed.test(last))) { j.release(j.mc.options.keyAttack); now = null; }
		}
	}

	/** Called in every tick of the job. */
	void tick() {
		if (targets == null || inside || j.dead) return;
		var p = j.mc.player;
		if (j.fight.busy() || j.miner.perils.acting() || j.inventory || j.mc.gui.screen() != null || p.isUsingItem() || j.held.contains(j.mc.options.keyUse)) { if (now != null) drop(); return; } // a button that somebody else holds down now stays his
		if (mine != null && mine.open() && !mine.on()) { // somebody else has the view or the hands: it goes on when they are free again
			if (j.actor != mine.under || j.age - lostAt < 3) return;
			end(); // only the walk itself, which looks about: it does not wait for that
		}
		while (at + 1 < way.size() && near(way.get(at + 1)) <= near(way.get(at))) at++;
		if (now != null && j.level.getBlockState(now).getBlock() != was.getBlock()) { finish(); if (j.dead || targets == null) return; }
		if (now != null && !still(now)) drop();
		if (now == null && j.age >= lookAt) { lookAt = j.age + 2; choose(); }
		if (now == null) { end(); return; }
		Planner.Click c = Planner.line(j.level, p, now, j.feet(), p.getEyePosition());
		if (c == null) { j.as(mine, () -> j.release(j.mc.options.keyAttack)); if (++lost > 4) drop(); return; }
		lost = 0;
		j.rested = j.age; // the walk leaves the view alone for some ticks
		j.digging = now;
		j.as(mine, () -> { j.look(c.yaw(), c.pitch()); j.set(j.mc.options.keyAttack, on(now)); });
		if (j.age - began > 900) drop();
	}
	private double near(BlockPos c) { return Math.hypot(c.getX() + .5 - j.mc.player.getX(), c.getZ() + .5 - j.mc.player.getZ()); }
	private boolean still(BlockPos p) { return !floor.contains(p) && !p.equals(j.feet().below()) && may.test(p) && tool(j.level.getBlockState(p)); }
	/** The tool for it is in the hand already: nothing is changed on the way. */
	private boolean tool(BlockState s) {
		ItemStack hand = j.mc.player.getMainHandItem();
		if (!Tasks.allowed(hand) || Care.worn(hand)) return false;
		int best = j.miner.pick.tool(s);
		if (best < 0) return !s.requiresCorrectToolForDrops();
		ItemStack t = j.bag().get(best);
		return best == j.mc.player.getInventory().getSelectedSlot() || t.getItem() == hand.getItem() || !t.isDamageableItem() && (!s.requiresCorrectToolForDrops() || hand.isCorrectToolForDrops(s));
	}
	/** The crosshair is on it now, and after the coming step of the feet it still is: otherwise the button would start on the block behind it. */
	private boolean on(BlockPos p) {
		if (!j.gather.hit(p)) return false;
		var me = j.mc.player;
		Model.State s = j.pr().track.model(j.mc).now().step(Model.keys(j.mc), me.getYRot(), me.getXRot());
		Vec3 eye = new Vec3(s.x(), s.y() + s.eye(), s.z()), to = eye.add(Vec3.directionFromRotation(me.getXRot(), me.getYRot()).scale(Planner.REACH));
		BlockHitResult h = j.level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, me));
		return h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(p);
	}
	private void drop() {
		now = null;
		lost = 0;
		end();
		j.release(j.mc.options.keyAttack);
	}
	private void end() { if (mine != null) mine.close(); mine = null; }

	/** The block that can be begun first. */
	private void choose() {
		var p = j.mc.player;
		if (!p.onGround()) return;
		BlockPos end = way.getLast();
		List<double[]> corners = new ArrayList<>();
		for (int i = Math.min(at + 1, way.size() - 1); i < way.size(); i++) corners.add(Ways.point(way.get(i)));
		double speed = Math.max(p.getDeltaMovement().horizontalDistance(), j.feel().gait() > 0 ? .26 : .21);
		List<double[]> ahead = Together.ahead(new double[]{p.getX(), p.getY(), p.getZ()}, corners, speed, AHEAD);
		boolean ends = Together.over(ahead) >= 0;
		boolean climbs = false;
		for (int i = at; i + 1 < way.size() && near(way.get(i)) < 6; i++) climbs |= way.get(i + 1).getY() != way.get(i).getY();
		Vec3 last = Vec3.atBottomCenterOf(end).add(0, 1.62, 0);
		double left = near(end), rate = Math.max(3, j.feel().turn() / 20.0);
		List<BlockPos> l = new ArrayList<>();
		for (BlockPos t : targets) if (Vec3.atCenterOf(t).distanceToSqr(p.getEyePosition()) < 81) l.add(t);
		l.sort(Comparator.comparingDouble(t -> Vec3.atCenterOf(t).distanceToSqr(p.getEyePosition())));
		BlockPos best = null;
		int soon = 7; // nothing is lined up longer than this before it can begin
		for (int i = 0; i < Math.min(LOOKS, l.size()); i++) {
			BlockPos t = l.get(i);
			if (j.level.getBlockState(t).isAir() || !still(t)) continue;
			BlockState s = j.level.getBlockState(t);
			Vec3 c = Vec3.atCenterOf(t);
			Vec3 d = c.subtract(p.getEyePosition());
			double turn = Math.hypot(net.minecraft.util.Mth.wrapDegrees(Printer.Job.yaw(d.x, d.z) - p.getYRot()), Printer.Job.pitch(d) - p.getXRot());
			if (left > 5 && at + 1 < way.size()) { // on a longer way it keeps running: nothing beside or behind it
				double go = Printer.Job.yaw(way.get(at + 1).getX() + .5 - p.getX(), way.get(at + 1).getZ() + .5 - p.getZ());
				if (Math.abs(net.minecraft.util.Mth.wrapDegrees(Printer.Job.yaw(d.x, d.z) - go)) > 60) continue;
			}
			int work = Game.ticksNow(p, p.getMainHandItem(), s, j.level) * (climbs ? 2 : 1); // off the ground it takes five times as long
			boolean stays = Planner.line(j.level, p, t, end, last) != null;
			boolean[] can = new boolean[ahead.size()];
			boolean seen = false;
			for (int n = 0; n < can.length; n++) {
				if (n % 3 == 0 || n == can.length - 1) {
					double[] a = ahead.get(n);
					seen = Planner.line(j.level, p, t, BlockPos.containing(a[0], a[1] + .01, a[2]), new Vec3(a[0], a[1] + 1.62, a[2])) != null;
				}
				can[n] = seen;
			}
			int when = Together.begin(can, (int) Math.ceil(turn / rate) + 1, work, stays && ends);
			if (when >= 0 && when < soon) { soon = when; best = t; }
		}
		if (best == null) return;
		if (mine == null || !mine.on()) {
			end();
			mine = j.beside("break on the way", told, Inputs.Channel.LOOK, Inputs.Channel.HAND_ATTACK, Inputs.Channel.SLOT);
			if (mine == null) return;
		}
		now = best;
		was = j.level.getBlockState(best);
		lost = 0;
		began = j.age;
		j.say("break on the way", Printer.name(was) + " at " + best.toShortString());
	}

	/** It is gone. What was behind it is looked at at once, and lava or water shut out before the feet go on. */
	private void finish() {
		BlockPos p = now;
		BlockState s = was;
		now = null;
		targets.remove(p);
		if (!j.level.getBlockState(p).getCollisionShape(j.level, p).isEmpty()) { drop(); return; } // something else fell into its place
		broken++;
		inside = true;
		try {
			j.sight.touch(p);
			j.sight.into(j.mc, p);
			if (j.miner.pick.leak(p) != null) {
				j.release(j.mc.options.keyAttack);
				j.halt();
				j.stopped(5);
				j.miner.pick.calm(p);
				j.aiming = false;
			}
			gone.accept(p, s);
		} finally { inside = false; }
		choose();
		if (now == null) drop();
	}
}
