package blueprint.mod.core.machine.sim;

/**
 * A per-tick world system (mob spawning, raids, chunk loading, villager gossip...). {@link #phase()} says where in
 * Java's tick it runs: CHUNK = during the chunk tick right before random ticks (natural spawning lives there),
 * RAIDS = after fluid ticks, ENTITIES_START = before entities move, END = after block entities.
 */
public interface WorldSystem {
	enum When { RAIDS, CHUNK, ENTITIES_START, END }
	When phase();
	void tick(TickWorld w);
}
