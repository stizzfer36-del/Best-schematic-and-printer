package blueprint.mod.core.machine.sim;


import java.util.*;

/**
 * Explosions (Java's ServerExplosion and ExplosionDamageCalculator, mechanic tnt). In Java's order:
 * <ol>
 *   <li>Blocks: 1352 rays from the centre toward the surface cells of a 16x16x16 grid. Each ray starts with
 *	   {@code power * (0.7 + 0.6 * rand)} and walks in 0.3 steps; in every cell it passes it loses
 *	   {@code (resistance + 0.3) * 0.3}, where resistance is the larger of the block's and its fluid's (water and
 *	   lava 100, so waterlogged blocks and anything an explosion in water reaches survive), and 0.225 per step.
 *	   A cell is hit while the ray still has strength left.</li>
 *   <li>Entities within {@code 2 * power}: exposure = share of sample rays from the entity box to the centre that no
 *	   block collision box stops; impact = {@code (1 - dist / (2 * power)) * exposure}; damage =
 *	   {@code (impact^2 + impact) / 2 * 7 * 2 * power + 1}; knockback = impact along the line from the centre to
 *	   the entity's eyes (feet for primed TNT). Item entities (5 health) are destroyed by enough damage (nether
 *	   stars are immune).</li>
 *   <li>Hit blocks are removed in a shuffled order. TNT explosions ({@link Interaction#DESTROY}) drop every
 *	   destroyed block (gamerule tnt_explosion_drop_decay false); mob and block explosions
 *	   ({@link Interaction#DESTROY_WITH_DECAY}) drop each with chance {@code 1 / power}. TNT blocks hit are primed
 *	   with a 10-29 gt fuse and drop nothing. Containers spill their contents.</li>
 *   <li>Fire (if asked): one in three hit air cells above a sturdy top gets fire.</li>
 * </ol>
 */
public final class Explosions {
	private Explosions() {}

	/** Java's Explosion.BlockInteraction. */
	public enum Interaction { KEEP, DESTROY, DESTROY_WITH_DECAY, TRIGGER_BLOCK }

	/** What one explosion did. {@code broken} is in the order blocks were removed. */
	public record Result(double x, double y, double z, float power, List<Pos> broken, Map<String, Integer> brokenByType,
						 int itemStacksDropped, int itemsDropped, int entitiesPushed, int itemEntitiesDestroyed, int tntPrimed) {}

	/** Called by the most recent explosions in this world, newest last (for tests and reports); cleared on demand. */
	public static List<Result> history(TickWorld w) { return w.attachment("tnt.explosions", ArrayList::new); }

	/** An explosion of {@code power} (TNT 4, creeper 3, charged creeper 6, TNT minecart 4 + speed bonus) at a point. */
	public static void explode(TickWorld w, double x, double y, double z, float power, boolean fire, Entity source) {
		explode(w, x, y, z, power, fire, source, interactionFor(source));
	}

	/** Default block interaction for a source: creepers and other mobs decay drops, TNT and TNT minecarts (and no source) do not. */
	public static Interaction interactionFor(Entity source) {
		if (source == null) return Interaction.DESTROY;
		String t = source.type();
		if (t.equals("minecraft:tnt") || t.equals("minecraft:tnt_minecart")) return Interaction.DESTROY;
		return Interaction.DESTROY_WITH_DECAY; // ExplosionInteraction.MOB with mob_explosion_drop_decay true
	}

