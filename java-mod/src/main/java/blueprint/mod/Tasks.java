package blueprint.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import static blueprint.mod.BlueprintMod.printer;

/** Session queue. Only the client starts jobs. The parked worker reports its own result. */
final class Tasks {
 enum Kind { GATHER, MINE, CRAFT, SMELT, FOOD, EXCAVATE, EXPLORE, UPGRADE, BUILD, HOME, DEPOSIT }
 static final Map<Item,Item> raw=Map.of(Items.IRON_INGOT,Items.RAW_IRON,Items.GOLD_INGOT,Items.RAW_GOLD,
  Items.COPPER_INGOT,Items.RAW_COPPER,Items.GLASS,Items.SAND,Items.STONE,Items.COBBLESTONE,
  Items.SMOOTH_STONE,Items.STONE,Items.BAKED_POTATO,Items.POTATO);
 static final class Task {
  Kind kind;
  Item item;
  int amount,priority,reps,goal;
  BlockPos a,b,origin;
  Placement plan;
  Ore ore;
  final Set<BlockPos> trunk=new HashSet<>();
  Task(Kind k,String id,int n,int p,int r,BlockPos chest){
   kind=k;amount=n;priority=p;reps=r;
   if(n<1||n>4096||r<1||r>99)throw new IllegalArgumentException("Amount 1–4096, runs 1–99");
   switch(k){
    case BUILD -> {
     Placement src=BlueprintMod.placement;
     if(src==null||src.visible.isEmpty())throw new IllegalArgumentException("Load and position a blueprint first");
     plan=new Placement(src.bp,src.file,src.origin);
     plan.rotation=src.rotation;plan.mirror=src.mirror;plan.layer=src.layer;plan.layers=src.layers;
     plan.partA=src.partA;plan.partB=src.partB;plan.hidden.addAll(src.hidden);plan.update();
    }
    case EXCAVATE -> {a=Gather.a;b=Gather.b;if(a==null||b==null)throw new IllegalArgumentException("Mark both excavation corners first");}
    case FOOD,HOME,EXPLORE -> {}
    default -> {
     String key=id.trim().toLowerCase(Locale.ROOT).replace(' ','_');
     if(k==Kind.MINE){
      for(Ore o:Ore.values())if(o.name().equalsIgnoreCase(key)||BuiltInRegistries.ITEM.getKey(o.drop).getPath().equals(key))ore=o;
      if(ore==null)throw new IllegalArgumentException("Use an ore name like diamond or iron");
      item=ore.drop;
     }else{
      Identifier name=Identifier.tryParse(key);
      if(name==null||!BuiltInRegistries.ITEM.containsKey(name))throw new IllegalArgumentException("Unknown item ID");
      item=BuiltInRegistries.ITEM.getValue(name);
      if(item==Items.AIR)throw new IllegalArgumentException("Choose a real item");
     }
     if(k==Kind.SMELT&&!raw.containsKey(item))throw new IllegalArgumentException("Unsupported furnace output");
     if(k==Kind.DEPOSIT){a=chest;if(a==null)throw new IllegalArgumentException("Mark a supply chest first");}
    }
   }
  }
  String label(){
   String name=item!=null?new ItemStack(item).getHoverName().getString():plan!=null?plan.bp.name:"";
   return kind+" "+name+(counted()?" "+amount:"")+(a==null?"":" @ "+a.toShortString())+(reps>1?" x"+reps:"");
  }
  boolean counted(){return switch(kind){case EXCAVATE,HOME,BUILD,DEPOSIT->false;default->true;};}
 }
 static final List<Task> queue=new ArrayList<>();

 /** Buckets to carry for water: with two it can make and refill its own endless pool. More fills than that go back and forth with the same buckets. */
 static final int WATER_BUCKETS=2;
 /** What the queued builds still need, in order; the water is in it as buckets to carry. fills (may be null) gets the number of times a bucket is emptied. */
 static Map<String,Integer> buildNeeds(Minecraft mc,int[] fills) {
  Map<String,Integer> total=new LinkedHashMap<>();
  if(mc.level==null)return total;
  int wet=0;
  var projected=new HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
  for(Task task:queue) {
   if(task.kind==Kind.EXCAVATE){
    BlockPos lo=BlockPos.min(task.a,task.b), hi=BlockPos.max(task.a,task.b);
    projected.keySet().removeIf(pos -> pos.getX()>=lo.getX() && pos.getX()<=hi.getX()
        && pos.getY()>=lo.getY() && pos.getY()<=hi.getY()
        && pos.getZ()>=lo.getZ() && pos.getZ()<=hi.getZ());
    continue;
   }
   if(task.plan==null)continue;
   var materials=task.plan.materials(mc.level,pos->{
    var state=projected.get(pos);
    return state==null?mc.level.getBlockState(pos):state;
   });
   wet+=Math.max(0,materials.getOrDefault(Items.WATER_BUCKET,0));
   materials.forEach((item,count)->{
    if(item==Items.WATER_BUCKET || count<=0)return;
    String id=BlueprintAccounting.id(item);
    if(item==Items.IRON_HOE || item==Items.IRON_SHOVEL)total.merge(id,count,Math::max);
    else total.merge(id,count,Integer::sum);
   });
   task.plan.visible.forEach((pos,state)->{
    if(mc.level.hasChunkAt(pos)&&Placement.buildable(state)!=null)projected.put(pos,state);
   });
  }
  if(wet>0)total.put(BlueprintAccounting.id(Items.WATER_BUCKET),Math.min(wet,WATER_BUCKETS));
  if(fills!=null&&fills.length>0)fills[0]=wet;
  return total;
 }

