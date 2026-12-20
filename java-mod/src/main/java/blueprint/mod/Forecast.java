package blueprint.mod;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Read-only local forecasts. A tick is a simulation tick, not wall time.
 * Unknown inventories, unloaded terrain and unsupported recipes are not assumed empty. */
public final class Forecast {
	private Forecast(){}
	public record Charge(Vec3 pos, Vec3 velocity, int fuse){}
	public record Blast(int tick, Vec3 center, double radius){
		public double impact(Vec3 p,double exposure){
			return Math.max(0,1-center.distanceTo(p)/radius)*Math.clamp(exposure,0,1);
		}
		public Vec3 impulse(Vec3 p,double exposure){return p.subtract(center).normalize().scale(impact(p,exposure));}
		public int damage(Vec3 p,double exposure){
			double d=impact(p,exposure);return d<=0?0:(int)((d*d+d)*.5*7*radius+1);
		}
	}
	static boolean solid(Level l,Vec3 v){
		var p=BlockPos.containing(v);
		return !l.hasChunkAt(p)||!l.getBlockState(p).getCollisionShape(l,p).isEmpty();
	}
	static boolean visible(Level l,Vec3 a,Vec3 b){
		int n=Math.max(1,(int)Math.ceil(a.distanceTo(b)*4));
		for(int i=1;i<n;i++)if(solid(l,a.lerp(b,i/(double)n)))return false;
		return true;
	}
	// Multiple active charges share a timeline. A blast imparts velocity to the remaining projectiles.
	public static List<Blast> cannon(Level l,List<Charge> input,int ticks){
		List<Charge> active=new ArrayList<>(input);var out=new ArrayList<Blast>();
		for(int t=1;t<=Math.min(200,ticks)&&!active.isEmpty();t++){
			List<Charge> next=new ArrayList<>();int first=out.size();
			for(var c:active){
				Vec3 v=c.velocity.add(0,-.04,0),p=c.pos;
				int steps=Math.max(1,(int)Math.ceil(v.length()*4));
				for(int k=0;k<steps;k++){
					Vec3 x=p.add(v.x/steps,0,0);if(solid(l,x))v=new Vec3(0,v.y,v.z);else p=x;
					Vec3 z=p.add(0,0,v.z/steps);if(solid(l,z))v=new Vec3(v.x,v.y,0);else p=z;
					Vec3 y=p.add(0,v.y/steps,0);
					if(solid(l,y))v=v.multiply(.7,-.5,.7);else p=y;
				}
				if(c.fuse<=1)out.add(new Blast(t,p.add(0,.0625,0),8));
				else next.add(new Charge(p,v.scale(.98),c.fuse-1));
			}
			for(int i=first;i<out.size();i++){
				var blast=out.get(i);
				for(int k=0;k<next.size();k++){
					var c=next.get(k);Vec3 mid=c.pos.add(0,.49,0);
					if(blast.center.distanceTo(mid)<8&&visible(l,blast.center,mid))
						next.set(k,new Charge(c.pos,c.velocity.add(blast.impulse(mid,1)),c.fuse));
				}
			}
			active=next;
		}
		return List.copyOf(out);
	}
	public static List<Blast> nearby(Level l,Vec3 p){
		List<Charge> charges=new ArrayList<>();
		for(var e:l.getEntitiesOfClass(PrimedTnt.class,new AABB(p,p).inflate(20))){
			if(charges.size()>=32)break;
			charges.add(new Charge(e.position(),e.getDeltaMovement(),e.getFuse()));
		}
		return charges.isEmpty()?List.of():cannon(l,charges,100);
	}

