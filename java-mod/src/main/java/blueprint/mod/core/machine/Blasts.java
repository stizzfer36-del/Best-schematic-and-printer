package blueprint.mod.core.machine;

import blueprint.mod.core.Cell;
import java.util.*;

/**
 * What lit TNT nearby will do: where it flies, when it goes off, what it sets off in turn. Numbers of the game: TNT 80 ticks, blast 4, so it reaches 8 blocks;
 * a TNT cart 4 plus up to 1.5 times its speed; a TNT block hit by a blast is lit with 10 to 29 ticks, a TNT cart with 0 to 38.
 */
public final class Blasts {
	private Blasts() {}
	/** power: 4 for TNT. idle: a TNT cart that nothing has lit yet; it only goes off when a blast reaches it. */
	public record Charge(double x, double y, double z, double vx, double vy, double vz, int fuse, double power, boolean idle) {
		public static Charge tnt(double x, double y, double z, double vx, double vy, double vz, int fuse) { return new Charge(x, y, z, vx, vy, vz, fuse, 4, false); }
		/** fuse under 0: not lit. */
		public static Charge cart(double x, double y, double z, double vx, double vz, int fuse) { return new Charge(x, y, z, vx, 0, vz, fuse, 4 + 1.5 * Math.min(5, Math.hypot(vx, vz)), fuse < 0); }
	}
	/** tick: the earliest it can be, latest: the last tick it can be (the same unless another blast lights it). chain: set off by another blast. */
	public record Blast(int tick, int latest, double x, double y, double z, double power, boolean chain) { public double radius() { return power * 2; } }
	public interface Place { boolean solid(double x, double y, double z); boolean tnt(int x, int y, int z); }

	/** Share of the damage and push that reaches this point: falls with distance to nothing at twice the power, times what of the target is in sight. */
	public static double impact(double power, double far, double exposure) { return far > power * 2 ? 0 : (1 - far / (power * 2)) * Math.clamp(exposure, 0, 1); }
	/**
	 * ExplosionDamageCalculator.getEntityDamageAmount, before armour and difficulty: within reach even a target that is fully behind a wall takes 1 point.
	 * The game adds that 1 outside of what the exposure multiplies, and it gives parts of points; older versions cut them off.
	 */
	public static float damage(double power, double far, double exposure) { if (far > power * 2) return 0; double e = impact(power, far, exposure); return (float) ((e * e + e) / 2 * 7 * power * 2 + 1); }

