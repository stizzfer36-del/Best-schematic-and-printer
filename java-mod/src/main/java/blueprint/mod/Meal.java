package blueprint.mod;

import blueprint.mod.core.run.Inputs;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.HitResult;

/**
 * A meal while the feet go on: on a level stretch that is long enough, with the food in the hotbar already and nothing but air under the crosshair, so that the button does nothing else.
 * The game makes the walk slow while it chews, and still it gets further than standing. Whoever needs the hands takes them; then the meal is begun again later.
 * When no such stretch comes in time, or it is urgent, Job.eat() eats standing as before.
 */
final class Meal {
	/** Blocks still to go at least, ticks until the crosshair must be free, ticks for all of it, ticks a meal may be put off. */
	private static final double FAR = 4;
	private static final int FREE = 12, LONGEST = 70, WAITS = 400;
	private final Printer.Job j;
	private Inputs.Claim mine;
	private Item what;
	private int had, before = -1;
	private long began, bitAt, again, hungryAt = -1;
	Meal(Printer.Job j) { this.j = j; }

	boolean on() { return mine != null; }
	private ItemStack best() {
		var f = j.mc.player.getFoodData();
		if (!BlueprintMod.care.eat() || j.age - j.noFood < 600 || j.mc.player.isCreative()) return null;
		ItemStack s = Care.food(j.bag(), f.getFoodLevel(), f.getSaturationLevel(), j::needed);
		return s != null && Care.hungry(s, f.getFoodLevel(), j.mc.player.getHealth(), j.mc.player.getMaxHealth()) && j.slotOf(s.getItem()) >= 0 ? s : null;
	}
	/** Hungry, but it can wait for a walk: healthy, still able to run, and not put off for too long yet. */
	boolean soon() {
		var p = j.mc.player;
		if (best() == null) { hungryAt = -1; return false; }
		if (hungryAt < 0) hungryAt = j.age;
		return p.getFoodData().getFoodLevel() > 7 && p.getHealth() >= p.getMaxHealth() && j.age - hungryAt < WAITS;
	}

	/** In every tick of a walk with no click lined up. rest: blocks to go before the hands are needed. */
	void step(double rest, List<BlockPos> path, int at) {
		if (mine != null) { chew(); return; }
		if (j.age < again || j.tapping() || j.actor != null) return; // on the way out of a danger or back to rest nobody walks slowly for a meal
		again = j.age + 10;
		if (before >= 0 && !j.fight.close()) restore(); // the last one was cut short
		var p = j.mc.player;
		if (rest < FAR || !p.onGround() || p.isInWater() || p.isUsingItem() || j.aloft || j.deck != null || j.raised > 0 || j.leaping || j.fight.close()) return;
		for (int i = at; i < Math.min(path.size(), at + 4); i++) if (path.get(i).getY() != j.feet().getY() || j.edge(path.get(i))) return;
		ItemStack s = best();
		if (s == null) return;
		mine = j.beside("meal on the way", (lost, by) -> cut(), Inputs.Channel.LOOK, Inputs.Channel.HAND_USE, Inputs.Channel.SLOT);
		if (mine == null) return;
		what = s.getItem();
		had = j.count(what);
		began = j.age;
		j.rested = j.age; // the walk leaves the view alone for some ticks
		int slot = j.slotOf(what), now = p.getInventory().getSelectedSlot();
		before = slot == now ? -1 : now;
		if (slot != now) j.as(mine, () -> j.tap(j.mc.options.keyHotbarSlots[slot]));
		j.say("eat on the way", new ItemStack(what).getHoverName().getString() + " at " + p.getFoodData().getFoodLevel() + " food");
	}

	private void chew() {
		var p = j.mc.player;
		var use = j.mc.options.keyUse;
		if (j.count(what) < had) { // eaten
			j.pr().eaten++;
			hungryAt = -1;
			BlueprintMod.LOG.info("care: ate {} on the way in {} ticks, now {} food", what, j.age - began, p.getFoodData().getFoodLevel());
			j.pr().track.unsure();
			end();
			return;
		}
		if (j.age - began > LONGEST) { again = j.age + 200; end(); return; }
		if (p.isUsingItem()) {
			mine.leave(Inputs.Channel.LOOK); // once it chews, the view is free
			if (j.age - bitAt > (BlueprintAccounting.id(what).endsWith("dried_kelp") ? 13 : 29)) j.pr().track.unsure(); // the server says when it is done, and then the feet are fast again
			return;
		}
		boolean free = p.getMainHandItem().is(what) && j.mc.hitResult != null && j.mc.hitResult.getType() == HitResult.Type.MISS;
		if (free) { bitAt = j.age; j.as(mine, () -> j.hold(use)); j.pr().track.unsure(); return; }
		j.as(mine, () -> { j.release(use); if (mine.has(Inputs.Channel.LOOK)) j.look(p.getYRot(), -12); }); // over whatever is ahead
		j.rested = j.age;
		if (j.age - began > FREE) { again = j.age + 60; end(); }
	}

	/** In every tick of the job: eaten up while the walk was busy with something else (a push, a step too far). The button would go on with whatever is under the crosshair. */
	void tick() { if (mine != null && j.count(what) < had) chew(); }
	/** The walk is over: what is begun is eaten up. */
	void finish() {
		if (mine != null && !j.mc.player.isUsingItem()) end();
		while (mine != null) { chew(); j.tick(); }
	}
	/** However the walk ended: nothing of it stays pressed. */
	void drop() {
		if (mine == null || j.dead) return;
		mine.close();
		mine = null;
		j.release(j.mc.options.keyUse);
	}
	/** Somebody else needs the hands. */
	private void cut() {
		if (mine != null) mine.close();
		mine = null;
		again = j.age + 60;
		j.release(j.mc.options.keyUse);
		j.pr().track.unsure();
	}
	private void end() {
		mine.close();
		mine = null;
		j.release(j.mc.options.keyUse);
		restore();
	}
	/** What was in the hand before, unless something else was taken since. */
	private void restore() {
		int slot = before;
		before = -1;
		if (slot >= 0 && j.mc.player.getMainHandItem().is(what) && !j.inventory) j.tap(j.mc.options.keyHotbarSlots[slot]);
	}
}
