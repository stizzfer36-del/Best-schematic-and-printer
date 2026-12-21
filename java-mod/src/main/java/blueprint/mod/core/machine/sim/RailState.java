package blueprint.mod.core.machine.sim;


import java.util.ArrayList;
import java.util.List;

/**
 * Port of Java's RailState: works out which neighbouring rails a rail connects to and which shape it takes.
 * Plain rails can curve; powered, detector and activator rails are "straight" (no curves). Slopes form when the
 * connected rail sits one block higher. At a T junction a plain rail picks its curve by redstone power: unpowered
 * it takes the last fitting curve of north-west, north-east, south-west, south-east (so south-east wins); powered
 * the last of south-east, south-west, north-east, north-west (so a south T switches to south-west).
 */
final class RailState {
	private final TickWorld w;
	final Pos pos;
	private final boolean straight;
	BlockState state;
	final List<Pos> connections = new ArrayList<>();

	RailState(TickWorld w, Pos pos, BlockState state) {
		this.w = w; this.pos = pos; this.state = state;
		this.straight = Rails.isStraight(state);
		updateConnections(RailShape.of(state));
	}

	BlockState state() { return state; }

	private void updateConnections(RailShape shape) {
		connections.clear();
		switch (shape) {
			case NORTH_SOUTH -> { connections.add(n(pos)); connections.add(s(pos)); }
			case EAST_WEST -> { connections.add(we(pos)); connections.add(e(pos)); }
			case ASCENDING_EAST -> { connections.add(we(pos)); connections.add(e(pos).up()); }
			case ASCENDING_WEST -> { connections.add(we(pos).up()); connections.add(e(pos)); }
			case ASCENDING_NORTH -> { connections.add(n(pos).up()); connections.add(s(pos)); }
			case ASCENDING_SOUTH -> { connections.add(n(pos)); connections.add(s(pos).up()); }
			case SOUTH_EAST -> { connections.add(e(pos)); connections.add(s(pos)); }
			case SOUTH_WEST -> { connections.add(we(pos)); connections.add(s(pos)); }
			case NORTH_WEST -> { connections.add(we(pos)); connections.add(n(pos)); }
			case NORTH_EAST -> { connections.add(e(pos)); connections.add(n(pos)); }
		}
	}

	private static Pos n(Pos p) { return p.add(0, 0, -1); }
	private static Pos s(Pos p) { return p.add(0, 0, 1); }
	private static Pos e(Pos p) { return p.add(1, 0, 0); }
	private static Pos we(Pos p) { return p.add(-1, 0, 0); }

	private void removeSoftConnections() {
		for (int i = 0; i < connections.size(); i++) {
			RailState r = getRail(connections.get(i));
			if (r != null && r.connectsTo(this)) connections.set(i, r.pos);
			else connections.remove(i--);
		}
	}

	private boolean hasRail(Pos p) { return Rails.isRail(w.get(p)) || Rails.isRail(w.get(p.up())) || Rails.isRail(w.get(p.down())); }

	private RailState getRail(Pos p) {
		BlockState s = w.get(p);
		if (Rails.isRail(s)) return new RailState(w, p, s);
		Pos q = p.up(); s = w.get(q);
		if (Rails.isRail(s)) return new RailState(w, q, s);
		q = p.down(); s = w.get(q);
		return Rails.isRail(s) ? new RailState(w, q, s) : null;
	}

	private boolean connectsTo(RailState r) { return hasConnection(r.pos); }

	private boolean hasConnection(Pos p) {
		for (Pos c : connections) if (c.x() == p.x() && c.z() == p.z()) return true;
		return false;
	}

	int countPotentialConnections() {
		int i = 0;
		if (hasRail(n(pos))) i++;
		if (hasRail(s(pos))) i++;
		if (hasRail(we(pos))) i++;
		if (hasRail(e(pos))) i++;
		return i;
	}

	private boolean canConnectTo(RailState r) { return connectsTo(r) || connections.size() != 2; }