	public static boolean sight(Place w, double ax, double ay, double az, double bx, double by, double bz) {
		int n = Math.max(1, (int) Math.ceil(Math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by) + (az - bz) * (az - bz)) * 4));
		for (int i = 1; i < n; i++) { double t = i / (double) n; if (w.solid(ax + (bx - ax) * t, ay + (by - ay) * t, az + (bz - az) * t)) return false; } return true;
	}
	/** Explosion.getSeenPercent: the share of a grid of points in the box that see the centre. */
	public static double exposure(Place w, double cx, double cy, double cz, double x, double y, double z, double width, double height) {
		double d = 1 / (width * 2 + 1), e = 1 / (height * 2 + 1), g = (1 - Math.floor(1 / d) * d) / 2; int see = 0, all = 0;
		for (double k = 0; k <= 1; k += d) for (double l = 0; l <= 1; l += e) for (double m = 0; m <= 1; m += d) { all++; if (sight(w, x - width / 2 + k * width + g, y + l * height, z - width / 2 + m * width + g, cx, cy, cz)) see++; }
		return all == 0 ? 0 : see / (double) all;
	}

	private static final int MOST = 64, LOOKS = 8;
	private static final class Live { double x, y, z, vx, vy, vz, power; int fuse, late; boolean idle, cart, chain; }

	/** Everything that goes off within these ticks, in order. */
	public static List<Blast> run(Place w, List<Charge> start, int ticks) {
		List<Live> all = new ArrayList<>(); List<Blast> out = new ArrayList<>(); Set<Cell> lit = new HashSet<>(); int looks = 0;
		for (Charge c : start) { Live l = new Live(); l.x = c.x; l.y = c.y; l.z = c.z; l.vx = c.vx; l.vy = c.vy; l.vz = c.vz; l.fuse = c.fuse; l.power = c.power; l.idle = c.idle; l.cart = c.idle || c.power != 4; all.add(l); }
		for (int t = 1; t <= Math.min(200, ticks) && all.stream().anyMatch(l -> !l.idle); t++) {
			List<Live> bang = new ArrayList<>();
			for (Live l : all) {
				if (l.idle) continue;
				if (!l.cart) fly(w, l);
				if (--l.fuse <= 0) bang.add(l);
			}
			all.removeAll(bang);
			for (Live b : bang) {
				double by = b.cart ? b.y : b.y + .98 * .0625; out.add(new Blast(t, t + b.late, b.x, by, b.z, b.power, b.chain)); if (out.size() >= MOST) return List.copyOf(out);
				for (Live o : all) {
					double feet = o.y, far = Math.sqrt((o.x - b.x) * (o.x - b.x) + (feet - by) * (feet - by) + (o.z - b.z) * (o.z - b.z)); if (far > b.power * 2) continue;
					double see = exposure(w, b.x, by, b.z, o.x, o.y, o.z, .98, o.cart ? .7 : .98), i = impact(b.power, far, see);
					if (o.idle && damage(b.power, far, see) * 10 > 40) { o.idle = false; o.fuse = 1; o.late = 38 + b.late; o.chain = true; } // a cart breaks at 40, ten for each point; one with TNT is lit instead, with 0 to 38 ticks
					double dx = o.x - b.x, dy = o.y - by, dz = o.z - b.z, len = Math.sqrt(dx * dx + dy * dy + dz * dz); if (len > 0) { o.vx += dx / len * i; o.vy += dy / len * i; o.vz += dz / len * i; }
				}
				if (looks++ >= LOOKS) continue;
				int r = (int) Math.ceil(b.power * 1.75), cx = (int) Math.floor(b.x), cy = (int) Math.floor(by), cz = (int) Math.floor(b.z); // a ray starts with at most 1.3 times the power and loses .75 a block in the air
				for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
					double far = Math.sqrt(x * x + y * y + z * z); Cell c = new Cell(cx + x, cy + y, cz + z); if (far > b.power * 1.73 || !w.tnt(c.x(), c.y(), c.z()) || !lit.add(c) || !reaches(w, b.x, by, b.z, c)) continue;
					Live n = new Live(); n.x = c.x() + .5; n.y = c.y(); n.z = c.z() + .5; n.vy = .2; n.power = 4; n.fuse = 10; n.late = 19 + b.late; n.chain = true; all.add(n);
				}
			}
		}
		return List.copyOf(out);
	}
	/** Nothing solid but TNT itself (which has no resistance) between the blast and this block. */
	private static boolean reaches(Place w, double x, double y, double z, Cell c) {
		double bx = c.x() + .5, by = c.y() + .5, bz = c.z() + .5; int n = Math.max(1, (int) Math.ceil(Math.sqrt((x - bx) * (x - bx) + (y - by) * (y - by) + (z - bz) * (z - bz)) * 4));
		for (int i = 1; i < n; i++) { double t = i / (double) n, px = x + (bx - x) * t, py = y + (by - y) * t, pz = z + (bz - z) * t; if (w.solid(px, py, pz) && !w.tnt((int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz))) return false; } return true;
	}
	/** PrimedTnt.tick: pull down, move, drag, bounce. */
	private static void fly(Place w, Live l) {
		l.vy -= .04; int n = Math.max(1, (int) Math.ceil(Math.sqrt(l.vx * l.vx + l.vy * l.vy + l.vz * l.vz) * 4)); boolean ground = false, sx = false, sz = false; double dx = l.vx / n, dy = l.vy / n, dz = l.vz / n;
		for (int i = 0; i < n; i++) {
			if (!sx) { if (w.solid(l.x + dx, l.y, l.z)) sx = true; else l.x += dx; }
			if (!sz) { if (w.solid(l.x, l.y, l.z + dz)) sz = true; else l.z += dz; }
			if (!ground) { if (w.solid(l.x, l.y + dy, l.z)) { ground = true; if (dy < 0) l.y = Math.floor(l.y + 1e-6); } else l.y += dy; }
		}
		if (sx) l.vx = 0; if (sz) l.vz = 0; boolean down = ground && l.vy < 0; if (ground) l.vy = 0;
		l.vx *= .98; l.vy *= .98; l.vz *= .98; if (down) { l.vx *= .7; l.vy *= -.5; l.vz *= .7; }
	}
}
