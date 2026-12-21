package blueprint.mod.core.machine.sim;


import java.util.function.Predicate;

/**
 * Furnace, smoker and blast furnace (AbstractFurnaceBlockEntity.serverTick). Slots: 0 input, 1 fuel, 2 result.
 * Furnace: 200 gt per item, smelting recipes. Smoker and blast furnace: 100 gt per item, only smoking/blasting
 * recipes, and fuel burns for half as long, so every type smelts the same number of items per fuel item.
 * The block is lit (lit=true, light 13) while fuel burns; comparators read the three slots.
 */
public final class Furnace extends MachineBlock {
	public static final int INPUT = 0, FUEL = 1, RESULT = 2;

	Furnace(String id) { super(id); }

	/** One furnace's block entity. */
	public static final class State {
		final String type;
		final String[] ids = new String[3];
		final int[] counts = new int[3];
		int litTime, litDuration, cookProgress, cookTotal;
		/** Items smelted and fuel items used since the furnace was created (for farm measurements). */
		public long smelted, fuelUsed;

		State(String type) { this.type = type; this.cookTotal = cookTime(type); }

		public String id(int slot) { return ids[slot]; }
		public int count(int slot) { return counts[slot]; }
		public boolean isLit() { return litTime > 0; }
		public int litTime() { return litTime; }
		public int cookProgress() { return cookProgress; }
		public int cookTotal() { return cookTotal; }

		String recipeType() { return type.equals("smoker") ? "smoking" : type.equals("blast_furnace") ? "blasting" : "smelting"; }
		static int cookTime(String type) { return type.equals("furnace") ? 200 : 100; }
		int burnDuration(String fuel) { int t = Fuel.burnTicks(fuel); return type.equals("furnace") ? t : t / 2; }

		/** Sets a slot directly (tests, blueprints). Setting a different input item restarts the cook timer, as in Java. */
		public void set(TickWorld w, Pos p, int slot, String id, int count) {
			String nid = count > 0 ? S.ns(id) : null;
			if (slot == INPUT && !java.util.Objects.equals(nid, ids[INPUT])) { cookTotal = cookTime(type); cookProgress = 0; }
			ids[slot] = nid; counts[slot] = Math.max(0, count);
			MachineIO.comparators(w, p);
		}

		boolean canPlace(int slot, String id) {
			if (slot == RESULT) return false;
			if (slot == INPUT) return true;
			return Fuel.isFuel(id) || id.equals("minecraft:bucket") && !"minecraft:bucket".equals(ids[FUEL]);
		}

		boolean insert(TickWorld w, Pos p, Dir face, String id) {
			int[] slots = face == Dir.UP ? new int[]{INPUT} : face == Dir.DOWN ? new int[]{RESULT, FUEL} : new int[]{FUEL};
			for (int slot : slots) {
				if (!canPlace(slot, id)) continue;
				if (counts[slot] == 0) { set(w, p, slot, id, 1); return true; }
				if (ids[slot].equals(id) && counts[slot] < SimContainer.maxStack(id)) { counts[slot]++; MachineIO.comparators(w, p); return true; }
			}
			return false;
		}

		/** The bottom face gives results, then empty buckets from the fuel slot. */
		String extractDown(TickWorld w, Pos p, Predicate<String> fits) {
			for (int slot : new int[]{RESULT, FUEL}) {
				if (counts[slot] == 0) continue;
				if (slot == FUEL && !ids[slot].equals("minecraft:bucket") && !ids[slot].equals("minecraft:water_bucket")) continue;
				String id = ids[slot];
				if (!fits.test(id)) continue;
				if (--counts[slot] == 0) ids[slot] = null;
				MachineIO.comparators(w, p);
				return id;
			}
			return null;
		}

		int signal() { return MachineIO.signal(ids, counts); }
	}

	// ------------------------------------------------------------------------------------------------ block entity tick

