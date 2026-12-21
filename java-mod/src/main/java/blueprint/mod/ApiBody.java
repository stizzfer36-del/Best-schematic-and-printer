package blueprint.mod;

import blueprint.mod.api.BodyApi;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.*;

/** Feet and eyes, with the walking and turning the Printer uses. */
final class ApiBody implements BodyApi {
	private final ApiContext c;
	private String way = "";
	ApiBody(ApiContext c) { this.c = c; }

	// ---- walking ----
	@Override public boolean walkTo(Position to) {
		Printer.Job j = c.act();
		boolean ok = j.reach(ApiKit.at(to));
		way = j.pr().way;
		return ok;
	}
	@Override public boolean walkNear(Position to, double within) {
		Printer.Job j = c.act();
		BlockPos t = ApiKit.at(to);
		double far = ApiKit.in(within, 1, 32, "within");
		if (j.feet().distSqr(t) <= far * far) return true;
		int radius = Math.min(128, j.feet().distManhattan(t) + 12);
		Planner.Flood f = Planner.flood(j.level, j.feet(), j.feet(), radius, null, 1, j::breathe);
		BlockPos best = null;
		for (BlockPos p : f.prev.keySet()) if (p.distSqr(t) <= far * far && Planner.standable(j.level, p) && (best == null || f.cost.get(p) < f.cost.get(best))) best = p;
		if (best == null) return walkTo(to); // not on foot alone: perhaps with a jump, a ladder or a swim
		j.reach(best);
		way = j.pr().way;
		return j.feet().distSqr(t) <= far * far;
	}
	@Override public Result follow(List<Position> path) {
		List<BlockPos> l = ApiKit.at(path, 256);
		int n = 0;
		for (BlockPos p : l) {
			if (!c.act().reach(p)) return new Result(false, n, "stopped before " + p.toShortString() + ": " + c.j.pr().way);
			n++;
		}
		way = c.act().pr().way;
		return ApiKit.ok(n, "");
	}
	@Override public boolean buildWayTo(Position to) {
		Printer.Job j = c.act();
		j.home = j.feet();
		Moves m = j.moves();
		m.mayPlace = j.spans = true;
		try {
			boolean ok = m.go(ApiKit.at(to));
			way = ok ? m.took : m.why;
			return ok;
		} finally {
			m.mayPlace = j.spans = false;
			if (!j.dead) j.raised = 0; // it may stay up here; climbDown finds the pillar again by the blocks that are written down
		}
	}
	@Override public boolean climbDown() {
		Printer.Job j = c.act();
		if (!j.pr().temporary.contains(j.feet().below())) return false;
		int y = j.feet().getY();
		j.raised = 99;
		j.lower();
		return j.feet().getY() < y;
	}
	@Override public boolean escape() { Printer.Job j = c.act(); if (j.home == null) j.home = j.feet(); return j.escape(); }
	@Override public boolean explore(int blocks) {
		Printer.Job j = c.act();
		int n = ApiKit.in(blocks, 8, 500, "blocks");
		boolean noHome = Tasks.radius > 0 && Tasks.home == null; // the queue's travel limit is measured from its home
		if (noHome) Tasks.home = j.feet();
		try {
			return c.knowing(true, () -> {
				Tasks.Task t = new Tasks.Task(Tasks.Kind.EXPLORE, "", n, 0, 1, null);
				t.goal = n;
				t.origin = j.feet();
				return Tasks.explore(j, t);
			});
		} finally { if (noHome) Tasks.home = null; }
	}
	@Override public String lastWay() { c.check(); return way == null ? "" : way; }

