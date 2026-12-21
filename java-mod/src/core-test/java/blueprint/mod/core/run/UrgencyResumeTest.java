package blueprint.mod.core.run;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.run.Resume.*;
import blueprint.mod.core.run.Urgency.*;
import java.util.*;

public final class UrgencyResumeTest {
	static State s(boolean wet, int air, boolean lava, boolean fire, double fall, double hp, boolean foe, int food) { return new State(wet, air, lava, false, fire, fall, hp, 20, foe, food, false); }
	public static void main(String[] a) {
		same(Danger.AIR, Urgency.first(s(true, 50, true, true, 9, 2, true, 0), Danger.NONE), "breath before everything");
		same(Danger.LAVA, Urgency.first(s(false, 300, true, true, 9, 2, true, 0), Danger.NONE), "then lava");
		same(Danger.FIRE, Urgency.first(s(false, 300, false, true, 9, 2, true, 0), Danger.NONE), "then fire");
		same(Danger.FALL, Urgency.first(s(false, 300, false, false, 9, 2, true, 0), Danger.NONE), "then a fall");
		same(Danger.LOW_HEALTH, Urgency.first(s(false, 300, false, false, 0, 2, true, 0), Danger.NONE), "then health");
		same(Danger.ATTACKER, Urgency.first(s(false, 300, false, false, 0, 20, true, 0), Danger.NONE), "then the attacker");
		same(Danger.HUNGER, Urgency.first(s(false, 300, false, false, 0, 20, false, 5), Danger.NONE), "then food");
		same(Danger.NONE, Urgency.first(s(true, 250, false, false, 0, 20, false, 20), Danger.NONE), "breath enough");
		same(Danger.AIR, Urgency.first(s(true, 250, false, false, 0, 20, false, 20), Danger.AIR), "but it goes on up until the lungs are full");
		same(Danger.NONE, Urgency.first(s(false, 10, false, false, 0, 20, false, 20), Danger.AIR), "head out: done");
		same(Danger.LAVA, Urgency.first(new State(false, 300, false, true, false, 0, 20, 20, true, 20, false), Danger.NONE), "lava beside counts");
		that(Danger.AIR.before(Danger.FIRE) && !Danger.HUNGER.before(Danger.ATTACKER), "order");
		Order o = new Order();
		that(!o.change(s(false, 300, false, false, 0, 20, false, 20)), "nothing: keys stay");
		that(o.change(s(false, 300, false, false, 0, 20, true, 20)), "somebody comes: keys go up");
		that(!o.change(s(false, 300, false, false, 0, 20, true, 3)), "hungry too: still him");
		that(o.change(s(false, 300, true, false, 0, 20, true, 3)), "lava: keys go up again");
		same(2, o.changes(), "two changes");

		Work w = new Work(new Cell(1, 64, 1), "minecraft:stone", "minecraft:iron_pickaxe", new Cell(0, 64, 0));
		same(List.of(Step.AIM), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_pickaxe", true, new Cell(0, 64, 0), true, true, true), false), "all as before: aim and go on");
		same(List.of(Step.TAKE_TOOL, Step.AIM), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_sword", true, new Cell(0, 64, 0), true, true, true), false), "the sword is still in the hand");
		same(List.of(Step.WALK_BACK, Step.TAKE_TOOL, Step.AIM), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_sword", true, new Cell(9, 64, 0), false, true, true), false), "it was led away");
		same(List.of(Step.AIM), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_pickaxe", true, new Cell(1, 64, 0), true, true, true), false), "stands elsewhere but reaches it");
		same(List.of(Step.GIVE_UP), Resume.steps(w, new Now("minecraft:stone", "", false, new Cell(0, 64, 0), true, true, true), false), "the pickaxe is gone");
		same(List.of(Step.GIVE_UP), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_pickaxe", true, new Cell(9, 64, 0), false, true, false), false), "no way back");
		same(List.of(Step.GIVE_UP), Resume.steps(w, new Now("minecraft:stone", "minecraft:iron_pickaxe", true, new Cell(0, 64, 0), true, false, true), false), "not safe any more");
		same(List.of(Step.GIVE_UP), Resume.steps(w, new Now("minecraft:chest", "minecraft:iron_pickaxe", true, new Cell(0, 64, 0), true, true, true), false), "something else stands there");
		same(List.of(Step.GONE), Resume.steps(w, new Now("minecraft:air", "", false, new Cell(9, 64, 0), false, false, false), true), "a creeper did it");
		done(UrgencyResumeTest.class);
	}
}
