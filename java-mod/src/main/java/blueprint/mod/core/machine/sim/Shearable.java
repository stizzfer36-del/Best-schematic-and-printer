package blueprint.mod.core.machine.sim;


/**
 * An entity a dispenser's shears can shear (Java's Shearable: sheep, snow golem, mooshroom, bogged). The mob module's
 * entities can implement it; plain {@code minecraft:sheep} entities that don't are handled by a fallback
 * (1-3 white wool, then marked sheared until {@link Dispenser#regrowWool}).
 */
public interface Shearable {
	boolean readyForShearing();
	/** Shears the entity: drops and state change. */
	void shear(TickWorld w);
}
