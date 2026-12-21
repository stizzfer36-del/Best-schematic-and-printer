package blueprint.mod.core.machine.sim;


import java.util.*;

import static blueprint.mod.core.machine.sim.Dir.*;

/**
 * A deterministic game-tick simulator of the Java Edition rules that farms depend on.
 *
 * <p>Each call of {@link #step(int)} runs whole game ticks in Java's order: the game time advances, then scheduled
 * block ticks run (ordered by due time, priority, then scheduling order), then fluid ticks, then random ticks
 * ({@link #setRandomTickSpeed randomTickSpeed} picks per 16x16x16 section), then block events (pistons) until none
 * are left, then entities (items, falling blocks), then block entities (hoppers, moving piston blocks).
 * Block updates and shape updates go through a replica of Java's CollectingNeighborUpdater, so they run depth-first
 * in Java's order (west, east, down, up, north, south for block updates; west, east, north, south, down, up for shape
 * updates). See SIMPLIFICATIONS.md for what is left out.
 *
 * <p>Unset positions are air. Everything is seeded: the same blueprint, seed and calls give the same events.
 */
public final class TickWorld {
	public static final int UPDATE_NEIGHBORS = 1, UPDATE_CLIENTS = 2, UPDATE_INVISIBLE = 4, UPDATE_KNOWN_SHAPE = 16,
			UPDATE_SUPPRESS_DROPS = 32, UPDATE_MOVE_BY_PISTON = 64, UPDATE_ALL = 3;
	public static final int PRIORITY_EXTREMELY_HIGH = -3, PRIORITY_VERY_HIGH = -2, PRIORITY_HIGH = -1, PRIORITY_NORMAL = 0;
	static final Dir[] UPDATE_ORDER = {WEST, EAST, DOWN, UP, NORTH, SOUTH};
	static final Dir[] SHAPE_ORDER = {WEST, EAST, NORTH, SOUTH, DOWN, UP};

	public enum Phase { IDLE, BLOCK_TICKS, FLUID_TICKS, RANDOM_TICKS, BLOCK_EVENTS, ENTITIES, BLOCK_ENTITIES }

	/** A block entity that ticks in the block-entity phase. */
	interface Ticker { void tick(TickWorld w); boolean isRemoved(); }

	private final HashMap<Pos, BlockState> blocks = new HashMap<>();
	private final TreeMap<Pos, Integer> tickingSections = new TreeMap<>();
	final Random random;
	private long gameTime;
	private int randomTickSpeed = 3;
	private Phase phase = Phase.IDLE;
	private final TickQueue blockTicks = new TickQueue(), fluidTicks = new TickQueue();
	private final LinkedHashSet<BlockEvent> blockEvents = new LinkedHashSet<>();
	private final List<SimEvent> events = new ArrayList<>();
	private final List<ItemEntity> items = new ArrayList<>();
	private final List<FallingBlockEntity> fallingBlocks = new ArrayList<>();
	private final List<Entity> entities = new ArrayList<>(), pendingEntities = new ArrayList<>();
	private final List<WorldSystem> systems = new ArrayList<>();
	private final Map<String, Object> attachments = new HashMap<>();
	private final HashMap<Pos, SimContainer> containers = new HashMap<>();
	private final HashMap<Pos, HopperTicker> hoppers = new HashMap<>();
	private final HashMap<Pos, Integer> comparatorOutput = new HashMap<>();
	private final HashMap<Pos, MovingPistonEntity> moving = new HashMap<>();
	private final List<Ticker> tickers = new ArrayList<>(), pendingTickers = new ArrayList<>();
	final FluidLogic fluids = new FluidLogic(this);
	private final Updater updater = new Updater();
	/** Java's RedStoneWireBlock.shouldSignal: false while a wire computes its own input, so wires don't feed each other through blocks. */
	boolean wireSignals = true;
	int nextEntityId;

	public TickWorld(long seed) { this.random = new Random(seed); Modules.installAll(this); }

	// ------------------------------------------------------------------------------------------------ extension points
	/** Adds an entity; it ticks from the next entity phase on. */
	public <E extends Entity> E addEntity(E e) { pendingEntities.add(e); return e; }
	public List<Entity> entities() { List<Entity> l = new ArrayList<>(entities); l.addAll(pendingEntities); return Collections.unmodifiableList(l); }
	public void addSystem(WorldSystem s) { systems.add(s); }
	public List<WorldSystem> systems() { return Collections.unmodifiableList(systems); }
	/** Per-world state a module keeps (light engine, mob caps, raid manager...), by key. */
	@SuppressWarnings("unchecked") public <T> T attachment(String key, java.util.function.Supplier<T> make) { return (T) attachments.computeIfAbsent(key, k -> make.get()); }
	public Random random() { return random; }
	private void runSystems(WorldSystem.When when) { for (WorldSystem s : systems) if (s.phase() == when) s.tick(this); }

