package blueprint.mod;

import blueprint.mod.Combat.*;
import blueprint.mod.Danger.Arm;
import blueprint.mod.Danger.Result;
import blueprint.mod.Danger.Scene;
import blueprint.mod.core.run.Events;
import blueprint.mod.core.run.Hazards;
import blueprint.mod.core.run.Inputs;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/**
 * Keeps the character alive while the Printer is ON: sees who is a threat, lets Danger play forward how each choice would end, and then does the one with the least danger with the same keys and the same mouse as everything else.
 * Only mobs: a player is never a target, also not after he hits. Works wherever the Printer is allowed.
 */
final class Fight {
	private final Printer printer; private final Printer.Job j; private final Minecraft mc;
	private boolean busy; private Object lastBlow; private float health = -1;
	/** Who hit the character, and when; who is left alone, and until when; who was last in sight, and when. */
	private final Map<Integer, Long> hitBy = new HashMap<>(), leave = new HashMap<>(), seen = new HashMap<>(); private LivingEntity untouchable; private long untouchableAt = -999;
	private double lost; private int swings, crits, shots, flights;
	/** The danger meter and its reason, see Danger. Kept up to date while the Printer is ON. */
	volatile int meter; volatile String meterWhy = "";
	private static final class Memory { static final Danger.Learned L = new Danger.Learned(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("blueprint-danger.json")); } // read when first needed
	/** What really happened in this fight, per mob: seconds close, hits, shots, shots that hit. And the shots already counted. */
	private final Map<String, double[]> felt = new TreeMap<>(); private final Set<Integer> flown = new HashSet<>(); private double open = 1; private Scene scene;

	Fight(Printer printer, Printer.Job j) { this.printer = printer; this.j = j; mc = j.mc; }

