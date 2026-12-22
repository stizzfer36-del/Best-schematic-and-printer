package blueprint.mod;

import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.*;
import blueprint.mod.core.run.Urgency.Danger;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;

/**
 * What to do first when several things go wrong at once, in one fixed order (Urgency), while the character gathers, digs or mines. Looked at in every tick, before the fight.
 * Breath, lava, fire and a fall are dealt with here; low health, attackers and hunger by those who always did, but never before the ones above.
 */
final class Perils {
	private final Printer.Job j;
	private final Urgency.Order order = new Urgency.Order();
	/** It is getting itself out of something: nobody else presses keys. */
	private boolean acting;
	/** How often work was interrupted here. */
	int times;
	private long firedAt = -999, actedAt = -999;
	Perils(Printer.Job j) { this.j = j; }
	boolean acting() { return acting; }
	Danger now() { return order.now(); }
	/** Something is wrong that comes before this, and is dealt with. What nobody looks at any more, or cannot be helped, holds nobody up. */
	boolean before(Danger d) { return acting || mine() && now() != Danger.NONE && now().before(d) && !(now() == Danger.FIRE && burnsOut); }
	/** On fire with nothing to put it out. */
	private boolean burnsOut;

	private boolean mine() { return j.miner.on || j.survival.active || j.gather.busy || Gather.auto; }
	private Urgency.State look() {
		var p = j.mc.player;
		return new Urgency.State(p.isEyeInFluid(FluidTags.WATER), p.getAirSupply(), p.isInLava(), false, p.isOnFire(), p.onGround() || p.isInWater() || p.onClimbable() ? 0 : p.fallDistance, p.getHealth(), p.getMaxHealth(), j.fight.attacked(), p.getFoodData().getFoodLevel(), j.level.isDarkOutside() && j.level.canSeeSky(j.feet()));
	}
	/** Once per tick. Returns after it has dealt with whatever it can deal with. */
	void tick() {
		var p = j.mc.player;
		if (acting || j.dead || p == null || !p.isAlive() || p.isCreative()) return;
		if (!mine() || j.inventory || j.mc.gui.screen() != null) { return; }
		if (j.age % 4 == 0 && p.onGround() && !j.leaping && j.raised == 0 && blast() != null) {
			acting = true;
			Inputs.Claim before = j.take("danger", Inputs.DANGER);
			j.releaseAll();
			try { fromBlast(); }
			finally {
				acting = false;
				times++;
				if (!j.dead) j.halt();
				j.done(before);
			}
		}
		boolean news = order.change(look());
		Danger d = now();
		if (d != Danger.FIRE) burnsOut = false;
		if (!news && (d.ordinal() > Danger.FALL.ordinal() || d == Danger.FIRE && j.age - actedAt < 60)) return;
		if (d == Danger.NONE || d == Danger.DARK) return;
		if (j.age - firedAt > 100 && d.ordinal() <= Danger.ATTACKER.ordinal()) {
			firedAt = j.age;
			Mind.events.fire(Events.Type.THREAT, j.age, d.name().toLowerCase(Locale.ROOT), Recall.at(j.feet()), p.getHealth());
			if (d == Danger.LAVA || d == Danger.ATTACKER) Recall.memory().danger(Recall.world(j), Recall.cell(j.feet()), d.name().toLowerCase(Locale.ROOT), d == Danger.LAVA ? 8 : 1.5, System.currentTimeMillis()); // one attacker does not close a place (2 and more does): whether it happens again and again there is what Ambush knows
		}
		if (d.ordinal() > Danger.FALL.ordinal()) return;
		if (d == Danger.FALL && (j.miner.on && !j.miner.handling || j.count(Items.WATER_BUCKET) == 0 || j.leaping)) return; // the miner has its own way out of a fall
		if (d == Danger.FIRE && (world().endsWith("the_nether") || puddle() == null && j.count(Items.WATER_BUCKET) == 0)) { burnsOut = true; return; } // nothing to put it out with: the work goes on, it burns out by itself
		burnsOut = false;
		actedAt = j.age;
		acting = true;
		Inputs.Claim before = j.take("danger", Inputs.DANGER);
		j.releaseAll(); // whatever was pressed belongs to other work
		try {
			switch (d) {
				case AIR -> breathe();
				case LAVA, FIRE -> cool(d == Danger.LAVA);
				default -> j.miner.clutch();
			}
		} finally {
			acting = false;
			times++;
			if (!j.dead) { j.halt(); j.release(j.mc.options.keyJump); j.release(j.mc.options.keyShift); }
			j.done(before);
			order.change(look());
		}
	}

