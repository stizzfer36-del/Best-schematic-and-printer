package blueprint.mod.core.machine.sim;

import java.util.*;

/**
 * A mob, as far as farms need it: it falls, swims, drifts with water, walks, is pushed by its neighbours, and dies by falling, lava, fire,
 * magma, drowning, suffocating, cramming, explosions or a player's hits. Physics follow LivingEntity.travel; the way it picks where to go
 * is a documented rule ({@link #think}) in place of the game's goals.
 */
public class Mob extends Entity {
	public final MobType type;
	/** natural, spawner, command... */
	public String spawnReason = "";
	public boolean dead;
	public double fallDistance;
	/** Ticks without a player within 32 blocks. */
	public int idle;
	public int fireTicks, air = 300;
	private int safeFor, hitByPlayer = 1000;
	private float lastHit;
	private boolean blocked, inWater, inLava;
	/** The cells it still wants to walk over; empty: it stands. */
	private final ArrayDeque<Pos> way = new ArrayDeque<>();
	private int wayTicks, looting;

	public Mob(TickWorld w, MobType type, double x, double y, double z) { super(w, x, y, z); this.type = type; health = type.maxHealth; }

	@Override public String type() { return "minecraft:" + type.id; }
	@Override public double width() { return type.width; }
	@Override public double height() { return type.height; }
	@Override public boolean isAlive() { return !removed && !dead; }
	public boolean inWater() { return inWater; }

	@Override public void tick(TickWorld w) {
		MobWorld m = MobWorld.of(w);
		if (!m.isEntityTicking(x, z)) return;
		if (y < m.minY - 64) { removed = true; w.event(SimEvent.Type.ENTITY_DESPAWNED, blockPos(), type.id + " fell out of the world"); return; }
		if (safeFor > 0) safeFor--;
		hitByPlayer++;
		if (m.despawn(this)) return;
		hazards(w, m);
		if (dead) return;
		Minecart ride = CartModule.vehicleOf(w, this);
		if (ride != null) { fallDistance = 0; return; }
		think(w, m);
		travel(w, m);
		if (!dead) crowd(w, m);
	}

	// ---- moving ----
	private void travel(TickWorld w, MobWorld m) {
		double[] v = {vx, vy, vz}; double strength = Math.max(height() * .85 - .4, .4);
		inWater = FluidPush.push(w, box(), v, FluidState.WATER, FluidPush.WATER);
		inLava = FluidPush.push(w, box(), v, FluidState.LAVA, m.dimension == Dimension.NETHER ? .007 : FluidPush.LAVA_OVERWORLD);
		vx = v[0]; vy = v[1]; vz = v[2];
		int up = Bubbles.at(w, blockPos());
		if (up != 0) vy = up > 0 ? Math.min(.7, vy + .06) : Math.max(-.3, vy - .03);
		if (inWater || up != 0) fallDistance = 0;
		double depth = depth(w); // FloatGoal: only when the fluid stands higher than its legs
		if ((inWater || inLava) && type.floats && depth > Math.min(.4, strength) && w.random().nextFloat() < .8f) vy += .04;
		double[] go = steer(w);
		boolean fluid = inWater || inLava;
		BlockState under = w.get(new Pos((int) Math.floor(x), (int) Math.floor(y - .5000001), (int) Math.floor(z)));
		double slip = MobBlocks.friction(under), f = onGround ? slip * .91 : .91;
		double push = fluid ? .02 : onGround ? type.speed * (.21600002 / (slip * slip * slip)) : .02;
		if (go != null) { // the forward input is the walking speed itself, so it counts twice
			vx += go[0] * type.speed * push; vz += go[1] * type.speed * push;
			if (go[2] > 0 && blocked && onGround) vy = .42;
		}
		double was = y, falling = vy;
		double[] d = step(w);
		blocked = Math.abs(d[0] - vx) > 1e-9 || Math.abs(d[2] - vz) > 1e-9;
		boolean hitY = Math.abs(d[1] - vy) > 1e-9;
		onGround = hitY && vy < 0 || d[1] > 0 && vy < 0;
		if (Math.abs(d[0] - vx) > 1e-9) vx = 0;
		if (Math.abs(d[2] - vz) > 1e-9) vz = 0;
		if (hitY) vy = 0;
		if (!fluid && y < was) fallDistance += was - y;
		BlockState in = w.get(blockPos());
		if (MobBlocks.resetsFall(in)) { fallDistance = 0; if (S.is(in, "cobweb")) { vx = 0; vy = 0; vz = 0; } }
		if (hitY) under = w.get(new Pos((int) Math.floor(x), (int) Math.floor(y - .2), (int) Math.floor(z))); // what it came down on
		if (onGround) { if (fallDistance > 0) land(w, under); fallDistance = 0; }
		if (dead) return;
		double sf = MobBlocks.speedFactor(under); vx *= sf; vz *= sf;
		if (inWater) { vx *= .8; vy *= .8; vz *= .8; if (up == 0) vy -= .005; if (blocked && go != null) vy = .3; }
		else if (inLava) { vx *= .5; vy *= .5; vz *= .5; vy -= .02; if (blocked && go != null) vy = .3; }
		else { vy -= .08; vx *= f; vy *= .98; vz *= f; }
		if (Math.abs(vx) < .003) vx = 0;
		if (Math.abs(vz) < .003) vz = 0;
		if (falling < 0 && S.is(under, "slime_block") && hitY) vy = -falling;
	}
	private double depth(TickWorld w) {
		Pos p = blockPos(); double top = 0;
		for (int i = 0; i < 3; i++) { FluidState fs = w.fluidState(p.add(0, i, 0)); if (fs.isEmpty()) break; top = i + FluidPush.height(w, p.add(0, i, 0), fs); }
		return top - (y - p.y());
	}
	/** Entity.move with steps of up to 0.6. */
	private double[] step(TickWorld w) {
		double[] b = box(), d = Collide.move(w, b, vx, vy, vz);
		boolean side = Math.abs(d[0] - vx) > 1e-9 || Math.abs(d[2] - vz) > 1e-9;
		if (side && (onGround || vy < 0 && d[1] != vy)) {
			double lift = Collide.move(w, b, 0, .6, 0)[1]; double[] c = b.clone(); c[1] += lift; c[4] += lift;
			double[] e = Collide.move(w, c, vx, 0, vz); c[0] += e[0]; c[3] += e[0]; c[2] += e[2]; c[5] += e[2];
			double drop = Collide.move(w, c, 0, -lift + Math.min(0, vy), 0)[1];
			if (e[0] * e[0] + e[2] * e[2] > d[0] * d[0] + d[2] * d[2] + 1e-9) d = new double[]{e[0], lift + drop, e[2]};
		}
		x += d[0]; y += d[1]; z += d[2];
		return d;
	}
	/** LivingEntity.calculateFallDamage: whole points for every block past three, times what the ground does. */
	private void land(TickWorld w, BlockState on) {
		if (type.fallImmune) return;
		int n = (int) Math.floor((fallDistance + 1e-6 - 3) * MobBlocks.fallMultiplier(on));
		if (n > 0) hurt(w, "fall", n);
	}