	/** AbstractFurnaceBlockEntity.serverTick. */
	static void serverTick(TickWorld w, Pos pos, State f) {
		boolean wasLit = f.isLit();
		boolean changed = false;
		if (f.isLit()) f.litTime--;
		boolean hasInput = f.counts[INPUT] > 0, hasFuel = f.counts[FUEL] > 0;
		if (f.isLit() || hasFuel && hasInput) {
			MachineRecipes.Output recipe = hasInput ? MachineRecipes.get().cook(f.recipeType(), f.ids[INPUT]) : null;
			if (!f.isLit() && canBurn(recipe, f)) {
				f.litTime = f.burnDuration(f.ids[FUEL]);
				f.litDuration = f.litTime;
				if (f.isLit()) {
					changed = true;
					if (hasFuel) {
						String fuel = f.ids[FUEL];
						f.fuelUsed++;
						if (--f.counts[FUEL] == 0) {
							f.ids[FUEL] = null;
							if (fuel.equals("minecraft:lava_bucket")) { f.ids[FUEL] = "minecraft:bucket"; f.counts[FUEL] = 1; }
						}
						w.event(SimEvent.Type.OTHER, pos, f.type + " burns 1x " + fuel);
					}
				}
			}
			if (f.isLit() && canBurn(recipe, f)) {
				f.cookProgress++;
				if (f.cookProgress == f.cookTotal) {
					f.cookProgress = 0;
					f.cookTotal = State.cookTime(f.type);
					burn(recipe, f);
					f.smelted++;
					w.event(SimEvent.Type.SMELTED, pos, f.type + " made " + recipe.count() + "x " + recipe.id());
					changed = true;
				}
			} else f.cookProgress = 0;
		} else if (!f.isLit() && f.cookProgress > 0) {
			f.cookProgress = Math.max(0, Math.min(f.cookProgress - 2, f.cookTotal));
		}
		if (wasLit != f.isLit()) {
			changed = true;
			BlockState s = w.get(pos);
			w.setBlock(pos, S.with(s, "lit", f.isLit()), TickWorld.UPDATE_ALL);
		}
		if (changed) MachineIO.comparators(w, pos);
	}

	private static boolean canBurn(MachineRecipes.Output r, State f) {
		if (f.counts[INPUT] == 0 || r == null) return false;
		if (f.counts[RESULT] == 0) return true;
		if (!f.ids[RESULT].equals(r.id())) return false;
		int max = SimContainer.maxStack(r.id());
		return f.counts[RESULT] + r.count() <= max;
	}

	private static void burn(MachineRecipes.Output r, State f) {
		if (f.counts[RESULT] == 0) { f.ids[RESULT] = r.id(); f.counts[RESULT] = r.count(); }
		else f.counts[RESULT] += r.count();
		if (f.ids[INPUT].equals("minecraft:wet_sponge") && "minecraft:bucket".equals(f.ids[FUEL]) && f.counts[FUEL] == 1) f.ids[FUEL] = "minecraft:water_bucket";
		if (--f.counts[INPUT] == 0) f.ids[INPUT] = null;
	}

	// ------------------------------------------------------------------------------------------------ block

	@Override public void onPlace(TickWorld w, Pos pos, BlockState s, BlockState old, boolean moved) { MachineWorld.of(w).track(pos, s); }
	@Override public void onRemove(TickWorld w, Pos pos, BlockState s, BlockState repl, boolean moved) {
		if (repl.name().equals(s.name())) return;
		State f = MachineWorld.of(w).furnaces.remove(pos);
		if (f != null && !moved) for (int i = 0; i < 3; i++) if (f.counts[i] > 0) w.popResource(pos, f.ids[i], f.counts[i]);
	}
	@Override public boolean hasComparatorOutput(BlockState s) { return true; }
	@Override public int comparatorOutput(TickWorld w, Pos pos, BlockState s) { State f = MachineWorld.of(w).furnace(w, pos); return f == null ? 0 : f.signal(); }
	@Override public int lightEmission(BlockState s) { return S.bool(s, "lit") ? 13 : 0; }
}
