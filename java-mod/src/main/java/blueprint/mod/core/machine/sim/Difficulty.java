package blueprint.mod.core.machine.sim;

/** Game difficulty; {@link #id} is Java's Difficulty.getId (portal spawn chance id/2000, raid waves). */
public enum Difficulty {
	PEACEFUL(0), EASY(1), NORMAL(2), HARD(3);
	public final int id;
	Difficulty(int id) { this.id = id; }
}
