package blueprint.mod.core.market;

/** What a server keeps of a sale: a share of the price, and a fixed sum for putting something up. known: seen or set, not only assumed. */
public record Fees(double share, double flat, boolean known) {
	/** As long as nobody said what it is, some of every sale is taken to be lost, so that a thin margin never looks like a profit. */
	public static final Fees ASSUMED = new Fees(.05, 0, false);
	public static final Fees NONE = new Fees(0, 0, true);
	public Fees { if (!(share >= 0) || share >= 1 || !(flat >= 0)) throw new IllegalArgumentException("fees " + share + " " + flat); }
	/** What is left of a sale at this price. */
	public double net(double price) { return price * (1 - share) - flat; }
	/** The lowest price that leaves this much. */
	public double gross(double net) { return (net + flat) / (1 - share); }
}
