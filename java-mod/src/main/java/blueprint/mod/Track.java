package blueprint.mod;

import blueprint.mod.core.run.Corrections;
import java.util.*;
import net.minecraft.client.Minecraft;

/**
 * Every tick while the Printer is ON: what the model said would happen against what happened. Also answers "was I knocked off course?".
 * before(): the keys for this tick are down, the game has not moved the character yet. after(): it has.
 */
public final class Track {
	/** More than this, in blocks or blocks per tick, is not our own doing: a push, a knock, a block that moved, the server putting us back. */
	static final double LIMIT = .08;
	/** keys: what it counts on being held, one per tick; null: says where it ends whatever is pressed. Pressed or turned otherwise, the promise is void: that is a new decision, not a wrong prediction. */
	private record Promise(String kind, int in, long due, Model.State will, int[] keys, float yaw) {}
	private Model model, own; private Model.State will, last; private final List<Promise> promises = new ArrayList<>(); private long tick; private int keys;
	/** The last tick as text: kind of motion, blocks per second, position error, speed error, what came from outside, then every promise that fell due (kind:ticks ahead:error). Tabs between. */
	public volatile String row = "-\t0\t0\t0\t0\t";
	public int voided, knocks; public boolean knocked; public String how = "";
	/** Per kind of motion and distance ahead: all position errors. */
	public final Map<String, List<Double>> errors = new TreeMap<>(); public final List<String> large = new ArrayList<>();

	Model model(Minecraft mc) { if (model == null || !model.fits(mc)) { model = new Model(mc); last = will = null; promises.clear(); } return model; }
	/** Not the planner's: that one may be in the middle of something when a long plan gives the frame back. */
	private Model mine(Minecraft mc) { if (own == null || !own.fits(mc)) own = new Model(mc); return own; }
	/** The next tick may turn out otherwise than the model says, by our own doing (a meal begins or ends): it is not taken for a push. */
	void unsure() { unsure = true; }
	private boolean unsure;
	void reset() { unsure = false; last = will = null; promises.clear(); slide = leap = null; knocked = false; }

