package blueprint.mod.core.machine.sim;



/**
 * Dispenser (DispenserBlock and the vanilla DispenseItemBehaviors; mechanic dispenser). 4 gt after a rising edge
 * (quasi-connected, like the dropper) it picks a random non-empty slot and uses that item on the block or entities in
 * front: bone meal (BlockBehavior.boneMeal, then seagrass in water), water/lava buckets, empty buckets, glass
 * bottles, shears (full beehives, sheep and other {@link Shearable}s), brushes (armadillos), shulker boxes, flint and
 * steel, fire charges. A use that fails leaves the item in place. Any other item is thrown out like a dropper does
 * (a dispenser never inserts into a container in front). Empty or filled containers it gets back go into the used
 * slot, else another slot, else are thrown out.
 */
public final class Dispenser extends MachineBlock {
	static final int SHEARS_MAX = 238, BRUSH_MAX = 64, FLINT_MAX = 64;

	Dispenser(String id) { super(id); }

	@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
		boolean powered = w.hasNeighborSignal(pos) || w.hasNeighborSignal(pos.up());
		boolean triggered = S.bool(s, "triggered");
		if (powered && !triggered) {
			w.scheduleTick(pos, s.name(), 4);
			w.setBlock(pos, S.with(s, "triggered", true), TickWorld.UPDATE_CLIENTS);
		} else if (!powered && triggered) {
			w.setBlock(pos, S.with(s, "triggered", false), TickWorld.UPDATE_CLIENTS);
		}
	}

	@Override public boolean hasComparatorOutput(BlockState s) { return true; }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { SimContainer c = w.containerAt(pos); return c == null ? 0 : c.signal(); }

	@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
		SimContainer c = w.containerAt(pos);
		if (c == null) return;
		int slot = -1, seen = 1;
		for (int k = 0; k < c.size(); k++) if (c.count(k) > 0 && w.random().nextInt(seen++) == 0) slot = k;
		if (slot < 0) { w.event(SimEvent.Type.OTHER, pos, "dispenser empty"); return; }
		Dir facing = S.facing(s);
		Pos front = pos.offset(facing);
		String id = c.id(slot);
		String n = S.shortId(id);
		boolean ok;
		if (n.equals("bone_meal")) ok = boneMeal(w, pos, front, c, slot);
		else if (n.equals("water_bucket") || n.equals("lava_bucket")) ok = emptyBucket(w, pos, front, c, slot, n);
		else if (n.equals("bucket")) ok = fillBucket(w, pos, front, facing, c, slot);
		else if (n.equals("glass_bottle")) ok = fillBottle(w, pos, front, facing, c, slot);
		else if (n.equals("shears")) ok = shears(w, pos, front, c, slot);
		else if (n.equals("brush")) ok = brush(w, pos, front, c, slot);
		else if (n.endsWith("shulker_box")) ok = shulker(w, pos, front, facing, c, slot, id);
		else if (n.equals("flint_and_steel")) ok = ignite(w, pos, front, c, slot);
		else if (n.equals("fire_charge")) ok = fireCharge(w, pos, front, facing, c, slot);
		else if (n.equals("tnt")) { c.removeOne(slot); w.addEntity(PrimedTnt.create(w, front.x() + .5, front.y(), front.z() + .5, "dispenser")); w.event(SimEvent.Type.DISPENSED, pos, "primed tnt at " + front); return; }
		else if (n.endsWith("minecart")) ok = cart(w, pos, front, facing, c, slot, id);
		else if (n.endsWith("_spawn_egg")) { c.removeOne(slot); String mob = n.substring(0, n.length() - 10); if (MobType.exists(mob)) MobWorld.of(w).spawn(mob, front.x() + .5, front.y(), front.z() + .5, "spawn egg"); else w.event(SimEvent.Type.OTHER, pos, "unknown mob " + mob); return; }
		else if (SHOT.contains(n)) { c.removeOne(slot); w.event(SimEvent.Type.DISPENSED, pos, n + " shot " + facing.id() + " (its flight is not played)"); shoot(w, front, facing, n); return; }
		else { throwOne(w, pos, facing, c, slot); return; }
		if (!ok) w.event(SimEvent.Type.OTHER, pos, "dispenser failed with " + id);
	}

	private static final java.util.Set<String> SHOT = java.util.Set.of("arrow", "tipped_arrow", "spectral_arrow", "snowball", "egg", "blue_egg", "brown_egg", "experience_bottle", "splash_potion", "lingering_potion", "firework_rocket", "wind_charge");
	/** A shot goes straight for at most 16 blocks; the only thing it does here is hit a target block. */
	private static void shoot(TickWorld w, Pos p, Dir d, String what) {
		for (int i = 0; i < 16; i++, p = p.offset(d)) { BlockState s = w.get(p); if (!w.behavior(s).blocksMotion(s)) continue; if (S.is(s, "target")) Components.hitTarget(w, p, 15, what.endsWith("arrow")); return; }
	}
	/** MinecartDispenseItemBehavior: onto a rail in front, or below it; elsewhere the cart falls out as an item. */
	private static boolean cart(TickWorld w, Pos pos, Pos front, Dir facing, SimContainer c, int slot, String id) {
		Pos on = Rails.isRail(w.get(front)) ? front : w.get(front).isAir() && Rails.isRail(w.get(front.down())) ? front.down() : null;
		if (on == null) { throwOne(w, pos, facing, c, slot); return true; }
		c.removeOne(slot); CartModule.spawn(w, id, on.x() + .5, on.y() + .0625, on.z() + .5); w.event(SimEvent.Type.DISPENSED, pos, S.shortId(id) + " put on the rail at " + on);
		return true;
	}

	// ------------------------------------------------------------------------------------------------ behaviours

	private static boolean boneMeal(TickWorld w, Pos pos, Pos front, SimContainer c, int slot) {
		BlockState fs = w.get(front);
		boolean used = w.behavior(fs).boneMeal(w, front, fs) || Growth.growWaterPlant(w, front);
		if (used) {
			c.removeOne(slot);
			w.event(SimEvent.Type.DISPENSED, pos, "bone meal on " + fs.shortName() + " at " + front);
		}
		return used;
	}

	/** DispenseItemBehavior for filled buckets: places the fluid where a player could, else throws the bucket. */
	private static boolean emptyBucket(TickWorld w, Pos pos, Pos front, SimContainer c, int slot, String n) {
		boolean water = n.equals("water_bucket");
		BlockState fs = w.get(front);
		boolean placed = false;
		if (water && fs.get("waterlogged") != null && !S.bool(fs, "waterlogged")) {
			w.setBlock(front, S.with(fs, "waterlogged", true), TickWorld.UPDATE_ALL);
			w.fluidTickAt(front);
			placed = true;
		} else if (fs.isAir() || w.behavior(fs).replaceable(fs) || w.fluids.canHoldFluid(fs, FluidState.sourceOf(FluidState.WATER)) && fs.get("waterlogged") == null) { // BucketItem.emptyContents: what is not solid makes room
			if (!fs.isAir() && !fs.isFluid()) w.destroyBlock(front, true);
			w.setBlock(front, BlockState.parse(water ? "minecraft:water[level=0]" : "minecraft:lava[level=0]"), TickWorld.UPDATE_ALL);
			placed = true;
		}
		if (!placed) { throwOne(w, pos, S.facing(w.get(pos)), c, slot); return true; }
		consumeWithRemainder(w, pos, c, slot, "minecraft:bucket");
		w.event(SimEvent.Type.DISPENSED, pos, (water ? "water" : "lava") + " placed at " + front);
		return true;
	}

	/** Empty bucket: picks up a source (water, lava, a waterlogged block's water, powder snow), else throws the bucket. */
	private static boolean fillBucket(TickWorld w, Pos pos, Pos front, Dir facing, SimContainer c, int slot) {
		BlockState fs = w.get(front);
		String got = null;
		if (fs.isFluidSource()) { got = fs.isWater() ? "minecraft:water_bucket" : "minecraft:lava_bucket"; w.setBlock(front, BlockState.AIR, TickWorld.UPDATE_ALL); }
		else if (S.bool(fs, "waterlogged")) { got = "minecraft:water_bucket"; w.setBlock(front, S.with(fs, "waterlogged", false), TickWorld.UPDATE_ALL); }
		else if (S.is(fs, "powder_snow")) { got = "minecraft:powder_snow_bucket"; w.setBlock(front, BlockState.AIR, TickWorld.UPDATE_ALL); }
		if (got == null) { throwOne(w, pos, facing, c, slot); return true; }
		consumeWithRemainder(w, pos, c, slot, got);
		w.event(SimEvent.Type.DISPENSED, pos, "bucket filled: " + got);
		return true;
	}

	/** Glass bottle: honey from a full beehive (honey level reset to 0), water from any water, else thrown. */
	private static boolean fillBottle(TickWorld w, Pos pos, Pos front, Dir facing, SimContainer c, int slot) {
		BlockState fs = w.get(front);
		String got = null;
		if ((S.is(fs, "beehive") || S.is(fs, "bee_nest")) && S.num(fs, "honey_level", 0) >= 5) {
			w.setBlock(front, S.with(fs, "honey_level", 0), TickWorld.UPDATE_ALL);
			got = "minecraft:honey_bottle";
		} else if (w.fluidState(front).isWater()) got = "minecraft:potion";
		if (got == null) { throwOne(w, pos, facing, c, slot); return true; }
		consumeWithRemainder(w, pos, c, slot, got);
		w.event(SimEvent.Type.DISPENSED, pos, "bottle filled: " + got);
		return true;
	}

	/** ShearsDispenseItemBehavior: harvest a full beehive (3 honeycomb), else shear one entity in the front block. */
	private static boolean shears(TickWorld w, Pos pos, Pos front, SimContainer c, int slot) {
		BlockState fs = w.get(front);
		boolean done = false;
		if ((S.is(fs, "beehive") || S.is(fs, "bee_nest")) && S.num(fs, "honey_level", 0) >= 5) {
			w.popResource(front, "minecraft:honeycomb", 3);
			w.setBlock(front, S.with(fs, "honey_level", 0), TickWorld.UPDATE_ALL);
			done = true;
		} else {
			MachineWorld m = MachineWorld.of(w);
			for (Entity e : entitiesIn(w, front)) {
				if (e instanceof Shearable sh) {
					if (!sh.readyForShearing()) continue;
					sh.shear(w); done = true; break;
				}
				if (e.type().equals("minecraft:sheep") && !m.sheared.contains(e.id)) {
					m.sheared.add(e.id);
					int n = 1 + w.random().nextInt(3);
					w.spawnItem("minecraft:white_wool", n, e.x, e.y + 1, e.z, (w.random().nextFloat() - w.random().nextFloat()) * 0.1,
							w.random().nextFloat() * 0.05, (w.random().nextFloat() - w.random().nextFloat()) * 0.1);
					w.event(SimEvent.Type.OTHER, front, "sheep " + e.id + " sheared: " + n + "x white_wool");
					done = true; break;
				}
			}
		}
		if (!done) return false;
		wear(w, pos, c, slot, "minecraft:shears", 1, SHEARS_MAX);
		w.event(SimEvent.Type.DISPENSED, pos, "shears used at " + front);
		return true;
	}

	/** Lets a fallback-sheared sheep grow its wool back (eating grass is the mob module's job). */
	public static void regrowWool(TickWorld w, Entity sheep) { MachineWorld.of(w).sheared.remove(sheep.id); }
	public static boolean isSheared(TickWorld w, Entity sheep) { return MachineWorld.of(w).sheared.contains(sheep.id); }

	/** Brush on an armadillo in front: one scute, 16 durability of the brush's 64. */
	private static boolean brush(TickWorld w, Pos pos, Pos front, SimContainer c, int slot) {
		for (Entity e : entitiesIn(w, front)) {
			boolean ok;
			if (e instanceof Brushable b) ok = b.brush(w);
			else if (e.type().equals("minecraft:armadillo")) {
				w.spawnItem("minecraft:armadillo_scute", 1, e.x, e.y + 0.5, e.z, 0, 0.1, 0);
				ok = true;
			} else continue;
			if (!ok) continue;
			wear(w, pos, c, slot, "minecraft:brush", 16, BRUSH_MAX);
			w.event(SimEvent.Type.DISPENSED, pos, "brushed " + e.type() + " " + e.id + ": 1x armadillo_scute");
			return true;
		}
		return false;
	}

	/** ShulkerBoxDispenseBehavior: placed in front if that space is free; facing up if something is below it, else the dispenser's facing. */
	private static boolean shulker(TickWorld w, Pos pos, Pos front, Dir facing, SimContainer c, int slot, String id) {
		BlockState fs = w.get(front);
		if (!fs.isAir() && !w.behavior(fs).replaceable(fs)) return false;
		Dir face = w.get(front.down()).isAir() ? facing : Dir.UP;
		c.removeOne(slot);
		w.setBlock(front, BlockState.parse(id + "[facing=" + face.id() + "]"), TickWorld.UPDATE_ALL);
		w.event(SimEvent.Type.DISPENSED, pos, S.shortId(id) + " placed at " + front);
		return true;
	}

	/** Flint and steel: fire in a free space with a block under it, or lights a campfire/candle. */
	private static boolean ignite(TickWorld w, Pos pos, Pos front, SimContainer c, int slot) {
		BlockState fs = w.get(front);
		if (fs.isAir() && !w.get(front.down()).isAir()) {
			w.setBlock(front, BlockState.of("minecraft:fire"), TickWorld.UPDATE_ALL);
		} else if ((S.is(fs, "campfire") || S.is(fs, "soul_campfire") || fs.shortName().endsWith("candle")) && "false".equals(fs.get("lit"))) {
			w.setBlock(front, S.with(fs, "lit", true), TickWorld.UPDATE_ALL);
		} else if (S.is(fs, "tnt")) TntModule.ignite(w, front);
		else return false;
		wear(w, pos, c, slot, "minecraft:flint_and_steel", 1, FLINT_MAX);
		w.event(SimEvent.Type.DISPENSED, pos, "fire at " + front);
		return true;
	}

	/** Fire charge: a straight-line fireball; sets fire in the last free space before the first block it hits (64 blocks). */
	private static boolean fireCharge(TickWorld w, Pos pos, Pos front, Dir facing, SimContainer c, int slot) {
		c.removeOne(slot);
		Pos p = front;
		for (int i = 0; i < 64; i++) {
			BlockState s = w.get(p);
			if (w.behavior(s).blocksMotion(s)) {
				Pos before = p.offset(facing.opposite());
				if (!before.equals(pos) && w.get(before).isAir()) w.setBlock(before, BlockState.of("minecraft:fire"), TickWorld.UPDATE_ALL);
				break;
			}
			p = p.offset(facing);
		}
		w.event(SimEvent.Type.DISPENSED, pos, "fire charge fired " + facing.id());
		return true;
	}

	// ------------------------------------------------------------------------------------------------ helpers

	static java.util.List<Entity> entitiesIn(TickWorld w, Pos cell) {
		java.util.List<Entity> l = new java.util.ArrayList<>();
		for (Entity e : w.entities()) {
			if (e.removed) continue;
			double[] b = e.box();
			if (b[0] < cell.x() + 1 && b[3] > cell.x() && b[1] < cell.y() + 1 && b[4] > cell.y() && b[2] < cell.z() + 1 && b[5] > cell.z()) l.add(e);
		}
		return l;
	}

	private static void wear(TickWorld w, Pos pos, SimContainer c, int slot, String id, int amount, int max) {
		if (MachineWorld.of(w).damageTool(pos, slot, id, amount, max)) {
			c.removeOne(slot);
			w.event(SimEvent.Type.OTHER, pos, S.shortId(id) + " broke");
		}
	}

	/** DispenseItemBehavior.consumeWithRemainder: the result replaces a used-up stack, else goes into a free slot, else is thrown. */
	static void consumeWithRemainder(TickWorld w, Pos pos, SimContainer c, int slot, String result) {
		c.removeOne(slot);
		if (c.count(slot) == 0) { c.put(slot, result, 1); return; }
		if (c.add(result, 1) == 0) return;
		Dir facing = S.facing(w.get(pos));
		spawn(w, pos, facing, result, 1);
	}

	static void throwOne(TickWorld w, Pos pos, Dir facing, SimContainer c, int slot) {
		String id = c.removeOne(slot);
		spawn(w, pos, facing, id, 1);
		w.event(SimEvent.Type.DISPENSED, pos, "1x " + id + " thrown " + facing.id());
	}

	/** DefaultDispenseItemBehavior.spawnItem (accuracy 6). */
	static void spawn(TickWorld w, Pos pos, Dir facing, String id, int n) {
		double x = pos.x() + 0.5 + 0.7 * facing.dx, y = pos.y() + 0.5 + 0.7 * facing.dy, z = pos.z() + 0.5 + 0.7 * facing.dz;
		y -= facing.dy != 0 ? 0.125 : 0.15625;
		double speed = w.random().nextDouble() * 0.1 + 0.2;
		ItemEntity e = w.spawnItem(id, n, x, y, z,
				facing.dx * speed + w.random().nextGaussian() * 0.0172275 * 6, 0.2 + w.random().nextGaussian() * 0.0172275 * 6,
				facing.dz * speed + w.random().nextGaussian() * 0.0172275 * 6);
		e.pickupDelay = 10;
	}

}
