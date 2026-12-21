package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Java's PistonMovingBlockEntity.moveCollidedEntities / moveStuckEntities for every entity (primed TNT, mobs, carts)
 * and item entity. The core simulator moves blocks without touching entities, so this system watches the moves it
 * reports (BLOCK_MOVED events, and PISTON_EXTEND for the head) and, after the block-entity phase of the move's first
 * two ticks (progress 0 to 0.5, then 0.5 to 1), does what Java does there:
 * <ul>
 *   <li>an entity in the 0.5-thick slab in front of the moving block's box is moved (with block collision) far enough
 *	   to clear it, at most 0.5 + 0.01, and at most 0.51 per axis per tick in total;</li>
 *   <li>a moving slime block sets the velocity component along the move axis of every entity it touches to
 *	   +-1 block/gt (slime launchers, TNT carried by flying machines);</li>
 *   <li>a honey block moving sideways carries entities standing on it by 0.5 per tick.</li>
 * </ul>
 * Not done: falling blocks, pistons' early-retract (finalTick) moves, fixEntityWithinPistonBase, players.
 */
final class PistonEntityPush implements WorldSystem {
	private record Mover(Pos to, Dir dir, BlockState state, long start) {}

	private final List<Mover> movers = new ArrayList<>();
	private int scanned;
	private SimEvent lastSeen;
	boolean enabled = true;
	private long capTick = -1;
	private final IdentityHashMap<Object, double[]> moved = new IdentityHashMap<>();

	@Override public When phase() { return When.END; }

	@Override public void tick(TickWorld w) {
		long now = w.gameTime();
		List<SimEvent> ev = w.events();
		if (scanned > ev.size() || scanned > 0 && ev.get(scanned - 1) != lastSeen) scanned = 0;
		for (int i = scanned; i < ev.size(); i++) {
			SimEvent e = ev.get(i);
			if (e.tick() != now) continue;
			if (e.type() == SimEvent.Type.BLOCK_MOVED) {
				int k = e.detail().lastIndexOf(" from ");
				if (k < 0) continue;
				try {
					BlockState s = BlockState.parse(e.detail().substring(0, k));
					Pos from = Pos.parse(e.detail().substring(k + 6).trim());
					Dir d = dirOf(from, e.pos());
					if (d != null) movers.add(new Mover(e.pos(), d, s, now));
				} catch (RuntimeException ignored) { /* unexpected detail text: skip */ }
			} else if (e.type() == SimEvent.Type.PISTON_EXTEND) {
				int k = e.detail().indexOf("facing ");
				if (k < 0) continue;
				String id = e.detail().substring(k + 7).split("[ ,]")[0];
				try {
					Dir d = Dir.byId(id);
					movers.add(new Mover(e.pos().offset(d), d, BlockState.parse("minecraft:piston_head[facing=" + id + "]"), now));
				} catch (RuntimeException ignored) { /* skip */ }
			}
		}
		scanned = ev.size();
		lastSeen = ev.isEmpty() ? null : ev.get(ev.size() - 1);
		if (!enabled) { movers.clear(); return; }
		for (Iterator<Mover> it = movers.iterator(); it.hasNext(); ) {
			Mover m = it.next();
			long age = now - m.start;
			if (age > 1) { it.remove(); continue; }
			push(w, m, age == 0 ? 0.0 : 0.5);
			if (age == 1) it.remove();
		}
	}

	private static Dir dirOf(Pos from, Pos to) {
		Pos d = to.sub(from);
		for (Dir dir : Dir.values()) if (dir.dx == d.x() && dir.dy == d.y() && dir.dz == d.z()) return dir;
		return null;
	}

