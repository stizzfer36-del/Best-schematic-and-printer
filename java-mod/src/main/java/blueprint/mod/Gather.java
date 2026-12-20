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
	static void reset(){Survival.recover=false;a=b=null;auto=patch=false;safety=true;}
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
	boolean busy;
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
	boolean harvest(BlockPos p){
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
		if(!j.level.hasChunkAt(q)||Planner.harms(j.level.getBlockState(q),j.level.getBlockState(q.below())))return false;
		if(!j.level.getFluidState(q).isEmpty())return false;
		for(Direction d:Direction.Plane.HORIZONTAL)if(j.level.getFluidState(q.relative(d)).is(FluidTags.LAVA))return false;
		return true;
	}
	boolean walk(BlockPos p,Planner.Flood f){
		var path=f.path(p);
		if(path==null||path.size()>64||!ground(p)||path.stream().anyMatch(q->!routeSafe(q)))return false;
		return p.equals(j.feet())||j.walk(p,f);
	}
	boolean aim(BlockPos p){
		var c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		if(c==null){
			var f=Planner.flood(j.level,j.feet(),j.feet(),40,p,1,j::breathe);
			var k=Planner.reach(j.level,j.mc.player,p,f,new HashSet<>());
			if(k==null)return false;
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
		j.releaseAll(); j.turn(c.yaw(),c.pitch(),60,.12); j.tick();
		if(hit(p))return true;
		j.ticks(3);
		c=Planner.line(j.level,j.mc.player,p,j.feet(),j.mc.player.getEyePosition());
		if(c==null)return false;
		j.turn(c.yaw(),c.pitch(),60,.12);j.tick();return hit(p);
	}
	boolean approach(BlockPos p){
		if(!j.level.hasChunkAt(p)||j.level.getBlockState(p).isAir())return false;
		var f=Planner.flood(j.level,j.feet(),j.feet(),40,p,1,j::breathe);
		var near=new ArrayList<BlockPos>();
		for(BlockPos q:f.prev.keySet())if(q.distSqr(p)<=6&&!q.equals(j.feet())&&ground(q))near.add(q);
		near.sort(Comparator.comparingInt(q->f.cost.get(q)));
		for(BlockPos q:near){
			if(Planner.line(j.level,j.mc.player,p,q,Vec3.atBottomCenterOf(q).add(0,1.62,0))==null)continue;
			if(walk(q,f)){j.releaseAll();j.ticks(5);return true;}
		}
		return false;
	}
	boolean hit(BlockPos p){return j.mc.hitResult instanceof BlockHitResult h&&h.getType()==HitResult.Type.BLOCK&&p.equals(h.getBlockPos());}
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
		int i=j.find(x->x.is(tag)&&!Care.worn(x)&&(!s.requiresCorrectToolForDrops()||x.isCorrectToolForDrops(s)));
		if(i<0&&s.requiresCorrectToolForDrops())return false;
		if(tag==ItemTags.PICKAXES)for(Item pick:List.of(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE,Items.IRON_PICKAXE,Items.STONE_PICKAXE)){
			int at=j.find(x->x.is(pick)&&!Care.worn(x)&&x.isCorrectToolForDrops(s));
			if(at>=0){i=at;break;}
		}
		if(i>=0&&!j.select(j.bag().get(i).getItem()))return false;
		j.tick();
		if(!aim(p)||!safe(p)||!j.level.getBlockState(p).is(s.getBlock()))return false;
		for(int n=0;n<12&&!j.mc.player.onGround();n++)j.tick();
		if(!j.mc.player.onGround()||!hit(p))return false;
		if(s.requiresCorrectToolForDrops()&&!j.mc.player.getMainHandItem().isCorrectToolForDrops(s))return false;
		j.say(s.is(BlockTags.LOGS)?"chop":"mine",p.toShortString());
		j.hold(j.mc.options.keyAttack);
		try{for(int n=0;n<240&&hit(p)&&j.level.getBlockState(p).is(s.getBlock())&&safe(p);n++)j.tick();}
		finally{if(!j.dead)j.release(j.mc.options.keyAttack);}
		j.ticks(5);
		if(!j.level.getBlockState(p).isAir())return false;
		collect(p);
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
			if(walk(q,f))j.ticks(6);
		}
	}
	void collect(BlockPos p){
		j.ticks(6);
		for(var e:j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(p).expandTowards(0,-5,0).inflate(1.6))){
			BlockPos q=e.blockPosition();
			if(!ground(q)){
				for(Direction d:Direction.Plane.HORIZONTAL)if(ground(q.relative(d))){q=q.relative(d);break;}
				if(!ground(q))continue;
			}
			var f=Planner.flood(j.level,j.feet(),j.feet(),18,null,1,j::breathe);
			if(walk(q,f)){j.ticks(5);break;}
		}
	}
	List<BlockPos> candidates(Item need,boolean logs){
		List<BlockPos> out=new ArrayList<>();
		boolean local=j.survival.active&&!ready();
		if(!local&&!ready())return out;
		var center=j.feet(); int range=need==Items.WHEAT_SEEDS||logs||need!=null&&new ItemStack(need).is(ItemTags.LOGS)?32:14;int examined=0;
		for(var p:BlockPos.betweenClosed(local?center.offset(-range,-8,-range):BlockPos.min(a,b),local?center.offset(range,9,range):BlockPos.max(a,b))){
			if((++examined&2047)==0)j.breathe();
			if(failed.contains(p)||!j.level.hasChunkAt(p)||p.distManhattan(j.feet())>48)continue;
			var s=j.level.getBlockState(p);
			if(!(logs?s.is(BlockTags.LOGS):need==null||drop(s)==need)||!safe(p))continue;
			if(local){
				if(j.survival.stations.contains(p))continue;
				boolean exposed=false;
				for(Direction d:Direction.values())if(j.level.getBlockState(p.relative(d)).isAir()){exposed=true;break;}
				if(!exposed)continue;
				if(s.is(BlockTags.LOGS)&&!j.survival.tree(p))continue;
			}
			out.add(p.immutable());
		}
		var at=j.feet();
		if(need!=null||logs)out.sort(Comparator.comparingInt(p->p.distManhattan(at)));
		else out.sort(Comparator.comparingInt((BlockPos p)->p.getY()).reversed().thenComparingInt(p->p.distManhattan(at)));
		return out;
	}
	String clear(){
		busy=true;int n=0;
		try{
			while(n<4096){
				var todo=candidates(null,false);if(todo.isEmpty())break;
				int before=n;
				for(var p:todo){
					if(j.mc.player.getFoodData().getFoodLevel()<=6||j.mc.player.getHealth()<=8)return "Quarry paused: rest and eat";
					if(j.bag().stream().noneMatch(ItemStack::isEmpty))return "Quarry paused: empty the inventory";
					if(dig(p,true))n++;else failed.add(p);j.breathe();
				}
				if(n==before)break;
			}
			int left=0;
			for(var p:BlockPos.betweenClosed(BlockPos.min(a,b),BlockPos.max(a,b)))if(!j.level.hasChunkAt(p)||!j.level.getBlockState(p).isAir())left++;
			return "Quarry: "+n+" removed, "+left+" remaining (protected, unreachable or unsupported)";
		}finally{busy=false;}
	}
	boolean food(){
		if((!auto&&!j.survival.active)||busy)return false;busy=true;
		try{return obtain(Items.CARROT,1,0)||obtain(Items.POTATO,1,0);}finally{busy=false;}
	}
	boolean fetch(){
		if((!auto&&!j.survival.active)||busy||j.shortOf==null)return false;
		busy=true;
		try{
			int minimum=Math.max(1,j.shortBy);
			if(j.survival.active){
				int batch=Math.max(minimum,Math.min(16,j.survival.missing(j.shortOf)));
				j.survival.supply(j.shortOf,batch);
			}
			if(j.count(j.shortOf)<minimum&&!obtain(j.shortOf,minimum,0))return false;
			j.shortOf=null;j.shortBy=0;j.pr().problems.removeIf(s->s.startsWith("stairs need"));return true;
		}finally{busy=false;}
	}
	private static Item item(String name){
		for(Item i:BuiltInRegistries.ITEM)if(BuiltInRegistries.ITEM.getKey(i).toString().equals("minecraft:"+name))return i;
		return null;
	}
	boolean obtain(Item need,int amount,int depth){
		if(depth>4||amount>64)return false;
		if(depth==0)failed.clear();
		if(j.count(need)>=amount)return true;
		if(need==Items.WATER_BUCKET)return j.refill()&&j.count(need)>=amount;
		for(int pass=0;pass<4;pass++){
			int before=j.count(need);
			var targets=candidates(need,false);
			for(BlockPos p:targets){
				if(!dig(p,false)&&!(approach(p)&&dig(p,false))){

					failed.add(p);
					if(stone.contains(j.level.getBlockState(p).getBlock().asItem()))j.say("missed ore",p.toShortString()+" safe "+safe(p)+" hand "+j.mc.player.getMainHandItem());
				}
				if(j.count(need)>=amount)return true;
			}
			if(!targets.isEmpty()){j.ticks(8);sweep(need);}
			if(j.count(need)>=amount)return true;
			if(before==j.count(need))break;
			// Moving or removing a neighbour can expose a face which was previously blocked.
			failed.removeAll(targets);
		}
		String name=BuiltInRegistries.ITEM.getKey(need).getPath();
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
					if(in==null)for(var p:candidates(null,true)){in=planks(drop(j.level.getBlockState(p)));if(in!=null)break;}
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
			if(in==null||!obtain(in,slots.length,depth+1)||!craft(in,need,slots))return false;
		}
		return j.count(need)>=amount;
	}
	Item planks(Item log){return item(BuiltInRegistries.ITEM.getKey(log).getPath().replaceFirst("_(log|stem)$","_planks"));}
	boolean craft(Item in,Item out,int[] slots){
		int before=j.count(out),i=j.find(x->x.is(in)&&x.getCount()>=slots.length);
		if(i<0||j.bag().stream().noneMatch(ItemStack::isEmpty)||!j.openBag("craft "+out))return false;
		var m=j.mc.player.inventoryMenu;
		try{
			if(!m.getCarried().isEmpty())return false;
			for(int s=1;s<=4;s++)if(!m.getSlot(s).getItem().isEmpty())return false;
			int src=Printer.Job.place(i);
			if(!m.getSlot(src).getItem().is(in))return false;
			j.bagClick(src,0,ContainerInput.PICKUP);
			for(int s:slots)j.bagClick(s,1,ContainerInput.PICKUP);
			if(!m.getCarried().isEmpty())j.bagClick(src,0,ContainerInput.PICKUP);
			for(int t=0;t<20&&!m.getSlot(0).getItem().is(out);t++)j.tick();
			if(!m.getSlot(0).getItem().is(out))return false;
			j.bagClick(0,0,ContainerInput.QUICK_MOVE);
		}finally{if(!j.dead)j.closeBag();}
		j.ticks(3);return j.count(out)>before;
	}
}