	public record Cart(List<BlockPos> path,int ticks,double speed,int detectors,String end){}
	/** Follow connected rail endpoints, including corners and changes in elevation. */
	public static Cart rail(Level l,BlockPos start,Direction travel,double speed,int horizon){
		List<BlockPos> path=new ArrayList<>();int detectors=0,t=0;BlockPos p=start;
		double v=Math.clamp(speed,0,.4);
		String end="horizon";
		outer:while(t<horizon&&path.size()<128){
			if(!l.hasChunkAt(p)){end="unloaded";break;}
			var s=l.getBlockState(p);
			if(!(s.getBlock() instanceof BaseRailBlock r)){end="off rail";break;}
			String shape=s.getValue(r.getShapeProperty()).getSerializedName();
			Direction up=shape.startsWith("ascending_")?Direction.valueOf(shape.substring(10).toUpperCase(Locale.ROOT)):null;
			Direction a,b;
			if(up!=null){a=up;b=up.getOpposite();}
			else{String[] sides=shape.split("_");a=Direction.valueOf(sides[0].toUpperCase(Locale.ROOT));b=Direction.valueOf(sides[1].toUpperCase(Locale.ROOT));}
			Direction from=travel.getOpposite();
			if(from!=a&&from!=b){end="disconnected";break;}
			travel=from==a?b:a;path.add(p);
			if(s.is(Blocks.DETECTOR_RAIL))detectors++;
			double distance=0;
			while(distance<1&&t<horizon){
				t++;
				if(up!=null)v+=travel==up?-.0078125:.0078125;
				if(s.is(Blocks.POWERED_RAIL))v=s.getValue(PoweredRailBlock.POWERED)?v+.06:v*.5;
				v=Math.clamp(v*.96,0,.4);
				if(v<.005){end="stopped";break outer;}distance+=v;
			}
			p=p.relative(travel);if(travel==up)p=p.above();
			else if(l.hasChunkAt(p)&&!(l.getBlockState(p).getBlock() instanceof BaseRailBlock)&&l.getBlockState(p.below()).getBlock() instanceof BaseRailBlock)p=p.below();
		}
		return new Cart(List.copyOf(path),t,v,detectors,end);
	}