	// ---- walking ----
	/**
	 * The rule for where it goes: a hostile mob walks to a player it may target within its follow range. Any other mob, while a player is within
	 * 32 blocks, starts a stroll about every 120 ticks to a random cell within 10 blocks sideways. The way is searched over cells it can stand
	 * in, up one block or down at most three, round fire, lava and water; an open trapdoor counts as floor, as mobs believe in the game.
	 */
	protected void think(TickWorld w, MobWorld m) {
		if (!way.isEmpty()) { if (++wayTicks > 200) way.clear(); return; }
		if (inWater || !onGround) return;
		Player t = type.hostile ? m.nearestPlayer(x, y, z) : null;
		if (t != null && t.targetable && t.distSq(x, y, z) < type.followRange * type.followRange) { if (age % 20 == 0) route(w, new Pos((int) Math.floor(t.x), (int) Math.floor(t.y), (int) Math.floor(t.z)), 400); return; }
		if (idle >= 100 || w.random().nextInt(120) != 0) return;
		route(w, blockPos().add(w.random().nextInt(21) - 10, w.random().nextInt(15) - 7, w.random().nextInt(21) - 10), 200);
	}
	private void route(TickWorld w, Pos to, int most) {
		Pos from = blockPos(), best = from; Map<Pos, Pos> back = new HashMap<>(); ArrayDeque<Pos> q = new ArrayDeque<>(List.of(from)); back.put(from, from);
		while (!q.isEmpty() && back.size() < most) {
			Pos p = q.poll(); if (p.manhattan(to) < best.manhattan(to)) best = p; if (p.equals(to)) break;
			for (Dir d : Dir.HORIZONTAL) { Pos n = next(w, p.offset(d)); if (n != null && back.putIfAbsent(n, p) == null) q.add(n); }
		}
		way.clear(); wayTicks = 0;
		for (Pos p = best; !p.equals(from); p = back.get(p)) way.addFirst(p);
	}
	/** The cell it would come to stand in when it steps toward this one, or null. */
	private Pos next(TickWorld w, Pos p) {
		if (floor(w, p.up()) && open(w, p.up())) return open(w, blockPos().up()) ? p.up() : null;
		for (int i = 0; i <= 3; i++) { Pos q = p.add(0, -i, 0); if (!open(w, q)) return null; if (floor(w, q)) return q; }
		return null;
	}
	private boolean open(TickWorld w, Pos p) {
		for (int i = 0; i < Math.ceil(height()); i++) { BlockState s = w.get(p.add(0, i, 0)); if (w.behavior(s).blocksMotion(s) && !s.shortName().endsWith("_trapdoor") && !s.shortName().endsWith("_carpet") || MobBlocks.dangerous(s, type) || !w.fluidState(s).isEmpty() && !type.breathesUnderwater) return false; }
		return true;
	}
	private boolean floor(TickWorld w, Pos p) {
		BlockState s = w.get(p.down());
		if (s.shortName().endsWith("_trapdoor")) return true;
		if (MobBlocks.dangerous(s, type) || s.shortName().endsWith("_fence") || s.shortName().endsWith("_wall")) return false;
		return w.behavior(s).blocksMotion(s) || w.get(p).shortName().endsWith("_trapdoor");
	}
	/** x and z of the direction it walks, and whether the next cell is higher; null: it stands. */
	private double[] steer(TickWorld w) {
		while (!way.isEmpty()) {
			Pos p = way.peek(); double dx = p.x() + .5 - x, dz = p.z() + .5 - z, d = Math.hypot(dx, dz);
			if (d < Math.max(.3, width() / 2) && Math.abs(p.y() - y) < 1) { way.poll(); continue; }
			return new double[]{dx / Math.max(d, 1e-6), dz / Math.max(d, 1e-6), p.y() > y + .1 ? 1 : 0};
		}
		return null;
	}

