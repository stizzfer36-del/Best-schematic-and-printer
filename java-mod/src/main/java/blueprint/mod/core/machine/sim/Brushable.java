package blueprint.mod.core.machine.sim;


/**
 * An entity a dispenser's brush can brush (Java: armadillos drop a scute, brush loses 16 durability). Entities of type
 * {@code minecraft:armadillo} that don't implement this are brushed by a fallback that always drops one scute.
 */
public interface Brushable {
	/** Brushes the entity; returns whether it worked. */
	boolean brush(TickWorld w);
}
