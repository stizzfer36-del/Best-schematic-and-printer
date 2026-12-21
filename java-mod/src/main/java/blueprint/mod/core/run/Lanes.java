package blueprint.mod.core.run;

import blueprint.mod.core.Cell;
import java.util.*;

/**
 * The order in which a box is emptied: lane beside lane, there on one and back on the next, a few layers at a time from the top, so that nothing is walked twice.
 * Each lane is cut into sections; the drops of one are picked up before the next is begun. The lanes run along the longer side and start at the corner nearest to the character.
 */
public final class Lanes {
	private final Cell lo, hi;
	private final int wide, layers, piece, lanes, along, across;
	private final boolean x, backLane, backAlong;
	/** wide: blocks one lane covers. layers: how many are taken at once. piece: blocks along the lane that make a section. swap: for a square box, which side the lanes follow. */
	public Lanes(Cell a, Cell b, Cell from, int wide, int layers, int piece, boolean swap) {
		lo = new Cell(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()));
		hi = new Cell(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
		this.wide = Math.max(1, wide);
		this.layers = Math.max(1, layers);
		this.piece = Math.max(1, piece);
		int sx = hi.x() - lo.x() + 1, sz = hi.z() - lo.z() + 1;
		x = sx == sz ? !swap : sx > sz;
		along = x ? sx : sz;
		across = x ? sz : sx;
		lanes = (across + this.wide - 1) / this.wide;
		int l = x ? from.x() : from.z(), c = x ? from.z() : from.x();
		backAlong = 2 * l > (x ? lo.x() + hi.x() : lo.z() + hi.z());
		backLane = 2 * c > (x ? lo.z() + hi.z() : lo.x() + hi.x());
	}
	public int lanes() { return lanes; }
	/** Which layer band from the top, 0 first. */
	public int band(Cell c) { return Math.floorDiv(hi.y() - c.y(), layers); }
	/** Which lane, in the order they are walked. */
	public int lane(Cell c) {
		int n = Math.clamp((x ? c.z() - lo.z() : c.x() - lo.x()) / wide, 0, lanes - 1);
		return backLane ? lanes - 1 - n : n;
	}
	/** How far along its lane, in the direction this lane is walked. */
	private int way(Cell c) {
		int k = x ? c.x() - lo.x() : c.z() - lo.z();
		return backAlong ^ (lane(c) & 1) == 1 ? along - 1 - k : k;
	}
	/** Where in the whole sweep: smaller comes first. The next band goes back the way the last one came, so that it begins where that one ended. */
	public int step(Cell c) {
		int one = lanes * along, n = lane(c) * along + Math.clamp(way(c), 0, along - 1);
		return band(c) * one + ((band(c) & 1) == 1 ? one - 1 - n : n);
	}
	/** The section a block belongs to. */
	public int section(Cell c) {
		int per = (along + piece - 1) / piece, n = lane(c) * per + Math.clamp(way(c), 0, along - 1) / piece, one = lanes * per;
		return band(c) * one + ((band(c) & 1) == 1 ? one - 1 - n : n);
	}
	/** First by the sweep, then the higher one, then the one nearer to the middle of the lane. */
	public Comparator<Cell> order() { return Comparator.comparingInt(this::step).thenComparingInt(c -> -c.y()).thenComparing(Comparator.naturalOrder()); }
	/** Drops of the section it is about to leave are fetched first. x, z: where it goes. near: what lies this close to that place is still picked up from there. */
	public boolean leaves(Collection<Cell> drops, int x, int z, double near) {
		for (Cell d : drops) if (Math.hypot(d.x() - x, d.z() - z) > near && section(d) != section(new Cell(x, d.y(), z))) return true;
		return false;
	}
}
