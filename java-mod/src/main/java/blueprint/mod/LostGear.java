package blueprint.mod;

import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.*;
import blueprint.mod.core.run.Fallen.Piece;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.phys.AABB;

/**
 * After a death: back to the place for what was dropped there, armour on, and then the job goes on. Only between a death and a job that goes on by itself afterwards; without such a job it does nothing.
 * Whether it is worth the way and the danger is decided by Fallen.
 */
final class LostGear {
	private LostGear() {}
	private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static final Fallen.Carried carried = new Fallen.Carried();
	private static volatile Fallen lost;
	/** begun: the trip runs or ran. ended: it came to its own end. atLight: not before it is light again. */
	private static volatile boolean ended, atLight;
	private static boolean dead, begun, looked;
	private static Object level;

	static void forget() { lost = null; begun = atLight = false; }

	// ---- game thread ----
	/** Every client tick. */
	static void tick(Minecraft mc) {
		var p = mc.player;
		if (p == null || mc.level == null) return;
		if (level != mc.level) { level = mc.level; dead = false; forget(); }
		if (!p.isAlive()) {
			if (!dead) died(mc);
			dead = true;
		} else {
			dead = false;
			if (lost != null && !goesOn()) forget();
			if (Mind.now() % 5 == 0 && BlueprintMod.busy() && !p.isCreative()) carried.see(Mind.now(), world(mc), Recall.cell(p.blockPosition()), pieces(mc));
		}
		Fallen f = lost;
		if (f != null) f.tick(mc.level.hasChunkAt(Recall.pos(f.at)));
	}
	/** A job runs, or waits to go on after the death. */
	private static boolean goesOn() { return BlueprintMod.respawn || Tasks.running || Workflow.active() || begun && BlueprintMod.printer.on(); }
	private static void died(Minecraft mc) {
		begun = looked = atLight = false;
		lost = Fallen.again(lost, carried.died(Mind.now(), cause(mc)));
		Fallen f = lost;
		if (f != null) BlueprintMod.LOG.info("died at {} by {}: {} things lie there{}", f.at, f.cause.isEmpty() ? "?" : f.cause, f.missing(), f.over() == null ? "" : ", " + f.over());
	}
	private static String cause(Minecraft mc) {
		var p = mc.player;
		if (p.getY() < mc.level.getMinY()) return "void";
		if (p.isInLava()) return "lava";
		if (mc.level.getBlockState(p.blockPosition()).getBlock() instanceof BaseFireBlock) return "fire";
		DamageSource d = p.getLastDamageSource();
		Entity by = d == null ? null : d.getEntity();
		return by == null ? "" : BuiltInRegistries.ENTITY_TYPE.getKey(by.getType()).toString();
	}
	/** Asked where a job would go on after a death. True: not yet, first the things that were lost. The character is alive and stands on the ground, no screen is open. */
	static boolean before(Minecraft mc) {
		if (begun && BlueprintMod.printer.on()) return true;
		if (begun && !ended) { // somebody stopped it: then the job does not go on either
			forget();
			BlueprintMod.respawn = false;
			if (Tasks.running) { Tasks.pause(); Tasks.status = BlueprintMod.printer.status; }
			return true;
		}
		begun = false;
		Fallen f = lost;
		if (f == null || atLight && f.over() == null && mc.level.isDarkOutside()) return false;
		if (!looked) { // the game may be set to keep everything, or the server gave it back
			looked = true;
			counts(mc).forEach(f::found);
		}
		if (f.over() != null || Tasks.running && Tasks.radius > 0 && Tasks.home != null && Tasks.dist(Tasks.home, Recall.pos(f.at)) > Tasks.radius) { forget(); return false; }
		ended = atLight = false;
		begun = BlueprintMod.printer.errand(null, LostGear::run);
		if (!begun) forget();
		else if (Tasks.running) Tasks.status = "Back for what was dropped";
		return begun;
	}
	private static String world(Minecraft mc) { return mc.level.dimension().identifier().toString(); }
	private static List<ItemStack> all(Minecraft mc) {
		var p = mc.player;
		List<ItemStack> l = new ArrayList<>(p.getInventory().getNonEquipmentItems());
		for (EquipmentSlot s : WORN) l.add(p.getItemBySlot(s));
		l.add(p.getOffhandItem());
		l.removeIf(ItemStack::isEmpty);
		return l;
	}
	private static List<Piece> pieces(Minecraft mc) {
		List<Piece> l = new ArrayList<>();
		for (ItemStack s : all(mc)) {
			int with = 0;
			boolean vanishes = false;
			for (var e : s.getEnchantments().entrySet()) {
				with++;
				vanishes |= e.getKey().getRegisteredName().equals("minecraft:vanishing_curse");
			}
			if (!vanishes) l.add(new Piece(BlueprintAccounting.id(s.getItem()), s.getCount(), s.isDamageableItem() ? 1 - s.getDamageValue() / (double) s.getMaxDamage() : 1, with));
		}
		return l;
	}
	private static Map<String, Integer> counts(Minecraft mc) {
		Map<String, Integer> m = new HashMap<>();
		for (ItemStack s : all(mc)) m.merge(BlueprintAccounting.id(s.getItem()), s.getCount(), Integer::sum);
		return m;
	}

