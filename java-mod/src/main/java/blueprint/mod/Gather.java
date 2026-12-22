package blueprint.mod;

import blueprint.mod.core.plan.*;
import blueprint.mod.core.project.Spot;
import blueprint.mod.core.run.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.tags.*;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.core.registries.BuiltInRegistries;

/** One job at a time. The marked volume is a hard limit for harvesting, never an implicit permission to dig elsewhere. */
final class Gather {
	static BlockPos a,b;
	static boolean auto,patch,safety=true;
	static void reset(){ours.clear();Survival.recover=true;a=b=null;auto=patch=false;safety=true;}
	static void mark(Minecraft mc,boolean first){
		if(mc.hitResult instanceof BlockHitResult h && h.getType()==HitResult.Type.BLOCK){
			if(first)a=h.getBlockPos();else b=h.getBlockPos();
			MenuScreen.say(List.of("A: "+a,"B: "+b,"Volume: "+volume()));
		}
	}
	static int volume(){
		if(a==null||b==null)return 0;
		var d=BlockPos.max(a,b).subtract(BlockPos.min(a,b));
		if(Math.max(d.getX(),Math.max(d.getY(),d.getZ()))>=32)return 0;
		return (d.getX()+1)*(d.getY()+1)*(d.getZ()+1);
	}
	static boolean ready(){return volume()>0&&volume()<=4096;}
	final Printer.Job j;
	Gather(Printer.Job job){j=job;}
	boolean busy,bulk;
 BlockPos approaching;
 boolean searching;
 boolean travel(BlockPos cell,Planner.Flood f,BlockPos focus){
  approaching=focus;searching=focus==null;
  try{
   if(focus==null){f=firm(cell,f);if(f==null){j.say("not that way",cell.toShortString()+": no sure footing");return false;}} // ground nobody has checked
   return walk(cell,f);
  }finally{approaching=null;searching=false;}
 }
	final Set<BlockPos> failed=new HashSet<>();
	final Set<BlockPos> patched=new HashSet<>();
	static final Set<Item> stone=Set.of(Items.STONE,Items.COBBLESTONE,Items.ANDESITE,Items.GRANITE,Items.DIORITE,Items.DEEPSLATE,Items.COBBLED_DEEPSLATE,Items.SANDSTONE,Items.NETHERRACK,Items.TUFF,Items.CALCITE,Items.COAL_ORE,Items.IRON_ORE,Items.COPPER_ORE,Items.DIAMOND_ORE,Items.DEEPSLATE_DIAMOND_ORE,Items.DEEPSLATE_IRON_ORE,Items.DEEPSLATE_COAL_ORE,Items.REDSTONE_ORE,Items.DEEPSLATE_REDSTONE_ORE,Items.DEEPSLATE_COPPER_ORE,Items.GOLD_ORE,Items.DEEPSLATE_GOLD_ORE,Items.LAPIS_ORE,Items.DEEPSLATE_LAPIS_ORE,Items.EMERALD_ORE,Items.DEEPSLATE_EMERALD_ORE,Items.NETHER_QUARTZ_ORE,Items.OBSIDIAN,Items.GLOWSTONE,Items.BLACKSTONE);
	static final Set<Item> soil=Set.of(Items.DIRT,Items.GRASS_BLOCK,Items.COARSE_DIRT,Items.GRAVEL,Items.SAND,Items.RED_SAND,Items.CLAY,Items.MUD,Items.SOUL_SAND,Items.SOUL_SOIL);
	static Item drop(BlockState s){
		Ore ore=Ore.of(s);if(ore!=null&&!s.is(Blocks.RAW_IRON_BLOCK)&&!s.is(Blocks.RAW_COPPER_BLOCK))return ore.drop; // one list of ores: gold, lapis, emerald and deepslate copper were missing here
		if(s.is(Blocks.SHORT_GRASS)||s.is(Blocks.TALL_GRASS))return Items.WHEAT_SEEDS;
		if(s.is(Blocks.STONE))return Items.COBBLESTONE;
		if(s.is(Blocks.GRASS_BLOCK))return Items.DIRT;
		if(s.is(Blocks.DEEPSLATE))return Items.COBBLED_DEEPSLATE;
		if(s.is(Blocks.NETHER_QUARTZ_ORE))return Items.QUARTZ;
		if(s.is(Blocks.GLOWSTONE))return Items.GLOWSTONE_DUST;
		if(s.is(Blocks.CLAY))return Items.CLAY_BALL;
		if(s.is(Blocks.CARROTS))return Items.CARROT;
		if(s.is(Blocks.POTATOES))return Items.POTATO;
		if(s.is(Blocks.WHEAT))return Items.WHEAT;
		return s.getBlock().asItem();
	}
	private BlockPos harvest;
	boolean insideMarked(BlockPos p){
		return ready()&&p.getX()>=Math.min(a.getX(),b.getX())&&p.getX()<=Math.max(a.getX(),b.getX())
			&&p.getY()>=Math.min(a.getY(),b.getY())&&p.getY()<=Math.max(a.getY(),b.getY())
			&&p.getZ()>=Math.min(a.getZ(),b.getZ())&&p.getZ()<=Math.max(a.getZ(),b.getZ());
	}
	boolean harvest(BlockPos p){
		if(!insideMarked(p))return false;
		var state=j.level.getBlockState(p);
		if(!(state.getBlock() instanceof CropBlock crop)||!crop.isMaxAge(state))return false;
		harvest=p;try{return dig(p,false);}finally{harvest=null;}
	}
	boolean safe(BlockPos p){
		if(!j.level.hasChunkAt(p)||steps.contains(p)||p.equals(j.feet().below())||j.want.containsKey(p)&&!p.equals(harvest)||patched.contains(p)||j.level.getBlockEntity(p)!=null)return false;
		var s=j.level.getBlockState(p);
		if(!s.getFluidState().isEmpty()||s.getDestroySpeed(j.level,p)<0)return false;
		if(s.is(Blocks.SHORT_GRASS)||s.is(Blocks.TALL_GRASS))return true;
		if(s.getBlock() instanceof CropBlock crop){if(!crop.isMaxAge(s))return false;}
		else if(!s.is(BlockTags.LOGS)&&!stone.contains(s.getBlock().asItem())&&!soil.contains(s.getBlock().asItem()))return false;
		for(Direction d:Direction.values()){
			var q=p.relative(d); if(!j.level.hasChunkAt(q))return false;
			if(!j.sight.knows(q))continue; // what is behind a block shows when it is gone
			var n=j.level.getBlockState(q);
			if(!n.getFluidState().isEmpty()||n.is(Blocks.TNT)||n.getBlock() instanceof FallingBlock&&d==Direction.UP||j.level.getBlockEntity(q)!=null&&!n.is(Blocks.BEE_NEST))return false;
		}
		return !j.mc.player.getBoundingBox().move(0,-.15,0).intersects(new AABB(p));
	}
	boolean ground(BlockPos p){
		if(!j.level.hasChunkAt(p)||!j.level.getFluidState(p).isEmpty()||!j.level.getFluidState(p.above()).isEmpty()||Planner.harms(j.level.getBlockState(p),j.level.getBlockState(p.below()))||!Planner.standable(j.level,p)||j.edge(p))return false;
		for(Direction d:Direction.Plane.HORIZONTAL){
			var q=p.relative(d);
			if(!j.level.hasChunkAt(q)||j.level.getFluidState(q).is(FluidTags.LAVA)||j.level.getFluidState(q.below()).is(FluidTags.LAVA))return false;
		}
		return true;
	}
	boolean routeSafe(BlockPos q){
		return ground(q);
	}
	boolean walk(BlockPos p,Planner.Flood f){return walk(p,f,List.of(),q->false,(q,was)->{});}
	/** The same, breaking what may be broken of this work on the way (OnTheWay), past the drops that lie near it and round mobs that were seen. */
	private boolean walk(BlockPos p,Planner.Flood f,List<BlockPos> work,java.util.function.Predicate<BlockPos> may,java.util.function.BiConsumer<BlockPos,BlockState> gone){
		var path=f.path(p);
		if(path==null||path.size()>64||!ground(p)||path.stream().anyMatch(q->!routeSafe(q)))return false;
		if(p.equals(j.feet()))return true;
		var way=round(p,f,this::routeSafe);
		if(way==f)way=past(p,f,pendingDrops,this::routeSafe);
		if(way==null)return false;
		int far=j.feet().distManhattan(p);var timed=Mind.begin("walk","",j.age);var had=bagNow();
		boolean ok=j.miner.onWay.walk(p,way,work,may,gone);
		if(far>3)timed.end(ok,ok?far:0,0,j.age);
		if(!ok)Mind.events.fire(Events.Type.PATH_BLOCKED,j.age,"walk",Recall.at(p),far);
		if(!flushing&&!fetching)taken(had); // whoever fetches drops tells of all of them at the end
		pendingDrops.removeIf(this::fetched);
		return ok;
	}
	private boolean hiding;private long hidAt=-9999;
	/** The way as it is when no mob is near it; another one round them, or first a while out of their sight, when that costs less than going on (Hazards). Null: better stay. */
	Planner.Flood round(BlockPos to,Planner.Flood f,java.util.function.Predicate<BlockPos> ok){
		var perils=j.miner.perils;var t=j.fight.threats();var old=perils.avoidable(f.from,to);if(t.isEmpty()&&old.isEmpty()||hiding)return f; // old: where they came before at this hour
		var path=f.path(to);if(path==null)return f;double before=perils.lostBefore(old,path),lost=perils.lost(t,f.from,path)+before;
		if(lost<.5)return f;
		var other=Ways.through(j.level,f,List.of(to),q->ok.test(q)?(Hazards.at(t,q.getX()+.5,q.getY(),q.getZ()+.5)*4+Ambush.at(old,q.getX()+.5,q.getY(),q.getZ()+.5))*Hazards.HEALTH:Double.POSITIVE_INFINITY,j::breathe);
		if(other!=null&&other.path(to).size()>64)other=null;
		double no=Double.POSITIVE_INFINITY,straight=path.size()*4,round=other==null?no:other.path(to).size()*4;
		BlockPos cover=!t.isEmpty()&&lost>2&&j.age-hidAt>1200?perils.cover(f,t):null; // not again and again from somebody who does not go away
		var c=Hazards.choose(straight,lost,round,other==null?0:perils.lost(t,f.from,other.path(to))+perils.lostBefore(old,other.path(to)),cover==null?no:f.cost.get(cover)*8+200+straight,cover==null?0:perils.lost(t,f.from,f.path(cover))+before,j.mc.player.getHealth());
		j.say(t.isEmpty()?"attacked there before":"mobs near the way",c.way().name().toLowerCase(Locale.ROOT)+": "+c.why());
		if(!t.isEmpty())Mind.events.fire(Events.Type.THREAT,j.age,t.getFirst().what(),Recall.at(BlockPos.containing(t.getFirst().x(),t.getFirst().y(),t.getFirst().z())),t.size());
		if(c.way()==Hazards.Way.DETOUR)return other;
		if(c.way()!=Hazards.Way.SHELTER)return c.way()==Hazards.Way.STAY?null:f;
		hiding=true;hidAt=j.age;
		try{
			if(!cover.equals(j.feet())&&!j.walk(cover,f))return null;
			j.releaseAll();j.say("wait out of sight",cover.toShortString());
			j.until(()->perils.lost(j.fight.threats(),f.from,path)<.5,200+j.rhythm.extra(40,j.age));
		}finally{hiding=false;}
		var fresh=Planner.flood(j.level,j.feet(),j.feet(),Math.min(80,j.feet().distManhattan(to)+12),null,1,j::breathe);
		var now=fresh.path(to);return now==null||now.size()>64||now.stream().anyMatch(q->!ok.test(q))?null:fresh;
	}
	/** Drops of the blocks it broke that lie round this place. */
	List<net.minecraft.world.entity.item.ItemEntity> items(BlockPos p){return j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(p).expandTowards(0,-5,0).inflate(2),e->e.isAlive());}
	/** When each block broke: its drop may show some ticks later. */
	private final Map<BlockPos,Long> fell=new HashMap<>();
	/** Nothing lies round this broken block any more, and nothing is still to come. */
	boolean fetched(BlockPos p){return j.age-fell.getOrDefault(p,-99L)>Mind.patience(Latency.Kind.BREAK,10)&&!j.pending(p)&&items(p).isEmpty();}
	/** The same way with small bends past drops that lie near it, so that they are picked up in passing. The view stays free for the work. */
	Planner.Flood past(BlockPos to,Planner.Flood f,Collection<BlockPos> broken,java.util.function.Predicate<BlockPos> ok){
		if(broken.isEmpty())return f;
		var path=f.path(to);Set<net.minecraft.world.entity.item.ItemEntity> l=new LinkedHashSet<>();
		for(BlockPos p:broken)for(var e:items(p))if(e.onGround())l.add(e);
		if(l.isEmpty())return f;
		var drops=new ArrayList<>(l);var at=drops.stream().map(e->new double[]{e.getX(),e.getY(),e.getZ()}).toList();
		List<BlockPos> via=new ArrayList<>();
		for(var b:Detour.bends(Ways.corners(f.from,path),at,Math.max(3,path.size()*.35))){
			BlockPos q=drops.get(b.drop()).blockPosition();
			if(!f.contains(q)||!ok.test(q)){BlockPos near=null;for(Direction d:Direction.Plane.HORIZONTAL)if(f.contains(q.relative(d))&&ok.test(q.relative(d))){near=q.relative(d);break;}q=near;}
			if(q!=null&&!via.contains(q)&&!q.equals(f.from)&&!q.equals(to))via.add(q);
		}
		if(via.isEmpty())return f;
		via.add(to);
		var bent=Ways.through(j.level,f,via,q->ok.test(q)?0:Double.POSITIVE_INFINITY,j::breathe);
		if(bent==null||bent.path(to).size()>64)return f;
		j.say("past the drops",via.size()-1+" on the way to "+to.toShortString());return bent;
	}
	/** What is in the bag, by kind. */
	Map<Item,Integer> bagNow(){Map<Item,Integer> m=new HashMap<>();for(ItemStack x:j.bag())if(!x.isEmpty())m.merge(x.getItem(),x.getCount(),Integer::sum);return m;}
	/** Tells the listeners what came into the bag since then. */
	void taken(Map<Item,Integer> had){for(var e:bagNow().entrySet()){int n=e.getValue()-had.getOrDefault(e.getKey(),0);if(n>0)Mind.events.fire(Events.Type.DROP_TAKEN,j.age,Recall.id(e.getKey()),Recall.at(j.feet()),n);}}
	/** A block that the character broke and that was seen gone: for the log, for the listeners and for the memory of this world. */
	void broke(BlockPos p,BlockState was){
		if(fell.size()>400)fell.values().removeIf(t->j.age-t>200);fell.put(p.immutable(),j.age);Heard.broke(p,was);
		String id=Recall.id(was);Mind.events.fire(Events.Type.BLOCK_BROKEN,j.age,id,Recall.at(p),1);Recall.took(j,p,was);
		if(was.is(BlockTags.LOGS)&&!ready()&&stumps.size()<64&&(j.level.getBlockState(p.below()).is(Blocks.DIRT)||j.level.getBlockState(p.below()).is(Blocks.GRASS_BLOCK)))stumps.put(p.immutable(),was);
		var o=new com.google.gson.JsonObject();var me=j.mc.player;o.addProperty("broke",Recall.at(p));o.addProperty("id",id);o.addProperty("x",me.getX());o.addProperty("y",me.getY());o.addProperty("z",me.getZ());o.addProperty("yaw",me.getYRot());o.addProperty("pitch",me.getXRot());j.chose(o);
	}
	/** So near it is at home. */ private static final int HOME=12;
	/** Nowhere to go back to: Survive and the player's own gathering live where they stand. Hunger is then a reason to go on and look for food, not to stop; only the night and a full bag count. */
	boolean free;
	String away(double next){return away(next,null);}
	/** One more of this goes into the bag: an empty slot, or a stack of it that is not full. */
	boolean fits(Item i){return j.bag().stream().anyMatch(x->x.isEmpty()||i!=null&&x.is(i)&&x.getCount()<x.getMaxStackSize());}
	private String away(double next,Item need){
		j.home=j.feet();
		if(!fits(need))return "the bag is full";
		return j.level.canSeeSky(j.feet())&&!Daylight.go(j.survival.time(),j.survival.sky(),next)?"it gets dark outside":null;
	}
	/** It came home because something ran out, and still lacks it. */ private String lacks;private long lackedAt=-9999;private boolean settling;
	/** Reason to go home before something runs out, or null. need: what it is out for (food may be got close by also when there is none left); next: seconds until this is asked again. At home there is nothing to turn back from, but it does not go out again for as long as it lacks what it came back for. */
	private String turnBack(BlockPos home,Item need,double next){
		if(home==null||settling||Ready.off)return null;
		if(free)return away(next,need);
		int far=j.feet().distManhattan(home);
		if(need!=null&&far<=48&&(need==Items.WHEAT||Care.plain(new ItemStack(need))))return null;
		if(far>HOME){
			String why=Ready.turnBack(j,home,next,Rations.Work.GATHER);
			return why!=null||need==null?why:j.filling.goHome(home,next,Set.of(need)); // and before the drops do not fit any more
		}
		if(lacks!=null)lacks=Ready.turnBack(j,10,0,0,next,Rations.Work.GATHER);
		return lacks;
	}
	/** Goes home and sees to what runs out, as far as that can be done there: puts away what nobody needs, waits for the light, gets food. True: it may go out again. */
	private boolean settle(BlockPos home,Item need,String why){
		if(settling)return false;
		j.say("turn back",why);
		if(j.feet().distManhattan(home)>HOME&&!(trail!=null&&trail.home().equals(Recall.cell(home))&&backHome())&&!j.reach(home))return false;
		if(lacks!=null&&j.age-lackedAt<1200)return false; // tried a moment ago
		lacks=why;settling=true;
		try{
			if(j.bag().stream().noneMatch(ItemStack::isEmpty)?j.supply.dropOff(24,need==null?Set.of():Set.of(need)):j.filling.unload(need==null?Set.of():Set.of(need)))j.reach(home);
			daylight();
			j.survival.packFood(Rations.Work.GATHER,180,30,auto||j.survival.active); // hunting only where it lives by itself
			if(j.feet().distManhattan(home)>HOME)j.reach(home);
		}finally{settling=false;}
		lackedAt=j.age;
		return turnBack(home,need,15)==null;
	}
	/** Until it is light enough to go out: under a roof or behind walls when that can be had, else where it stands. */
	private void daylight(){
		boolean tried=false;
		for(int n=0;n<14000&&!Daylight.go(j.survival.time(),j.survival.sky(),60);n++){
			if(n==0){j.releaseAll();j.say("wait","for the light");}
			if(night()&&!tried){tried=true;shelter();}
			j.tick();
			if(n%200==199){j.eat();j.releaseAll();}
		}
	}

	/** After a fight, a meal or another interruption: the same block again, from the old place if need be, with the same tool, the crosshair on it. False: gone, changed or not safe any more, so it is planned anew. */
	boolean resume(BlockPos p,BlockState was,Item tool,BlockPos stood){return resume(p,was,tool,stood,this::safe,(to,f)->walk(to,f),this::aim);}
	/** ok, go, aim: the checks, the walk and the aiming of whoever does the work. */
	boolean resume(BlockPos p,BlockState was,Item tool,BlockPos stood,java.util.function.Predicate<BlockPos> ok,java.util.function.BiPredicate<BlockPos,Planner.Flood> go,java.util.function.Predicate<BlockPos> aim){
		var s=j.level.getBlockState(p);var me=j.mc.player;String need=tool==null?"":Recall.id(tool);
		boolean reaches=Planner.line(j.level,me,p,j.feet(),me.getEyePosition())!=null;
		var f=reaches?null:Planner.flood(j.level,j.feet(),j.feet(),Math.min(40,j.feet().distManhattan(stood)+8),null,1,j::breathe);
		var now=new Resume.Now(Recall.id(s),tool==null?"":me.getMainHandItem().isEmpty()?"":Recall.id(me.getMainHandItem().getItem()),tool==null||j.find(x->x.is(tool)&&!Care.worn(x))>=0,Recall.cell(j.feet()),reaches,s.isAir()||ok.test(p),f!=null&&f.contains(stood));
		var steps=Resume.steps(new Resume.Work(Recall.cell(p),Recall.id(was),need,Recall.cell(stood)),now,s.isAir());
		j.say("back to the same block",p.toShortString()+": "+steps);
		for(var step:steps)switch(step){
			case GONE,GIVE_UP->{return false;}
			case WALK_BACK->{if(!go.test(stood,f))return false;}
			case TAKE_TOOL->{if(!j.select(tool))return false;j.holds(tool);}
			case AIM->{if(!aim.test(p)||!ok.test(p)||j.level.getBlockState(p).getBlock()!=was.getBlock())return false;}
		}
		return true;
	}
	/** How often a fight or a danger broke into the work. */
	int breaks(){return j.fight.times+j.miner.perils.times;}

	/** The grown leaves between this eye and the middle of the block, the nearest first. Null: too far, or something else is in between. */
	List<BlockPos> leavesTo(Vec3 eye,BlockPos p,double reach){
		Vec3 way=Vec3.atCenterOf(p).subtract(eye);double far=way.length();if(far>reach)return null;
		List<BlockPos> l=new ArrayList<>();
		for(double d=0;d<far;d+=.05){
			BlockPos q=BlockPos.containing(eye.add(way.scale(d/far)));if(q.equals(p))return l;
			if(!l.isEmpty()&&l.getLast().equals(q))continue;
			var s=j.level.getBlockState(q);if(s.getShape(j.level,q).isEmpty())continue;
			if(!s.is(BlockTags.LEAVES)||s.getOptionalValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT).orElse(true)||j.want.containsKey(q))return null; // set by somebody, or a wall
			l.add(q);
		}
		return l;
	}
	/** A trunk behind its own branches (spruce, jungle bush): to the place with the fewest leaves in between, and these are broken. True: it is in the open from here. */
	private boolean uncover(BlockPos p,Planner.Flood f){
		if(!j.level.getBlockState(p).is(BlockTags.LOGS))return false;
		record Spot(BlockPos at,int cost){}
		List<Spot> l=new ArrayList<>();
		for(BlockPos q:f.prev.keySet()){
			if(q.distSqr(p)>30||q.below().equals(p)||!q.equals(j.feet())&&(j.raised>0||!ground(q)))continue; // where it stands is good, on its own pillar too
			var hidden=leavesTo(Vec3.atBottomCenterOf(q).add(0,1.62,0),p,Planner.PLAN_REACH-.35);if(hidden!=null)l.add(new Spot(q,f.cost.get(q)+8*hidden.size()));
		}
		l.sort(Comparator.comparingInt(Spot::cost));int tried=0;if(l.isEmpty())j.say("no place to cut the leaves from",p.toShortString());
		for(Spot k:l){
			if(++tried>6||j.dead)return false;
			if(!k.at.equals(j.feet())&&!walk(k.at,k.at.equals(j.feet())||f.from.equals(j.feet())?f:Planner.flood(j.level,j.feet(),j.feet(),40,p,1,j::breathe)))continue;
			j.stopped(3);
			for(int n=0;n<8;n++){
				if(Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition())!=null)return true;
				var hidden=leavesTo(j.mc.player.getEyePosition(),p,Planner.REACH);if(hidden==null||hidden.isEmpty()){j.say("no line through the leaves",p.toShortString()+(hidden==null?": something else is in between":""));break;}
				if(!leaf(hidden.getFirst(),p))break;
			}
		}
		return false;
	}
	/** A tree far off, the ground under it not seen yet: closer to it first, and a look from there. True: at least 3 blocks nearer. */
	private boolean nearer(BlockPos p,Planner.Flood f){
		BlockPos me=j.feet();double now=flat(me,p);if(now<7||!j.level.getBlockState(p).is(BlockTags.LOGS))return false;
		List<BlockPos> l=new ArrayList<>();for(BlockPos q:f.prev.keySet())if(flat(q,p)<now-3&&f.cost.get(q)<=60&&ground(q))l.add(q);
		l.sort(Comparator.comparingDouble(q->flat(q,p)+.1*f.cost.get(q)));int tried=0;
		for(BlockPos q:l){if(++tried>150||j.dead)return false;if(tried%16==0)j.breathe();if(f.path(q).stream().allMatch(this::routeSafe)&&walk(q,f)){j.say("closer to the tree",p.toShortString());return flat(j.feet(),p)<now-3;}if(!j.feet().equals(me))return flat(j.feet(),p)<now-3;}
		return false;
	}
	/** Breaks this leaf, the first on the line to the trunk: it looks at the trunk, for the leaf's own middle is mostly hidden by others. */
	private boolean leaf(BlockPos q,BlockPos p){
		Vec3 d=Vec3.atCenterOf(p).subtract(j.mc.player.getEyePosition());
		j.releaseAll();j.turn((float)Math.toDegrees(Math.atan2(-d.x,d.z)),(float)Math.toDegrees(-Math.atan2(d.y,Math.hypot(d.x,d.z))),60,.12);
		if(!j.aimed(q,2)){j.say("leaf not under the crosshair",q.toShortString());return false;}
		j.say("through the leaves",q.toShortString());j.hold(j.mc.options.keyAttack);
		try{for(int n=0;n<60&&hit(q)&&j.level.getBlockState(q).is(BlockTags.LEAVES);n++)j.tick();}finally{if(!j.dead)j.release(j.mc.options.keyAttack);}
		return j.level.getBlockState(q).isAir();
	}
	boolean aim(BlockPos p){
		var c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		if(c==null){
			if(j.raised>0)return uncover(p,Planner.flood(j.level,j.feet(),j.feet(),1,p,1,j::breathe))&&aim(p); // on a pillar: no step off it, only the leaves in between
			int radius=Math.min(128,Math.max(40,j.feet().distManhattan(p)+12));
			var f=Planner.flood(j.level,j.feet(),j.feet(),radius,p,1,j::breathe);
			var k=Planner.reach(j.level,j.mc.player,p,f,new HashSet<>());
			if(k==null&&(uncover(p,f)||nearer(p,f)))return aim(p);
			if(k==null){j.say("cannot reach",p.toShortString()+" "+j.level.getBlockState(p).getBlock()+", "+f.prev.size()+" cells to stand");return false;}
			if(!walk(k.stance(),f)){
				var options=new ArrayList<BlockPos>();
				for(var q:f.prev.keySet())if(q.distSqr(p)<20&&ground(q))options.add(q);
				options.sort(Comparator.comparingInt(q->f.cost.get(q)));
				boolean reached=false;
				for(var q:options)if(Planner.line(j.level,j.mc.player,p,q,Vec3.atBottomCenterOf(q).add(0,1.62,0))!=null&&walk(q,f)){reached=true;break;}
				if(!reached)return false;
			}
			c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		}
		if(c==null)return false;
		if(batching&&hit(p)&&j.mc.player.onGround()){j.aiming=false;j.still();return true;}
  j.releaseAll();
  if(batching){
   j.look(c.yaw(),c.pitch());
   for(int n=0;n<60&&!hit(p);n++)j.tick();
   j.aiming=false;j.still();
   if(hit(p))return true;
  }
  j.turn(c.yaw(),c.pitch(),60,.12); if(j.aimed(p,2))return true;
		j.stopped(3);
		c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		if(c==null)return false;
		j.turn(c.yaw(),c.pitch(),60,.12);return j.aimed(p,2);
	}
	boolean approach(BlockPos p){
		if(!j.level.hasChunkAt(p)||j.level.getBlockState(p).isAir())return false;
		int radius=Math.min(128,Math.max(40,j.feet().distManhattan(p)+12));
		var f=Planner.flood(j.level,j.feet(),j.feet(),radius,p,1,j::breathe);
		var near=new ArrayList<BlockPos>();
		for(BlockPos q:f.prev.keySet())if(q.distSqr(p)<=6&&!q.equals(j.feet())&&ground(q))near.add(q);
		near.sort(Comparator.comparingInt(q->f.cost.get(q)));
		for(BlockPos q:near){
			if(Planner.line(j.level,j.mc.player,p,q,Vec3.atBottomCenterOf(q).add(0,1.62,0))==null)continue;
			if(walk(q,f)){j.releaseAll();j.stopped(5);return true;}
		}
		return false;
	}
	private boolean dirt(int n,int depth){int was=looks;looks=0;try{return obtain(Items.DIRT,n,depth+1);}finally{looks=was;}}
	/** The rest of a tall tree, above reach from the ground: up beside the trunk on dirt, what can be reached from there comes off, and down again. */
	private boolean climb(BlockPos p,List<BlockPos> all,int depth){
		if(j.raised!=0||p.getY()-j.feet().getY()<5||!j.survival.tree(p)||!j.mc.player.onGround())return false;
		var f=Planner.flood(j.level,j.feet(),j.feet(),24,p,1,j::breathe);BlockPos at=null;int up=0;
		for(int gap=3;gap<=4&&at==null;gap++)for(BlockPos q:f.prev.keySet()){ // one lower where the wide leaves are in the way
			int dx=Math.abs(q.getX()-p.getX()),dz=Math.abs(q.getZ()-p.getZ()),h=p.getY()-gap-q.getY();
			if(dx+dz==0||dx>2||dz>2||gap==4&&dx+dz>3||h<1||h>11||at!=null&&f.cost.get(q)>=f.cost.get(at)||!ground(q))continue;
			boolean free=true;for(int k=0;k<=h+1&&free;k++)free=j.level.getBlockState(q.above(k)).isAir();
			if(free){at=q;up=h;}
		}
		if(at==null||j.count(Items.DIRT)<up&&!dirt(up,depth))return false;
		if(!j.feet().equals(at)&&!walk(at,Planner.flood(j.level,j.feet(),j.feet(),32,null,1,j::breathe)))return false;
		j.releaseAll();j.stopped(5);
		try{
			if(!j.raise(up))return false;
			var near=new LinkedHashSet<BlockPos>();var stem=new ArrayList<BlockPos>();
			for(BlockPos q=p;q.getY()>=j.feet().getY()&&j.level.getBlockState(q).is(BlockTags.LOGS);q=q.below())stem.add(q);
			near.addAll(stem.reversed());near.addAll(all); // a log under this one is in the way from here: that one first
			for(BlockPos q:near)if(q.getY()>=j.feet().getY()&&q.distSqr(j.feet())<=25&&j.level.getBlockState(q).is(BlockTags.LOGS))dig(q,false);
			shake();
			return j.level.getBlockState(p).isAir();
		}finally{if(!j.dead){j.lower();j.releaseAll();}}
	}
	/** From the pillar: logs that came to lie on the leaves fall down when the leaf under them is cut. */
	private void shake(){
		AABB round=j.mc.player.getBoundingBox().inflate(4,5,4);landed(round,12);
		for(var e:j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,round,e->e.isAlive()&&log(e.getItem())&&e.getY()>j.mc.player.getY()-1)){
			for(int n=0;n<6&&!j.dead&&e.isAlive()&&e.onGround();n++){
				BlockPos q=BlockPos.containing(e.getX(),e.getY()-.1,e.getZ());if(!j.level.getBlockState(q).is(BlockTags.LEAVES))break;
				var hidden=leavesTo(j.mc.player.getEyePosition(),q,Planner.REACH);if(hidden==null||!leaf(hidden.isEmpty()?q:hidden.getFirst(),q))break;
				j.ticks(3);
			}
		}
	}
	/** All the bag holds, to see a pick-up. */ private int total(){int n=0;for(ItemStack x:j.bag())n+=x.getCount();return n;}
	/** Until the server answered for the broken block and a drop lies round it, or something came into the bag, at most this many ticks. A block that drops nothing waits it out. */
	boolean dropped(BlockPos p,int most){int had=total();AABB area=new AABB(p).expandTowards(0,-5,0).inflate(2);return j.until(()->!j.pending(p)&&(total()!=had||!j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()).isEmpty()),Mind.patience(Latency.Kind.BREAK,most));}
	/** Until every drop in this box lies on the ground, at most this many ticks. */
	boolean landed(AABB area,int most){return j.until(()->j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()&&!e.onGround()).isEmpty(),most);}
	boolean hit(BlockPos p){return j.mc.hitResult instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK&&p.equals(h.getBlockPos());}
	// A batch is always a subset of the original authorised job. Never infer permission from proximity.
 private boolean batching;
 private BlockPos following;
 private final List<BlockPos> pendingDrops=new ArrayList<>();
 private void flushDrops(){
  if(pendingDrops.isEmpty())return;
  j.release(j.mc.options.keyAttack);var had=bagNow();flushing=true;
  try{flushDrops1();}finally{flushing=false;pendingDrops.clear();}
  taken(had);
 }
 private boolean flushing,fetching;
 private void flushDrops1(){
  dropped(pendingDrops.getLast(),10);
  tour(pendingDrops,q->true);
  while(!pendingDrops.isEmpty()){
   var me=j.feet();
   var p=java.util.Collections.min(pendingDrops,Comparator.comparingDouble(q->q.distSqr(me)));
   pendingDrops.remove(p);
   if(!items(p).isEmpty()&&!collect(p))
    j.say("drop not recovered",p.toShortString());
  }
 }
 private int runGroups(List<BlockPos> candidates,Item need,int amount,boolean quarry){
  if(candidates.isEmpty()||patch&&!quarry)return 0;
  var todo=new LinkedHashSet<BlockPos>();
  int baseY=j.feet().getY();
  boolean exposed=!quarry&&candidates.stream().anyMatch(p->p.getY()>=baseY&&!j.sight.solid(p.above()));
  for(var p:candidates){
   var state=j.level.getBlockState(p);
   if(exposed&&(j.pr().oldHands||!state.is(BlockTags.LOGS))&&(p.getY()<baseY||j.sight.solid(p.above())))continue; // a trunk is taken whole: every log of it has another one on top
   if(state.is(BlockTags.LOGS)||stone.contains(state.getBlock().asItem())||soil.contains(state.getBlock().asItem()))todo.add(p);
  }
  int[] count={0};
  var planner=new HarvestPlan(this);
  int had=need==null?0:j.count(need);
  var timed=Mind.begin(skill(need),need==null?"quarry":Recall.id(need),j.age);
  var way=todo.isEmpty()?null:way(todo.getFirst(),need,quarry?todo.size():Math.min(amount-had,todo.size()));
  if(way!=null)planner.reach=way.reach(Trace.Kind.BREAK);
  int fetchAt=way==null?24:way.dropsAfter();boolean through=false;
  // broken while the feet are still on the way: exactly the blocks of this job, with the same checks, and only when lava behind them could be shut out
  java.util.function.Predicate<BlockPos> may=p->{
   if(!todo.contains(p)||planner.kept(p)||!safe(p)||!quarry&&(drop(j.level.getBlockState(p))!=need||j.count(need)+lying(need)>=amount)||quarry&&!insideMarked(p)||j.mc.player.getHealth()<=8)return false;
   if(j.miner.pick.plugCount()>0)return true;
   for(Direction d:Direction.values())if(!j.sight.knows(p.relative(d)))return false;
   return true;
  };
  java.util.function.BiConsumer<BlockPos,BlockState> gone=(p,was)->{todo.remove(p);pendingDrops.add(p);count[0]++;broke(p,was);};
  try{
   while(!todo.isEmpty()&&(quarry||!enough(need,amount))){
    if(j.mc.player.getFoodData().getFoodLevel()<=6||j.mc.player.getHealth()<=8||!fits(quarry?null:need)||!quarry&&turnBack(home(),need,10)!=null)break; // the marked box has its own rules (clear)
    var nearby=new ArrayList<>(todo);
    if(quarry){
     nearby.removeIf(p->!exposed(p)); // what is still shut in on all sides cannot be reached yet
     if(lanes!=null){var order=lanes.order();nearby.sort((p,q)->order.compare(Recall.cell(p),Recall.cell(q)));}
     else{BlockPos here=j.feet();nearby.sort(Comparator.comparingDouble((BlockPos p)->p.distSqr(here)).thenComparingLong(BlockPos::asLong));}
    }
    int left=quarry?0:amount-j.count(need)-lying(need);
    var group=planner.choose(nearby,quarry?5:left,quarry?HarvestPlan.COUNTS:left);
    if(group==null)break;
    var order=new ArrayList<>(group.order());int before=count[0];
    if(group.route()!=null){
     // the drops of a section are fetched before it is left; on a short step they are picked up in passing
     if(!pendingDrops.isEmpty()&&leaves(group.stand(),quarry)){flushDrops();continue;}
     ready(order.getFirst());
     var work=new ArrayList<>(order);for(BlockPos p:nearby)if(work.size()<24&&!work.contains(p))work.add(p);
     approaching=order.getFirst();
     try{if(!walk(group.stand(),group.route(),work,may,gone))break;}finally{approaching=null;}
     var held=j.miner.onWay.held();if(held!=null){order.remove(held);order.addFirst(held);} // begun on the way: the button is still down on it
    }
    batching=true;
    try{
     for(int i=0;i<order.size();i++){
      var p=order.get(i);var state=j.level.getBlockState(p);
      if(state.isAir()){todo.remove(p);continue;}
      if(!safe(p)||!quarry&&drop(state)!=need||quarry&&!insideMarked(p))break;
      if(!quarry&&enough(need,amount)||j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=6)break;
      if(Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition())==null)break;
      following=i+1<order.size()?order.get(i+1):null;
      if(!dig(p,quarry))break;
      todo.remove(p);count[0]++;
     }
    }finally{batching=false;following=null;if(!j.dead)j.release(j.mc.options.keyAttack);}
    if(pendingDrops.size()>=fetchAt)flushDrops();
    if(before==count[0]&&group.route()==null)break; // it stood still and broke nothing
    if(before==count[0]&&++stuck>3)break;
    if(before!=count[0])stuck=0;
    j.breathe();
   }
   flushDrops();through=true;
  }finally{pendingDrops.clear();stuck=0;if(!j.dead)j.release(j.mc.options.keyAttack);}
  int got=need==null?count[0]:Math.max(0,j.count(need)-had);
  if(count[0]>0||got>0)timed.end(got>0,got,0,j.age);
  if(through&&way!=null&&j.age-timed.from()>=100)way.end(got>0,got,j.age-timed.from()); // less than that was over before it began
  candidates.removeIf(p->j.level.getBlockState(p).isAir());
  return count[0];
 }
 private int stuck;
 /** What may be done one way or another here, compared only with the same block, tool and amount. */
 private Better way(BlockPos p,Item need,int size){
  var b=j.level.getBlockState(p);int t=j.miner.pick.tool(b);
  return new Better(j,skill(need)+" "+Recall.id(b)+" "+(t<0?"hand":Recall.id(j.bag().get(t).getItem())),size);
 }
 /** Under which name the time for it is measured. */
 private static String skill(Item need){return need==null?"dig":new ItemStack(need).is(ItemTags.LOGS)?"chop":Ore.of(need)!=null||stone.contains(need)?"mine":"dig";}
 /** The order the marked quarry is emptied in, for as long as clear() runs. */
 private Lanes lanes;
 private BlockPos home(){return j.home;}
 /** In the bag and on the ground together. The drop of the last block is waited for when it may be the one that is missing. */
 private boolean enough(Item need,int amount){
  if(j.count(need)+lying(need)>=amount)return true;
  if(pendingDrops.isEmpty())return false;
  pendingDrops.removeIf(this::fetched);
  if(pendingDrops.isEmpty()||j.count(need)+pendingDrops.size()<amount)return false;
  j.release(j.mc.options.keyAttack);dropped(pendingDrops.getLast(),10);return j.count(need)+lying1(need)>=amount; // nothing is broken while it only waits
 }
 /** Of this item, how many lie where it broke something and has not been yet. */
 private int lying(Item need){
  if(need==null||pendingDrops.isEmpty())return 0;
  if(lyingAt==j.age&&lyingOf==need)return lyingN;
  lyingAt=j.age;lyingOf=need;return lyingN=lying1(need);
 }
 private long lyingAt=-1;private Item lyingOf;private int lyingN;
 private int lying1(Item need){
  Set<net.minecraft.world.entity.item.ItemEntity> l=new HashSet<>();for(BlockPos p:pendingDrops)l.addAll(items(p));
  int n=0;for(var e:l)if(e.getItem().is(need))n+=e.getItem().getCount();return n;
 }
 private boolean exposed(BlockPos p){for(Direction d:Direction.values()){var q=p.relative(d);if(j.level.hasChunkAt(q)&&j.level.getBlockState(q).getCollisionShape(j.level,q).isEmpty())return true;}return false;}
 /** Does the next step leave drops behind that would need a way of their own later? */
 private boolean leaves(BlockPos stand,boolean quarry){
  if(quarry&&lanes!=null&&lanes.leaves(pendingDrops.stream().map(Recall::cell).toList(),stand.getX(),stand.getZ(),6))return true;
  return pendingDrops.stream().anyMatch(p->p.distSqr(stand)>100);
 }
 /** The tool for this block into the hand before the feet set off, so that the first one can be begun on the way. */
 void ready(BlockPos p){
  int i=j.miner.pick.tool(j.level.getBlockState(p));if(i<0||!Tasks.allowed(j.bag().get(i)))return;
  ItemStack t=j.bag().get(i);if(!t.isDamageableItem()||t.getItem()==j.mc.player.getMainHandItem().getItem())return;
  j.release(j.mc.options.keyAttack);
  if(i<9){if(i!=j.mc.player.getInventory().getSelectedSlot())j.tap(j.mc.options.keyHotbarSlots[i]);return;} // with the first step, nobody waits for it
  if(j.select(t.getItem()))j.holds(t.getItem());
 }
 boolean dig(BlockPos p,boolean quarry){
		int floor=j.feet().getY()-1;
		if(p.equals(j.feet().below())){
			var f=Planner.flood(j.level,j.feet(),j.feet(),4,null,1,j::breathe);
			for(Direction d:Direction.Plane.HORIZONTAL){
				var move=p.relative(d);
				if(walk(move,f)||walk(move.above(),f))break;
			}
		}
		if(!safe(p)||!fits(drop(j.level.getBlockState(p))))return false;
		var s=j.level.getBlockState(p);
		var tag=s.is(BlockTags.LOGS)?ItemTags.AXES:stone.contains(s.getBlock().asItem())?ItemTags.PICKAXES:ItemTags.SHOVELS;
		int i=j.find(x->Tasks.allowed(x)&&x.is(tag)&&!Care.worn(x)&&(!s.requiresCorrectToolForDrops()||x.isCorrectToolForDrops(s)));
		if(i<0&&s.requiresCorrectToolForDrops()){if(!j.miner.pick.mend(s))return false;i=j.miner.pick.tool(s);}
		if(tag==ItemTags.AXES)for(Item axe:List.of(Items.NETHERITE_AXE,Items.DIAMOND_AXE,Items.IRON_AXE,Items.STONE_AXE,Items.GOLDEN_AXE,Items.WOODEN_AXE)){
			int at=j.find(x->Tasks.allowed(x)&&x.is(axe)&&!Care.worn(x));if(at>=0){i=at;break;}
		}
		if(tag==ItemTags.PICKAXES)for(Item pick:List.of(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE,Items.IRON_PICKAXE,Items.STONE_PICKAXE)){
			int at=j.find(x->Tasks.allowed(x)&&x.is(pick)&&!Care.worn(x)&&x.isCorrectToolForDrops(s));
			if(at>=0){i=at;break;}
		}
		{int fast=j.miner.pick.tool(s);if(fast>=0&&j.bag().get(fast).isDamageableItem())i=fast;} // the fastest tool in the bag by the game's break time (Efficiency and Fortune counted), not only by its material
		if(i>=0&&j.bag().get(i).getItem()!=j.mc.player.getMainHandItem().getItem()){
			j.release(j.mc.options.keyAttack);
			var there=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());if(there!=null)j.look(there.yaw(),there.pitch()); // the head turns while the tool changes
		}
  Item tool=i>=0?j.bag().get(i).getItem():null;if(tool!=null&&!j.select(tool))return false;
		if(tool==null)j.tick();else j.holds(tool);
		if(!aim(p)||!safe(p)||!j.level.getBlockState(p).is(s.getBlock()))return false;
		for(int n=0;n<12&&!j.mc.player.onGround();n++)j.tick();
		if(!j.mc.player.onGround()||!hit(p))return false;
		if(s.requiresCorrectToolForDrops()&&!j.mc.player.getMainHandItem().isCorrectToolForDrops(s))return false;
		j.say(s.is(BlockTags.LOGS)?"chop":"mine",p.toShortString());
		j.digging=p;j.hold(j.mc.options.keyAttack);
		int most=Math.min(900,Game.ticksNow(j.mc.player,j.mc.player.getMainHandItem(),s,j.level)*2+40); // the game's break time for the tool in hand, as it stands now; it was a fixed 240
		BlockPos stood=j.feet();int breaks=breaks();
		try{for(int n=0;n<most&&hit(p)&&j.level.getBlockState(p).is(s.getBlock())&&safe(p);n++){
			j.tick();
			if(breaks==breaks())continue;
			breaks=breaks();if(!resume(p,s,tool,stood))break; // interrupted: everything is checked again before the button goes down
			j.hold(j.mc.options.keyAttack);n=0;
		}}
		finally{
   if(!j.dead&&(!batching||following==null||!hit(following)||!safe(following)||!j.level.getBlockState(p).isAir()||
    !j.level.getBlockState(following).is(s.getBlock())))j.release(j.mc.options.keyAttack);
  }
		j.sight.touch(p);j.sight.into(j.mc,p); // lava that was behind it: shut at once, before it runs
		for(Direction d:Direction.values())if(j.sight.lava(p.relative(d))){j.miner.pick.calm(p);break;}
		if(j.level.getBlockState(p).isAir())broke(p,s);
		if(batching&&j.level.getBlockState(p).isAir()){
   pendingDrops.add(p);
   if(following!=null&&!hit(following)&&safe(following)){
    var next=Planner.line(j.level,j.mc.player,following,j.feet(),j.mc.player.getEyePosition());
    if(next!=null)j.look(next.yaw(),next.pitch());
   }
   return true;
  }
  dropped(p,5);
  if(!j.level.getBlockState(p).isAir())return false;
		if(j.raised>0)return true; // picked up when it is down again
		if(!collect(p)){landed(new AABB(p).expandTowards(0,-5,0).inflate(2),5);if(!collect(p)){j.say("drop not recovered",p.toShortString());return false;}}
		if(!quarry&&patch&&drop(s)!=Items.DIRT&&p.getY()==floor&&j.count(Items.DIRT)>0&&j.level.getBlockState(p).isAir()&&!j.want.containsKey(p)){
			if(j.place(p,Blocks.DIRT.defaultBlockState(),false)){patched.add(p);j.pr().temporary.remove(p);BlueprintMod.saveWork();}
		}
		return true;
	}
	/** Where to stand for this drop: on it, or beside it where there is no room on it (under the rest of a trunk): a drop is taken from one block away. The nearest first. */
	private List<BlockPos> beside(net.minecraft.world.entity.Entity e,Planner.Flood f){
		List<BlockPos> l=new ArrayList<>();BlockPos at=e.blockPosition();
		if(ground(at)&&(f==null||f.contains(at)))l.add(at);
		List<BlockPos> round=new ArrayList<>();
		for(int dy:new int[]{0,-1})for(Direction d:Direction.Plane.HORIZONTAL){BlockPos q=at.relative(d).above(dy);if(ground(q)&&(f==null||f.contains(q)))round.add(q);}
		if(f!=null)round.sort(Comparator.comparingInt(f.cost::get));
		l.addAll(round);return l;
	}
	private boolean fetch(net.minecraft.world.entity.Entity e,Planner.Flood f){
		for(BlockPos q:beside(e,f)){
			if(!q.equals(j.feet())&&!walk(q,f.from.equals(j.feet())?f:Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe)))continue;
			if(j.until(()->!e.isAlive(),6))return true;
			// one step further towards it, up to the block that is in the way
			var o=e.position();
			for(int n=0;n<8&&e.isAlive()&&!j.dead;n++){var me=j.mc.player.position();if(Math.hypot(o.x-me.x,o.z-me.z)<.35)break;j.steer(o.x-me.x,o.z-me.z,false);j.tick();}
			j.halt();
			if(j.until(()->!e.isAlive(),4))return true;
		}
		return !e.isAlive();
	}
	/**
	 * All drops that lie round these places in one walk: always on to the one that begins the shortest round, without a stop and without a look down, and further as soon as it is in the bag.
	 * What this does not get (under a ledge, in a corner) is left to collect().
	 */
	void tour(Collection<BlockPos> broken,java.util.function.Predicate<BlockPos> ok){
		if(j.pr().oldHands||broken.isEmpty()||j.dead)return;
		Set<net.minecraft.world.entity.Entity> no=new HashSet<>();
		try{
			for(int legs=0;legs<96&&!j.dead;legs++){
				if(j.mc.player.getHealth()<=8)return;
				Set<net.minecraft.world.entity.item.ItemEntity> l=new LinkedHashSet<>();
				for(BlockPos p:broken)for(var e:items(p))if(!no.contains(e)&&fits(e.getItem().getItem()))l.add(e);
				if(l.isEmpty())return;
				var f=Planner.flood(j.level,j.feet(),j.feet(),24,null,1,j::breathe);
				record Stop(net.minecraft.world.entity.item.ItemEntity e,BlockPos at){}
				List<Stop> stops=new ArrayList<>();
				for(var e:l){BlockPos q=near(e,f,ok);if(q==null){if(e.onGround())no.add(e);}else stops.add(new Stop(e,q));}
				if(stops.isEmpty()){if(l.stream().allMatch(no::contains))return;j.tick();continue;} // still falling
				stops.sort(Comparator.comparingInt(s->f.cost.get(s.at)));
				var some=stops.subList(0,Math.min(9,stops.size()));
				int first=Round.first(some.stream().map(s->new double[]{s.at.getX(),s.at.getY(),s.at.getZ()}).toList(),some.stream().mapToDouble(s->f.cost.get(s.at)).toArray());
				var go=some.get(first);
				j.say("drops",l.size()+" to fetch");
				if(!go.at.equals(j.feet())&&!j.arriving(2,()->!go.e.isAlive(),()->walk(go.at,f))&&go.e.isAlive()){no.add(go.e);continue;}
				if(!go.e.isAlive())continue;
				if(go.e.tickCount<12){j.halt();j.until(()->!go.e.isAlive(),12-go.e.tickCount);if(!go.e.isAlive())continue;} // nobody can pick it up yet
				for(int n=0;n<8&&go.e.isAlive()&&!j.dead;n++){var o=go.e.position();var me=j.mc.player.position();if(Math.hypot(o.x-me.x,o.z-me.z)<.35)break;j.steer(o.x-me.x,o.z-me.z,false);j.tick();}
				if(go.e.isAlive()){j.halt();if(!j.until(()->!go.e.isAlive(),4))no.add(go.e);}
			}
		}finally{if(!j.dead)j.halt();}
	}
	/** Straight to this one drop, also down two blocks, and on as soon as it is in the bag. */
	boolean take(net.minecraft.world.entity.item.ItemEntity e){
		if(e==null||!e.isAlive())return true;
		for(int go=0;go<2&&e.isAlive()&&!j.dead;go++){
			var f=Planner.flood(j.level,j.feet(),j.feet(),24,null,2,j::breathe);
			BlockPos q=near(e,f,x->true);
			if(q==null)return false;
			if(!q.equals(j.feet())&&!j.arriving(2,()->!e.isAlive(),()->walk(q,f))&&e.isAlive())return false;
			for(int n=0;n<10&&e.isAlive()&&!j.dead;n++){var o=e.position();var me=j.mc.player.position();if(Math.hypot(o.x-me.x,o.z-me.z)<.35)break;j.steer(o.x-me.x,o.z-me.z,false);j.tick();}
			j.halt();
			j.until(()->!e.isAlive(),Math.max(4,12-e.tickCount));
		}
		return !e.isAlive();
	}
	/** The cell that is reached first of those from which this drop is within the reach of the body. */
	private BlockPos near(net.minecraft.world.entity.Entity e,Planner.Flood f,java.util.function.Predicate<BlockPos> ok){
		BlockPos at=e.blockPosition(),best=null;int least=Integer.MAX_VALUE;
		for(int dy=0;dy>=-1;dy--)for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
			BlockPos q=at.offset(x,dy,z);
			if(!f.contains(q)||Math.abs(q.getX()+.5-e.getX())>1.15||Math.abs(q.getZ()+.5-e.getZ())>1.15||f.cost.get(q)>=least||!ground(q)||!ok.test(q))continue;
			if(x!=0&&z!=0&&!j.level.getBlockState(at.offset(x,dy,0)).getCollisionShape(j.level,at.offset(x,dy,0)).isEmpty()&&!j.level.getBlockState(at.offset(0,dy,z)).getCollisionShape(j.level,at.offset(0,dy,z)).isEmpty())continue;
			best=q;least=f.cost.get(q);
		}
		return best;
	}
	void sweep(Item need){
		var l=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,j.mc.player.getBoundingBox().inflate(16));
		l.sort(Comparator.comparingDouble(e->e.distanceToSqr(j.mc.player)));
		for(var e:l){
			if(!e.isAlive()||!e.getItem().is(need))continue;
			fetch(e,Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe));
		}
	}
	boolean collect(BlockPos p){
		var was=Planner.seen;if(was==null)return collect1(p);
		// the few cells round the spot where it broke: the drop was seen falling there, the ground beside a trunk is walked round as anybody would
		Planner.seen=q->was.test(q)||Math.abs(q.getX()-p.getX())<=2&&Math.abs(q.getZ()-p.getZ())<=2&&q.getY()<=p.getY()+1&&q.getY()>=p.getY()-6&&!j.level.getBlockState(q.below()).getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
		try{return collect1(p);}finally{if(!j.dead)Planner.seen=was;}
	}
	private boolean collect1(BlockPos p){
		if(!flushing&&!fetching){var had=bagNow();fetching=true;try{boolean ok=collect2(p);taken(had);return ok;}finally{fetching=false;}}
		return collect2(p); // whoever fetches several tells of them at the end
	}
	private boolean collect2(BlockPos p){
		dropped(p,6);
		AABB area=new AABB(p).expandTowards(0,-5,0).inflate(2);
		for(int pass=0;pass<12;pass++){
			var items=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive());
			if(items.isEmpty())return true;
			items.sort(Comparator.comparingDouble(e->e.distanceToSqr(j.mc.player)));
			{var d=items.getFirst().position().subtract(j.mc.player.getEyePosition());j.turn((float)Printer.Job.yaw(d.x,d.z),(float)Printer.Job.pitch(d),30,3);j.tick();} // where it fell: looked at, so that the ground there is known
			boolean moved=false;var f=Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe);
			for(var e:items){
				if(fetch(e,f)){moved=true;break;}
			}
			if(!moved)break;
		}
		return j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()).isEmpty();
	}
	/** Blocks with this drop (or logs) that the character has seen. Only the quarry the owner marked is gone through cell by cell: there everything goes. */
	List<BlockPos> candidates(Item need,boolean logs){
		List<BlockPos> out=new ArrayList<>();
		boolean local=(j.survival.active||roam)&&!ready();
		if(!local&&!ready())return out;
		var at=j.feet();
		if(need==null&&!logs){
			if(!ready())return out;
			for(var p:BlockPos.betweenClosed(BlockPos.min(a,b),BlockPos.max(a,b)))if(!failed.contains(p)&&p.distManhattan(at)<=48&&safe(p))out.add(p.immutable());
			out.sort(Comparator.comparingInt((BlockPos p)->p.getY()).reversed().thenComparingInt(p->p.distManhattan(at)));
			return out;
		}
		for(var p:j.sight.all(b->logs?b.defaultBlockState().is(BlockTags.LOGS):drop(b.defaultBlockState())==need,s->true)){ // only the cells of the kinds that give it, from the index
			if(failed.contains(p)||!j.level.hasChunkAt(p)||p.distManhattan(at)>(local?64:48)||!safe(p))continue;
			if(local?j.survival.stations.contains(p)||made(p):!insideMarked(p))continue;
			if(local&&j.sight.get(p).is(BlockTags.LOGS)&&!j.survival.tree(p))continue;
			out.add(p);
		}
		// like a player: take what sticks up first; digging into the floor leaves pits, and a drop under a covering block is hard to pick up
		if(local)out.sort(Comparator.comparingInt(p->p.distManhattan(at)+(p.getY()<at.getY()?8:0)+(j.sight.solid(p.above())?16:0)+(p.getY()-at.getY()>4&&j.sight.get(p).is(BlockTags.LOGS)?24:0))); // a whole trunk further on before a log that needs a pillar
		else out.sort(Comparator.comparingInt(p->p.distManhattan(at)));
		return out;
	}
	/** After taking a ripe crop from farmland it puts a seed back, as a good neighbour does. */
	void replant(BlockPos p,net.minecraft.world.level.block.state.BlockState was){
		if(!(was.getBlock() instanceof CropBlock)||!j.level.getBlockState(p.below()).is(Blocks.FARMLAND)||!j.level.getBlockState(p).isAir())return;
		Item seed=was.is(Blocks.WHEAT)?Items.WHEAT_SEEDS:was.is(Blocks.CARROTS)?Items.CARROT:was.is(Blocks.POTATOES)?Items.POTATO:was.is(Blocks.BEETROOTS)?Items.BEETROOT_SEEDS:null;
		if(seed==null||j.count(seed)==0||!j.select(seed)||!aim(p.below()))return;
		j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(p).is(was.getBlock())&&!j.pending(p),Mind.patience(Latency.Kind.PLACE,10));
		j.say("replanted",p.toShortString());if(j.level.getBlockState(p).is(was.getBlock()))Recall.planted(j,p,was);
	}
	/** Where the lowest log of a tree stood, until a sapling is put there or it goes on. */
	private final Map<BlockPos,BlockState> stumps=new LinkedHashMap<>();
	/** A sapling of the same kind back on each stump close by, when one is in the bag: only then trees come back. Never where the build will stand. */
	private void plantBack(){
		if(j.dead||j.mc.player.getHealth()<=8)return;
		stumps.keySet().removeIf(p->p.distManhattan(j.feet())>48);
		for(var e:List.copyOf(stumps.entrySet())){
			BlockPos p=e.getKey();
			if(p.distManhattan(j.feet())>6)continue;
			var floor=j.level.getBlockState(p.below());
			if(!j.level.getBlockState(p).isAir()||!floor.is(Blocks.DIRT)&&!floor.is(Blocks.GRASS_BLOCK)||j.survival.nearWant(p)||site(p)){stumps.remove(p);continue;}
			String wood=BuiltInRegistries.BLOCK.getKey(e.getValue().getBlock()).getPath().replace("_log","");
			Item sapling=wood.equals("dark_oak")||wood.equals("pale_oak")?null:item(wood+"_sapling"); // those two only grow four together
			if(sapling==null||j.count(sapling)<=Mind.reserve.byOthers(null,Recall.id(sapling))||j.needed(new ItemStack(sapling))||!j.select(sapling)||!aim(p.below()))continue;
			int had=j.count(sapling);j.click(j.mc.options.keyUse);
			if(j.until(()->j.count(sapling)<had&&!j.level.getBlockState(p).isAir()&&!j.pending(p),Mind.patience(Latency.Kind.PLACE,10))){j.say("sapling put back",p.toShortString());Recall.planted(j,p,e.getValue());}
			stumps.remove(p);
		}
	}
	/** The loaded blueprint and those in the queue. A job that only gathers for them has none of its own. */
	private List<Placement> plans(){
		if(j.age-plansAt<200)return plans;
		plansAt=j.age;
		List<Placement> l=new ArrayList<>();
		if(BlueprintMod.placement!=null)l.add(BlueprintMod.placement);
		for(var t:Tasks.queue)for(Spot s:t.spot!=null?List.of(t.spot):t.project.spots){
			try{Placement pl=Projects.ready(s);if(pl!=null)l.add(pl);}catch(IllegalArgumentException e){/* the file is gone: whoever builds it says so */}
		}
		return plans=l;
	}
	private List<Placement> plans=List.of();private long plansAt=-9999;
	/** Near where one of them stands or will stand: as far as Survival.nearWant has it for the blueprint of this job. */
	private boolean site(BlockPos p){for(var pl:plans())for(BlockPos q:pl.visible.keySet())if(q.distSqr(p)<24*24)return true;return false;}
	/** A block of one of them that stands already. */
	private boolean built(BlockPos p){
		for(var pl:plans()){var w=pl.visible.get(p);if(w!=null&&w.getBlock()==j.level.getBlockState(p).getBlock())return true;}
		return false;
	}
	/** Tables and furnaces it put down itself, also in earlier jobs of this game. */
	static final Set<BlockPos> ours=new HashSet<>();
	/** Gathering for a build without a marked area: only what is wild. */
	boolean roam;
	/** Blocks that people make or put down. */
	static boolean madeBlock(net.minecraft.world.level.block.state.BlockState b){
		return b.is(BlockTags.PLANKS)||b.is(BlockTags.WOOL)||b.is(BlockTags.BEDS)||b.is(BlockTags.DOORS)||b.is(BlockTags.FENCES)||b.is(BlockTags.WALLS)||b.is(BlockTags.STAIRS)||b.is(BlockTags.SLABS)||b.is(BlockTags.SIGNS)||b.is(BlockTags.TRAPDOORS)
			||b.is(Blocks.CHEST)||b.is(Blocks.BARREL)||b.is(Blocks.FURNACE)||b.is(Blocks.CRAFTING_TABLE)||b.is(Blocks.TORCH)||b.is(Blocks.WALL_TORCH)||b.is(Blocks.FARMLAND)||b.is(Blocks.BRICKS)||b.is(Blocks.STONE_BRICKS)||b.is(Blocks.GLASS)||b.is(Blocks.GLASS_PANE)||b.is(Blocks.LANTERN)||b.is(Blocks.LADDER)||b.is(Blocks.SMOOTH_STONE)||b.is(Blocks.DIRT_PATH)||b.is(Blocks.HAY_BLOCK);
	}
	/** These hold something too, but the game puts them there: bee nests on trees, sculk, sand that hides a find. Nobody lives there. They themselves stay untouched. */
	static boolean wildEntity(BlockState b){return b.is(Blocks.BEE_NEST)||b.is(Blocks.SCULK_SENSOR)||b.is(Blocks.SCULK_CATALYST)||b.is(Blocks.SUSPICIOUS_SAND)||b.is(Blocks.SUSPICIOUS_GRAVEL);}
	/** Looks like somebody's work: touching a made block, or part of the owner's build. Left alone. */
	boolean made(BlockPos p){
		if(j.want.containsKey(p)||j.want.containsKey(p.above()))return true;
		var own=j.sight.get(p);
		if(own!=null&&own.getBlock() instanceof CropBlock)return false; // a ripe crop may be taken from a farm, it is planted again
		if(built(p))return true;
		for(var q:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,1,1))){var b=j.sight.get(q);if(b!=null&&madeBlock(b)&&!j.miner.pick.lamps.contains(q)&&!j.survival.stations.contains(q)&&!ours.contains(q))return true; /* its own table, furnace and torches do not count */}
		return false;
	}
	private BlockPos looked;private long lookedAt=-9999;
	/** Turns once round on the spot, as anybody does who looks for something. False: did that here already. */
	boolean lookAround(){return lookAround(null,false);}
 /** One turn is enough: what is looked for stands far off, at eye level. */ boolean brief;
 boolean lookAround(Item need,boolean wood){
		var at=j.feet();if(at.equals(looked)&&j.age-lookedAt<1200)return false;
		if(!j.pr().oldHands)return lookNew(at,need,wood);
		looked=at;lookedAt=j.age;j.say("look around",at.toShortString());j.releaseAll();float yaw=j.mc.player.getYRot();
		for(int pitch:wood?j.pr().oldHands?new int[]{28,0,-24}:brief?new int[]{8}:new int[]{8,-35}:new int[]{30,-27})for(int i=1;i<=4;i++){
   j.turn(yaw+90*i,pitch,60,j.pr().oldHands||i==4?2:25);j.tick(); // on to the next quarter while the head still turns: it all comes into view
   if((wood||need!=null)&&!candidates(need,wood).isEmpty())return true;
  }
		return true;
	}
	/** One turn, and only to the sides it does not know yet: the head sees from the knees to the tree tops at once. Under ground the walls are close, there one look serves for a few steps. */
	private boolean lookNew(BlockPos at,Item need,boolean wood){
		boolean sky=j.level.canSeeSky(at);
		if(looked==null||!at.closerThan(looked,sky?3:6)||j.age-lookedAt>1200){Arrays.fill(faced,false);looked=at;lookedAt=j.age;}
		int side=Math.floorMod(Math.round(j.mc.player.getYRot()/90),4);float yaw=j.mc.player.getYRot()+net.minecraft.util.Mth.wrapDegrees(90*side-j.mc.player.getYRot());List<Integer> to=new ArrayList<>();
		for(int i=0;i<4;i++)if(!faced[(side+i)%4]&&(!sky||j.sight.viewed(at,yaw+90*i)<.7))to.add(i);
		if(to.isEmpty())return false;
		if(to.contains(3)&&!to.contains(1)){Collections.reverse(to);if(to.remove((Integer)0))to.addFirst(0);} // the short way round
		j.say("look around",at.toShortString()+", "+to.size()+" of 4 sides are new");j.releaseAll();
		for(int k=0;k<to.size();k++){
			j.turn(yaw+90*to.get(k),10,60,k==to.size()-1?6:25);j.tick();faced[(side+to.get(k))%4]=true;
			if((wood||need!=null)&&!candidates(need,wood).isEmpty()){j.ticks(5);return true;} // the ground round it has to be seen too, or there is no way to it
		}
		j.ticks(2);return true;
	}
	/** Which of the four sides it turned to from this place: a side is looked at once. */
	private final boolean[] faced=new boolean[4];
	/** Where it stood and looked for something in vain, and what it could not get to: remembered as long as it lives, so that it is not walked to again. */
	final List<BlockPos> scouted=new ArrayList<>(),barred=new ArrayList<>();
	/** The way it was going while it looked for something, in degrees: it keeps to it. */ Double onward;
	String clear(){
		busy=true;int n=0;lanes=new Lanes(Recall.cell(a),Recall.cell(b),Recall.cell(j.feet()),5,3,8,(j.routes.seed&1)==1);
		int all=standing(),least=all,same=0;
		try{
			while(n<4096){
				if(n>0){ // counted in the world, after the server has answered: on protected ground every block comes back
					j.until(()->!unanswered(),40);int now=standing();
					if(now<least){least=now;same=0;}else if(++same>=3)return "Quarry stopped: "+now+" blocks are still there after three rounds. The server puts them back, or they fall in from above";
				}
				var todo=candidates(null,false);if(todo.isEmpty())break;
				int before=n;
    n+=runGroups(todo,null,0,true);
    if(n>before)continue;
    for(var p:todo){
					if(j.mc.player.getFoodData().getFoodLevel()<=6||j.mc.player.getHealth()<=8)return "Quarry paused: rest and eat";
					if(j.bag().stream().noneMatch(ItemStack::isEmpty))return "Quarry paused: empty the inventory";
					if(dig(p,true)){n++;break;}else failed.add(p);j.breathe();
				}
				if(n==before)break;
			}
			int left=standing();
			var lo=BlockPos.min(a,b);var hi=BlockPos.max(a,b);
			var box=new AABB(lo.getX(),lo.getY()-5,lo.getZ(),hi.getX()+1,hi.getY()+2,hi.getZ()+1);
			int drops=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,box,e->e.isAlive()).stream().mapToInt(e->e.getItem().getCount()).sum();
			return "Quarry: "+Math.max(0,all-left)+" blocks cleared, "+left+" blocks remain, "+drops+" dropped items remain (protected, unreachable or unsupported)";
		}finally{busy=false;lanes=null;}
	}
	/** Blocks in the marked box that are not air, or not loaded. */
	private int standing(){int n=0;for(var p:BlockPos.betweenClosed(BlockPos.min(a,b),BlockPos.max(a,b)))if(!j.level.hasChunkAt(p)||!j.level.getBlockState(p).isAir())n++;return n;}
	/** The server has not yet said whether every block broken in the marked box is gone. */
	private boolean unanswered(){for(var p:BlockPos.betweenClosed(BlockPos.min(a,b),BlockPos.max(a,b)))if(j.pending(p))return true;return false;}
	boolean food(){
		if((!auto&&!j.survival.active)||busy)return false;busy=true;
		try{return j.survival.huntFood()||obtain(Items.CARROT,1,0)||obtain(Items.POTATO,1,0);}finally{busy=false;}
	}
	/** Something the build needs is in no chest and not in the bag. In survival it is got by itself, when the character is ready for the trip; otherwise it says what is missing and stops. */
	boolean fetch(){
		if(busy||j.shortOf==null||j.mc.player.getAbilities().instabuild||!j.pr().gathers()){j.say("fetch","no: busy "+busy+", short "+(j.shortOf==null?"none":j.shortOf)+", creative "+j.mc.player.getAbilities().instabuild+", gathers "+j.pr().gathers());return false;}
		Ore ore=Ore.of(j.shortOf);if(j.deck!=null){j.decked.remove(j.deck);j.comeDown();}else if(j.aloft)j.downFromHere("to get material"); // nobody sets out from the top of a pillar
		Ready.Trip trip=ore!=null?Ready.Trip.UNDERGROUND:Ready.trip(j.shortOf,j);prepare(trip,ore);var miss=Ready.missing(j,trip,ore,j.shortOf,ore==null); // an ore means a mining trip, and mining needs no totem
		if(!miss.isEmpty()){Ready.tell(j,"Needs "+Math.max(1,j.shortBy)+" more "+new ItemStack(j.shortOf).getHoverName().getString()+". To get it "+(trip==Ready.Trip.SURFACE?"near home":"under ground")+" it is missing: "+String.join(", ",miss));return false;}
		if(ore!=null)return mine(ore);
		busy=true;var seen=Planner.seen;Planner.seen=j.sight::knows;roam=true;
		try{
			boolean ok=fetchHere(Math.max(1,j.shortBy));
			if(trail!=null&&flat(j.feet(),Recall.pos(trail.home()))>32)backHome(); // a trip to a known place ends where the build is
			if(ok){j.shortOf=null;j.shortBy=0;j.pr().problems.removeIf(s->s.startsWith("stairs need"));}
			return ok;
		}finally{busy=false;if(!j.dead)Planner.seen=seen;roam=false;}
	}
	/** From the chests, before it is asked what is missing: always for under ground, near home only when something is missing or the bag is full. */
	private void prepare(Ready.Trip trip,Ore ore){
		if(Ready.off)return;
		boolean near=trip==Ready.Trip.SURFACE;
		if(near&&j.supply.free()>=4&&Ready.missing(j,trip,ore,j.shortOf,false).isEmpty())return;
		j.survival.prepareOnce(near?Loadout.Trip.SURFACE:Loadout.Trip.UNDERGROUND,ore==null?Rations.Work.GATHER:Rations.Work.MINE,Ready.seconds(trip,ore),near?60:Ready.WAY);
	}
	private boolean fetchHere(int minimum){
		if(j.survival.active){
			int batch=Math.max(minimum,Math.min(16,j.survival.missing(j.shortOf)));
			j.survival.supply(j.shortOf,batch);
		}
		if(j.count(j.shortOf)>=minimum)return true;
		var also=alsoShort(); // what else is short and lies on the way comes along
		return also.isEmpty()?obtain(j.shortOf,minimum,0):obtainAll(Map.of(j.shortOf,minimum),also).isEmpty();
	}
	/** Ore for the build: the miner goes for it from here and comes back to this spot. */
	private boolean mine(Ore ore){
		busy=true;var home=j.home;var seen=Planner.seen;Planner.seen=j.sight::knows;Ore t=Miner.target;int a=Miner.amount;boolean back=Miner.back;
		try{int need=Math.max(1,j.shortBy)-j.count(j.shortOf);Miner.target=ore;Miner.amount=Math.max(need,1);Miner.back=true;j.say("go mining",ore.key()+" for the build");String end=j.miner.run();j.say("back from mining",end);
			if(j.count(j.shortOf)<Math.max(1,j.shortBy))return j.supply.knows(j.shortOf)&&j.supply.fetch(); // what there was of it before may lie in a chest since the trip began
			j.shortOf=null;j.shortBy=0;return true;}
		finally{busy=false;j.home=home;if(!j.dead)Planner.seen=seen;Miner.target=t;Miner.amount=a;Miner.back=back;}
	}
	/** What it went under ground for in vain, and when: not asked again for five minutes. */ private final Map<Item,Long> dugFor=new HashMap<>();
	/** What obtain() is after now, and how many of it there should be. */ private Item sought;private int soughtFor;
	/** None of it in the open: stone from a stair of its own, ore from a trip of the miner. After a trip that brought nothing not again for a while. */
	boolean under(Item need){
		if(j.miner.on||settling||ready()||!j.mc.player.onGround()||j.age-dugFor.getOrDefault(need,-9999L)<6000)return false;
		boolean asked=Tasks.active!=null&&Tasks.active.item==need;
		if(need==Items.COBBLESTONE){if(j.miner.pick.tool(Blocks.STONE.defaultBlockState())<0||occupied(j.feet()))return false;boolean found=stair(need,0,20);if(!found)dugFor.put(need,j.age);return found;}
		if(!asked&&need!=Items.RAW_IRON)return false; // nobody goes to the bottom of the world unasked
		Ore ore=null;for(Ore o:Ore.values())if(o.drop==need)ore=o;
		if(ore==null||j.miner.pick.tool(ore.blocks.iterator().next().defaultBlockState())<0)return false;
		int had=j.count(need),n=Math.clamp(asked?Tasks.active.goal-had:sought==need?Math.max(12,soughtFor-had):12,1,64);
		boolean was=busy;busy=true;var home=j.home;var seen=Planner.seen;Planner.seen=j.sight::knows;Ore t=Miner.target;int a=Miner.amount;boolean back=Miner.back;
		try{Miner.back=true;j.say("go mining",ore.key()+": none in the open here");j.say("back from mining",j.miner.runFor(ore,n));boolean got=j.count(need)>had;if(!got)dugFor.put(need,j.age);return got;} // trip after trip as long as they bring some
		finally{busy=was;j.home=home;if(!j.dead)Planner.seen=seen;Miner.target=t;Miner.amount=a;Miner.back=back;}
	}
	/** The steps of its own stairs: they stay, or there is no way up. */ private final Set<BlockPos> steps=new HashSet<>();
	/** Somebody's building, or the place of a planned one, is close by: no hole here. */
	private boolean occupied(BlockPos at){
		if(j.survival.nearWant(at)||site(at))return true;
		boolean old=j.pr().oldHands;
		int r=j.level.getBrightness(net.minecraft.world.level.LightLayer.SKY,at)==0?3:8; // deep in a cave the timber of a mineshaft further off is no reason to give up; each block is still looked at before it is dug
		for(BlockPos q:BlockPos.betweenClosed(at.offset(-r,-3,-r),at.offset(r,4,r)))if(j.level.hasChunkAt(q)&&(old||j.sight.knows(q)&&!j.miner.pick.lamps.contains(q)&&!ours.contains(q))&&( /* what it has not seen it does not know of, and its own torches are nobody's house */j.level.getBlockEntity(q)!=null&&!wildEntity(j.level.getBlockState(q))||madeBlock(j.level.getBlockState(q)))&&!j.survival.stations.contains(q)){if(!old)j.say("somebody's",Printer.name(j.level.getBlockState(q))+" at "+q.toShortString()+": no hole close to it");return true;}
		return false;
	}
	/** Waits until the feet are on the ground again: half a step down is no reason to give up a whole trip. */
	private boolean settled(){for(int n=0;n<20&&!j.mc.player.onGround();n++)j.tick();return j.mc.player.onGround();}
	/** Off to a place in walking distance where nothing of anybody's stands. */
	private boolean clearOf(){
		var f=Planner.flood(j.level,j.feet(),j.feet(),28,null,1,j::breathe);var l=new ArrayList<>(f.prev.keySet());l.sort(Comparator.comparingDouble(f.cost::get));int looked=0;BlockPos me=j.feet();
		for(BlockPos q:l)if(q.distManhattan(me)>8&&ground(q)&&q.getX()%3==0&&q.getZ()%3==0){if(++looked>40)break;if(occupied(q)||!f.path(q).stream().allMatch(this::routeSafe))continue;return travel(q,f,null);}
		return false;
	}
	/** Down a stair of its own, one step at a time, until some of it is in view: under flat land there is stone a few blocks down. */
	boolean anyStone;
	private int held(Item need){return anyStone&&need==Items.COBBLESTONE?j.survival.stones():j.count(need);}
	private int fallen(Item need){return lying(need)+(anyStone&&need==Items.COBBLESTONE?lying(Items.COBBLED_DEEPSLATE):0);}
	boolean stair(Item need,int amount,int most){
		// amount: that many are collected on the stair itself. Every step opens three blocks, and the way down goes over what fell out of them: nothing has to be fetched.
		var pick=j.miner.pick;BlockPos start=j.feet();j.say("stair down",BuiltInRegistries.ITEM.getKey(need).getPath()+(amount>0?": "+held(need)+" of "+amount:": none in the open here"));
		List<Direction> ways=new ArrayList<>(List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST));if(stairWay!=null&&steps.contains(start.below())){ways.remove(stairWay);ways.addFirst(stairWay);} // on with the one it stands on
		for(int none=0,k=0;none<4&&k<most;){Direction d=ways.get(none);stairWay=d;BlockPos began=j.feet(); // where it does not go on, it turns off to the side
			for(;k<most;k++){
				BlockPos me=j.feet(),to=me.relative(d).below();List<BlockPos> cells=List.of(to.above(2),to.above(),to);
				for(BlockPos q:cells)wipe(q);
				if(cells.stream().anyMatch(q->steps.contains(q))||!cells.stream().allMatch(this::soft)||!j.level.getBlockState(to.below()).isCollisionShapeFullBlock(j.level,to.below())||!j.level.getFluidState(to.above(3)).isEmpty())break;
				boolean ok=true;
				for(int n=0;n<8&&ok&&!cells.stream().allMatch(q->j.level.getBlockState(q).getCollisionShape(j.level,q).isEmpty());n++){ // sand and gravel fall after
					for(BlockPos q:cells)if(ok&&!j.level.getBlockState(q).getCollisionShape(j.level,q).isEmpty()){ok=soft(q)&&pick.cut(q);if(ok&&pick.leak(q)!=null){pick.calm(q);ok=false;}}
					if(j.level.getBlockState(to.above(3)).getBlock() instanceof FallingBlock)j.ticks(6);
				}
				j.sight.touch(to.below());steps.add(me.below());steps.add(to.below());
				if(!ok||!walk(to,Planner.flood(j.level,me,me,6,null,1,j::breathe))){if(ok)j.note("no step down",to,"");break;}
				if(amount>0?held(need)>=amount||held(need)+fallen(need)>=amount&&j.until(()->held(need)>=amount,14):!candidates(need,false).isEmpty())return true;
			}
			if(j.feet().equals(began))none++;else{none=0;ways=new ArrayList<>(List.of(d.getClockWise(),d.getCounterClockWise(),d));}
			if(none>=ways.size())break;
		}
		return amount>0?held(need)>=amount:!candidates(need,false).isEmpty();
	}
	/** Grass and flowers in front of the block that is to be dug: one touch. */
	private void wipe(BlockPos q){
		var b=j.level.getBlockState(q);
		if(b.isAir()||!b.getFluidState().isEmpty()||!b.getCollisionShape(j.level,q).isEmpty()||b.getDestroySpeed(j.level,q)!=0||made(q)||j.want.containsKey(q))return;
		var shape=b.getShape(j.level,q);if(shape.isEmpty())return;
		Vec3 to=shape.bounds().getCenter().add(q.getX(),q.getY(),q.getZ()).subtract(j.mc.player.getEyePosition());j.release(j.mc.options.keyAttack);
		for(int n=0;n<12&&!j.level.getBlockState(q).isAir();n++){j.look((float)Printer.Job.yaw(to.x,to.z),(float)Printer.Job.pitch(to));j.set(j.mc.options.keyAttack,hit(q));j.tick();}
		j.release(j.mc.options.keyAttack);j.aiming=false;j.sight.touch(q);
	}
	/** A cell its own stairs go through: what stands there shuts the way up again. */
	boolean onWay(BlockPos p){return !j.pr().oldHands&&(steps.contains(p.below())||steps.contains(p.below(2)));}
	private Direction stairWay;boolean onStair(){return steps.contains(j.feet().below());}
	/** Down there and on, with what is in the bag, and not home again: iron for the first pickaxe, diamonds for the last one. */
	boolean deep(Ore ore,int n){
		if(!j.pr().oldHands){ // never a silent no
			String no=j.miner.on?"the miner is still at work":ready()?"a gathering area is marked":!j.mc.player.onGround()&&!settled()?"not standing on the ground":j.miner.pick.tool(ore.blocks.iterator().next().defaultBlockState())<0?"no pickaxe in the bag that takes it":null;
			if(no!=null)j.say("not down",ore.key()+": "+no);
		}
		if(j.miner.on||ready()||!j.mc.player.onGround()||occupied(j.feet())&&(j.pr().oldHands||!clearOf())||j.miner.pick.tool(ore.blocks.iterator().next().defaultBlockState())<0)return false;
		int had=j.count(ore.drop);boolean was=busy,quick=Miner.quick,back=Miner.back,others=Miner.others;busy=true;var home=j.home;var seen=Planner.seen;Planner.seen=j.sight::knows;
		try{Miner.quick=true;Miner.back=Miner.others=false;Pick.spare=ore==Ore.DIAMOND?26:0;j.say("go mining",ore.key()+": straight down from here");
			int still=0;for(int go=0;go<5&&!j.dead&&j.count(ore.drop)<had+n&&still<2;go++){long at=j.age;var stood=j.feet(); // water, sculk, a hole that cannot be filled: not here, but a few steps on
				if(j.miner.pick.tool(ore.blocks.iterator().next().defaultBlockState())<0||j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=2&&j.survival.foods().isEmpty())break; // digging makes hardly hungry: one point for about 800 blocks
				Miner.aside=go==0?0:10+8*go;j.miner.ghosts.clear();j.say("done mining",j.miner.runFor(ore,had+n-j.count(ore.drop)));
				if(!j.pr().oldHands&&j.age-at<40&&j.feet().equals(stood))still++; // nothing was done at all: once more the same is no use
			}
			return j.count(ore.drop)>=had+n;}
		finally{busy=was;Miner.aside=0;Pick.spare=0;j.miner.pick.forget();Miner.quick=quick;Miner.back=back;Miner.others=others;j.home=home;if(!j.dead)Planner.seen=seen;}
	}
	/** A block of a natural wall that something may be put in the place of: nothing falls on it, and it carries none of the steps. */
	boolean niche(BlockPos p){return !steps.contains(p)&&soft(p)&&!(j.level.getBlockState(p.above()).getBlock() instanceof FallingBlock)&&j.level.getFluidState(p.above()).isEmpty();}
	/** Free, or natural ground that is nobody's and that it can dig with what it has. */
	private boolean soft(BlockPos q){
		var b=j.level.getBlockState(q);
		if(!b.getFluidState().isEmpty()||j.want.containsKey(q)||j.level.getBlockEntity(q)!=null)return false;
		return b.getCollisionShape(j.level,q).isEmpty()||Pick.NATURAL.contains(b.getBlock())&&!made(q)&&j.miner.pick.tool(b)>=0;
	}
	// ---- over ground nobody has checked ----
	/** What Sight knows about one place to step on. */
	private Explore.Ground footing(BlockPos c){
		var see=j.sight;var floor=see.get(c.below());int drop=0,unseen=0;
		boolean wet=see.wet(c)||see.wet(c.above()),powder=floor!=null&&floor.is(Blocks.POWDER_SNOW),bush=is(c,Blocks.SWEET_BERRY_BUSH),cactus=false,spikes=floor!=null&&floor.is(Blocks.POINTED_DRIPSTONE),over=false,burns=floor!=null&&see.get(c)!=null&&Planner.harms(see.get(c),floor);
		for(Direction d:Direction.Plane.HORIZONTAL){
			BlockPos q=c.relative(d);cactus|=is(q,Blocks.CACTUS)||is(q.above(),Blocks.CACTUS);bush|=is(q,Blocks.SWEET_BERRY_BUSH);powder|=is(q,Blocks.POWDER_SNOW)||is(q.below(),Blocks.POWDER_SNOW);burns|=see.lava(q)||see.lava(q.below());
			if(!see.knows(q)){unseen++;continue;}
			if(!see.open(q))continue;
			int k=1;while(k<=6&&see.open(q.below(k)))k++;
			if(k<=6&&!see.knows(q.below(k)))unseen++; // nobody knows how deep it goes on
			else spikes|=k>1&&is(q.below(k),Blocks.POINTED_DRIPSTONE);
			drop=Math.max(drop,k-1);
		}
		for(int k=2;k<=12;k++){BlockPos q=c.above(k);if(is(q,Blocks.POINTED_DRIPSTONE)){over=true;break;}if(see.solid(q))break;}
		return new Explore.Ground(floor!=null,drop,unseen,wet,powder,bush,cactus,spikes,over,burns);
	}
	private boolean is(BlockPos p,Block b){var s=j.sight.get(p);return s!=null&&s.is(b);}
	/** The same goal over sure ground only; another way round where the short one goes past a drop, water, powder snow, berry bushes, cactus or dripstone. Null: there is none. */
	private Planner.Flood firm(BlockPos to,Planner.Flood f){
		var path=f.path(to);if(path==null)return null;
		if(path.stream().allMatch(q->Explore.no(footing(q))==null))return f;
		String why=Explore.no(footing(to));if(why!=null){j.note("not there",to,why);return null;}
		var other=Ways.through(j.level,f,List.of(to),q->{if(!routeSafe(q))return Double.POSITIVE_INFINITY;var g=footing(q);return Explore.no(g)==null?Explore.dislike(g):Double.POSITIVE_INFINITY;},j::breathe);
		return other==null||other.path(to).size()>64?null:other;
	}
	/** What the trips are for. */ private Set<Item> errand=Set.of();
	/** The way it came since it set out. */
	private Explore.Trail trail;
	private double pace(){return j.feel().gait()>0?5:4;}
	private double foodInBag(){int n=0;for(ItemStack t:j.bag())if(Care.plain(t))n+=t.getCount();return n*4;}
	private boolean night(){var f=j.feet();return !j.mc.player.isInWater()&&j.level.isDarkOutside()&&j.level.canSeeSky(f)&&j.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,f)<8;}
	private static double flat(BlockPos a,BlockPos b){return Math.hypot(a.getX()-b.getX(),a.getZ()-b.getZ());}
	/** Set for one journey: asked at every stretch, a reason ends the journey there. Then the bag is taken as it is, nobody packs for the way, turns back for want of tools or waits for the light. */
	java.util.function.Supplier<String> enough;
	/** To a place further than it can see, in stretches over ground it has seen, each checked before a foot is set on it. Never further from home than health, food and daylight allow. "": there. Otherwise why not. */
	String journey(BlockPos goal,int near){return journey(goal,near,6);}
	/** high: so far over or under the goal still counts as there. */
	String journey(BlockPos goal,int near,int high){
		var home=j.home==null?j.feet():j.home;double way=2*flat(j.feet(),goal)/pace();
		if(enough==null&&way>20&&j.feet().distManhattan(home)<=2*HOME&&!settling&&!Ready.off){ // a real trip, and the chests are here
			Map<String,Integer> has=new HashMap<>();for(Item i:errand)has.put(Recall.id(i),j.count(i));
			Mind.reserve.hold("trip",has); // what it has of that already does not go into a chest meanwhile
			try{j.survival.prepareOnce(Loadout.Trip.SURFACE,Rations.Work.GATHER,way+120,way);}finally{Mind.reserve.drop("trip");}
		}
		var seen=Planner.seen;Planner.seen=j.sight::knows;var start=j.feet();
		if(trail==null||!trail.home().equals(Recall.cell(home)))trail=new Explore.Trail(Recall.cell(home));
		var timed=Mind.begin("explore","",j.age);boolean there=false;Set<BlockPos> been=new HashSet<>(),bad=new HashSet<>();boolean faced=j.pr().oldHands;
		try{
			double closest=flat(start,goal);
			boolean sky=!j.pr().oldHands&&j.level.canSeeSky(goal.above(2));
			for(int hop=0,stuck=0,dry=0,idle=0;hop<80;hop++){
				BlockPos me=j.feet();been.add(me);trail.at(Recall.cell(me));
				if(flat(me,goal)<=near&&Math.abs(me.getY()-goal.getY())<=high){there=true;return "";}
				String stop=enough==null?turnBack(home,null,15):enough.get();if(stop!=null){if(enough==null)backHome();return stop;}
				if(enough==null&&night()&&!shelter())return "it is dark outside and there is no shelter";
				if(!free){var limit=Explore.limit(j.mc.player.getHealth(),j.mc.player.getFoodData().getFoodLevel(),foodInBag(),enough==null?Recall.daylight(j):1e9,j.miner.pick.plugCount()>=10,pace(),1000);
				if(flat(home,me)>limit.blocks()&&flat(home,goal)>flat(home,me))return "far enough from home: "+limit.why();
				if(limit.blocks()<=0)return limit.why();}
				var f=Planner.flood(j.level,me,me,32,null,1,j::breathe);BlockPos best=null;double least=Double.POSITIVE_INFINITY;var old=stuck>1?List.<Ambush.Spot>of():j.miner.perils.avoidable(me,goal); // no other way on: through it
				boolean out=sky&&j.level.canSeeSky(me);
				for(BlockPos q:f.prev.keySet()){
					if(out&&q.getY()<me.getY()-6&&q.getY()<goal.getY()-6&&!j.level.canSeeSky(q))continue; // out in the open, and so is the goal: not down into a cave for it
					if(bad.contains(q)||f.cost.get(q)<3||f.cost.get(q)>60)continue;
					if(idle>0&&!j.pr().oldHands&&been.stream().anyMatch(b->b.closerThan(q,3)))continue; // it was there and got no nearer: not to and fro
					double v=flat(q,goal)+.3*f.cost.get(q)+Math.abs(q.getY()-goal.getY())*.3;
					v+=Ambush.at(old,q.getX()+.5,q.getY(),q.getZ()+.5)*Ambush.REACH*Hazards.HEALTH/4;
					if(stuck>0)for(BlockPos b:been)if(flat(b,q)<8)v+=12; // nothing nearer from here: somewhere it has not been
					if(v<least&&ground(q)&&f.path(q).stream().allMatch(this::routeSafe)){least=v;best=q;}
				}
				if(best==null&&!faced&&!j.mc.player.isInWater()){faced=true;j.turn((float)Printer.Job.yaw(goal.getX()-me.getX(),goal.getZ()-me.getZ()),20,60,6);j.ticks(4);continue;} // the ground that way was not looked at yet
				if((best==null||flat(best,goal)>flat(me,goal)-3)&&(stuck>0||j.mc.player.isInWater())&&dry<3){ // an island, a ledge: walking alone goes to and fro here
					if(across(me,goal,been)){trail.at(Recall.cell(j.feet()));if(j.pr().oldHands||flat(j.feet(),goal)<closest-3)stuck=idle=0;else if(++idle>6)return "no way on from "+j.feet().toShortString();closest=Math.min(closest,flat(j.feet(),goal));continue;}
					dry++;if(!j.feet().equals(me))continue;
				}
				if(best==null||stuck==0&&flat(best,goal)>flat(me,goal)-3){
					if(++stuck>4)return "no way on from "+me.toShortString();
					lookAround();if(best==null)continue;
				}
				j.say("on the way",goal.toShortString()+" via "+best.toShortString());
				var path=f.path(best);
				BlockPos via=best;boolean went=flat(best,goal)>near+4?j.arriving(2,null,()->travel(via,f,null)):travel(best,f,null);if(!j.dead)j.halt(); // on the way it does not stop at every leg
				if(!went){bad.add(best);if(++stuck>4)return "no sure footing from "+me.toShortString();lookAround();continue;}
				for(BlockPos q:path)trail.at(Recall.cell(q));
				if(flat(j.feet(),goal)<closest-3){closest=flat(j.feet(),goal);stuck=idle=0;} // nearer than ever; only back from a detour does not count, else it goes to and fro for ever
				else if(++idle>6)return "no way on from "+j.feet().toShortString();
			}
			return "too far";
		}finally{if(!j.dead)Planner.seen=seen;timed.end(there,flat(start,j.feet()),0,j.age);}
	}
	private record NoShore(BlockPos from,BlockPos to){}
	/** Where it did not get across in this run, and from where: not planned and tried again on the next trip. */ private final List<NoShore> noShore=new ArrayList<>();
	/** On by swimming, climbing or jumping, where walking ends: to ground it has seen, at least 5 blocks nearer to the goal, and over open water when no shore is in view. Three places are tried. */
	private boolean across(BlockPos me,BlockPos goal,Set<BlockPos> been){
		record Shore(BlockPos at,double v){}
		List<Shore> l=new ArrayList<>();double now=flat(me,goal);
		for(int x=-32;x<=32;x+=2){
			j.breathe();
			for(int z=-32;z<=32;z+=2){
				BlockPos c=me.offset(x,0,z);double left=flat(c,goal);
				if(left>now-5||x*x+z*z>32*32||been.contains(c))continue;
				for(int y=8;y>=-12;y--){
					BlockPos q=c.above(y);
					if(j.sight.wet(q)&&j.sight.open(q.above())&&j.level.getFluidState(q).is(FluidTags.WATER)){if(x*x+z*z>=64)l.add(new Shore(q,left+.7*Math.hypot(x,z)+Math.abs(y)+40));break;} // the top of the water: only where no ground will do
					if(!j.sight.knows(q)||!j.sight.knows(q.below())||j.level.getBlockState(q.below()).is(BlockTags.LEAVES)||!ground(q))continue;
					l.add(new Shore(q,left+.7*Math.hypot(x,z)+Math.abs(y)));
					break;
				}
			}
		}
		l.sort(Comparator.comparingDouble(Shore::v));List<BlockPos> tried=new ArrayList<>();
		for(Shore k:l){
			if(tried.stream().anyMatch(q->flat(q,k.at)<8)||noShore.stream().anyMatch(q->flat(q.from,me)<12&&flat(q.to,k.at)<4))continue;
			boolean wet=!j.level.getFluidState(k.at).isEmpty();
			if(tried.size()>=3||j.dead)return false;
			if(tried.size()==2&&!wet&&l.stream().anyMatch(q->!j.level.getFluidState(q.at).isEmpty()))continue; // the last try is for the open water
			tried.add(k.at);j.say("across",k.at.toShortString());
			if(over(k.at)&&flat(j.feet(),goal)<now-3)return true;
			if(flat(j.feet(),goal)<now-5)return true; // not all the way, but further on
			if(!j.dead&&noShore.size()<200)noShore.add(new NoShore(me,k.at));
		}
		return false;
	}
	/** Further away from there where walking ends: over water, up or down a ledge. */
	boolean onward(BlockPos from){
		BlockPos me=j.feet();double x=me.getX()-from.getX(),z=me.getZ()-from.getZ(),d=Math.hypot(x,z);
		if(d<1){double a=j.mc.player.getYRot()*Math.PI/180;x=-Math.sin(a);z=Math.cos(a);d=1;}
		lookAround();x*=200/d;z*=200/d;
		for(double[] g:new double[][]{{x,z},{-z,x},{z,-x}})if(across(me,me.offset((int)Math.round(g[0]),0,(int)Math.round(g[1])),Set.of()))return true; // or to the side, round it
		return false;
	}
	/** Out of the water: to the nearest shore it has seen, and while there is none in view straight on in one direction. True: it stands on ground. */
	boolean ashore(){
		if(!j.mc.player.isInWater())return true;
		boolean was=busy;busy=true; // only then does it look about, and Perils watches the breath
		if(j.home==null)j.home=j.feet();
		var seen=Planner.seen;Planner.seen=j.sight::knows;BlockPos from=j.feet();double turn=j.mc.player.getYRot()*Math.PI/180;
		BlockPos far=from.offset((int)Math.round(-Math.sin(turn)*2000),0,(int)Math.round(Math.cos(turn)*2000));int turns=0;
		try{
			for(int hop=0;hop<24&&j.mc.player.isInWater()&&!j.dead;hop++){
				lookAround();BlockPos me=j.feet();List<BlockPos> land=new ArrayList<>();
				for(int x=-32;x<=32;x+=2){
					j.breathe();
					for(int z=-32;z<=32;z+=2)for(int y=6;y>=-2;y--){
						BlockPos q=me.offset(x,y,z);
						if(!j.sight.knows(q)||!j.sight.knows(q.below())||j.level.getBlockState(q.below()).is(BlockTags.LEAVES)||!ground(q))continue;
						land.add(q);break;
					}
				}
				land.sort(Comparator.comparingDouble(q->flat(q,me)+4*Math.abs(q.getY()-me.getY())));
				List<BlockPos> tried=new ArrayList<>();
				for(BlockPos q:land){
					if(tried.size()>=3)break;
					if(tried.stream().anyMatch(t->flat(t,q)<6))continue;
					tried.add(q);j.say("ashore",q.toShortString());
					if(over(q))return true;
				}
				if(!j.mc.player.isInWater())return true;
				if(!across(j.feet(),far,Set.of())){ // a cliff or the edge of what is loaded: another way
					if(++turns>3)break;
					BlockPos c=j.feet();far=new BlockPos(c.getX()-(far.getZ()-c.getZ()),far.getY(),c.getZ()+(far.getX()-c.getX()));
				}
			}
			return !j.mc.player.isInWater();
		}finally{busy=was;if(!j.dead)Planner.seen=seen;}
	}
	/** There by any move there is, a long swim too. */
	private boolean over(BlockPos to){
		Moves m=j.moves();int most=m.most;double pull=m.pull;m.most=6000;m.pull=17; // swimming takes about 12 ticks a block, and only straight or square
		try{return m.go(to);}finally{m.most=most;m.pull=pull;}
	}
	/** Home by the way it came, bends cut short. */
	boolean backHome(){
		if(trail==null)return false;
		var seen=Planner.seen;Planner.seen=j.sight::knows;
		try{
			for(int n=0;n<200;n++){
				var next=trail.back(Recall.cell(j.feet()),20);if(next==null)return true;
				if(night()&&!shelter())return false;
				BlockPos to=Recall.pos(next);var f=Planner.flood(j.level,j.feet(),j.feet(),Math.min(48,j.feet().distManhattan(to)+10),null,1,j::breathe);
				if(f.contains(to)&&walk(to,f))continue;
				if(over(to))continue; // back over the water it came by
				if(next.equals(trail.home()))return false;
				trail.lost(next);
			}
			return false;
		}finally{if(!j.dead)Planner.seen=seen;}
	}
	/** Night in the open: to a lit place under a roof near by, or walls round itself, until it is light. False: neither was possible. */
	boolean shelter(){
		if(!night())return true;
		j.say("shelter","for the night");List<BlockPos> walls=null;
		var f=Planner.flood(j.level,j.feet(),j.feet(),24,null,1,j::breathe);BlockPos roof=null;
		for(BlockPos q:f.prev.keySet())if(f.cost.get(q)<=40&&(roof==null||f.cost.get(q)<f.cost.get(roof))&&!j.level.canSeeSky(q)&&j.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,q)>=8&&ground(q))roof=q;
		if(roof==null||!walk(roof,f)){walls=wallIn();if(walls==null)walls=burrow();if(walls==null)return false;}
		j.releaseAll();
		try{for(int n=0;n<14000&&j.level.isDarkOutside();n++){j.tick();if(n%200==199){j.eat();j.releaseAll();}}}
		finally{if(walls!=null&&!j.dead)open(walls);}
		return !j.level.isDarkOutside();
	}
	/** Blocks on all four sides, two high, and one over the head. Null: not enough blocks or no place for them; what was put down is taken away again. */
	private List<BlockPos> wallIn(){
		if(j.miner.pick.plugCount()<10||!j.mc.player.onGround())return null;
		BlockPos c=j.feet();List<BlockPos> put=new ArrayList<>();boolean shut=true;
		for(int y=0;y<2;y++)for(Direction d:Direction.Plane.HORIZONTAL)shut&=wall(c.above(y).relative(d),put);
		if(shut&&j.level.getBlockState(c.above(2)).getCollisionShape(j.level,c.above(2)).isEmpty()){
			for(Direction d:Direction.Plane.HORIZONTAL)if(wall(c.above(2).relative(d),put))break; // something for the roof to hold on to
			shut=wall(c.above(2),put);
		}
		if(shut){j.say("walled in",put.size()+" blocks");return put;}
		j.say("no shelter",j.miner.pick.why);open(put);return null;
	}
	/** Nothing to build walls with: a short stair into the ground, shut behind it with what came out. Soil goes by hand. Null: not possible here; it stands where it got to. */
	private List<BlockPos> burrow(){
		if(!j.mc.player.onGround())return null;
		var pick=j.miner.pick;BlockPos start=j.feet();
		for(Direction d:Direction.Plane.HORIZONTAL){
			if(j.feet().distManhattan(start)>1)break;
			for(int k=0;k<8;k++){
				BlockPos me=j.feet(),to=me.relative(d).below();
				boolean ok=true;
				for(BlockPos q:List.of(to.above(2),to.above(),to))ok&=diggable(q);
				var floor=j.level.getBlockState(to.below());
				if(!ok||floor.getCollisionShape(j.level,to.below()).isEmpty()||!floor.getFluidState().isEmpty()){pick.why="no soil to dig into";break;}
				for(BlockPos q:List.of(to.above(2),to.above(),to))if(ok&&!j.level.getBlockState(q).isAir()){ok=pick.cut(q);if(ok&&pick.leak(q)!=null){pick.calm(q);ok=false;}}
				if(!ok)break;
				j.sight.touch(to.below());
				if(!walk(to,Planner.flood(j.level,me,me,6,null,1,j::breathe)))break;
				dropped(to,4);
				BlockPos back=to.relative(d.getOpposite()),low=back.above(),high=back.above(2);
				if(!roofed(to)||pick.plugCount()<2)continue;
				List<BlockPos> put=new ArrayList<>();
				if(wall(low,put)&&wall(high,put)){j.say("dug in",to.toShortString());return put;}
				open(put);
			}
		}
		j.say("no shelter","digging in: "+pick.why);return null;
	}
	/** Air, or natural ground that comes out with what is in the bag and is nobody's. */
	private boolean diggable(BlockPos q){
		var b=j.level.getBlockState(q);
		if(!b.getFluidState().isEmpty()||j.want.containsKey(q)||j.level.getBlockEntity(q)!=null)return false;
		if(b.getCollisionShape(j.level,q).isEmpty())return true;
		return Pick.NATURAL.contains(b.getBlock())&&!made(q)&&j.miner.pick.tool(b)>=0;
	}
	/** Rock or soil over the head of this stair and on its other three sides. */
	private boolean roofed(BlockPos c){
		if(j.level.canSeeSky(c)||!full(c.above(3))||!full(c.below()))return false;
		int open=0;for(int y=0;y<3;y++)for(Direction d:Direction.Plane.HORIZONTAL)if(!full(c.above(y).relative(d)))open++;
		return open==2; // only the way it came
	}
	private boolean full(BlockPos p){return j.level.getBlockState(p).isCollisionShapeFullBlock(j.level,p);}
	private boolean wall(BlockPos p,List<BlockPos> put){
		if(!j.level.getBlockState(p).getCollisionShape(j.level,p).isEmpty())return true;
		if(!j.miner.pick.put(p))return false;
		put.add(p);return true;
	}
	/** Only what it put there itself, the last one first. */
	private void open(List<BlockPos> put){
		for(int i=put.size()-1;i>=0;i--){BlockPos p=put.get(i);if(!j.level.getBlockState(p).isAir()&&!j.miner.pick.cut(p))j.say("wall left",p.toShortString()+": "+j.miner.pick.why);}
	}
	private final Set<BlockPos> triedPlaces=new HashSet<>();
	/** Nothing of it in view, but it was seen somewhere else, today or on another day, or it should have grown back by now: there. True when some of it is in view now. */
	/** What grows under the sky is not looked for from down in the rock: first up again the way it came. False: it is still down there. */
	private boolean above(){
		if(j.pr().oldHands||lit())return true;
		if(j.feet().getY()<j.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,j.feet().getX(),j.feet().getZ())-8&&j.miner.out()&&lit())return true; // straight up is the shortest way to the daylight
		return j.miner.up()||backHome()&&lit()||lit()||j.miner.out();
	}
	/** In a hole or a cave with nothing to walk on to. */
	private boolean shutIn(){return Planner.flood(j.level,j.feet(),j.feet(),24,null,1,j::breathe).prev.size()<150;}
	/** Some light of the sky gets here. */
	boolean lit(){return j.level.getBrightness(net.minecraft.world.level.LightLayer.SKY,j.feet())>0;}
	private boolean goKnown(Item need){
		if(ready()||!(j.survival.active||roam))return false;
		if(Recall.open(need)&&!above())return false;
		errand=Set.of(need);var m=Recall.memory();String w=Recall.world(j);int here=0;
		for(var p:m.likely(w,Recall.id(need),Recall.cell(j.feet()),200,6,System.currentTimeMillis())){
			BlockPos at=Recall.pos(p.where());
			if(flat(at,j.feet())<=16||at.getY()<j.feet().getY()-12||m.dangerNear(w,p.where(),12,System.currentTimeMillis())>=2||j.miner.perils.feared(at)>=2||!triedPlaces.add(at))continue;
			j.say("seen before",Recall.id(need)+" at "+at.toShortString()+", "+p.n()+" there");
			BlockPos from=j.feet();String no=journey(at,8);
			if(!no.isEmpty()){
				j.say("not reached",no);
				if(!j.pr().oldHands&&no.startsWith("no ")&&j.feet().closerThan(from,16)){
					if(here==0&&shutIn()&&j.miner.out()){here=1;triedPlaces.remove(at);continue;} // it was not the place there
					if(++here>=2){j.say("no way out","from "+from.toShortString()+": the other places are not tried from here");return false;}
				}
				if(passing(no)){triedPlaces.remove(at);return false;} // night, hunger, health: the next place would end the same way, and this one is still good
				continue;
			}
			lookAround(need,false);
			if(anyWood?inView(need):Recall.still(j,p)&&!candidates(need,false).isEmpty())return true;
		}
		return false;
	}
	/** Night, hunger, health: the reason a journey ended lies not in the place. */
	private static boolean passing(String no){return !no.startsWith("no ")&&!no.equals("too far")&&!no.startsWith("far enough");}
	/** Legs into unseen ground that one errand has left. */
	private int looks;
	/** Not known anywhere: over ground nobody has looked at yet, where the most of it per minute is likely (Terrain). True when some of it is in view now. */
	private boolean goUnseen(Item need,int want){
		if(ready()||!(j.survival.active||roam)||!Recall.open(need)||!above())return false;
		int here=0;
		errand=Set.of(need);Recall.survey(j,true);var m=Recall.memory();var land=Recall.terrain();String w=Recall.world(j),id=Recall.id(need);BlockPos home=j.home==null?j.feet():j.home;
		boolean fence=Tasks.active!=null&&Tasks.radius>0&&Tasks.home!=null;BlockPos centre=fence?Tasks.home:home;
		while(looks>0&&turnBack(home,need,30)==null&&fits(need)){
			looks--;long now=System.currentTimeMillis();
			double far=free?160:Explore.limit(j.mc.player.getHealth(),j.mc.player.getFoodData().getFoodLevel(),foodInBag(),Recall.daylight(j),j.miner.pick.plugCount()>=10,pace(),200).blocks()*.8;
			var to=land.next(w,id,Recall.cell(j.feet()),Recall.cell(centre),fence?Math.min(far,Tasks.radius-16):far,pace(),want,Mind.meter.seconds(skill(need),id,1,3),c->m.dangerNear(w,c,24,now),now);
			if(to==null)return false;
			BlockPos at=Recall.pos(to.at());j.say("look further",id+" at "+at.toShortString()+": "+to.why());
			BlockPos from=j.feet();String no=journey(at,10,64);
			boolean there=flat(j.feet(),at)<=24;
			if(!there){
				j.say("not reached",no);
				if(passing(no))return false; // night, hunger, health: not the fault of the place
				if(!j.pr().oldHands&&no.startsWith("no ")&&j.feet().closerThan(from,16)){if(here==0&&shutIn()&&j.miner.out()){here=1;continue;}if(++here>=2){j.say("no way out","from "+from.toShortString());return false;}} // the fault of the place it stands at, not of that one
				land.shut(w,to.at(),now);
			}
			lookAround(need,false);
			if(there)land.looked(w,to.at(),j.level.getBiome(at).getRegisteredName(),System.currentTimeMillis()); // it was there, however little could be seen
			Recall.survey(j,true);
			if(inView(need))return true;
		}
		return false;
	}
	/** Animals for meat, none of them near: to where some were seen, or should be again by now. True when one that may be taken is near. */
	boolean toHerd(){
		if(ready()||!(j.survival.active||roam))return false;
		var m=Recall.memory();String w=Recall.world(j);long now=System.currentTimeMillis();var from=Recall.cell(j.feet());List<WorldMemory.Place> l=new ArrayList<>();
		for(String kind:Recall.HERDS)l.addAll(m.likely(w,kind,from,120,3,now));
		l.sort(Comparator.comparingDouble(p->p.where().far(from)));int ways=0;
		for(var p:l){
			BlockPos at=Recall.pos(p.where());
			if(m.dangerNear(w,p.where(),12,now)>=2||!triedPlaces.add(at))continue;
			if(++ways>3)break;
			j.say("animals seen before",p.kind()+" at "+at.toShortString());
			String no=journey(at,8);
			if(!no.isEmpty()){j.say("not reached",no);if(passing(no)){triedPlaces.remove(at);return false;}continue;}
			if(!j.level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,j.mc.player.getBoundingBox().inflate(16,6,16),j.survival::wild).isEmpty())return true;
			m.empty(w,p.kind(),p.where());
		}
		return false;
	}
	/**
	 * Several things on one trip. must: what it is for. also: what is needed too and only taken where that costs less than a trip of its own. Goes to known places in the shortest round (TripPlan);
	 * what no known place gives is looked for as usual afterwards. Returns what of must is still missing.
	 */
	Map<Item,Integer> obtainAll(Map<Item,Integer> must,Map<Item,Integer> also){
		Map<String,Item> items=new HashMap<>();Map<String,Integer> a=new TreeMap<>(),b=new TreeMap<>();
		must.forEach((i,n)->{items.put(Recall.id(i),i);if(n>j.count(i))a.put(Recall.id(i),n-j.count(i));});
		also.forEach((i,n)->{items.put(Recall.id(i),i);if(n>j.count(i)&&!must.containsKey(i))b.put(Recall.id(i),n-j.count(i));});
		if(!ready()){lookAround();Recall.survey(j,true);} // what lies right here counts too
		BlockPos start=j.feet(),home=j.home==null?start:j.home;String w=Recall.world(j);var m=Recall.memory();List<TripPlan.Place> places=new ArrayList<>();
		if(!ready())for(String k:items.keySet())for(var p:m.near(w,k,Recall.cell(start),200,8))if(p.where().y()>=start.getY()-12&&m.dangerNear(w,p.where(),12,System.currentTimeMillis())<2&&j.miner.perils.feared(Recall.pos(p.where()))<2)places.add(new TripPlan.Place(k,p.where(),p.n()));
		var trip=TripPlan.plan(a,b,places,Recall.cell(start),Recall.cell(home),pace(),k->Mind.meter.seconds(skill(items.get(k)),k,1,3),Math.min(600,Math.max(60,Recall.daylight(j))),6);
		if(!trip.stops().isEmpty())j.say("one trip",trip.stops().size()+" stops, about "+Math.round(trip.seconds())+" s: "+trip.stops().stream().map(t->t.at()+" "+t.take()).toList());
		errand=Set.copyOf(items.values());
		for(var stop:trip.stops()){
			if(stop.take().keySet().stream().noneMatch(k->fits(items.get(k)))||turnBack(home,null,30)!=null)break;
			String no=journey(Recall.pos(stop.at()),8);if(!no.isEmpty()){j.say("stop left out",stop.at()+": "+no);continue;}
			lookAround();
			for(var e:stop.take().entrySet()){Item i=items.get(e.getKey());int want=j.count(i)+Math.min(64,e.getValue());var l=candidates(i,false);if(!l.isEmpty())runGroups(l,i,want,false);}
		}
		Map<Item,Integer> left=new LinkedHashMap<>();
		must.forEach((i,n)->{if(j.count(i)<n)obtain(i,n,0);if(j.count(i)<n)left.put(i,n-j.count(i));});
		return left;
	}
	/** Blocks the blueprint also lacks and that are dug or chopped as they are, one stack of each at most: worth taking along. */
	private Map<Item,Integer> alsoShort(){
		Map<Item,Integer> m=new HashMap<>();
		for(var e:j.want.entrySet()){
			Item i=e.getValue().getBlock().asItem();if(i==j.shortOf||!soil.contains(i)&&!e.getValue().is(BlockTags.LOGS)||drop(e.getValue().getBlock().defaultBlockState())!=i||Placement.done(j.level.getBlockState(e.getKey()),e.getValue()))continue;
			m.merge(i,1,Integer::sum);
		}
		m.replaceAll((i,n)->Math.min(64,n));m.entrySet().removeIf(e->e.getValue()<=j.count(e.getKey())||Ready.trip(e.getKey(),j)!=Ready.Trip.SURFACE);return m;
	}
	/**
	 * Does what a recorded pattern does (Patterns), from this block on in this direction: breaks the same cells relative to each other, each only when it passes the usual checks and is wild ground or inside the marked box.
	 * Returns how many came out. Rows of placed blocks are built through Demonstration.export and the Printer.
	 */
	int replay(Patterns.Pattern pattern,BlockPos first,Direction way,int times){
		if(pattern.kind()!=Trace.Kind.BREAK||way.getStepY()!=0)return 0;
		boolean was=busy;busy=true;int n=0;
		try{
			List<BlockPos> cells=Patterns.apply(pattern,Recall.cell(first),way.getStepX(),way.getStepZ(),Math.clamp(times,1,64)).stream().map(Recall::pos).toList();
			for(BlockPos p:cells){
				if(!j.level.hasChunkAt(p)||j.level.getBlockState(p).isAir())continue;
				if(ready()?!insideMarked(p):made(p)||j.level.getBlockState(p).is(BlockTags.LOGS)&&!j.survival.tree(p))break;
				if(!safe(p)||turnBack(home(),null,10)!=null)break;
				var stand=Patterns.stand(pattern,Recall.cell(p),way.getStepX(),way.getStepZ()); // where he stood for it, when it is a good place here too
				if(stand!=null&&Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition())==null){BlockPos s=Recall.pos(stand);var f=Planner.flood(j.level,j.feet(),j.feet(),12,null,1,j::breathe);if(f.contains(s))walk(s,f);}
				if(!dig(p,ready())&&!(approach(p)&&dig(p,ready())))break;
				n++;
			}
			return n;
		}finally{busy=was;}
	}
	private static Item item(String name){
		for(Item i:BuiltInRegistries.ITEM)if(BuiltInRegistries.ITEM.getKey(i).toString().equals("minecraft:"+name))return i;
		return null;
	}
	// ---- wood is wood: any kind will do ----
	private static boolean log(ItemStack s){return !s.isEmpty()&&s.is(ItemTags.LOGS);}
	/** Logs of all kinds in the bag. */
	int logs(){int n=0;for(ItemStack s:j.bag())if(log(s))n+=s.getCount();return n;}
	/** While wood of any kind is looked for: a tree of another kind on the way is as good. */
	private boolean anyWood;
	private boolean inView(Item need){return !candidates(need,false).isEmpty()||anyWood&&!candidates(null,true).isEmpty();}
	/** Logs of whatever kind stands nearest, until there are so many in the bag, all kinds together. What lies about is picked up first; when no tree is in view it goes on to where one is known or likely. */
	boolean wood(int total){
		if(logs()>=total)return true;
		boolean was=anyWood,had=bulk;anyWood=bulk=true;looks=4;
		try{
			Set<Item> poor=new HashSet<>();int dry=0;
			for(int n=0;n<256&&dry<4&&!j.dead;n++){
				if(logs()>=total)return true;
				int before=logs();
				for(Item k:lyingLogs())sweep(k);
				if(logs()>before)continue;
				if(candidates(null,true).isEmpty())lookAround(null,true);
				Map<Item,Integer> kinds=new LinkedHashMap<>(); // the nearest first
				for(BlockPos p:candidates(null,true))kinds.merge(drop(j.level.getBlockState(p)),1,Integer::sum);
				kinds.keySet().removeAll(poor);
				if(!kinds.isEmpty()){
					var e=kinds.entrySet().iterator().next();int stood=candidates(null,true).size();
					obtain(e.getKey(),j.count(e.getKey())+Math.min(Math.min(64,total-before),e.getValue()),0);
					if(logs()>before){poor.clear();dry=0;}else if(candidates(null,true).size()>=stood)poor.add(e.getKey());
					continue;
				}
				poor.clear();dry++;
				String why=turnBack(j.home,Items.OAK_LOG,15);
				if(why!=null&&!settle(j.home,Items.OAK_LOG,why))return false;
				looks=Math.max(looks,1);
				if(!j.pr().oldHands&&lookAround(null,true)){failed.clear();continue;} // nobody walks off before he has looked all round
				if(knownWood()||goUnseen(likelyWood(),total-before)){failed.clear();continue;} // from another place a log may be in reach
				if(j.survival.active&&j.survival.explore(true))continue;
			}
			return logs()>=total;
		}finally{anyWood=was;bulk=had;}
	}
	/** A new try from here: places that were no use a while ago may be asked again. */
	void fresh(){failed.clear();triedPlaces.clear();lacks=null;lackedAt=-9999;looked=null;looks=4;}
	private Set<Item> lyingLogs(){
		Set<Item> l=new LinkedHashSet<>();
		for(var e:j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,j.mc.player.getBoundingBox().inflate(16),e->e.isAlive()&&log(e.getItem())&&!beside(e,null).isEmpty()))l.add(e.getItem().getItem());
		return l;
	}
	private static final List<Item> TREES=List.of(Items.OAK_LOG,Items.BIRCH_LOG,Items.SPRUCE_LOG,Items.JUNGLE_LOG,Items.ACACIA_LOG,Items.DARK_OAK_LOG,Items.MANGROVE_LOG,Items.CHERRY_LOG,Items.PALE_OAK_LOG);
	/** To the nearest place where trees of any kind were seen. */
	private boolean knownWood(){
		var m=Recall.memory();String w=Recall.world(j);var me=Recall.cell(j.feet());long now=System.currentTimeMillis();Map<Item,Double> far=new HashMap<>();
		for(Item k:TREES)for(var p:m.likely(w,Recall.id(k),me,200,6,now))if(!triedPlaces.contains(Recall.pos(p.where())))far.merge(k,p.where().far(me),Math::min);
		for(Item k:far.keySet().stream().sorted(Comparator.comparingDouble(far::get)).toList())if(goKnown(k))return true;
		return false;
	}
	/** The kind of tree most likely on this ground. */
	private Item likelyWood(){
		String at=j.level.getBiome(j.feet()).getRegisteredName();var land=Recall.terrain();Item best=Items.OAK_LOG;double most=0;
		for(Item k:TREES){double v=land.likely(at,Recall.id(k));if(v>most){most=v;best=k;}}
		return best;
	}
	boolean obtain(Item need,int amount,int depth){
		if(depth>4||!bulk&&amount>(depth==0&&Tasks.active!=null?4096:64))return false;
		if(depth==0){failed.clear();looks=4;}
		if(j.count(need)>=amount)return true;
		if(need==Items.WATER_BUCKET)return j.refill()&&j.count(need)>=amount;
		for(int pass=0;pass<4;pass++){
			sought=need;soughtFor=amount;
			String why=turnBack(j.home,need,15);
			if(why!=null&&!settle(j.home,need,why)){j.say("not gathered",BuiltInRegistries.ITEM.getKey(need).getPath()+": "+why);break;} // what the bag holds may still be made into it
			int before=j.count(need);
			// what lies about already comes before anything is dug or searched for
			if(!j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,j.mc.player.getBoundingBox().inflate(16),e->e.isAlive()&&e.getItem().is(need)&&!beside(e,null).isEmpty()).isEmpty()){sweep(need);if(j.count(need)>=amount)return true;}
			var targets=candidates(need,false);
			if(targets.isEmpty()&&lookAround(need,false))targets=candidates(need,false);
			if(targets.isEmpty()&&!j.pr().oldHands&&lookAround(need,false))targets=candidates(need,false);
			if(targets.isEmpty()&&goKnown(need))targets=candidates(need,false);
			if(targets.isEmpty()&&goUnseen(need,amount-j.count(need)))targets=candidates(need,false);
			if(targets.isEmpty()&&j.survival.active&&j.survival.exploreFor(need)){if(j.count(need)>=amount)return true;continue;}
			if(need==Items.COBBLESTONE&&onStair()&&stair(need,amount,24))return true; // in a shaft of its own what is dug all round falls where nobody gets to
			runGroups(targets,need,amount,false);plantBack();
   if(j.count(need)>=amount)return true;
   List<BlockPos> lost=new ArrayList<>();BlockPos stood=j.feet();
   for(BlockPos p:targets){
				if(turnBack(j.home,need,10)!=null)break;
				if(!j.feet().equals(stood)){stood=j.feet();lost.clear();}
				if(!j.pr().oldHands&&(lost.size()>=12||lost.size()>=3&&lost.stream().anyMatch(q->q.closerThan(p,10)))){failed.add(p);continue;} // no way to three of them from here: none to their neighbours either
				var was=j.level.getBlockState(p);
				if(dig(p,false)||approach(p)&&dig(p,false))replant(p,was);
				else if(was.is(BlockTags.LOGS)&&climb(p,targets,depth)){j.say("tree top",p.toShortString());landed(j.mc.player.getBoundingBox().inflate(16),8);sweep(need);}
				else{

					failed.add(p);if(j.feet().equals(stood))lost.add(p);
					if(stone.contains(j.level.getBlockState(p).getBlock().asItem()))j.say("missed ore",p.toShortString()+" safe "+safe(p)+" hand "+j.mc.player.getMainHandItem());
				}
				if(j.count(need)>=amount)return true;
			}
			if(!targets.isEmpty()){landed(j.mc.player.getBoundingBox().inflate(16),8);sweep(need);}
			if(j.count(need)>=amount)return true;
			if(turnBack(j.home,need,10)!=null)continue; // home first
			if(before==j.count(need)){
				if(j.survival.active&&j.survival.exploreFor(need)){if(j.count(need)>=amount)return true;continue;}
				break;
			}
			// Moving or removing a neighbour can expose a face which was previously blocked.
			failed.removeAll(targets);
		}
		String name=BuiltInRegistries.ITEM.getKey(need).getPath();
		int per=0; // what one craft made: learned from the first one, then the rest is crafted in one go
		for(int n=0;n<64&&j.count(need)<amount;n++){
			Item in=null;int[] slots={1,2,3,4};
			if(name.endsWith("_planks")){
				String wood=name.substring(0,name.length()-7);
				in=item(wood+"_log");if(in==null)in=item(wood+"_stem");slots=new int[]{1};
			}else if(need==Items.STICK||need==Items.CRAFTING_TABLE){
				if(need==Items.STICK)slots=new int[]{1,3};
				for(var stack:j.bag())if(stack.is(ItemTags.PLANKS)&&stack.getCount()>=slots.length){in=stack.getItem();break;}
				if(in==null){
					for(var stack:j.bag())if(stack.is(ItemTags.LOGS)){in=planks(stack.getItem());if(in!=null)break;}
					if(in==null){if(candidates(null,true).isEmpty())lookAround(null,true);for(var p:candidates(null,true)){in=planks(drop(j.level.getBlockState(p)));if(in!=null)break;}}
				}
			}else if(need==Items.STONE_BRICKS)in=Items.STONE;
			else if(need==Items.SANDSTONE)in=Items.SAND;
			else if(need==Items.POLISHED_ANDESITE)in=Items.ANDESITE;
			else if(need==Items.POLISHED_DIORITE)in=Items.DIORITE;
			else if(need==Items.POLISHED_GRANITE)in=Items.GRANITE;
			else if(need==Items.CLAY)in=Items.CLAY_BALL;
			else if(need==Items.SNOW_BLOCK)in=Items.SNOWBALL;
			else if(need==Items.BRICKS)in=Items.BRICK;
			else if(need==Items.GLOWSTONE)in=Items.GLOWSTONE_DUST;
			else if(need==Items.QUARTZ_BLOCK)in=Items.QUARTZ;
			else if(need==Items.DIAMOND_BLOCK){in=Items.DIAMOND;slots=new int[]{1,2,3,4,5,6,7,8,9};}
			int sets=per<=0?1:Math.max(1,Math.min(64/slots.length,(amount-j.count(need)+per-1)/per));
			if(in==null)return false; // nothing makes it: what was not found is not to be had
			j.say("craft plan",name+": "+in+", have "+(in==null?0:j.count(in))+" of "+slots.length*sets);
			if(in!=null&&sets>1&&!obtain(in,slots.length*sets,depth+1))sets=Math.max(1,j.count(in)/slots.length); // not all of it to be had: as many sets as there is
			int was=j.count(need);
			if(in==null||!obtain(in,slots.length,depth+1)||!craft(in,need,slots,sets)){j.say("craft gave up",name);return false;}
			if(per<=0)per=Math.max(1,j.count(need)-was);
		}
		return j.count(need)>=amount;
	}
	Item planks(Item log){return item(BuiltInRegistries.ITEM.getKey(log).getPath().replaceFirst("_(log|stem)$","_planks"));}
	/** A busy server can undo the clicks in the backpack grid; then it looks again and tries once more, as a player would. */
	boolean craft(Item in,Item out,int[] slots){return craft(in,out,slots,1);}
	/** The same, sets times over in one open of the backpack where the recipe book can do it (by hand: one set). */
	boolean craft(Item in,Item out,int[] slots,int sets){
		int before=j.count(out);
		for(int tries=0;tries<3;tries++){
			if(craft1(in,out,slots,sets))return true;
			if(!j.dead)j.until(()->j.count(out)>before,Mind.patience(Latency.Kind.SLOT,10)); // the server may still be answering: count again before trying once more
			if(j.dead||j.count(out)>before)return j.count(out)>before;
			if(j.find(x->x.is(in)&&x.getCount()>=slots.length)<0)return false;
			j.say("craft again",out+" (the grid did not hold)");
		}
		return false;
	}
	private boolean waitFor(Item out,int before){return j.until(()->j.count(out)>before,Mind.patience(Latency.Kind.SLOT,20));}
	boolean craft1(Item in,Item out,int[] slots){return craft1(in,out,slots,1);}
	boolean craft1(Item in,Item out,int[] slots,int sets){
		// The backpack has four crafting inputs. Slot 5 onward includes armour and storage.
  if(slots.length>4){
   if(slots.length>9||j.survival==null)return false;
   Item[] grid=new Item[9];
   for(int slot:slots){
    if(slot<1||slot>9||grid[slot-1]!=null)return false;
    grid[slot-1]=in;
   }
   return j.survival.recipe(out,sets,grid);
  }
  for(int slot:slots)if(slot<1||slot>4)return false;
  int before=j.count(out),i=j.find(x->x.is(in)&&x.getCount()>=slots.length);
		if(i<0||!fits(out)||!j.openBag("craft "+out))return false;
		var m=j.mc.player.inventoryMenu;
		try{
			if(!m.getCarried().isEmpty())return false;
			for(int s=1;s<=4;s++)if(!m.getSlot(s).getItem().isEmpty())return false;
			// the recipe book fills the small grid itself, as a player's click on the recipe does; by hand only when that fails
			if(j.survival!=null&&j.survival.placeByBook(m,out,Math.max(1,sets),Survival.BOOK_BAG)){j.bagClick(0,0,ContainerInput.QUICK_MOVE);return j.count(out)>before||waitFor(out,before);}
			for(int s=1;s<=4;s++)if(!m.getSlot(s).getItem().isEmpty())return false;
			int src=Printer.Job.place(i);
			if(!m.getSlot(src).getItem().is(in))return false;
			j.bagClick(src,0,ContainerInput.PICKUP);
			for(int s:slots)j.bagClick(s,1,ContainerInput.PICKUP);
			if(!m.getCarried().isEmpty())j.bagClick(src,0,ContainerInput.PICKUP);
			if(!j.answer(Latency.Kind.SLOT,()->m.getSlot(0).getItem().is(out),20,20))return false;
			j.bagClick(0,0,ContainerInput.QUICK_MOVE);
		}finally{if(!j.dead)j.closeBag();}
		return j.until(()->j.count(out)>before,3);
	}
}
