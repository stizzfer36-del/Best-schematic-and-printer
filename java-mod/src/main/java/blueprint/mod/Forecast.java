package blueprint.mod;

import blueprint.mod.core.machine.*;
import blueprint.mod.core.machine.sim.Dir;
import blueprint.mod.core.machine.sim.Pos;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;

/** Read-only local forecasts: reads the world here, the rules and numbers are in core.machine (Blasts, Forecasts, Line). A tick is a simulation tick, not wall time.
 * Unknown inventories, unloaded terrain and unsupported recipes are not assumed empty. */
public final class Forecast {
	private Forecast(){}
	public record Charge(Vec3 pos, Vec3 velocity, int fuse){}
	/** chained: only goes off because another blast lights it; the tick is then the earliest it can be. */
	public record Blast(int tick, Vec3 center, double radius, boolean chained){
		public Blast(int tick,Vec3 center,double radius){this(tick,center,radius,false);}
		public double impact(Vec3 p,double exposure){return Blasts.impact(radius/2,center.distanceTo(p),exposure);}
		public Vec3 impulse(Vec3 p,double exposure){return p.subtract(center).normalize().scale(impact(p,exposure));}
		/** Before armour and difficulty. Within reach it is at least 1, also with nothing in sight. */
		public float damage(Vec3 p,double exposure){return Blasts.damage(radius/2,center.distanceTo(p),exposure);}
	}
	/** What this blast does to it where it stands now, with the walls between counted, before armour and difficulty. */
	public static float hurts(Level l,Blast b,Entity e){
		Vec3 c=b.center(),p=e.position();
		return b.damage(p,Blasts.exposure(place(l),c.x,c.y,c.z,p.x,p.y,p.z,e.getBbWidth(),e.getBbHeight()));
	}
	private static Blasts.Place place(Level l){
		return new Blasts.Place(){
			@Override public boolean solid(double x,double y,double z){
				var p=BlockPos.containing(x,y,z);
				return !l.hasChunkAt(p)||!l.getBlockState(p).getCollisionShape(l,p).isEmpty();
			}
			@Override public boolean tnt(int x,int y,int z){
				var p=new BlockPos(x,y,z);
				return l.hasChunkAt(p)&&l.getBlockState(p).is(Blocks.TNT);
			}
		};
	}
	private static List<Blast> run(Level l,List<Blasts.Charge> all,int ticks){
		return Blasts.run(place(l),all,ticks).stream().map(b->new Blast(b.tick(),new Vec3(b.x(),b.y(),b.z()),b.radius(),b.chain())).toList();
	}
	// Multiple active charges share a timeline. A blast pushes the remaining projectiles and lights TNT blocks and TNT carts it reaches.
	public static List<Blast> cannon(Level l,List<Charge> input,int ticks){
		return run(l,input.stream().map(c->Blasts.Charge.tnt(c.pos.x,c.pos.y,c.pos.z,c.velocity.x,c.velocity.y,c.velocity.z,c.fuse)).toList(),ticks);
	}
	/** Lit TNT and TNT carts around this place. A client is not told whether a cart is lit: one on a powered activator rail counts as lit now (80 ticks), any other as unlit. */
	public static List<Blast> nearby(Level l,Vec3 p){
		List<Blasts.Charge> charges=new ArrayList<>();boolean lit=false;
		for(var e:l.getEntitiesOfClass(PrimedTnt.class,new AABB(p,p).inflate(20))){
			if(charges.size()>=32)break;
			Vec3 v=e.getDeltaMovement();lit=true;
			charges.add(Blasts.Charge.tnt(e.getX(),e.getY(),e.getZ(),v.x,v.y,v.z,e.getFuse()));
		}
		for(Entity e:l.getEntitiesOfClass(Entity.class,new AABB(p,p).inflate(12),x->id(x).equals("tnt_minecart"))){
			if(charges.size()>=48)break;
			var rail=l.getBlockState(BlockPos.containing(e.getX(),e.getY()+.1,e.getZ()));boolean on=Machines.text(rail).startsWith("minecraft:activator_rail")&&"true".equals(state(rail).get("powered"));
			Vec3 v=e.getDeltaMovement();lit|=on;
			charges.add(Blasts.Charge.cart(e.getX(),e.getY(),e.getZ(),v.x,v.z,on?80:-1));
		}
		return lit?run(l,charges,100):List.of();
	}
	private static String id(Entity e){return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();}

	public record Cart(List<BlockPos> path,int ticks,double speed,int detectors,String end){}
	/** Lets an empty cart run over a copy of the rails around the start, by the default cart rules (not the "Minecart Improvements" experiment, which a client cannot see). */
	public static Cart rail(Level l,BlockPos start,Direction travel,double speed,int horizon){
		int far=Math.clamp((int)Math.ceil(horizon*.4)+2,4,40);
		var g=Machines.box(l,start.offset(-far,-12,-far),start.offset(far,12,far),null);g.carts.clear();
		var r=Forecasts.ride(g,Machines.pos(start),Dir.byId(travel.getSerializedName()),speed,horizon);
		return new Cart(r.path().stream().map(Machines::pos).toList(),r.ticks(),r.speed(),r.detectors(),r.end());
	}