	/** A settled world: blocks are placed without updates, so nothing starts before it is asked to ({@link #updateAll}). */
	public static TickWorld of(Map<Pos, BlockState> cells, long seed) {
		TickWorld w = new TickWorld(seed);
		for (var e : cells.entrySet()) {
			BlockState s = e.getValue();
			if (s == null || s.isAir() || s.isUnknown()) continue;
			w.put(e.getKey(), s);
			w.createBlockEntity(e.getKey(), s);
		}
		return w;
	}

	// ------------------------------------------------------------------------------------------------ public API

	public BlockState get(Pos p) { BlockState s = blocks.get(p); return s == null ? BlockState.AIR : s; }
	public BlockState get(int x, int y, int z) { return get(new Pos(x, y, z)); }

	/** Places a block like a player or command would: block updates and shape updates (flags 3). */
	public void set(Pos p, BlockState s) { setBlock(p, s == null ? BlockState.AIR : s, UPDATE_ALL); }
	public void set(Pos p, String state) { set(p, BlockState.parse(state)); }
	public void set(int x, int y, int z, String state) { set(new Pos(x, y, z), state); }
	/** Places a block with no updates at all (like a blueprint being pasted). */
	public void setSilently(Pos p, BlockState s) {
		BlockState old = get(p);
		removeBlockEntityIfChanged(p, old, s, true);
		put(p, s);
		createBlockEntity(p, s);
	}

	public long gameTime() { return gameTime; }
	public void setRandomTickSpeed(int v) { randomTickSpeed = Math.max(0, v); }
	public int randomTickSpeed() { return randomTickSpeed; }
	public Phase phase() { return phase; }
	/** Java's ServerLevel.isHandlingTick: true while scheduled block/fluid ticks run. */
	public boolean isHandlingTick() { return phase == Phase.BLOCK_TICKS || phase == Phase.FLUID_TICKS; }

	public List<SimEvent> events() { return Collections.unmodifiableList(events); }
	public void clearEvents() { events.clear(); }
	public List<SimEvent> events(SimEvent.Type t) { List<SimEvent> l = new ArrayList<>(); for (SimEvent e : events) if (e.type() == t) l.add(e); return l; }

	public List<ItemEntity> items() { return Collections.unmodifiableList(items); }
	public List<FallingBlockEntity> fallingBlocks() { return Collections.unmodifiableList(fallingBlocks); }
	public Map<Pos, BlockState> blocks() { return Collections.unmodifiableMap(blocks); }

	/** Item id -> count inside the container at {@code p} (chest, barrel, hopper, dropper, dispenser); empty if none. */
	public Map<String, Integer> container(Pos p) { SimContainer c = containers.get(p); return c == null ? Map.of() : c.asMap(); }
	public SimContainer containerAt(Pos p) { return containers.get(p); }
	/** The other half of a double chest, or null. */
	public Pos otherHalf(Pos p) {
		BlockState s = get(p);
		String t = s.get("type");
		if (!S.is(s, "chest") && !S.is(s, "trapped_chest") && !s.shortName().endsWith("copper_chest") || t == null || t.equals("single")) return null;
		Pos q = p.offset(t.equals("left") ? S.facing(s).rotateCW() : S.counterClockwise(S.facing(s)));
		BlockState o = get(q);
		return o.name().equals(s.name()) && !t.equals(o.get("type")) && !"single".equals(o.get("type")) ? q : null;
	}
	/** The slots behind a container block in Java's order: a double chest has its right half first. */
	List<SimContainer> partsAt(Pos p) {
		SimContainer c = containers.get(p);
		if (c == null) return List.of();
		Pos q = otherHalf(p);
		SimContainer o = q == null ? null : containers.get(q);
		return o == null ? List.of(c) : "right".equals(get(p).get("type")) ? List.of(c, o) : List.of(o, c);
	}
	/** Something else than a hopper filled this hopper while it was empty: it waits 8 ticks before it passes anything on. */
	void filled(Pos p, boolean wasEmpty) { HopperTicker h = wasEmpty ? hoppers.get(p) : null; if (h != null && h.cooldown <= 8) h.cooldown = 8; }
	boolean insertAt(Pos p, String id) { for (SimContainer c : partsAt(p)) if (c.insertOne(id)) return true; return false; }
	/** Takes the first item that is wanted; null when there is none. */
	String takeAt(Pos p, java.util.function.Predicate<String> wanted) {
		for (SimContainer c : partsAt(p)) for (int i = 0; i < c.size(); i++) if (c.counts[i] > 0 && wanted.test(c.ids[i])) return c.removeOne(i);
		return null;
	}
	/** Puts items into a container (both halves of a double chest); returns how many did not fit. */
	int insertAll(Pos p, String id, int n) { for (SimContainer c : partsAt(p)) n = n > 0 ? c.add(id, n) : 0; return n; }

