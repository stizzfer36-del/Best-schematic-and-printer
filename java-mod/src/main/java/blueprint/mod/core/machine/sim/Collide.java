package blueprint.mod.core.machine.sim;


/**
 * Axis-separated collision of an entity box against block collision boxes, in Java's order (Y first, then the larger
 * of X/Z last). Block boxes are simplified to full-width cells with a vertical extent from {@link BlockBehavior#collisionY}.
 */
public final class Collide {
	private Collide() {}
	static final double EPS = 1e-7;

	/** Box is {minX,minY,minZ,maxX,maxY,maxZ}; returns the allowed movement {dx,dy,dz}. */
	public static double[] move(TickWorld w, double[] b, double dx, double dy, double dz) {
		double[] box = b.clone();
		dy = clip(w, box, 1, dy);
		box[1] += dy; box[4] += dy;
		if (Math.abs(dx) < Math.abs(dz)) {
			dz = clip(w, box, 2, dz); box[2] += dz; box[5] += dz;
			dx = clip(w, box, 0, dx);
		} else {
			dx = clip(w, box, 0, dx); box[0] += dx; box[3] += dx;
			dz = clip(w, box, 2, dz);
		}
		return new double[]{dx, dy, dz};
	}

	private static double clip(TickWorld w, double[] box, int axis, double d) {
		if (d == 0) return 0;
		double[] lo = {box[0], box[1], box[2]}, hi = {box[3], box[4], box[5]};
		if (d > 0) hi[axis] += d; else lo[axis] += d;
		int x0 = (int) Math.floor(lo[0] - 1), x1 = (int) Math.floor(hi[0] + 1);
		int y0 = (int) Math.floor(lo[1] - 1), y1 = (int) Math.floor(hi[1] + 1);
		int z0 = (int) Math.floor(lo[2] - 1), z1 = (int) Math.floor(hi[2] + 1);
		for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
			BlockState s = w.get(new Pos(x, y, z));
			if (s.isAir()) continue;
			double[] c = w.behavior(s).collisionY(s);
			if (c == null) continue;
			double[] bl = {x, y + c[0], z}, bh = {x + 1, y + c[1], z + 1};
			boolean overlap = true;
			for (int a = 0; a < 3 && overlap; a++) if (a != axis && !(box[a] < bh[a] - EPS && box[a + 3] > bl[a] + EPS)) overlap = false;
			if (!overlap) continue;
			if (d > 0 && box[axis + 3] <= bl[axis] + EPS) d = Math.min(d, bl[axis] - box[axis + 3]);
			else if (d < 0 && box[axis] >= bh[axis] - EPS) d = Math.max(d, bh[axis] - box[axis]);
		}
		return d;
	}

	public static boolean overlaps(double[] a, double[] b) {
		return a[0] < b[3] && a[3] > b[0] && a[1] < b[4] && a[4] > b[1] && a[2] < b[5] && a[5] > b[2];
	}
}
