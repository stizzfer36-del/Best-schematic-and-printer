package blueprint.mod.core.machine.sim;

/** Integer block position. Immutable, hashable, ordered y then z then x. */
public record Pos(int x, int y, int z) implements Comparable<Pos> {
	public static final Pos ORIGIN = new Pos(0, 0, 0);
	public Pos add(int dx, int dy, int dz) { return new Pos(x + dx, y + dy, z + dz); }
	public Pos add(Pos o) { return new Pos(x + o.x, y + o.y, z + o.z); }
	public Pos sub(Pos o) { return new Pos(x - o.x, y - o.y, z - o.z); }
	public Pos offset(Dir d) { return add(d.dx, d.dy, d.dz); }
	public Pos up() { return add(0, 1, 0); }
	public Pos down() { return add(0, -1, 0); }
	public int chunkX() { return Math.floorDiv(x, 16); }
	public int chunkZ() { return Math.floorDiv(z, 16); }
	public double distSqToCenter(double px, double py, double pz) {
		double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
		return dx * dx + dy * dy + dz * dz;
	}
	public int manhattan(Pos o) { return Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z); }
	@Override public int compareTo(Pos o) {
		if (y != o.y) return Integer.compare(y, o.y);
		if (z != o.z) return Integer.compare(z, o.z);
		return Integer.compare(x, o.x);
	}
	@Override public String toString() { return x + "," + y + "," + z; }
	public static Pos parse(String s) {
		String[] p = s.trim().split("\\s*,\\s*");
		return new Pos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
	}
}