	/** Puts items into a container; returns how many did not fit. */
	public int insert(Pos p, String item, int count) { SimContainer c = containers.get(p); return c == null ? count : c.add(item, count); }

	/** Puts items into one slot of whatever holds items here: container, furnace or crafter. */
	public void fill(Pos p, int slot, String id, int count) {
		SimContainer c = containers.get(p); BlockState s = get(p);
		if (c != null) { if (slot >= 0 && slot < c.size()) c.put(slot, id, count); }
		else if (MachineWorld.isFurnace(s) && slot >= 0 && slot < 3) MachineWorld.of(this).furnace(this, p).set(this, p, slot, id, count);
		else if (S.is(s, "crafter") && slot >= 0 && slot < 9) MachineWorld.of(this).crafter(this, p).set(this, p, slot, id, count);
	}

	/** Redstone level at a component or block: a dust's power, a comparator's output, a source's output, else the level it is powered at. */
	public int power(Pos p) {
		BlockState s = get(p);
		String n = s.shortName();
		switch (n) {
			case "redstone_wire": return S.num(s, "power", 0);
			case "comparator": return S.bool(s, "powered") ? comparatorOutput(p) : 0;
			case "repeater": case "observer": return S.bool(s, "powered") ? 15 : 0;
			case "redstone_torch": case "redstone_wall_torch": return S.bool(s, "lit", true) ? 15 : 0;
			case "lever": return S.bool(s, "powered") ? 15 : 0;
			case "redstone_block": return 15;
			default:
				if (n.endsWith("_button")) return S.bool(s, "powered") ? 15 : 0;
				return Math.max(getDirectSignalTo(p), getBestNeighborSignal(p));
		}
	}

	/** Whether a component is on (powered/lit), or whether a block receives any redstone power. */
	public boolean isPowered(Pos p) {
		BlockState s = get(p);
		if (s.get("powered") != null) return S.bool(s, "powered");
		if (s.get("lit") != null && s.shortName().startsWith("redstone")) return S.bool(s, "lit");
		if (S.is(s, "redstone_wire")) return S.num(s, "power", 0) > 0;
		if (S.is(s, "redstone_block")) return true;
		return hasNeighborSignal(p);
	}

	public int comparatorOutput(Pos p) { return comparatorOutput.getOrDefault(p, 0); }
	void setComparatorOutput(Pos p, int v) { comparatorOutput.put(p, v); }

	/** Flips a lever or presses a button (or any other right-click behaviour). */
	public void use(Pos p) { BlockState s = get(p); behavior(s).use(this, p, s); }
	public void toggleLever(Pos p) { use(p); }
	public void pressButton(Pos p) { use(p); }

	/** Sets a growth property (age/stage) directly, without updates. */
	public void forceGrowthStage(Pos p, int age) {
		BlockState s = get(p);
		String k = s.get("age") != null || !S.is(s, "bamboo") ? "age" : "stage";
		put(p, S.with(s, k, age));
	}

	/**
	 * Lets a copy of a machine that may have been running go on: the copy has the states of the blocks, but not the ticks they wait for and not what a comparator gives.
	 * Without this an observer copied while it was on would stay on for ever.
	 */
	public void resume() {
		List<Pos> all = new ArrayList<>(blocks.keySet());
		Collections.sort(all);
		for (int i = 0, n = 1; i < 16 && n > 0; i++) {
			n = 0;
			for (Pos p : all) {
				BlockState s = get(p);
				if (!(behavior(s) instanceof Diode.Comparator c) || !S.bool(s, "powered")) continue;
				int v = c.calculateOutputSignal(this, p, s);
				if (v != comparatorOutput(p)) { setComparatorOutput(p, v); n++; }
			}
		}
		for (Pos p : all) {
			BlockState s = get(p);
			String n = s.shortName();
			boolean on = S.bool(s, "powered");
			if (n.equals("observer") && on) scheduleTick(p, s.name(), 2);
			else if (n.endsWith("_button") && on) scheduleTick(p, s.name(), 10);
			else if ((n.equals("detector_rail") || n.equals("tripwire")) && on) scheduleTick(p, s.name(), 1);
			else if (n.endsWith("_pressure_plate") && (on || S.num(s, "power", 0) > 0)) scheduleTick(p, s.name(), 1);
			else if (n.equals("target") && S.num(s, "power", 0) > 0) scheduleTick(p, s.name(), 8);
			else if (n.equals("composter") && S.num(s, "level", 0) == 7) scheduleTick(p, s.name(), 20);
		}
		updateAll();
	}

