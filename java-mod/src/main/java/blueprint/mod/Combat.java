package blueprint.mod;

import java.lang.reflect.Field;
import java.util.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.*;
import net.minecraft.util.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.cubemob.*;
import net.minecraft.world.entity.monster.piglin.*;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.item.enchantment.effects.EnchantmentValueEffect;
import net.minecraft.world.level.*;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.*;

/**
 * The arithmetic of a fight, nothing else: who may be fought, what a blow does in each direction, and how each way of fighting would go, worked out tick by tick.
 * Armour, toughness, enchantments, effects, reach, attack speed and explosions come from the game's own formulas, attributes and data. Only what the game keeps inside the mobs' behaviour code is written down here (see Shots).
 */
final class Combat {
	private Combat() { }

	// ---- who ----
	enum Side { FOE, CALM, LEAVE }
	/** FOE: may be fought now. CALM: only once it has started it. LEAVE: never, whatever happens. "provoked": it hit the character a short while ago. */
	static Side side(LocalPlayer me, LivingEntity e, boolean provoked) {
		if (e == me || e.isDeadOrDying() || e.isRemoved() || !e.isAttackable() || e.isInvulnerable()) return Side.LEAVE;
		if (e instanceof Player p) return p.isSpectator() || p.getAbilities().invulnerable || !provoked ? Side.CALM : Side.FOE; // not a mob: only as an answer
		if (!(e instanceof Mob m) || m.hasCustomName() || m instanceof AbstractVillager || m instanceof AbstractGolem && !(m instanceof Enemy) || me.isAlliedTo(m) || m instanceof Creaking) return Side.LEAVE; // a creaking cannot be hurt at all
		if (m instanceof OwnableEntity o && o.getOwnerReference() != null || m.isLeashed() || m.getControllingPassenger() instanceof Player) return Side.LEAVE;
		boolean angry = provoked || m.isAggressive() && e.distanceTo(me) < 12 && facing(m, me);
		if (m instanceof NeutralMob) return angry ? Side.FOE : Side.CALM;
		if (!(m instanceof Enemy)) return Side.LEAVE;
		if (m instanceof Spider && m.getLightLevelDependentMagicValue() >= .5F) return angry ? Side.FOE : Side.CALM; // the game's own question before a spider attacks
		if (m instanceof Piglin && PiglinAi.isWearingSafeArmor(me)) return angry ? Side.FOE : Side.CALM;
		return Side.FOE;
	}
	private static boolean facing(LivingEntity a, LivingEntity b) { return Math.abs(Mth.wrapDegrees(Math.toDegrees(Math.atan2(-(b.getX() - a.getX()), b.getZ() - a.getZ())) - a.getYHeadRot())) < 20; }

