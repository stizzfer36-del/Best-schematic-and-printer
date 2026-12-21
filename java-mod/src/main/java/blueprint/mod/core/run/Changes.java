package blueprint.mod.core.run;

import blueprint.mod.core.run.Events.*;
import java.util.*;

/** Compares what the character has and is now with the tick before, and says what happened in between. */
public final class Changes {
	/** world: another object is another world. screen: its title, or null. bag: item id to count. */
	public record Now(Object world, String place, boolean alive, double health, int food, boolean night, String screen, Map<String, Integer> bag) {}
	/** The food level at which it says HUNGRY once: a meal fits, no more running, starving. */
	static final int[] HUNGER = {14, 6, 0};
	private Now last;

	/** Null for now: there is no character at the moment, nothing is said. by: what hurt it, if anything did. */
	public List<Event> see(long tick, Now now, String by) {
		List<Event> l = new ArrayList<>();
		if (now == null) return l;
		Now was = last;
		last = now;
		if (was == null || was.world != now.world) l.add(event(Type.WORLD_CHANGED, tick, now.place, 0));
		if (was == null) return l;
		if (now.alive && !was.alive) l.add(event(Type.RESPAWNED, tick, now.place, now.health));
		if (was.world != now.world) return l; // another bag, another sky
		if (was.alive && now.health < was.health) l.add(event(Type.HURT, tick, by, was.health - now.health));
		if (was.alive && !now.alive) l.add(event(Type.DIED, tick, by, 0));
		for (int h : HUNGER) if (was.food > h && now.food <= h) { l.add(event(Type.HUNGRY, tick, "", now.food)); break; }
		if (was.night != now.night) l.add(event(now.night ? Type.NIGHT : Type.DAY, tick, "", 0));
		if (!Objects.equals(was.screen, now.screen)) {
			if (was.screen != null) l.add(event(Type.SCREEN_CLOSED, tick, was.screen, 0));
			if (now.screen != null) l.add(event(Type.SCREEN_OPENED, tick, now.screen, 0));
		}
		if (!was.bag.equals(now.bag)) {
			Set<String> all = new TreeSet<>(was.bag.keySet());
			all.addAll(now.bag.keySet());
			for (String id : all) {
				int more = now.bag.getOrDefault(id, 0) - was.bag.getOrDefault(id, 0);
				if (more != 0) l.add(event(Type.BAG_CHANGED, tick, id, more));
			}
		}
		return l;
	}
	private static Event event(Type t, long tick, String what, double n) { return new Event(t, tick, what == null ? "" : what, "", n); }
}