	public record Output(String kind,int ticks,String result,int count){}
	private static Output of(Forecasts.Output o){return new Output(o.kind(),o.ticks(),o.result(),o.count());}
	/** fuelTicks: burning time of all the fuel that waits. */
	public static Output furnace(String raw,int input,int burn,int progress,int fuelTicks,int room){
		return of(Forecasts.furnace("furnace",raw,input,"",0,burn+fuelTicks,progress,"",64-room));
	}
	public static Output crafter(List<String> grid){return of(Forecasts.crafter(grid));}
	/** For a plain space in front: air, a fluid source, or something solid. */
	public static Output dispenser(String item,boolean air,boolean source){
		return of(Forecasts.dispenser(item,new Forecasts.Front(blueprint.mod.core.machine.sim.BlockState.of(source?"minecraft:water":air?"minecraft:air":"minecraft:stone"),source?"water":"",source,air,blueprint.mod.core.machine.sim.BlockState.of("minecraft:stone"),Set.of())));
	}
	/** Probability of reaching level seven after n attempts. The first valid layer always succeeds. */
	public static double compost(int level,int n,double chance){return Forecasts.compost(level,n,chance);}
	/** For a crop that bone meal takes 2 to 5 steps further, like wheat. */
	public static double ripe(int age,int max,int uses){return Forecasts.ripe(age,max,uses,new double[]{0,0,.25,.25,.25,.25});}
	static String name(ItemStack s){return s.isEmpty()?"":BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();}
	static String describe(Output o){return o.kind+": "+o.result+(o.count>0?" x"+o.count+" after "+o.ticks+" ticks":"");}
	private static Forecasts.Front front(Level l,BlockPos p){
		var s=l.getBlockState(p);var f=l.getFluidState(p);var kinds=new TreeSet<String>();
		for(Entity e:l.getEntitiesOfClass(Entity.class,new AABB(p)))kinds.add(id(e));
		String water=f.isEmpty()?"":f.is(net.minecraft.tags.FluidTags.LAVA)?"lava":"water";
		return new Forecasts.Front(state(s),water,f.isSource(),s.canBeReplaced(),state(l.getBlockState(p.below())),kinds);
	}
	private static blueprint.mod.core.machine.sim.BlockState state(net.minecraft.world.level.block.state.BlockState s){return blueprint.mod.core.machine.sim.BlockState.parse(Machines.text(s));}
	/** Power reaches a dispenser also through the space above it; what counts is that it arrives, not that it stays. */
	private static String power(net.minecraft.world.level.block.state.BlockState s){return "true".equals(state(s).get("triggered"))?"Powered now: works again after the power went off and came back":"Works once each time power arrives";}

	static List<String> inspect(Level l,BlockPos p,ItemStack hand,Direction facing){
		var lines=new ArrayList<String>();var s=l.getBlockState(p);String block=BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
		lines.add("Forecast at "+p.toShortString()+" (estimate)");
		for(var blast:nearby(l,Vec3.atCenterOf(p)))lines.add("TNT +"+blast.tick+(blast.chained?" ticks or later":" ticks")+" at "+BlockPos.containing(blast.center).toShortString()+", radius "+Math.round(blast.radius));
		if(s.is(Blocks.TNT))lines.add("If primed: 80 ticks (10 to 29 when a blast lights it), blast radius up to 8");
		if(s.getBlock() instanceof BaseRailBlock){
			var c=rail(l,p,facing,.4,100);
			lines.add("Empty cart at 0.4/tick: "+c.path.size()+" rails in "+c.ticks+" ticks, "+c.detectors+" detectors, "+c.end+" (default cart rules)");
		}
		if(s.is(Blocks.COMPOSTER)){
			int level=s.getValue(ComposterBlock.LEVEL);
			double chance=Forecasts.compostable(name(hand));
			lines.add(level>=7?"Bone meal "+(level==8?"ready":"in up to 20 ticks"):chance==0?"Hold something compostable":Math.round(100*compost(level,hand.getCount(),chance))+"% to fill with held stack");
		}
		String age=state(s).get("age");double one=age==null?-1:Forecasts.ripe(block,Integer.parseInt(age),1);
		if(one>=0)lines.add("One bone meal: "+Math.round(100*one)+"% "+(block.equals("torchflower_crop")?"in flower":"mature"));
		boolean oven=block.equals("furnace")||block.equals("smoker")||block.equals("blast_furnace");
		if(s.is(Blocks.CRAFTER)||s.is(Blocks.DISPENSER)||oven){
			if(!oven)lines.add(power(s));
			if(!(l.getBlockEntity(p) instanceof Container inv)||inv.isEmpty())lines.add("Inventory empty or hidden by server");
			else if(s.is(Blocks.CRAFTER)){
				var grid=new ArrayList<String>();for(int k=0;k<9;k++)grid.add(name(inv.getItem(k)));String why=Forecasts.crafterSays(grid);lines.add(describe(crafter(grid))+(why.isEmpty()?"":" ("+why+")"));
			}else if(oven){
				var input=inv.getItem(0);var fuel=inv.getItem(1);var result=inv.getItem(2);
				lines.add(describe(of(Forecasts.furnace(block,name(input),input.getCount(),name(fuel),fuel.getCount(),0,0,name(result),result.getCount())))+" from fresh fuel");
			}else{
				var before=front(l,p.relative(s.getValue(DispenserBlock.FACING)));var seen=new HashSet<String>();
				for(int i=0;i<9;i++){var stack=inv.getItem(i);if(!stack.isEmpty()&&seen.add(name(stack)))lines.add(describe(of(Forecasts.dispenser(name(stack),before))));}
				if(seen.size()>1)lines.add("One of them by chance each time");
			}
		}
		if(s.getBlock() instanceof HopperBlock||Supply.chest(s)||block.equals("dropper")){
			var g=Machines.box(l,p.offset(-16,-12,-16),p.offset(16,12,16),null);var way=Line.trace(g,null,Machines.pos(p),null);
			if(!Supply.chest(s)||way.way().size()>1)lines.add("Items from here: "+way.says());
		}
		if(lines.size()==1)lines.add("No supported machine or active TNT here");
		return lines;
	}
}