	private void connectTo(RailState r) {
		connections.add(r.pos);
		boolean north = hasConnection(n(pos)), south = hasConnection(s(pos)), west = hasConnection(we(pos)), east = hasConnection(e(pos));
		RailShape shape = null;
		if (north || south) shape = RailShape.NORTH_SOUTH;
		if (west || east) shape = RailShape.EAST_WEST;
		if (!straight) {
			if (south && east && !north && !west) shape = RailShape.SOUTH_EAST;
			if (south && west && !north && !east) shape = RailShape.SOUTH_WEST;
			if (north && west && !south && !east) shape = RailShape.NORTH_WEST;
			if (north && east && !south && !west) shape = RailShape.NORTH_EAST;
		}
		if (shape == RailShape.NORTH_SOUTH) {
			if (Rails.isRail(w.get(n(pos).up()))) shape = RailShape.ASCENDING_NORTH;
			if (Rails.isRail(w.get(s(pos).up()))) shape = RailShape.ASCENDING_SOUTH;
		}
		if (shape == RailShape.EAST_WEST) {
			if (Rails.isRail(w.get(e(pos).up()))) shape = RailShape.ASCENDING_EAST;
			if (Rails.isRail(w.get(we(pos).up()))) shape = RailShape.ASCENDING_WEST;
		}
		if (shape == null) shape = RailShape.NORTH_SOUTH;
		state = state.with("shape", shape.id);
		w.setBlock(pos, state, TickWorld.UPDATE_ALL);
	}

	private boolean hasNeighborRail(Pos p) {
		RailState r = getRail(p);
		if (r == null) return false;
		r.removeSoftConnections();
		return r.canConnectTo(this);
	}

	/** Java's RailState.place: picks the shape from the neighbours, sets it, and links the neighbours back. */
	RailState place(boolean powered, boolean alwaysPlace, RailShape existing) {
		boolean north = hasNeighborRail(n(pos)), south = hasNeighborRail(s(pos)), west = hasNeighborRail(we(pos)), east = hasNeighborRail(e(pos));
		RailShape shape = null;
		boolean ns = north || south, ew = west || east;
		if (ns && !ew) shape = RailShape.NORTH_SOUTH;
		if (ew && !ns) shape = RailShape.EAST_WEST;
		boolean se = south && east, sw = south && west, ne = north && east, nw = north && west;
		if (!straight) {
			if (se && !north && !west) shape = RailShape.SOUTH_EAST;
			if (sw && !north && !east) shape = RailShape.SOUTH_WEST;
			if (nw && !south && !east) shape = RailShape.NORTH_WEST;
			if (ne && !south && !west) shape = RailShape.NORTH_EAST;
		}
		if (shape == null) {
			if (ns && ew) shape = existing;
			else if (ns) shape = RailShape.NORTH_SOUTH;
			else if (ew) shape = RailShape.EAST_WEST;
			if (!straight) {
				if (powered) {
					if (se) shape = RailShape.SOUTH_EAST;
					if (sw) shape = RailShape.SOUTH_WEST;
					if (ne) shape = RailShape.NORTH_EAST;
					if (nw) shape = RailShape.NORTH_WEST;
				} else {
					if (nw) shape = RailShape.NORTH_WEST;
					if (ne) shape = RailShape.NORTH_EAST;
					if (sw) shape = RailShape.SOUTH_WEST;
					if (se) shape = RailShape.SOUTH_EAST;
				}
			}
		}
		if (shape == RailShape.NORTH_SOUTH) {
			if (Rails.isRail(w.get(n(pos).up()))) shape = RailShape.ASCENDING_NORTH;
			if (Rails.isRail(w.get(s(pos).up()))) shape = RailShape.ASCENDING_SOUTH;
		}
		if (shape == RailShape.EAST_WEST) {
			if (Rails.isRail(w.get(e(pos).up()))) shape = RailShape.ASCENDING_EAST;
			if (Rails.isRail(w.get(we(pos).up()))) shape = RailShape.ASCENDING_WEST;
		}
		if (shape == null) shape = existing;
		updateConnections(shape);
		state = state.with("shape", shape.id);
		if (alwaysPlace || !w.get(pos).equals(state)) {
			w.setBlock(pos, state, TickWorld.UPDATE_ALL);
			for (Pos c : new ArrayList<>(connections)) {
				RailState r = getRail(c);
				if (r != null) {
					r.removeSoftConnections();
					if (r.canConnectTo(this)) r.connectTo(this);
				}
			}
		}
		return this;
	}
}
