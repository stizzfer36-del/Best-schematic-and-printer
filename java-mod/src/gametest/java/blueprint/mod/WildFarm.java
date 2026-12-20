package blueprint.mod;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import static blueprint.mod.BlueprintMod.*;
public record WildFarm(ClientGameTestContext ctx,TestSingleplayerContext w,GatherCheck.Check check){
	public void run(){
		long wallStart=System.nanoTime(),gameStart=Speed.now();
		for(int i=0;i<40;i++)ctx.waitTick();
		ctx.runOnClient(c->{
			var spawn=c.player.blockPosition();var level=c.level;
			System.out.println("BPWILD seed "+System.getenv("BP_WORLD_SEED")+" spawn "+spawn+" biome "+level.getBiome(spawn).unwrapKey()+" time "+level.getDefaultClockTime()+" dark "+level.isDarkOutside()+" light "+level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,spawn));
			check.is("empty_spawn",c.player.getInventory().getNonEquipmentItems().stream().allMatch(s->s.isEmpty()),spawn);
			check.is("no_marked_stock",printer.supplies.isEmpty(),printer.supplies);
			List<BlockPos> water=new ArrayList<>();
			for(var p:BlockPos.betweenClosed(spawn.offset(-48,-12,-48),spawn.offset(48,12,48)))
				if(level.hasChunkAt(p)&&level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)&&level.getFluidState(p).isSource())water.add(p.immutable());
			BlockPos best=null;int dist=1000;
			for(var p:BlockPos.betweenClosed(spawn.offset(-32,-10,-32),spawn.offset(32,10,32))){
				int d=spawn.distManhattan(p);if(d>=dist||d<3||!level.hasChunkAt(p))continue;
				boolean good=true;
				for(int x=0;x<2;x++)for(int z=0;z<2;z++){
					var q=p.offset(x,0,z);
					if(!level.hasChunkAt(q)||!level.hasChunkAt(q.above())||!level.hasChunkAt(q.below())||!level.getBlockState(q).isAir()||!level.getBlockState(q.above()).isAir()||!level.getBlockState(q.below()).is(Blocks.GRASS_BLOCK))good=false;
				}
				if(good)good=water.stream().anyMatch(w->Math.abs(w.getY()-(p.getY()-1))<=1
					&&Math.abs(w.getX()-p.getX())<=4&&Math.abs(w.getZ()-p.getZ())<=4);
				if(good){best=p.immutable();dist=d;}
			}
			check.is("hydrated_farm_site",best!=null,best);if(best==null)return;
			var bp=new Blueprint("Four-bed wheat farm","survival");int r=bp.region("field");
			for(int x=0;x<2;x++)for(int z=0;z<2;z++){bp.put(x,0,z,Blocks.FARMLAND.defaultBlockState(),r);bp.put(x,1,z,Blocks.WHEAT.defaultBlockState(),r);}
			placement=new Placement(bp,dir.resolve("wild-wheat.nbt"),best.below());
			printer.survive(placement);
		});
		for(int i=0;i<36000&&printer.on();i+=10){
			ctx.waitTicks(10);
			if(i%400==0)System.out.println("BPWILD +"+i+" "+printer.status+" "+printer.doing);
		}
		if(printer.on())ctx.runOnClient(c->printer.stop("budget"));
		if(placement==null)return;
		var cells=placement.visible;
		long count=w.getServer().computeOnServer(server->cells.entrySet().stream().filter(e->w.getConnection().getServerLevel().getBlockState(e.getKey()).is(e.getValue().getBlock())).count());
		check.is("whole_farm",count==8,count+"/8, "+printer.status+", game "+(Speed.now()-gameStart)/1_000_000_000.0+" s, wall "+(System.nanoTime()-wallStart)/1_000_000_000.0+" s");
		if(count!=8)return;
		var farm=placement;
		System.out.println("BPWILD wheat planted. Gathering for the next build while it grows.");
		var ready=new java.util.concurrent.atomic.AtomicReference<BlockPos>();
		int surveys=0,nextSurvey=0,tick=0;
		for(;tick<36000&&ready.get()==null;tick+=100){
			if(!printer.on()&&surveys<5&&tick>=nextSurvey){ctx.runOnClient(c->printer.survive(null));surveys++;nextSurvey=tick+400;}
			ctx.waitTicks(100);
			ctx.runOnClient(c->{for(var p:farm.visible.keySet()){var state=c.level.getBlockState(p);if(state.getBlock() instanceof CropBlock crop&&crop.isMaxAge(state)){ready.set(p);break;}}});
			if(tick%2000==0){
				String state=ctx.computeOnClient(c->"day tick "+c.level.getDefaultClockTime()+" health "+c.player.getHealth()+" food "+c.player.getFoodData().getFoodLevel()+" crops "+farm.visible.keySet().stream().map(p->c.level.getBlockState(p)).filter(x->x.getBlock() instanceof CropBlock).map(x->((CropBlock)x.getBlock()).getAge(x)).toList());
				System.out.println("BPWILD progress "+state+" surveys "+surveys+" printer "+printer.status+" "+printer.doing+" game s "+(Speed.now()-gameStart)/1_000_000_000.0+" wall s "+(System.nanoTime()-wallStart)/1_000_000_000.0);
				if(!ctx.computeOnClient(c->c.player.isAlive())){check.is("survive_growth",false,state);return;}
			}
		}
		if(printer.on())ctx.runOnClient(c->printer.stop("natural growth budget"));
		if(ready.get()==null){check.is("natural_growth",false,"no mature crop after "+tick+" world ticks; surveys="+surveys+", "+printer.status);check.is("harvest_and_replant",false,"no mature crop");return;}
		if(ready.get()!=null){
			ctx.runOnClient(c->printer.errand(farm,j->{j.shopping=false;j.home=j.feet();j.gather.busy=true;
				var positions=farm.visible.keySet();Gather.a=positions.stream().reduce((a,b)->BlockPos.min(a,b)).orElseThrow();Gather.b=positions.stream().reduce((a,b)->BlockPos.max(a,b)).orElseThrow();
				j.survival.active=true;return j.survival.harvestMarkedCrop()?"harvested and replanted":"harvest/replant failed";
			}));
			for(int i=0;i<1200&&printer.on();i++)ctx.waitTick();
		}
		check.is("harvest_and_replant",printer.status.equals("harvested and replanted"),printer.status);
		if(!printer.status.equals("harvested and replanted"))return;
		for(String file:new String[]{"regear.litematic"}){
			ctx.runOnClient(c->{
				try{
					var path=dir.resolve(file);var bp=Formats.read(path);
					placement=new Placement(bp,path,farm.origin.offset(file.startsWith("regear")?6:24,4,0));
					System.out.println("BPWILD phase "+file+" "+placement.visible.size()+" cells, needs "+placement.materials(c.level));
					printer.survive(placement);
				}catch(Exception ex){throw new IllegalStateException(ex);}
			});
			for(int i=0;i<1000000&&printer.on();i+=20){ctx.waitTicks(20);if(i%2000==0)System.out.println("BPWILD "+file+" +"+i+" "+printer.doing);}
			if(printer.on())ctx.runOnClient(c->printer.stop("budget"));
			int bad=w.getServer().computeOnServer(server->{
				var l=w.getConnection().getServerLevel();int wrong=0;
				for(var e:placement.visible.entrySet())if(!l.hasChunkAt(e.getKey())||!Placement.done(l.getBlockState(e.getKey()),e.getValue()))wrong++;
				return wrong;
			});
			check.is("complete_"+file,bad==0&&printer.status.equals("complete")&&!placement.visible.isEmpty(),bad+" mismatches, "+printer.status);
			if(bad!=0)return;
		}
	}
}
