package blueprint.mod.core.machine.sim;


import java.util.ArrayList;
import java.util.List;

/**
 * A designer's mark: "the design intends primed TNT to appear here every {@code period} game ticks". It stands in for
 * a TNT duplicator (or any other TNT supply) in a farm design. The simulator does NOT simulate or judge the
 * duplication itself (the rail/carpet/coral/slime interaction): the policy, in the user's words, is "understand
 * placement and build to design, never decide if a duper works or is patched". Everything after the TNT appears is
 * simulated as usual: how it moves, where it explodes, what it breaks and what drops.
 *
 * <p>Each spawn is a {@link PrimedTnt} created as TntBlock priming creates one (centre of the cell's bottom face,
 * 0.2 up, 0.02 random sideways, fuse 80) unless {@link #exact} is set (no motion) or {@link #velocity} is given (the
 * design's launch motion). Spawns happen at the start of the entity phase of ticks where
 * {@code (gameTime - phase) % period == 0}, so the TNT moves in the tick it appears, as TNT primed by a block event
 * does. Every spawn is logged as ENTITY_SPAWNED with {@link #LABEL}.
 */
public final class TntSource {
	public static final String LABEL = "design intent: primed TNT appears here on the design's clock; duplication not simulated or judged";

	public final Pos pos;
	public final int period, phase;
	public int fuse = PrimedTnt.DEFAULT_FUSE;
	public boolean exact;
	/** Optional launch motion the design gives the TNT ({vx,vy,vz}); replaces the priming motion. */
	public double[] velocity;
	public int spawned;
	public boolean enabled = true;
	public final List<PrimedTnt> produced = new ArrayList<>();

	public TntSource(Pos pos, int period, int phase) {
		if (period <= 0) throw new IllegalArgumentException("period must be > 0");
		this.pos = pos; this.period = period; this.phase = Math.floorMod(phase, period);
	}

	public TntSource exact(boolean v) { exact = v; return this; }
	public TntSource fuse(int v) { fuse = v; return this; }
	public TntSource velocity(double vx, double vy, double vz) { velocity = new double[]{vx, vy, vz}; return this; }

	/** Primed TNT per hour (72,000 gt) this source gives. */
	public double perHour() { return 72000.0 / period; }

	void tick(TickWorld w) {
		if (!enabled || Math.floorMod(w.gameTime() - phase, period) != 0) return;
		PrimedTnt t = exact ? PrimedTnt.exact(w, pos.x() + 0.5, pos.y(), pos.z() + 0.5, fuse, LABEL)
				: w.addEntity(PrimedTnt.create(w, pos.x() + 0.5, pos.y(), pos.z() + 0.5, LABEL));
		t.fuse = fuse;
		if (velocity != null) { t.vx = velocity[0]; t.vy = velocity[1]; t.vz = velocity[2]; }
		spawned++;
		produced.add(t);
		if (produced.size() > 64) produced.remove(0);
		w.event(SimEvent.Type.ENTITY_SPAWNED, pos, "primed tnt #" + t.id + " (" + LABEL + ")");
	}

	/** The per-world list of sources, ticked by a system TntModule installs. */
	static final class Sources implements WorldSystem {
		final List<TntSource> list = new ArrayList<>();
		@Override public When phase() { return When.ENTITIES_START; }
		@Override public void tick(TickWorld w) { for (TntSource s : list) s.tick(w); }
	}
}
