package blueprint.mod.core.machine.sim;

/**
 * The parts of Java's DimensionType that mob rules read: ambient light (for the brightness curve), whether there is
 * sky light, the monster block-light limit and the monster light test (overworld/end: uniform 0-7; nether: 7), and
 * whether nether portals may spawn zombified piglins ("natural").
 */
public enum Dimension {
	OVERWORLD(0f, true, 0, 0, 7, true),
	NETHER(0.1f, false, 15, 7, 7, false),
	END(0f, false, 0, 0, 7, false);

	public final float ambientLight;
	public final boolean hasSkyLight;
	public final int monsterBlockLightLimit, lightTestMin, lightTestMax;
	public final boolean natural;

	Dimension(float ambient, boolean sky, int blockLimit, int testMin, int testMax, boolean natural) {
		this.ambientLight = ambient; this.hasSkyLight = sky; this.monsterBlockLightLimit = blockLimit;
		this.lightTestMin = testMin; this.lightTestMax = testMax; this.natural = natural;
	}

	/** DimensionType.brightness: the curve monsters' walk-target value and "magic" brightness use. */
	public float brightness(int level) {
		float f = level / 15.0F;
		float g = f / (4.0F - 3.0F * f);
		return g + ambientLight * (1.0F - g);
	}
}
