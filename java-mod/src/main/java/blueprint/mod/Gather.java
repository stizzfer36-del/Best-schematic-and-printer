package blueprint.mod;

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
  try{return walk(cell,f);}finally{approaching=null;searching=false;}
 }
	final Set<BlockPos> failed=new HashSet<>();
	final Set<BlockPos> patched=new HashSet<>();
	static final Set<Item> stone=Set.of(Items.STONE,Items.COBBLESTONE,Items.ANDESITE,Items.GRANITE,Items.DIORITE,Items.DEEPSLATE,Items.COBBLED_DEEPSLATE,Items.SANDSTONE,Items.NETHERRACK,Items.TUFF,Items.CALCITE,Items.COAL_ORE,Items.IRON_ORE,Items.COPPER_ORE,Items.DIAMOND_ORE,Items.DEEPSLATE_DIAMOND_ORE,Items.DEEPSLATE_IRON_ORE,Items.DEEPSLATE_COAL_ORE,Items.REDSTONE_ORE,Items.DEEPSLATE_REDSTONE_ORE,Items.NETHER_QUARTZ_ORE,Items.OBSIDIAN,Items.GLOWSTONE,Items.BLACKSTONE);
	static final Set<Item> soil=Set.of(Items.DIRT,Items.GRASS_BLOCK,Items.COARSE_DIRT,Items.GRAVEL,Items.SAND,Items.RED_SAND,Items.CLAY,Items.MUD,Items.SOUL_SAND,Items.SOUL_SOIL);
	static Item drop(BlockState s){
		if(s.is(Blocks.SHORT_GRASS)||s.is(Blocks.TALL_GRASS))return Items.WHEAT_SEEDS;
		if(s.is(Blocks.STONE))return Items.COBBLESTONE;
		if(s.is(Blocks.GRASS_BLOCK))return Items.DIRT;
		if(s.is(Blocks.DEEPSLATE))return Items.COBBLED_DEEPSLATE;
		if(s.is(Blocks.DIAMOND_ORE)||s.is(Blocks.DEEPSLATE_DIAMOND_ORE))return Items.DIAMOND;
		if(s.is(Blocks.COAL_ORE)||s.is(Blocks.DEEPSLATE_COAL_ORE))return Items.COAL;
		if(s.is(Blocks.IRON_ORE)||s.is(Blocks.DEEPSLATE_IRON_ORE))return Items.RAW_IRON;
		if(s.is(Blocks.COPPER_ORE))return Items.RAW_COPPER;
		if(s.is(Blocks.REDSTONE_ORE)||s.is(Blocks.DEEPSLATE_REDSTONE_ORE))return Items.REDSTONE;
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
		if(!j.level.hasChunkAt(p)||p.equals(j.feet().below())||j.want.containsKey(p)&&!p.equals(harvest)||patched.contains(p)||j.level.getBlockEntity(p)!=null)return false;
		var s=j.level.getBlockState(p);
		if(!s.getFluidState().isEmpty()||s.getDestroySpeed(j.level,p)<0)return false;
		if(s.is(Blocks.SHORT_GRASS)||s.is(Blocks.TALL_GRASS))return true;
		if(s.getBlock() instanceof CropBlock crop){if(!crop.isMaxAge(s))return false;}
		else if(!s.is(BlockTags.LOGS)&&!stone.contains(s.getBlock().asItem())&&!soil.contains(s.getBlock().asItem()))return false;
		for(Direction d:Direction.values()){
			var q=p.relative(d); if(!j.level.hasChunkAt(q))return false;
			if(!j.sight.knows(q))continue; // what is behind a block shows when it is gone
			var n=j.level.getBlockState(q);
			if(!n.getFluidState().isEmpty()||n.is(Blocks.TNT)||n.getBlock() instanceof FallingBlock&&d==Direction.UP||j.level.getBlockEntity(q)!=null)return false;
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
	boolean walk(BlockPos p,Planner.Flood f){
		var path=f.path(p);
		if(path==null||path.size()>64||!ground(p)||path.stream().anyMatch(q->!routeSafe(q)))return false;
		return p.equals(j.feet())||j.walk(p,f);
	}
	boolean aim(BlockPos p){
		var c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		if(c==null){
			int radius=Math.min(128,Math.max(40,j.feet().distManhattan(p)+12));
			var f=Planner.flood(j.level,j.feet(),j.feet(),radius,p,1,j::breathe);
			var k=Planner.reach(j.level,j.mc.player,p,f,new HashSet<>());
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
	/** All the bag holds, to see a pick-up. */ private int total(){int n=0;for(ItemStack x:j.bag())n+=x.getCount();return n;}
	/** Until the server answered for the broken block and a drop lies round it, or something came into the bag, at most this many ticks. A block that drops nothing waits it out. */
	boolean dropped(BlockPos p,int most){int had=total();AABB area=new AABB(p).expandTowards(0,-5,0).inflate(2);return j.until(()->!j.pending(p)&&(total()!=had||!j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()).isEmpty()),most);}
	/** Until every drop in this box lies on the ground, at most this many ticks. */
	boolean landed(AABB area,int most){return j.until(()->j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()&&!e.onGround()).isEmpty(),most);}
	boolean hit(BlockPos p){return j.mc.hitResult instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK&&p.equals(h.getBlockPos());}
	// A batch is always a subset of the original authorised job. Never infer permission from proximity.
 private boolean batching;
 private BlockPos following;
 private final List<BlockPos> pendingDrops=new ArrayList<>();
 private void flushDrops(){
  if(pendingDrops.isEmpty())return;
  j.release(j.mc.options.keyAttack);
  dropped(pendingDrops.getLast(),10);
  while(!pendingDrops.isEmpty()){
   var me=j.feet();
   var p=java.util.Collections.min(pendingDrops,Comparator.comparingDouble(q->q.distSqr(me)));
   pendingDrops.remove(p);
   var area=new AABB(p).expandTowards(0,-5,0).inflate(2);
   if(!j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive()).isEmpty()&&!collect(p))
    j.say("drop not recovered",p.toShortString());
  }
  pendingDrops.clear();
 }
 private int runGroups(List<BlockPos> candidates,Item need,int amount,boolean quarry){
  if(candidates.isEmpty()||patch&&!quarry)return 0;
  var todo=new LinkedHashSet<BlockPos>();
  int baseY=j.feet().getY();
  boolean exposed=!quarry&&candidates.stream().anyMatch(p->p.getY()>=baseY&&!j.sight.solid(p.above()));
  for(var p:candidates){
   if(exposed&&(p.getY()<baseY||j.sight.solid(p.above())))continue;
   var state=j.level.getBlockState(p);
   if(state.is(BlockTags.LOGS)||stone.contains(state.getBlock().asItem())||soil.contains(state.getBlock().asItem()))todo.add(p);
  }
  int count=0;
  var planner=new HarvestPlan(this);
  try{
   while(!todo.isEmpty()&&(quarry||j.count(need)<amount)){
    if(j.mc.player.getFoodData().getFoodLevel()<=6||j.mc.player.getHealth()<=8||j.bag().stream().noneMatch(ItemStack::isEmpty))break;
    var nearby=new ArrayList<>(todo);
    if(quarry){
     BlockPos here=j.feet();
     nearby.sort(Comparator.comparingDouble((BlockPos p)->p.distSqr(here)).thenComparingLong(BlockPos::asLong));
    }
    var group=planner.choose(nearby,quarry?5:amount-j.count(need));
    if(group==null)break;
    if(group.route()!=null&&!pendingDrops.isEmpty()){flushDrops();continue;}
    if(group.route()!=null&&!travel(group.stand(),group.route(),group.order().getFirst()))break;
    var order=group.order();int before=count;
    batching=true;
    try{
     for(int i=0;i<order.size();i++){
      var p=order.get(i);var state=j.level.getBlockState(p);
      if(!safe(p)||state.isAir()||!quarry&&drop(state)!=need||quarry&&!insideMarked(p))break;
      if(!quarry&&j.count(need)>=amount||j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=6)break;
      if(Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition())==null)break;
      following=i+1<order.size()?order.get(i+1):null;
      if(!dig(p,quarry))break;
      todo.remove(p);count++;
     }
    }finally{batching=false;following=null;if(!j.dead)j.release(j.mc.options.keyAttack);}
    if(!quarry||pendingDrops.size()>=24)flushDrops();
    if(before==count)break;
    j.breathe();
   }
   flushDrops();
  }finally{pendingDrops.clear();}
  candidates.removeIf(p->j.level.getBlockState(p).isAir());
  return count;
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
		if(!safe(p)||!j.bag().stream().anyMatch(ItemStack::isEmpty))return false;
		var s=j.level.getBlockState(p);
		var tag=s.is(BlockTags.LOGS)?ItemTags.AXES:stone.contains(s.getBlock().asItem())?ItemTags.PICKAXES:ItemTags.SHOVELS;
		int i=j.find(x->Tasks.allowed(x)&&x.is(tag)&&!Care.worn(x)&&(!s.requiresCorrectToolForDrops()||x.isCorrectToolForDrops(s)));
		if(i<0&&s.requiresCorrectToolForDrops())return false;
		if(tag==ItemTags.AXES)for(Item axe:List.of(Items.NETHERITE_AXE,Items.DIAMOND_AXE,Items.IRON_AXE,Items.STONE_AXE,Items.GOLDEN_AXE,Items.WOODEN_AXE)){
			int at=j.find(x->Tasks.allowed(x)&&x.is(axe)&&!Care.worn(x));if(at>=0){i=at;break;}
		}
		if(tag==ItemTags.PICKAXES)for(Item pick:List.of(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE,Items.IRON_PICKAXE,Items.STONE_PICKAXE)){
			int at=j.find(x->Tasks.allowed(x)&&x.is(pick)&&!Care.worn(x)&&x.isCorrectToolForDrops(s));
			if(at>=0){i=at;break;}
		}
		{int fast=j.miner.pick.tool(s);if(fast>=0&&j.bag().get(fast).isDamageableItem())i=fast;} // the fastest tool in the bag by the game's break time (Efficiency and Fortune counted), not only by its material
		if(i>=0&&j.bag().get(i).getItem()!=j.mc.player.getMainHandItem().getItem())j.release(j.mc.options.keyAttack);
  Item tool=i>=0?j.bag().get(i).getItem():null;if(tool!=null&&!j.select(tool))return false;
		if(tool==null)j.tick();else j.holds(tool);
		if(!aim(p)||!safe(p)||!j.level.getBlockState(p).is(s.getBlock()))return false;
		for(int n=0;n<12&&!j.mc.player.onGround();n++)j.tick();
		if(!j.mc.player.onGround()||!hit(p))return false;
		if(s.requiresCorrectToolForDrops()&&!j.mc.player.getMainHandItem().isCorrectToolForDrops(s))return false;
		j.say(s.is(BlockTags.LOGS)?"chop":"mine",p.toShortString());
		j.hold(j.mc.options.keyAttack);
		int most=Math.min(900,Game.ticksNow(j.mc.player,j.mc.player.getMainHandItem(),s,j.level)*2+40); // the game's break time for the tool in hand, as it stands now; it was a fixed 240
		try{for(int n=0;n<most&&hit(p)&&j.level.getBlockState(p).is(s.getBlock())&&safe(p);n++)j.tick();}
		finally{
   if(!j.dead&&(!batching||following==null||!hit(following)||!safe(following)||!j.level.getBlockState(p).isAir()||
    !j.level.getBlockState(following).is(s.getBlock())))j.release(j.mc.options.keyAttack);
  }
		j.sight.touch(p);j.sight.into(j.mc,p); // lava that was behind it: shut at once, before it runs
		for(Direction d:Direction.values())if(j.sight.lava(p.relative(d))){j.miner.pick.calm(p);break;}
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
		if(!collect(p)){landed(new AABB(p).expandTowards(0,-5,0).inflate(2),5);if(!collect(p)){j.say("drop not recovered",p.toShortString());return false;}}
		if(!quarry&&patch&&drop(s)!=Items.DIRT&&p.getY()==floor&&j.count(Items.DIRT)>0&&j.level.getBlockState(p).isAir()&&!j.want.containsKey(p)){
			if(j.place(p,Blocks.DIRT.defaultBlockState(),false)){patched.add(p);j.pr().temporary.remove(p);BlueprintMod.saveWork();}
		}
		return true;
	}
	void sweep(Item need){
		var l=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,j.mc.player.getBoundingBox().inflate(16));
		l.sort(Comparator.comparingDouble(e->e.distanceToSqr(j.mc.player)));
		for(var e:l){
			if(!e.isAlive()||!e.getItem().is(need))continue;
			var q=e.blockPosition();if(!ground(q))continue;
			var f=Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe);
			if(walk(q,f))j.until(()->!e.isAlive(),6);
		}
	}
	boolean collect(BlockPos p){
		var was=Planner.seen;if(was==null)return collect1(p);
		// the few cells round the spot where it broke: the drop was seen falling there, the ground beside a trunk is walked round as anybody would
		Planner.seen=q->was.test(q)||Math.abs(q.getX()-p.getX())<=2&&Math.abs(q.getZ()-p.getZ())<=2&&q.getY()<=p.getY()+1&&q.getY()>=p.getY()-6&&!j.level.getBlockState(q.below()).getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
		try{return collect1(p);}finally{Planner.seen=was;}
	}
	private boolean collect1(BlockPos p){
		dropped(p,6);
		AABB area=new AABB(p).expandTowards(0,-5,0).inflate(2);
		for(int pass=0;pass<12;pass++){
			var items=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,area,e->e.isAlive());
			if(items.isEmpty())return true;
			items.sort(Comparator.comparingDouble(e->e.distanceToSqr(j.mc.player)));
			{var d=items.getFirst().position().subtract(j.mc.player.getEyePosition());j.turn((float)Printer.Job.yaw(d.x,d.z),(float)Printer.Job.pitch(d),30,3);j.tick();} // where it fell: looked at, so that the ground there is known
			boolean moved=false;var f=Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe);
			for(var e:items){
				BlockPos q=e.blockPosition();
				if(!ground(q)){
					for(Direction d:Direction.Plane.HORIZONTAL)if(ground(q.relative(d))){q=q.relative(d);break;}
					if(!ground(q))continue;
				}
				if(walk(q,f)){j.until(()->!e.isAlive(),5);moved=true;break;}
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
		if(local)out.sort(Comparator.comparingInt(p->p.distManhattan(at)+(p.getY()<at.getY()?8:0)+(j.sight.solid(p.above())?16:0)));
		else out.sort(Comparator.comparingInt(p->p.distManhattan(at)));
		return out;
	}
	/** After taking a ripe crop from farmland it puts a seed back, as a good neighbour does. */
	void replant(BlockPos p,net.minecraft.world.level.block.state.BlockState was){
		if(!(was.getBlock() instanceof CropBlock)||!j.level.getBlockState(p.below()).is(Blocks.FARMLAND)||!j.level.getBlockState(p).isAir())return;
		Item seed=was.is(Blocks.WHEAT)?Items.WHEAT_SEEDS:was.is(Blocks.CARROTS)?Items.CARROT:was.is(Blocks.POTATOES)?Items.POTATO:was.is(Blocks.BEETROOTS)?Items.BEETROOT_SEEDS:null;
		if(seed==null||j.count(seed)==0||!j.select(seed)||!aim(p.below()))return;
		j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(p).is(was.getBlock())&&!j.pending(p),10);
		j.say("replanted",p.toShortString());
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
	/** Looks like somebody's work: touching a made block, or part of the owner's build. Left alone. */
	boolean made(BlockPos p){
		if(j.want.containsKey(p)||j.want.containsKey(p.above()))return true;
		var own=j.sight.get(p);
		if(own!=null&&own.getBlock() instanceof CropBlock)return false; // a ripe crop may be taken from a farm, it is planted again

		for(var q:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,1,1))){var b=j.sight.get(q);if(b!=null&&madeBlock(b)&&!j.miner.pick.lamps.contains(q)&&!j.survival.stations.contains(q)&&!ours.contains(q))return true; /* its own table, furnace and torches do not count */}
		return false;
	}
	private BlockPos looked;private long lookedAt=-9999;
	/** Turns once round on the spot, as anybody does who looks for something. False: did that here already. */
	boolean lookAround(){return lookAround(null,false);}
 boolean lookAround(Item need,boolean wood){
		var at=j.feet();if(at.equals(looked)&&j.age-lookedAt<1200)return false;
		looked=at;lookedAt=j.age;j.say("look around",at.toShortString());j.releaseAll();float yaw=j.mc.player.getYRot();
		for(int pitch:wood?new int[]{28,0,-24}:new int[]{30,-27})for(int i=1;i<=4;i++){
   j.turn(yaw+90*i,pitch,60,2);j.tick();
   if((wood||need!=null)&&!candidates(need,wood).isEmpty())return true;
  }
		return true;
	}
	String clear(){
		busy=true;int n=0;
		try{
			while(n<4096){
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
			int left=0;
			for(var p:BlockPos.betweenClosed(BlockPos.min(a,b),BlockPos.max(a,b)))if(!j.level.hasChunkAt(p)||!j.level.getBlockState(p).isAir())left++;
			var lo=BlockPos.min(a,b);var hi=BlockPos.max(a,b);
			var box=new AABB(lo.getX(),lo.getY()-5,lo.getZ(),hi.getX()+1,hi.getY()+2,hi.getZ()+1);
			int drops=j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,box,e->e.isAlive()).stream().mapToInt(e->e.getItem().getCount()).sum();
			return "Quarry: "+n+" blocks cleared, "+left+" blocks remain, "+drops+" dropped items remain (protected, unreachable or unsupported)";
		}finally{busy=false;}
	}
	boolean food(){
		if((!auto&&!j.survival.active)||busy)return false;busy=true;
		try{return j.survival.huntFood()||obtain(Items.CARROT,1,0)||obtain(Items.POTATO,1,0);}finally{busy=false;}
	}
	/** Something the build needs is in no chest and not in the bag. In survival it is got by itself, when the character is ready for the trip; otherwise it says what is missing and stops. */
	boolean fetch(){
		if(busy||j.shortOf==null||j.mc.player.getAbilities().instabuild||!j.pr().gathers()){j.say("fetch","no: busy "+busy+", short "+(j.shortOf==null?"none":j.shortOf)+", creative "+j.mc.player.getAbilities().instabuild+", gathers "+j.pr().gathers());return false;}
		Ore ore=Ore.of(j.shortOf);Ready.Trip trip=ore!=null?Ready.Trip.UNDERGROUND:Ready.trip(j.shortOf,j);var miss=Ready.missing(j,trip,ore,j.shortOf,ore==null); // an ore means a mining trip, and mining needs no totem
		if(!miss.isEmpty()){Ready.tell(j,"Needs "+Math.max(1,j.shortBy)+" more "+new ItemStack(j.shortOf).getHoverName().getString()+". To get it "+(trip==Ready.Trip.SURFACE?"near home":"under ground")+" it is missing: "+String.join(", ",miss));return false;}
		if(ore!=null)return mine(ore);
		busy=true;var seen=Planner.seen;Planner.seen=j.sight::knows;roam=true;
		try{
			int minimum=Math.max(1,j.shortBy);
			if(j.survival.active){
				int batch=Math.max(minimum,Math.min(16,j.survival.missing(j.shortOf)));
				j.survival.supply(j.shortOf,batch);
			}
			if(j.count(j.shortOf)<minimum&&!obtain(j.shortOf,minimum,0))return false;
			j.shortOf=null;j.shortBy=0;j.pr().problems.removeIf(s->s.startsWith("stairs need"));return true;
		}finally{busy=false;Planner.seen=seen;roam=false;}
	}
	/** Ore for the build: the miner goes for it from here and comes back to this spot. */
	private boolean mine(Ore ore){
		busy=true;var home=j.home;var seen=Planner.seen;Planner.seen=j.sight::knows;Ore t=Miner.target;int a=Miner.amount;boolean back=Miner.back;
		try{int need=Math.max(1,j.shortBy)-j.count(j.shortOf);Miner.target=ore;Miner.amount=Math.max(need,1);Miner.back=true;j.say("go mining",ore.key()+" for the build");String end=j.miner.run();j.say("back from mining",end);
			if(j.count(j.shortOf)<Math.max(1,j.shortBy))return false;j.shortOf=null;j.shortBy=0;return true;}
		finally{busy=false;j.home=home;Planner.seen=seen;Miner.target=t;Miner.amount=a;Miner.back=back;}
	}
	private static Item item(String name){
		for(Item i:BuiltInRegistries.ITEM)if(BuiltInRegistries.ITEM.getKey(i).toString().equals("minecraft:"+name))return i;
		return null;
	}
	boolean obtain(Item need,int amount,int depth){
		if(depth>4||!bulk&&amount>(depth==0&&Tasks.active!=null?4096:64))return false;
		if(depth==0)failed.clear();
		if(j.count(need)>=amount)return true;
		if(need==Items.WATER_BUCKET)return j.refill()&&j.count(need)>=amount;
		for(int pass=0;pass<4;pass++){
			int before=j.count(need);
			var targets=candidates(need,false);
			if(targets.isEmpty()&&lookAround(need,false))targets=candidates(need,false);
			if(targets.isEmpty()&&j.survival.active&&j.survival.exploreFor(need))continue;
			runGroups(targets,need,amount,false);
   if(j.count(need)>=amount)return true;
   for(BlockPos p:targets){
				var was=j.level.getBlockState(p);
				if(dig(p,false)||approach(p)&&dig(p,false))replant(p,was);
				else{

					failed.add(p);
					if(stone.contains(j.level.getBlockState(p).getBlock().asItem()))j.say("missed ore",p.toShortString()+" safe "+safe(p)+" hand "+j.mc.player.getMainHandItem());
				}
				if(j.count(need)>=amount)return true;
			}
			if(!targets.isEmpty()){landed(j.mc.player.getBoundingBox().inflate(16),8);sweep(need);}
			if(j.count(need)>=amount)return true;
			if(before==j.count(need)){
				if(j.survival.active&&j.survival.exploreFor(need))continue;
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
			j.say("craft plan",name+": "+(in==null?"no recipe line":in)+", have "+(in==null?0:j.count(in))+" of "+slots.length*sets);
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
			if(!j.dead)j.until(()->j.count(out)>before,10); // the server may still be answering: count again before trying once more
			if(j.dead||j.count(out)>before)return j.count(out)>before;
			if(j.find(x->x.is(in)&&x.getCount()>=slots.length)<0)return false;
			j.say("craft again",out+" (the grid did not hold)");
		}
		return false;
	}
	private boolean waitFor(Item out,int before){return j.until(()->j.count(out)>before,20);}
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
		if(i<0||j.bag().stream().noneMatch(ItemStack::isEmpty)||!j.openBag("craft "+out))return false;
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
			if(!j.until(()->m.getSlot(0).getItem().is(out),20))return false;
			j.bagClick(0,0,ContainerInput.QUICK_MOVE);
		}finally{if(!j.dead)j.closeBag();}
		return j.until(()->j.count(out)>before,3);
	}
}
