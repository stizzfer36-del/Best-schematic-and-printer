package blueprint.mod.core.machine.sim;


/**
 * Java's Entity.updateFluidHeightAndDoFluidPushing and FlowingFluid.getFlow, for non-living entities: the average
 * flow of every fluid cell the (0.001-deflated) box touches below the fluid's surface, normalized, times 0.014 for
 * water (0.0023333 for overworld lava), with the 0.0045 minimum for a nearly still entity. Falling fluid next to a
 * solid face adds the -6 downward pull before normalizing, as in Java. Public so other modules (mobs, carts) can use
 * the same current.
 */
public final class FluidPush {
	private FluidPush() {}

	public static final double WATER = 0.014, LAVA_OVERWORLD = 0.0023333333333333335;

	/** Adds the current to {@code v} ({vx,vy,vz}); returns whether the box touches that fluid. */
	public static boolean push(TickWorld w, double[] box, double[] v, String fluid, double strength) {
		double minX = box[0] + 0.001, minY = box[1] + 0.001, minZ = box[2] + 0.001;
		double maxX = box[3] - 0.001, maxY = box[4] - 0.001, maxZ = box[5] - 0.001;
		int i = (int) Math.floor(minX), j = (int) Math.ceil(maxX), k = (int) Math.floor(minY), l = (int) Math.ceil(maxY);
		int m = (int) Math.floor(minZ), n = (int) Math.ceil(maxZ);
		double e = 0;
		boolean touching = false;
		double fx = 0, fy = 0, fz = 0;
		int o = 0;
		for (int x = i; x < j; x++) for (int y = k; y < l; y++) for (int z = m; z < n; z++) {
			Pos p = new Pos(x, y, z);
			FluidState fs = w.fluidState(p);
			if (!fs.is(fluid)) continue;
			double top = y + height(w, p, fs);
			if (top < minY) continue;
			touching = true;
			e = Math.max(top - minY, e);
			double[] f = flow(w, p, fs);
			if (e < 0.4) { f[0] *= e; f[1] *= e; f[2] *= e; }
			fx += f[0]; fy += f[1]; fz += f[2];
			o++;
		}
		double len = Math.sqrt(fx * fx + fy * fy + fz * fz);
		if (len > 0) {
			fx /= o; fy /= o; fz /= o;		   // Java scales by 1/o, then normalizes: the direction is what counts
			len = Math.sqrt(fx * fx + fy * fy + fz * fz);
			fx = fx / len * strength; fy = fy / len * strength; fz = fz / len * strength;
			if (Math.abs(v[0]) < 0.003 && Math.abs(v[2]) < 0.003 && strength < 0.0045000000000000005) {
				fx = fx / strength * 0.0045000000000000005; fy = fy / strength * 0.0045000000000000005; fz = fz / strength * 0.0045000000000000005;
			}
			v[0] += fx; v[1] += fy; v[2] += fz;
		}
		return touching;
	}

	/** FlowingFluid.getHeight: 1 when the same fluid is above, else amount/9. */
	public static double height(TickWorld w, Pos p, FluidState fs) {
		return w.fluidState(p.up()).is(fs.type()) ? 1.0 : fs.ownHeight();
	}

	/** FlowingFluid.getFlow: the normalized flow vector of the fluid at {@code p}. */
	public static double[] flow(TickWorld w, Pos p, FluidState fs) {
		double d = 0, e = 0;
		float own = fs.ownHeight();
		for (Dir dir : Dir.HORIZONTAL) {
			Pos np = p.offset(dir);
			FluidState nf = w.fluidState(np);
			if (!affectsFlow(nf, fs)) continue;
			float f = nf.ownHeight(), g = 0;
			if (f == 0.0F) {
				BlockState ns = w.get(np);
				if (!w.behavior(ns).blocksMotion(ns)) {
					FluidState below = w.fluidState(np.down());
					if (affectsFlow(below, fs)) {
						f = below.ownHeight();
						if (f > 0.0F) g = own - (f - 0.8888889F);
					}
				}
			} else if (f > 0.0F) g = own - f;
			if (g != 0.0F) { d += dir.dx * g; e += dir.dz * g; }
		}
		double vx = d, vy = 0, vz = e;
		if (fs.falling()) {
			for (Dir dir : Dir.HORIZONTAL) {
				Pos np = p.offset(dir);
				if (solidFace(w, np) || solidFace(w, np.up())) {
					double len = Math.sqrt(vx * vx + vz * vz);
					if (len > 1.0E-4) { vx /= len; vz /= len; } else { vx = 0; vz = 0; }
					vy = -6.0;
					break;
				}
			}
		}
		double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
		return len < 1.0E-4 ? new double[]{0, 0, 0} : new double[]{vx / len, vy / len, vz / len};
	}

	private static boolean affectsFlow(FluidState other, FluidState self) { return other.isEmpty() || other.is(self.type()); }

	/** Simplified isSolidFace: a block that stops motion and is not ice. */
	private static boolean solidFace(TickWorld w, Pos p) {
		BlockState s = w.get(p);
		String n = s.shortName();
		if (n.equals("ice") || n.equals("packed_ice") || n.equals("blue_ice") || n.equals("frosted_ice")) return false;
		double[] c = w.behavior(s).collisionY(s);
		return c != null && c[0] <= 0 && c[1] >= 1;
	}
}