	/** Where lit TNT goes off within two seconds, close enough to hurt, or null. */
	private Vec3 blast() {
		Vec3 me = j.mc.player.position();
		for (var b : Forecast.nearby(j.level, me)) if (b.tick() <= 40 && b.center().distanceTo(me) < b.radius()) return b.center();
		return null;
	}
	/** Away from it over level, dry ground until it has gone off or is far enough. With nowhere to go it stands still. */
	private void fromBlast() {
		var p = j.mc.player;
		j.say("away from lit TNT", j.feet().toShortString());
		Vec3 from = null;
		for (int n = 0; n < 80 && p.isAlive(); n++) {
			if (n % 4 == 0 && (from = blast()) == null) return;
			double far = 0, bx = 0, bz = 0;
			for (int k = 0; k < 16; k++) {
				double dx = Math.cos(k * Math.PI / 8), dz = Math.sin(k * Math.PI / 8);
				double gain = Math.hypot(p.getX() + 2 * dx - from.x, p.getZ() + 2 * dz - from.z) - Math.hypot(p.getX() - from.x, p.getZ() - from.z);
				if (gain <= far) continue;
				boolean open = true;
				for (int i = 1; i <= 2 && open; i++) {
					BlockPos c = BlockPos.containing(p.getX() + i * dx, p.getY() + .01, p.getZ() + i * dz);
					open = Planner.standable(j.level, c) && dry(c);
				}
				if (open) { far = gain; bx = dx; bz = dz; }
			}
			if (far > 0) { j.look(Printer.Job.yaw(bx, bz), 0); j.steer(bx, bz, true); } else j.halt();
			j.tick();
		}
	}
	/** Up, and where the way up is shut, to the nearest place under water from which it is open. */
	private void breathe() {
		var p = j.mc.player;
		var o = j.mc.options;
		j.say("up for air", p.getAirSupply() + " of 300 left");
		List<BlockPos> way = List.of();
		for (int n = 0; n < 240 && p.isEyeInFluid(FluidTags.WATER); n++) {
			BlockPos head = BlockPos.containing(p.getEyePosition());
			if (n % 20 == 0) way = toAir(head);
			int at = way.indexOf(head);
			BlockPos to = way.isEmpty() ? head.above() : way.get(Math.min(way.size() - 1, at < 0 ? 0 : at + 1));
			double dx = to.getX() + .5 - p.getX(), dz = to.getZ() + .5 - p.getZ();
			if (Math.hypot(dx, dz) > .2) { j.look(Printer.Job.yaw(dx, dz), 0); j.steer(dx, dz, false); } else j.halt();
			j.set(o.keyShift, to.getY() < head.getY());
			j.set(o.keyJump, to.getY() >= head.getY());
			j.tick();
		}
		// a few breaths with the head out
		for (int n = 0; n < 60 && !p.isEyeInFluid(FluidTags.WATER) && p.isInWater() && p.getAirSupply() < 280; n++) { j.release(o.keyShift); j.hold(o.keyJump); j.tick(); }
	}
	private boolean passes(BlockPos c) { return j.level.hasChunkAt(c) && j.level.getBlockState(c).getCollisionShape(j.level, c).isEmpty() && !j.level.getFluidState(c).is(FluidTags.LAVA); }
	/** The shortest way for the head through water to a cell with air in it. Empty: none within reach. */
	private List<BlockPos> toAir(BlockPos head) {
		Map<BlockPos, BlockPos> prev = new HashMap<>(Map.of(head, head));
		ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(head));
		while (!q.isEmpty() && prev.size() < 3000) {
			BlockPos c = q.poll();
			if (j.level.getFluidState(c).isEmpty()) return chain(prev, head, c);
			for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN}) {
				BlockPos n = c.relative(d);
				if (!prev.containsKey(n) && passes(n) && passes(n.below())) { prev.put(n, c); q.add(n); } // the body hangs below the head
			}
		}
		return List.of();
	}
	private static List<BlockPos> chain(Map<BlockPos, BlockPos> prev, BlockPos from, BlockPos to) {
		LinkedList<BlockPos> l = new LinkedList<>(List.of(to));
		while (!l.getFirst().equals(from)) l.addFirst(prev.get(l.getFirst()));
		return l;
	}

	/** Out of lava to the nearest dry ground; then out of the flames: into water close by, or the bucket on the own feet. */
	private void cool(boolean lava) {
		var p = j.mc.player;
		var o = j.mc.options;
		if (lava) {
			j.say("out of the lava", j.feet().toShortString());
			for (int n = 0; n < 160 && p.isInLava(); n++) {
				BlockPos to = j.pr().oldHands ? null : ashore(); if (to == null) to = near(8, c -> Planner.standable(j.level, c) && j.level.getFluidState(c).isEmpty() && j.level.getFluidState(c.above()).isEmpty());
				if (to == null) { j.hold(o.keyJump); j.tick(); continue; }
				double dx = to.getX() + .5 - p.getX(), dz = to.getZ() + .5 - p.getZ();
				j.look(Printer.Job.yaw(dx, dz), 0);
				if (Math.hypot(dx, dz) > .15) j.steer(dx, dz, false); else j.halt();
				j.set(o.keyJump, to.getY() >= j.feet().getY());
				j.tick();
			}
			j.halt();
			j.release(o.keyJump);
			if (p.isInLava()) throw j.end("in lava and no way out found: take control");
		}
		if (!p.isOnFire() || world().endsWith("the_nether")) return;
		BlockPos water = puddle();
		if (water != null) {
			j.say("put the fire out", "water at " + water.toShortString());
			for (int n = 0; n < 60 && p.isOnFire(); n++) {
				double dx = water.getX() + .5 - p.getX(), dz = water.getZ() + .5 - p.getZ();
				BlockPos next = BlockPos.containing(p.getX() + Math.clamp(dx, -1, 1), p.getY() + .01, p.getZ() + Math.clamp(dz, -1, 1));
				if (!dry(next)) break; // not through more fire, nor over an edge
				j.look(Printer.Job.yaw(dx, dz), 10);
				j.steer(dx, dz, true);
				j.set(o.keyJump, !passes(next) && p.onGround());
				j.tick();
			}
			return;
		}
		if (p.onGround() && j.count(Items.WATER_BUCKET) > 0 && j.select(Items.WATER_BUCKET)) {
			j.say("put the fire out", "the water bucket on the own feet");
			j.turn(p.getYRot(), 90, 10, 3);
			if (!(j.mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK || h.getDirection() != Direction.UP) return;
			j.click(o.keyUse);
			j.until(() -> !p.isOnFire(), 20);
			if (j.count(Items.BUCKET) > 0 && j.select(Items.BUCKET)) { // the water back into the bucket
				int had = j.count(Items.WATER_BUCKET);
				j.turn(p.getYRot(), 90, 10, 3);
				j.click(o.keyUse);
				j.until(() -> j.count(Items.WATER_BUCKET) != had, 10);
			}
		}
	}
	/** The nearest dry place to stand that can be got to from here, through the lava if need be, and not only the nearest by the air line, which may lie behind a wall. */
	private BlockPos ashore() {
		BlockPos f = j.feet(); Set<BlockPos> been = new HashSet<>(Set.of(f)); ArrayDeque<BlockPos> q = new ArrayDeque<>(been);
		while (!q.isEmpty() && been.size() < 1500) {
			BlockPos c = q.poll(); if (!c.equals(f) && Planner.standable(j.level, c) && j.level.getFluidState(c).isEmpty() && j.level.getFluidState(c.above()).isEmpty()) return c;
			for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN}) { BlockPos n = c.relative(d); if (j.level.hasChunkAt(n) && j.level.getBlockState(n).getCollisionShape(j.level, n).isEmpty() && j.level.getBlockState(n.above()).getCollisionShape(j.level, n.above()).isEmpty() && been.add(n)) q.add(n); }
		}
		return null;
	}
	private BlockPos puddle() { return near(6, c -> j.level.getFluidState(c).is(FluidTags.WATER) && passes(c.above())); }
	private String world() { return Recall.world(j); }
	/** No lava and no fire there, and no deep drop. */
	private boolean dry(BlockPos c) {
		if (!j.level.hasChunkAt(c) || j.level.getFluidState(c).is(FluidTags.LAVA) || j.level.getFluidState(c.below()).is(FluidTags.LAVA) || Planner.harms(j.level.getBlockState(c), j.level.getBlockState(c.below()))) return false;
		for (int k = 1; k <= 4; k++) if (!j.level.getBlockState(c.below(k)).getCollisionShape(j.level, c.below(k)).isEmpty() || j.level.getFluidState(c.below(k)).is(FluidTags.WATER)) return true;
		return false;
	}
	private BlockPos near(int r, java.util.function.Predicate<BlockPos> ok) {
		BlockPos f = j.feet(), best = null;
		for (BlockPos q : BlockPos.betweenClosed(f.offset(-r, -3, -r), f.offset(r, 3, r))) if (j.level.hasChunkAt(q) && (best == null || q.distSqr(f) < best.distSqr(f)) && ok.test(q)) best = q.immutable();
		return best;
	}

	// ---- where it was attacked before ----
	private static final Mind.Local<Ambush> met = new Mind.Local<>("ambush.json", Ambush::load, Ambush::save);
	private List<Ambush.Spot> spots = List.of();
	private long spotsAt = -999;
	private BlockPos foughtAt;
	private boolean foughtOpen;
	private int foughtTime;
	/** The spots where it was attacked again and again at this time of day. */
	List<Ambush.Spot> ambushes() {
		if (j.age - spotsAt < 100) return spots;
		spotsAt = j.age;
		return spots = met.get().spots(world(), (int) j.survival.time(), System.currentTimeMillis());
	}
	/** A fight begins: remembered as it is now, for afterwards the character may be elsewhere, or dead. */
	void fightBegins() {
		foughtAt = j.feet().immutable();
		foughtOpen = j.level.canSeeSky(foughtAt);
		foughtTime = (int) j.survival.time();
	}
	/** who: the mobs, "2 zombie, 1 skeleton". lost: health it cost. */
	void fought(String who, double lost) {
		if (foughtAt == null || who.isEmpty()) return;
		met.get().met(world(), Recall.cell(foughtAt), who, foughtTime, foughtOpen, lost, System.currentTimeMillis());
		foughtAt = null;
		spotsAt = -999;
	}
	/** Health it costs on average to be about this place at this time of day. 0: nothing is known against it. */
	double feared(BlockPos p) {
		Ambush.Spot s = Ambush.in(ambushes(), Recall.cell(p));
		return s == null ? 0 : s.loss();
	}
	/** Remembered spots a way from here to there can keep away from. */
	List<Ambush.Spot> avoidable(BlockPos from, BlockPos to) { return Ambush.between(ambushes(), Recall.cell(from), Recall.cell(to)); }
	double lostBefore(List<Ambush.Spot> l, List<BlockPos> path) { return l.isEmpty() ? 0 : Ambush.along(l, path.stream().map(Ways::point).toList()); }

	private long toldAt = -9999, weighedAt = -999, worthAt = -9999;
	private String told;
	private double worth;
	/** Reason to go home because more is at stake here than going home costs, or null. Without a known danger always null. */
	String tooRisky(double homeSeconds) {
		if (homeSeconds <= 12 || j.home == null) { told = null; return null; } // at home already
		if (j.age - toldAt < 600) return told; // whoever asks next on the way out gets the same answer
		if (j.age - toldAt < 6000 || j.age - weighedAt < 20) return null; // it came back all the same: not to and fro
		weighedAt = j.age;
		var p = j.mc.player;
		var t = j.fight.threats();
		Ambush.Spot s = Ambush.in(ambushes(), Recall.cell(j.feet()));
		if (t.isEmpty() && s == null) return null;
		int meter = j.fight.meter;
		double here = t.isEmpty() ? 0 : !BlueprintMod.care.fight() ? Stake.dies(p.getHealth(), Hazards.at(t, p.getX(), p.getY(), p.getZ()) * 100)
			: meter <= blueprint.mod.Danger.CALM ? 0 : 1 - Math.pow(1 - Math.min(meter, 100) / 100.0, .25); // the other way round of Danger.Result.danger(), on the careful side
		int ways = 0;
		for (Direction d : Direction.Plane.HORIZONTAL) if (Planner.step(j.level, j.feet(), j.feet().relative(d), null, 1) != null) ways++;
		boolean heals = p.getFoodData().getFoodLevel() >= 18 || Rations.carried(j.survival.foods()) > 1;
		var v = Stake.weigh(new Stake.State(p.getHealth(), p.getMaxHealth(), heals, here, s == null ? 0 : s.chance(), s == null ? 0 : s.harm(), ways, worth(), homeSeconds, Ambush.line(ambushes(), Recall.cell(j.feet()), Recall.cell(j.home))));
		if (!v.back()) return null;
		toldAt = j.age;
		told = String.format(Locale.ROOT, "too dangerous here (%s): %.0f%% to die with things on it that take %.0f minutes to replace", s == null ? "mobs near" : s.kind() + ", met here " + s.times() + " times", v.die() * 100, worth() / 60);
		return told;
	}
	/** Seconds it takes to replace what the character carries. What lies in a shulker box is not counted. */
	private double worth() {
		if (j.age - worthAt < 400) return worth;
		worthAt = j.age;
		var p = j.mc.player;
		List<ItemStack> l = new ArrayList<>(j.bag());
		l.add(p.getOffhandItem());
		for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) l.add(p.getItemBySlot(s));
		List<Stake.Thing> all = new ArrayList<>();
		for (ItemStack s : l) {
			if (s.isEmpty()) continue;
			int levels = 0;
			for (var e : s.getEnchantments().entrySet()) levels += e.getIntValue();
			all.add(new Stake.Thing(Recall.id(s.getItem()), s.getCount(), s.isDamageableItem() ? 1 - s.getDamageValue() / (double) s.getMaxDamage() : 1, levels));
		}
		return worth = Stake.worth(all, Stake.prices(Mind.ledger.since(System.currentTimeMillis() - 30L * 86_400_000), 0));
	}

	// ---- mobs and the way ----
	/** Health the way costs with these mobs about. */
	double lost(List<Hazards.Threat> t, BlockPos from, List<BlockPos> path) {
		List<double[]> l = new ArrayList<>();
		l.add(Ways.point(from));
		for (BlockPos p : path) l.add(Ways.point(p));
		return Hazards.along(t, l, 4);
	}
	/** Near by, out of sight of all of them, and none of them on the way there. */
	BlockPos cover(Planner.Flood f, List<Hazards.Threat> t) {
		BlockPos best = null;
		double least = Double.POSITIVE_INFINITY;
		int n = 0;
		for (BlockPos c : f.prev.keySet()) {
			int cost = f.cost.get(c);
			if (cost > 24 || cost >= least || !j.gather.ground(c)) continue;
			if ((++n & 31) == 0) j.breathe();
			boolean hidden = true;
			Vec3 eye = new Vec3(c.getX() + .5, c.getY() + 1.5, c.getZ() + .5);
			for (Hazards.Threat h : t) hidden &= j.level.clip(new net.minecraft.world.level.ClipContext(new Vec3(h.x(), h.y() + 1.5, h.z()), eye, net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, j.mc.player)).getType() == HitResult.Type.BLOCK;
			if (!hidden || Hazards.at(t, c.getX() + .5, c.getY(), c.getZ() + .5) > .05 || !f.path(c).stream().allMatch(j.gather::routeSafe)) continue;
			least = cost;
			best = c;
		}
		return best;
	}
}