	void before(Minecraft mc) {
		Model.State s = Model.of(mc.player); outside = last == null ? 0 : Math.max(s.off(last), s.vOff(last)); if (outside > LIMIT) knock("from outside, " + round(outside) + " between two ticks");
		keys = Model.keys(mc); will = mine(mc).now().step(keys, mc.player.getYRot(), mc.player.getXRot());
	}
	private double outside;
	/** Set for the length of one planned step (Moves). */ double fall=2.9;
	String unsafe(Minecraft mc){
		var m=mine(mc);m.fall=fall;String near=m.danger(Model.keys(mc));if(!near.isEmpty())return near; // the edge first: only that answer presses the crouch key
		if(tick%4==0)for(var b:mine(mc).explosions()){
			if(b.tick()<=40&&b.center().distanceTo(mc.player.position())<b.radius())return "TNT blast predicted in "+b.tick()+" ticks";
		}
		return "";
	}
	void after(Minecraft mc) {
		if (will == null) return; tick++; Model.State s = Model.of(mc.player); if (unsure) { unsure = false; promises.clear(); slide = leap = null; last = s; return; } double p = s.off(will), v = s.vOff(will); String k = kind(s, keys); add(k + " 1", p);
		StringBuilder b = new StringBuilder(k).append('\t').append(round(s.speed() * 20)).append('\t').append(fine(p)).append('\t').append(fine(v)).append('\t').append(fine(outside)).append('\t');
		if (knocked) promises.clear();
		for (Iterator<Promise> it = promises.iterator(); it.hasNext(); ) { Promise q = it.next(); if (q.keys != null && q.due >= tick) { int w = q.keys[(int) (tick - q.due + q.in - 1)]; if (w != keys || (w & 15) != 0 && Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - q.yaw)) > .01) { it.remove(); voided++; continue; } } if (q.due > tick) continue; it.remove(); double e = s.off(q.will); add(q.kind + " " + q.in, e); b.append(q.kind).append(':').append(q.in).append(':').append(fine(e)).append(' '); if (e > LIMIT && large.size() < 80) large.add(q.kind + " " + q.in + " ahead off " + round(e) + " will " + q.will + " is " + s); }
		row = b.toString(); if (p > LIMIT || v > LIMIT) { knock("not as predicted, " + round(p) + " blocks and " + round(v) + " per tick"); } if ((p > .01 || v > .01) && large.size() < 80) large.add("tick " + tick + " " + k + " keys " + keys + " yaw " + mc.player.getYRot() + " off " + fine(p) + " v " + fine(v) + " will " + will + " is " + s); last = s;
		watch(mc, s);
	}
	/** A slide or a jump under way. x, z: where it began. will: where the model ends it. keys for the first "hold" ticks after the jump, then none. used: the factor in force when it was decided. */
	private record Watch(String kind, String ground, double x, double z, Model.State will, long from, int keys, int hold, float yaw, double used) {
		/** Blocks from the start towards the place the model named. */
		double along(double tx, double tz) { double dx = will.x() - x, dz = will.z() - z, l = Math.hypot(dx, dz); return ((tx - x) * dx + (tz - z) * dz) / l; }
		double length() { return along(will.x(), will.z()); }
	}
	private static final int HANDS = 15 | Model.JUMP;
	private Watch slide, leap;
	/** The ground under the feet, by the name the corrections know it by. */
	private static String ground(Minecraft mc) {
		var p = mc.player; var c = net.minecraft.core.BlockPos.containing(p.getX(), p.getY() + .01, p.getZ()); boolean water = p.isInWater();
		for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) { var q = c.relative(d); water |= mc.level.getFluidState(q).is(net.minecraft.tags.FluidTags.WATER) || mc.level.getFluidState(q.below()).is(net.minecraft.tags.FluidTags.WATER); }
		var on = mc.level.getBlockState(net.minecraft.core.BlockPos.containing(p.getX(), p.getY() - .500001, p.getZ())).getBlock(); // the block the game takes the grip from
		return Corrections.ground(water, p.isCrouching(), on.getFriction(), on.getSpeedFactor(), p.getY() - Math.floor(p.getY()));
	}
	/** What experience makes of a slide ("stop") or jump ("up", "hop", "gap") that the model says carries this far from here: 1 while nothing is known. */
	double longer(Minecraft mc, String kind, double dx, double dz) { return Mind.moves.factor(kind, ground(mc), Math.hypot(dx, dz)); }
	/** The movement keys are let go this tick (keys: crouch or none): remembers where the model says it comes to rest. */
	void slides(Minecraft mc, int keys) {
		if (slide != null || !mc.player.onGround()) return;
		Model.State s = Model.of(mc.player), to = mine(mc).now().rest(keys, mc.player.getYRot(), 14);
		double dx = to.x() - s.x(), dz = to.z() - s.z();
		if (Math.hypot(dx, dz) < Corrections.SHORT || !to.ground()) return;
		slide = new Watch("stop", ground(mc), s.x(), s.z(), to, tick, 0, 0, 0, longer(mc, "stop", dx, dz));
	}
	/** It jumps this tick: these keys are held for "hold" ticks more, then none. Remembers where the model lands. */
	void leaps(Minecraft mc, String kind, int keys, int hold) {
		if (!mc.player.onGround()) return;
		int go = keys & ~Model.JUMP; float yaw = mc.player.getYRot(), pitch = mc.player.getXRot(); Model m = mine(mc).now(); Model.State s = Model.of(mc.player), to = m.step(go | Model.JUMP, yaw, pitch);
		for (int i = 0; i < 40 && !to.ground(); i++) to = m.step(i < hold ? go : 0, yaw, pitch);
		double dx = to.x() - s.x(), dz = to.z() - s.z();
		if (Math.hypot(dx, dz) < Corrections.SHORT || !to.ground()) return;
		leap = new Watch(kind, ground(mc), s.x(), s.z(), to, tick, go, hold, yaw, longer(mc, kind, dx, dz));
	}
	/** Compares what is under way with where it ends. Other keys, a push, a wall or water: that says nothing about the model. */
	private void watch(Minecraft mc, Model.State s) {
		if (knocked || s.water() || s.climb() || s.bumped()) { slide = leap = null; return; }
		if (slide != null) {
			Watch w = slide;
			if ((keys & HANDS) != 0 || tick - w.from > 80 || Math.abs(s.y() - w.will.y()) > .1) slide = null;
			else if (s.ground() && s.speed() < .003) { slide = null; Mind.moves.add(w.kind, w.ground, w.length(), w.along(s.x(), s.z()), w.used); }
		}
		if (leap != null) {
			Watch w = leap; int n = (int) (tick - w.from), want = n <= w.hold + 1 ? w.keys : 0, held = 15 | Model.SNEAK; // the first tick is the jump itself; sprinting goes on without its key
			if ((keys & held) != (want & held) || want != 0 && Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - w.yaw)) > 3 || n > 60) leap = null;
			else if (n > 1 && s.ground()) { leap = null; if (Math.abs(s.y() - w.will.y()) < .1) Mind.moves.add(w.kind, w.ground, w.length(), w.along(s.x(), s.z()), w.used); else if (s.y() < w.will.y() && w.kind.equals("gap")) Mind.moves.miss(w.kind, w.ground, w.used); }
		}
	}
	private void add(String k, double e) { var l = errors.computeIfAbsent(k, x -> new ArrayList<>()); if (l.size() < 20_000) l.add(e); } // enough for a table, and it does not grow all day
	private void knock(String why) { if (!knocked) { knocks++; how = why; } knocked = true; promises.clear(); }
	/** Read and forget. */
	boolean takeKnock() { boolean k = knocked; knocked = false; return k; }
	/** From the state before this tick: with these keys held the character will be here in 5 and in 10 ticks. */
	void promise(Minecraft mc, String kind, int keys) { Model m = mine(mc).now(); float y = mc.player.getYRot(), x = mc.player.getXRot(); int[] k = new int[10]; for (int i = 1; i <= 10; i++) { Model.State s = m.step(k[i - 1] = keys, y, x); if (i == 5 || i == 10) promises.add(new Promise(kind, i, tick + i, s, k, y)); } }
	void promise(String kind, int in, Model.State will) { promises.add(new Promise(kind, in, tick + in, will, null, 0)); }
	static String kind(Model.State s, int k) {
		if (s.water()) return "water"; if (s.climb()) return "climb"; if (!s.ground()) return s.vy() > 0 ? "jump" : "fall"; boolean go = (k & 15) != 0;
		return !go ? s.speed() > .003 ? "stop" : "stand" : s.crouched() ? "sneak" : s.sprinting() ? "sprint" : "walk";
	}
	static String round(double d) { return String.format(Locale.ROOT, "%.3f", d); } static String fine(double d) { return String.format(Locale.ROOT, "%.6f", d); }
	/** kind, how many, average, 95 %, worst. */
	public String table() { StringBuilder b = new StringBuilder(); errors.forEach((k, l) -> { double[] d = l.stream().mapToDouble(x -> x).sorted().toArray(); b.append(k).append('\t').append(d.length).append('\t').append(fine(Arrays.stream(d).average().orElse(0))).append('\t').append(fine(d[(int) (d.length * .95)])).append('\t').append(fine(d[d.length - 1])).append('\n'); }); return b.toString(); }
}
