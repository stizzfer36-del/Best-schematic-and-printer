package blueprint.mod.core.machine.sim;


/** Small block-state property helpers. */
final class S {
	private S() {}
	static final BlockState AIR = BlockState.AIR;

	static boolean is(BlockState s, String shortName) { return s.name().equals("minecraft:" + shortName); }
	static boolean bool(BlockState s, String k) { return "true".equals(s.get(k)); }
	static boolean bool(BlockState s, String k, boolean def) { String v = s.get(k); return v == null ? def : "true".equals(v); }
	static int num(BlockState s, String k, int def) {
		String v = s.get(k);
		if (v == null) return def;
		try { return Integer.parseInt(v); } catch (NumberFormatException e) { return def; }
	}
	static Dir dir(BlockState s, String k, Dir def) {
		String v = s.get(k);
		if (v == null) return def;
		try { return Dir.byId(v); } catch (IllegalArgumentException e) { return def; }
	}
	static Dir facing(BlockState s) { return dir(s, "facing", Dir.NORTH); }
	static BlockState with(BlockState s, String k, Object v) { return s.with(k, String.valueOf(v)); }
	static BlockState state(String s) { return BlockState.parse(ns(s)); }
	static String ns(String id) { return id.contains(":") ? id : "minecraft:" + id; }
	static String shortId(String id) { return id.startsWith("minecraft:") ? id.substring(10) : id; }
	static boolean waterlogged(BlockState s) { return bool(s, "waterlogged"); }
	static boolean waterloggable(BlockState s) { return s.get("waterlogged") != null; }
	static Dir clockwise(Dir d) { return d.rotateCW(); }
	static Dir counterClockwise(Dir d) { return d.rotateCW().rotateCW().rotateCW(); }
	static Dir byOrdinal(int i) { return Dir.values()[(i & 7) % 6]; }
}
