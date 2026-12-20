package blueprint.mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import static blueprint.mod.BlueprintMod.*;
public record WildFarm(ClientGameTestContext ctx,TestSingleplayerContext w,GatherCheck.Check check){
	public void run(){
		long time=System.nanoTime();
		for(int i=0;i<40;i++)ctx.waitTick();
		ctx.runOnClient(c->{
			var spawn=c.player.blockPosition();var level=c.level;
			System.out.println("BPWILD seed "+System.getenv("BP_WORLD_SEED")+" spawn "+spawn+" biome "+level.getBiome(spawn).unwrapKey()+" time "+level.getDefaultClockTime());
			check.is("empty_spawn",c.player.getInventory().getNonEquipmentItems().stream().allMatch(s->s.isEmpty()),spawn);
			BlockPos best=null;int dist=1000;
			for(var p:BlockPos.betweenClosed(spawn.offset(-12,-4,-12),spawn.offset(12,4,12))){
				int d=spawn.distManhattan(p);if(d>=dist||d<3||!level.hasChunkAt(p))continue;
				boolean good=true;
				for(int x=0;x<2;x++)for(int z=0;z<2;z++){
					var q=p.offset(x,0,z);
					if(!level.getBlockState(q).isAir()||!level.getBlockState(q.above()).isAir()||!level.getBlockState(q.below()).is(Blocks.GRASS_BLOCK))good=false;
				}
				if(good){best=p.immutable();dist=d;}
			}
			check.is("farm_site",best!=null,best);if(best==null)return;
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
		check.is("whole_farm",count==8,count+"/8, "+printer.status+", "+(System.nanoTime()-time)/1000000+" ms");
	}
}
