package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Restore;
import blueprint.mod.core.plan.Stations;
import blueprint.mod.core.project.*;
import blueprint.mod.shop.Shopper;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** The last look at a build of a project: fills the checklist of core.project.Finish from the world, has the jobs added that can still help (repair, clearing up, a try), and clears up. In a job. */
final class Handover {
	private Handover() {}
	/** How far from the build its own dirt, tables and furnaces are looked for, and how many chests or doors are looked at. */
	private static final int NEAR = 16, GOALS = 400;

	/** FINISH. DONE with the verdict as its note, "goes on" while there is something left to do, or what is still open. */
	static String look(Printer.Job j, Tasks.Task t) {
		Project p = t.project;
		Work w = t.work;
		Placement pl = Projects.placement(j, Projects.spotOf(p, w));
		String no = go(j, pl);
		if (no != null) return no;
		Repair.Bill bill = Repair.bill(j.level, pl, false, s -> j.mc.player.isCreative() || Projects.digs(j, s), j::breathe);
		int wrong = bill.count(Restore.Fix.PLACE) + bill.count(Restore.Fix.SET) + bill.count(Restore.Fix.REPLACE);
		String farm = Commission.kind(pl, j::breathe);
		Own own = own(j, pl);
		var facts = new Finish.Facts(wrong, bill.left(), bill.count(Restore.Fix.UNSEEN), dirt(j, pl).size(), own.blocking().size(), own.going().size(), own.staying(), way(j, pl),
			Finish.tried(p, w, farm != null, Tasks.tryOut), Finish.said(p, w), p.spent > 0 ? "spent " + Shopper.money(p.spent) + (p.budget > 0 ? " of " + Shopper.money(p.budget + p.earned) : "") : "", p.pending > 0);
		Finish.Report r = Finish.judge(facts);
		String text = r.text();
		j.say("finished?", text);
		BlueprintMod.LOG.info("{}: {}", w, text);
		w.reason = text;
		List<Work> jobs = Finish.next(p, w, r, Tasks.tryOut ? farm : null);
		if (!jobs.isEmpty() && p.split(w, jobs)) return Tasks.AGAIN;
		if (r.done()) {
			t.note = text;
			return Tasks.DONE;
		}
		t.certain = true; // looking once more would show the same
		return text;
	}
	private static String go(Printer.Job j, Placement pl) {
		if (Projects.far(pl, j.feet()) > 24 && !Projects.travel(j, Projects.beside(pl), 8)) return "no way to " + pl.bp.name;
		j.home = j.feet();
		return null;
	}

	/** CLEAN: its own temporary blocks go, and the tables and furnaces that are in the way or are to come along. */
	static String clean(Printer.Job j, Tasks.Task t) {
		Placement pl = Projects.placement(j, Projects.spotOf(t.project, t.work));
		String no = go(j, pl);
		if (no != null) return no;
		j.survival.active = true; // the furnace is looked into like one of its own
		List<BlockPos> dirt = dirt(j, pl);
		dirt.sort(Comparator.comparingInt(b -> -b.getY()));
		if (!dirt.isEmpty()) {
			j.cleanup(dirt);
			j.gather();
		}
		Own own = own(j, pl);
		List<BlockPos> stations = new ArrayList<>(own.blocking());
		stations.addAll(own.going());
		int stay = 0;
		for (BlockPos b : stations) if (!take(j, b)) stay++;
		int left = dirt(j, pl).size();
		if (left + stay == 0) return Tasks.DONE;
		return (left > 0 ? left + " temporary blocks" : "") + (left > 0 && stay > 0 ? " and " : "") + (stay > 0 ? stay + " tables or furnaces" : "") + " could not be taken away" + (j.lookWhy.isEmpty() ? "" : ": " + j.lookWhy);
	}
	/** One of its own tables or furnaces, back into the bag. What a furnace still holds comes out first. */
	private static boolean take(Printer.Job j, BlockPos b) {
		Block kind = j.level.getBlockState(b).getBlock();
		if (kind == Blocks.FURNACE) {
			if (!j.survival.open(b, FurnaceMenu.class)) return false;
			boolean empty = true;
			try {
				var m = j.mc.player.containerMenu;
				for (int i = 0; i < 3; i++) {
					if (!m.getSlot(i).getItem().isEmpty()) j.survival.click(i, 0, ContainerInput.QUICK_MOVE);
					empty &= m.getSlot(i).getItem().isEmpty();
				}
			} finally { j.survival.close(); }
			if (!empty) return false; // no room in the bag
		}
		if (!j.takeOut(b)) return false;
		j.pickUp(kind.asItem());
		j.survival.stations.remove(b);
		Gather.ours.remove(b);
		Survival.stood().gone(Projects.cell(b));
		return true;
	}

