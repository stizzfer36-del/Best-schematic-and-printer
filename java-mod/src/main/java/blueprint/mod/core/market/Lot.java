package blueprint.mod.core.market;

/**
 * One thing for sale as it was seen. A listing goes as a whole: count pieces for price, once.
 * shelf: a shop that sells the same again and again, count pieces for price each time, stock pieces in all.
 */
public record Lot(int count, double price, boolean shelf, int stock) {
	public Lot(int count, double price) { this(count, price, false, count); }
	public boolean good() { return count > 0 && price > 0 && Double.isFinite(price) && (!shelf || stock >= count); }
	public double unit() { return price / count; }
}
