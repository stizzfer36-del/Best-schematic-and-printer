package blueprint.mod.core.machine.sim;

import java.util.*;

/** What notices entities or the time of day: pressure plates, tripwire, daylight detectors, lamps; and blocks that only a comparator reads. */
final class Triggers {
	private Triggers() {}

	static void register() {
		BlockBehaviors.register("redstone_lamp", Lamp::new);
		for (String s : new String[]{"cauldron", "water_cauldron", "lava_cauldron", "powder_snow_cauldron", "cake", "beehive", "bee_nest", "end_portal_frame", "respawn_anchor"}) BlockBehaviors.register(s, Read::new);
	}

	/** RedstoneLampBlock: on at once, off 4 gt after the power goes. */
	static final class Lamp extends MachineBlock {
		Lamp(String id) { super(id); }
		@Override public void onPlace(TickWorld w, Pos p, BlockState s, BlockState old, boolean moved) { if (!old.name().equals(s.name())) onNeighborUpdate(w, p, s, p); }
		@Override public void onNeighborUpdate(TickWorld w, Pos p, BlockState s, Pos from) {
			boolean lit = S.bool(s, "lit"), on = w.hasNeighborSignal(p);
			if (lit == on) return;
			if (lit) w.scheduleTick(p, s.name(), 4); else set(w, p, s, true);
		}
		@Override public void onScheduledTick(TickWorld w, Pos p, BlockState s) { if (S.bool(s, "lit") && !w.hasNeighborSignal(p)) set(w, p, s, false); }
		private void set(TickWorld w, Pos p, BlockState s, boolean on) { w.setBlock(p, S.with(s, "lit", on), TickWorld.UPDATE_CLIENTS); w.event(SimEvent.Type.COMPONENT_CHANGED, p, "lamp " + (on ? "on" : "off")); }
		@Override public int lightEmission(BlockState s) { return S.bool(s, "lit") ? 15 : 0; }
	}

	/** A block whose state a comparator reads: cauldron 0-3 (lava 3), cake 2 per slice left, hive 0-5, portal frame 15 with an eye, anchor charge. */
	static final class Read extends MachineBlock {
		Read(String id) { super(id); }
		@Override public boolean hasComparatorOutput(BlockState s) { return true; }
		@Override public int comparatorOutput(TickWorld w, Pos p, BlockState s) {
			return switch (shortName) {
				case "water_cauldron", "powder_snow_cauldron" -> S.num(s, "level", 1);
				case "lava_cauldron" -> 3;
				case "cake" -> (7 - S.num(s, "bites", 0)) * 2;
				case "beehive", "bee_nest" -> S.num(s, "honey_level", 0);
				case "end_portal_frame" -> S.bool(s, "eye") ? 15 : 0;
				case "respawn_anchor" -> (int) Math.floor(S.num(s, "charges", 0) / 4f * 15);
				default -> 0;
			};
		}
	}

	/** Entities (and items, when asked) whose box meets this one. */
	static int count(TickWorld w, double[] box, boolean items, boolean living) {
		int n = 0;
		for (Entity e : w.entities()) if (!e.removed && (!living || e instanceof Mob) && Collide.overlaps(e.box(), box)) n++;
		if (items) for (ItemEntity e : w.items()) if (!e.removed && Collide.overlaps(e.box(), box)) n++;
		if (living || items) for (Player p : MobWorld.of(w).players) if (Collide.overlaps(new double[]{p.x - .3, p.y, p.z - .3, p.x + .3, p.y + 1.8, p.z + .3}, box)) n++;
		return n;
	}
	/** Pressure plates and tripwire that something stands in, once a tick (Entity.checkInsideBlocks). */
	static void entities(TickWorld w) {
		Set<Pos> seen = new HashSet<>();
		for (Entity e : w.entities()) if (!e.removed) touch(w, e.box(), seen);
		for (ItemEntity e : w.items()) if (!e.removed) touch(w, e.box(), seen);
		for (Player p : MobWorld.of(w).players) touch(w, new double[]{p.x - .3, p.y, p.z - .3, p.x + .3, p.y + 1.8, p.z + .3}, seen);
	}
	private static void touch(TickWorld w, double[] b, Set<Pos> seen) {
		for (int x = (int) Math.floor(b[0]); x <= (int) Math.floor(b[3]); x++) for (int y = (int) Math.floor(b[1]); y <= (int) Math.floor(b[4]); y++) for (int z = (int) Math.floor(b[2]); z <= (int) Math.floor(b[5]); z++) {
			Pos p = new Pos(x, y, z); BlockState s = w.get(p); if (s.isAir() || !seen.add(p)) continue;
			BlockBehavior h = w.behavior(s); if (h instanceof PressurePlate q) q.inside(w, p, s); else if (h instanceof Tripwire.Wire t) t.inside(w, p, s);
		}
	}
}