	public static Result explode(TickWorld w, double x, double y, double z, float power, boolean fire, Entity source, Interaction interaction) {
		Random r = w.random();
		boolean cartSource = source != null && source.type().equals("minecraft:tnt_minecart");
		// 1. exploded positions
		LinkedHashSet<Pos> set = new LinkedHashSet<>();
		for (int j = 0; j < 16; j++) for (int k = 0; k < 16; k++) for (int l = 0; l < 16; l++) {
			if (j != 0 && j != 15 && k != 0 && k != 15 && l != 0 && l != 15) continue;
			double d = (float) j / 15.0F * 2.0F - 1.0F, e = (float) k / 15.0F * 2.0F - 1.0F, f = (float) l / 15.0F * 2.0F - 1.0F;
			double g = Math.sqrt(d * d + e * e + f * f);
			d /= g; e /= g; f /= g;
			float h = power * (0.7F + r.nextFloat() * 0.6F);
			double m = x, n = y, o = z;
			for (; h > 0.0F; h -= 0.22500001F) {
				Pos bp = new Pos((int) Math.floor(m), (int) Math.floor(n), (int) Math.floor(o));
				BlockState bs = w.get(bp);
				FluidState fs = w.fluidState(bs);
				if (!bs.isAir() || !fs.isEmpty()) {
					float res = Math.max(resistance(w, bs), fs.isEmpty() ? 0f : 100f);
					if (cartSource && (isRail(bs) || isRail(w.get(bp.up())))) res = 0f;
					h -= (res + 0.3F) * 0.3F;
				}
				if (h > 0.0F && !(cartSource && (isRail(bs) || isRail(w.get(bp.up()))))) set.add(bp);
				m += d * 0.3F; n += e * 0.3F; o += f * 0.3F;
			}
		}
		List<Pos> list = new ArrayList<>(set);
		// 2. entities
		int pushed = 0, itemsKilled = 0;
		if (power >= 1.0E-5F) {
			float f2 = power * 2.0F;
			double x0 = Math.floor(x - f2 - 1.0), x1 = Math.floor(x + f2 + 1.0), y0 = Math.floor(y - f2 - 1.0), y1 = Math.floor(y + f2 + 1.0);
			double z0 = Math.floor(z - f2 - 1.0), z1 = Math.floor(z + f2 + 1.0);
			double[] area = {x0, y0, z0, x1, y1, z1};
			for (Entity en : new ArrayList<>(w.entities())) {
				if (en == source || en.removed || !en.pushedByExplosions() || !intersects(en.box(), area)) continue;
				double dist = Math.sqrt(sq(en.x - x) + sq(en.y - y) + sq(en.z - z)) / f2;
				if (dist > 1.0) continue;
				double ey = en instanceof PrimedTnt ? en.y : en.y + eyeHeight(en);
				double dx = en.x - x, dy = ey - y, dz = en.z - z, len = Math.sqrt(dx * dx + dy * dy + dz * dz);
				if (len == 0.0) continue;
				dx /= len; dy /= len; dz /= len;
				float seen = seenPercent(w, x, y, z, en.box());
				en.hurt(w, "explosion", damage(power, dist, seen));
				double impact = (1.0 - dist) * seen;
				en.vx += dx * impact; en.vy += dy * impact; en.vz += dz * impact;
				pushed++;
			}
			Map<ItemEntity, Integer> health = itemHealth(w);
			for (ItemEntity it : new ArrayList<>(w.items())) {
				if (it.removed) continue;
				double[] b = box(it);
				if (!intersects(b, area)) continue;
				double dist = Math.sqrt(sq(it.x - x) + sq(it.y - y) + sq(it.z - z)) / f2;
				if (dist > 1.0) continue;
				double dx = it.x - x, dy = it.y + 0.2125 - y, dz = it.z - z, len = Math.sqrt(dx * dx + dy * dy + dz * dz);
				if (len == 0.0) continue;
				dx /= len; dy /= len; dz /= len;
				float seen = seenPercent(w, x, y, z, b);
				if (!it.item.equals("minecraft:nether_star")) {
					int hp = (int) (health.getOrDefault(it, 5) - damage(power, dist, seen));
					health.put(it, hp);
					if (hp <= 0) {
						it.removed = true;
						itemsKilled++;
						w.event(SimEvent.Type.ITEM_DESPAWNED, it.blockPos(), it.count + "x " + it.item + " (destroyed by explosion)");
						continue;
					}
				}
				double impact = (1.0 - dist) * seen;
				it.vx += dx * impact; it.vy += dy * impact; it.vz += dz * impact;
				pushed++;
			}
		}
		// 3. blocks
		List<Pos> broken = new ArrayList<>();
		TreeMap<String, Integer> byType = new TreeMap<>();
		int stacks = 0, items = 0, primed = 0;
		if (interaction == Interaction.DESTROY || interaction == Interaction.DESTROY_WITH_DECAY) {
			Collections.shuffle(list, r);
			int evBefore = w.events().size();
			for (Pos p : list) {
				BlockState bs = w.get(p);
				if (bs.isAir() || bs.isFluid()) continue;
				broken.add(p);
				byType.merge(bs.name(), 1, Integer::sum);
				if (bs.shortName().equals("tnt")) {
					w.destroyBlock(p, false);
					PrimedTnt t = PrimedTnt.create(w, p.x() + 0.5, p.y(), p.z() + 0.5, "explosion");
					t.fuse = r.nextInt(t.fuse / 4) + t.fuse / 8;   // TntBlock.wasExploded: 10-29 gt
					w.addEntity(t);
					w.event(SimEvent.Type.ENTITY_SPAWNED, p, "primed tnt #" + t.id + " (explosion, fuse " + t.fuse + ")");
					primed++;
					continue;
				}
				boolean drop = interaction == Interaction.DESTROY || r.nextFloat() <= 1.0F / power;
				w.destroyBlock(p, drop);
			}
			List<SimEvent> ev = w.events();
			for (int i = evBefore; i < ev.size(); i++) {
				SimEvent e = ev.get(i);
				if (e.type() != SimEvent.Type.ITEM_DROPPED) continue;
				stacks++;
				String det = e.detail();
				int xi = det.indexOf('x');
				try { items += Integer.parseInt(det.substring(0, xi)); } catch (RuntimeException ex) { items++; }
			}
		}
		// 4. fire
		if (fire) for (Pos p : list) {
			if (r.nextInt(3) == 0 && w.get(p).isAir()) {
				BlockState below = w.get(p.down());
				if (!below.isAir() && w.behavior(below).sturdyTop(below)) w.set(p, BlockState.parse("minecraft:fire"));
			}
		}
		Result res = new Result(x, y, z, power, Collections.unmodifiableList(broken), Collections.unmodifiableMap(byType), stacks, items,
				pushed, itemsKilled, primed);
		w.event(SimEvent.Type.EXPLOSION, new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)),
				String.format(Locale.ROOT, "power %.2f by %s: %d blocks broken, %d items dropped, %d entities pushed, %d item entities destroyed",
						power, source == null ? "none" : source.type(), broken.size(), items, pushed, itemsKilled));
		List<Result> h = history(w);
		h.add(res);
		if (h.size() > 10_000) h.subList(0, h.size() - 10_000).clear();
		return res;
	}

	/** ExplosionDamageCalculator.getEntityDamageAmount; {@code dist} is already divided by {@code 2 * power}. */
	public static float damage(float power, double dist, float seen) {
		double e = (1.0 - dist) * seen;
		return (float) ((e * e + e) / 2.0 * 7.0 * (power * 2.0F) + 1.0);
	}

	/** Eye height: the Java default of 0.85 x height (mob types with other eye heights are not known here). */
	static double eyeHeight(Entity e) { return e.height() * 0.85; }

	// ------------------------------------------------------------------------------------------------ exposure

	/** Explosion.getSeenPercent: share of sample points on the box with a clear line (block collision only) to the centre. */
	public static float seenPercent(TickWorld w, double cx, double cy, double cz, double[] box) {
		double d = 1.0 / ((box[3] - box[0]) * 2.0 + 1.0), e = 1.0 / ((box[4] - box[1]) * 2.0 + 1.0), f = 1.0 / ((box[5] - box[2]) * 2.0 + 1.0);
		double g = (1.0 - Math.floor(1.0 / d) * d) / 2.0, h = (1.0 - Math.floor(1.0 / f) * f) / 2.0;
		if (d < 0 || e < 0 || f < 0) return 0f;
		int clear = 0, total = 0;
		for (double k = 0.0; k <= 1.0; k += d) for (double l = 0.0; l <= 1.0; l += e) for (double m = 0.0; m <= 1.0; m += f) {
			double px = box[0] + k * (box[3] - box[0]) + g, py = box[1] + l * (box[4] - box[1]), pz = box[2] + m * (box[5] - box[2]) + h;
			if (!blocked(w, px, py, pz, cx, cy, cz)) clear++;
			total++;
		}
		return total == 0 ? 0f : (float) clear / total;
	}

	/** Whether the segment from a to b passes through a block collision box (ClipContext.Block.COLLIDER, fluids ignored). */
	public static boolean blocked(TickWorld w, double ax, double ay, double az, double bx, double by, double bz) {
		double dx = bx - ax, dy = by - ay, dz = bz - az;
		if (dx == 0 && dy == 0 && dz == 0) return false;
		int x = (int) Math.floor(ax), y = (int) Math.floor(ay), z = (int) Math.floor(az);
		int ex = (int) Math.floor(bx), ey = (int) Math.floor(by), ez = (int) Math.floor(bz);
		int sx = dx > 0 ? 1 : dx < 0 ? -1 : 0, sy = dy > 0 ? 1 : dy < 0 ? -1 : 0, sz = dz > 0 ? 1 : dz < 0 ? -1 : 0;
		double tdx = sx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx), tdy = sy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy), tdz = sz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
		double tmx = sx == 0 ? Double.MAX_VALUE : tdx * (sx > 0 ? (x + 1 - ax) : (ax - x));
		double tmy = sy == 0 ? Double.MAX_VALUE : tdy * (sy > 0 ? (y + 1 - ay) : (ay - y));
		double tmz = sz == 0 ? Double.MAX_VALUE : tdz * (sz > 0 ? (z + 1 - az) : (az - z));
		for (int guard = 0; guard < 4096; guard++) {
			if (hitsCell(w, x, y, z, ax, ay, az, dx, dy, dz, false) || hitsCell(w, x, y - 1, z, ax, ay, az, dx, dy, dz, true)) return true;
			if (x == ex && y == ey && z == ez) return false;
			if (tmx <= tmy && tmx <= tmz) { if (tmx > 1.0) return false; x += sx; tmx += tdx; }
			else if (tmy <= tmz) { if (tmy > 1.0) return false; y += sy; tmy += tdy; }
			else { if (tmz > 1.0) return false; z += sz; tmz += tdz; }
		}
		return false;
	}

	/**
	 * Segment a + t*d, t in [0,1], against the collision box of the block at x,y,z (full-width, vertical extent only).
	 * Faces count as hit (Java's AABB.clip takes a 1e-7 margin), so a ray grazing the seam between two blocks is
	 * stopped. {@code tallOnly}: only a shape that reaches above its cell (fences, walls) counts, for the cell below.
	 */
	private static boolean hitsCell(TickWorld w, int x, int y, int z, double ax, double ay, double az, double dx, double dy, double dz, boolean tallOnly) {
		BlockState s = w.get(new Pos(x, y, z));
		if (s.isAir()) return false;
		double[] c = w.behavior(s).collisionY(s);
		if (c == null || tallOnly && c[1] <= 1.0) return false;
		double[] lo = {x, y + c[0], z}, hi = {x + 1, y + c[1], z + 1}, a = {ax, ay, az}, d = {dx, dy, dz};
		double t0 = 0, t1 = 1;
		for (int i = 0; i < 3; i++) {
			if (Math.abs(d[i]) < 1e-12) {
				if (a[i] < lo[i] - 1.0E-7 || a[i] > hi[i] + 1.0E-7) return false;
			} else {
				double ta = (lo[i] - 1.0E-7 - a[i]) / d[i], tb = (hi[i] + 1.0E-7 - a[i]) / d[i];
				if (ta > tb) { double tmp = ta; ta = tb; tb = tmp; }
				t0 = Math.max(t0, ta); t1 = Math.min(t1, tb);
				if (t0 > t1) return false;
			}
		}
		return true;
	}

	// ------------------------------------------------------------------------------------------------ resistance

	private static volatile Map<String, Float> table;
	/** Values the list lacks (wiki Blast_resistance page). */
	private static final Map<String, Float> EXTRA = Map.ofEntries(
			Map.entry("minecraft:lava", 100f), Map.entry("minecraft:water", 100f), Map.entry("minecraft:end_stone", 9f),
			Map.entry("minecraft:end_portal_frame", 3600000f), Map.entry("minecraft:end_portal", 3600000f), Map.entry("minecraft:end_gateway", 3600000f),
			Map.entry("minecraft:barrier", 3600000.8f), Map.entry("minecraft:light", 3600000.8f), Map.entry("minecraft:bedrock", 3600000f),
			Map.entry("minecraft:command_block", 3600000f), Map.entry("minecraft:chain_command_block", 3600000f),
			Map.entry("minecraft:repeating_command_block", 3600000f), Map.entry("minecraft:structure_block", 3600000f),
			Map.entry("minecraft:jigsaw", 3600000f), Map.entry("minecraft:reinforced_deepslate", 1200f), Map.entry("minecraft:ancient_debris", 1200f),
			Map.entry("minecraft:netherite_block", 1200f), Map.entry("minecraft:anvil", 1200f), Map.entry("minecraft:chipped_anvil", 1200f),
			Map.entry("minecraft:damaged_anvil", 1200f), Map.entry("minecraft:enchanting_table", 1200f), Map.entry("minecraft:respawn_anchor", 1200f),
			Map.entry("minecraft:ender_chest", 600f), Map.entry("minecraft:moving_piston", 0f), Map.entry("minecraft:fire", 0f),
			Map.entry("minecraft:soul_fire", 0f), Map.entry("minecraft:nether_portal", 0f));

	/** Blast resistance of a block (fluids aside): the list, then the table above, then the behaviour's own value. */
	public static float resistance(TickWorld w, BlockState s) {
		if (s.isAir()) return 0f;
		Float v = table().get(s.name());
		if (v == null) v = EXTRA.get(s.name());
		return v != null ? v : w.behavior(s).blastResistance(s);
	}

	private static Map<String, Float> table() {
		Map<String, Float> t = table;
		if (t != null) return t;
		HashMap<String, Float> out = new HashMap<>();
		for (String l : GameData.RESISTANCE.split("\n")) { int i = l.indexOf('='); if (i > 0) for (String s : l.substring(i + 1).trim().split(" ")) out.put("minecraft:" + s, Float.parseFloat(l.substring(0, i))); }
		table = t = Collections.unmodifiableMap(out);
		return t;
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private static boolean isRail(BlockState s) { String n = s.shortName(); return n.equals("rail") || n.endsWith("_rail"); }
	private static double sq(double v) { return v * v; }
	static boolean intersects(double[] a, double[] b) { return a[0] < b[3] && a[3] > b[0] && a[1] < b[4] && a[4] > b[1] && a[2] < b[5] && a[5] > b[2]; }
	static double[] box(ItemEntity it) {
		double h = ItemEntity.SIZE / 2;
		return new double[]{it.x - h, it.y, it.z - h, it.x + h, it.y + ItemEntity.SIZE, it.z + h};
	}
	/** Item entity health (Java's ItemEntity.health, 5); entries vanish with the item. */
	static Map<ItemEntity, Integer> itemHealth(TickWorld w) { return w.attachment("tnt.itemHealth", WeakHashMap::new); }
}
