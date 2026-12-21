package blueprint.mod;

import blueprint.mod.api.PluginValues.Result;
import blueprint.mod.api.SurviveApi;
import blueprint.mod.api.WorkflowActions.Position;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;

/** Food, rest and safety, with Survival, Care and Fight. It never starts a fight: that is Fight's own decision, and only when the player switched it on. */
final class ApiSurvive implements SurviveApi {
	private final ApiContext c;
	private final ApiWorld world;
	ApiSurvive(ApiContext c, ApiWorld world) { this.c = c; this.world = world; }

	@Override public boolean eat() {
		Printer.Job j = c.act();
		int before = j.mc.player.getFoodData().getFoodLevel();
		j.eat();
		j.releaseAll();
		return j.mc.player.getFoodData().getFoodLevel() > before;
	}
	@Override public boolean eat(String id) {
		Printer.Job j = c.act();
		Item it = ApiKit.item(id);
		int i = j.find(s -> s.is(it) && Care.plain(s));
		if (i < 0 || j.mc.player.getFoodData().getFoodLevel() >= 20 || Mind.reserve.free(c.owner(), ApiKit.id(it), j.count(it)) < 1) return false;
		boolean ok = j.bite(it);
		j.releaseAll();
		return ok;
	}
	@Override public boolean huntFood() { return c.knowing(true, () -> c.j.survival.huntFood(true)); }
	@Override public Result hunt(int entityId) {
		Printer.Job j = c.act();
		if (!(ApiBody.entity(j, entityId) instanceof Animal a)) return ApiKit.no("no animal of that number");
		if (!j.survival.wild(a)) return ApiKit.no("not a wild animal for food: it is young, named, tame, kept, or too close to somebody or something made");
		boolean ok = c.knowing(true, () -> j.fight.forage(a, 240) && j.gather.collect(a.blockPosition()));
		return ok ? ApiKit.ok(1, "") : ApiKit.no("it got away, or there is nothing to hunt with");
	}
	@Override public void rest() { Printer.Job j = c.act(); if (j.home == null) j.home = j.feet(); j.rest(); j.releaseAll(); }
	@Override public boolean fights() { c.check(); return BlueprintMod.care.fight(); }
	@Override public Result guard(int ticks) {
		Printer.Job j = c.act();
		ApiKit.in(ticks, 1, 24000, "ticks");
		if (!BlueprintMod.care.fight()) return ApiKit.no("the player has switched fighting off");
		j.home = j.feet();
		int before = j.pr().fights.size();
		for (int n = 0; n < ticks; n++) {
			j.say("guard", "nobody near");
			j.tick();
			if (!BlueprintMod.care.fight()) return ApiKit.no("the player has switched fighting off");
			if (n % 40 == 0) { j.eat(); j.releaseAll(); }
		}
		return ApiKit.ok(j.pr().fights.size() - before, "fights: " + (j.pr().fights.size() - before));
	}
	@Override public List<String> missingFor(boolean underground, String want) {
		Printer.Job j = c.act();
		Item it = want == null || want.isBlank() ? null : ApiKit.item(want);
		Ore ore = it == null ? null : Ore.of(it);
		return List.copyOf(Ready.missing(j, underground ? Ready.Trip.UNDERGROUND : Ready.Trip.SURFACE, ore, it, ore == null && underground));
	}
	@Override public Position shelter(boolean roofed) {
		c.act();
		Sight s = c.sight();
		for (Position p : world.safePlaces(24, 2048)) {
			if (!roofed) return p;
			BlockPos b = ApiKit.at(p);
			if (c.mc.level.canSeeSky(b)) continue;
			for (int up = 2; up <= 12; up++) if (s.solid(b.above(up))) return p;
		}
		return null;
	}
	/** The same steps as Miner.clutch, which only runs while the miner is at work. */
	@Override public Result catchFall() {
		Printer.Job j = c.act();
		var p = j.mc.player;
		if (p.onGround() || p.isInWater()) return ApiKit.ok(0, "it is not falling");
		if (j.count(Items.WATER_BUCKET) == 0) return ApiKit.no("no water bucket");
		j.releaseAll();
		int slot = j.slotOf(Items.WATER_BUCKET);
		if (slot < 0) return ApiKit.no("the water bucket is not in the hotbar: there is no time to look for it");
		if (p.getInventory().getSelectedSlot() != slot) j.click(j.mc.options.keyHotbarSlots[slot]);
		boolean poured = false;
		for (int n = 0; n < 80 && !p.onGround() && !p.isInWater(); n++) {
			j.look(p.getYRot(), 90);
			if (!poured && p.getXRot() > 82 && j.mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && h.getDirection() == Direction.UP
				&& h.getBlockPos().getX() == p.getBlockX() && h.getBlockPos().getZ() == p.getBlockZ() && h.getLocation().distanceTo(p.getEyePosition()) < 4.4) { j.click(j.mc.options.keyUse); poured = true; }
			else j.tick();
		}
		if (!poured) return ApiKit.no("the ground came too soon");
		for (int n = 0; n < 20 && !p.onGround() && !p.isInWater(); n++) j.tick();
		boolean caught = p.isInWater();
		if (caught && j.select(Items.BUCKET)) {
			int had = j.count(Items.WATER_BUCKET);
			j.turn(p.getYRot(), 90, 10, 3);
			j.click(j.mc.options.keyUse);
			j.countChanged(Items.WATER_BUCKET, had, 10);
		}
		return caught ? ApiKit.ok(1, "") : ApiKit.no("the water came too late");
	}
}