	// ---- neighbours ----
	/** LivingEntity.pushEntities: everybody in the box is pushed apart, and with too many in it one tick in four hurts. */
	private void crowd(TickWorld w, MobWorld m) {
		List<Mob> l = m.mobsIn(box()); l.remove(this);
		if (l.isEmpty()) return;
		if (m.maxEntityCramming > 0 && l.size() > m.maxEntityCramming - 1 && w.random().nextInt(4) == 0) hurt(w, "cramming", 6);
		for (Mob o : l) {
			double dx = o.x - x, dz = o.z - z, a = Math.max(Math.abs(dx), Math.abs(dz)); if (a < .01) continue;
			a = Math.sqrt(a); double k = Math.min(1, 1 / a) * .05 / a; dx *= k; dz *= k;
			vx -= dx; vz -= dz; o.vx += dx; o.vz += dz;
		}
	}

	// ---- harm ----
	private void hazards(TickWorld w, MobWorld m) {
		double[] b = box(); boolean fire = false, lava = false, cactus = false; int camp = 0;
		for (int i = (int) Math.floor(b[0] + 1e-5); i <= (int) Math.floor(b[3] - 1e-5); i++) for (int j = (int) Math.floor(b[1] + 1e-5); j <= (int) Math.floor(b[4] - 1e-5); j++) for (int k = (int) Math.floor(b[2] + 1e-5); k <= (int) Math.floor(b[5] - 1e-5); k++) {
			BlockState s = w.get(new Pos(i, j, k)); if (s.isAir()) continue;
			lava |= s.isLava() && FluidPush.height(w, new Pos(i, j, k), w.fluidState(s)) + j > b[1]; fire |= S.is(s, "fire") || S.is(s, "soul_fire");
			if (S.is(s, "wither_rose") && !type.undead) hurt(w, "wither", 1);
		}
		for (Dir d : Dir.HORIZONTAL) if (S.is(w.get(new Pos((int) Math.floor(x + d.dx * (width() / 2 + .08)), (int) Math.floor(y + .1), (int) Math.floor(z + d.dz * (width() / 2 + .08)))), "cactus")) cactus = true;
		BlockState on = w.get(new Pos((int) Math.floor(x), (int) Math.floor(y - .2), (int) Math.floor(z))), in = w.get(blockPos());
		if (S.is(in, "campfire") && S.bool(in, "lit", true)) camp = 1; else if (S.is(in, "soul_campfire") && S.bool(in, "lit", true)) camp = 2;
		if (!type.fireImmune) {
			if (lava) { fireTicks = 300; hurt(w, "lava", 4); } else if (fire) { fireTicks = Math.max(fireTicks, 160); hurt(w, "in_fire", 1); } else if (camp > 0) hurt(w, "campfire", camp);
			if (onGround && S.is(on, "magma_block")) hurt(w, "hot_floor", 1);
			if (fireTicks > 0) { if (inWater) fireTicks = 0; else if (--fireTicks % 20 == 0) hurt(w, "on_fire", 1); }
		}
		if (cactus) hurt(w, "cactus", 1);
		Pos eye = new Pos((int) Math.floor(x), (int) Math.floor(y + type.eyeHeight()), (int) Math.floor(z)); BlockState at = w.get(eye);
		if (w.isConductor(eye) && w.behavior(at).blocksMotion(at)) hurt(w, "in_wall", 1);
		if (!type.breathesUnderwater && w.fluidState(eye).isWater() && Bubbles.at(w, eye) == 0) { if (--air <= -20) { air = 0; hurt(w, "drown", 2); } } else air = Math.min(300, air + 4);
		if (type.burnsInDay && age % 20 == 0 && m.isDay() && !m.raining && !inWater && m.canSeeSky(eye)) fireTicks = Math.max(fireTicks, 160);
	}