	// ---- worker thread ----
	private static String run(Printer.Job j) {
		Fallen f = lost;
		if (f == null) return "nothing was lost";
		boolean whole = false;
		try {
			String end = fetch(j, f);
			whole = true;
			BlueprintMod.LOG.info("lost gear: {}", end);
			return end;
		} finally { // also when it ended itself (low health and the like): what has to be done then, the job that follows does
			j.gather.enough = null;
			if (!j.dead) over(j, f, whole);
		}
	}
	/** later: when only the dark is in the way and nobody loads the place meanwhile, it stays in mind until it is light. */
	private static void over(Printer.Job j, Fallen f, boolean later) {
		if (lost != f) return;
		atLight = later && f.more() && j.level.isDarkOutside() && !j.level.hasChunkAt(Recall.pos(f.at));
		if (!atLight) lost = null;
		ended = true;
	}
	private static String fetch(Printer.Job j, Fallen f) {
		j.shopping = j.caring = false;
		j.home = j.feet();
		j.survival.active = j.gather.busy = true;
		Planner.seen = j.sight::knows;
		BlockPos place = Recall.pos(f.at);
		Fallen.Choice c = decide(j, f, true);
		if (c.what() == Fallen.Do.GO_AFTER_PREPARING) {
			j.say("back for the gear", "first what the chests have");
			j.restock();
			double way = 2 * blocks(j, f) / pace(j);
			j.survival.prepareOnce(Loadout.Trip.SURFACE, Rations.Work.GATHER, way + 60, way);
			c = decide(j, f, false);
		}
		j.say("lost gear", c.what() + ": " + c.why());
		if (c.what() == Fallen.Do.LEAVE) return "left what was dropped: " + c.why();
		f.trip();
		Mind.Run timed = Mind.begin("fetch lost gear", "", j.age);
		j.gather.enough = () -> f.late(blocks(j, f), pace(j), j.level.hasChunkAt(place), 0);
		Map<String, Integer> bag = counts(j.mc); // some of it is picked up in passing
		String no = j.gather.journey(place, 3);
		j.gather.enough = null;
		BlockPos home = j.home;
		if (!no.isEmpty() && f.over() == null && blocks(j, f) < 48 && j.reach(place)) no = ""; // a jump, a climb or a swim
		j.home = home;
		int had = f.missing();
		if (blocks(j, f) < 16) pick(j, f, bag);
		if (BlueprintMod.care.armour() && !j.mc.player.isCreative() && j.piece() != null) j.armour();
		int got = had - f.missing();
		timed.end(got > 0, got, 0, j.age);
		if (got == 0 && !no.isEmpty()) {
			if (f.late(blocks(j, f), pace(j), j.level.hasChunkAt(place), 0) == null) j.gather.backHome(); // no way there: not left standing somewhere on it. When only the time was over, the job goes on from here
			return "did not get to what was dropped: " + no;
		}
		return "picked up " + got + " of " + had + " dropped things";
	}
	/** The things of the list that lie there, the nearest first, until none is left that can be got. Whether the time is over is seen by what lies there. */
	private static void pick(Printer.Job j, Fallen f, Map<String, Integer> had) {
		had = book(j, f, had);
		Set<Integer> not = new HashSet<>();
		for (int n = 0, none = 0; n < 60 && none < 4 && f.missing() > 0; n++) {
			ItemEntity best = null;
			for (ItemEntity e : j.level.getEntitiesOfClass(ItemEntity.class, new AABB(Recall.pos(f.at)).inflate(12, 8, 12), e -> e.isAlive() && !not.contains(e.getId()) && f.wants(BlueprintAccounting.id(e.getItem().getItem()))))
				if (best == null || e.distanceToSqr(j.mc.player) < best.distanceToSqr(j.mc.player)) best = e;
			if (best == null) { none++; j.ticks(5); continue; }
			none = 0;
			if (!j.gather.collect(best.blockPosition())) not.add(best.getId());
			had = book(j, f, had);
		}
		j.ticks(3);
		book(j, f, had);
	}
	/** What came into the bag since the last look is found. */
	private static Map<String, Integer> book(Printer.Job j, Fallen f, Map<String, Integer> had) {
		Map<String, Integer> now = counts(j.mc);
		now.forEach((id, n) -> { int more = n - had.getOrDefault(id, 0); if (more > 0) f.found(id, more); });
		return now;
	}