	/** Runs a block update on every block (a "BUD sweep"), e.g. after loading a blueprint that has pending power or fluids. */
	public void updateAll() {
		List<Pos> all = new ArrayList<>(blocks.keySet());
		Collections.sort(all);
		for (Pos p : all) {
			BlockState s = get(p);
			behavior(s).onNeighborUpdate(this, p, s, p);
			FluidState fs = fluidState(s);
			if (!fs.isEmpty()) scheduleFluidTick(p, fs.key(), fluids.tickDelay(fs.type()));
		}
	}

	public ItemEntity spawnItem(String id, int count, double x, double y, double z, double vx, double vy, double vz) {
		ItemEntity e = new ItemEntity(nextEntityId++, SimContainer.norm(id), count, x, y, z);
		e.vx = vx; e.vy = vy; e.vz = vz;
		items.add(e);
		return e;
	}

	public void step(int ticks) { for (int i = 0; i < ticks; i++) tick(); }

	/** Steps until {@code cond} holds or {@code maxTicks} pass; returns the ticks run, or -1 if it never held. */
	public long stepUntil(java.util.function.BooleanSupplier cond, int maxTicks) {
		for (int i = 0; i < maxTicks; i++) { if (cond.getAsBoolean()) return i; tick(); }
		return cond.getAsBoolean() ? maxTicks : -1;
	}

	public BlockBehavior behavior(BlockState s) { return BlockBehaviors.of(s); }

	// ------------------------------------------------------------------------------------------------ tick loop

	private void tick() {
		gameTime++;
		phase = Phase.BLOCK_TICKS;
		for (TickQueue.Tick t : blockTicks.collect(gameTime)) {
			blockTicks.done(t);
			BlockState s = get(t.pos());
			if (s.name().equals(t.type())) behavior(s).onScheduledTick(this, t.pos(), s);
		}
		phase = Phase.FLUID_TICKS;
		for (TickQueue.Tick t : fluidTicks.collect(gameTime)) {
			fluidTicks.done(t);
			FluidState fs = fluidState(get(t.pos()));
			if (!fs.isEmpty() && fs.key().equals(t.type())) fluids.tick(t.pos(), fs);
		}
		runSystems(WorldSystem.When.RAIDS);
		phase = Phase.RANDOM_TICKS;
		runSystems(WorldSystem.When.CHUNK);
		randomTicks();
		phase = Phase.BLOCK_EVENTS;
		while (!blockEvents.isEmpty()) {
			Iterator<BlockEvent> it = blockEvents.iterator();
			BlockEvent e = it.next(); it.remove();
			BlockState s = get(e.pos());
			if (s.name().equals(e.block())) behavior(s).onBlockEvent(this, e.pos(), s, e.id(), e.param());
		}
		phase = Phase.ENTITIES;
		for (ItemEntity e : new ArrayList<>(items)) if (!e.removed) e.tick(this);
		items.removeIf(e -> e.removed);
		for (FallingBlockEntity e : new ArrayList<>(fallingBlocks)) if (!e.removed) e.tick(this);
		fallingBlocks.removeIf(e -> e.removed);
		runSystems(WorldSystem.When.ENTITIES_START);
		entities.addAll(pendingEntities); pendingEntities.clear();
		for (int i = 0; i < entities.size(); i++) { Entity e = entities.get(i); if (!e.removed) { e.age++; e.tick(this); } }
		entities.removeIf(e -> e.removed);
		phase = Phase.BLOCK_ENTITIES;
		tickers.addAll(pendingTickers); pendingTickers.clear();
		for (int i = 0; i < tickers.size(); i++) { Ticker t = tickers.get(i); if (!t.isRemoved()) t.tick(this); }
		tickers.removeIf(Ticker::isRemoved);
		runSystems(WorldSystem.When.END);
		if (events.size() > keepEvents) events.subList(0, events.size() - keepEvents / 2).clear();
		phase = Phase.IDLE;
	}

