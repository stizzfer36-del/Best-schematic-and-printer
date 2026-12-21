package blueprint.mod.core.machine;

import blueprint.mod.core.Cell;
import blueprint.mod.core.machine.sim.*;
import java.util.*;

/** A piece of world or a blueprint as plain names and properties, for everything that reasons about machines without the game. */
public final class Grid {
	/** Items in a container, as far as somebody looked. */
	public record Stack(int slot, String id, int count) {}
	public record Cart(String id, double x, double y, double z) {}
	public final Map<Pos, BlockState> cells = new HashMap<>();
	/** What was seen inside containers. A container that is not in here was never opened: its content is not known, not empty. */
	public final Map<Pos, List<Stack>> contents = new HashMap<>();
	public final List<Cart> carts = new ArrayList<>();
	/** The mob of a spawner block, where it is known. */
	public final Map<Pos, String> spawners = new HashMap<>();
	/** Animals, villagers and golems seen in it, by kind. They do things here that the simulator does not play. */
	public final Set<String> living = new TreeSet<>();
	/** Cells whose chunk was not loaded: never taken for air. */
	public final Set<Pos> unseen = new HashSet<>();
	private final Map<String, String> facts = new TreeMap<>();

	public static Pos pos(Cell c) { return new Pos(c.x(), c.y(), c.z()); }
	public static Cell cell(Pos p) { return new Cell(p.x(), p.y(), p.z()); }
	public static String say(Pos p) { return p.x() + " " + p.y() + " " + p.z(); }

	private static final Map<String, BlockState> READ = new java.util.concurrent.ConcurrentHashMap<>();
	/** state: "minecraft:hopper[enabled=true,facing=down]". */
	public Grid put(Pos p, String state) { BlockState s = READ.computeIfAbsent(state, BlockState::parse); if (!s.isAir()) cells.put(p, s); return this; }
	public Grid put(int x, int y, int z, String state) { return put(new Pos(x, y, z), state); }
	public BlockState at(Pos p) { return cells.getOrDefault(p, BlockState.AIR); }

	/** What the real game says about the shape of a block the simulator has no name for. top less than 0: nothing to bump into. */
	public void fact(String id, boolean carriesPower, double bottom, double top, boolean givesPower) {
		if (Known.of(id) != Known.Kind.UNKNOWN) return; boolean blockEntity = givesPower || Known.active(id);
		facts.put(id, blockEntity ? "holds something the simulator cannot play" : "stands as a plain block"); Known.tell(id, carriesPower, bottom, top, blockEntity);
	}
	/** Names the simulator does not play, each with what was done about it. */
	public Map<String, String> unknown() {
		Map<String, String> m = new TreeMap<>();
		for (BlockState s : new HashSet<>(cells.values())) if (Known.of(s.name()) == Known.Kind.UNKNOWN) m.put(s.shortName(), facts.getOrDefault(s.name(), "taken for a full block"));
		return m;
	}
	/** Unknown blocks that may do something: with one of these a run proves nothing. */
	public List<String> blind() { return unknown().entrySet().stream().filter(e -> !e.getValue().startsWith("stands")).map(Map.Entry::getKey).toList(); }

	public Pos low() { int x = Integer.MAX_VALUE, y = x, z = x; for (Pos p : cells.keySet()) { x = Math.min(x, p.x()); y = Math.min(y, p.y()); z = Math.min(z, p.z()); } return cells.isEmpty() ? Pos.ORIGIN : new Pos(x, y, z); }
	public Pos high() { int x = Integer.MIN_VALUE, y = x, z = x; for (Pos p : cells.keySet()) { x = Math.max(x, p.x()); y = Math.max(y, p.y()); z = Math.max(z, p.z()); } return cells.isEmpty() ? Pos.ORIGIN : new Pos(x, y, z); }
	public List<Pos> all(java.util.function.Predicate<BlockState> what) { return cells.entrySet().stream().filter(e -> what.test(e.getValue())).map(Map.Entry::getKey).sorted().toList(); }

	private static final Set<String> ACTS = Set.of("villager", "iron_golem", "snow_golem", "copper_golem", "chicken", "cow", "mooshroom", "sheep", "pig", "rabbit", "goat", "bee", "turtle", "frog", "armadillo", "sniffer", "allay", "hoglin", "strider", "zombie_villager", "piglin", "warden");
	/** Notes an entity seen in the copied piece, when a machine may live on what it does. */
	public void lives(String id) { String n = id.startsWith("minecraft:") ? id.substring(10) : id; if (ACTS.contains(n)) living.add(n); }

	static boolean store(BlockState s) { String n = s.shortName(); return n.equals("chest") || n.equals("barrel") || n.endsWith("copper_chest") || n.endsWith("shulker_box"); }
	static boolean holds(BlockState s) { String n = s.shortName(); return store(s) || n.equals("trapped_chest") || n.equals("hopper") || n.equals("dropper") || n.equals("dispenser") || n.equals("crafter") || n.equals("furnace") || n.equals("smoker") || n.equals("blast_furnace") || n.equals("composter"); }
	public static int slots(BlockState s) { String n = s.shortName(); return n.equals("hopper") ? 5 : n.equals("dropper") || n.equals("dispenser") || n.equals("crafter") ? 9 : n.endsWith("furnace") || n.equals("smoker") ? 3 : store(s) || n.equals("trapped_chest") ? 27 : 0; }
}
