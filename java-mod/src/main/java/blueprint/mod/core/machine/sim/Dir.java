package blueprint.mod.core.machine.sim;

/** The six block faces, with Minecraft's names and axis conventions (north = -z, east = +x). */
public enum Dir {
	DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);
	public final int dx, dy, dz;
	Dir(int dx, int dy, int dz) { this.dx = dx; this.dy = dy; this.dz = dz; }
	public String id() { return name().toLowerCase(); }
	public Dir opposite() {
		return switch (this) { case DOWN -> UP; case UP -> DOWN; case NORTH -> SOUTH; case SOUTH -> NORTH; case WEST -> EAST; case EAST -> WEST; };
	}
	public boolean horizontal() { return dy == 0; }
	public String axis() { return dx != 0 ? "x" : dy != 0 ? "y" : "z"; }
	public static Dir byId(String s) { return valueOf(s.toUpperCase()); }
	public static final Dir[] HORIZONTAL = {NORTH, EAST, SOUTH, WEST};
	/** Minecraft yaw: 0 = south (+z), 90 = west (-x), 180 = north, 270 = east. */
	public static Dir fromYaw(double yaw) {
		int i = (int) Math.floor(((yaw % 360 + 360) % 360) / 90.0 + 0.5) & 3;
		return switch (i) { case 0 -> SOUTH; case 1 -> WEST; case 2 -> NORTH; default -> EAST; };
	}
	public double yaw() {
		return switch (this) { case SOUTH -> 0; case WEST -> 90; case NORTH -> 180; case EAST -> 270; default -> 0; };
	}
	public Dir rotateCW() {
		return switch (this) { case NORTH -> EAST; case EAST -> SOUTH; case SOUTH -> WEST; case WEST -> NORTH; default -> this; };
	}
}
