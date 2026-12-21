package blueprint.mod.core.machine.sim;


/**
 * Java's RailShape with the exit offsets that AbstractMinecart's EXITS map gives each shape (two exits {dx, dy, dz}
 * relative to the rail block). Ascending shapes rise toward the named side: ASCENDING_EAST climbs one block going east.
 */
public enum RailShape {
	NORTH_SOUTH("north_south", 0, 0, -1, 0, 0, 1),
	EAST_WEST("east_west", -1, 0, 0, 1, 0, 0),
	ASCENDING_EAST("ascending_east", -1, -1, 0, 1, 0, 0),
	ASCENDING_WEST("ascending_west", -1, 0, 0, 1, -1, 0),
	ASCENDING_NORTH("ascending_north", 0, 0, -1, 0, -1, 1),
	ASCENDING_SOUTH("ascending_south", 0, -1, -1, 0, 0, 1),
	SOUTH_EAST("south_east", 0, 0, 1, 1, 0, 0),
	SOUTH_WEST("south_west", 0, 0, 1, -1, 0, 0),
	NORTH_WEST("north_west", 0, 0, -1, -1, 0, 0),
	NORTH_EAST("north_east", 0, 0, -1, 1, 0, 0);

	public final String id;
	/** Exit a and exit b, {dx, dy, dz}. */
	public final int[] a, b;

	RailShape(String id, int ax, int ay, int az, int bx, int by, int bz) {
		this.id = id; this.a = new int[]{ax, ay, az}; this.b = new int[]{bx, by, bz};
	}

	public boolean isAscending() { return this == ASCENDING_EAST || this == ASCENDING_WEST || this == ASCENDING_NORTH || this == ASCENDING_SOUTH; }
	public boolean isCurve() { return ordinal() >= SOUTH_EAST.ordinal(); }

	public static RailShape byId(String id) {
		if (id != null) for (RailShape s : values()) if (s.id.equals(id)) return s;
		return NORTH_SOUTH;
	}

	public static RailShape of(BlockState s) { return byId(s.get("shape")); }
}
