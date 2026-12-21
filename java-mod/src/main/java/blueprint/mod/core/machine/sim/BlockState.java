package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * A block id plus its properties, e.g. {@code minecraft:oak_stairs[facing=north,half=bottom]}.
 * Properties are kept sorted so equal states print and hash the same.
 * {@link #UNKNOWN} is used when a backend could not read a cell; it never equals a real state.
 */
public final class BlockState implements Comparable<BlockState> {
	public static final BlockState AIR = new BlockState("minecraft:air", Map.of());
	public static final BlockState UNKNOWN = new BlockState("?unknown", Map.of());

	private final String name;
	private final SortedMap<String, String> props;
	private final String text;

	public BlockState(String name, Map<String, String> props) {
		this.name = name.contains(":") || name.startsWith("?") ? name : "minecraft:" + name;
		this.props = Collections.unmodifiableSortedMap(new TreeMap<>(props));
		StringBuilder sb = new StringBuilder(this.name);
		if (!this.props.isEmpty()) {
			sb.append('[');
			boolean first = true;
			for (var e : this.props.entrySet()) {
				if (!first) sb.append(',');
				first = false;
				sb.append(e.getKey()).append('=').append(e.getValue());
			}
			sb.append(']');
		}
		this.text = sb.toString();
	}

	public static BlockState of(String name) { return parse(name); }

	public static BlockState parse(String s) {
		s = s.trim();
		int b = s.indexOf('[');
		if (b < 0) return new BlockState(s, Map.of());
		if (!s.endsWith("]")) throw new IllegalArgumentException("bad block state: " + s);
		String name = s.substring(0, b);
		Map<String, String> m = new TreeMap<>();
		String inner = s.substring(b + 1, s.length() - 1).trim();
		if (!inner.isEmpty()) for (String kv : inner.split(",")) {
			int eq = kv.indexOf('=');
			if (eq < 0) throw new IllegalArgumentException("bad property in " + s);
			m.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
		}
		return new BlockState(name, m);
	}

	public String name() { return name; }
	public String shortName() { int i = name.indexOf(':'); return i < 0 ? name : name.substring(i + 1); }
	public SortedMap<String, String> props() { return props; }
	public String get(String k) { return props.get(k); }
	// what this state means to the simulator, worked out once
	FluidState fluid; BlockBehavior behavior; int behaviorAt = -1;
	private final Map<String, BlockState> next = new java.util.concurrent.ConcurrentHashMap<>();
	public BlockState with(String k, String v) { return next.computeIfAbsent(k + "=" + v, q -> make(k, v)); }
	private BlockState make(String k, String v) {
		Map<String, String> m = new TreeMap<>(props);
		if (v == null) m.remove(k); else m.put(k, v);
		return new BlockState(name, m);
	}
	public boolean isAir() { return name.equals("minecraft:air") || name.equals("minecraft:cave_air") || name.equals("minecraft:void_air"); }
	public boolean isUnknown() { return this == UNKNOWN || name.equals("?unknown"); }
	public boolean isWater() { return name.equals("minecraft:water"); }
	public boolean isLava() { return name.equals("minecraft:lava"); }
	public boolean isFluid() { return isWater() || isLava(); }
	public boolean isFluidSource() { return isFluid() && "0".equals(props.getOrDefault("level", "0")); }

	@Override public boolean equals(Object o) { return this == o || o instanceof BlockState b && b.text.equals(text); }
	@Override public int hashCode() { return text.hashCode(); }
	@Override public String toString() { return text; }
	@Override public int compareTo(BlockState o) { return text.compareTo(o.text); }
}
