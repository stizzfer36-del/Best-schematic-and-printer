package blueprint.mod.core.machine.sim;


import java.util.List;
import java.util.function.Function;

/**
 * Redstone components and openables added by the machine module: note blocks, target blocks, daylight detectors,
 * pressure plates, tripwire hooks and string, doors, trapdoors, fence gates and copper bulbs.
 */
final class Components {
	private Components() {}

	static final List<String> WOODS = List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak",
			"bamboo", "crimson", "warped", "poplar");
	static final List<String> COPPER = List.of("copper", "exposed_copper", "weathered_copper", "oxidized_copper", "waxed_copper",
			"waxed_exposed_copper", "waxed_weathered_copper", "waxed_oxidized_copper");

	static void register() {
		reg("note_block", NoteBlock::new);
		reg("target", Target::new);
		reg("daylight_detector", DaylightDetector::new);
		for (String wd : WOODS) {
			reg(wd + "_pressure_plate", id -> new PressurePlate(id, PressurePlate.Kind.EVERYTHING));
			reg(wd + "_door", id -> new Door(id, true));
			reg(wd + "_trapdoor", id -> new Trapdoor(id));
			reg(wd + "_fence_gate", id -> new FenceGate(id));
		}
		reg("stone_pressure_plate", id -> new PressurePlate(id, PressurePlate.Kind.MOBS));
		reg("polished_blackstone_pressure_plate", id -> new PressurePlate(id, PressurePlate.Kind.MOBS));
		reg("light_weighted_pressure_plate", id -> new PressurePlate(id, PressurePlate.Kind.LIGHT));
		reg("heavy_weighted_pressure_plate", id -> new PressurePlate(id, PressurePlate.Kind.HEAVY));
		reg("iron_door", id -> new Door(id, false));
		reg("iron_trapdoor", id -> new Trapdoor(id));
		for (String c : COPPER) {
			String door = c + "_door";
			reg(door, id -> new Door(id, true));
			reg(c + "_trapdoor", id -> new Trapdoor(id));
			reg(c.equals("copper") ? "copper_bulb" : c + "_bulb", CopperBulb::new);
		}
		reg("tripwire_hook", Tripwire.Hook::new);
		reg("tripwire", Tripwire.Wire::new);
	}

	static void reg(String id, Function<String, BlockBehavior> f) { BlockBehaviors.register("minecraft:" + id, f); }

	// ------------------------------------------------------------------------------------------------ note block

	/** NoteBlock: plays (block event, NOTE_PLAYED) on a rising edge or use when the space above is air; the instrument comes from the block below. */
	static final class NoteBlock extends MachineBlock {
		NoteBlock(String id) { super(id); }
		static String instrument(BlockState below) {
			String n = below.shortName();
			if (n.endsWith("_planks") || n.endsWith("_log") || n.endsWith("_wood") || n.endsWith("_stem") || n.endsWith("_hyphae")) return "bass";
			if (n.equals("sand") || n.equals("red_sand") || n.equals("gravel") || n.endsWith("_concrete_powder")) return "snare";
			if (n.endsWith("glass") || n.equals("sea_lantern") || n.equals("beacon")) return "hat";
			if (n.equals("gold_block")) return "bell";
			if (n.equals("clay")) return "flute";
			if (n.equals("packed_ice")) return "chime";
			if (n.endsWith("_wool")) return "guitar";
			if (n.equals("bone_block")) return "xylophone";
			if (n.equals("iron_block")) return "iron_xylophone";
			if (n.equals("soul_sand")) return "cow_bell";
			if (n.equals("pumpkin")) return "didgeridoo";
			if (n.equals("emerald_block")) return "bit";
			if (n.equals("hay_block")) return "banjo";
			if (n.equals("glowstone")) return "pling";
			if (n.contains("stone") || n.contains("brick") || n.equals("netherrack") || n.endsWith("obsidian") || n.contains("deepslate")
					|| n.equals("basalt") || n.contains("terracotta") || n.endsWith("_concrete") || n.contains("ore")) return "basedrum";
			return "harp";
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			if (to == Dir.DOWN) { String i = instrument(n); if (!i.equals(s.get("instrument"))) return S.with(s, "instrument", i); }
			return s;
		}
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			boolean p = w.hasNeighborSignal(pos);
			if (p != S.bool(s, "powered")) {
				if (p) play(w, pos);
				w.setBlock(pos, S.with(s, "powered", p), TickWorld.UPDATE_ALL);
			}
		}
		static void play(TickWorld w, Pos pos) { if (w.get(pos.up()).isAir()) w.blockEvent(pos, w.get(pos).name(), 0, 0); }
		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			BlockState ns = S.with(s, "note", (S.num(s, "note", 0) + 1) % 25);
			w.setBlock(pos, ns, TickWorld.UPDATE_ALL);
			play(w, pos);
		}
		@Override public boolean onBlockEvent(TickWorld w, Pos pos, BlockState s, int id, int param) {
			w.event(SimEvent.Type.NOTE_PLAYED, pos, s.get("instrument") + " note " + S.num(s, "note", 0));
			return true;
		}
	}

	// ------------------------------------------------------------------------------------------------ target

	/** TargetBlock: a projectile hit gives power 1-15 for 8 gt (20 gt for arrows/tridents). Projectiles are not simulated; {@link #hit} stands in. */
	static final class Target extends MachineBlock {
		Target(String id) { super(id); }
		@Override public boolean isSignalSource(TickWorld w, BlockState s) { return true; }
		@Override public int weakPower(TickWorld w, Pos pos, BlockState s, Dir side) { return S.num(s, "power", 0); }
		@Override public void onScheduledTick(TickWorld w, Pos pos, BlockState s) {
			if (S.num(s, "power", 0) != 0) w.setBlock(pos, S.with(s, "power", 0), TickWorld.UPDATE_ALL);
		}
	}

	/** A projectile hits the target block at {@code pos} with the given power (1-15); arrows and tridents hold it 20 gt, others 8 gt. */
	public static void hitTarget(TickWorld w, Pos pos, int power, boolean arrow) {
		BlockState s = w.get(pos);
		if (!S.is(s, "target") || w.hasScheduledTick(pos, s.name())) return;
		w.setBlock(pos, S.with(s, "power", Math.max(1, Math.min(15, power))), TickWorld.UPDATE_ALL);
		w.scheduleTick(pos, s.name(), arrow ? 20 : 8);
		w.event(SimEvent.Type.COMPONENT_CHANGED, pos, "target hit power " + power);
	}

	// ------------------------------------------------------------------------------------------------ copper bulb

	/** CopperBulbBlock: toggles lit on each rising edge at once; comparators read 15 when lit; not a conductor. */
	static final class CopperBulb extends MachineBlock {
		CopperBulb(String id) { super(id); }
		@Override public boolean isConductor(BlockState s) { return false; }
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) { flip(w, pos, s); }
		@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) { if (!old.name().equals(s.name())) flip(w, pos, s); }
		private void flip(TickWorld w, Pos pos, BlockState s) {
			boolean p = w.hasNeighborSignal(pos);
			if (p == S.bool(s, "powered")) return;
			BlockState ns = s;
			if (!S.bool(s, "powered")) { ns = S.with(ns, "lit", !S.bool(s, "lit")); w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + (S.bool(ns, "lit") ? " lit" : " unlit")); }
			w.setBlock(pos, S.with(ns, "powered", p), TickWorld.UPDATE_ALL);
		}
		@Override public boolean hasComparatorOutput(BlockState s) { return true; }
		@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { return S.bool(s, "lit") ? 15 : 0; }
		@Override public int lightEmission(BlockState s) {
			if (!S.bool(s, "lit")) return 0;
			String n = shortName.replace("waxed_", "");
			return n.startsWith("exposed") ? 12 : n.startsWith("weathered") ? 8 : n.startsWith("oxidized") ? 4 : 15;
		}
	}

	// ------------------------------------------------------------------------------------------------ openables

	/** DoorBlock: open while either half is powered (the halves copy each other through shape updates); wooden and copper doors also open by use. */
	static final class Door extends MachineBlock {
		final boolean byHand;
		Door(String id, boolean byHand) { super(id); this.byHand = byHand; }
		boolean lower(BlockState s) { return !"upper".equals(s.get("half")); }
		@Override public double[] collisionY(BlockState s) { return S.bool(s, "open") ? null : base.collisionY(s); }
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			if (w.get(from).name().equals(s.name())) return;
			Pos other = lower(s) ? pos.up() : pos.down();
			boolean p = w.hasNeighborSignal(pos) || w.hasNeighborSignal(other);
			if (p != S.bool(s, "powered")) {
				if (p != S.bool(s, "open")) w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + (p ? " opened" : " closed"));
				w.setBlock(pos, S.with(S.with(s, "powered", p), "open", p), TickWorld.UPDATE_CLIENTS);
			}
		}
		@Override public BlockState updateShape(TickWorld w, Pos pos, BlockState s, Dir to, BlockState n, Pos np) {
			Dir link = lower(s) ? Dir.UP : Dir.DOWN;
			if (to == link && n.name().equals(s.name()) && lower(n) != lower(s)) {
				BlockState c = s;
				for (String k : new String[]{"open", "powered", "facing", "hinge"}) if (n.get(k) != null) c = c.with(k, n.get(k));
				return c;
			}
			if (to == link && !n.name().equals(s.name())) return BlockState.AIR;
			if (to == Dir.DOWN && lower(s) && !w.behavior(n).sturdyTop(n)) return BlockState.AIR;
			return s;
		}
		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			if (!byHand) return;
			w.setBlock(pos, S.with(s, "open", !S.bool(s, "open")), TickWorld.UPDATE_ALL);
		}
	}

	/** TrapDoorBlock: open while powered (the open state follows only changes of power). */
	static final class Trapdoor extends MachineBlock {
		Trapdoor(String id) { super(id); }
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			boolean p = w.hasNeighborSignal(pos);
			if (p != S.bool(s, "powered")) {
				BlockState ns = s;
				if (S.bool(s, "open") != p) { ns = S.with(ns, "open", p); w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + (p ? " opened" : " closed")); }
				w.setBlock(pos, S.with(ns, "powered", p), TickWorld.UPDATE_CLIENTS);
				if (S.bool(ns, "waterlogged")) w.fluidTickAt(pos);
			}
		}
		@Override public void use(TickWorld w, Pos pos, BlockState s) {
			if (shortName.startsWith("iron")) return;
			w.setBlock(pos, S.with(s, "open", !S.bool(s, "open")), TickWorld.UPDATE_ALL);
		}
	}

	/** FenceGateBlock: open while powered. */
	static final class FenceGate extends MachineBlock {
		FenceGate(String id) { super(id); }
		@Override public void onNeighborUpdate(TickWorld w, Pos pos, BlockState s, Pos from) {
			boolean p = w.hasNeighborSignal(pos);
			if (p != S.bool(s, "powered")) {
				if (S.bool(s, "open") != p) w.event(SimEvent.Type.COMPONENT_CHANGED, pos, shortName + (p ? " opened" : " closed"));
				w.setBlock(pos, S.with(S.with(s, "powered", p), "open", p), TickWorld.UPDATE_CLIENTS);
			}
		}
		@Override public void use(TickWorld w, Pos pos, BlockState s) { w.setBlock(pos, S.with(s, "open", !S.bool(s, "open")), TickWorld.UPDATE_ALL); }
	}
}
