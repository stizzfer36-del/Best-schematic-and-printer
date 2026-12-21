package blueprint.mod.core.machine.sim;


/** One thing that happened in a {@link TickWorld}, stamped with the game tick it happened on. */
public record SimEvent(long tick, Type type, Pos pos, String detail) {
	public enum Type {
		PISTON_EXTEND, PISTON_RETRACT, BLOCK_MOVED, BLOCK_BROKEN, ITEM_DROPPED, ITEM_COLLECTED, ITEM_TRANSFERRED,
		ITEM_DESPAWNED, BLOCK_GROWN, OBSERVER_PULSE, FLUID_SPREAD, BLOCK_FELL, BLOCK_LANDED, BLOCK_CREATED,
		COMPONENT_CHANGED, NOTE_PLAYED, DISPENSED,
		ENTITY_SPAWNED, ENTITY_DESPAWNED, ENTITY_DIED, ENTITY_DAMAGED, EXPLOSION, CRAFTED, SMELTED, COMPOSTED, RAID, TRADE, OTHER
	}

	@Override public String toString() { return tick + " " + type + " " + pos + (detail == null || detail.isEmpty() ? "" : " " + detail); }
}