	private void push(TickWorld w, Mover m, double progress) {
		double[] c = w.behavior(m.state).collisionY(m.state);
		if (c == null) return;
		double d = 0.5;
		double back = 1.0 - progress;
		double[] box = {m.to.x() - m.dir.dx * back, m.to.y() + c[0] - m.dir.dy * back, m.to.z() - m.dir.dz * back,
				m.to.x() + 1 - m.dir.dx * back, m.to.y() + c[1] - m.dir.dy * back, m.to.z() + 1 - m.dir.dz * back};
		double[] area = movementArea(box, m.dir, d);
		double[] union = {Math.min(box[0], area[0]), Math.min(box[1], area[1]), Math.min(box[2], area[2]),
				Math.max(box[3], area[3]), Math.max(box[4], area[4]), Math.max(box[5], area[5])};
		boolean slime = m.state.shortName().equals("slime_block");
		for (Entity e : new ArrayList<>(w.entities())) {
			if (e.removed) continue;
			double[] eb = e.box();
			if (!Explosions.intersects(eb, union)) continue;
			if (slime) {
				if (m.dir.dx != 0) e.vx = m.dir.dx; if (m.dir.dy != 0) e.vy = m.dir.dy; if (m.dir.dz != 0) e.vz = m.dir.dz;
			}
			double h = Explosions.intersects(area, eb) ? movement(area, m.dir, eb) : 0;
			if (h > 0) {
				double[] dm = moveBy(w, e, eb, Math.min(h, d) + 0.01, m.dir);
				e.x += dm[0]; e.y += dm[1]; e.z += dm[2];
			}
		}
		for (ItemEntity it : new ArrayList<>(w.items())) {
			if (it.removed) continue;
			double[] eb = Explosions.box(it);
			if (!Explosions.intersects(eb, union)) continue;
			if (slime) {
				if (m.dir.dx != 0) it.vx = m.dir.dx; if (m.dir.dy != 0) it.vy = m.dir.dy; if (m.dir.dz != 0) it.vz = m.dir.dz;
			}
			double h = Explosions.intersects(area, eb) ? movement(area, m.dir, eb) : 0;
			if (h > 0) {
				double[] dm = moveBy(w, it, eb, Math.min(h, d) + 0.01, m.dir);
				it.x += dm[0]; it.y += dm[1]; it.z += dm[2];
			}
		}
		if (m.state.shortName().equals("honey_block") && m.dir.dy == 0) {
			double top = c[1];
			double[] sb = {box[0], m.to.y() + top, box[2], box[3], m.to.y() + 1.5000010000000001, box[5]};
			for (Entity e : new ArrayList<>(w.entities())) {
				if (e.removed || !e.onGround || !Explosions.intersects(e.box(), sb)) continue;
				if (e.x < sb[0] || e.x > sb[3] || e.z < sb[2] || e.z > sb[5]) continue;
				double[] dm = moveBy(w, e, e.box(), d, m.dir);
				e.x += dm[0]; e.y += dm[1]; e.z += dm[2];
			}
			for (ItemEntity it : new ArrayList<>(w.items())) {
				double[] eb = Explosions.box(it);
				if (it.removed || !it.onGround || !Explosions.intersects(eb, sb)) continue;
				if (it.x < sb[0] || it.x > sb[3] || it.z < sb[2] || it.z > sb[5]) continue;
				double[] dm = moveBy(w, it, eb, d, m.dir);
				it.x += dm[0]; it.y += dm[1]; it.z += dm[2];
			}
		}
	}

	/** PistonMath.getMovementArea: the slab of thickness d in front of the box. */
	private static double[] movementArea(double[] b, Dir dir, double d) {
		double[] a = b.clone();
		if (dir.dx > 0) { a[0] = b[3]; a[3] = b[3] + d; } else if (dir.dx < 0) { a[0] = b[0] - d; a[3] = b[0]; }
		if (dir.dy > 0) { a[1] = b[4]; a[4] = b[4] + d; } else if (dir.dy < 0) { a[1] = b[1] - d; a[4] = b[1]; }
		if (dir.dz > 0) { a[2] = b[5]; a[5] = b[5] + d; } else if (dir.dz < 0) { a[2] = b[2] - d; a[5] = b[2]; }
		return a;
	}

	/** PistonMovingBlockEntity.getMovement: how far the entity must go to clear the area. */
	private static double movement(double[] area, Dir dir, double[] e) {
		if (dir.dx > 0) return area[3] - e[0];
		if (dir.dx < 0) return e[3] - area[0];
		if (dir.dy > 0) return area[4] - e[1];
		if (dir.dy < 0) return e[4] - area[1];
		if (dir.dz > 0) return area[5] - e[2];
		return e[5] - area[2];
	}

	/** Entity.move(PISTON): limitPistonMovement (0.51 per axis per tick), then block collision. */
	private double[] moveBy(TickWorld w, Object who, double[] box, double amount, Dir dir) {
		long now = w.gameTime();
		if (capTick != now) { moved.clear(); capTick = now; }
		double[] used = moved.computeIfAbsent(who, k -> new double[3]);
		double[] want = {dir.dx * amount, dir.dy * amount, dir.dz * amount};
		for (int a = 0; a < 3; a++) {
			if (want[a] == 0) continue;
			double total = Math.max(-0.51, Math.min(0.51, used[a] + want[a]));
			want[a] = total - used[a];
			used[a] = total;
		}
		return Collide.move(w, box, want[0], want[1], want[2]);
	}
}