	/** LivingEntity.hurtServer: for half a second after a hit only what goes beyond that hit counts. */
	@Override public boolean hurt(TickWorld w, String source, float amount) {
		if (removed || dead || amount <= 0) return false;
		if (type.fireImmune && (source.equals("lava") || source.equals("in_fire") || source.equals("on_fire") || source.equals("hot_floor") || source.equals("campfire"))) return false;
		if (source.equals("player")) hitByPlayer = 0;
		float n = amount;
		if (safeFor > 0) { if (amount <= lastHit) return false; n = amount - lastHit; lastHit = amount; } else { lastHit = amount; safeFor = 10; }
		if (type.armor > 0 && (source.equals("player") || source.equals("explosion") || source.equals("cactus") || source.equals("lava") || source.equals("in_fire"))) // CombatRules.getDamageAfterAbsorb, no toughness
			n *= 1 - Math.max(type.armor * .2f, Math.min(20, type.armor - n / 2)) / 25;
		health -= n;
		if (health <= 0) die(w, source);
		return true;
	}
	void looting(int level) { looting = level; }
	protected void die(TickWorld w, String source) {
		if (dead) return;
		dead = true; removed = true; MobWorld m = MobWorld.of(w); boolean player = hitByPlayer <= 100;
		m.kills.merge(type.id, 1, Integer::sum); m.deathCauses.merge(source, 1, Integer::sum);
		if (player) { m.playerKills++; m.xp += type.xp; }
		w.event(SimEvent.Type.ENTITY_DIED, blockPos(), type.id + " by " + source + (player ? " (player)" : ""));
		Loot.Ctx c = new Loot.Ctx(w.random(), player ? looting : 0, player, fireTicks > 0, this); type.loot.roll(c);
		for (var e : c.out) { m.countDrop(e.getKey(), e.getValue()); ItemEntity i = w.spawnItem(e.getKey(), e.getValue(), x, y, z, w.random().nextDouble() * .2 - .1, .2, w.random().nextDouble() * .2 - .1); i.pickupDelay = 10; }
	}
	/** Remembers when a player was last near. */
	void near(boolean yes) { idle = yes ? 0 : idle + 1; }

	/** A creeper blows up 1.5 s after a player it may target came within 3 blocks. */
	static final class Creeper extends Mob {
		int swell;
		Creeper(TickWorld w, MobType t, double x, double y, double z) { super(w, t, x, y, z); }
		@Override protected void think(TickWorld w, MobWorld m) {
			Player p = m.nearestPlayer(x, y, z); boolean on = p != null && p.targetable && p.distSq(x, y, z) < (swell > 0 ? 49 : 9);
			swell = on ? swell + 1 : Math.max(0, swell - 1);
			if (swell >= 30) { removed = true; dead = true; Explosions.explode(w, x, y, z, 3, false, this); return; }
			if (swell == 0) super.think(w, m);
		}
	}

	/** Slimes and magma cubes: size 1, 2 or 4; health is the square of the size; a big one falls apart into 2-4 of half its size. They hop at random. */
	static final class Slime extends Mob {
		final int size; private int hop;
		Slime(TickWorld w, MobType t, double x, double y, double z, int size) { super(w, t, x, y, z); this.size = size > 0 ? size : 1 << w.random().nextInt(3); health = this.size * this.size; hop = 10 + w.random().nextInt(20); }
		@Override public double width() { return .52 * size; }
		@Override public double height() { return .52 * size; }
		@Override protected void think(TickWorld w, MobWorld m) {
			if (!onGround || --hop > 0) return;
			hop = 10 + w.random().nextInt(20); double a = w.random().nextDouble() * Math.PI * 2, v = (.2 + .1 * size) * type.speed / .3; vx += Math.cos(a) * v; vz += Math.sin(a) * v; vy = .42; onGround = false;
		}
		@Override protected void die(TickWorld w, String source) {
			super.die(w, source); if (size <= 1) return;
			for (int i = 0, n = 2 + w.random().nextInt(3); i < n; i++) MobWorld.of(w).spawn(new Slime(w, type, x + (i % 2 - .5) * size / 4, y + .5, z + (i / 2 - .5) * size / 4, size / 2), "split");
		}
	}
}
