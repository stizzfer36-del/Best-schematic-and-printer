package blueprint.mod;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorldApi;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Answers from the character's own memory of what it saw (Sight). Senses keeps that memory fed while a plugin is active. */
final class ApiWorld implements WorldApi {
	static final int MOST = 4096;
	private final ApiContext c;
	ApiWorld(ApiContext c) { this.c = c; }

	private static Predicate<Block> kinds(Set<String> ids) { Set<Block> s = ApiKit.blocks(ids); return s.isEmpty() ? b -> true : s::contains; }
	private List<BlockView> views(List<BlockPos> l, int most) {
		ApiKit.in(most, 1, MOST, "most");
		Sight s = c.sight();
		BlockPos f = c.feet();
		List<BlockPos> near = new ArrayList<>(l);
		near.sort(Comparator.comparingDouble((BlockPos p) -> p.distSqr(f)).thenComparingLong(BlockPos::asLong));
		List<BlockView> out = new ArrayList<>();
		for (BlockPos p : near) {
			if (out.size() >= most) break;
			out.add(ApiKit.view(p, s.get(p), c.mc.level));
		}
		return List.copyOf(out);
	}

	@Override public BlockView block(Position p) {
		BlockPos b = ApiKit.at(p);
		BlockState s = c.sight().get(b);
		return s == null ? null : ApiKit.view(b, s, c.mc.level);
	}
	@Override public boolean seen(Position p) { return c.sight().knows(ApiKit.at(p)); }
	@Override public List<BlockView> nearby(int radius, Set<String> ids, int most) { return views(c.sight().near(c.feet(), ApiKit.in(radius, 1, 64, "radius"), kinds(ids)), most); }
	@Override public Map<String, Integer> tally(int radius) {
		Sight s = c.sight();
		Map<String, Integer> m = new TreeMap<>();
		for (BlockPos p : s.near(c.feet(), ApiKit.in(radius, 1, 64, "radius"), b -> true)) m.merge(ApiKit.id(s.get(p).getBlock()), 1, Integer::sum);
		return Collections.unmodifiableMap(m);
	}
	@Override public List<BlockView> reachable(Set<String> ids, int most) {
		var me = c.player();
		BlockPos f = c.feet();
		List<BlockPos> l = c.sight().near(f, (int) Math.ceil(Planner.REACH) + 1, kinds(ids));
		l.removeIf(p -> Planner.line(c.mc.level, me, p, f, me.getEyePosition()) == null);
		return views(l, most);
	}
	@Override public Set<String> exposedFaces(Position p) {
		BlockPos b = ApiKit.at(p);
		Sight s = c.sight();
		Set<String> out = new LinkedHashSet<>();
		if (s.knows(b)) for (Direction d : Direction.values()) if (s.knows(b.relative(d)) && !s.solid(b.relative(d))) out.add(ApiKit.side(d));
		return Collections.unmodifiableSet(out);
	}
	@Override public List<BlockView> find(String id, int most) { Block b = ApiKit.block(id); return views(c.sight().all(b::equals, s -> true), most); }
	@Override public BlockView nearest(String id) { List<BlockView> l = find(id, 1); return l.isEmpty() ? null : l.getFirst(); }
	@Override public int changes() { return c.sight().changes; }

	/** Only what the character can see: in the line of its eyes, and not invisible. */
	private List<EntityView> around(double radius, Predicate<Entity> which) {
		var me = c.player();
		double r = ApiKit.in(radius, 1, 64, "radius");
		List<EntityView> l = new ArrayList<>();
		for (Entity e : c.mc.level.entitiesForRendering()) {
			if (e == me || !e.isAlive() || e.distanceTo(me) > r || e.isInvisible() || !which.test(e) || !me.hasLineOfSight(e)) continue;
			l.add(ApiKit.view(me, e, ApiKit.kind(me, e)));
		}
		l.sort(Comparator.comparingDouble(EntityView::away));
		return List.copyOf(l.size() > 256 ? l.subList(0, 256) : l);
	}
	@Override public List<EntityView> entities(double radius) { return around(radius, e -> true); }
	@Override public List<EntityView> drops(double radius) { return around(radius, e -> e instanceof ItemEntity); }
	@Override public List<EntityView> animals(double radius) { return around(radius, e -> e instanceof net.minecraft.world.entity.animal.Animal); }
	@Override public List<EntityView> threats(double radius) {
		var me = c.player();
		List<EntityView> l = new ArrayList<>(around(radius, e -> e instanceof LivingEntity a && Combat.side(me, a, false) == Combat.Side.FOE));
		if (c.j != null) for (var f : c.j.fight.foes()) { // it also remembers who hit the character, and who was in sight a moment ago
			if (f.e().distanceTo(me) <= radius && l.stream().noneMatch(v -> v.id() == f.e().getId())) l.add(ApiKit.view(me, f.e(), "hostile"));
		}
		l.sort(Comparator.comparingDouble(EntityView::away));
		return List.copyOf(l);
	}

