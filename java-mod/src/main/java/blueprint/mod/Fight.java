package blueprint.mod;

import blueprint.mod.Combat.*;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/**
 * Keeps the character alive while the Printer is ON: sees who is a threat, lets Combat work out how each way of fighting would end, and then does it with the same keys and the same mouse as everything else.
 * One system for mobs and for players. A player is only ever fought back against, and only as long as he goes on. Works only in the player's own place (OwnPlace), asked again every tick.
 */
final class Fight {
	private final Printer printer; private final Printer.Job j; private final Minecraft mc;
	private boolean busy; private Object lastBlow; private float health = -1;
	/** Who hit the character, and when; who is left alone, and until when; who was last in sight, and when. */
	private final Map<Integer, Long> hitBy = new HashMap<>(), leave = new HashMap<>(), seen = new HashMap<>(); private LivingEntity untouchable; private long untouchableAt = -999;
	private double lost; private int swings, crits, shots, flights;

	Fight(Printer printer, Printer.Job j) { this.printer = printer; this.j = j; mc = j.mc; }

	// ---- who is a threat ----
	/** Every tick, also in the middle of a fight. */
	private void watch() {
		var p = mc.player; DamageSource d = p.getLastDamageSource();
		if (d != null && d != lastBlow && d.getEntity() instanceof LivingEntity a && a != p) { hitBy.put(a.getId(), j.age); leave.remove(a.getId()); if (Combat.side(p, a, true) == Side.LEAVE && a.isAlive()) { untouchable = a; untouchableAt = j.age; } } lastBlow = d;
		float now = p.getHealth() + p.getAbsorptionAmount(); if (health >= 0 && now < health) { lost += health - now; if (busy) { JsonObject o = new JsonObject(); o.addProperty("hurt", Math.round((health - now) * 10) / 10.0); if (d != null && d.getEntity() != null) { o.addProperty("by", d.getEntity().getType().toShortString()); o.addProperty("away", Math.round(flat(p, d.getEntity()) * 100) / 100.0); } o.addProperty("ready", Math.round(p.getAttackStrengthScale(.5F) * 100) / 100.0); o.addProperty("ground", p.onGround()); j.chose(o); } } health = now;
		for (Player q : j.level.players()) if (q != p && q.isSwinging() && provoked(q) && q.distanceTo(p) < 5) hitBy.put(q.getId(), j.age); // he goes on trying
	}
	private boolean provoked(LivingEntity e) { return j.age - hitBy.getOrDefault(e.getId(), -999L) < (e instanceof Player ? 40 : 300); }
	private static double flat(Entity a, Entity b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
	/** Everybody who is after the character now, nearest first. Those far off, behind walls, out of reach or not interested are left alone. */
	List<Foe> foes() {
		var p = mc.player; List<Foe> l = new ArrayList<>();
		for (Entity x : j.level.entitiesForRendering()) {
			if (!(x instanceof LivingEntity e) || e == p) continue; double away = e.distanceTo(p); if (away > 24 || Combat.side(p, e, provoked(e)) != Side.FOE || leave.getOrDefault(e.getId(), -1L) > j.age) continue;
			if (p.hasLineOfSight(e)) seen.put(e.getId(), j.age); boolean sees = j.age - seen.getOrDefault(e.getId(), -999L) < 60, hit = provoked(e), angry = e instanceof Mob m && m.isAggressive(); if (!sees && !hit) continue;
			if (away > (hit ? 24 : Combat.shoots(p, e) || angry ? 16 : busy ? 12 : 8)) continue; Foe f = Combat.foe(p, e); if (f.worst() <= 0 && !f.creeper()) continue; l.add(f);
		}
		l.sort(Comparator.comparingDouble(f -> f.e().distanceTo(p))); return l.size() > 8 ? new ArrayList<>(l.subList(0, 8)) : l;
	}

	// ---- the way in and out ----
	/** A look every tick. Not while a chest or the bag is open, in a jump, or up on a pillar of its own: that work is first brought to a safe end. */
	void look() {
		if (j.dead || mc.player == null) return; watch(); if (busy || !BlueprintMod.care.fight() || j.home == null || j.inventory || j.leaping || j.signed > 0 || j.raised > 0 || !mc.player.onGround() || mc.gui.screen() != null || !OwnPlace.yes()) return;
		if (foes().isEmpty() && !hurtByFriend()) return;
		var p = mc.player; busy = true; boolean cared = j.caring, was = j.aiming; j.caring = true; Set<net.minecraft.client.KeyMapping> keys = new LinkedHashSet<>(j.held); int slot = p.getInventory().getSelectedSlot(); ItemStack had = p.getMainHandItem().copy(); float yaw = p.getYRot(), pitch = p.getXRot(), ty = j.toYaw, tp = j.toPitch; String what = printer.doing; Printer.Job.Shot shot = j.shot; BlockPos at = j.feet(); boolean travel = Planner.travel;
		try {
			j.releaseAll(); Planner.travel = true; fight(); j.releaseAll(); if (j.pl == null && !OwnPlace.yes()) throw j.end(OwnPlace.why()); if (j.raised > 0) j.lower();
			if (!j.feet().equals(at) || Math.hypot(at.getX() + .5 - p.getX(), at.getZ() + .5 - p.getZ()) > .4) { j.say("back to work", at.toShortString()); Planner.Flood way = Planner.flood(j.level, j.feet(), at, 32, null, 2, j::breathe); if (way.contains(at)) j.walk(at, way); j.releaseAll(); }
			if (!had.isEmpty() && !ItemStack.isSameItem(p.getInventory().getItem(slot), had)) { int i = bag(s -> ItemStack.isSameItemSameComponents(s, had)); if (i >= 9 && j.openBag("the things for the work")) { j.bagClick(i, slot, ContainerInput.SWAP); j.closeBag(); } }
			if (p.getInventory().getSelectedSlot() != slot) j.click(mc.options.keyHotbarSlots[slot]); if (keys.contains(mc.options.keyShift)) j.hold(mc.options.keyShift); j.turn(yaw, pitch, 40, .1);
		} finally { busy = false; j.caring = cared; Planner.travel = travel; }
		for (var k : keys) if (k != mc.options.keyUse && k != mc.options.keyAttack) j.hold(k); j.toYaw = ty; j.toPitch = tp; j.aiming = was; printer.doing = what; j.shot = shot == null ? null : new Printer.Job.Shot(shot.job(), shot.p(), shot.w(), shot.aim(), j.age, shot.from(), shot.moving());
	}
	private boolean hurtByFriend() { return untouchable != null && untouchable.isAlive() && j.age - untouchableAt < 60 && untouchable.distanceTo(mc.player) < 8; }
	/** Without a blueprint: stay here and answer whoever comes. Ends like every run: Stop key, permission, focus. */
	String guard() {
		for (long n = 0; ; n++) { j.say("guard", "nobody near"); j.tick(); String no = OwnPlace.why(); if (no != null) return "stopped: " + no; if (!BlueprintMod.care.fight()) return "stopped: fighting is switched off"; if (n % 40 == 0) { j.eat(); j.releaseAll(); } }
	}

	// ---- what to do ----
	enum Choice { FIGHT, HOLD, HEAL, RUN }
	private record Decision(Choice what, Plan plan, Outcome expect, BlockPos spot, String why) { }
	private static final double LIMIT = 4; // two hearts are never put at risk on purpose
	private double strength() { return mc.player.getHealth() + mc.player.getAbsorptionAmount(); }
	private int bag(java.util.function.Predicate<ItemStack> ok) { return j.find(ok); }
	private boolean shieldReady() { return mc.player.getOffhandItem().has(DataComponents.BLOCKS_ATTACKS); }
	private boolean shieldThere() { return shieldReady() || !Care.saves(mc.player.getOffhandItem()) && bag(s -> s.has(DataComponents.BLOCKS_ATTACKS) && !Care.worn(s)) >= 0; }
	private JsonArray options; private boolean noTower, noNarrow;

	private Decision decide(List<Foe> foes, Decision now) {
		var p = mc.player; List<Weapon> all = Combat.weapons(p), melee = new ArrayList<>(all); melee.removeIf(Weapon::shoots); Foe near = foes.getFirst(); melee.sort(Comparator.comparingDouble(w -> -Combat.blow(p, w, near.e(), false) / Math.max(w.delay(), 10) * (w.slot() > 8 ? .8 : 1))); if (melee.size() > 3) melee = melee.subList(0, 3);
		Weapon bow = null; for (Weapon w : all) if (w.shoots() && (bow == null || Combat.blow(p, w, near.e(), false) / w.delay() > Combat.blow(p, bow, near.e(), false) / bow.delay())) bow = w;
		double hp = strength(), limit = hp - (Care.saves(p.getOffhandItem()) ? 2 : LIMIT), room = room(near); boolean shield = shieldThere();
		boolean up = !noTower && j.count(Printer.HELPER.asItem()) >= 2 && foes.size() > 1 && foes.stream().noneMatch(f -> f.shots() != null || f.creeper() || f.tall() || f.e() instanceof net.minecraft.world.entity.monster.spider.Spider || f.e() instanceof Player || f.away() < 4) && open(3);
		BlockPos narrow = noNarrow || foes.size() < 2 || j.raised > 0 ? null : narrow(foes);
		List<Plan> plans = new ArrayList<>(); for (Weapon w : melee) {
			if (j.raised > 0) { plans.add(new Plan(Way.TOWER, w, null)); continue; }
			plans.add(new Plan(Way.HIT, w, null)); if (open(2)) plans.add(new Plan(Way.CRIT, w, null)); plans.add(new Plan(Way.SPRINT, w, null)); if (w.sweeps() && foes.size() > 1 && !bystander(near.e())) plans.add(new Plan(Way.SWEEP, w, null)); if (shield) plans.add(new Plan(Way.SHIELD, w, null)); if (narrow != null) plans.add(new Plan(Way.NARROW, w, null)); if (up) plans.add(new Plan(Way.TOWER, w, null));
			if (bow != null && w == melee.getFirst()) plans.add(new Plan(Way.BOW, w, bow));
		}
		Plan best = null, last = null; Outcome out = null, lastOut = null; double top = 1e18, lastTop = 1e18; options = new JsonArray();
		for (Plan q : plans) {
			Outcome o = Combat.run(p, foes, q, room, limit, shield); boolean holds = o.done() && o.first() < 0; JsonObject s = new JsonObject(); s.addProperty("way", q.name()); s.addProperty("weapon", q.weapon().name()); s.addProperty("seconds", o.ticks() / 20.0); s.addProperty("lost", Math.round(o.taken() * 10) / 10.0); s.addProperty("holds", holds); options.add(s);
			double v = o.ticks() + 20 * o.taken(); if (now != null && now.plan != null && now.plan.way() == q.way() && now.plan.weapon().name().equals(q.weapon().name())) v *= .8; // a change costs time as well
			if (holds && v < top) { top = v; best = q; out = o; } double u = (o.done() ? 0 : 1e6) + o.taken() * 20 + o.ticks(); if (u < lastTop) { lastTop = u; last = q; lastOut = o; }
		}
		String count = String.format(Locale.ROOT, "%s, %.0f health", names(foes), hp);
		if (best != null) { boolean hold = best.way() == Way.SHIELD || best.way() == Way.NARROW || best.way() == Way.TOWER; return new Decision(hold ? Choice.HOLD : Choice.FIGHT, best, out, best.way() == Way.NARROW ? narrow : null, String.format(Locale.ROOT, "%s: %s with %s takes %.1f s and costs %.1f health, %.1f to spare", count, best.name(), best.weapon().name(), out.ticks() / 20.0, out.taken(), limit - out.taken())); }
		int heal = healer(); double more = heal < 0 ? 0 : Math.min(Combat.heals(j.bag().get(heal)), 30), cost = lastOut == null ? 99 : lastOut.taken(); boolean could = lastOut != null && lastOut.done() && cost < limit + more; BlockPos away = j.raised > 0 ? null : refuge(foes);
		if (heal >= 0 && (could || hp <= LIMIT * 2)) return new Decision(Choice.HEAL, last, lastOut, away, String.format(Locale.ROOT, "%s: the best way would cost %.1f; first %s for %.0f", count, cost, j.bag().get(heal).getHoverName().getString(), more));
		if (away != null) return new Decision(Choice.RUN, last, lastOut, away, String.format(Locale.ROOT, "%s: the best way would cost %.1f%s; to %s", count, cost, lastOut != null && !lastOut.done() ? " and not win" : "", away.toShortString()));
		return new Decision(Choice.FIGHT, last, lastOut, null, count + ": no way out and nothing better, so it defends itself");
	}
	private static String names(List<Foe> l) { Map<String, Integer> m = new TreeMap<>(); l.forEach(f -> m.merge(f.name(), 1, Integer::sum)); List<String> s = new ArrayList<>(); m.forEach((k, n) -> s.add(n + " " + k)); return String.join(", ", s); }
	/** The smallest thing that brings enough, else the strongest. */
	private int healer() {
		double need = mc.player.getMaxHealth() - mc.player.getHealth(), b = 0; int best = -1; var l = j.bag(); if (need < 4) return -1;
		for (int i = 0; i < l.size(); i++) { double v = Combat.heals(l.get(i)); if (v <= 0) continue; boolean enough = v >= need, had = b >= need; if (best < 0 || enough && (!had || v < b) || !enough && !had && v > b) { best = i; b = v; } } return best;
	}
	/** Head room over the character. */
	private boolean open(int n) { BlockPos c = j.feet(); for (int i = 2; i <= n; i++) if (!j.level.getBlockState(c.above(i)).getCollisionShape(j.level, c.above(i)).isEmpty()) return false; return true; }
	/** Floor free to step back on, away from him. */
	private double room(Foe f) { double x = mc.player.getX() - f.e().getX(), z = mc.player.getZ() - f.e().getZ(), d = Math.max(.01, Math.hypot(x, z)); BlockPos c = j.feet(); int n = 0; for (; n < 8; n++) { BlockPos q = BlockPos.containing(mc.player.getX() + x / d * (n + 1), c.getY(), mc.player.getZ() + z / d * (n + 1)); BlockPos g = near(c, q); if (g == null) break; c = g; } return n; }
	/** The cell the feet come to from c when going to the column of q right beside it; diagonals only past free corners. */
	private BlockPos near(BlockPos c, BlockPos q) {
		int dx = Integer.signum(q.getX() - c.getX()), dz = Integer.signum(q.getZ() - c.getZ()); if (dx == 0 && dz == 0) return c; if (dx == 0 || dz == 0) return Planner.step(j.level, c, c.offset(dx, 0, dz), null, 1);
		BlockPos a = Planner.step(j.level, c, c.offset(dx, 0, 0), null, 1), b = Planner.step(j.level, c, c.offset(0, 0, dz), null, 1); if (a == null || b == null || a.getY() != c.getY() || b.getY() != c.getY()) return null; return Planner.step(j.level, a, a.offset(0, 0, dz), null, 1);
	}
	/** Close by: a spot with one way in, so that only one can come at a time. */
	private BlockPos narrow(List<Foe> foes) {
		Planner.Flood f = Planner.flood(j.level, j.feet(), j.feet(), 7, null, 1, j::breathe); BlockPos best = null; int cost = 10;
		for (BlockPos c : f.prev.keySet()) { int n = f.cost.get(c), ways = 0; if (n >= cost) continue; for (int x = -1; x < 2; x++) for (int z = -1; z < 2; z++) if ((x != 0 || z != 0) && near(c, c.offset(x, 0, z)) != null) ways++; if (ways != 1) continue; double t = n / .28 + 5; boolean first = true; for (Foe k : foes) first &= Math.hypot(k.e().getX() - c.getX() - .5, k.e().getZ() - c.getZ() - .5) / Math.max(.05, k.pace()) > t; if (first) { best = c; cost = n; } }
		return best;
	}
	/** Where everybody else arrives later and which lies furthest from them; out of sight of those who shoot counts extra. Null: nowhere better than here. */
	private BlockPos refuge(List<Foe> foes) {
		Planner.Flood f = Planner.flood(j.level, j.feet(), j.feet(), 26, null, 2, j::breathe); BlockPos best = null; double top = 3 + foes.getFirst().away(); List<Vec3> eyes = foes.stream().filter(k -> k.shots() != null).limit(3).map(k -> k.e().getEyePosition()).toList(); int n = 0;
		for (BlockPos c : f.prev.keySet()) {
			int cost = f.cost.get(c); if (cost < 4 || ((c.getX() ^ c.getZ()) & 1) != 0) continue; double t = cost / .26, v = 99; for (Foe k : foes) { double d = Math.hypot(k.e().getX() - c.getX() - .5, k.e().getZ() - c.getZ() - .5); v = d / Math.max(.02, k.pace()) < t * .8 ? -99 : Math.min(v, d - Math.min(t * k.pace() * .6, 12)); } if (v < top - 8) continue;
			if (!eyes.isEmpty()) { if ((++n & 31) == 0) j.breathe(); boolean hid = true; Vec3 at = new Vec3(c.getX() + .5, c.getY() + 1.4, c.getZ() + .5); for (Vec3 e : eyes) hid &= j.level.clip(new ClipContext(e, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.BLOCK; if (hid) v += 8; }
			if (v > top) { top = v; best = c; }
		}
		return best;
	}

	// ---- the fight ----
	private static final double SAFE = 14; private long stuckAt, swungAt;
	private void fight() {
		long from = j.age, next = 0; int calm = 0, runs = 0; lost = 0; swings = crits = shots = 0; noTower = noNarrow = false; Decision d = null, first = null; String who = ""; Set<Integer> ids = Set.of(); Set<LivingEntity> met = new LinkedHashSet<>(); List<String> did = new ArrayList<>(); stuckAt = swungAt = j.age;
		for (;;) {
			if (!OwnPlace.yes() || !BlueprintMod.care.fight()) break; List<Foe> foes = foes();
			if (foes.isEmpty() && hurtByFriend()) { j.say("run", "hurt by " + untouchable.getName().getString() + ", which is never hit back"); BlockPos go = refuge(List.of(Combat.foe(mc.player, untouchable))); untouchable = null; if (go != null) follow(go, List.of(), 200); continue; }
			if (foes.isEmpty()) { if (++calm > 12) break; drop(); j.halt(); j.tick(); continue; } calm = 0; foes.forEach(f -> met.add(f.e()));
			Set<Integer> is = new HashSet<>(); foes.forEach(f -> is.add(f.e().getId()));
			if (d == null || j.age >= next || !is.equals(ids)) {
				Decision was = d; d = decide(foes, d); ids = is; next = j.age + 30; if (first == null) { first = d; who = names(foes); } String s = d.what.name().toLowerCase(Locale.ROOT) + (d.plan == null || d.what == Choice.RUN || d.what == Choice.HEAL ? "" : " " + d.plan.name());
				if (was == null || was.what != d.what || d.plan != null && (was.plan == null || was.plan.way() != d.plan.way() || !was.plan.weapon().name().equals(d.plan.weapon().name()))) { if (did.isEmpty() || !did.getLast().equals(s)) did.add(s); drop(); j.say(d.what.name().toLowerCase(Locale.ROOT), d.why); JsonObject o = new JsonObject(); o.addProperty("decision", s); o.addProperty("why", d.why); o.add("options", options); j.chose(o); }
			}
			if (d.what == Choice.HEAL) { heal(foes, d.spot); d = null; continue; }
			if (d.what == Choice.RUN) {
				runs++; flights++; boolean there = follow(d.spot, foes, 120); d = null; if (!there && runs > 12) leaveAll(foes); if (foes().stream().anyMatch(f -> f.e().distanceTo(mc.player) < SAFE)) continue;
				rested(who); if (runs > 4 || flights > 8) { report(from, first, who, met, did, "ran away"); throw j.end("ran away from " + who + ": too strong for what the character carries"); } continue;
			}
			if (d.plan == null) { j.tick(); continue; }
			if (d.plan.way() == Way.TOWER && j.raised == 0) { String why = d.why; if (!j.raise(2)) { noTower = true; d = null; if (j.raised > 0) j.lower(); continue; } j.say("hold", why); d = null; continue; }
			if (d.plan.way() == Way.NARROW && !j.feet().equals(d.spot) && d.spot != null) { if (!follow(d.spot, List.of(), 100) || !j.feet().equals(d.spot)) { noNarrow = true; d = null; } continue; }
			beat(d.plan, foes); if (j.age - swungAt > 400 || j.age - stuckAt > 100) { leaveAll(foes); stuckAt = swungAt = j.age; }
		}
		drop(); j.halt(); report(from, first, who, met, did, "over");
	}
	/** Nobody gets at anybody: back to work, unless one of them hits again. */
	private void leaveAll(List<Foe> foes) { for (Foe f : foes) { leave.put(f.e().getId(), j.age + 1200); hitBy.remove(f.e().getId()); } j.say("leave", names(foes) + ": out of reach, left alone for a minute"); }
	private void report(long from, Decision first, String who, Set<LivingEntity> met, List<String> did, String end) {
		if (first == null) return; JsonObject o = new JsonObject(); int dead = 0; for (LivingEntity e : met) if (e.isDeadOrDying()) dead++; o.addProperty("fought", who); o.addProperty("end", end); o.addProperty("met", met.size()); o.addProperty("killed", dead); o.addProperty("decisions", String.join(", ", did)); o.addProperty("seconds", (j.age - from) / 20.0); o.addProperty("lost", Math.round(lost * 10) / 10.0); o.addProperty("health", strength());
		if (first.expect != null) { o.addProperty("expected_seconds", first.expect.ticks() / 20.0); o.addProperty("expected_lost", Math.round(first.expect.taken() * 10) / 10.0); } o.addProperty("swings", swings); o.addProperty("crits", crits); o.addProperty("shots", shots); j.chose(o); printer.fights.add(o); BlueprintMod.LOG.info("fight: {}", o);
	}

	// ---- hands ----
	/** Lets go of bow and shield without shooting. */
	private void drop() { if (!j.held.contains(mc.options.keyUse)) return; if (mc.player.getUseItem().getItem() instanceof BowItem) { int s = mc.player.getInventory().getSelectedSlot(); j.click(mc.options.keyHotbarSlots[s == 8 ? 7 : s + 1]); } j.release(mc.options.keyUse); }
	/** That thing into the hand: a number key, or the open bag when it lies further down. Below 0: an empty hand. */
	private boolean hand(int slot) {
		var inv = mc.player.getInventory(); for (int i = 0; slot < 0 && i < 9; i++) if (inv.getItem(i).isEmpty()) slot = i; if (slot < 0) return false;
		if (slot > 8) { int to = inv.getSelectedSlot(); if (!j.openBag("a weapon or a remedy")) return false; j.bagClick(slot, to, ContainerInput.SWAP); j.closeBag(); slot = to; }
		if (inv.getSelectedSlot() != slot) j.click(mc.options.keyHotbarSlots[slot]); return true;
	}
	/** By kind, not by state: every blow wears the weapon a little. */
	private static boolean same(ItemStack a, Weapon w) { return ItemStack.isSameItem(a, w.stack()) && a.getEnchantments().equals(w.stack().getEnchantments()); }
	private boolean weapon(Weapon w) { ItemStack now = mc.player.getMainHandItem(); if (w.slot() < 0 ? now.isEmpty() : same(now, w)) return true; int i = w.slot() < 0 ? -1 : bag(s -> same(s, w)); return (w.slot() < 0 || i >= 0) && hand(i); }
	private void shieldOn() { if (shieldReady()) return; int i = bag(s -> s.has(DataComponents.BLOCKS_ATTACKS) && !Care.worn(s)); if (i >= 0 && j.openBag("the shield into the other hand")) { j.bagClick(Printer.Job.place(i), 40, ContainerInput.SWAP); j.closeBag(); } }
	private void heal(List<Foe> foes, BlockPos away) {
		Foe k = foes.getFirst(); if (away != null && j.raised == 0 && k.pace() < .26 && k.away() - k.reach() < (k.shots() == null ? 36 * k.pace() : 99)) follow(away, foes, 100); int i = healer(); if (i >= 0) use(i);
	}
	/** Eats or drinks it, stepping back from whoever is near. */
	private void use(int i) {
		ItemStack s = j.bag().get(i); Item it = s.getItem(); double hp = strength(); if (!hand(i)) return; j.say("heal", mc.player.getMainHandItem().getHoverName().getString()); int at = mc.player.getInventory().getSelectedSlot(), had = mc.player.getMainHandItem().getCount(); j.look(mc.player.getYRot(), -20);
		j.hold(mc.options.keyUse); for (int n = 0; n < 50; n++) { if (!OwnPlace.yes()) break; var l = foes(); if (!l.isEmpty() && l.getFirst().away() < 8 && j.raised == 0) { Foe f = l.getFirst(); go(mc.player.getX() - f.e().getX(), mc.player.getZ() - f.e().getZ(), false); } else j.halt(); j.tick(); ItemStack now = mc.player.getInventory().getItem(at); if (!now.is(it) || now.getCount() < had) break; }
		j.release(mc.options.keyUse); j.halt(); printer.eaten++; BlueprintMod.LOG.info("fight: {} at {} health, now {}", it, hp, strength());
	}
	/** Got away: eat and wait until the character is fit again, or until they come. */
	private void rested(String who) {
		var p = mc.player; long until = j.age + 900;
		while (p.getHealth() < Math.min(p.getMaxHealth(), 18) && j.age < until && OwnPlace.yes()) {
			j.say("rest", "got away from " + who); if (foes().stream().anyMatch(f -> f.e().distanceTo(p) < SAFE)) return; var f = p.getFoodData(); ItemStack s = f.getFoodLevel() < 18 ? Care.food(j.bag(), f.getFoodLevel(), f.getSaturationLevel(), j::needed) : null; int i = p.getHealth() < 10 ? healer() : -1;
			if (i >= 0) use(i); else if (s != null) { j.bite(s.getItem()); j.release(mc.options.keyShift); } else if (f.getFoodLevel() < 18) return; j.tick();
		}
	}

	// ---- feet ----
	/** Goes that way as long as the floor goes on; otherwise as close to it as the floor allows. False: nowhere. */
	private boolean go(double x, double z, boolean run) {
		double d = Math.hypot(x, z); if (d < .01) { j.halt(); return false; } x /= d; z /= d; var p = mc.player; BlockPos c = j.feet(); double ahead = run ? 1.1 : .75;
		for (int a : new int[]{0, 35, -35, 70, -70, 100, -100}) {
			double s = Math.sin(Math.toRadians(a)), k = Math.cos(Math.toRadians(a)), ux = x * k - z * s, uz = x * s + z * k; BlockPos g = near(c, BlockPos.containing(p.getX() + ux * ahead, c.getY(), p.getZ() + uz * ahead)); if (g == null) continue;
			j.steer(ux, uz, run); j.set(mc.options.keyJump, g.getY() > c.getY() && p.onGround()); return true;
		}
		j.halt(); return false;
	}
	/** Runs there along the floor. Looks again at who is where every few ticks and stops when somebody stands in the way. */
	private boolean follow(BlockPos to, List<Foe> foes, int max) {
		drop(); Planner.Flood f = Planner.flood(j.level, j.feet(), j.feet(), 28, null, 2, j::breathe); List<BlockPos> path = f.path(to); if (path == null) return false; var p = mc.player; int at = 0;
		for (int n = 0; n < max && at < path.size(); n++) {
			while (at + 1 < path.size() && j.straight(path.get(at + 1), f)) at++;
			BlockPos c = path.get(at); double dx = c.getX() + .5 - p.getX(), dz = c.getZ() + .5 - p.getZ(), d = Math.hypot(dx, dz); if (d < (at == path.size() - 1 ? .25 : .45) && Math.abs(p.getY() - Planner.floorY(j.level, c)) < .6) { at++; continue; }
			if (!OwnPlace.yes()) return false; j.look(Printer.Job.yaw(dx, dz), 10); j.steer(dx, dz, d > .8 && p.getFoodData().getFoodLevel() > 6); j.set(mc.options.keyJump, c.getY() > p.getY() + .5 && d < 1.6); j.tick();
			if (!foes.isEmpty() && n % 10 == 9) for (Foe k : foes()) { double ex = k.e().getX() - p.getX(), ez = k.e().getZ() - p.getZ(), e = Math.hypot(ex, ez); if (e < 4 && (ex * dx + ez * dz) / Math.max(e * d, .01) > .7) { j.halt(); return false; } }
		}
		j.halt(); return at >= path.size();
	}

	// ---- one tick of it ----
	/** Somebody who must not be hit stands close enough to him to be caught by a sweep. */
	private boolean bystander(LivingEntity foe) { AABB b = foe.getBoundingBox().inflate(1.6, .6, 1.6); for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != foe && e != mc.player && e.isAlive() && e.getBoundingBox().intersects(b) && Combat.side(mc.player, e, provoked(e)) != Side.FOE) return true; return false; }
	/** The crosshair is on him, and nobody else is close to the line. */
	private boolean lined(LivingEntity foe) {
		var p = mc.player; if (!(p.raycastHitResult(1, p) instanceof EntityHitResult h) || h.getEntity() != foe) return false; Vec3 a = p.getEyePosition(), b = h.getLocation();
		for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != foe && e != p && Combat.side(p, e, provoked(e)) != Side.FOE && (e.getBoundingBox().inflate(.3).contains(a) || e.getBoundingBox().inflate(.3).clip(a, b).isPresent())) return false; return true;
	}
	private static Vec3 aim(Vec3 eye, AABB b) { return new Vec3(b.getCenter().x, Math.clamp(eye.y - .2, b.minY + b.getYsize() * .25, b.maxY - b.getYsize() * .12), b.getCenter().z); }
	private int side = 1; private long turnedAt, jumpedAt = -99;
	private void beat(Plan plan, List<Foe> foes) {
		var p = mc.player; var o = mc.options; Foe k = foes.getFirst(); double best = 1e9; for (Foe f : foes) { double v = f.e().distanceTo(p) - (f.e() instanceof Creeper c && c.getSwellDir() > 0 ? 2 : 0) + f.health() * .03; if (v < best) { best = v; k = f; } }
		LivingEntity e = k.e(); Vec3 eye = p.getEyePosition(), to = aim(eye, e.getBoundingBox()).add(e.getX() - e.xOld, 0, e.getZ() - e.zOld).subtract(eye); double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ(), d = Math.max(.01, Math.hypot(dx, dz)), ux = dx / d, uz = dz / d; boolean flying = Math.abs(e.getY() - p.getY()) > 2.2 && !e.onGround(), still = plan.way() == Way.TOWER || plan.way() == Way.NARROW;
		Creeper c = e instanceof Creeper x ? x : null; boolean lit = c != null && (c.getSwellDir() > 0 || c.getSwelling(1) > .05);
		if (plan.bow() != null && d > 5.5 && !lit && shoot(plan.bow(), k)) return;
		Weapon w = plan.weapon(); if (e.isBlocking() && w.breaksShield() == 0) for (Weapon a : Combat.weapons(p)) if (a.breaksShield() > 0 && a.slot() >= 0 && a.slot() < 9) { w = a; break; } // an axe opens a shield
		if (!(w.slot() < 0 ? p.getMainHandItem().isEmpty() : same(p.getMainHandItem(), w))) { drop(); j.halt(); if (!weapon(w)) { j.tick(); return; } }
		if (plan.way() == Way.SHIELD) shieldOn(); boolean shield = shieldReady() && (plan.way() == Way.SHIELD || lit);
		double scale = p.getAttackStrengthScale(.5F), left = (1 - scale) * w.delay(); boolean by = w.sweeps() && bystander(e), crit = plan.way() == Way.CRIT, ready = scale >= 1 || by && scale > .75; // a blow that is not quite full does not sweep
		// a burning fuse: one blow if that ends it, behind the shield if there is one, or out of its range
		if (lit && !(ready && d < 3.3 && Combat.blow(p, w, e, false) >= k.health())) {
			if (shield) { j.look(Printer.Job.yaw(to.x, to.z), Printer.Job.pitch(to)); j.halt(); j.hold(o.keyUse); j.say("hold", "shield against the blast"); stuckAt = j.age; j.tick(); return; }
			if (d < 7.5) { drop(); j.say("step back", "its fuse burns"); j.look(Printer.Job.yaw(-ux, -uz), 10); stuckAt = j.age; if (go(-ux, -uz, true)) { j.tick(); return; } }
		}
		j.look(Printer.Job.yaw(to.x, to.z), Printer.Job.pitch(to)); boolean lined = lined(e), soon = left <= 4;
		if (shield) j.set(o.keyUse, !soon && d < 5 || k.shots() != null && d > 4 && e.isUsingItem()); // up between the blows
		// feet
		boolean falling = !p.onGround() && p.fallDistance > 0 && !p.isInWater() && !p.onClimbable(); double keep = c != null ? ready ? 3.05 : 3.8 : Math.clamp(k.reach() + .8, 2.1, 2.7), stop = c != null ? 3.15 : 2.6;
		if (still || flying) j.halt();
		else if (p.isSprinting() && crit && d < 4) j.halt(); // a run lasts until the forward key is up, and there is no critical hit in a run
		else if (ready || soon && c == null) { if (d > stop) { double s = k.shots() != null && d > 4.5 ? strafe() : 0; go(ux - uz * s, uz + ux * s, d > 4.5 || plan.way() == Way.SPRINT); } else if (d < keep - .6 && !crit || c != null && d < keep) go(-ux, -uz, false); else j.halt(); }
		else if (d < keep) { if (!go(-ux, -uz, false)) go(-uz * side, ux * side, false); }
		else if (d > keep + .8) { double s = k.shots() != null ? strafe() : 0; go(ux - uz * s, uz + ux * s, d > 5); }
		else if (k.shots() != null) go(-uz * side, ux * side, false);
		else j.halt();
		if (d < 4 || p.getDeltaMovement().horizontalDistance() > .03 || flying || still || shield) stuckAt = j.age;
		// the blow
		boolean leap = crit && c == null && open(2) && !p.isInWater(); if (leap && p.onGround() && left <= 6 && d < 3.7) { j.hold(o.keyJump); jumpedAt = j.age; } else if (!p.onGround()) j.release(o.keyJump);
		boolean now = ready && lined && !p.isUsingItem() && mc.gui.screen() == null; if (now && leap) now = falling && !p.isSprinting() || p.onGround() && j.age - jumpedAt > 14; if (now && by && p.onGround() && scale > .9) now = p.isSprinting();
		if (now && OwnPlace.yes()) { j.press(o.keyAttack); swings++; if (falling && !p.isSprinting()) crits++; swungAt = stuckAt = j.age; j.tick(); j.release(o.keyAttack); }
		else if (by && p.onGround() && scale > .9 && lined) { j.hold(o.keyJump); j.tick(); } // too late for a blow without a sweep: hit from the air, which does not sweep either
		else j.tick();
	}
	/** Sideways while coming nearer, changing sides now and then: what is shot at where the character is now misses. */
	private double strafe() { if (j.age - turnedAt > 24) { turnedAt = j.age; side = -side; } return side * .8; }

	// ---- bow and crossbow ----
	/** One tick of drawing and aiming. False: no shot from here. */
	private boolean shoot(Weapon w, Foe k) {
		var p = mc.player; boolean bow = w.stack().getItem() instanceof BowItem; double v = bow ? 3 : 3.15; if (!p.hasLineOfSight(k.e()) || p.getProjectile(w.stack()).isEmpty() && !CrossbowItem.isCharged(w.stack())) { drop(); return false; }
		if (!p.getMainHandItem().is(w.stack().getItem())) { drop(); j.halt(); if (!hand(bag(s -> s.is(w.stack().getItem())))) return false; } float[] aim = lead(k.e(), v); if (aim == null) { drop(); return false; }
		j.look(aim[0], aim[1]); j.halt(); stuckAt = j.age; ItemStack s = p.getMainHandItem(); boolean sure = j.off() < 1 && clear(k.e(), v);
		if (bow ? p.isUsingItem() && p.getTicksUsingItem() >= 21 && sure : p.isUsingItem() && p.getTicksUsingItem() > w.delay() + 1) { j.release(mc.options.keyUse); if (bow) { shots++; swungAt = j.age; } j.tick(); return true; }
		if (!bow && CrossbowItem.isCharged(s)) { j.release(mc.options.keyUse); if (sure) { j.click(mc.options.keyUse); shots++; swungAt = j.age; } else j.tick(); return true; }
		if (!p.isUsingItem()) j.release(mc.options.keyUse); j.hold(mc.options.keyUse); j.tick(); return true;
	}
	/** The way the game moves an arrow: step, then 1 % less, then .05 down. Height and ticks after that distance. */
	private static double[] flight(double v, double pitch, double far) { double x = 0, y = 0, vx = v * Math.cos(pitch), vy = v * Math.sin(pitch); for (int t = 1; t < 60; t++) { if (x + vx >= far) { double q = (far - x) / vx; return new double[]{y + vy * q, t - 1 + q}; } x += vx; y += vy; vx *= .99; vy = vy * .99 - .05; } return null; }
	/** Yaw and pitch that meet him where he will be when the arrow is there. */
	private float[] lead(LivingEntity e, double v) {
		Vec3 eye = mc.player.getEyePosition().add(0, -.1, 0), mid = e.getBoundingBox().getCenter().add(0, e.getBbHeight() * .15, 0); double mx = e.getX() - e.xOld, mz = e.getZ() - e.zOld, t = 0, a = 0, dx = 0, dz = 0;
		for (int n = 0; n < 4; n++) { dx = mid.x + mx * (t + 3) - eye.x; dz = mid.z + mz * (t + 3) - eye.z; double far = Math.hypot(dx, dz), dy = mid.y - eye.y; a = Math.atan2(dy, far); for (int i = 0; i < 8; i++) { double[] f = flight(v, a, far); if (f == null) return null; a += Math.atan2(dy - f[0], far); t = f[1]; } }
		return new float[]{(float) Printer.Job.yaw(dx, dz), (float) -Math.toDegrees(a)};
	}
	/** Follows the arrow before it is shot: no block in the way, and nobody within a block and a half of its line who must not be hit. */
	private boolean clear(LivingEntity foe, double v) {
		var p = mc.player; Vec3 at = p.getEyePosition().add(0, -.1, 0), m = Vec3.directionFromRotation(p.getXRot(), p.getYRot()).scale(v); double way = 0, far = flat(p, foe), end = far + 8; List<AABB> no = new ArrayList<>(); for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != p && e != foe && Combat.side(p, e, provoked(e)) != Side.FOE) no.add(e.getBoundingBox().inflate(1.5));
		for (int t = 0; t < 40 && way < end; t++) { Vec3 n = at.add(m); for (AABB b : no) if (b.clip(at, n).isPresent() || b.contains(at)) return false; way += Math.hypot(m.x, m.z); if (j.level.clip(new ClipContext(at, n, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.BLOCK) return way > far; at = n; m = m.scale(.99).add(0, -.05, 0); }
		return true;
	}
}