	private static double pace(Printer.Job j) { return j.feel().gait() > 0 ? 5 : 4; }
	/** Up and down counts double. */
	private static double blocks(Printer.Job j, Fallen f) {
		BlockPos me = j.feet(), to = Recall.pos(f.at);
		return Tasks.dist(me, to) + 2 * Math.abs(me.getY() - to.getY());
	}
	private static Fallen.Choice decide(Printer.Job j, Fallen f, boolean mayPrepare) {
		var p = j.mc.player;
		int food = 0;
		for (ItemStack s : j.bag()) if (!s.isEmpty() && Care.plain(s)) food += 4 * s.getCount();
		// the dark is not a limit here but a part of the danger: what lies there does not wait
		double reach = Explore.limit(p.getHealth(), p.getFoodData().getFoodLevel(), food, 1e9, j.miner.pick.plugCount() >= 10, pace(j), 1000).blocks();
		double guard = guard(p.getArmorValue() / 20.0, j.find(LostGear::weapon) >= 0), ready = guard;
		if (mayPrepare && j.supply.any()) {
			boolean armour = false, weapon = false;
			for (Item i : j.supply.known()) {
				ItemStack s = new ItemStack(i);
				weapon |= weapon(s);
				for (EquipmentSlot at : WORN) armour |= p.getItemBySlot(at).isEmpty() && Care.guard(s, at) > 0;
			}
			ready = Math.min(1, Math.max(guard, guard(armour ? Math.max(.5, p.getArmorValue() / 20.0) : p.getArmorValue() / 20.0, weapon || j.find(LostGear::weapon) >= 0)));
		}
		boolean better = ready > guard + .05 || mayPrepare && food == 0 && j.supply.any();
		List<Piece> now = pieces(j.mc);
		var here = new Fallen.Here(world(j.mc), blocks(j, f), pace(j), j.level.hasChunkAt(Recall.pos(f.at)), j.level.isDarkOutside(), reach,
			Recall.memory().dangerNear(Recall.world(j), f.at, 24, System.currentTimeMillis()), guard, ready, better ? 60 : Double.NaN, Fallen.worth(now, each(j, f, now)));
		return f.decide(here, each(j, f, now));
	}
	private static boolean weapon(ItemStack s) { var u = Care.use(s); return u == Loadout.Use.WEAPON || u == Loadout.Use.AXE; }
	private static double guard(double armour, boolean weapon) { return .6 * armour + (weapon ? .4 : 0); }
	private static Map<String, Double> costs = Map.of();
	private static Fallen costsOf;
	/** Seconds to make or gather one again, as the planner of the kitchen reckons. */
	private static java.util.function.ToDoubleFunction<String> each(Printer.Job j, Fallen f, List<Piece> now) {
		Set<String> ids = new TreeSet<>(f.ids());
		for (Piece p : now) ids.add(p.id());
		if (costsOf != f || !costs.keySet().containsAll(ids)) {
			costs = Kitchen.costs(ids, GameBook.of(j), j.survival::effort, j::breathe);
			costsOf = f;
		}
		return id -> costs.getOrDefault(id, Double.NaN);
	}
}