	@Override public Light light(Position p) {
		BlockPos b = ApiKit.at(p);
		if (!c.sight().knows(b) || !c.mc.level.hasChunkAt(b)) return null;
		return new Light(c.mc.level.getBrightness(LightLayer.BLOCK, b), c.mc.level.getBrightness(LightLayer.SKY, b), c.mc.level.canSeeSky(b));
	}
	@Override public int timeOfDay() { c.player(); return (int) Math.floorMod(c.mc.level.getDefaultClockTime(), 24000L); }
	@Override public boolean dark() { c.player(); return c.mc.level.isDarkOutside(); }
	@Override public boolean raining() { c.player(); return c.mc.level.isRaining(); }
	@Override public boolean thundering() { c.player(); return c.mc.level.isThundering(); }
	@Override public String dimension() { c.player(); return c.mc.level.dimension().identifier().toString(); }
	@Override public int lowest() { c.player(); return c.mc.level.getMinY(); }
	@Override public boolean loaded(Position p) { c.player(); return c.mc.level.hasChunkAt(ApiKit.at(p)); }
	@Override public Integer groundHeight(int x, int z) {
		Sight s = c.sight();
		int y = c.feet().getY();
		for (int up = 48; up >= -48; up--) if (s.solid(new BlockPos(x, y + up, z))) return y + up;
		return null;
	}
	@Override public Sighting lineOfSight(Position from, Position to) {
		Sight s = c.sight();
		BlockPos a = ApiKit.at(from), b = ApiKit.at(to);
		Vec3 p = Vec3.atCenterOf(a), q = Vec3.atCenterOf(b);
		double far = p.distanceTo(q);
		ApiKit.in(far, 0, 64, "the distance");
		boolean known = true;
		for (double d = 0; d <= far; d += .2) {
			Vec3 at = far == 0 ? p : p.lerp(q, d / far);
			BlockPos k = BlockPos.containing(at);
			if (k.equals(a) || k.equals(b)) continue;
			if (s.solid(k)) return Sighting.BLOCKED;
			known &= s.knows(k);
		}
		return known ? Sighting.CLEAR : Sighting.UNKNOWN;
	}
	/** The walk stays on ground that was seen, and none of it is wet, burning or beside lava or a drop. */
	@Override public List<Position> safePlaces(int radius, int most) {
		ApiKit.in(radius, 1, 24, "radius");
		ApiKit.in(most, 1, MOST, "most");
		Sight s = c.sight();
		BlockPos f = c.feet();
		var seen = Planner.seen;
		Planner.Flood way;
		Planner.seen = s::knows;
		try { way = Planner.flood(c.mc.level, f, f, radius, null, 1, c::breathe); }
		finally { if (c.j == null || !c.j.dead) Planner.seen = seen; }
		List<BlockPos> l = new ArrayList<>(way.prev.keySet());
		l.sort(Comparator.comparingInt(way.cost::get));
		List<Position> out = new ArrayList<>();
		for (BlockPos p : l) {
			if (out.size() >= most) break;
			if (safe(s, p)) out.add(ApiKit.pos(p));
		}
		return List.copyOf(out);
	}
	boolean safe(Sight s, BlockPos p) {
		var level = c.mc.level;
		if (!s.knows(p) || !s.knows(p.below()) || s.wet(p) || s.wet(p.above()) || !Planner.standable(level, p) || Planner.harms(level.getBlockState(p), level.getBlockState(p.below()))) return false;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos n = p.relative(d);
			if (s.lava(n) || s.lava(n.below())) return false;
			boolean drop = true;
			for (int i = 0; i < 3 && drop; i++) drop = !s.solid(n.below(i));
			if (drop) return false;
		}
		return true;
	}
	@Override public List<BlockView> hazards(int radius, int most) {
		BlockState floor = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
		return views(c.sight().near(c.feet(), ApiKit.in(radius, 1, 64, "radius"), b -> {
			BlockState s = b.defaultBlockState();
			return s.getFluidState().is(FluidTags.LAVA) || s.is(Blocks.CACTUS) || Planner.harms(s, floor) || Planner.harms(air, s);
		}), most);
	}
}
