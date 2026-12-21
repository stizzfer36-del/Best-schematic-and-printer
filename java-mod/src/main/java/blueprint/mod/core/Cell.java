package blueprint.mod.core;

/** One block position, for code that does not know the game. */
public record Cell(int x, int y, int z) implements Comparable<Cell> {
	public Cell plus(int dx, int dy, int dz) { return new Cell(x + dx, y + dy, z + dz); }
	public int steps(Cell o) { return Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z); }
	public double far(Cell o) { return Math.sqrt(Math.pow(x - o.x, 2) + Math.pow(y - o.y, 2) + Math.pow(z - o.z, 2)); }
	@Override public int compareTo(Cell o) { return y != o.y ? Integer.compare(y, o.y) : x != o.x ? Integer.compare(x, o.x) : Integer.compare(z, o.z); }
	@Override public String toString() { return x + " " + y + " " + z; }
	/** Reads what toString wrote. */
	public static Cell of(String s) { String[] p = s.trim().split("[ ,]+"); return new Cell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])); }
}
