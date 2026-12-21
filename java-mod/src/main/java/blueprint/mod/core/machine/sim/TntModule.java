package blueprint.mod.core.machine.sim;


import java.util.Collections;
import java.util.List;

/**
 * Module entry point: registers the TNT block behaviour once and installs per-world systems (TNT sources, entity
 * pushing by moving pistons). Public API for designs and other modules:
 * <ul>
 *   <li>{@link #ignite} lights a TNT block as flint and steel, a fire charge or a burning projectile does;</li>
 *   <li>{@link #addSource} marks a design-intent TNT source ({@link TntSource});</li>
 *   <li>{@link PrimedTnt#prime} / {@link PrimedTnt#exact} add primed TNT; {@link Explosions#explode} makes an explosion.</li>
 * </ul>
 */
public final class TntModule {
	private TntModule() {}

	public static void registerBlocks() {
		BlockBehaviors.register("minecraft:tnt", id -> new TntBlock(BlockBehaviors.builtin(id)));
	}

	public static void install(TickWorld w) {
		w.addSystem(sources(w));
		w.addSystem(pusher(w));
	}

	private static TntSource.Sources sources(TickWorld w) { return w.attachment("tnt.sources", TntSource.Sources::new); }
	private static PistonEntityPush pusher(TickWorld w) { return w.attachment("tnt.pistonPush", PistonEntityPush::new); }

	/** Lights the TNT block at {@code p} (flint and steel, fire charge, burning arrow); returns the primed TNT, or null if there is none. */
	public static PrimedTnt ignite(TickWorld w, Pos p) {
		BlockState s = w.get(p);
		if (!s.shortName().equals("tnt")) return null;
		int before = w.entities().size();
		TntBlock.primeAndRemove(w, p, "fire");
		List<?> es = w.entities();
		return es.size() > before ? (PrimedTnt) es.get(es.size() - 1) : null;
	}

	/** Adds a design-intent TNT source to the world (see {@link TntSource}: duplication is not simulated or judged). */
	public static TntSource addSource(TickWorld w, TntSource s) { sources(w).list.add(s); return s; }
	public static List<TntSource> listSources(TickWorld w) { return Collections.unmodifiableList(sources(w).list); }

	/** Turns entity pushing by moving pistons on or off for one world (on by default, as in Java). */
	public static void setPistonEntityPush(TickWorld w, boolean on) { pusher(w).enabled = on; }
}