	// ---- who is a threat ----
	/** Every tick, also in the middle of a fight. */
	private void watch() {
		var p = mc.player; DamageSource d = p.getLastDamageSource();
		if (d != null && d != lastBlow && d.getEntity() instanceof Mob a) { hitBy.put(a.getId(), j.age); leave.remove(a.getId()); if (Combat.side(p, a, true) == Side.LEAVE && a.isAlive()) { untouchable = a; untouchableAt = j.age; } else if (busy) felt(a)[d.isDirect() || a instanceof Creeper ? 1 : 3]++; } lastBlow = d; if (busy) measure();
		float now = p.getHealth() + p.getAbsorptionAmount(); if (health >= 0 && now < health) { lost += health - now; if (busy) { JsonObject o = new JsonObject(); o.addProperty("hurt", Math.round((health - now) * 10) / 10.0); if (d != null && d.getEntity() != null) { o.addProperty("by", d.getEntity().getType().toShortString()); o.addProperty("away", Math.round(flat(p, d.getEntity()) * 100) / 100.0); } o.addProperty("ready", Math.round(p.getAttackStrengthScale(.5F) * 100) / 100.0); o.addProperty("ground", p.onGround()); j.chose(o); } } health = now;
	}
	private double[] felt(Entity e) { return felt.computeIfAbsent(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(), k -> new double[4]); }
	/** Counts how long everybody is close and what they shoot. */
	private void measure() {
		var p = mc.player; for (Entity x : j.level.entitiesForRendering()) {
			if (x instanceof Projectile q) { if (q.getOwner() instanceof Mob m && q.distanceTo(p) < 24 && flown.add(q.getId())) felt(m)[2] += shieldReady() && j.held.contains(mc.options.keyUse) ? .4 : 1; }
			else if (x instanceof Mob m && m.isAlive() && j.raised == 0 && flat(p, m) < 3.2 && Math.abs(m.getY() - p.getY()) < 2 && Combat.side(p, m, provoked(m)) == Side.FOE) felt(m)[0] += .05 * open;
		}
	}
	private boolean provoked(LivingEntity e) { return j.age - hitBy.getOrDefault(e.getId(), -999L) < 300; }
	private static double flat(Entity a, Entity b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
	/** Everybody who is after the character now, nearest first. Those far off, behind walls, out of reach or not interested are left alone. */
	List<Foe> foes() {
		var p = mc.player; List<Foe> l = new ArrayList<>();
		for (Entity x : j.level.entitiesForRendering()) {
			if (!(x instanceof LivingEntity e) || e == p) continue; double away = e.distanceTo(p); if (away > 24 || Combat.side(p, e, provoked(e)) != Side.FOE || leave.getOrDefault(e.getId(), -1L) > j.age) continue;
			if (away > 5 && p.isInWater() && !p.onGround()) continue; // swimming: only whoever is at arm's length is answered, away from the others it swims on
			if (p.hasLineOfSight(e)) seen.put(e.getId(), j.age); boolean sees = j.age - seen.getOrDefault(e.getId(), -999L) < 60, hit = provoked(e), angry = e instanceof Mob m && m.isAggressive(); if (!sees && !hit) continue;
			if (away > (hit ? 24 : Combat.shoots(p, e) || angry ? 16 : busy ? 12 : 8)) continue; Foe f = Combat.foe(p, e); if (f.worst() <= 0 && !f.creeper()) continue; l.add(f);
		}
		l.sort(Comparator.comparingDouble(f -> f.e().distanceTo(p))); return l.size() > 8 ? new ArrayList<>(l.subList(0, 8)) : l;
	}

	/** In a fight now, or on the way back from it. */
	boolean busy() { return busy; }
	/** How often work was interrupted by a fight: whoever sees it change checks his work again before he goes on. */
	int times;
	/** Somebody is after the character and near. */
	boolean close() { return busy || j.age - lastFoe < 20; }
	/** The same, but it is the character who began: an animal for food is no danger. */
	private boolean hunting;
	/** Animals it could not get to in this run. */
	private final Map<Integer, Long> unreached = new HashMap<>();
	boolean attacked() { return !hunting && close(); }
	/** Mobs that would come after the character, as far as it sees them or was hit by them: for choosing a way. Also asked with fighting switched off; nothing is pressed for it. */
	List<Hazards.Threat> threats() {
		var p = mc.player; List<Hazards.Threat> l = new ArrayList<>();
		for (Entity x : j.level.entitiesForRendering()) {
			if (!(x instanceof LivingEntity e) || e == p || e.distanceTo(p) > 40 || Combat.side(p, e, provoked(e)) != Side.FOE) continue;
			if (p.hasLineOfSight(e)) seen.put(e.getId(), j.age); if (j.age - seen.getOrDefault(e.getId(), -999L) > 200 && !provoked(e)) continue;
			Foe f = Combat.foe(p, e); double harm = f.creeper() ? Combat.blast(p, (Creeper) e, 2.2) : f.worst(); if (harm <= 0) continue; Shots s = f.shots();
			l.add(new Hazards.Threat(f.name(), e.getX(), e.getY(), e.getZ(), f.creeper() ? 4 : s == null ? f.reach() + 1 : Math.min(s.range(), 16), s == null ? 16 : 20, f.pace(), harm, s == null ? Math.max(20, f.every()) : s.every()));
		}
		return l;
	}

	// ---- the way in and out ----
	/** A look every tick. Not while a chest or the bag is open, in a jump, or up on a pillar of its own: that work is first brought to a safe end. */
	void look() {
		if (j.dead || mc.player == null) return; if (!busy && !BlueprintMod.care.fighting()) { health = -1; meter = 0; meterWhy = "fighting is switched off"; return; } // switched off: nothing is looked at, nothing is worked out
		printer.fightLooks++; watch(); if (!busy && j.age % 20 == 0) idle(); if (busy || !BlueprintMod.care.fighting() || j.miner.perils.acting() || j.home == null || j.inventory || j.leaping || j.signed > 0 || j.raised > 0 || !mc.player.onGround() && !mc.player.isInWater() || mc.gui.screen() != null) return;
		List<Foe> all = foes(); if (all.isEmpty() && !hurtByFriend()) return; times++; if (!all.isEmpty()) Mind.events.fire(Events.Type.THREAT, j.age, all.getFirst().name(), Recall.at(all.getFirst().e().blockPosition()), all.size());
		var p = mc.player; busy = true; Inputs.Claim before = j.take("fight", Inputs.FIGHT); boolean cared = j.caring, was = j.aiming; j.caring = true; Set<net.minecraft.client.KeyMapping> keys = new LinkedHashSet<>(j.held); int slot = p.getInventory().getSelectedSlot(); ItemStack had = p.getMainHandItem().copy(); float yaw = p.getYRot(), pitch = p.getXRot(), ty = j.toYaw, tp = j.toPitch; String what = printer.doing; Printer.Job.Shot shot = j.shot; BlockPos at = j.feet(); boolean travel = Planner.travel; Mind.Run timed = Mind.begin("fight", all.isEmpty() ? "" : all.getFirst().name(), j.age);
		try {
			j.releaseAll(); j.letGo = -1; Planner.travel = true; boolean away = false;
			for (int n = 0; n < 12; n++) { // they may wait on the way back: then it decides again instead of walking through them
				fight(); away |= ran; j.releaseAll(); if (j.raised > 0) j.lower(); if (j.pl == null && away) break; // without a blueprint it stays where it got to
				if (back(at)) break; j.say("back to work", at.toShortString()); boolean there = follow(at, Planner.flood(j.level, j.feet(), at, (int) Math.max(28, flat(at) + 8), null, 2, j::breathe), List.of(), 400, true); j.releaseAll(); if (!foes().isEmpty()) continue;
				if (!there && !back(at)) { Planner.Flood way = Planner.flood(j.level, j.feet(), at, 32, null, 2, j::breathe); if (way.contains(at)) j.walk(at, way); j.releaseAll(); } break;
			}
			if (j.pl == null && away && !j.gather.busy && !j.miner.on) j.home = j.feet(); // who gathers or mines still wants to get back to the chests
			if (!had.isEmpty() && !ItemStack.isSameItem(p.getInventory().getItem(slot), had)) { int i = bag(s -> ItemStack.isSameItemSameComponents(s, had)); if (i >= 9 && j.openBag("the things for the work")) { j.bagClick(i, slot, ContainerInput.SWAP); j.closeBag(); } }
			if (p.getInventory().getSelectedSlot() != slot) j.click(mc.options.keyHotbarSlots[slot]); if (keys.contains(mc.options.keyShift)) j.hold(mc.options.keyShift); j.turn(yaw, pitch, 40, .1); timed.end(!away, Math.max(1, all.size()), 0, j.age);
		} finally { busy = false; j.done(before); j.caring = cared; Planner.travel = travel; }
		for (var k : keys) if (k != mc.options.keyUse && k != mc.options.keyAttack) j.hold(k); j.toYaw = ty; j.toPitch = tp; j.aiming = was; printer.doing = what; j.shot = shot == null ? null : new Printer.Job.Shot(shot.job(), shot.p(), shot.w(), shot.aim(), j.age, shot.from(), shot.moving());
	}
	private double flat(BlockPos c) { return Math.hypot(c.getX() + .5 - mc.player.getX(), c.getZ() + .5 - mc.player.getZ()); }
	private boolean back(BlockPos at) { return j.feet().equals(at) && flat(at) <= .4; }
	private boolean hurtByFriend() { return untouchable != null && untouchable.isAlive() && j.age - untouchableAt < 60 && untouchable.distanceTo(mc.player) < 8; }
	/** Without a blueprint: stay here and answer whoever comes. Ends like every run: Stop key, permission, focus. */
	String guard() {
		for (long n = 0; ; n++) { j.say("guard", "nobody near"); j.tick(); if (!BlueprintMod.care.fight()) return "stopped: fighting is switched off"; if (n % 40 == 0) { j.eat(); j.releaseAll(); } }
	}

	// ---- what to do ----
	enum Choice { FIGHT, HOLD, HEAL, RUN }
	private record Decision(Choice what, Plan plan, Result expect, int danger, BlockPos spot, String why) { }
	private double strength() { return mc.player.getHealth() + mc.player.getAbsorptionAmount(); }
	private int bag(java.util.function.Predicate<ItemStack> ok) { return j.find(ok); }
	private boolean shieldHeld() { return mc.player.getOffhandItem().has(DataComponents.BLOCKS_ATTACKS); }
	/** An axe that hits it puts it out of use for five seconds: held up then, it stops nothing. */
	private boolean shieldReady() { return shieldHeld() && !mc.player.getCooldowns().isOnCooldown(mc.player.getOffhandItem()); }
	private boolean shieldThere() { return shieldHeld() ? shieldReady() : !Care.saves(mc.player.getOffhandItem()) && bag(s -> s.has(DataComponents.BLOCKS_ATTACKS) && !Care.worn(s)) >= 0; }
	/** Whether it may choose a place to hold: up on two blocks, or a spot with one way in. Off: the owner does not need it, and it was not proven. The shield stays. */
	private static final boolean PLACES = false;
	private JsonArray options; private boolean noTower, noNarrow;

	private Decision decide(List<Foe> foes, Decision now) {
		var p = mc.player; List<Weapon> all = Combat.weapons(p), melee = new ArrayList<>(all); melee.removeIf(Weapon::shoots); Foe near = foes.getFirst(); melee.sort(Comparator.comparingDouble(w -> -Combat.blow(p, w, near.e(), false) / Math.max(w.delay(), 10) * (w.slot() > 8 ? .8 : 1))); if (melee.size() > 2) melee = melee.subList(0, 2); if (melee.size() > 1 && melee.get(1).damage() < melee.getFirst().damage() / 2) melee = melee.subList(0, 1);
		Weapon bow = null; for (Weapon w : all) if (w.shoots() && (bow == null || Combat.blow(p, w, near.e(), false) / w.delay() > Combat.blow(p, bow, near.e(), false) / bow.delay())) bow = w;
		double hp = strength(); boolean shield = shieldThere();
		boolean up = PLACES && !noTower && j.count(Printer.HELPER.asItem()) >= 2 && foes.size() > 1 && foes.stream().noneMatch(f -> f.shots() != null || f.creeper() || f.tall() || f.e() instanceof net.minecraft.world.entity.monster.spider.Spider || f.away() < 4) && open(3);
		BlockPos narrow = !PLACES || noNarrow || foes.size() < 2 || j.raised > 0 ? null : narrow(foes);
		List<Plan> plans = new ArrayList<>(); for (Weapon w : melee) {
			if (j.raised > 0) { plans.add(new Plan(Way.TOWER, w, null)); continue; }
			plans.add(new Plan(Way.HIT, w, null)); if (open(2) && !near.creeper() && !(near.e() instanceof Phantom)) plans.add(new Plan(Way.CRIT, w, null)); plans.add(new Plan(Way.SPRINT, w, null)); if (w.sweeps() && foes.size() > 1 && !bystander(near.e())) plans.add(new Plan(Way.SWEEP, w, null)); if (shield && (w.delay() >= 16 || !printer.force.isEmpty() || foes.stream().anyMatch(f -> f.creeper() || f.shots() != null))) plans.add(new Plan(Way.SHIELD, w, null)); /* it stops nothing in its first 5 ticks: between two blows of a fast weapon that is most of the time */ if (narrow != null) plans.add(new Plan(Way.NARROW, w, null)); if (up) plans.add(new Plan(Way.TOWER, w, null));
			if (bow != null && w == melee.getFirst()) plans.add(new Plan(Way.BOW, w, bow));
		}
		String force = printer.force; List<Plan> only = plans.stream().filter(q -> force.equals("hold") ? holds(q) : force.equals("fight") ? !holds(q) : q.name().equals(force)).toList(); if (!only.isEmpty()) plans = only;
		BlockPos away = j.raised > 0 ? null : refuge(foes); int heal = healer(); options = new JsonArray(); scene = scene(foes, plans, shield, heal, away); long seed = j.age + 1; int n = plans.size(); Result[] r = new Result[n]; Integer[] order = new Integer[n]; long began = System.nanoTime();
		for (int i = 0; i < n; i++) { order[i] = i; r[i] = Danger.play(scene, scene.arms().get(i), Danger.Choice.FIGHT, Danger.FIRST, seed); j.breathe(); }
		Arrays.sort(order, Comparator.comparingDouble(i -> r[i].danger() + r[i].mean() + r[i].seconds() * .2)); for (int i = 0; i < Math.min(3, n); i++) { int k = order[i]; r[k] = Danger.play(scene, scene.arms().get(k), Danger.Choice.FIGHT, Danger.ROUNDS, seed); j.breathe(); }
		int best = -1; double calm = 1e9; double[] v = new double[n]; for (int i = 0; i < Math.min(3, n); i++) { int k = order[i]; Plan q = plans.get(k); boolean same = now != null && now.plan != null && now.plan.way() == q.way() && now.plan.weapon().name().equals(q.weapon().name()); v[k] = r[k].danger() + r[k].mean() - (same ? 3 : 0); calm = Math.min(calm, v[k]); } // a change costs time as well
		// A single heavy melee hit can cost more than the time saved by jumping in.
		double margin = scene.foes().stream().anyMatch(f -> f.damage() >= 4) ? .5 : 2.5;
		for (int i = 0; i < Math.min(3, n); i++) { int k = order[i]; if (v[k] <= calm + margin && (best < 0 || r[k].seconds() < r[best].seconds())) best = k; } // the least danger, with the health it costs, and among those the fastest
		for (int i = 0; i < n; i++) option(plans.get(i).name() + " " + plans.get(i).weapon().name(), r[i]);
		Plan plan = plans.get(best); Result fight = r[best], cure = heal < 0 ? null : Danger.play(scene, scene.arms().get(best), Danger.Choice.HEAL, Danger.ROUNDS, seed), flee = away == null ? null : Danger.play(scene, null, Danger.Choice.RUN, Danger.ROUNDS, seed); if (cure != null) option("heal", cure); if (flee != null) option("run", flee);
		int a = fight.danger(), b = cure == null ? 101 : cure.danger(), c = flee == null ? 101 : flee.danger(); boolean hold = holds(plan), healing = b < a - 3; meter = Math.clamp(Math.min(a, b), 0, 100); String what = plan.name() + " with " + plan.weapon().name(), count = String.format(Locale.ROOT, "%s, %.0f health", names(foes), hp);
		Result top = healing ? cure : fight; meterWhy = String.format(Locale.ROOT, "%s: %s, %.0f %% to get low, %.0f %% to die, costs %.0f (at worst %.0f)", count, healing ? "heal first" : what, top.low() * 100, top.die() * 100, top.mean(), top.bad()); JsonObject ms = new JsonObject(); ms.addProperty("ms", round((System.nanoTime() - began) / 1e6)); options.add(ms);
		String odds = String.format(Locale.ROOT, "danger %d (%s %d, heal %s, run %s); %s", meter, hold ? "hold" : "fight", a, cure == null ? "-" : "" + b, flee == null ? "-" : "" + c, meterWhy);
		Choice go = healing ? Choice.HEAL : hold ? Choice.HOLD : Choice.FIGHT; if (meter >= Danger.CALM && c < meter - 5) go = Choice.RUN; // below CALM it fights on, also when running would cost even less
		if (meter > Danger.NEVER && flee != null && c < meter) go = Choice.RUN; if (!force.isEmpty()) go = force.equals("run") && away != null ? Choice.RUN : force.equals("heal") && heal >= 0 ? Choice.HEAL : !force.equals("heal") && !force.equals("run") ? hold ? Choice.HOLD : Choice.FIGHT : go;
		return switch (go) {
			case RUN -> new Decision(go, plan, flee, meter, away, odds + "; to " + away.toShortString());
			case HEAL -> new Decision(go, plan, cure, meter, away, odds + "; first " + j.bag().get(heal).getHoverName().getString());
			default -> new Decision(go, plan, fight, meter, plan.way() == Way.NARROW ? narrow : null, odds + (meter > Danger.NEVER ? "; no better way out, so it defends itself" : ""));
		};
	}
	private static boolean holds(Plan q) { return q.way() == Way.SHIELD || q.way() == Way.NARROW || q.way() == Way.TOWER; }
	private static double round(double v) { return Math.round(v * 100) / 100.0; }
	private void option(String way, Result r) { JsonObject s = new JsonObject(); s.addProperty("way", way); s.addProperty("danger", r.danger()); s.addProperty("low", round(r.low())); s.addProperty("die", round(r.die())); s.addProperty("lost", round(r.mean())); s.addProperty("bad", round(r.bad())); s.addProperty("seconds", round(r.seconds())); options.add(s); }

	// ---- everything that can hurt, as numbers for Danger ----
	private static final String DARK = "darkness";
	private Scene scene(List<Foe> foes, List<Plan> plans, boolean shield, int heal, BlockPos away) {
		var p = mc.player; List<Danger.Foe> l = new ArrayList<>(); List<LivingEntity> who = new ArrayList<>(); for (Foe f : foes) { l.add(numbers(p, Memory.L, f, 1)); who.add(f.e()); }
		for (Entity x : j.level.entitiesForRendering()) { // heard, behind a wall or not yet interested: may come
			if (l.size() >= 10 || !(x instanceof LivingEntity e) || e == p || who.contains(e) || e.distanceTo(p) > 24 || Combat.side(p, e, provoked(e)) != Side.FOE || leave.getOrDefault(e.getId(), -1L) > j.age) continue;
			Foe f = Combat.foe(p, e); if (f.worst() <= 0 && !f.creeper() || f.away() / Math.max(.03, f.pace()) > Danger.TICKS) continue; l.add(numbers(p, Memory.L, f, e.distanceTo(p) < 16 ? .5 : .3)); who.add(e);
		}
		double dark = dark(); if (dark > 0) l.add(new Danger.Foe(DARK, 24, 20, Combat.arrives(p, 3, p.damageSources().generic()), 20, .1, 0, 0, 0, 0, false, false, Memory.L.melee(DARK, .11), 0, dark * .08));
		List<Arm> arms = new ArrayList<>(); for (Plan q : plans) {
			int n = l.size(); double[] hit = new double[n], side = q.way() == Way.SWEEP ? new double[n] : null, bow = q.bow() == null ? null : new double[n]; Weapon w = q.weapon();
			for (int i = 0; i < n; i++) { LivingEntity e = i < who.size() ? who.get(i) : null; hit[i] = round(e == null ? w.damage() : Math.max(.01, Combat.blow(p, w, e, q.way() == Way.CRIT))); if (side != null) side[i] = round(e == null ? 1 : Combat.sweep(p, w, e)); if (bow != null) bow[i] = round(e == null ? 6 : Combat.blow(p, q.bow(), e, false)); }
			arms.add(new Arm(q.name(), w.name(), round(w.delay()), q.way() == Way.TOWER && j.raised == 0 ? 45 : w.slot() > 8 ? 15 : w.slot() == p.getInventory().getSelectedSlot() ? 0 : 2, hit, side, bow, q.bow() == null ? 0 : round(q.bow().delay())));
		}
		double[] edge = edge(foes), burn = burn(); ItemStack cure = heal < 0 ? ItemStack.EMPTY : j.bag().get(heal); BlockPos c = j.feet(); boolean hidden = away != null && foes.stream().noneMatch(f -> f.shots() != null && clearLine(f.e().getEyePosition(), away));
		return new Scene(round(strength()), p.getMaxHealth(), Care.saves(p.getOffhandItem()) || Care.saves(p.getMainHandItem()), shield, round(Combat.pace(p)), round(Combat.pace(p) * (p.isSprinting() ? 1 : 1.3)), foes.isEmpty() ? 4 : room(foes.getFirst()), round(edge[0]), round(edge[1]), burn[0], burn[1], heal < 0 ? 0 : Math.min(30, Combat.heals(cure)), heal < 0 ? 0 : cure.getUseDuration(p) + (heal > 8 ? 12 : 2), away == null ? 0 : round(Math.hypot(away.getX() - c.getX(), away.getZ() - c.getZ())), hidden, p.getFoodData().getFoodLevel() >= 18, l, arms);
	}
	static Danger.Foe numbers(net.minecraft.client.player.LocalPlayer me, Danger.Learned known, Foe f, double here) {
		double blast = f.creeper() ? Combat.blast(me, (Creeper) f.e(), 2.2) : 0; Shots s = f.shots();
		return new Danger.Foe(f.name(), round(f.away()), round(f.health()), round(f.damage()), f.every(), round(f.pace()), s == null ? 0 : round(s.damage()), s == null ? 0 : s.every(), s == null ? 0 : s.range(), round(blast), f.tall(), f.e() instanceof Phantom, known.melee(f.name(), f.pace()), known.aim(f.name()), here);
	}
	private boolean clearLine(Vec3 eye, BlockPos c) { return j.level.clip(new ClipContext(eye, new Vec3(c.getX() + .5, c.getY() + 1.4, c.getZ() + .5), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.BLOCK; }
	/** How much of the ground 24 blocks around, where the game lets monsters appear, is dark enough for them: 0 to 1. */
	private double dark() {
		if (j.level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return 0; BlockPos c = j.feet(); int n = 0; for (int i = 0; i < 8; i++) { double a = i * Math.PI / 4; BlockPos q = BlockPos.containing(c.getX() + Math.sin(a) * 24, c.getY(), c.getZ() + Math.cos(a) * 24); if (!j.level.hasChunkAt(q)) continue; for (int k = 3; k > -5; k--) { BlockPos b = q.above(k); if (!j.level.getBlockState(b).getCollisionShape(j.level, b).isEmpty() || j.level.getBlockState(b.below()).getCollisionShape(j.level, b.below()).isEmpty()) continue; if (Game.monstersSpawn(j.level, b)) n++; break; } } return n / 8.0;
	}
	/** Share of the opponents whose push would send the character over an edge or into lava, and the health that costs. */
	private double[] edge(List<Foe> foes) {
		var p = mc.player; int bad = 0, n = Math.min(4, foes.size()); double worst = 0; for (int i = 0; i < n; i++) {
			LivingEntity e = foes.get(i).e(); double x = p.getX() - e.getX(), z = p.getZ() - e.getZ(), d = Math.max(.01, Math.hypot(x, z)), cost = 0;
			for (int k = 1; k <= 2 && cost == 0; k++) { BlockPos q = BlockPos.containing(p.getX() + x / d * k, p.getY() + .01, p.getZ() + z / d * k); if (!j.level.getBlockState(q).getCollisionShape(j.level, q).isEmpty()) break; int down = 0; while (down < 40 && j.level.getBlockState(q.below(down)).getCollisionShape(j.level, q.below(down)).isEmpty() && j.level.getFluidState(q.below(down)).isEmpty()) down++; var f = j.level.getFluidState(q.below(down)); cost = f.is(net.minecraft.tags.FluidTags.LAVA) ? 20 : !f.isEmpty() ? 0 : down >= 40 ? 40 : Math.max(0, down - 4); }
			if (cost > 0) { bad++; worst = Math.max(worst, cost); }
		}
		return new double[]{n == 0 ? 0 : bad / (double) n, worst};
	}
	/** Health per second from what already burns, poisons or chokes the character, and for how many seconds. */
	private double[] burn() {
		var p = mc.player; double v = 0, s = 0; if (!p.hasEffect(MobEffects.FIRE_RESISTANCE)) if (p.isInLava()) { v += 8; s = 15; } else if (p.isOnFire()) { v += 1; s = 5; }
		for (var k : List.of(MobEffects.POISON, MobEffects.WITHER)) { var e = p.getEffect(k); if (e != null) { v += 20.0 / Math.max(1, (k == MobEffects.POISON ? 25 : 40) >> e.getAmplifier()); s = Math.max(s, e.isInfiniteDuration() ? 15 : Math.min(15, e.getDuration() / 20.0)); } } if (p.getAirSupply() <= 0) { v += 2; s = 15; } return new double[]{round(v), round(s)};
	}
	/** The meter while nobody is fought: who is about, where it is dark, what burns. Nothing is pressed for it. */
	private void idle() {
		var p = mc.player; List<Foe> foes = foes(); List<Weapon> all = Combat.weapons(p); all.removeIf(Weapon::shoots); Weapon w = all.stream().max(Comparator.comparingDouble(x -> x.damage() / Math.max(x.delay(), 10))).orElse(null); if (w == null) return; Scene s = scene(foes, List.of(new Plan(Way.HIT, w, null)), false, -1, null); Result r = Danger.play(s, s.arms().getFirst(), Danger.Choice.FIGHT, Danger.FIRST, j.age + 1);
		Map<String, Integer> m = new TreeMap<>(); s.foes().forEach(f -> m.merge(f.name(), 1, Integer::sum)); List<String> t = new ArrayList<>(); m.forEach((k, n) -> t.add(k.equals(DARK) ? "dark around" : n + " " + k)); if (s.burn() > 0) t.add("losing health"); meter = r.danger(); meterWhy = t.isEmpty() ? "nobody near" : String.join(", ", t) + String.format(Locale.ROOT, ", %.0f health", s.health());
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
	private static final double SAFE = 14; private long stuckAt, swungAt, lastFoe = -999;
	private void fight() {
		reported = false; try { fighting(); } finally { if (!reported && first != null) report("stopped"); } // also when the character died: that has to be learned as well
	}
	private Decision first; private Scene start; private String who = ""; private Set<LivingEntity> met = Set.of(); private List<String> did = List.of(); private long from; private boolean reported, ran;
	private void fighting() {
		j.miner.perils.fightBegins(); from = j.age; long next = 0; int calm = 0, runs = 0; lost = 0; swings = crits = shots = 0; scene = start = null; felt.clear(); flown.clear(); for (Entity x : j.level.entitiesForRendering()) if (x instanceof Projectile) flown.add(x.getId()); noTower = noNarrow = false; Decision d = null; first = null; who = ""; ran = false; Set<Integer> ids = Set.of(); met = new LinkedHashSet<>(); did = new ArrayList<>(); stuckAt = swungAt = j.age;
		for (;;) {
			if (!BlueprintMod.care.fighting()) break; List<Foe> foes = foes();
			if (foes.isEmpty() && hurtByFriend()) { j.say("run", "hurt by " + untouchable.getName().getString() + ", which is never hit back"); BlockPos go = refuge(List.of(Combat.foe(mc.player, untouchable))); untouchable = null; if (go != null) follow(go, List.of(), 200); continue; }
			if (foes.isEmpty()) { if (++calm > 12) break; drop(); j.halt(); j.tick(); continue; } calm = 0; lastFoe = j.age; foes.forEach(f -> met.add(f.e()));
			Set<Integer> is = new HashSet<>(); foes.forEach(f -> is.add(f.e().getId()));
			if (d == null || j.age >= next || !is.equals(ids)) {
				Decision was = d; d = decide(foes, d); ids = is; next = j.age + 30; if (first == null) { first = d; who = names(foes); start = scene; } open = Danger.open(d.plan == null ? "" : d.plan.name(), shieldReady()) * (d.what == Choice.RUN ? .5 : 1); String s = d.what.name().toLowerCase(Locale.ROOT) + (d.plan == null || d.what == Choice.RUN || d.what == Choice.HEAL ? "" : " " + d.plan.name());
				if (was == null || was.what != d.what || d.plan != null && (was.plan == null || was.plan.way() != d.plan.way() || !was.plan.weapon().name().equals(d.plan.weapon().name()))) { if (did.isEmpty() || !did.getLast().equals(s)) did.add(s); drop(); j.say(d.what.name().toLowerCase(Locale.ROOT), d.why); JsonObject o = new JsonObject(); o.addProperty("decision", s); o.addProperty("why", d.why); o.add("options", options); j.chose(o); }
			}
			if (d.what == Choice.HEAL) { heal(foes, d.spot); d = null; continue; }
			if (d.what == Choice.RUN) {
				runs++; flights++; ran = true; boolean give = j.pl != null && meter > Danger.LEAVE; String why = meter + " of 100: " + meterWhy; boolean there = follow(d.spot, foes, 120); d = null; if (!there && runs > 12) leaveAll(foes); if (foes().stream().anyMatch(f -> f.e().distanceTo(mc.player) < SAFE)) continue;
				if (give) { j.say("retreat", "too dangerous: leaving them alone"); leaveAll(foes); d = null; continue; } rested(who); if (runs > 4 || flights > 8) { j.say("retreat", "too strong: leaving them alone"); leaveAll(foes); d = null; continue; } continue;
			}
			if (d.plan == null) { j.tick(); continue; }
			if (d.plan.way() == Way.TOWER && j.raised == 0) { String why = d.why; if (!j.raise(2)) { noTower = true; d = null; if (j.raised > 0) j.lower(); j.releaseAll(); /* it was crouched for that, and would creep away from them */ continue; } j.say("hold", why); d = null; continue; }
			if (d.plan.way() == Way.NARROW && !j.feet().equals(d.spot) && d.spot != null) { if (!follow(d.spot, List.of(), 100) || !j.feet().equals(d.spot)) { noNarrow = true; d = null; } continue; }
			beat(d.plan, foes); if (j.age - swungAt > 400 || j.age - stuckAt > 100) { leaveAll(foes); stuckAt = swungAt = j.age; }
		}
		drop(); j.halt(); report("over");
	}
	/** Nobody gets at anybody: back to work, unless one of them hits again. */
	private void leaveAll(List<Foe> foes) { for (Foe f : foes) { leave.put(f.e().getId(), j.age + 1200); hitBy.remove(f.e().getId()); } j.say("leave", names(foes) + ": out of reach, left alone for a minute"); }
	private void report(String end) {
		reported = true; if (first == null) return; j.miner.perils.fought(who, lost); JsonObject o = new JsonObject(); int dead = 0; for (LivingEntity e : met) if (e.isDeadOrDying()) dead++; o.addProperty("fought", who); o.addProperty("end", end); o.addProperty("met", met.size()); o.addProperty("killed", dead); o.addProperty("decisions", String.join(", ", did)); o.addProperty("seconds", (lastFoe - from) / 20.0); o.addProperty("lost", Math.round(lost * 10) / 10.0); o.addProperty("health", strength());
		if (first.expect != null) { Result e = first.expect; o.addProperty("expected_seconds", round(e.seconds())); o.addProperty("expected_lost", round(e.mean())); o.addProperty("expected_least", round(e.least())); o.addProperty("expected_most", round(e.most())); o.addProperty("expected_bad", round(e.bad())); o.addProperty("danger", first.danger); } o.addProperty("swings", swings); o.addProperty("crits", crits); o.addProperty("shots", shots); JsonObject f = new JsonObject(); felt.forEach((k, v) -> f.add(k, new Gson().toJsonTree(Arrays.stream(v).map(Fight::round).toArray()))); o.add("felt", f); Memory.L.add(felt); j.chose(o); printer.fights.add(o); JsonObject s = new JsonObject(); s.add("scene", new Gson().toJsonTree(start)); j.chose(s); BlueprintMod.LOG.info("fight: {}", o);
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
	private void shieldOn() { if (shieldHeld()) return; int i = bag(s -> s.has(DataComponents.BLOCKS_ATTACKS) && !Care.worn(s)); if (i >= 0 && j.openBag("the shield into the other hand")) { j.bagClick(Printer.Job.place(i), 40, ContainerInput.SWAP); j.closeBag(); } }
	private void heal(List<Foe> foes, BlockPos away) {
		Foe k = foes.getFirst(); if (away != null && j.raised == 0 && k.pace() < .26 && k.away() - k.reach() < (k.shots() == null ? 36 * k.pace() : 99)) follow(away, foes, 100); int i = healer(); if (i >= 0) use(i);
	}
	/** Eats or drinks it, stepping back from whoever is near. */
	private void use(int i) {
		ItemStack s = j.bag().get(i); Item it = s.getItem(); double hp = strength(); if (!hand(i)) return; j.say("heal", mc.player.getMainHandItem().getHoverName().getString()); int at = mc.player.getInventory().getSelectedSlot(), had = mc.player.getMainHandItem().getCount(); j.look(mc.player.getYRot(), -20);
		j.hold(mc.options.keyUse); for (int n = 0; n < 50; n++) { var l = foes(); if (!l.isEmpty() && l.getFirst().away() < 8 && j.raised == 0) { Foe f = l.getFirst(); go(mc.player.getX() - f.e().getX(), mc.player.getZ() - f.e().getZ(), false); } else j.halt(); j.tick(); ItemStack now = mc.player.getInventory().getItem(at); if (!now.is(it) || now.getCount() < had) break; }
		j.release(mc.options.keyUse); j.halt(); printer.eaten++; BlueprintMod.LOG.info("fight: {} at {} health, now {}", it, hp, strength());
	}
	/** Got away: eat and wait until the character is fit again, or until they come. */
	private void rested(String who) {
		var p = mc.player; long until = j.age + 900;
		while (p.getHealth() < Math.min(p.getMaxHealth(), 18) && j.age < until) {
			j.say("rest", "got away from " + who); if (foes().stream().anyMatch(f -> f.e().distanceTo(p) < SAFE)) return; var f = p.getFoodData(); ItemStack s = f.getFoodLevel() < 18 ? Care.food(j.bag(), f.getFoodLevel(), f.getSaturationLevel(), j::needed) : null; int i = p.getHealth() < 10 ? healer() : -1;
			if (i >= 0) use(i); else if (s != null) { j.bite(s.getItem()); j.release(mc.options.keyShift); } else if (f.getFoodLevel() < 18) return; j.tick();
		}
	}

	/**
	 * Harvest food from one explicitly selected, safe passive animal. This shares the
	 * same cooldown-aware, visible mouse/key attack used by ordinary fights, but does
	 * not change Combat.side() or make passive mobs general enemies.
	 */
	boolean forage(Animal target, int maxTicks) {
		if (busy || !j.survival.wild(target) || target.distanceTo(mc.player) > 18 || j.age < unreached.getOrDefault(target.getId(), 0L)) return false;
		List<Weapon> weapons = Combat.weapons(mc.player).stream().filter(w -> !w.shoots()).toList();
		Weapon best = weapons.stream()
			.filter(w -> Combat.blow(mc.player, w, target, false) > 0)
			.min(Comparator.comparingDouble(w ->
				Math.ceil(target.getHealth() / Combat.blow(mc.player, w, target, false)) * w.delay()
					+ (w.slot() > 8 ? 20 : 0)))
			.orElse(null);
		if (best == null) return false;
		int oldSlot = mc.player.getInventory().getSelectedSlot();
		ItemStack had = mc.player.getInventory().getItem(oldSlot).copy();
		float yaw = mc.player.getYRot(), pitch = mc.player.getXRot(), toYaw = j.toYaw, toPitch = j.toPitch;
		boolean aiming = j.aiming;
		Set<net.minecraft.client.KeyMapping> keys = new LinkedHashSet<>(j.held);
		busy = hunting = true;
		Inputs.Claim before = j.take("hunt", Inputs.FIGHT);
		try {
			j.releaseAll();
			if (!weapon(best)) return false;
			j.say("hunt", "food: " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).getPath());
			Plan plan = new Plan(Way.HIT, best, null);
			if (target.distanceTo(mc.player) > 3.5) { // round fences and ledges first
				Planner.Flood f = Planner.flood(j.level, j.feet(), j.feet(), 24, null, 2, j::breathe); BlockPos to = null; double near = 9;
				for (BlockPos q : f.prev.keySet()) { double d = target.distanceToSqr(q.getX() + .5, q.getY(), q.getZ() + .5); if (d < near) { near = d; to = q; } }
				if (to == null) { if (j.sight.knows(target.blockPosition())) unreached.put(target.getId(), j.age + 1200L); j.say("hunt", "cannot get to it"); return false; }
				follow(to, f, List.of(), 160, true); if (!foes().isEmpty()) return false;
			}
			double closest = 99; int since = 0;
			for (int n = 0; n < maxTicks && target.isAlive() && !j.dead; n++) {
				double d = target.distanceTo(mc.player); if (d < closest - .3 || d < 3.2) { closest = Math.min(d, closest); since = n; } else if (n - since > 80) { unreached.put(target.getId(), j.age + 1200L); break; }
				beat(plan, List.of(Combat.foe(mc.player, target)));
			}
			return !target.isAlive();
		} finally {
			drop(); j.halt(); busy = hunting = false; j.done(before);
			if (!j.dead) {
				if (!had.isEmpty() && !ItemStack.isSameItemSameComponents(mc.player.getInventory().getItem(oldSlot), had)) {
					int i = bag(s -> ItemStack.isSameItemSameComponents(s, had));
					if (i >= 9 && j.openBag("the work tool back in its slot")) { j.bagClick(i, oldSlot, ContainerInput.SWAP); j.closeBag(); }
				}
				if (mc.player.getInventory().getSelectedSlot() != oldSlot) j.click(mc.options.keyHotbarSlots[oldSlot]);
				j.turn(yaw, pitch, 40, .1); j.toYaw = toYaw; j.toPitch = toPitch; j.aiming = aiming;
				for (var k : keys) if (k != mc.options.keyUse && k != mc.options.keyAttack) j.hold(k);
			}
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
		if (p.isInWater()) { j.steer(x, z, false); j.hold(mc.options.keyJump); return true; } // no floor to go by: it swims, head up
		j.halt(); return false;
	}
	/** Runs there along the floor. Looks again at who is where every few ticks and stops when somebody stands in the way. */
	private boolean follow(BlockPos to, List<Foe> foes, int max) { return follow(to, Planner.flood(j.level, j.feet(), j.feet(), 28, null, 2, j::breathe), foes, max, false); }
	/** watch: stops as soon as anybody is after the character. */
	private boolean follow(BlockPos to, Planner.Flood f, List<Foe> foes, int max, boolean watch) {
		drop(); j.release(mc.options.keyShift); List<BlockPos> path = f.path(to); if (path == null) return false; var p = mc.player; int at = 0;
		for (int n = 0; n < max && at < path.size(); n++) {
			while (at + 1 < path.size() && j.straight(path.get(at + 1), f)) at++;
			BlockPos c = path.get(at); double dx = c.getX() + .5 - p.getX(), dz = c.getZ() + .5 - p.getZ(), d = Math.hypot(dx, dz); if (d < (at == path.size() - 1 ? .25 : .45) && Math.abs(p.getY() - Planner.floorY(j.level, c)) < .6) { at++; continue; }
			j.look(Printer.Job.yaw(dx, dz), 10); j.steer(dx, dz, d > .8 && p.getFoodData().getFoodLevel() > 6); j.set(mc.options.keyJump, c.getY() > p.getY() + .5 && d < 1.6); j.tick(); if (watch && !foes().isEmpty()) { j.halt(); return false; }
			if (!foes.isEmpty() && n % 10 == 9) for (Foe k : foes()) { double ex = k.e().getX() - p.getX(), ez = k.e().getZ() - p.getZ(), e = Math.hypot(ex, ez); if (e < 4 && (ex * dx + ez * dz) / Math.max(e * d, .01) > .7) { j.halt(); return false; } }
		}
		j.halt(); return at >= path.size();
	}

	// ---- one tick of it ----
	/** Somebody who must not be hit stands close enough to him to be caught by a sweep. */
	private boolean bystander(LivingEntity foe) { AABB b = foe.getBoundingBox().inflate(2, .8, 2); /* the game takes his box 1 wider; where the client sees him may be a few ticks old */ for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != foe && e != mc.player && e.isAlive() && e.getBoundingBox().intersects(b) && Combat.side(mc.player, e, provoked(e)) != Side.FOE) return true; return false; }
	/** Somebody who must not be hurt within 5 of him or of the character. The view still turning, the blow would land wherever the crosshair is on the next tick: a cat beside him was hit so. */
	private boolean crowd(LivingEntity foe) { var p = mc.player; for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != foe && e != p && e.isAlive() && (e.distanceTo(foe) < 5 || e.distanceTo(p) < 5) && Combat.side(p, e, provoked(e)) != Side.FOE) return true; return false; }
	/** The crosshair is on him, and nobody else is close to the line. */
	private boolean lined(LivingEntity foe) {
		var p = mc.player; if (!(p.raycastHitResult(1, p) instanceof EntityHitResult h) || h.getEntity() != foe) return false; Vec3 a = p.getEyePosition(), b = h.getLocation();
		for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != foe && e != p && Combat.side(p, e, provoked(e)) != Side.FOE && (e.getBoundingBox().inflate(.3).contains(a) || e.getBoundingBox().inflate(.3).clip(a, b).isPresent())) return false; return true;
	}
	private static Vec3 aim(Vec3 eye, AABB b) { return new Vec3(b.getCenter().x, Math.clamp(eye.y - .2, b.minY + b.getYsize() * .25, b.maxY - b.getYsize() * .12), b.getCenter().z); }
	/** Charge up to which a blow from the ground surely does not sweep: the game sweeps above .9 by its own count, which may be a tick (.08 with a sword) ahead. */
	static final double WEAK = .8;
	private int side = 1, drawn = 21, sprintFor; private long turnedAt, jumpedAt = -99, nextBlow = -99;
	private void beat(Plan plan, List<Foe> foes) {
		var p = mc.player; var o = mc.options; Foe k = foes.getFirst(); double best = 1e9; for (Foe f : foes) { double v = f.e().distanceTo(p) - (f.e() instanceof Creeper c && c.getSwellDir() > 0 ? 2 : 0) + f.health() * .03; if (v < best) { best = v; k = f; } }
		LivingEntity e = k.e(); Vec3 eye = p.getEyePosition(), to = aim(eye, e.getBoundingBox()).add(e.getX() - e.xOld, 0, e.getZ() - e.zOld).subtract(eye); double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ(), d = Math.max(.01, Math.hypot(dx, dz)), ux = dx / d, uz = dz / d; boolean flying = Math.abs(e.getY() - p.getY()) > 2.2 && !e.onGround(), still = plan.way() == Way.TOWER || plan.way() == Way.NARROW;
		Creeper c = e instanceof Creeper x ? x : null; boolean lit = c != null && (c.getSwellDir() > 0 || c.getSwelling(1) > .05);
		if (plan.bow() != null && d > 5.5 && !lit && shoot(plan.bow(), k)) return;
		Weapon w = plan.weapon();
		if (!(w.slot() < 0 ? p.getMainHandItem().isEmpty() : same(p.getMainHandItem(), w))) { drop(); j.halt(); if (!weapon(w)) { j.tick(); return; } }
		if (plan.way() == Way.SHIELD) shieldOn(); boolean shield = shieldReady() && (plan.way() == Way.SHIELD || lit);
		double scale = p.getAttackStrengthScale(.5F), left = Math.max((1 - scale) * w.delay(), nextBlow - j.age); boolean by = w.sweeps() && bystander(e), crit = plan.way() == Way.CRIT, ready = (scale >= 1 || by && scale > .7) && (lit || j.age >= nextBlow); // a blow that is not quite full does not sweep
		sprintFor = p.isSprinting() ? sprintFor + 1 : 0; boolean weak = scale <= WEAK, sure = sprintFor >= 3; // the server counts its own charge, up to a tick ahead, and hears of the run a tick late
		// a burning fuse: one blow if that ends it, behind the shield if there is one, or out of its range
		if (lit && !(ready && d < 3.3 && Combat.blow(p, w, e, false) >= k.health())) {
			if (shield) { j.look(Printer.Job.yaw(to.x, to.z), Printer.Job.pitch(to)); j.halt(); j.hold(o.keyUse); j.say("hold", "shield against the blast"); stuckAt = j.age; j.tick(); return; }
			if (d < 7.5) { drop(); j.say("step back", "its fuse burns"); j.look(Printer.Job.yaw(-ux, -uz), 10); stuckAt = j.age; if (go(-ux, -uz, true)) { j.tick(); return; } }
		}
		j.look(Printer.Job.yaw(to.x, to.z), Printer.Job.pitch(to)); boolean lined = lined(e), soon = left <= 4;
		if (shield) j.set(o.keyUse, left > 2 && d < 5 || k.shots() != null && d > 4 && e.isUsingItem()); // up between the blows
		// feet
		boolean falling = !p.onGround() && p.fallDistance > 0 && !p.isInWater() && !p.onClimbable(); double keep = c != null ? ready ? 3.05 : 3.8 : Math.clamp(k.reach() + .8, 2.1, 2.7), stop = c != null ? 3.15 : crit ? 3.1 : 2.6; // a jump carries on: started closer, it ends within his reach
		if (still || flying) j.halt();
		else if (p.isSprinting() && crit && d < 4) j.halt(); // a run lasts until the forward key is up, and there is no critical hit in a run
		else if (ready || soon && c == null) { if (d > stop) { double s = k.shots() != null && d > 4.5 ? strafe() : 0; go(ux - uz * s, uz + ux * s, d > 4.5 || plan.way() == Way.SPRINT); } else if (d < (crit ? 2.7 : keep - .6) || c != null && d < keep) go(-ux, -uz, false); else j.halt(); }
		else if (d < keep) { if (!go(-ux, -uz, false)) go(-uz * side, ux * side, false); }
		else if (d > keep + .8) { double s = k.shots() != null ? strafe() : 0; go(ux - uz * s, uz + ux * s, d > 5); }
		else if (k.shots() != null) go(-uz * side, ux * side, false);
		else j.halt();
		if (d < 4 || p.getDeltaMovement().horizontalDistance() > .03 || flying || still || shield) stuckAt = j.age;
		// the blow
		boolean leap = crit && c == null && !flying && Math.abs(e.getY() - p.getY()) < 1.5 && open(2) && !p.isInWater(); if (leap && p.onGround() && left <= 6 && d < 3.7) { j.hold(o.keyJump); jumpedAt = j.age; } else if (!p.onGround() && !p.isInWater()) j.release(o.keyJump);
		boolean now = ready && lined && !p.isUsingItem() && mc.gui.screen() == null && (j.off() < 1 || !crowd(e)); if (now && leap) now = falling && !p.isSprinting() || p.onGround() && j.age - jumpedAt > 14; if (now && by && p.onGround()) now = weak || sure; // somebody beside him: from the ground only a blow that cannot sweep
		if (now) { j.press(o.keyAttack); swings++; if (falling && !p.isSprinting()) crits++; swungAt = stuckAt = j.age; nextBlow = j.age + (long) Math.ceil(w.delay()) + j.rhythm.extra(1, j.age); j.tick(); j.release(o.keyAttack); } // no two gaps alike, in the rhythm of everything else
		else if (by && p.onGround() && !weak && lined) { j.hold(o.keyJump); j.tick(); } // too late for a blow without a sweep: hit from the air, which does not sweep either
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
		if (bow ? p.isUsingItem() && p.getTicksUsingItem() >= drawn && sure : p.isUsingItem() && p.getTicksUsingItem() > w.delay() + 1) { j.release(mc.options.keyUse); if (bow) { shots++; swungAt = j.age; } j.tick(); return true; }
		if (!bow && CrossbowItem.isCharged(s)) { j.release(mc.options.keyUse); if (sure) { j.click(mc.options.keyUse); shots++; swungAt = j.age; } else j.tick(); return true; }
		if (!p.isUsingItem()) { j.release(mc.options.keyUse); drawn = 21 + j.rhythm.extra(1, j.age); } j.hold(mc.options.keyUse); j.tick(); return true;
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
		var p = mc.player; Vec3 at = p.getEyePosition().add(0, -.1, 0), m = Vec3.directionFromRotation(p.getXRot(), p.getYRot()).scale(v); double way = 0, far = flat(p, foe), end = 120; /* a miss flies on: the whole flight must be clear, not only up to him */ List<AABB> no = new ArrayList<>(); for (Entity x : j.level.entitiesForRendering()) if (x instanceof LivingEntity e && e != p && e != foe && Combat.side(p, e, provoked(e)) != Side.FOE) no.add(e.getBoundingBox().inflate(1.5));
		for (int t = 0; t < 40 && way < end; t++) { Vec3 n = at.add(m); for (AABB b : no) if (b.clip(at, n).isPresent() || b.contains(at)) return false; way += Math.hypot(m.x, m.z); if (j.level.clip(new ClipContext(at, n, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.BLOCK) return way > far; at = n; m = m.scale(.99).add(0, -.05, 0); }
		return true;
	}
}