 static Task active;
 static boolean running,waiting,recover=true;
 static BlockPos home;
 static int radius,free,depth=-999,gap,tools;
 static Feel.Profile speed=Feel.Profile.OWN;
 static String status="Ready",result;
 static int start,now,total;
 static long since;
 static void add(Task t){int i=0;while(i<queue.size()&&queue.get(i).priority>=t.priority)i++;queue.add(i,t);}
 static void pause(){
  running=waiting=false;
  if(active!=null)printer.stop("Queue paused");
  active=null;status="Paused";
 }
 static void reset(){
  pause();queue.clear();home=null;status="Ready";
  radius=free=gap=tools=0;depth=-999;recover=true;speed=Feel.Profile.OWN;
 }
 static void interrupted(String why){
  if(active==null)return;
  var p=Minecraft.getInstance().player;
  waiting=running&&recover&&p!=null&&!p.isAlive();
  active.trunk.clear();running=waiting;active=null;status=waiting?"Waiting for respawn":why;
 }
 static MinePlan plan(MinePlan p){
  if(active==null||active.kind!=Kind.MINE)return p;
  return new MinePlan(depth==-999?p.level():depth,gap==0?p.between():gap,p.length(),p.joined(),p.perHour(),"queue",p.followTicks());
 }
 static double dist(BlockPos p,BlockPos q){return Math.hypot(p.getX()-q.getX(),p.getZ()-q.getZ());}
 static boolean allowed(ItemStack s){
  if(active==null||!s.isDamageableItem())return true;
  return switch(tools){
   case 1 -> false;
   case 2 -> s.getMaxDamage()-s.getDamageValue()>10;
   case 3 -> s.is(net.minecraft.tags.ItemTags.PICKAXES);
   case 4 -> s.is(net.minecraft.tags.ItemTags.AXES);
   default -> true;
  };
 }
 static void attack(Printer.Job j){
  if(active==null)return;
  var held=j.mc.player.getMainHandItem();
  if(!allowed(held))
   throw j.end("Queue tool restriction");
  if(free>0&&j.bag().stream().filter(ItemStack::isEmpty).count()<=free)throw j.end("Reserved slots reached");
 }
 static int count(Task t,Minecraft mc){
  if(t.kind==Kind.EXPLORE)return (int)dist(mc.player.blockPosition(),t.origin);
  if(t.kind==Kind.HOME)return (int)dist(mc.player.blockPosition(),home);
  if(t.plan!=null)return printer.placed;
  int n=0;
  for(var s:mc.player.getInventory().getNonEquipmentItems())
   if(!s.isEmpty()&&(t.kind==Kind.FOOD?Care.plain(s)&&Care.worth(s,16,0)>0:t.item!=null&&s.is(t.item)))n+=s.getCount();
  return n;
 }
 static String hud(){
  if(active==null)return status;
  int gain=now-start;
  if(active.kind==Kind.HOME)return "Home • "+now+" blocks away";
  return queue.size()+" left | "+active.kind+(total>0?" "+now+"/"+total:"")+
   (gain>0&&total>now?" ~"+(long)Math.ceil((System.nanoTime()-since)/1e9*(total-now)/gain)+"s":"");
 }
 static void tick(Minecraft mc){
  if(!running||mc.player==null)return;
  if(active!=null){
   if(printer.on()){
    if(radius>0&&dist(home,mc.player.blockPosition())>radius){printer.stop("Travel limit reached");return;}
    now=count(active,mc);return;
   }
   Task t=active;active=null;
   if(!"Task complete".equals(result)){status=result==null?"Interrupted":result;running=false;return;}
   if(--t.reps==0)queue.removeFirst();
   else {t.goal=t.counted()&&t.kind!=Kind.EXPLORE?t.goal+t.amount:0;t.origin=null;}
   if(queue.isEmpty()){running=false;status="Queue complete";return;}
   status="Next task";return;
  }
  if(queue.isEmpty()){running=false;return;}
  if(printer.on()||mc.gui.screen()!=null||!mc.player.isAlive()||!mc.player.onGround())return;
  waiting=false;
  if(home==null)home=mc.player.blockPosition();
  Task t=queue.getFirst();if(t.origin==null)t.origin=mc.player.blockPosition();
  now=start=count(t,mc);since=System.nanoTime();
  if(radius>0&&dist(home,mc.player.blockPosition())>radius){running=false;status="Outside travel radius";return;}
  if(t.goal==0)t.goal=t.kind==Kind.MINE?start+t.amount:t.amount;
  total=t.plan!=null?t.plan.visible.size():t.counted()?t.goal:0;
  active=t;result=null;status="Running";
  if(!printer.errand(t.plan,j->run(j,t))){active=null;running=false;status=printer.status;}
 }
 static String run(Printer.Job j,Task t){
  j.shopping=j.caring=false;j.home=j.feet();
  if(t.kind!=Kind.EXCAVATE&&t.kind!=Kind.DEPOSIT&&t.kind!=Kind.HOME)Planner.seen=j.sight::knows;
  String why="Could not finish "+t.label();
  boolean ok=false;
  switch(t.kind){
   case HOME -> ok=j.reach(home);
   case DEPOSIT -> ok=j.supply.deposit(t.a,t.item);
   case BUILD -> {
    j.survival.active=true;why=j.survival.run();
    ok=why.equals("complete")||why.startsWith("Planted ");
   }
   case EXCAVATE -> {
    var x=new Excavate(j);why=x.box(t.a,t.b);
    ok=x.cleared();
   }
   case MINE -> {
    int missing=t.goal-j.count(t.item);
    if(missing>0)why=j.miner.runFor(t.ore,missing);
    ok=j.count(t.item)>=t.goal;
   }
   default -> {
    j.survival.active=true;j.gather.busy=true;
    try{
     if(t.kind==Kind.EXPLORE)ok=explore(j,t);
     else{
      for(int i=0;i<256;i++){
       int before=count(t,j.mc);if(before>=t.goal)break;
       int n=Math.min(t.goal,before+64);
       switch(t.kind){
        case FOOD -> {if(!j.survival.huntFood(true))j.survival.supply(Items.BREAD,j.count(Items.BREAD)+Math.min(8,t.goal-before));}
        case GATHER -> {
         if(new ItemStack(t.item).is(net.minecraft.tags.ItemTags.LOGS)){
          j.survival.trees.addAll(t.trunk);
          j.gather.lookAround(t.item,false);
          if(j.gather.candidates(t.item,false).isEmpty())j.survival.explore(true);
         }
         j.gather.obtain(t.item,n,0);
         t.trunk.addAll(j.survival.trees);
         if(j.count(t.item)<n){
          j.tick();
          for(var e:j.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,j.mc.player.getBoundingBox().inflate(6))){
           if(e.isAlive()&&e.getItem().is(t.item))j.gather.collect(e.blockPosition());
           if(j.count(t.item)>=n)break;
          }
         }
        }
        case CRAFT -> {
         if(new ItemStack(t.item).is(net.minecraft.tags.ItemTags.PLANKS))j.gather.obtain(t.item,n,0);
         else j.survival.supply(t.item,n);
        }
        case UPGRADE -> {
         if(before==0&&(t.item==Items.DIAMOND_PICKAXE||t.item==Items.DIAMOND_AXE||t.item==Items.DIAMOND_SWORD))j.survival.run();
         if(j.count(t.item)<n)j.survival.supply(t.item,n);
        }
        case SMELT -> j.survival.smelt(raw.get(t.item),t.item,n);
        default -> j.survival.supply(t.item,n);
       }
       if(count(t,j.mc)<=before)break;
      }
      ok=count(t,j.mc)>=t.goal;
     }
    }finally{j.gather.busy=false;}
   }
  }
  return ok?"Task complete":why;
 }
 static boolean explore(Printer.Job j,Task t){
  j.gather.lookAround(null,false);
  for(int i=0;i<t.goal+8;i++){
   double d=dist(t.origin,j.feet());if(d>=t.goal)return true;
   if(j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=7)return false;
   var f=Planner.flood(j.level,j.feet(),j.feet(),20,null,1,j::breathe);
   BlockPos best=null;double score=Double.MAX_VALUE;
   for(var q:f.prev.keySet()){
    double r=dist(t.origin,q),cost=Math.abs(t.goal-r)+0.01*q.distSqr(j.feet());
    if(r<=d||cost>=score||radius>0&&dist(home,q)>radius||!j.gather.ground(q))continue;
    var path=f.path(q);if(path==null||!path.stream().allMatch(j.gather::routeSafe))continue;
    best=q;score=cost;
   }
   if(best==null||!j.gather.travel(best,f,null))return false;
  }
  return false;
 }
}
