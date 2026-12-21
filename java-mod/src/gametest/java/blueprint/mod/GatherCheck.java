package blueprint.mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import static blueprint.mod.BlueprintMod.*;
public record GatherCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Check check){
	public interface Check{void is(String name,boolean ok,Object detail);}
	void cmd(String c){w.getServer().runCommand(c);}
	void waitDone(){for(int i=0;i<1500&&printer.on();i++)ctx.waitTick();if(printer.on())ctx.runOnClient(c->printer.stop("timeout"));}
	 void bench(){
  if(System.getenv("BP_DEMO")!=null)ctx.runOnClient(c->{
   try{
    var patterns=Demonstration.read(java.nio.file.Path.of(System.getenv("BP_DEMO")));
    var big=patterns.getFirst();
    var once=Formats.read(Demonstration.export(big,1,dir));
    var twice=Formats.read(Demonstration.export(big,2,dir));
    check.is("demo_repeat",once.cells.size()==13&&twice.cells.size()==26&&twice.cells.values().stream().allMatch(t->t.state().is(net.minecraft.world.level.block.Blocks.COBBLESTONE)),once.cells.size()+" and "+twice.cells.size());
   }catch(Exception ex){check.is("demo_repeat",false,ex.toString());}
  });
  for(int n=0;n<2;n++){
   boolean logs=n==1;
   cmd("clear @a");cmd("kill @e[type=item]");cmd("tp @a 0.5 -60 0.5 0 0");
   cmd("fill -5 -60 -3 5 -54 5 air");cmd("fill -5 -61 -3 5 -61 5 stone");
   cmd("give @a stone_pickaxe");cmd("give @a wooden_axe");cmd("give @a bread 4");
   cmd(logs?"fill 0 -60 2 0 -56 2 oak_log":"fill -2 -60 3 2 -59 3 stone");
   cmd("setblock 3 -60 3 gold_block");
   for(int i=0;i<30;i++)ctx.waitTick();
   ctx.runOnClient(c->{Gather.reset(); Gather.a=logs?new BlockPos(0,-60,2):new BlockPos(-2,-60,3);
    Gather.b=logs?new BlockPos(0,-56,2):new BlockPos(2,-59,3);Gather.auto=true;printer.quarry();});
   int ticks=0;while(printer.on()&&ticks<2000){ctx.waitTick();ticks++;}
   if(printer.on())ctx.runOnClient(c->printer.stop("timeout"));
   int got=ctx.computeOnClient(c->c.player.getInventory().getNonEquipmentItems().stream().filter(t->t.is(logs?Items.OAK_LOG:Items.COBBLESTONE)).mapToInt(t->t.getCount()).sum());
   boolean ok=ctx.computeOnClient(c->c.level.getBlockState(new BlockPos(3,-60,3)).is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK)&&BlockPos.betweenClosedStream(BlockPos.min(Gather.a,Gather.b),BlockPos.max(Gather.a,Gather.b)).allMatch(p->c.level.getBlockState(p).isAir()));
   check.is(logs?"bench_logs":"bench_wall",ok&&got==(logs?5:10),ticks+" ticks, "+got+" recovered, "+printer.status);
  }
  ctx.runOnClient(c->Gather.reset());
 }
 void queueTest(){
  w.getConnection().waitForChunksRender();
  cmd("clear @a");cmd("tp @a 0.5 -60 0.5 0 0");
  cmd("fill -5 -60 -3 5 -54 5 air");cmd("fill -5 -61 -3 5 -61 5 stone");
  cmd("give @a wooden_axe");cmd("give @a bread 4");cmd("fill 0 -60 2 0 -56 2 oak_log");cmd("fill -2 -56 1 2 -55 4 oak_leaves[persistent=true] keep");cmd("setblock 0 -61 2 dirt");
  for(int i=0;i<30;i++)ctx.waitTick();
  ctx.runOnClient(c->{
   Tasks.reset();c.gui.setScreen(new TaskScreen());c.gui.setScreen(null);
   Tasks.add(new Tasks.Task(Tasks.Kind.HOME,"",1,0,1,null));
   Tasks.add(new Tasks.Task(Tasks.Kind.GATHER,"oak_log",2,2,2,null));
   Tasks.add(new Tasks.Task(Tasks.Kind.CRAFT,"oak_planks",8,1,1,null));
   check.is("priority",Tasks.queue.getFirst().kind==Tasks.Kind.GATHER,Tasks.queue.getFirst().label());
   Tasks.running=true;
  });
  for(int i=0;i<2400&&ctx.computeOnClient(c->Tasks.running);i++)ctx.waitTick();
  ctx.runOnClient(c->{
   int n=c.player.getInventory().getNonEquipmentItems().stream().filter(s->s.is(Items.OAK_PLANKS)).mapToInt(s->s.getCount()).sum();
   check.is("queue_chain",Tasks.queue.isEmpty()&&n>=8&&c.player.blockPosition().equals(Tasks.home),Tasks.status+" "+n+" planks, "+c.player.blockPosition()+" "+printer.status);
   Tasks.reset();
   Tasks.add(new Tasks.Task(Tasks.Kind.FOOD,"",1,0,1,null));
   Tasks.running=true;Tasks.pause();
   check.is("pause_retains",!Tasks.running&&Tasks.queue.size()==1,Tasks.status);
   Tasks.reset();
   Tasks.home=c.player.blockPosition().offset(10,0,0);Tasks.radius=2;
   Tasks.add(new Tasks.Task(Tasks.Kind.HOME,"",1,0,1,null));
   Tasks.running=true;Tasks.tick(c);
   check.is("travel_limit",!Tasks.running&&!printer.on()&&Tasks.queue.size()==1,Tasks.status);
   Tasks.reset();
  });
  cmd("clear @a");cmd("give @a cobblestone 16");cmd("setblock -2 -60 0 chest");
  for(int i=0;i<15;i++)ctx.waitTick();
  var chest=new BlockPos(-2,-60,0);
  ctx.runOnClient(c->{
   printer.supplies.add(chest);
   Tasks.add(new Tasks.Task(Tasks.Kind.DEPOSIT,"cobblestone",1,0,1,chest));
   Tasks.running=true;
  });
  for(int i=0;i<600&&ctx.computeOnClient(c->Tasks.running);i++)ctx.waitTick();
  ctx.runOnClient(c->{
   check.is("deposit",Tasks.queue.isEmpty()&&c.player.getInventory().getNonEquipmentItems().stream().noneMatch(s->s.is(Items.COBBLESTONE)),Tasks.status);
   printer.supplies.remove(chest);Tasks.reset();
  });
  cmd("setblock -2 -60 0 air");cmd("kill @e[type=item]");
 }
 public void run(){
  if("yes".equals(System.getenv("BP_QUEUE"))){queueTest();if(!"yes".equals(System.getenv("BP_FULL")))return;}
  if("bench".equals(System.getenv("BP_BENCH"))){w.getConnection().waitForChunksRender();bench();if(!"yes".equals(System.getenv("BP_FULL")))return;cmd("fill -5 -60 -3 5 -54 5 air");}
		cmd("tp @a 0.5 -60 0.5 0 0");
		cmd("fill 5 -60 1 5 -60 3 rail[shape=north_south]");cmd("setblock 5 -60 2 detector_rail[shape=north_south]");
		cmd("setblock 3 -60 2 lava");cmd("setblock -4 -61 0 air");cmd("setblock -4 -62 0 air");cmd("setblock -4 -63 0 air");
		cmd("setblock 3 -60 1 stone");cmd("setblock 3 -60 3 stone");cmd("setblock 4 -60 2 stone");
		cmd("setblock 2 -60 2 stone");cmd("clear @a");
		cmd("give @a diamond_pickaxe");cmd("give @a diamond_axe");cmd("give @a dirt 8");
		cmd("setblock 0 -60 2 oak_log");cmd("setblock 1 -60 2 stone");cmd("setblock 2 -60 2 stone");
		cmd("setblock -1 -60 2 dirt");cmd("setblock -3 -60 2 chest");
		cmd("give @a bread 4"); // ready for a trip near home: tool, food, health
		w.getConnection().waitForChunksRender();for(int i=0;i<25;i++)ctx.waitTick();
		ctx.runOnClient(c->{
			var model=printer.track.model(c);
			var cart=model.cart(new BlockPos(5,-60,1),net.minecraft.core.Direction.SOUTH,.4,30);
			check.is("cart_detector",cart.detectors()==1&&cart.path().size()==3,cart);
			var p=new net.minecraft.world.phys.Vec3(7.5,-60,2.5);var zero=net.minecraft.world.phys.Vec3.ZERO;
			var blasts=Forecast.cannon(c.level,java.util.List.of(new Forecast.Charge(p,zero,1),new Forecast.Charge(p.add(1,0,0),zero,12)),15);
			check.is("tnt_cannon",blasts.size()==2&&blasts.get(1).center().x>p.x+3&&blasts.get(1).tick()==12,blasts);
			check.is("explosion",blasts.getFirst().damage(p,1)>0&&blasts.getFirst().damage(p,0)==1&&blasts.getFirst().damage(p.add(9,0,0),1)==0,blasts);
			var grid=new java.util.ArrayList<>(java.util.Collections.nCopies(9,""));grid.set(0,"oak_planks");grid.set(3,"oak_planks");
			var output=Forecast.crafter(grid);
			check.is("craft_preview",output.result().equals("stick")&&output.count()==4,output);
			var smelt=Forecast.furnace("raw_iron",12,0,0,1600,64);
			check.is("smelt_preview",smelt.count()==8&&smelt.ticks()==1600,smelt);
			check.is("dispense_preview",Forecast.dispenser("water_bucket",true,false).result().equals("water")&&Forecast.dispenser("water_bucket",false,false).result().equals("eject water bucket"),Forecast.dispenser("water_bucket",true,false)+" "+Forecast.dispenser("water_bucket",false,false));
			check.is("compost_preview",Forecast.compost(0,7,1)==1&&Forecast.compost(0,6,1)==0&&Forecast.compost(6,1,.5)==.5,"7 layers");
			check.is("bone_meal_preview",Forecast.ripe(2,7,1)==.25&&Forecast.ripe(0,7,4)==1,"wheat");
			Gather.a=new BlockPos(-3,-60,2);Gather.b=new BlockPos(1,-60,2);Gather.auto=true;
			printer.errand(placement,j->{j.home=j.feet();j.shopping=false;
				check.is("lava_and_fall",!j.gather.ground(new BlockPos(3,-60,2))&&!j.gather.ground(new BlockPos(-3,-60,0)),j.feet());
				j.shortOf=Items.STICK;boolean made=j.gather.fetch();
				return "sticks "+j.count(Items.STICK)+" crafted "+made;});
		});
		waitDone();check.is("chop_and_craft",printer.status.startsWith("sticks 4 crafted true"),printer.status);
		ctx.runOnClient(c->printer.quarry());waitDone();
		check.is("quarry",ctx.computeOnClient(c->c.level.getBlockState(new BlockPos(1,-60,2)).isAir()&&c.level.getBlockState(new BlockPos(-1,-60,2)).isAir()),printer.status);
		check.is("bounds_and_chest",ctx.computeOnClient(c->!c.level.getBlockState(new BlockPos(2,-60,2)).isAir()&&c.level.getBlockEntity(new BlockPos(-3,-60,2))!=null),printer.status);
		int drops=ctx.computeOnClient(c->c.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(-6,-66,-6,7,-57,8)).size());
		check.is("quarry_drops_recovered",drops==0,drops+" item entities left; "+printer.status);
		cmd("clear @a");cmd("tp @a 0.5 -60 0.5 0 0");
		cmd("kill @e[type=item]");
		cmd("fill -5 -60 -3 5 -60 4 air");
		cmd("fill -5 -61 -3 5 -61 4 stone");
		cmd("fill -2 -60 2 -2 -56 2 oak_log");cmd("setblock -2 -55 2 oak_leaves[persistent=true]");
		cmd("fill 1 -60 3 3 -60 3 stone");cmd("fill 2 -60 -3 4 -60 -1 stone");
		cmd("fill -4 -60 -2 -2 -60 -2 iron_ore");cmd("setblock -4 -60 0 coal_ore");cmd("fill -5 -60 1 -5 -60 3 diamond_ore");
		cmd("setblock 0 -61 -2 farmland[moisture=7]");cmd("setblock 0 -60 -2 carrots[age=7]");
		for(int i=0;i<30;i++)ctx.waitTick();
		ctx.runOnClient(c->{Gather.reset();printer.survive(null);});
		for(int i=0;i<6500&&printer.on();i++)ctx.waitTick();
		if(printer.on())ctx.runOnClient(c->printer.stop("timeout"));
		check.is("survival_start",printer.status.contains("diamond or better"),printer.status);
		check.is("food",ctx.computeOnClient(c->c.player.getInventory().getNonEquipmentItems().stream().anyMatch(s->s.is(Items.CARROT))),printer.status);
		int survivalDrops=ctx.computeOnClient(c->c.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(-10,-66,-10,10,-55,10)).stream().mapToInt(e->e.getItem().getCount()).sum());
		String dropsLeft=ctx.computeOnClient(c->c.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(-10,-66,-10,10,-55,10)).stream().map(e->e.getItem()+" at "+e.blockPosition().toShortString()).toList().toString());
		check.is("survival_drops_recovered",survivalDrops==0,survivalDrops+" item drops remain "+dropsLeft);
		water();
	}
	/** A small island in open water, and a start in the middle of the water. */
	void water(){
		cmd("time set 1000");cmd("clear @a");cmd("kill @e[type=item]");cmd("give @a bread 8");cmd("give @a cobblestone 16");cmd("give @a wooden_axe");
		cmd("tp @a 0.5 -60 0.5 -90 0");cmd("fill -24 -60 -20 47 -52 20 air");cmd("fill -24 -62 -20 40 -61 20 water");cmd("fill -1 -62 -1 1 -61 1 dirt");
		for(int i=0;i<40;i++)ctx.waitTick();
		ctx.runOnClient(c->{Gather.reset();printer.errand(null,j->{
			j.home=j.feet();j.survival.active=true;j.gather.busy=true;
			String no=j.gather.journey(new BlockPos(46,-60,0),4);
			return "island: "+(no.isEmpty()?"over":no)+" at "+j.feet().toShortString();});});
		for(int i=0;i<4000&&printer.on();i++)ctx.waitTick();
		if(printer.on())ctx.runOnClient(c->printer.stop("timeout"));
		check.is("off_an_island",printer.status.startsWith("island: over"),printer.status);
		cmd("tp @a 10.5 -61 0.5 -90 0");for(int i=0;i<20;i++)ctx.waitTick();
		ctx.runOnClient(c->{Gather.reset();Tasks.reset();Tasks.add(new Tasks.Task(Tasks.Kind.EXPLORE,"",30,0,1,null));Tasks.running=true;});
		for(int i=0;i<4000&&ctx.computeOnClient(c->Tasks.running||printer.on());i++)ctx.waitTick();
		boolean dry=ctx.computeOnClient(c->!c.player.isInWater());
		check.is("starts_in_the_water",dry&&ctx.computeOnClient(c->Tasks.queue.isEmpty()),Tasks.status+", "+printer.status+", dry "+dry);
		ctx.runOnClient(c->{Tasks.reset();if(printer.on())printer.stop("timeout");});
		cmd("tp @a 0.5 -60 0.5 0 0");cmd("fill -24 -62 -20 40 -62 20 dirt");cmd("fill -24 -61 -20 40 -61 20 grass_block");
		// a trunk of 12 logs with leaves on top only: the upper ones are above reach from the ground
		cmd("clear @a");cmd("give @a wooden_axe");cmd("give @a dirt 16");cmd("fill -1 -60 4 1 -47 6 air");cmd("fill -1 -49 4 1 -48 6 oak_leaves[distance=1]");cmd("fill 0 -60 5 0 -49 5 oak_log");
		for(int i=0;i<30;i++)ctx.waitTick();
		ctx.runOnClient(c->{Gather.reset();Tasks.reset();Tasks.add(new Tasks.Task(Tasks.Kind.GATHER,"oak_log",12,0,1,null));Tasks.running=true;});
		for(int i=0;i<4000&&ctx.computeOnClient(c->Tasks.running||printer.on());i++)ctx.waitTick();
		int logs=ctx.computeOnClient(c->c.player.getInventory().getNonEquipmentItems().stream().filter(t->t.is(Items.OAK_LOG)).mapToInt(t->t.getCount()).sum());
		boolean clean=ctx.computeOnClient(c->BlockPos.betweenClosedStream(new BlockPos(-3,-60,2),new BlockPos(3,-47,8)).noneMatch(q->c.level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.DIRT)));
		check.is("top_of_a_tall_tree",logs>=12&&clean,logs+" logs, pillar gone "+clean+", "+Tasks.status+", "+printer.status);
		ctx.runOnClient(c->{Tasks.reset();if(printer.on())printer.stop("timeout");});
	}
}



