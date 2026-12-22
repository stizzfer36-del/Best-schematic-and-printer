package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.plan.Salvage;
import blueprint.mod.core.run.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.tags.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/**
 * Digs out natural ground: the box between Point 1 and Point 2, or the ground that stands where the blueprint wants something else.
 * Top down (never a block with work still above it), from as few stances as it can (each one reaches the most blocks still left),
 * the best tool for each block, drops picked up in batches. Made blocks, chests and the like, and blocks beside water or lava are left alone and counted.
 * It never breaks what holds up the way back to where it started, so it never ends in a pit it cannot climb out of.
 */
final class Excavate {
	final Printer.Job j; final HarvestPlan plan;
	Excavate(Printer.Job job) { j = job; plan = new HarvestPlan(job.gather); }
	/** What is still to be dug, what was left and why, and what came down. */
	final Set<BlockPos> todo = new LinkedHashSet<>(), skip = new HashSet<>(), dug = new LinkedHashSet<>();
	final Map<String, Integer> left = new TreeMap<>();
	private final Map<BlockPos, Integer> tries = new HashMap<>(); private final Set<BlockPos> bad = new HashSet<>(); private final List<BlockPos> pending = new ArrayList<>();
	private BlockPos lo, hi, start; private boolean box; private int lost; String plan0 = "";
	/** Largest box it takes: as Gather's quarry, 32 per side. */
	static final int SIDE = 32;

