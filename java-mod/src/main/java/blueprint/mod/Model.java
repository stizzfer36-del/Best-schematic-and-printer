package blueprint.mod;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;

/**
 * Knows how the character will move. There are no movement numbers in here: a second body, which is not in the world and which nobody sees,
 * takes over everything the real one carries (place, speed, pose, attributes, effects, food, what it stands in) and then runs the game's own
 * player tick with the keys that are asked about. So slabs, stairs, ladders, water, ice, honey, speed potions and whatever comes next are right by construction.
 * Used on the worker thread while the game is parked, or on the game thread. It only reads the world.
 */
public final class Model {
	public static final int F = 1, B = 2, L = 4, R = 8, JUMP = 16, SNEAK = 32, SPRINT = 64;
	/** The character after a tick. water: in water. climb: on a ladder, vine or in scaffolding. */
	public record State(double x, double y, double z, double vx, double vy, double vz, boolean ground, boolean crouched, boolean sprinting, boolean water, boolean climb, boolean bumped, double eye) {
		public Vec3 at() { return new Vec3(x, y, z); }
		public double speed() { return Math.hypot(vx, vz); }
		public double off(State o) { return Math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z)); }
		public double vOff(State o) { return Math.sqrt((vx - o.vx) * (vx - o.vx) + (vy - o.vy) * (vy - o.vy) + (vz - o.vz) * (vz - o.vz)); }
	}
	public static State of(LocalPlayer p) { Vec3 v = p.getDeltaMovement(); return new State(p.getX(), p.getY(), p.getZ(), v.x, v.y, v.z, p.onGround(), p.isCrouching(), p.isSprinting(), p.isInWater(), p.onClimbable(), p.horizontalCollision, p.getEyeHeight()); }
	/** The movement keys that are down now. */
	public static int keys(Minecraft mc) { var o = mc.options; return (o.keyUp.isDown() ? F : 0) | (o.keyDown.isDown() ? B : 0) | (o.keyLeft.isDown() ? L : 0) | (o.keyRight.isDown() ? R : 0) | (o.keyJump.isDown() ? JUMP : 0) | (o.keyShift.isDown() ? SNEAK : 0) | (o.keySprint.isDown() ? SPRINT : 0); }
	/** The keys for a world direction with this camera direction, the same choice as Printer.steer. */
	public static int toward(double x, double z, float yaw, boolean run) { int s = (int) Math.rint(net.minecraft.util.Mth.wrapDegrees(Math.toDegrees(Math.atan2(-x, z)) - yaw) / 45), n = Math.abs(s); return (n <= 1 ? F : 0) | (n >= 3 ? B : 0) | (s >= 1 && s <= 3 ? R : 0) | (s <= -1 && s >= -3 ? L : 0) | (run && n <= 1 ? SPRINT : 0); }

	private final Minecraft mc; private final ClientLevel level; private final Body a, b, r, c;
	public Model(Minecraft mc) { this.mc = mc; level = mc.level; a = new Body(mc); b = new Body(mc); r = new Body(mc); c = new Body(mc); }
	boolean fits(Minecraft mc) { return mc.level == level; }

	/** Start from the real character as it is now. */
	public Model now() { copy(mc.player, a); return this; }
	/** Start from somewhere else, standing still: for planning a way that is still ahead. */
	public Model at(Vec3 p, Vec3 v, boolean ground) { copy(mc.player, a); a.teleport(p, v, ground); if (ground && v == Vec3.ZERO) for (int i = 0; i < 2; i++) a.run(0, mc.player.getYRot(), mc.player.getXRot()); return this; } // two ticks of standing: the first gives it the pull downwards, the second the floor
	public State state() { return of(a); }
	/** Forecast from the loaded world only. Never advances the real level. */
	public List<String> machine(BlockPos target) {
		return Forecast.inspect(level,target,mc.player.getMainHandItem(),mc.player.getDirection());
	}
	public List<Forecast.Blast> explosions(){return Forecast.nearby(level,mc.player.position());}
	public Forecast.Cart cart(BlockPos rail,net.minecraft.core.Direction direction,double speed,int ticks){
		return Forecast.rail(level,rail,direction,speed,ticks);
	}
	/** So deep it may go down in one step: 3 blocks do no harm, but only where the way was planned over that very drop. */ double fall=2.9;
	String danger(int keys){
		var player=mc.player;
		if(player.isInLava())return "in lava";
		if(!player.onGround()||keys==0)return "";
		now();double start=player.getY();
		for(int n=0;n<17;n++){
			var state=step(n<4?keys:0,player.getYRot(),player.getXRot());
			var p=BlockPos.containing(state.x,state.y+.05,state.z);
			if(!level.hasChunkAt(p))return "unloaded terrain";
			for(double x:new double[]{-.28,.28})for(double z:new double[]{-.28,.28}){
				var q=BlockPos.containing(state.x+x,state.y+.05,state.z+z);
				if(!level.hasChunkAt(q))return "unknown edge";
				if(level.getFluidState(q).is(net.minecraft.tags.FluidTags.LAVA)||level.getFluidState(q.below()).is(net.minecraft.tags.FluidTags.LAVA))return "lava ahead";
				if(Planner.harms(level.getBlockState(q),level.getBlockState(q.below())))return "hazard ahead";
			}
			if(state.water||state.climb)return "";
			if(start-state.y>fall)return "unsafe drop";
			if(n>=4&&state.ground)return "";
		}
		return "";
	}
	/** One tick with these keys. */
	public State step(int keys, float yaw, float pitch) { a.run(keys, yaw, pitch); return of(a); }
	public State step(int keys, float yaw) { return step(keys, yaw, mc.player.getXRot()); }
	/** Remembers the place in the rollout, so that another choice can be tried from there. */
	public Model mark() { copy(a, b); return this; }
	public Model back() { copy(b, a); return this; }
	/** A second place to come back to, for a search inside a search. */
	Model mark2() { copy(a, c); return this; }
	Model back2() { copy(c, a); return this; }
	/** Ticks a slide may take until it is over: about 9 on stone, 36 on ice. rest() ends by itself as soon as it lies still. */
	static final int SLIDE = 40;
	/** Where it comes to rest with no keys (or just crouch) from the present place of the rollout. Falls to the next floor. At most "max" ticks. The rollout itself stays where it is. */
	public State rest(int keys, float yaw, int max) { copy(a, r); State s = of(a); for (int i = 0; i < max; i++) { r.run(keys & SNEAK, yaw, mc.player.getXRot()); s = of(r); if (s.ground && s.speed() < .003) break; } return s; }

	/** How long a way takes, in ticks, walked the way the Printer does: straight to each corner, sprinting if asked (with jumps on stretches of more than 8 blocks), a stop at the end. Takes about 0.1 ms per tick of way. -1: it does not get there. Ladders, gaps and water need Moves. */
	public int ticks(Vec3 from, List<Vec3> corners, boolean run) {
		at(from, Vec3.ZERO, true); int n = 2, i = 0, leg = -1; boolean hop = false; State s = state(), was = s; // 2: the Printer waits that long at the end
		for (int stuck = 0; i < corners.size(); n++) {
			Vec3 to = corners.get(i); boolean last = i == corners.size() - 1; double dx = to.x - s.x, dz = to.z - s.z, d = Math.hypot(dx, dz);
			if (leg != i) { leg = i; hop = run && d > 8; } if (!last && d < .35 || last && d < .3 && s.speed() < .05) { i++; n--; continue; }
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)); int k = F | (run && d > 1.4 ? SPRINT : 0) | (to.y - s.y > .6 && d < 1.6 || hop && d > (s.ground ? 4.4 : 6.5) && s.speed() > .12 ? JUMP : 0);
			if (last) { State r = rest(0, yaw, 12); if ((r.x - s.x) * dx + (r.z - s.z) * dz >= d * d - .05 * d) k = 0; if (d < .4 && s.ground && Math.hypot(to.x - r.x, to.z - r.z) < .2) { i++; n--; continue; } }
			s = step(k, yaw, 18); stuck = s.at().distanceToSqr(was.at()) < 1e-5 ? stuck + 1 : 0; was = s; if (stuck > 20 || n > 4000) return -1;
		}
		return n;
	}

	// ---- the second body ----
	private static final class Keys extends ClientInput {
		int next;
		@Override public void tick() { set(next); }
		void set(int k) { keyPresses = new Input((k & F) != 0, (k & B) != 0, (k & L) != 0, (k & R) != 0, (k & JUMP) != 0, (k & SNEAK) != 0, (k & SPRINT) != 0); moveVector = new Vec2(axis(k & L, k & R), axis(k & F, k & B)).normalized(); }
		private static float axis(int p, int m) { return p != 0 == (m != 0) ? 0 : p != 0 ? 1 : -1; }
		void like(ClientInput o) { keyPresses = o.keyPresses; moveVector = o.getMoveVector(); }
	}
	/** The game's own player class; only what would be heard, seen, sent or pushed is switched off. */
	private static final class Body extends McBody {
		final Keys keys = new Keys();
		Body(Minecraft mc) {
			super(mc);
			input = keys; try { ((List<?>) SOUNDS.get(this)).clear(); } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
		}
		void wear(EquipmentSlot s, net.minecraft.world.item.ItemStack i) { equipment.set(s, i); } // not setItemSlot: that one makes a sound
		void run(int k, float yaw, float pitch) { setYRot(yaw); setXRot(pitch); keys.next = k; once(); }
		void teleport(Vec3 p, Vec3 v, boolean ground) { setPos(p); setOldPosAndRot(); setDeltaMovement(v); setOnGround(ground); fallDistance = 0; keys.set(0); setSprinting(false); }
		@Override protected boolean isControlledCamera() { return true; }
		@Override public void playSound(SoundEvent s, float v, float p) {}
		@Override public boolean canSpawnSprintParticle() { return false; }
		@Override protected void doWaterSplashEffect() {}
		@Override protected boolean updateIsUnderwater() { return wasUnderwater = isEyeInFluid(net.minecraft.tags.FluidTags.WATER); } // the player class without the diving sound
		@Override protected void pushEntities() {}
		@Override protected void tickEffects() {}
		@Override public void onUpdateAbilities() {}
		@Override public void setAsInsidePortal(Portal p, BlockPos at) {}
		@Override public boolean tryToStartFallFlying() { return false; }
		@Override public boolean isSteppingCarefully() { return super.isSteppingCarefully() || getBlockStateOn().getBlock() instanceof RedStoneOreBlock; } // ore lights up under real feet only
		@Override public void sendOpenInventory() {}
	}
	private static final List<Field> PLAIN = new ArrayList<>(); private static final Field SOUNDS, ITEMS, EFFECTS;
	static {
		try {
			SOUNDS = open(LocalPlayer.class, "ambientSoundHandlers"); ITEMS = open(SynchedEntityData.class, "itemsById"); EFFECTS = open(LivingEntity.class, "activeEffects");
			Set<String> not = Set.of("id", "levelCallback", "portalProcess");
			for (Class<?> c = LocalPlayer.class; c != Object.class; c = c.getSuperclass()) for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()) && plain(f.getType()) && !not.contains(f.getName())) { f.setAccessible(true); PLAIN.add(f); }
		} catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}
	private static Field open(Class<?> c, String n) throws ReflectiveOperationException { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; }
	/** Values that can be shared: nothing in them changes after they are made. */
	static boolean plain(Class<?> t) { return t.isPrimitive() || t.isEnum() || t == Vec3.class || t == BlockPos.class || t == net.minecraft.world.level.ChunkPos.class || t == AABB.class || t == Optional.class || t == EntityDimensions.class || t == net.minecraft.world.level.block.state.BlockState.class; }

	@SuppressWarnings("unchecked") private static void copy(LocalPlayer from, Body to) {
		try {
			Object[] x = (Object[]) ITEMS.get(from.getEntityData()), y = (Object[]) ITEMS.get(to.getEntityData()); for (int i = 0; i < x.length; i++) if (x[i] != null) ((SynchedEntityData.DataItem<Object>) y[i]).setValue(((SynchedEntityData.DataItem<Object>) x[i]).getValue());
			((Map<?, ?>) VALUES.get(to.getAttributes())).keySet().retainAll(((Map<?, ?>) VALUES.get(from.getAttributes())).keySet()); // the game makes an attribute when it is first changed; one that the real character does not have yet must not keep what a plan left in it
			to.getAttributes().assignAllValues(from.getAttributes());
			var fx = (Map<Object, net.minecraft.world.effect.MobEffectInstance>) EFFECTS.get(from); var gx = (Map<Object, net.minecraft.world.effect.MobEffectInstance>) EFFECTS.get(to); gx.clear(); gx.putAll(fx); // tickEffects is off, so they are only read
			to.fluids(from);
			to.getAbilities().apply(from.getAbilities().pack()); to.getFoodData().setFoodLevel(from.getFoodData().getFoodLevel());
			for (EquipmentSlot s : EquipmentSlot.values()) if (s != EquipmentSlot.MAINHAND && s.getType() != EquipmentSlot.Type.ANIMAL_ARMOR) { var i = from.getItemBySlot(s); if (!net.minecraft.world.item.ItemStack.matches(i, to.getItemBySlot(s))) to.wear(s, i.copy()); }
			to.getInventory().setSelectedSlot(from.getInventory().getSelectedSlot()); var hand = from.getMainHandItem(); if (!net.minecraft.world.item.ItemStack.matches(hand, to.getMainHandItem())) to.getInventory().setItem(from.getInventory().getSelectedSlot(), hand.copy());
			for (Field f : PLAIN) f.set(to, f.get(from)); // last: the steps above refresh sizes
			USING.set(to, ((net.minecraft.world.item.ItemStack) USING.get(from)).copy()); to.keys.like(from.input);
		} catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
	private static final Field USING, VALUES;
	static {
		try { USING = open(LivingEntity.class, "useItem"); VALUES = open(net.minecraft.world.entity.ai.attributes.AttributeMap.class, "attributes"); } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}

}
