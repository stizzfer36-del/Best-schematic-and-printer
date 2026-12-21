package blueprint.mod.core.machine.sim;


import java.util.Map;

/**
 * Java's FluidState: a type (water or lava), an amount 1-8, whether it is falling, and whether it is a source.
 * Block level 0 is a source, 1-7 flowing with amount 8-level, 8-15 falling (amount 8).
 */
public record FluidState(String type, int amount, boolean falling, boolean source) {
	public static final String WATER = "minecraft:water", LAVA = "minecraft:lava";
	public static final FluidState EMPTY = new FluidState(null, 0, false, false);

	static FluidState sourceOf(String type) { return new FluidState(type, 8, false, true); }
	static FluidState flowing(String type, int amount, boolean falling) { return new FluidState(type, amount, falling, false); }

	public boolean isEmpty() { return type == null; }
	public boolean isSource() { return source; }
	public boolean isWater() { return WATER.equals(type); }
	public boolean isLava() { return LAVA.equals(type); }
	public boolean is(String t) { return t != null && t.equals(type); }
	/** Tick key: Java schedules source and flowing fluids as different fluid types. */
	public String key() { return isEmpty() ? "" : source ? type : type.replace("minecraft:", "minecraft:flowing_"); }
	public float ownHeight() { return isEmpty() ? 0 : amount / 9.0F; }

	public BlockState legacy() {
		if (isEmpty()) return BlockState.AIR;
		int level = source ? 0 : 8 - Math.min(amount, 8) + (falling ? 8 : 0);
		return new BlockState(type, Map.of("level", String.valueOf(level)));
	}

	public static FluidState of(BlockState s) {
		if (s == null) return EMPTY;
		FluidState f = s.fluid;
		return f != null ? f : (s.fluid = make(s));
	}
	private static FluidState make(BlockState s) {
		if (s.isAir()) return EMPTY;
		if (s.isWater() || s.isLava()) {
			int l = S.num(s, "level", 0);
			if (l == 0) return sourceOf(s.name());
			if (l >= 8) return flowing(s.name(), 8, true);
			return flowing(s.name(), 8 - l, false);
		}
		if (S.waterlogged(s)) return sourceOf(WATER);
		switch (s.shortName()) {
			case "kelp", "kelp_plant", "seagrass", "tall_seagrass", "bubble_column": return sourceOf(WATER);
			default: return EMPTY;
		}
	}
}