	private void randomTicks() {
		if (randomTickSpeed <= 0) return;
		for (Pos sec : new ArrayList<>(tickingSections.keySet())) {
			for (int k = 0; k < randomTickSpeed; k++) {
				int r = random.nextInt(4096);
				Pos p = new Pos(sec.x() * 16 + (r & 15), sec.y() * 16 + ((r >> 8) & 15), sec.z() * 16 + ((r >> 4) & 15));
				BlockState s = blocks.get(p);
				if (s == null) continue;
				BlockBehavior b = behavior(s);
				if (b.randomlyTicks(s)) b.onRandomTick(this, p, s);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ storage

	private static Pos section(Pos p) { return new Pos(Math.floorDiv(p.x(), 16), Math.floorDiv(p.y(), 16), Math.floorDiv(p.z(), 16)); }

	private Pos low, high;
	/** Something flowed or fell to the edge of the box the simulation is kept in. */
	public boolean spilled;
	/** Fluids stay inside this box: a build cut out of its ground would otherwise pour water into the void for ever. */
	public void keepInside(Pos low, Pos high) { this.low = low; this.high = high; }
	int lowest() { return low == null ? Integer.MIN_VALUE : low.y(); }
	boolean outside(Pos p) { return low != null && (p.x() < low.x() || p.y() < low.y() || p.z() < low.z() || p.x() > high.x() || p.y() > high.y() || p.z() > high.z()); }

	/** Soul sand or magma was put down somewhere: only then are bubbles looked for. */
	boolean hasBubbles;
	private void put(Pos p, BlockState s) {
		if (S.is(s, "soul_sand") || S.is(s, "magma_block")) hasBubbles = true;
		BlockState old = s.isAir() ? blocks.remove(p) : blocks.put(p, s);
		boolean was = old != null && behavior(old).randomlyTicks(old), now = !s.isAir() && behavior(s).randomlyTicks(s);
		if (was != now) {
			Pos sec = section(p);
			int n = tickingSections.getOrDefault(sec, 0) + (now ? 1 : -1);
			if (n <= 0) tickingSections.remove(sec); else tickingSections.put(sec, n);
		}
	}

	/** Java's Level.setBlock with its update flags. Returns false if nothing changed. */
	public boolean setBlock(Pos pos, BlockState ns, int flags) {
		BlockState old = get(pos);
		if (old.equals(ns)) return false;
		boolean moved = (flags & UPDATE_MOVE_BY_PISTON) != 0;
		put(pos, ns);
		BlockBehavior nb = behavior(ns);
		behavior(old).onRemove(this, pos, old, ns, moved);
		removeBlockEntityIfChanged(pos, old, ns, moved);
		nb.onPlace(this, pos, ns, old, moved);
		if (!old.name().equals(ns.name())) createBlockEntity(pos, ns);
		if (!ns.isFluid() && fluidState(ns).isSource()) scheduleFluidTick(pos, "minecraft:water", 5);
		if ((flags & UPDATE_NEIGHBORS) != 0) {
			updateNeighborsAt(pos);
			if (nb.hasComparatorOutput(ns)) updateNeighbourForOutputSignal(pos);
		}
		if ((flags & UPDATE_KNOWN_SHAPE) == 0) updateNeighbourShapes(pos, ns, flags & ~(UPDATE_NEIGHBORS | UPDATE_SUPPRESS_DROPS));
		return true;
	}

	/** Java's Level.destroyBlock: drops (optionally) and leaves the block's fluid (water for kelp/waterlogged blocks). */
	public boolean destroyBlock(Pos pos, boolean drop) {
		BlockState s = get(pos);
		if (s.isAir()) return false;
		FluidState fs = fluidState(s);
		if (!s.isFluid()) event(SimEvent.Type.BLOCK_BROKEN, pos, s.toString());
		if (drop) dropResources(s, pos);
		return setBlock(pos, fs.isEmpty() || s.isFluid() ? BlockState.AIR : fs.legacy(), UPDATE_ALL);
	}

	void removeBlock(Pos pos) {
		FluidState fs = fluidState(get(pos));
		setBlock(pos, fs.isEmpty() || get(pos).isFluid() ? BlockState.AIR : fs.legacy(), UPDATE_ALL);
	}

	void dropResources(BlockState s, Pos pos) {
		for (Drops.Stack st : Drops.of(s, random)) popResource(pos, st.id(), st.count());
	}

	/** Java's Block.popResource: spawns an item entity near the block centre with a small random throw. */
	public ItemEntity popResource(Pos pos, String id, int count) {
		double x = pos.x() + 0.5 + nextDouble(-0.25, 0.25), y = pos.y() + 0.5 + nextDouble(-0.25, 0.25) - 0.125, z = pos.z() + 0.5 + nextDouble(-0.25, 0.25);
		ItemEntity e = spawnItem(id, count, x, y, z, random.nextDouble() * 0.2 - 0.1, 0.2, random.nextDouble() * 0.2 - 0.1);
		e.pickupDelay = 10;
		event(SimEvent.Type.ITEM_DROPPED, pos, count + "x " + e.item);
		return e;
	}

	double nextDouble(double a, double b) { return a + random.nextDouble() * (b - a); }

	public void event(SimEvent.Type t, Pos p, String detail) {
		SimEvent e = new SimEvent(gameTime, t, p, detail == null ? "" : detail);
		events.add(e);
		for (java.util.function.Consumer<SimEvent> c : ears) c.accept(e);
	}
	private final List<java.util.function.Consumer<SimEvent>> ears = new ArrayList<>();
	/** Told of every event as it happens; the list itself only keeps the newest. */
	public void listen(java.util.function.Consumer<SimEvent> c) { ears.add(c); }
	/** Events kept; older ones go at the end of a tick. */
	public int keepEvents = 200_000;

	private final HashMap<Pos, List<ItemEntity>> itemCells = new HashMap<>();
	private long itemCellsAt = -1;
	/** Items in the block over this one and round it. For the hoppers, which all ask after the items have moved. */
	List<ItemEntity> itemsNear(Pos p) {
		if (itemCellsAt != gameTime) { itemCellsAt = gameTime; itemCells.clear(); for (ItemEntity e : items) if (!e.removed) itemCells.computeIfAbsent(e.blockPos(), k -> new ArrayList<>()).add(e); }
		if (itemCells.isEmpty()) return List.of();
		List<ItemEntity> l = null;
		for (int y = 0; y <= 2; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
			List<ItemEntity> c = itemCells.get(p.add(x, y, z));
			if (c != null) { if (l == null) l = new ArrayList<>(); l.addAll(c); }
		}
		if (l == null) return List.of();
		l.sort(Comparator.comparingInt(e -> e.id));
		return l;
	}
	/** Lets the fluid of a block that just got wet start to flow. */
	void fluidTickAt(Pos p) { FluidState fs = fluidState(p); if (!fs.isEmpty()) scheduleFluidTick(p, fs.key(), fluids.tickDelay(fs.type())); }

	// ------------------------------------------------------------------------------------------------ block entities

	void createBlockEntity(Pos p, BlockState s) {
		int size = Containers.size(s);
		if (size > 0 && !containers.containsKey(p)) {
			SimContainer c = new SimContainer(size);
			c.onChange = () -> { updateNeighbourForOutputSignal(p); Pos q = otherHalf(p); if (q != null) updateNeighbourForOutputSignal(q); };
			containers.put(p, c);
			if (S.is(s, "hopper")) { HopperTicker h = new HopperTicker(p); hoppers.put(p, h); pendingTickers.add(h); }
		}
		if (S.is(s, "comparator")) comparatorOutput.putIfAbsent(p, 0);
	}

	private void removeBlockEntityIfChanged(Pos p, BlockState old, BlockState ns, boolean moved) {
		if (old.name().equals(ns.name())) return;
		SimContainer c = containers.remove(p);
		if (c != null) {
			if (!moved) for (int i = 0; i < c.size(); i++) if (c.counts[i] > 0) popResource(p, c.ids[i], c.counts[i]);
			HopperTicker h = hoppers.remove(p);
			if (h != null) h.removed = true;
		}
		comparatorOutput.remove(p);
		MovingPistonEntity m = moving.remove(p);
		if (m != null) m.removed = true;
	}

	HopperTicker hopperAt(Pos p) { return hoppers.get(p); }
	MovingPistonEntity movingAt(Pos p) { return moving.get(p); }
	void setMoving(Pos p, MovingPistonEntity m) {
		MovingPistonEntity old = moving.put(p, m);
		if (old != null) old.removed = true;
		pendingTickers.add(m);
	}
	void removeMoving(Pos p, MovingPistonEntity m) { if (moving.get(p) == m) moving.remove(p); m.removed = true; }

	void addFallingBlock(FallingBlockEntity e) { fallingBlocks.add(e); }

	// ------------------------------------------------------------------------------------------------ scheduling

	public void scheduleTick(Pos p, String block, int delay, int priority) { blockTicks.schedule(p, block, gameTime + delay, priority); }
	public void scheduleTick(Pos p, String block, int delay) { scheduleTick(p, block, delay, PRIORITY_NORMAL); }
	public boolean hasScheduledTick(Pos p, String block) { return blockTicks.has(p, block); }
	/** Java's willTickThisTick: its tick of this very game tick has not run yet. */
	boolean willTickThisTick(Pos p, String block) { return blockTicks.isDue(p, block); }
	void scheduleFluidTick(Pos p, String key, int delay) { fluidTicks.schedule(p, key, gameTime + delay, PRIORITY_NORMAL); }
	public int pendingTicks() { return blockTicks.size() + fluidTicks.size(); }

	/** Queues a block event (pistons). Identical events in the same queue are merged, as in Java. */
	public void blockEvent(Pos p, String block, int id, int param) { blockEvents.add(new BlockEvent(p, block, id, param)); }

	// ------------------------------------------------------------------------------------------------ updates

	public void updateNeighborsAt(Pos pos) { updater.add(new MultiUpdate(pos, null)); }
	public void updateNeighborsAtExceptFromFacing(Pos pos, Dir skip) { updater.add(new MultiUpdate(pos, skip)); }
	public void neighborChanged(Pos target, Pos from) { updater.add(new SimpleUpdate(target, from)); }

	void updateNeighbourShapes(Pos pos, BlockState state, int flags) {
		for (Dir d : SHAPE_ORDER) updater.add(new ShapeUpdate(d.opposite(), state, pos.offset(d), pos, flags));
	}

	/** Java's Block.updateFromNeighbourShapes: asks the state to adapt to all six neighbours without placing it. */
	public BlockState updateFromNeighbourShapes(BlockState state, Pos pos) {
		BlockState s = state;
		for (Dir d : SHAPE_ORDER) {
			Pos n = pos.offset(d);
			s = behavior(s).updateShape(this, pos, s, d, get(n), n);
			if (s.isAir()) break;
		}
		return s;
	}

	/** Java's Block.updateOrDestroy. */
	void updateOrDestroy(BlockState old, BlockState ns, Pos pos, int flags) {
		if (ns.equals(old)) return;
		if (ns.isAir()) destroyBlock(pos, (flags & UPDATE_SUPPRESS_DROPS) == 0);
		else setBlock(pos, ns, flags & ~UPDATE_SUPPRESS_DROPS);
	}

	/** Containers changed: comparators next to them (or behind one solid block) re-check. */
	void updateNeighbourForOutputSignal(Pos pos) {
		for (Dir d : Dir.HORIZONTAL) {
			Pos n = pos.offset(d);
			BlockState s = get(n);
			if (S.is(s, "comparator")) neighborChanged(n, pos);
			else if (behavior(s).isConductor(s)) {
				Pos n2 = n.offset(d);
				if (S.is(get(n2), "comparator")) neighborChanged(n2, pos);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ redstone signals

	/** Java Level.getSignal(pos, dir): power reaching the asker from the block at {@code pos}, which sits in direction {@code dir}. */
	public int getSignal(Pos pos, Dir dir) {
		BlockState s = get(pos);
		BlockBehavior b = behavior(s);
		int i = b.weakPower(this, pos, s, dir);
		return b.isConductor(s) ? Math.max(i, getDirectSignalTo(pos)) : i;
	}

	public int getDirectSignal(Pos pos, Dir dir) { BlockState s = get(pos); return behavior(s).strongPower(this, pos, s, dir); }

	/** Strongest strong power going into the block at {@code pos}. */
	public int getDirectSignalTo(Pos pos) {
		int i = 0;
		for (Dir d : Dir.values()) {
			i = Math.max(i, getDirectSignal(pos.offset(d), d));
			if (i >= 15) return i;
		}
		return i;
	}

	public boolean hasSignal(Pos pos, Dir dir) { return getSignal(pos, dir) > 0; }

	public boolean hasNeighborSignal(Pos pos) {
		for (Dir d : Dir.values()) if (getSignal(pos.offset(d), d) > 0) return true;
		return false;
	}

	public int getBestNeighborSignal(Pos pos) {
		int i = 0;
		for (Dir d : Dir.values()) {
			i = Math.max(i, getSignal(pos.offset(d), d));
			if (i >= 15) return i;
		}
		return i;
	}

	/** Java's SignalGetter.getControlInputSignal, used for repeater locking and comparator side inputs. */
	int getControlInputSignal(Pos pos, Dir dir, boolean diodesOnly) {
		BlockState s = get(pos);
		if (diodesOnly) return Diode.isDiode(s) ? getDirectSignal(pos, dir) : 0;
		if (S.is(s, "redstone_block")) return 15;
		if (S.is(s, "redstone_wire")) return S.num(s, "power", 0);
		return behavior(s).isSignalSource(this, s) ? getDirectSignal(pos, dir) : 0;
	}

	public boolean isConductor(Pos p) { BlockState s = get(p); return behavior(s).isConductor(s); }

	// ------------------------------------------------------------------------------------------------ fluids

	/** The fluid a block holds: water/lava blocks by level, waterlogged blocks, kelp, seagrass and bubble columns hold water sources. */
	public FluidState fluidState(BlockState s) { return FluidState.of(s); }
	public FluidState fluidState(Pos p) { return FluidState.of(get(p)); }

	// ------------------------------------------------------------------------------------------------ helpers

	record BlockEvent(Pos pos, String block, int id, int param) {}

	static final class TickQueue {
		record Tick(Pos pos, String type, long time, int priority, long seq) {}
		record Key(Pos pos, String type) {}
		private final TreeSet<Tick> queue = new TreeSet<>(Comparator.comparingLong(Tick::time).thenComparingInt(Tick::priority).thenComparingLong(Tick::seq));
		/** Waiting for a later tick, and taken out for this one but not run yet. As in Java a block whose tick is about to run can already book the next one. */
		private final HashSet<Key> pending = new HashSet<>(), due = new HashSet<>();
		private long seq;

		boolean schedule(Pos p, String type, long time, int prio) {
			if (!pending.add(new Key(p, type))) return false;
			queue.add(new Tick(p, type, time, prio, seq++));
			return true;
		}
		boolean has(Pos p, String type) { return pending.contains(new Key(p, type)); }
		boolean isDue(Pos p, String type) { return due.contains(new Key(p, type)); }
		List<Tick> collect(long now) {
			List<Tick> out = new ArrayList<>();
			while (!queue.isEmpty() && queue.first().time() <= now && out.size() < 65536) { Tick t = queue.pollFirst(); Key k = new Key(t.pos(), t.type()); pending.remove(k); due.add(k); out.add(t); }
			return out;
		}
		void done(Tick t) { due.remove(new Key(t.pos(), t.type())); }
		int size() { return pending.size(); }
	}

	/** Replica of Java's CollectingNeighborUpdater: depth-first without recursion. */
	private interface Entry { boolean runNext(TickWorld w); }

	private record SimpleUpdate(Pos pos, Pos from) implements Entry {
		public boolean runNext(TickWorld w) { BlockState s = w.get(pos); w.behavior(s).onNeighborUpdate(w, pos, s, from); return false; }
	}

	private static final class MultiUpdate implements Entry {
		final Pos source; final Dir skip; int idx;
		MultiUpdate(Pos source, Dir skip) { this.source = source; this.skip = skip; if (UPDATE_ORDER[0] == skip) idx++; }
		public boolean runNext(TickWorld w) {
			Pos p = source.offset(UPDATE_ORDER[idx++]);
			BlockState s = w.get(p);
			w.behavior(s).onNeighborUpdate(w, p, s, source);
			if (idx < UPDATE_ORDER.length && UPDATE_ORDER[idx] == skip) idx++;
			return idx < UPDATE_ORDER.length;
		}
	}

	private record ShapeUpdate(Dir dir, BlockState sourceState, Pos pos, Pos sourcePos, int flags) implements Entry {
		public boolean runNext(TickWorld w) {
			BlockState s = w.get(pos);
			BlockState ns = w.behavior(s).updateShape(w, pos, s, dir, sourceState, sourcePos);
			if (!ns.isFluid() && FluidState.of(ns).isSource()) w.scheduleFluidTick(pos, "minecraft:water", 5);
			w.updateOrDestroy(s, ns, pos, flags);
			return false;
		}
	}

	private final class Updater {
		final ArrayDeque<Entry> stack = new ArrayDeque<>();
		final List<Entry> added = new ArrayList<>();
		int count;
		static final int MAX = 1_000_000;

		void add(Entry e) {
			boolean running = count > 0;
			boolean overflow = count >= MAX;
			count++;
			if (!overflow) { if (running) added.add(e); else stack.push(e); }
			if (!running) run();
		}

		void run() {
			try {
				while (!stack.isEmpty() || !added.isEmpty()) {
					for (int i = added.size() - 1; i >= 0; i--) stack.push(added.get(i));
					added.clear();
					Entry e = stack.peek();
					while (added.isEmpty()) {
						if (!e.runNext(TickWorld.this)) { stack.pop(); break; }
					}
				}
			} finally { stack.clear(); added.clear(); count = 0; }
		}
	}
}