	// ---- what the work left behind ----
	private static boolean near(Placement pl, BlockPos b) { return Projects.far(pl, b) <= NEAR && b.getY() >= pl.minY - NEAR && b.getY() <= pl.maxY + NEAR; }
	/** Its own temporary blocks at this build that still stand. Where the design has dirt it is a part of the build. */
	private static List<BlockPos> dirt(Printer.Job j, Placement pl) {
		List<BlockPos> l = new ArrayList<>();
		for (BlockPos b : j.pr().temporary) {
			BlockState s = j.level.getBlockState(b);
			if (!s.is(Printer.HELPER) && !s.is(Blocks.GRASS_BLOCK)) continue;
			BlockState want = pl.visible.get(b);
			if ((want == null || !want.is(s.getBlock()) && !want.is(Printer.HELPER)) && j.level.hasChunkAt(b) && near(pl, b)) l.add(b);
		}
		return l;
	}
	/** blocking: they stand where the design has air. going: the player wants them along, and nothing needs them here. */
	private record Own(List<BlockPos> blocking, List<BlockPos> going, int staying) {}
	private static Own own(Printer.Job j, Placement pl) {
		Own o = new Own(new ArrayList<>(), new ArrayList<>(), 0);
		int stay = 0;
		for (String kind : List.of("table", "furnace")) for (Stations.Place s : Survival.stood().of(kind)) {
			BlockPos b = Projects.pos(s.at().toString());
			if (!s.own() || !near(pl, b) || !j.level.hasChunkAt(b) || pl.visible.containsKey(b)) continue;
			if (!j.level.getBlockState(b).is(kind.equals("table") ? Blocks.CRAFTING_TABLE : Blocks.FURNACE)) continue;
			boolean busy = busy(b);
			if (pl.air.contains(b) && !busy) o.blocking.add(b);
			else if (Tasks.takeStations && !busy) o.going.add(b);
			else stay++;
		}
		return new Own(o.blocking, o.going, stay);
	}
	/** Something of the queue cooks in it, or another build close by comes next. */
	private static boolean busy(BlockPos b) {
		for (Tasks.Task t : Tasks.queue) for (Work w : t.project.works) {
			if (w.over()) continue;
			if (w.kind.equals("SMELT") && w.phase == 1 && w.place.equals(Projects.text(b))) return true;
			if (!w.kind.equals("BUILD") || !w.from.isEmpty()) continue;
			BlockPos at;
			try { at = Projects.pos(t.project.plain && t.spot != null ? t.spot.origin : Projects.spotOf(t.project, w).origin); }
			catch (IllegalArgumentException e) { continue; }
			if (at != null && Tasks.dist(at, b) <= 48) return true;
		}
		return false;
	}

	// ---- the way in ----
	private static Finish.Way way(Printer.Job j, Placement pl) {
		BlockPos lo = null, hi = null;
		List<Cell> chests = new ArrayList<>(), doors = new ArrayList<>();
		int n = 0;
		for (var e : pl.visible.entrySet()) {
			if ((++n & 1023) == 0) j.breathe();
			BlockPos b = e.getKey();
			lo = lo == null ? b : BlockPos.min(lo, b);
			hi = hi == null ? b : BlockPos.max(hi, b);
			BlockState s = e.getValue();
			if (Supply.chest(s)) chests.add(Projects.cell(b));
			else if ((s.is(BlockTags.DOORS) || s.is(BlockTags.BEDS)) && !Placement.secondHalf(s) || s.getBlock() instanceof LeverBlock || s.is(Blocks.CRAFTING_TABLE)) doors.add(Projects.cell(b));
		}
		if (lo == null) return Finish.Way.UNKNOWN;
		List<Cell> goals = chests.isEmpty() ? doors : chests; // where there are chests, they are what the build is for
		Collections.sort(goals);
		if (goals.size() > GOALS) goals = goals.subList(0, GOALS);
		Level l = j.level;
		return Finish.way(new Finish.Ground() {
			@Override public Finish.What at(int x, int y, int z) { return what(l, new BlockPos(x, y, z)); }
			@Override public boolean dark(int x, int y, int z) {
				BlockPos b = new BlockPos(x, y, z);
				return l.getBrightness(LightLayer.BLOCK, b) == 0 && l.getBlockState(b.below()).isFaceSturdy(l, b.below(), Direction.UP);
			}
		}, Projects.cell(lo), Projects.cell(hi), goals, Projects.cell(j.feet()), j::breathe);
	}
	private static Finish.What what(Level l, BlockPos b) {
		if (!l.hasChunkAt(b)) return Finish.What.UNSEEN;
		BlockState s = l.getBlockState(b);
		if (s.isAir()) return Finish.What.FREE;
		if (s.getFluidState().is(FluidTags.LAVA)) return Finish.What.LAVA;
		if (s.is(Blocks.IRON_DOOR) || s.is(Blocks.IRON_TRAPDOOR)) return Finish.What.LOCK;
		if (s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS) || s.getBlock() instanceof FenceGateBlock) return Finish.What.DOOR;
		if (s.is(Blocks.CACTUS) || Planner.harms(s, s)) return Finish.What.HURTS;
		if (s.is(BlockTags.CLIMBABLE)) return Finish.What.CLIMB;
		var shape = s.getCollisionShape(l, b);
		double top = shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
		if (top > 1.01) return Finish.What.WALL;
		if (top > .25) return Finish.What.FLOOR;
		return s.getFluidState().isEmpty() ? Finish.What.FREE : Finish.What.WATER; // carpets and plates are walked over
	}
}
