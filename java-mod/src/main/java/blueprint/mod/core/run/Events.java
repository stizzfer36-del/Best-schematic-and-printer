package blueprint.mod.core.run;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/** What just happened in the game, told to whoever asked, in order, on the thread that fires it. A listener that throws is dropped and never stops the others. */
public final class Events {
	public enum Type { BLOCK_BROKEN, BLOCK_PLACED, BLOCK_CHANGED, BAG_CHANGED, DROP_SEEN, DROP_TAKEN, HURT, DIED, RESPAWNED, HUNGRY, THREAT, PATH_BLOCKED, SCREEN_OPENED, SCREEN_CLOSED, MESSAGE, TASK_STARTED, TASK_DONE, TASK_FAILED, STAGE_DONE, CROP_RIPE, FURNACE_DONE, TRADE, NIGHT, DAY, WORLD_CHANGED }
	/** where: "x y z" or empty. what: an item, block, mob or task. n: how many, how much. */
	public record Event(Type type, long tick, String what, String where, double n) {}
	public interface Handle { void off(); }
	private record Ear(EnumSet<Type> types, Predicate<Event> ok, Consumer<Event> to, boolean once) {}
	private final List<Ear> ears = new ArrayList<>(); private final ArrayDeque<Event> recent = new ArrayDeque<>(); private final int keep;
	public Consumer<String> trouble = s -> {};
	private final LongSupplier clock;
	public Events() { this(512); }
	public Events(int keep) { this(keep, null); }
	/** With a clock every event gets its time from it, whatever the one who fires it counts in: only then since() and the order mean something. */
	public Events(LongSupplier clock) { this(512, clock); }
	private Events(int keep, LongSupplier clock) { this.keep = keep; this.clock = clock; }
	public Handle on(Set<Type> types, Consumer<Event> to) { return add(types, e -> true, to, false); }
	public Handle once(Set<Type> types, Predicate<Event> ok, Consumer<Event> to) { return add(types, ok, to, true); }
	private synchronized Handle add(Set<Type> types, Predicate<Event> ok, Consumer<Event> to, boolean once) { Ear e = new Ear(EnumSet.copyOf(types), ok, to, once); ears.add(e); return () -> { synchronized (Events.this) { ears.removeIf(x -> x == e); } }; }
	public void fire(Type type, long tick, String what, String where, double n) { fire(new Event(type, tick, what == null ? "" : what, where == null ? "" : where, n)); }
	public void fire(Event told) {
		Event e = clock == null ? told : new Event(told.type, clock.getAsLong(), told.what, told.where, told.n);
		List<Ear> now; synchronized (this) { recent.addLast(e); while (recent.size() > keep) recent.removeFirst(); now = List.copyOf(ears); }
		for (Ear x : now) { if (!x.types.contains(e.type)) continue;
			try { if (!x.ok.test(e)) continue; if (x.once) synchronized (this) { if (!ears.removeIf(y -> y == x)) continue; } x.to.accept(e); }
			catch (RuntimeException | LinkageError | AssertionError | StackOverflowError t) { // the last three: a plugin built for another version
				synchronized (this) { ears.removeIf(y -> y == x); }
				trouble.accept(e.type + " listener dropped: " + t);
			}
		}
	}
	/** What happened at this tick or later, oldest first, as far back as is kept. */
	public synchronized List<Event> since(long tick) { return recent.stream().filter(e -> e.tick >= tick).toList(); }
	public synchronized void clear() { ears.clear(); recent.clear(); }
}
