package blueprint.mod.shop;

/** The limit the player set for this build, and what went of it. Written down before every click that may cost something, so that a crash or a restart cannot make it forget. */
public class Purse {
	private double limit, spent; public Purse(double limit, double spent) { this.limit = limit; this.spent = spent; }
	public double limit() { return limit; } public double spent() { return spent; } public double left() { return Math.max(0, limit - spent); }
	/** Counts the worst case first; "back" gives back what turned out not to be taken. */
	public void take(double v) { spent += v; save(); } public void back(double v) { spent = Math.max(0, spent - v); save(); }
	protected void save() { }
}
