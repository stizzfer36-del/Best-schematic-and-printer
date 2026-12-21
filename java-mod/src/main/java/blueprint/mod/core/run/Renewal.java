package blueprint.mod.core.run;

/**
 * What comes back after it was taken, and when. Trees only where a sapling was put back, crops only where seeds were, animals slowly, everything else (ore, sand, clay, stone) never.
 * All growing counts only the time the place was loaded: a world nobody is near stands still.
 */
public final class Renewal {
	private Renewal() {}
	public enum How { NEVER, TREE, CROP, ANIMAL }
	/** Seconds between two chances of a block to grow, on average: 3 of the 4096 blocks of a section every tick. */
	static final double CHANCE = 4096 / 3.0 / 20;
	/** A sapling grows at one of 7 chances, and it takes two such steps to be a tree. */
	static final double STEP = 7 * CHANCE;
	/** Logs that a small tree gives. */
	static final int LOGS = 5;
	/** Loaded seconds in which half of the animals are there again. An assumption: the game sends new ones rarely. */
	static final double HERD = 3600;
	/** So much of it must be back before it is worth a way. */
	static final double DUE = .6;

	/** kind: as in WorldMemory. */
	public static How of(String kind) {
		if (kind.startsWith("animal:")) return How.ANIMAL;
		if (kind.endsWith("_log")) return How.TREE;
		return switch (kind) {
			case "minecraft:wheat", "minecraft:carrot", "minecraft:potato", "minecraft:beetroot" -> How.CROP;
			default -> How.NEVER;
		};
	}
	/** The share of it that is back after this many loaded seconds, 0 to 1. planted: saplings or seeds that were put back there. */
	public static double back(How how, int planted, double loaded) {
		if (!(loaded > 0)) return 0;
		return switch (how) {
			case NEVER -> 0;
			case ANIMAL -> 1 - Math.pow(.5, loaded / HERD);
			case TREE -> planted > 0 ? 1 - Math.exp(-loaded / STEP) * (1 + loaded / STEP) : 0; // two waits, one after the other
			case CROP -> planted > 0 ? Math.min(1, loaded / (7 * blueprint.mod.core.plan.Crops.stage(10, true))) : 0;
		};
	}
	/** How many are likely to stand there. had: the most that was ever seen there. vain: times somebody came and found nothing. */
	public static int expect(How how, int had, int planted, double loaded, int vain) {
		double most = switch (how) {
			case NEVER -> 0;
			case ANIMAL -> had;
			case TREE -> planted * LOGS;
			case CROP -> planted;
		};
		return (int) Math.round(most * back(how, planted, loaded) * Math.pow(.5, vain));
	}
	/** How sure it is that something seen this long ago is still there: animals wander off, others may take the rest. */
	public static double sure(How how, long ageMillis) {
		double days = Math.max(0, ageMillis) / 86_400_000.0;
		return Math.max(.1, Math.pow(.5, how == How.ANIMAL ? days * 12 : days / 30));
	}
}