	public record Output(String kind,int ticks,String result,int count){}
	public static Output furnace(String raw,int input,int burn,int progress,int fuelTicks,int room){
		String product=switch(raw){
			case "raw_iron","iron_ore"->"iron_ingot";case "raw_gold","gold_ore"->"gold_ingot";
			case "raw_copper","copper_ore"->"copper_ingot";case "sand","red_sand"->"glass";
			case "cobblestone"->"stone";case "stone"->"smooth_stone";case "clay_ball"->"brick";
			case "potato"->"baked_potato";case "beef"->"cooked_beef";case "chicken"->"cooked_chicken";
			default->raw.endsWith("_log")?"charcoal":"unknown";};
		int n=product.equals("unknown")?0:Math.max(0,Math.min(Math.min(room,input),(burn+fuelTicks+progress)/200));
		return new Output("furnace",Math.max(0,n*200-progress),product,n);
	}
	public static Output crafter(List<String> grid){
		if(grid.size()!=9)throw new IllegalArgumentException("3x3 grid required");
		String first="";List<Integer> cells=new ArrayList<>();
		for(int i=0;i<9;i++)if(!grid.get(i).isEmpty()){
			if(cells.isEmpty())first=grid.get(i);
			else if(!first.equals(grid.get(i)))return new Output("crafter",4,"unknown",0);
			cells.add(i);
		}
		if(cells.size()==1&&first.endsWith("_log"))return new Output("crafter",4,first.substring(0,first.length()-4)+"_planks",4);
		if(first.endsWith("_planks")){
			if(cells.size()==2&&cells.get(1)-cells.get(0)==3)return new Output("crafter",4,"stick",4);
			if(cells.size()==4){int a=cells.get(0);if(a%3!=2&&cells.equals(List.of(a,a+1,a+3,a+4)))return new Output("crafter",4,"crafting_table",1);}
			if(cells.equals(List.of(0,1,2,3,5,6,7,8)))return new Output("crafter",4,"chest",1);
		}
		if(cells.size()==9&&Set.of("iron_ingot","gold_ingot","redstone","coal").contains(first))
			return new Output("crafter",4,first.replace("_ingot","")+"_block",1);
		return new Output("crafter",4,"unknown",0);
	}
	public static Output dispenser(String item,boolean air,boolean source){
		return switch(item){
			case "tnt"->new Output("dispenser",4,"primed TNT (80 tick fuse)",1);
			case "water_bucket","lava_bucket"->new Output("dispenser",4,air?item.replace("_bucket",""):"blocked",air?1:0);
			case "bucket"->new Output("dispenser",4,source?"collect source":"eject bucket",1);
			case "bone_meal"->new Output("dispenser",4,"fertilize eligible target",1);
			case "arrow","snowball","egg","fire_charge"->new Output("dispenser",4,"launch "+item,1);
			default->new Output("dispenser",4,"unknown",0);
		};
	}
	/** Probability of reaching level seven after n attempts. The first valid layer always succeeds. */
	public static double compost(int level,int n,double chance){
		double[] prob=new double[8];prob[Math.clamp(level,0,7)]=1;
		for(int i=0;i<Math.min(n,4096);i++)for(int k=6;k>=0;k--){
			double moved=prob[k]*(k==0&&chance>0?1:Math.clamp(chance,0,1));prob[k]-=moved;prob[k+1]+=moved;
		}
		return prob[7];
	}
	public static double ripe(int age,int max,int uses){
		double[] prob=new double[max+1];prob[Math.clamp(age,0,max)]=1;
		for(int n=0;n<Math.min(uses,max);n++)for(int i=max-1;i>=0;i--){
			double p=prob[i]/4;prob[i]=0;for(int k=2;k<=5;k++)prob[Math.min(max,i+k)]+=p;
		}
		return prob[max];
	}
	static String name(ItemStack s){return s.isEmpty()?"":BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();}
	static String describe(Output o){return o.kind+": "+o.result+" x"+o.count+" after "+o.ticks+" ticks";}
	static double chance(String item){
		return switch(item){
			case "cake","pumpkin_pie"->1;
			case "bread","baked_potato","cookie","hay_block"->.85;
			case "wheat","potato","carrot","apple","beetroot","pumpkin"->.65;
			case "cactus","melon_slice","sugar_cane"->.5;
			case "wheat_seeds","beetroot_seeds","kelp","short_grass"->.3;
			default->item.endsWith("_leaves")||item.endsWith("_sapling")?.3:0;
		};
	}
	static List<String> inspect(Level l,BlockPos p,ItemStack hand,Direction facing){
		var lines=new ArrayList<String>();var s=l.getBlockState(p);
		lines.add("Forecast at "+p.toShortString()+" (estimate)");
		for(var blast:nearby(l,Vec3.atCenterOf(p)))lines.add("TNT +"+blast.tick+" ticks at "+BlockPos.containing(blast.center).toShortString()+", radius 8");
		if(s.is(Blocks.TNT))lines.add("If primed: 80 ticks, blast radius up to 8");
		if(s.getBlock() instanceof BaseRailBlock){
			var c=rail(l,p,facing,.4,100);
			lines.add("Cart at 0.4/tick: "+c.path.size()+" rails, "+c.detectors+" detectors, "+c.end);
		}
		if(s.is(Blocks.COMPOSTER)){
			int level=s.getValue(ComposterBlock.LEVEL);
			double chance=chance(name(hand));
			lines.add(level>=7?"Bone meal "+(level==8?"ready":"in up to 20 ticks"):chance==0?"Hold compostable food or seeds":Math.round(100*compost(level,hand.getCount(),chance))+"% to fill with held stack");
		}
		if(s.getBlock() instanceof CropBlock crop&&!s.is(Blocks.BEETROOTS))
			lines.add("One bone meal: "+Math.round(100*ripe(crop.getAge(s),crop.getMaxAge(),1))+"% mature");
		if(s.is(Blocks.CRAFTER)||s.is(Blocks.DISPENSER)||s.is(Blocks.FURNACE)){
			if(!(l.getBlockEntity(p) instanceof Container inv)||inv.isEmpty())lines.add("Inventory empty or hidden by server");
			else if(s.is(Blocks.CRAFTER)){
				var grid=new ArrayList<String>();for(int k=0;k<9;k++)grid.add(name(inv.getItem(k)));lines.add(describe(crafter(grid)));
			}else if(s.is(Blocks.FURNACE)){
				var fuel=inv.getItem(1);int time=switch(name(fuel)){case "coal","charcoal"->1600;case "coal_block"->16000;case "lava_bucket"->20000;default->0;};
				var input=inv.getItem(0);var result=inv.getItem(2);
				var prediction=furnace(name(input),input.getCount(),0,0,time*fuel.getCount(),64-result.getCount());
				lines.add(!result.isEmpty()&&!name(result).equals(prediction.result)?"Output blocked":describe(prediction)+" from fresh fuel");
			}else{
				var target=p.relative(s.getValue(DispenserBlock.FACING));var seen=new HashSet<String>();
				for(int i=0;i<9;i++){var stack=inv.getItem(i);if(!stack.isEmpty()&&seen.add(name(stack)))lines.add(describe(dispenser(name(stack),l.getBlockState(target).isAir(),l.getFluidState(target).isSource())));}
			}
		}
		if(lines.size()==1)lines.add("No supported machine or active TNT here");
		return lines;
	}
}