	// ---- enchantments, as the data pack describes them; the game's own methods for this only run on the server ----
	private static Field field(Class<?> c, String n) { try { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); } }
	private static final Field PARTS = field(net.minecraft.advancements.predicates.entity.EntityPredicate.class, "parts"), TERMS = field(CompositeLootItemCondition.class, "terms"), RADIUS = field(Creeper.class, "explosionRadius"), REACH = field(Mob.class, "DEFAULT_ATTACK_REACH");
	private static Object get(Field f, Object o) { try { return f.get(o); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	/** A condition that cannot be judged from here counts as not met, so that nothing is expected too high. */
	private static boolean holds(LootItemCondition c, Entity victim, DamageSource src) {
		if (c instanceof LootItemEntityPropertyCondition e) {
			if (e.entityTarget() != LootContext.EntityTarget.THIS) return src.is(DamageTypeTags.IS_PROJECTILE); // "shot by an arrow" for bows
			if (e.predicate().isEmpty()) return true; for (Object p : ((Map<?, ?>) get(PARTS, e.predicate().get())).values()) if (!(p instanceof net.minecraft.advancements.predicates.entity.EntityTypePredicate t) || !t.matches(victim.typeHolder())) return false; return true;
		}
		if (c instanceof DamageSourceCondition d) { if (d.predicate().isEmpty()) return true; var p = d.predicate().get(); for (var t : p.tags()) if (!t.matches(src.typeHolder())) return false; return p.directEntity().isEmpty() && p.sourceEntity().isEmpty() && (p.isDirect().isEmpty() || p.isDirect().get() == src.isDirect()); }
		if (c instanceof InvertedLootItemCondition i) return !holds(i.term().value(), victim, src);
		if (c instanceof CompositeLootItemCondition a) { boolean all = c instanceof AllOfCondition; for (Holder<?> h : (HolderSet<?>) get(TERMS, a)) if (holds((LootItemCondition) h.value(), victim, src) != all) return !all; return all; }
		return false;
	}
	private static final RandomSource DICE = RandomSource.create(1);
	private static double enchanted(ItemStack s, net.minecraft.core.component.DataComponentType<List<ConditionalEffect<EnchantmentValueEffect>>> what, Entity victim, DamageSource src, double base) {
		float v = (float) base; for (var e : s.getEnchantments().entrySet()) for (var c : e.getKey().value().getEffects(what)) if (c.requirements().isEmpty() || holds(c.requirements().get().value(), victim, src)) v = c.effect().process(e.getIntValue(), DICE, v); return v;
	}

	// ---- a blow that arrives ----
	/** What is left of it after difficulty, armour, resistance and protection. */
	static double arrives(LivingEntity victim, double dmg, DamageSource src) {
		if (victim instanceof Player && src.scalesWithDifficulty()) { Difficulty d = victim.level().getDifficulty(); dmg = d == Difficulty.PEACEFUL ? 0 : d == Difficulty.EASY ? Math.min(dmg / 2 + 1, dmg) : d == Difficulty.HARD ? dmg * 1.5 : dmg; }
		if (dmg <= 0) return 0;
		if (!src.is(DamageTypeTags.BYPASSES_ARMOR)) dmg = CombatRules.getDamageAfterAbsorb(victim, (float) dmg, src, victim.getArmorValue(), (float) victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		if (victim.hasEffect(MobEffects.RESISTANCE) && !src.is(DamageTypeTags.BYPASSES_RESISTANCE)) dmg *= Math.max(0, 1 - .2 * (victim.getEffect(MobEffects.RESISTANCE).getAmplifier() + 1));
		double guard = 0; for (EquipmentSlot s : EquipmentSlot.values()) if (s.isArmor()) guard = enchanted(victim.getItemBySlot(s), EnchantmentEffectComponents.DAMAGE_PROTECTION, victim, src, guard);
		return guard > 0 && !src.is(DamageTypeTags.BYPASSES_ENCHANTMENTS) ? CombatRules.getDamageAfterMagicAbsorb((float) dmg, (float) guard) : dmg;
	}
	private static double withItem(double base, ItemStack s, Holder<Attribute> a) {
		double[] v = {base, 0, 1}; s.forEachModifier(EquipmentSlot.MAINHAND, (k, m) -> { if (k.equals(a)) add(v, m); }); return (v[0] + base * v[1]) * v[2];
	}
	private static void add(double[] v, AttributeModifier m) { switch (m.operation()) { case ADD_VALUE -> v[0] += m.amount(); case ADD_MULTIPLIED_BASE -> v[1] += m.amount(); default -> v[2] *= 1 + m.amount(); } }

	/** One thing in the bag to hit or shoot with. "delay": ticks for a full blow. */
	record Weapon(int slot, ItemStack stack, double damage, double delay, boolean sweeps, boolean shoots) {
		String name() { return stack.isEmpty() ? "bare hand" : stack.getHoverName().getString(); }
		double breaksShield() { var w = stack.get(DataComponents.WEAPON); return w == null ? 0 : w.disableBlockingForSeconds(); }
	}
	static List<Weapon> weapons(LocalPlayer me) {
		List<Weapon> l = new ArrayList<>(); var bag = me.getInventory().getNonEquipmentItems(); double hand = me.getAttributeBaseValue(Attributes.ATTACK_DAMAGE), speed = me.getAttributeBaseValue(Attributes.ATTACK_SPEED); double[] dmg = {0, 0, 1}, fast = {0, 0, 1};
		for (MobEffectInstance e : me.getActiveEffects()) e.getEffect().value().createModifiers(e.getAmplifier(), (a, m) -> { if (a.equals(Attributes.ATTACK_DAMAGE)) add(dmg, m); else if (a.equals(Attributes.ATTACK_SPEED)) add(fast, m); });
		for (int i = -1; i < bag.size(); i++) {
			ItemStack s = i < 0 ? ItemStack.EMPTY : bag.get(i); if (i >= 0 && s.isEmpty() || Care.worn(s)) continue;
			if (s.getItem() instanceof BowItem || s.getItem() instanceof CrossbowItem) { if (!me.getProjectile(s).isEmpty() || CrossbowItem.isCharged(s)) l.add(new Weapon(i, s, 2, s.getItem() instanceof BowItem ? 20 : CrossbowItem.getChargeDuration(s, me), false, true)); continue; }
			double d = (withItem(hand, s, Attributes.ATTACK_DAMAGE) + dmg[0]) * dmg[2], v = (withItem(speed, s, Attributes.ATTACK_SPEED) + fast[0]) * fast[2]; if (i >= 0 && d <= hand + dmg[0] || s.has(DataComponents.PIERCING_WEAPON) || v <= 0) continue; // a spear thrusts through everything in line, so it is not used: it could hit a pet behind the mob
			l.add(new Weapon(i, s, Math.max(0, d), 20 / v, s.is(ItemTags.SWORDS), false));
		}
		return l;
	}
	/** Health one full blow or shot takes from this target. */
	static double blow(LocalPlayer me, Weapon w, LivingEntity e, boolean crit) {
		if (w.shoots) { // Mth.ceil(speed * base), and a fully drawn bow adds 0 to half of that plus 1
			DamageSource src = new DamageSource(arrow(me), me, me); boolean bow = w.stack.getItem() instanceof BowItem; double d = Math.ceil((bow ? 3.0 : 3.15) * enchanted(w.stack, EnchantmentEffectComponents.DAMAGE, e, src, 2)); return arrives(e, bow ? d + (d / 2 + 1) / 2 : d, src);
		}
		DamageSource src = me.damageSources().playerAttack(me); return arrives(e, w.damage * (crit ? 1.5 : 1) + enchanted(w.stack, EnchantmentEffectComponents.DAMAGE, e, src, w.damage) - w.damage, src);
	}
	private static Holder<DamageType> arrow(LivingEntity e) { return e.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.ARROW); }
	static double sweep(LocalPlayer me, Weapon w, LivingEntity e) { double ratio = withItem(me.getAttributeBaseValue(Attributes.SWEEPING_DAMAGE_RATIO), w.stack, Attributes.SWEEPING_DAMAGE_RATIO) + enchantedRatio(w.stack); return arrives(e, 1 + ratio * w.damage, me.damageSources().playerAttack(me)); }
	/** Sweeping edge is an attribute effect of the enchantment. */
	private static double enchantedRatio(ItemStack s) { double v = 0; for (var e : s.getEnchantments().entrySet()) for (var a : e.getKey().value().getEffects(EnchantmentEffectComponents.ATTRIBUTES)) if (a.attribute().equals(Attributes.SWEEPING_DAMAGE_RATIO)) v += a.amount().calculate(e.getIntValue()); return v; }

	// ---- what a mob can do ----
	/** Shooting: health per hit, ticks between two, how far. Interval, range and speed of what they shoot stand in the mobs' behaviour classes, not in any data. */
	record Shots(double damage, int every, double range, double speed) { }
	private static Shots shots(LocalPlayer me, Mob m) {
		int hard = m.level().getDifficulty().getId(); boolean most = m.level().getDifficulty() == Difficulty.HARD; DamageSource magic = me.damageSources().indirectMagic(m, m), shot = new DamageSource(arrow(me), m, m);
		double arrow = Math.ceil((2 + .11 * hard) * 1.6);
		if (m instanceof AbstractSkeleton) return m.getMainHandItem().getItem() instanceof BowItem ? new Shots(arrives(me, arrow, shot), most ? 40 : 60, 15, 1.6) : null; // 20 ticks to draw, and 20 (hard) or 40 between
		if (m instanceof Witch) return new Shots(arrives(me, 6, magic), 60, 10, .75);
		if (m instanceof Drowned) return m.getMainHandItem().is(Items.TRIDENT) ? new Shots(arrives(me, 8, shot), 40, 10, 1.6) : null;
		if (m instanceof CrossbowAttackMob) return m.getMainHandItem().getItem() instanceof CrossbowItem ? new Shots(arrives(me, arrow, shot), 50, 8, 1.6) : null;
		if (m instanceof Blaze) return new Shots(arrives(me, 5, me.damageSources().mobAttack(m)), 35, 24, 1);
		if (m instanceof Ghast) return new Shots(arrives(me, 12, me.damageSources().mobAttack(m)), 60, 40, 1);
		if (m instanceof Guardian) return new Shots(arrives(me, 6, magic), 100, 14, 20);
		if (m instanceof Shulker) return new Shots(arrives(me, 4, me.damageSources().mobAttack(m)), 60, 16, .3);
		return m instanceof RangedAttackMob ? new Shots(arrives(me, arrow, shot), 50, 12, 1.6) : null;
	}
	static boolean shoots(LocalPlayer me, LivingEntity e) { return e instanceof Mob m && shots(me, m) != null; }
	/** Blocks per tick on flat ground. Walking adds its speed value s times the input, which for a mob is s as well and for a player .98; the ground (.6 * .91) takes 45.4 % of it every tick. */
	static double pace(LivingEntity e) { double s = e.getAttributeValue(Attributes.MOVEMENT_SPEED); return e instanceof Player ? s * .98 / .454 : s * s * .98 / .454; }
	/** Centre to centre, sideways, from where it can hit the character. */
	static double reach(LocalPlayer me, LivingEntity e) { double r = (e instanceof Player p ? p.entityInteractionRange() : (double) get(REACH, null) + e.getBbWidth() / 2) + me.getBbWidth() / 2, x = Math.abs(e.getX() - me.getX()), z = Math.abs(e.getZ() - me.getZ()), d = Math.hypot(x, z); return e instanceof Player || d < .5 ? r : r * d / Math.max(x, z); } // a mob reaches with a square box, so further at an angle
	static double blast(LocalPlayer me, Creeper c, double away) {
		float r = ((Integer) get(RADIUS, c)) * (c.isPowered() ? 2F : 1F), d = r * 2; double x = away / d; if (x >= 1) return 0; return arrives(me, (float) ((1 - x) * (1 - x) + (1 - x)) / 2 * 7 * d + 1, me.damageSources().explosion(c, c)); // ExplosionDamageCalculator.getEntityDamageAmount with nothing in between
	}
	/** Everything about one opponent that the calculation needs, at this moment. */
	record Foe(LivingEntity e, double away, double health, double damage, int every, double pace, double reach, Shots shots, boolean creeper, boolean tall) {
		String name() { return e instanceof Player ? "player" : BuiltIn.name(e); }
		double worst() { return Math.max(damage, shots == null ? 0 : shots.damage); }
	}
	private static final class BuiltIn { static String name(Entity e) { return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(); } }
	static Foe foe(LocalPlayer me, LivingEntity e) {
		double dmg; int every = 20; ItemStack held = e.getMainHandItem(); DamageSource src = e instanceof Player p ? me.damageSources().playerAttack(p) : me.damageSources().mobAttack(e); boolean creeper = e instanceof Creeper;
		if (e instanceof Player p) { dmg = withItem(p.getAttributeBaseValue(Attributes.ATTACK_DAMAGE), held, Attributes.ATTACK_DAMAGE); every = (int) Math.max(10, Math.ceil(20 / withItem(p.getAttributeBaseValue(Attributes.ATTACK_SPEED), held, Attributes.ATTACK_SPEED))); }
		else if (e instanceof MagmaCube s) dmg = s.getSize() + 2; else if (e instanceof Slime s) dmg = s.getSize() > 1 ? s.getSize() : 0; // the server does not tell their strength, but it is their size; the smallest slime does nothing
		else dmg = e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? withItem(e.getAttributeBaseValue(Attributes.ATTACK_DAMAGE), held, Attributes.ATTACK_DAMAGE) : 0;
		if (dmg > 0) dmg = arrives(me, enchanted(held, EnchantmentEffectComponents.DAMAGE, me, src, dmg), src); if (creeper) dmg = 0;
		return new Foe(e, Math.hypot(e.getX() - me.getX(), e.getZ() - me.getZ()), e.getHealth() + e.getAbsorptionAmount(), dmg, every, pace(e), reach(me, e), e instanceof Mob m ? shots(me, m) : null, creeper, e.getBbHeight() > 1.96);
	}

	// ---- what helps ----
	/** Health it gives within some seconds, hearts on top included. 0: no help in a fight. */
	static double heals(ItemStack s) {
		double[] v = {0}; java.util.function.Consumer<MobEffectInstance> add = e -> {
			int a = e.getAmplifier(); if (e.is(MobEffects.INSTANT_HEALTH)) v[0] += 4 << a; else if (e.is(MobEffects.REGENERATION)) v[0] += Math.min(e.getDuration(), 200) / Math.max(1, 50 >> a); else if (e.is(MobEffects.ABSORPTION)) v[0] += 4 * (a + 1); else if (e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) v[0] -= 100; };
		var c = s.get(DataComponents.CONSUMABLE); if (c == null) return 0; for (var e : c.onConsumeEffects()) if (e instanceof ApplyStatusEffectsConsumeEffect a) a.effects().forEach(add); else v[0] -= 100;
		var p = s.get(DataComponents.POTION_CONTENTS); if (p != null) p.getAllEffects().forEach(add); return v[0];
	}

	// ---- how it would go ----
	enum Way { CRIT, HIT, SWEEP, SPRINT, BOW, SHIELD, NARROW, TOWER }
	record Plan(Way way, Weapon weapon, Weapon bow) { String name() { return way.name().toLowerCase(Locale.ROOT); } }
	/** ticks: until the last one is dead. taken: health lost until then. first: tick at which health would be down to the limit, or -1. */
	record Outcome(int ticks, double taken, int first, boolean done) { }
	static final int HORIZON = 1200;
	/** A small fight on a line, tick by tick: everybody comes nearer at his own pace, blows fall when they are ready and in reach. room: blocks free to step back into. */
	static Outcome run(LocalPlayer me, List<Foe> foes, Plan plan, double room, double health, boolean shield) {
		int n = foes.size(); double[] at = new double[n], hp = new double[n], hit = new double[n], side = new double[n], bow = new double[n]; int[] next = new int[n], shot = new int[n], fuse = new int[n], back = new int[n]; boolean crit = plan.way == Way.CRIT; double walk = pace(me);
		for (int i = 0; i < n; i++) { Foe f = foes.get(i); at[i] = f.away; hp[i] = f.health; hit[i] = Math.max(.01, blow(me, plan.weapon, f.e, crit)); side[i] = plan.way == Way.SWEEP ? sweep(me, plan.weapon, f.e) : 0; bow[i] = plan.bow == null ? 0 : blow(me, plan.bow, f.e, false); shot[i] = f.shots == null ? 0 : f.shots.every / 2; }
		double ready = plan.weapon.slot > 8 ? 15 : 2, draw = 0, taken = 0, last = 0; int safe = -99, first = -1, left = n; double full = crit ? Math.max(plan.weapon.delay, 12) : Math.max(plan.weapon.delay, 10); // a jump takes 12 ticks, and a target shrugs off a second blow within 10
		boolean still = plan.way == Way.NARROW || plan.way == Way.TOWER || plan.way == Way.SHIELD; if (plan.way == Way.TOWER) ready = 45; // two blocks under the feet first
		for (int t = 0; t < HORIZON; t++) {
			int near = -1; for (int i = 0; i < n; i++) if (hp[i] > 0 && (near < 0 || at[i] < at[near])) near = i; if (near < 0) return new Outcome(t, taken, first, true); Foe k = foes.get(near); ready--; double step = 0;
			double keep = k.creeper ? 3.05 : Math.min(2.6, k.reach + .9);
			if (plan.bow != null && at[near] > 4.5) { if (++draw >= plan.bow.delay + 3) { draw = 0; hp[near] -= bow[near] * .85; back[near] = 4; } } // not every arrow hits
			else if (at[near] <= 3.1 && ready <= 0 && !(k.e instanceof Phantom && t % 120 > 8)) { hp[near] -= hit[near]; ready = full; back[near] = 4; if (plan.way == Way.SPRINT) back[near] = 8; if (side[near] > 0) for (int i = 0; i < n; i++) if (i != near && hp[i] > 0 && Math.abs(at[i] - at[near]) < 1.3) { hp[i] -= side[i]; back[i] = 4; } }
			else if (!still && ready <= (crit ? 7 : 4)) { if (at[near] > 2.6) { step = -walk * .6; room += walk * .3; } } // towards him for the blow, and no way back in a jump
			else if (!still && at[near] < keep && room > 0) { step = walk * .55; room -= step; }
			int front = 0;
			for (int i = 0; i < n; i++) {
				if (hp[i] <= 0) continue; Foe f = foes.get(i); at[i] += step; if (back[i] > 0) { back[i]--; at[i] += .22; } else if (at[i] > .9 && !(f.shots != null && at[i] < f.shots.range) && fuse[i] == 0) at[i] -= f.pace;
				if (plan.way == Way.NARROW && at[i] < 1.5 && front++ > 0) at[i] = 2.1; double dmg = 0;
				if (f.creeper) { if (at[i] < 3 || fuse[i] > 0) fuse[i] += at[i] > 7 ? -1 : 1; if (fuse[i] >= 30) { dmg = shield && plan.way == Way.SHIELD ? 0 : blast(me, (Creeper) f.e, at[i]); hp[i] = 0; } }
				else if (at[i] <= f.reach && --next[i] <= 0 && !(plan.way == Way.TOWER && !f.tall && t > 45)) { next[i] = f.every; dmg = f.damage * (plan.way == Way.SHIELD && shield ? .35 : 1); }
				if (f.e instanceof Phantom && t % 120 > 8) dmg = 0; // it circles high up and comes down about every six seconds: measured
				if (f.shots != null && at[i] <= f.shots.range && --shot[i] <= 0) { shot[i] = f.shots.every; boolean dodge = !still && at[i] * walk / f.shots.speed > .6; dmg = Math.max(dmg, f.shots.damage * (shield && !dodge ? .3 : dodge ? .2 : .9)); }
				if (dmg > 0) { if (t - safe < 10) { double more = Math.max(0, dmg - last); taken += more; last = Math.max(last, dmg); } else { taken += dmg; last = dmg; safe = t; } if (first < 0 && taken >= health) first = t; }
			}
		}
		return new Outcome(HORIZON, taken, first, false);
	}
}
