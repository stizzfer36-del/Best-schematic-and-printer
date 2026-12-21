package blueprint.mod;

import blueprint.mod.api.BodyApi.Input;
import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.PredictApi;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Model, Forecast and Game, asked without touching anything. */
final class ApiPredict implements PredictApi {
	/** Its own second body: the Printer's may be in the middle of a rollout when a listener or tick() asks. */
	private Model model;
	private final ApiContext c;
	ApiPredict(ApiContext c) { this.c = c; }
	private Model model() { c.player(); if (model == null || !model.fits(c.mc)) model = new Model(c.mc); return model; }

	@Override public List<MotionView> motion(Set<Input> keys, double yaw, double pitch, int ticks) {
		int k = 0;
		if (keys != null) for (Input i : keys) k |= switch (i) { case FORWARD -> Model.F; case BACK -> Model.B; case LEFT -> Model.L; case RIGHT -> Model.R; case JUMP -> Model.JUMP; case SNEAK -> Model.SNEAK; case SPRINT -> Model.SPRINT; };
		float y = (float) ApiKit.in(yaw, -360, 360, "yaw"), p = (float) ApiKit.in(pitch, -90, 90, "pitch");
		ApiKit.in(ticks, 1, 100, "ticks");
		Model m = model().now();
		List<MotionView> l = new ArrayList<>();
		for (int n = 0; n < ticks; n++) l.add(ApiKit.view(m.step(k, y, p)));
		return List.copyOf(l);
	}
	@Override public MotionView rest() { return ApiKit.view(model().now().rest(0, c.mc.player.getYRot(), 60)); }
	@Override public int walkTicks(Position to) {
		var me = c.player();
		BlockPos t = ApiKit.at(to), f = c.feet();
		int far = f.distManhattan(t);
		if (far > 64) return -1;
		if (far == 0) return 0;
		var seen = Planner.seen;
		Planner.Flood way;
		Planner.seen = c.sight()::knows;
		try { way = Planner.flood(c.mc.level, f, f, far + 12, null, 2, c::breathe); }
		finally { if (c.j == null || !c.j.dead) Planner.seen = seen; }
		if (!way.contains(t)) return -1;
		List<Vec3> corners = new ArrayList<>();
		for (BlockPos p : way.path(t)) corners.add(Vec3.atBottomCenterOf(p).add(0, Planner.floorY(c.mc.level, p) - p.getY(), 0));
		return model().ticks(me.position(), Printer.Job.corners(corners), feel().gait() > 0);
	}
	private Feel.Values feel() { return c.j != null ? c.j.feel() : BlueprintMod.printer.feel.values(); }
	@Override public double turnTicks(double yaw, double pitch) { return ApiBody.off(c.player(), ApiKit.in(yaw, -360, 360, "yaw"), ApiKit.in(pitch, -90, 90, "pitch")) / Math.max(3, feel().turn() / 20.0); }
	@Override public double turnTicks(Position block) {
		Vec3 d = Vec3.atCenterOf(ApiKit.at(block)).subtract(c.player().getEyePosition());
		return turnTicks(Printer.Job.yaw(d.x, d.z), Printer.Job.pitch(d));
	}
	@Override public int breakTicks(String block) {
		var me = c.player();
		BlockState s = ApiKit.block(block).defaultBlockState();
		int best = Integer.MAX_VALUE;
		for (var t : me.getInventory().getNonEquipmentItems()) if (!s.requiresCorrectToolForDrops() || t.isCorrectToolForDrops(s)) best = Math.min(best, Game.ticks(me, t, s, c.mc.level));
		return best >= 1 << 20 ? -1 : best;
	}
	@Override public double placeSeconds(int blocks) { c.check(); return ApiBlueprint.seconds(ApiKit.in(blocks, 0, 16_000_000, "blocks")); }
	@Override public List<BlastView> blasts() {
		var me = c.player();
		return Forecast.nearby(c.mc.level, me.position()).stream().map(b -> new BlastView(b.tick(), ApiKit.point(b.center()), b.radius(), b.damage(me.position(), Forecast.visible(c.mc.level, b.center(), me.getEyePosition()) ? 1 : 0))).toList();
	}

	// ---- machines ----
	/** Forecast speaks of "raw_iron". */
	private static String path(String id) { return id == null || id.isBlank() ? "" : ApiKit.id(ApiKit.item(id)).replace("minecraft:", ""); }
	private static OutputView view(Forecast.Output o) { return new OutputView(o.kind(), o.ticks(), o.result(), o.count()); }
	@Override public OutputView furnace(String raw, int input, int fuelTicks, int room) { c.check(); return view(Forecast.furnace(path(raw), ApiKit.in(input, 0, 64, "input"), 0, 0, ApiKit.in(fuelTicks, 0, 1_280_000, "fuelTicks"), ApiKit.in(room, 0, 64, "room"))); }
	@Override public OutputView crafter(List<String> grid) {
		c.check();
		if (grid == null || grid.size() != 9) throw new IllegalArgumentException("nine ids, empty ones as \"\"");
		return view(Forecast.crafter(grid.stream().map(ApiPredict::path).toList()));
	}
	@Override public OutputView dispenser(String item, boolean airInFront, boolean sourceInFront) { c.check(); return view(Forecast.dispenser(path(item), airInFront, sourceInFront)); }
	@Override public double composterFull(int level, int items, double chance) { c.check(); return Forecast.compost(ApiKit.in(level, 0, 7, "level"), ApiKit.in(items, 0, 4096, "items"), ApiKit.in(chance, 0, 1, "chance")); }
	@Override public double ripe(int age, int maxAge, int boneMeal) { c.check(); ApiKit.in(maxAge, 1, 25, "maxAge"); return Forecast.ripe(ApiKit.in(age, 0, maxAge, "age"), maxAge, ApiKit.in(boneMeal, 0, 64, "boneMeal")); }
	@Override public CartView cart(Position rail, String direction, double speed, int ticks) {
		BlockPos p = ApiKit.at(rail);
		Direction d = ApiKit.side(direction);
		if (d.getAxis() == Direction.Axis.Y) throw new IllegalArgumentException("a cart goes north, south, west or east");
		ApiKit.in(speed, 0, .4, "speed");
		ApiKit.in(ticks, 1, 2000, "ticks");
		if (!c.sight().knows(p)) return new CartView(List.of(), 0, 0, 0, "not seen yet");
		var r = Forecast.rail(c.mc.level, p, d, speed, ticks);
		return new CartView(ApiKit.pos(r.path()), r.ticks(), r.speed(), r.detectors(), r.end());
	}
	@Override public List<String> machine(Position p) {
		BlockPos b = ApiKit.at(p);
		if (!c.sight().knows(b)) return List.of("not seen yet");
		return List.copyOf(model().machine(b));
	}
}