	// ---- looking ----
	private boolean turn(double yaw, double pitch) {
		Printer.Job j = c.act();
		return j.turn((float) yaw, (float) Math.clamp(pitch, -90, 90), 80, .3) < 1;
	}
	private boolean turnTo(Vec3 at) {
		Vec3 d = at.subtract(c.act().mc.player.getEyePosition());
		return d.length() > .05 && turn(Printer.Job.yaw(d.x, d.z), Printer.Job.pitch(d));
	}
	@Override public boolean lookAt(Position block) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(block);
		if (!j.level.hasChunkAt(p)) return false;
		Pick.Aim a = j.miner.pick.see(p);
		return a != null && turn(a.yaw(), a.pitch()) && j.aimed(p, 3);
	}
	@Override public boolean lookAt(Position block, String face) {
		Printer.Job j = c.act();
		BlockPos p = ApiKit.at(block);
		Direction d = ApiKit.side(face);
		if (!j.level.hasChunkAt(p)) return false;
		var shape = j.level.getBlockState(p).getShape(j.level, p);
		if (shape.isEmpty()) return false;
		AABB b = shape.bounds().move(p);
		Vec3 mid = b.getCenter();
		Vec3 at = new Vec3(mid.x + d.getStepX() * b.getXsize() / 2, mid.y + d.getStepY() * b.getYsize() / 2, mid.z + d.getStepZ() * b.getZsize() / 2);
		return turnTo(at) && j.aimed(h -> h.getBlockPos().equals(p) && h.getDirection() == d, 3);
	}
	@Override public boolean lookAt(Point p) {
		if (p == null) throw new IllegalArgumentException("a point is missing");
		ApiKit.in(p.x(), -3e7, 3e7, "x");
		ApiKit.in(p.y(), -2048, 2048, "y");
		ApiKit.in(p.z(), -3e7, 3e7, "z");
		return turnTo(new Vec3(p.x(), p.y(), p.z()));
	}
	@Override public boolean face(double yaw, double pitch) { return turn(ApiKit.in(yaw, -360, 360, "yaw"), ApiKit.in(pitch, -90, 90, "pitch")); }
	@Override public boolean turnBy(double yaw, double pitch) {
		var p = c.act().mc.player;
		return turn(p.getYRot() + ApiKit.in(yaw, -360, 360, "yaw"), p.getXRot() + ApiKit.in(pitch, -180, 180, "pitch"));
	}
	@Override public boolean track(int entityId, int ticks) {
		Printer.Job j = c.act();
		ApiKit.in(ticks, 1, 200, "ticks");
		for (int n = 0; n < ticks; n++) {
			Entity e = entity(j, entityId);
			if (e == null || !j.mc.player.hasLineOfSight(e)) { j.ease(); return false; }
			Vec3 d = e.getBoundingBox().getCenter().subtract(j.mc.player.getEyePosition());
			j.look(Printer.Job.yaw(d.x, d.z), Printer.Job.pitch(d));
			j.tick();
		}
		j.ease();
		return true;
	}
	/** Null when it is gone. */
	static Entity entity(Printer.Job j, int id) {
		for (Entity e : j.level.entitiesForRendering()) if (e.getId() == id && e.isAlive()) return e;
		return null;
	}
	@Override public Target target() {
		var p = c.player();
		if (!(c.mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK) return null;
		return new Target(ApiKit.pos(h.getBlockPos()), ApiKit.side(h.getDirection()), h.getLocation().distanceTo(p.getEyePosition()));
	}

	// ---- keys ----
	private KeyMapping key(Input i) {
		if (i == null) throw new IllegalArgumentException("an input is missing");
		var o = c.mc.options;
		return switch (i) { case FORWARD -> o.keyUp; case BACK -> o.keyDown; case LEFT -> o.keyLeft; case RIGHT -> o.keyRight; case JUMP -> o.keyJump; case SNEAK -> o.keyShift; case SPRINT -> o.keySprint; };
	}
	@Override public void hold(Input input) { c.act().hold(key(input)); }
	@Override public void release(Input input) { c.act().release(key(input)); }
	@Override public void releaseAll() { c.act().releaseAll(); }
	@Override public Set<Input> held() {
		Printer.Job j = c.act();
		Set<Input> s = EnumSet.noneOf(Input.class);
		for (Input i : Input.values()) if (j.held.contains(key(i))) s.add(i);
		return Collections.unmodifiableSet(s);
	}
	@Override public void jump() { c.act().click(c.mc.options.keyJump); }
	@Override public void stop() { c.act().moves().settle(); }
	/** Degrees between the view now and there. */
	static double off(net.minecraft.client.player.LocalPlayer p, double yaw, double pitch) { return Math.hypot(Mth.wrapDegrees(yaw - p.getYRot()), pitch - p.getXRot()); }
}
