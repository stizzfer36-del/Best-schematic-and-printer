package blueprint.mod.core.plan;

import static blueprint.mod.core.Check.*;
import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Batches.Spot;
import blueprint.mod.core.plan.Restore.*;
import java.util.*;

/** Batches, Coming, Salvage and Restore. */
public final class BuildChoicesTest {
	static Found found(State s, boolean settable, boolean natural, boolean own) { return new Found(s, settable, true, natural, own, false, true, ""); }
	static Fix fix(State s, boolean settable, boolean natural, boolean own, boolean extras) { return Restore.decide(found(s, settable, natural, own), extras).fix(); }
	public static void main(String[] a) {
		// ---- one material and one stop do as much as they can ----
		Spot far = new Spot(0, 0, 0, 1, 10, 5); List<Spot> l = new ArrayList<>(List.of(far)); for (int i = 0; i < 6; i++) l.add(new Spot(i, 0, 3, 0, 10, 5));
		same(0, l.get(Batches.pick(l, 0, 0b11)).item(), "six of what is in hand, as near: before one of another kind"); same(0, l.get(Batches.pick(l, -1, 0)).item(), "a whole row for one trip into the backpack");
		same(0, Batches.pick(List.of(far, new Spot(0, 0, 1, 0, 10, 5)), 1, 0b11), "the first one is in hand: stays"); same(0, Batches.pick(List.of(far), 0, 1), "no choice");
		List<Spot> out = new ArrayList<>(List.of(far)); for (int i = 0; i < 6; i++) out.add(new Spot(i, 0, 3, 0, 8, 5)); same(0, Batches.pick(out, 0, 0b11), "never two steps nearer to the way out"); out.clear(); out.add(far); for (int i = 0; i < 6; i++) out.add(new Spot(i, 0, 30, 0, 10, 12)); same(0, Batches.pick(out, 0, 0b11), "never far off");
		same(0, Batches.pick(List.of(far, new Spot(0, 0, 1, 1, 10, 5), new Spot(5, 0, 5, 2, 10, 5)), 2, 0b10), "about as good: the old order"); 
		that(Batches.stance(8, 3, 0, 0) > Batches.stance(8, 3, 3, 0) && Batches.stance(8, 3, 3, 0) > Batches.stance(8, 3, 0, 1), "fewer changes, and above all fewer trips into the backpack"); near(9 / (3 * 4.0 + 40 + 20), Batches.stance(8, 3, 0, 0), 1e-12, "one material: the old number"); that(Batches.stance(12, 3, 1, 0) > Batches.stance(6, 3, 0, 0), "more work beats one change");
		that(Batches.later(true, true, false) < Batches.later(false, true, false) && Batches.later(false, true, false) < Batches.later(false, true, true) && Batches.later(false, true, true) < Batches.later(false, false, false), "hand, hotbar, what comes next, backpack"); that(!Batches.bit(-1L, 70) && !Batches.bit(-1L, -1) && Batches.bit(1L << 63, 63), "bits");
		// ---- the hotbar ----
		List<String> order = new ArrayList<>(); for (int i = 0; i < 40; i++) order.add(i < 20 ? "stone" : i % 2 == 0 ? "glass" : "planks"); order.add("lamp");
		same(List.of("stone", "glass"), Coming.first(order, 2), "what comes soon first"); same(4, Coming.first(order, 8).size(), "all of them"); same(List.of(), Coming.first(List.of(), 8), "nothing to do"); order.add(0, "door"); that(Coming.first(order, 8).contains("door"), "a single one that is next");
		List<Coming.Slot<String>> bar = new ArrayList<>(List.of(new Coming.Slot<>("pickaxe", false, false), new Coming.Slot<>("stone", false, true), new Coming.Slot<>("wool", false, true), new Coming.Slot<>("lamp", false, true), new Coming.Slot<>("bread", false, false)));
		same(2, Coming.giveUp(bar, order, 32, Set.of()), "what is not needed at all"); same(3, Coming.giveUp(bar, order, 32, Set.of("wool")), "then what comes late"); same(-1, Coming.giveUp(bar, order, 64, Set.of("wool")), "everything is needed soon, and tools stay"); bar.add(new Coming.Slot<>(null, true, false)); same(5, Coming.giveUp(bar, order, 32, Set.of()), "an empty place");
		// ---- what the ground gives ----
		same(Map.of("minecraft:cobblestone", 90, "minecraft:dirt", 27), Salvage.yield(Map.of("minecraft:stone", 80, "minecraft:cobblestone", 20, "minecraft:grass_block", 10, "minecraft:dirt", 20, "minecraft:oak_leaves", 50, "minecraft:short_grass", 9)), "stone, dirt and what gives nothing"); same("minecraft:raw_iron", Salvage.of("minecraft:deepslate_iron_ore").item(), "ore"); that(Salvage.of("minecraft:ice").item() == null && Salvage.of("minecraft:infested_stone").item() == null, "gives nothing"); same("minecraft:oak_log", Salvage.of("minecraft:oak_log").item(), "itself");
		for (String s : List.of("glass", "red_stained_glass", "lime_stained_glass_pane", "glass_pane", "ice", "glowstone", "sea_lantern", "bookshelf", "ender_chest", "oak_leaves")) that(!Salvage.itself("minecraft:" + s), s); that(Salvage.itself("minecraft:oak_planks") && Salvage.itself("minecraft:tinted_glass") && Salvage.itself("minecraft:chest"), "these come back"); same("minecraft:obsidian", Salvage.of("minecraft:ender_chest").item(), "obsidian");
		same(Map.of("a", 5, "c", 1), Salvage.rest(Map.of("a", 10, "b", 3, "c", 1), Map.of("a", 5, "b", 9)), "what is left to get");
		// ---- repair ----
		same(Fix.NOTHING, fix(State.RIGHT, false, false, true, true), "right"); same(Fix.PLACE, fix(State.MISSING, false, true, false, false), "missing"); same(Fix.SET, fix(State.TURNED, true, false, true, false), "a click sets it"); same(Fix.REPLACE, fix(State.TURNED, false, false, true, false), "wrong way round"); same(Fix.UNSEEN, fix(State.UNSEEN, false, false, false, true), "not loaded is not missing");
		same(Fix.REPLACE, fix(State.WRONG, false, true, false, false), "ground in the way"); same(Fix.REPLACE, fix(State.WRONG, false, false, true, false), "a kind the blueprint uses"); same(Fix.LEAVE, fix(State.WRONG, false, false, false, true), "somebody's block stays, asked or not"); same(Fix.LEAVE, fix(State.EXTRA, false, false, true, false), "extras stay"); same(Fix.LEAVE, fix(State.EXTRA, false, true, false, false), "a hill beside it stays too"); same(Fix.CLEAR, fix(State.EXTRA, false, false, false, true), "unless asked");
		same(Fix.LEAVE, Restore.decide(new Found(State.EXTRA, false, true, false, false, true, true, ""), true).fix(), "a chest never goes"); same("water beside it", Restore.decide(new Found(State.WRONG, false, true, true, false, false, true, "water beside it"), false).why(), "risk is named"); same(Fix.LEAVE, Restore.decide(new Found(State.WRONG, false, true, true, false, false, false, ""), true).fix(), "bedrock"); same(Fix.LEAVE, Restore.decide(new Found(State.TURNED, false, false, true, true, false, true, ""), true).fix(), "nothing is taken out that cannot be put back"); same(Fix.LEAVE, Restore.decide(new Found(State.MISSING, false, false, false, false, false, true, ""), false).fix(), "missing, and no hand can place it");
		List<Cell> o = Restore.out(List.of(new Cell(0, 60, 0), new Cell(9, 70, 0), new Cell(1, 69, 0), new Cell(5, 70, 0)), new Cell(0, 64, 0)); same(List.of(new Cell(1, 69, 0), new Cell(5, 70, 0), new Cell(9, 70, 0), new Cell(0, 60, 0)), o, "from the top, the nearest next"); same(List.of(), Restore.out(List.of(), new Cell(0, 0, 0)), "none");
		same("3 missing, 1 left alone", Restore.line(Map.of(Fix.PLACE, 3, Fix.LEAVE, 1, Fix.NOTHING, 99)), "line"); same("nothing to repair", Restore.line(Map.of(Fix.NOTHING, 5)), "all right");
		done(BuildChoicesTest.class);
	}
}