	// ---- what may go ----
	/** What lies or grows there by itself. */
	static boolean natural(BlockState s) {
		Block b = s.getBlock(); return Pick.NATURAL.contains(b) || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.DIRT) || Gather.stone.contains(b.asItem()) || Gather.soil.contains(b.asItem()) || s.canBeReplaced() && s.getFluidState().isEmpty();
	}
	/** Why this block stays, or null when it may be dug. */
	String leave(BlockPos p, BlockState s) {
		if (!s.getFluidState().isEmpty()) return "water or lava";
		if (j.level.getBlockEntity(p) != null) return "holds something (chest, spawner, sign)";
		if (s.getDestroySpeed(j.level, p) < 0) return "cannot be broken";
		if (j.pr().temporary.contains(p)) return "the Printer's own temporary block";
		if (Gather.madeBlock(s)) return "looks made by a player";
		if (!natural(s)) return "not natural ground";
		return null;
	}
	/** Something round it that breaking it would set loose: water or lava that runs in, TNT, sand or gravel from above that is not dug itself. */
	String hazard(BlockPos p) {
		for (Direction d : Direction.values()) {
			BlockPos q = p.relative(d); if (!j.level.hasChunkAt(q)) return "next to unloaded ground"; BlockState n = j.level.getBlockState(q);
			if (!n.getFluidState().isEmpty()) return n.getFluidState().is(FluidTags.LAVA) ? "lava beside it" : "water beside it";
			if (n.is(Blocks.TNT)) return "TNT beside it";
			if (d == Direction.UP && n.getBlock() instanceof FallingBlock && !(todo.contains(q) && !skip.contains(q))) return "sand or gravel above it would fall in";
		}
		return null;
	}
	private static final String FAR = "out of reach from any safe spot";
	private void leaveOut(BlockPos p, String why) { if (skip.add(p)) { left.merge(why, 1, Integer::sum); j.say("left alone", Printer.name(j.level.getBlockState(p)) + " at " + p.toShortString() + ": " + why); } }
	/** Nothing still to be dug right above it: the ground is opened from the top. */
	/** The order the box is emptied in: lane by lane, a few layers at a time. */
	private Lanes lanes; /** What carries the place it will stand on after the next one. */ private Set<BlockPos> next = Set.of();
	private boolean open(BlockPos p) { BlockPos q = p.above(); return !todo.contains(q) || skip.contains(q); }
	private boolean inside(BlockPos p) { return !box || p.getX() >= lo.getX() && p.getX() <= hi.getX() && p.getY() >= lo.getY() && p.getY() <= hi.getY() && p.getZ() >= lo.getZ() && p.getZ() <= hi.getZ(); }

	// ---- the two ways in ----
	/** The marked box, everything natural in it. Stops before the first block when there is lava in it. */
	private boolean scanned;
 boolean cleared(){
  return scanned&&left.isEmpty()&&missed()==0&&todo.stream().allMatch(p->j.level.hasChunkAt(p)&&j.level.getBlockState(p).isAir());
 }
 String box(BlockPos a, BlockPos b) {
		if (a == null || b == null) return "Excavate: set Point 1 and Point 2 first";
		lo = BlockPos.min(a, b); hi = BlockPos.max(a, b); box = true; var d = hi.subtract(lo);
		if (Math.max(d.getX(), Math.max(d.getY(), d.getZ())) >= SIDE) return "Excavate: the box is too large, at most " + SIDE + " blocks per side";
		for (BlockPos m : BlockPos.betweenClosed(lo, hi)) {
			BlockPos p = m.immutable(); if (!j.level.hasChunkAt(p)) return "Excavate: part of the box is not loaded";
			if (j.level.getFluidState(p).is(FluidTags.LAVA)) return "Excavate: lava in the box at " + p.toShortString() + ", not started. Shut it or mark another box";
			BlockState s = j.level.getBlockState(p); if (s.isAir()) continue;
			String no = leave(p, s); if (no != null) { left.merge(no, 1, Integer::sum); continue; } todo.add(p);
		}
		scanned=true;
		Set<BlockPos> refused=Dug.barred(j);
		for(BlockPos p:todo)if(refused.contains(p))leaveOut(p,"refused by the server on earlier visits");
		if (todo.isEmpty()) return "Excavate: nothing natural to dig in the box" + leftOver();
		return dig("the box " + lo.toShortString() + " to " + hi.toShortString());
	}
	/** For the Printer: natural ground in these cells where the blueprint wants another block or air. How many blocks came out. */
	int ground(Collection<BlockPos> cells, String what) {
		for (BlockPos p : cells) {
			if (!j.level.hasChunkAt(p)) continue; BlockState s = j.level.getBlockState(p), w = j.want.get(p); if (s.isAir()) continue;
			boolean inWay = w == null ? s.getFluidState().isEmpty() : !Placement.done(s, w) && !Steps.same(s, w) && !Steps.till(s, w) && !s.canBeReplaced() && !Steps.canGrow(s, w); if (!inWay) continue;
			String no = leave(p, s); if (no != null) { left.merge(no, 1, Integer::sum); if (!no.startsWith("the Printer")) j.note("left in the way", p, Printer.name(s) + ": " + no); continue; }
			todo.add(p.immutable());
		}
		if (todo.isEmpty()) return 0;
		int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1; for (BlockPos p : todo) { x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ()); x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ()); }
		lo = new BlockPos(x0, y0, z0); hi = new BlockPos(x1, y1, z1); box = false;
		String end = dig(what); j.say("dug out", what + ": " + end); return dug.size();
	}

	// ---- the plan ----
	/** Stances a player needs for these blocks, as a plain cover: per band of three layers, from on top of it, the spot that reaches the most blocks still left, until none is left. Sight lines into closed ground are not known yet, so it is an estimate. */
	static int stances(Collection<BlockPos> blocks, double reach, Runnable breathe) {
		if (blocks.isEmpty()) return 0; int top = Integer.MIN_VALUE; for (BlockPos p : blocks) top = Math.max(top, p.getY());
		Map<Integer, List<BlockPos>> bands = new TreeMap<>(); for (BlockPos p : blocks) bands.computeIfAbsent((top - p.getY()) / 3, k -> new ArrayList<>()).add(p);
		int n = 0; double r2 = reach * reach;
		for (List<BlockPos> band : bands.values()) {
			List<BlockPos> rest = new ArrayList<>(band); int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = x0, z1 = x1, y = Integer.MIN_VALUE;
			for (BlockPos p : rest) { x0 = Math.min(x0, p.getX()); x1 = Math.max(x1, p.getX()); z0 = Math.min(z0, p.getZ()); z1 = Math.max(z1, p.getZ()); y = Math.max(y, p.getY()); }
			double eye = y + 1 + 1.62;
			List<BitSet> coverage = new ArrayList<>();
            for(int x=x0-1;x<=x1+1;x+=2) {
                breathe.run();
                for(int z=z0-1;z<=z1+1;z+=2){
                    BitSet reachable=new BitSet(rest.size());
                    for(int i=0;i<rest.size();i++){
                        BlockPos p=rest.get(i);
                        double dx=p.getX()-x,dy=p.getY()+.5-eye,dz=p.getZ()-z;
                        if((dx!=0 || dz!=0) && dx*dx+dy*dy+dz*dz<=r2)reachable.set(i);
                    }
                    if(!reachable.isEmpty())coverage.add(reachable);
                }
            }
            int remaining=rest.size();
            while(remaining>0){
                breathe.run();
                BitSet best=null;int most=0;
                for(BitSet cells:coverage){
                    int count=cells.cardinality();
                    if(count>most){most=count;best=cells;}
                }
                if(best==null){n+=remaining;break;}
                remaining-=most;n++;
                for(BitSet cells:coverage)if(cells!=best)cells.andNot(best);
                best.clear();
            }
		}
		return n;
	}
	/** Blocks, stances and a time, said once before the first block. */
	private String summary() {
		double ticks = 0; int noTool = 0;
		for (BlockPos p : todo) { double t = plan.target(p).ticks(); if (Double.isFinite(t)) ticks += Math.min(t, 600); else noTool++; }
		int st = stances(todo, Planner.PLAN_REACH, j::breathe), n = todo.size();
		ticks += n * 4 + st * 24 + Math.ceil(n / 24.0) * 80; // aim per block, a few steps per stance, a walk round for every batch of drops
		long s = Math.round(ticks / 20); return n + " blocks, about " + st + " stances, about " + (s >= 60 ? s / 60 + " min " : "") + s % 60 + " s" + (noTool > 0 ? ", " + noTool + " need a tool it does not have" : "");
	}

	// ---- the work ----
	record Stance(BlockPos at, int sees, int cost) {}
	/** Everywhere it can walk from here, with steps of one block up or down: each of those can be walked back. */
	private Planner.Flood flood(BlockPos from) {
		return Planner.flood(j.level, from, Math.min(lo.getX(), from.getX()) - 8, Math.max(hi.getX(), from.getX()) + 8, Math.min(lo.getZ(), from.getZ()) - 8, Math.max(hi.getZ(), from.getZ()) + 8, null, 1, j::breathe);
	}
	/** Good to stand on and walk over: no water or lava in it or next to it, nothing that burns or pricks. A deep edge beside it is allowed here; the drop guard of the Printer crouches there. */
	boolean footing(BlockPos q) {
		if (!j.level.hasChunkAt(q) || !j.level.getFluidState(q).isEmpty() || !j.level.getFluidState(q.above()).isEmpty() || Planner.harms(j.level.getBlockState(q), j.level.getBlockState(q.below())) || !Planner.standable(j.level, q)) return false;
		for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos n = q.relative(d); if (!j.level.hasChunkAt(n) || j.level.getFluidState(n).is(FluidTags.LAVA) || j.level.getFluidState(n.below()).is(FluidTags.LAVA)) return false; }
		return true;
	}
	/** The floor of the way back from this stance to where it started, and the floor under the stance: kept while it works there. */
	private Set<BlockPos> keep(Planner.Flood home, BlockPos c) {
		Set<BlockPos> k = new HashSet<>(); k.add(start.below()); k.add(c.below()); k.add(j.feet().below()); var path = home.path(c); if (path != null) for (BlockPos q : path) k.add(q.below()); return k;
	}
	private static boolean under(BlockPos p, BlockPos c) { return p.getX() == c.getX() && p.getZ() == c.getZ() && p.getY() < c.getY(); }
	/** Of the spots it can walk to and back from, the one that is quickest per block: way, turns and breaking shared by all blocks it reaches (core Stance), and not far from where the lane goes on. */
	private Stance choose(Planner.Flood home, Planner.Flood here, List<BlockPos> open) {
		Stance s = choose1(home, here, next.isEmpty() ? open : open.stream().filter(p -> !next.contains(p)).toList());
		if (s == null && !next.isEmpty()) { next = Set.of(); s = choose1(home, here, open); } // nothing else is left: then the floor that was kept goes too
		if (s != null && !s.at().equals(j.feet())) next = plan.nextFloor(s.at(), open, p -> true, this::footing);
		return s;
	}
	private Stance choose1(Planner.Flood home, Planner.Flood here, List<BlockPos> open) {
		if (open.isEmpty()) return null;
		int top = Integer.MIN_VALUE, low = Integer.MAX_VALUE; for (BlockPos p : open) { top = Math.max(top, p.getY()); low = Math.min(low, p.getY()); }
		List<BlockPos> cells = new ArrayList<>();
		for (BlockPos c : here.prev.keySet()) if (home.contains(c) && !bad.contains(c) && c.getX() >= lo.getX() - 6 && c.getX() <= hi.getX() + 6 && c.getZ() >= lo.getZ() - 6 && c.getZ() <= hi.getZ() + 6 && c.getY() >= low - 5 && c.getY() <= top + 6) cells.add(c);
		BlockPos on = first(open);
		cells.sort(Comparator.comparingDouble((BlockPos p) -> p.equals(j.feet()) ? -1 : Math.sqrt(p.distSqr(on)) + .35 * here.cost.get(p)).thenComparingLong(BlockPos::asLong));
		Map<BlockState, Double> work = new HashMap<>(); List<Stance> stands = new ArrayList<>(); List<Double> costs = new ArrayList<>(); int tried = 0; double pace = j.feel().gait() > 0 ? .28 : .216;
		for (BlockPos c : cells) {
			if (tried++ >= 160 && !stands.isEmpty()) break; if ((tried & 7) == 0) j.breathe();
			if (!footing(c)) continue; var path = here.path(c); if (path == null || path.size() > 64 || !path.stream().allMatch(this::footing)) continue;
			Set<BlockPos> k = keep(home, c); Vec3 eye = Planner.eye(j.level, c, 0); List<double[]> l = new ArrayList<>();
			for (BlockPos p : open) {
				if (p.distSqr(c) > 36 || k.contains(p) || under(p, c)) continue; var see = Planner.line(j.level, j.mc.player, p, c, eye); if (see == null) continue;
				double t = work.computeIfAbsent(j.level.getBlockState(p), b -> plan.target(p).ticks()); l.add(new double[]{see.yaw(), see.pitch(), Double.isFinite(t) ? Math.min(t, 600) : 600});
			}
			if (l.isEmpty()) continue;
			if (c.equals(j.feet())) return new Stance(c, l.size(), 0); // what is in reach is finished first
			double[] yaw = new double[l.size()], pitch = new double[l.size()], ticks = new double[l.size()]; for (int i = 0; i < l.size(); i++) { yaw[i] = l.get(i)[0]; pitch[i] = l.get(i)[1]; ticks[i] = l.get(i)[2]; }
			double v = blueprint.mod.core.run.Stance.perBlock(new blueprint.mod.core.run.Stance.Spot(HarvestPlan.walk(here, c, pace), yaw, pitch, ticks, 0), j.mc.player.getYRot(), j.mc.player.getXRot(), j.feel().turn() / 20.0);
			stands.add(new Stance(c, l.size(), here.cost.get(c))); costs.add(v * (1 + .06 * Math.max(0, Math.sqrt(c.distSqr(on)) - 4))); // away from the lane it leaves blocks behind that cost a way of their own
		}
		var good = blueprint.mod.core.run.Stance.good(costs.stream().mapToDouble(d -> d).toArray(), j.feel().vary()); if (good.isEmpty()) return null;
		Stance s = j.routes.spot(good.stream().map(stands::get).toList(), Stance::at, good.stream().map(costs::get).toList(), j.feel().vary(), j::chose); j.routes.stood(s.at()); return s;
	}
	/** The open block the lanes come to first. */
	private BlockPos first(Collection<BlockPos> open) { var order = lanes.order(); return Collections.min(open, (p, q) -> order.compare(Recall.cell(p), Recall.cell(q))); }
	/** May this one be broken while the feet are still on the way? The same checks as from a stand; and something to shut it with when nobody knows what lies behind. */
	private boolean onTheWay(BlockPos p, Set<BlockPos> k) {
		if (!todo.contains(p) || skip.contains(p) || holds.contains(p) || k.contains(p) || next.contains(p) || !open(p) || !inside(p) || hazard(p) != null || j.mc.player.getHealth() <= 8 || leave(p, j.level.getBlockState(p)) != null) return false;
		if (j.miner.pick.plugCount() > 0) return true; for (Direction d : Direction.values()) if (!j.sight.knows(p.relative(d))) return false; return true;
	}
	private void went(BlockPos p, BlockState was) { dug.add(p); pending.add(p); for (Direction d : Direction.values()) j.sight.touch(p.relative(d)); j.gather.broke(p, was); }
	private String stop(String why) { flush(); return why + ": " + done(); }
	private String done() { return dug.size() + " dug, " + todo.stream().filter(p -> !j.level.getBlockState(p).isAir()).count() + " still there" + leftOver() + (missed() > 0 ? ", " + missed() + " drops not picked up" : ""); }
	/** Drops nobody could get at and that nobody walked over later either. */
	private int missed() { return j.pr().oldHands ? lost : out.stream().filter(net.minecraft.world.entity.Entity::isAlive).mapToInt(e -> ((net.minecraft.world.entity.item.ItemEntity) e).getItem().getCount()).sum(); }
	private String leftOver() { if (left.isEmpty()) return ""; StringBuilder b = new StringBuilder("; left alone:"); left.forEach((w, n) -> b.append(' ').append(n).append(' ').append(w).append(',')); b.setLength(b.length() - 1); return b.toString(); }

	/** Band by band from the top: choose a stance, walk there, break what it reaches in the quickest order, pick up the drops now and then. */
	String dig(String what) {
		start = j.feet(); boolean was = j.gather.busy; j.gather.busy = true; Cell from = Recall.cell(j.feet()); boolean swap = (j.routes.seed & 1) == 1;
		Strips book = Dug.book.get(); String in = Dug.where(j);
		if (box) { // begun in an earlier session: on in the same order, not from another corner
			var b = book.box(in, Recall.cell(lo), Recall.cell(hi), from, swap, todo.size(), System.currentTimeMillis()); from = b.from(); swap = b.swap;
			if (b.all > todo.size()) j.say("box resumed", b.all - todo.size() + " of " + b.all + " blocks are out already");
		}
		lanes = new Lanes(Recall.cell(lo), Recall.cell(hi), from, 6, 3, 8, swap); next = Set.of(); Mind.Run timed = Mind.begin("dig", box ? "box" : "ground", j.age); int before = dug.size();
		try {
			plan0 = summary(); j.say("excavate plan", what + ": " + plan0); BlueprintMod.LOG.info("Excavate plan for {}: {}", what, plan0);
			int idle = 0, dugThen = -1; Set<BlockPos> later = new HashSet<>();
			while (true) {
				todo.removeIf(p -> j.level.getBlockState(p).isAir() || !inside(p));
				stairs(); List<BlockPos> work = new ArrayList<>(); int top = Integer.MIN_VALUE; for (BlockPos p : todo) if (!skip.contains(p) && !holds.contains(p)) top = Math.max(top, p.getY());
				if (top == Integer.MIN_VALUE) { // what was out of reach at first may be in reach now that the ground beside it is gone
					later.removeIf(p -> !todo.contains(p)); if (later.isEmpty()) left.remove(FAR); else if (brink(later, false)) continue; if (later.isEmpty() || dug.size() <= dugThen) break;
					dugThen = Integer.MAX_VALUE; skip.removeAll(later); left.remove(FAR); later.clear(); bad.clear(); continue;
				}
				boolean creative = j.mc.player.getAbilities().instabuild;
				for (BlockPos p : todo) if (!skip.contains(p) && !holds.contains(p) && p.getY() >= top - band() && open(p)) { BlockState b = j.level.getBlockState(p); String h = hazard(p); if (h == null && !creative && b.requiresCorrectToolForDrops() && j.miner.pick.tool(b) < 0 && !j.miner.pick.mend(b)) h = "no tool that gives its drop"; if (h != null) leaveOut(p, h); else work.add(p); }
				if (work.isEmpty()) continue;
				if (todo.size() <= 12 && brink(todo, true)) continue;
				if (j.mc.player.getFoodData().getFoodLevel() <= 6 || j.mc.player.getHealth() <= 8) return stop("Excavate paused: rest and eat");
				if (!creative && !shut && crowded(work) && unload()) continue; // the chests before the bag is full
				if (j.bag().stream().noneMatch(ItemStack::isEmpty)) return stop("Excavate paused: empty the inventory");
				Planner.Flood home = flood(start), here = flood(j.feet());
				if (!home.contains(j.feet()) && !here.contains(start)) return stop("Excavate stopped: no safe way back to where it started, take control");
				if(idle>24)return stop("Excavate paused: no progress from reachable stances");
                Stance s = lowest(home, here, work);
				if (s == null) { if (dugThen < 0) dugThen = dug.size(); for (BlockPos p : work) { leaveOut(p, FAR); later.add(p); } idle = 0; continue; }
				if (!s.at().equals(j.feet()) && !pending.isEmpty() && (lanes.leaves(pending.stream().map(Recall::cell).toList(), s.at().getX(), s.at().getZ(), 6) || pending.stream().anyMatch(p -> p.distSqr(s.at()) > 100))) { flush(); continue; } // a section's drops before it is left
				if (!s.at().equals(j.feet())) {
					j.say("excavate", "to a stance that reaches " + s.sees() + " blocks"); Set<BlockPos> k = keep(home, s.at());
					Planner.Flood way = j.gather.round(s.at(), here, this::footing); if (way == here) way = j.gather.past(s.at(), here, pending, this::footing);
					if (way == null) { bad.add(s.at()); idle++; continue; }
					List<BlockPos> near = creative ? List.of() : work.stream().filter(p -> p.distSqr(s.at()) <= 49 && !k.contains(p)).sorted(Comparator.comparingInt(p -> lanes.step(Recall.cell(p)))).limit(24).toList();
					if (!near.isEmpty()) j.gather.ready(near.getFirst()); var had = j.gather.bagNow();
					Planner.Flood on = way; boolean there = j.arriving(1, null, () -> j.miner.onWay.walk(s.at(), on, near, p -> onTheWay(p, k), this::went)); j.gather.taken(had); pending.removeIf(j.gather::fetched);
					if (!there) { Mind.events.fire(Events.Type.PATH_BLOCKED, j.age, "excavate", Recall.at(s.at()), 0); bad.add(s.at()); idle++; continue; }
					BlockPos held = j.miner.onWay.held(); if (held != null) cut(held); else { for (var key : List.copyOf(j.held)) if (key != attack()) j.release(key); if (j.pr().oldHands) j.stopped(2); } // begun on the way: the button stays down
				}
				int n = atStance(home, s.at());
				if (n == 0) { bad.add(s.at()); idle++; } else { idle = 0; bad.clear(); }
				if (pending.size() >= 24 || !pending.isEmpty() && pending.getFirst().distSqr(j.feet())>100) flush();
			}
			flush(); return "Excavate: " + done();
		} finally { timed.end(dug.size() > before, dug.size() - before, 0, j.age); if (box) book.left(in, Recall.cell(lo), Recall.cell(hi), (int) todo.stream().filter(p -> !j.level.hasChunkAt(p) || !j.level.getBlockState(p).isAir()).count(), System.currentTimeMillis()); j.gather.busy = was; if (!j.dead) { j.release(j.mc.options.keyAttack); j.aiming = false; } }
	}
	/** The next place to stand. The last blocks are the steps it went down by: of those the lowest first, from the step above it. */
	private Stance lowest(Planner.Flood home, Planner.Flood here, List<BlockPos> work) {
		if (!j.pr().oldHands && todo.size() - skip.size() <= 14) for (int y : work.stream().mapToInt(BlockPos::getY).distinct().sorted().toArray()) { deep = y; Stance s = choose(home, here, work.stream().filter(p -> p.getY() == y).toList()); if (s != null) return s; }
		deep = Integer.MAX_VALUE; return choose(home, here, work);
	}
	/** A place at the rim and the side to which its toes go over the edge. */ private record Rim(BlockPos at, Direction to) { Vec3 eye(net.minecraft.world.level.Level l) { return new Vec3(at.getX() + .5 + to.getStepX() * .72, Planner.floorY(l, at) + Planner.CROUCH_EYE, at.getZ() + .5 + to.getStepZ() * .72); } }
	private boolean free(BlockPos p) { return j.level.getBlockState(p).getCollisionShape(j.level, p).isEmpty(); }
	private int brinks;
	/** Three layers at a time. The last few blocks are its own steps, and of those the lowest comes first, however far down it is. */
	private int band() { return !j.pr().oldHands && todo.size() - skip.size() <= 14 ? 9 : 2; }
	/** The steps it last went down by, and those of them that have to wait: as long as something else is left further down they are the way there. */
	private Set<BlockPos> steps = new HashSet<>(), holds = Set.of(); /** How far down it got: from further up the lower steps are still the way there. */ private int depth = Integer.MAX_VALUE;
	private void stairs() {
		if (j.pr().oldHands || j.mc.player.getAbilities().instabuild) return; BlockPos f = j.feet();
		if (f.getY() <= hi.getY() && (f.getY() <= depth || steps.isEmpty())) { var path = flood(start).path(f); if (path != null) { depth = f.getY(); steps = new HashSet<>(); for (BlockPos q : path) steps.add(q.below()); } }
		steps.removeIf(p -> !todo.contains(p) || skip.contains(p)); holds = Set.of(); if (steps.isEmpty()) return;
		int low = Integer.MAX_VALUE; for (BlockPos p : todo) if (!skip.contains(p) && !steps.contains(p) && !carried(p)) low = Math.min(low, p.getY());
		int at = low; holds = new HashSet<>(steps); holds.removeIf(p -> p.getY() <= at); // what lies on the same level as the rest is no way down
	}
	/** Under one of the steps: comes out with them. */
	private boolean carried(BlockPos p) { for (int y = p.getY() + 1; y <= hi.getY(); y++) if (steps.contains(new BlockPos(p.getX(), y, p.getZ()))) return true; return false; }
	/** The last steps of its own stairs, from above: crouched at the rim with the toes over the edge the eyes are lower and right over them, so the arm reaches the fourth layer down. all: only when that takes every one of them. True when something came out. */
	private boolean brink(Collection<BlockPos> of, boolean all) {
		if (j.pr().oldHands || j.mc.player.getAbilities().instabuild || brinks > 8) return false;
		List<BlockPos> l = new ArrayList<>(); for (BlockPos p : of) if (!j.level.getBlockState(p).isAir() && hazard(p) == null) l.add(p); if (l.isEmpty()) return false;
		Planner.Flood here = flood(j.feet()); Rim best = null; int most = 0; double way = 0; Set<BlockPos> some = new HashSet<>();
		for (BlockPos c : here.prev.keySet()) {
			if (todo.contains(c.below()) || l.stream().noneMatch(p -> p.getY() < c.getY() && Math.abs(p.getX() - c.getX()) + Math.abs(p.getZ() - c.getZ()) <= 3) || !footing(c)) continue;
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockPos over = c.relative(d); if (!free(over) || !free(over.above()) || !j.level.getBlockState(over.below()).isAir() && !l.contains(over.below())) continue;
				Rim r = new Rim(c, d); Vec3 eye = r.eye(j.level); int n = 0;
				for (BlockPos p : l) if (p.getY() < c.getY() && Math.hypot(Math.max(0, Math.hypot(p.getX() + .5 - eye.x, p.getZ() + .5 - eye.z) - .4), eye.y - p.getY() - 1) < 4.4) { n++; some.add(p); }
				double w = here.cost.get(c); if (n > most || n == most && n > 0 && w < way) { most = n; way = w; best = r; }
			}
		}
		if (best == null || all && some.size() < l.size()) return false;
		brinks++; flush(); Rim r = best; int before = dug.size(); j.say("excavate", "the last steps from the rim: " + most);
		Planner.Flood go = flood(j.feet()); if (!j.feet().equals(r.at()) && (!go.contains(r.at()) || !j.walk(r.at(), go))) { bad.add(r.at()); return false; }
		j.hold(j.mc.options.keyShift); j.crouched(true, 3);
		try {
			for (int n = 0; n < 14; n++) { Vec3 e = r.eye(j.level); double x = e.x - j.mc.player.getX(), z = e.z - j.mc.player.getZ(); if (Math.hypot(x, z) < .06) break; j.steer(x, z, false); j.tick(); }
			j.halt();
			for (int round = 0; round < 12; round++) {
				int had = dug.size(); l.sort(Comparator.comparingInt((BlockPos p) -> -p.getY()));
				for (BlockPos p : List.copyOf(l)) { if (j.level.getBlockState(p).isAir()) { l.remove(p); continue; } if (j.miner.pick.see(p) != null && cut(p)) l.remove(p); }
				if (l.isEmpty() || dug.size() == had) break;
			}
		} finally { if (!j.dead) { j.halt(); double x = r.at().getX() + .5 - j.mc.player.getX(), z = r.at().getZ() + .5 - j.mc.player.getZ(); for (int n = 0; n < 10 && Math.hypot(x, z) > .2; n++) { j.steer(x, z, false); j.tick(); x = r.at().getX() + .5 - j.mc.player.getX(); z = r.at().getZ() + .5 - j.mc.player.getZ(); } j.halt(); j.release(j.mc.options.keyShift); } }
		return dug.size() > before;
	}
	/** Near the end: nothing above this layer is broken while something in it can be reached. */ private int deep = Integer.MAX_VALUE;
	/** The marked chests by the start did not take anything: not asked again. */ private boolean shut;
	/** Will what the next blocks give still fit? By what each kind of block drops. */
	private boolean crowded(List<BlockPos> work) {
		Map<String, Double> gives = new HashMap<>();
		work.stream().sorted(Comparator.comparingDouble(p -> p.distSqr(j.feet()))).limit(32).forEach(p -> { Salvage.Drop d = Salvage.of(Recall.id(j.level.getBlockState(p))); if (d.item() != null) gives.merge(d.item(), d.each(), Double::sum); });
		return !j.filling.fits(gives);
	}
	/** Back to where it started and what was dug into the marked chests there. False when that gives no room. */
	private boolean unload() {
		if (!j.supply.takes(start, 24, Set.of())) return false;
		flush(); j.say("excavate", "the bag is nearly full: to the chests first");
		boolean put = j.reach(start) && j.supply.dropOff(24);
		if (!j.feet().equals(start)) j.reach(start);
		shut = !put; return put;
	}
	/** Everything open within reach of this stance, a few at a time in the order that needs the least turning and tool changing (HarvestPlan), until nothing more shows. */
	private int atStance(Planner.Flood home, BlockPos c) {
		Set<BlockPos> k = keep(home, c); k.addAll(next); int n = 0;
		for (int round = 0; round < 64; round++) {
			BlockPos me = j.feet(); Vec3 eye = j.mc.player.getEyePosition(); List<HarvestPlan.Target> near = new ArrayList<>(); int top = Integer.MIN_VALUE; for (BlockPos p : todo) if (!skip.contains(p) && !holds.contains(p)) top = Math.max(top, p.getY());
			List<BlockPos> l = new ArrayList<>(); for (BlockPos p : todo) if (!skip.contains(p) && !holds.contains(p) && p.getY() <= deep && p.getY() >= top - band() && open(p) && !k.contains(p) && !under(p, me) && p.distSqr(me) <= 36 && !j.level.getBlockState(p).isAir()) l.add(p); // the same band of layers: the floor stays even
			l.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
			for (BlockPos p : l) { if (hazard(p) != null || Planner.line(j.level, j.mc.player, p, me, eye) == null) continue; near.add(plan.target(p)); if (near.size() >= 18) break; }
			HarvestPlan.Batch b = plan.at(me, null, near, 5); if (b == null) break; int before = n;
			for (BlockPos p : b.order()) {
				if (j.mc.player.getHealth() <= 8 || j.mc.player.getFoodData().getFoodLevel() <= 6) return n;
				if (cut(p)) n++; else if (tries.merge(p, 1, Integer::sum) >= 3) { Dug.refuse(j, p); leaveOut(p, "would not break"); }
			}
			if (n == before) break; j.breathe();
		}
		return n;
	}
	/** One block, as a player breaks it: the best tool in the bag, the crosshair on a face in view, the button held. Gravel that comes down into its place is taken too. */
	boolean cut(BlockPos p) {
		Pick pick = j.miner.pick; var attack = j.mc.options.keyAttack; boolean creative = j.mc.player.getAbilities().instabuild;
		try {
			for (int again = 0; again < 6; again++) {
				BlockState b = j.level.getBlockState(p); if (b.isAir()) return again > 0;
				if (!inside(p)) return false; String no = hazard(p); if (no != null) { leaveOut(p, no); return false; }
				int t = creative ? -1 : pick.tool(b), at = j.mc.player.getInventory().getSelectedSlot();
				if (t < 0 && b.requiresCorrectToolForDrops() && !creative) { leaveOut(p, "no tool that gives its drop"); return false; }
				if (creative && j.mc.player.getMainHandItem().is(ItemTags.SWORDS)) for (int k = 0; k < 9; k++) if (!j.bag().get(k).is(ItemTags.SWORDS)) { t = k; break; } // a sword breaks nothing in creative
				if (t >= 0 && t != at) { j.release(attack); Pick.Aim to = pick.see(p); if (to != null) j.look(to.yaw(), to.pitch()); /* the head turns while the tool changes */ if (!pick.take(t)) return false; }
				Pick.Aim a = pick.see(p); if (a == null) return false;
				j.say("excavate", Printer.name(b) + " at " + p.toShortString());
				int limit = Math.min(900, Game.ticksNow(j.mc.player, j.mc.player.getMainHandItem(), b, j.level) * 2 + 60);
				BlockPos stood = j.feet(); int breaks = j.gather.breaks(); Item held = j.mc.player.getMainHandItem().isEmpty() ? null : j.mc.player.getMainHandItem().getItem();
				j.digging = p;
				for (int n = 0, off = 0; n < limit && j.level.getBlockState(p).getBlock() == b.getBlock(); n++) {
					j.look(a.yaw(), a.pitch()); boolean on = pick.hit(p); j.set(attack, on); j.tick();
					if (breaks != j.gather.breaks()) { // interrupted: block, place and tool are looked at again
						breaks = j.gather.breaks(); j.release(attack); if (!j.gather.resume(p, b, held, stood, q -> hazard(q) == null, (to, f) -> f.path(to).stream().allMatch(this::footing) && j.walk(to, f), q -> pick.see(q) != null)) { if (j.level.getBlockState(p).isAir()) break; return false; }
						a = pick.see(p); if (a == null) return false; n = 0;
					}
					if (!on && ++off > 25) { off = 0; a = pick.see(p); if (a == null) return false; }
				}
				if (j.level.getBlockState(p).getBlock() == b.getBlock()) return false;
				dug.add(p); pending.add(p); j.gather.broke(p, b); j.sight.touch(p); j.sight.into(j.mc, p);
				boolean wet = false; for (Direction d : Direction.values()) { BlockPos q = p.relative(d); j.sight.touch(q); wet |= !j.level.getFluidState(q).isEmpty(); }
				if (wet) { j.release(attack); if (!pick.calm(p)) throw j.end("lava or water came out at " + p.toShortString() + " and could not be shut: " + pick.why); if (!j.level.getBlockState(p).isAir()) leaveOut(p, "shut again: water or lava was behind it"); return true; } // what was hidden behind it, shut at once
				if (!j.pr().oldHands && !(j.level.getBlockState(p.above()).getBlock() instanceof FallingBlock) && !(j.level.getBlockState(p).getBlock() instanceof FallingBlock)) return true; // the head goes on to the next one at once
				j.tick(); j.until(() -> j.level.getBlockState(p).getBlock() instanceof FallingBlock || !(j.level.getBlockState(p.above()).getBlock() instanceof FallingBlock), 1); if (!(j.level.getBlockState(p).getBlock() instanceof FallingBlock)) return true; // a tick more only while sand or gravel hangs above
			}
			return true;
		} finally { if (!j.dead) { j.release(attack); j.aiming = false; } }
	}
	private net.minecraft.client.KeyMapping attack() { return j.mc.options.keyAttack; }
	/** Drops nobody can get at: counted once. */ private final Set<net.minecraft.world.entity.Entity> out = new HashSet<>();
	/** The drops of the last blocks, nearest first, with Gather's own pick-up walk. */
	private void flush() {
		if (pending.isEmpty() || j.dead) return; j.release(j.mc.options.keyAttack); j.gather.dropped(pending.getLast(), 10); j.gather.tour(pending, this::footing);
		while(!pending.isEmpty()){
            BlockPos me=j.feet();
            BlockPos p=Collections.min(pending,Comparator.comparingDouble(q->q.distSqr(me)));
            pending.remove(p);
			AABB area = new AABB(p).expandTowards(0, -5, 0).inflate(2);
			var there = j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, area, e -> e.isAlive() && !out.contains(e)); if (!there.isEmpty() && !j.gather.collect(p)) for (var e : there) if (e.isAlive() && out.add(e)) lost += e.getItem().getCount();
		}
		pending.clear();
	}
}
