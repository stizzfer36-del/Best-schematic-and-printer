package blueprint.mod;

import blueprint.mod.core.project.*;
import blueprint.mod.core.run.Events;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import static blueprint.mod.BlueprintMod.printer;

/** The queue of this world, saved with its progress. Only the client starts jobs. The parked worker reports its own result.
 *  Every entry is a project: a plain task has one job, a ready-made project has many. core.project decides which job comes next; Projects holds the jobs' own code. */
final class Tasks {
 /** From STAGE on: only made by projects. COMMISSION watches a finished farm, PARTS looks whether each part of a machine moves as designed, FINISH whether a build is really finished, CLEAN takes away what the work left. */
 enum Kind { GATHER, MINE, CRAFT, SMELT, FOOD, EXCAVATE, EXPLORE, UPGRADE, BUILD, HOME, DEPOSIT, STAGE, PROJECT, STORE, EQUIP, TRAVEL, STATION, HARVEST, CHECK, SELL, SHOP, COMMISSION, PARTS, FINISH, CLEAN }
 /** What the player can put into the queue as one task. */
 static final List<Kind> OFFERED=List.of(Kind.GATHER,Kind.MINE,Kind.CRAFT,Kind.SMELT,Kind.FOOD,Kind.EXCAVATE,Kind.EXPLORE,Kind.UPGRADE,Kind.BUILD,Kind.HOME,Kind.DEPOSIT);
 static final String DONE="Task complete",WAITS="Task waits",AGAIN="Task goes on";
 static final Map<Item,Item> raw=Map.of(Items.IRON_INGOT,Items.RAW_IRON,Items.GOLD_INGOT,Items.RAW_GOLD,
  Items.COPPER_INGOT,Items.RAW_COPPER,Items.GLASS,Items.SAND,Items.STONE,Items.COBBLESTONE,
  Items.SMOOTH_STONE,Items.STONE,Items.BAKED_POTATO,Items.POTATO);
 static final class Task {
  Kind kind;
  Item item;
  int amount,priority,reps,goal;
  BlockPos a,b,origin;
  /** The blueprint, read from its file when it is first needed; spot is what the file of the queue keeps of it. */
  Placement plan;
  Spot spot;
  Ore ore;
  final Set<BlockPos> trunk=new HashSet<>();
  /** The jobs of this entry, and the one of them that this task runs. */
  Project project;
  Work work;
  /** Set by the worker: what it waits for, and what the player should know about the result. */
  Wait wait;
  String note="";
  /** The furnace is loaded and left alone, because something else can be done meanwhile. */
  boolean split;
  /** Nanoseconds after which it is stopped; 0: no limit. */
  long limit;
  /** The stack that is put up for sale, and what is asked for it. paid: a purchase was started. */
  int lot;
  double price;
  boolean paid,fetched;
  /** How many of it the character had on when the first of the crafting tasks in a row began; -1: not begun. */
  int wore=-1;
  /** Set by the worker: another try would come to the same. */
  boolean certain;
  /** Set by the worker after a build that is a farm or a machine: the kind of job that tries it out, or null. */
  String more;
  private Task(){}
  Task(Kind k,String id,int n,int p,int r,BlockPos chest){
   kind=k;amount=n;priority=p;reps=r;
   if(!OFFERED.contains(k))throw new IllegalArgumentException("Not a task of its own: "+k);
   if(n<1||n>4096||r<1||r>99)throw new IllegalArgumentException("Amount 1–4096, runs 1–99");
   switch(k){
    case BUILD -> {
     Placement src=BlueprintMod.placement;
     if(src==null||src.visible.isEmpty())throw new IllegalArgumentException("Load and position a blueprint first");
     plan=Projects.copy(src);spot=Projects.spot(src);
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
   project=Projects.single(this);
  }
  /** A ready-made project as one entry of the queue. */
  static Task of(Project p,int priority){
   Task t=new Task();
   t.kind=Kind.PROJECT;t.amount=t.reps=1;t.priority=priority;t.project=p;
   return t;
  }
  /** One job of a project, for as long as it runs. */
  static Task of(Project p,Work w){
   Task t=new Task();
   t.kind=Kind.valueOf(w.kind);t.amount=Math.max(1,w.amount);t.reps=1;t.priority=1;t.project=p;t.work=w;
   switch(t.kind){
    case BUILD -> {t.spot=Projects.spotOf(p,w);t.plan=Projects.placement(t.spot);}
    case EXCAVATE -> {var c=Projects.corners(w.place);t.a=c[0];t.b=c[1];}
    case MINE -> {
     for(Ore o:Ore.values())if(o.name().equalsIgnoreCase(w.what)||BlueprintAccounting.id(o.drop).equals(w.what))t.ore=o;
     if(t.ore==null)throw new IllegalArgumentException("No such ore: "+w.what);
     t.item=t.ore.drop;
    }
    case GATHER,CRAFT,SMELT -> {
     t.item=BlueprintAccounting.item(w.what);
     if(t.item==null||t.item==Items.AIR||t.kind==Kind.SMELT&&!raw.containsKey(t.item))throw new IllegalArgumentException("Cannot make "+w.what);
    }
    case HOME,EXPLORE,UPGRADE,DEPOSIT,PROJECT -> throw new IllegalArgumentException("Not a job of a project: "+w.kind);
    default -> {}
   }
   return t;
  }
  /** As it stood in the file. */
  static Task of(Saved.Entry e){
   Task t=new Task();
   t.kind=Kind.valueOf(e.kind);t.amount=e.amount;t.priority=e.priority;t.reps=e.reps;t.goal=e.goal;t.spot=e.spot;
   t.a=Projects.pos(e.a);t.b=Projects.pos(e.b);t.origin=Projects.pos(e.origin);
   if(!e.ore.isEmpty()){t.ore=Ore.valueOf(e.ore);t.item=t.ore.drop;}
   if(!e.item.isEmpty())t.item=BlueprintAccounting.item(e.item);
   boolean whole=switch(t.kind){
    case PROJECT -> e.project!=null;
    case BUILD -> t.spot!=null&&!t.spot.file.isEmpty();
    case EXCAVATE -> t.a!=null&&t.b!=null;
    case DEPOSIT -> t.a!=null&&t.item!=null&&t.item!=Items.AIR;
    case MINE -> t.ore!=null;
    case FOOD,HOME,EXPLORE -> true;
    default -> OFFERED.contains(t.kind)&&t.item!=null&&t.item!=Items.AIR&&(t.kind!=Kind.SMELT||raw.containsKey(t.item));
   };
   if(!whole)throw new IllegalArgumentException("incomplete "+e.kind);
   t.project=e.project!=null&&!e.project.works.isEmpty()?e.project:Projects.single(t);
   return t;
  }
  Saved.Entry saved(){
   var e=new Saved.Entry();
   e.kind=kind.name();e.amount=amount;e.priority=priority;e.reps=reps;e.goal=goal;e.spot=spot;
   e.item=item==null?"":BlueprintAccounting.id(item);e.ore=ore==null?"":ore.name();
   e.a=Projects.text(a);e.b=Projects.text(b);e.origin=Projects.text(origin);e.project=project;
   return e;
  }
  Placement placement(){
   if(plan==null&&spot!=null)plan=Projects.placement(spot);
   return plan;
  }
  String label(){
   if(anyWood(this))return kind+" Wood (any kind) "+amount+(reps>1?" x"+reps:"");
   if(kind==Kind.PROJECT)return project+" "+project.done()+"/"+project.works.size()+(project.over()&&!project.ok()?" (stopped)":"");
   if(work!=null&&!project.plain)return work.toString();
   String name=item!=null?new ItemStack(item).getHoverName().getString():spot!=null?spot.toString():"";
   return kind+" "+name+(counted()?" "+amount:"")+(a==null?"":" @ "+a.toShortString())+(reps>1?" x"+reps:"");
  }
  boolean counted(){return switch(kind){case GATHER,MINE,CRAFT,SMELT,FOOD,EXPLORE,UPGRADE->true;default->false;};}
 }
 static final List<Task> queue=new ArrayList<>();

 /** Buckets to carry for water: with two it can make and refill its own endless pool. More fills than that go back and forth with the same buckets. */
 static final int WATER_BUCKETS=2;
 /** What the queued builds still need, in order; the water is in it as buckets to carry. fills (may be null) gets the number of times a bucket is emptied. In a job. */
 static Map<String,Integer> buildNeeds(Printer.Job j,int[] fills){return sum(eachBuild(j),fills);}
 /** The same on the game's thread, from the last count (see tick). As long as a large blueprint is not counted yet, everything there is counts as needed, so that nothing of it is sold. */
 static Map<String,Integer> buildNeeds(Minecraft mc,int[] fills) {
  var each=eachBuild(mc);
  if(each!=null)return sum(each,fills);
  if(fills!=null&&fills.length>0)fills[0]=0;
  var all=new LinkedHashMap<String,Integer>();
  for(Item i:BuiltInRegistries.ITEM)all.put(BlueprintAccounting.id(i),1<<20);
  return all;
 }
 private static Map<String,Integer> sum(Map<String,Map<String,Integer>> each,int[] fills){
  var total=Supplies.merge(each.values(),TOOLS);
  String water=BlueprintAccounting.id(Items.WATER_BUCKET);
  int wet=total.getOrDefault(water,0);
  if(wet>0){total.remove(water);total.put(water,Math.min(wet,WATER_BUCKETS));}
  if(fills!=null&&fills.length>0)fills[0]=wet;
  return total;
 }
 /** Every build does its work with the same ones. */
 static final Set<String> TOOLS=Set.of("minecraft:iron_hoe","minecraft:iron_shovel");
 /** So many blocks are counted in one go where it cannot wait. */
 static final int SMALL=8000;
 /** The count of the queued builds, by the id of the project: what is dug out or built by an entry before it counts as done. Water is in it as the number of fills. */
 private static final Tally.Kept counted=new Tally.Kept();
 private static long asked=-9999;
 /** The unfinished builds and digs of the queue, as a text that is another one as soon as there is something else to count. */
 static String builds(){
  StringBuilder b=new StringBuilder();
  for(Task t:queue)for(Work w:t.project.works)if((w.kind.equals("BUILD")||w.kind.equals("EXCAVATE"))&&!w.over())b.append(t.project.id).append('/').append(w.id).append(' ');
  return b.toString();
 }
 /** Null: the file of one of them is still being read. */
 private static List<Tally.Part> parts(){
  List<Tally.Part> l=new ArrayList<>();
  for(Task task:queue)for(Work work:task.project.works){
   if(work.over())continue;
   try{
    if(work.kind.equals("EXCAVATE")){
     BlockPos[] c=task.kind==Kind.EXCAVATE?new BlockPos[]{task.a,task.b}:Projects.corners(work.place);
     l.add(new Tally.Part(task.project.id,null,c[0],c[1]));
    }else if(work.kind.equals("BUILD")){
     Placement plan=task.plan!=null?task.plan:Projects.ready(task.kind==Kind.BUILD?task.spot:Projects.spotOf(task.project,work));
     if(plan==null)return null;
     l.add(new Tally.Part(task.project.id,plan,null,null));
    }
   }catch(IllegalArgumentException e){BlueprintMod.LOG.warn("not counted: {}",e.getMessage());}
  }
  return l;
 }
 /** In a job, which waits for it. Good for ten seconds. */
 static LinkedHashMap<String,Map<String,Integer>> eachBuild(Printer.Job j){
  String what=builds();
  var had=counted.get(what);
  if(had!=null&&counted.age()<200)return had;
  Tally t;int again=0;
  do{
   List<Tally.Part> parts;
   while((parts=parts())==null)j.tick();
   t=new Tally(j.level,parts);
   while(!t.step(j.pr().slice))j.half();
  }while(t.broken()&&++again<3); // moved while it was counted: once more
  if(!t.broken())counted.put(what,t.result());
  return t.result();
 }
 /** On the game's thread: as counted last, or null while a large one is not counted yet. */
 static LinkedHashMap<String,Map<String,Integer>> eachBuild(Minecraft mc){
  asked=Mind.now();
  String what=builds();
  if(what.isEmpty()||mc.level==null)return new LinkedHashMap<>();
  var had=counted.get(what);
  if(had!=null)return had;
  var parts=parts();
  if(parts==null||parts.stream().mapToInt(p->p.plan()==null?0:p.plan().visible.size()).sum()>SMALL)return null;
  var t=new Tally(mc.level,parts);
  while(!t.step(1_000_000_000L)){}
  counted.put(what,t.result());
  return t.result();
 }
 /** Every tick a slice, so that the answer is there when somebody asks. */
 private static void count(Minecraft mc){
  if(mc.level==null||mc.player==null||queue.isEmpty()){if(queue.isEmpty())counted.forget();return;}
  if(Mind.now()%10==0||countFor.isEmpty())countFor=builds();
  if(!countFor.isEmpty())counted.work(countFor,Mind.now()-asked<1200?1200:Long.MAX_VALUE,()->{var p=parts();return p==null?null:new Tally(mc.level,p);},printer.on()?1_000_000:3_000_000);
 }
 private static String countFor="";

 // ---- for the menus: an open screen stops the Printer, so what a button starts waits until it is gone ----
 private static Runnable soon;
 private static long soonAt;
 static void soon(Runnable r){soon=r;soonAt=Mind.now();}

 static Task active;
 static boolean running,waiting,recover=true;
 static BlockPos home;
 static int radius,free,depth=-999,gap,tools;
 static Feel.Profile speed=Feel.Profile.OWN;
 static String status="Ready",result;
 static int start,now,total;
 static long since;
 /** What the night does to jobs in the open. */
 static Chooser.Night night=Chooser.Night.SHELTER;
 /** Projects try out a farm or a machine when it is built. */
 static boolean tryOut=true;
 /** Between two tasks it looks whether the stock runs low, and gets what is missing. keep: what the player marked, by item id, and how many should always be there. */
 static boolean restock;
 static final Map<String,Integer> keep=new LinkedHashMap<>();
 /** The tables and furnaces it set up itself are taken along when a build is finished. Off: they stay for the next time. */
 static boolean takeStations;
 /** What the last try or comparison of a finished project said, for when it is off the queue. */
 private static String said="";
 /** Not worth asking for the next job before this (milliseconds). */
 private static long lookAt;
 /** Set just before a job is stopped for taking too long: that uses up a try, the queue goes on. */
 private static boolean overtime;
 static void add(Task t){int i=0;while(i<queue.size()&&queue.get(i).priority>=t.priority)i++;queue.add(i,t);Projects.changed();}
 /** The Run button. What failed before gets all its tries back. */
 static void go(){
  if(queue.isEmpty())return;
  for(Task t:queue)if(!t.project.plain&&t.project.over()&&!t.project.ok()){t.project.retry();t.origin=null;}
  for(Task t:queue)if(t.project.plain)for(Work w:t.project.works)if(w.state==Work.State.FAILED){w.state=Work.State.TODO;w.tries=0;}
  running=true;lookAt=0;status="Ready";said="";
 }
 /** The top planner has put the next project into the queue: it goes on, and what stopped before stays as it is. */
 static void more(){if(!queue.isEmpty()){running=true;lookAt=0;status="Ready";}}
 static void pause(){
  running=waiting=false;
  Task was=active;
  if(was!=null){MarketActions.cancel("Queue paused");printer.stop("Queue paused");was.project.stopped(was.work);}
  active=null;status="Paused";Projects.saveNow();
 }
 /** Another world: this queue stays in its file, the next one is read when the player is there. In the same world: everything is forgotten. */
 static void reset(){
  if(active!=null||running)pause();
  boolean same=Projects.same();
  if(!same)Projects.leave();
  queue.clear();home=null;status="Ready";
  radius=free=gap=tools=0;depth=-999;recover=tryOut=true;takeStations=false;restock=false;keep.clear();speed=Feel.Profile.OWN;night=Chooser.Night.SHELTER;said="";counted.forget();soon=null;
  if(same)Projects.changed();
 }
 static void interrupted(String why){
  if(active==null)return;
  Task t=active;active=null;t.trunk.clear();
  if(overtime){overtime=false;result=why;finish(t);return;}
  var p=Minecraft.getInstance().player;
  boolean died=p!=null&&!p.isAlive();
  if(!t.project.plain)t.work.cut(now-start,died);
  waiting=running&&recover&&died;
  if(died){
   if(!t.project.died(t.work,System.currentTimeMillis())&&t.project.plain){
    waiting=false;why="Died "+t.work.most+" times: "+t.label();
    t.work.state=Work.State.TODO;t.work.tries=0;
   }
  }else t.project.stopped(t.work);
  running=waiting;status=waiting?"Waiting for respawn":why;
  Mind.events.fire(Events.Type.TASK_FAILED,Mind.now(),t.label(),"",0);
  Projects.saveNow();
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
 /** The player's own "gather logs": wood is wood. What a project gathers for a blueprint stays the kind that the blueprint shows. */
 static boolean anyWood(Task t){return t.kind==Kind.GATHER&&t.item!=null&&(t.project==null||t.project.plain)&&new ItemStack(t.item).is(net.minecraft.tags.ItemTags.LOGS);}
 static int count(Task t,Minecraft mc){
  if(t.kind==Kind.EXPLORE)return (int)dist(mc.player.blockPosition(),t.origin);
  if(t.kind==Kind.HOME)return (int)dist(mc.player.blockPosition(),home);
  if(t.kind==Kind.BUILD)return printer.placed;
  int n=0;
  for(var s:mc.player.getInventory().getNonEquipmentItems())
   if(!s.isEmpty()&&(t.kind==Kind.FOOD?Care.plain(s)&&Care.worth(s,16,0)>0:t.item!=null&&(s.is(t.item)||anyWood(t)&&s.is(net.minecraft.tags.ItemTags.LOGS))))n+=s.getCount();
  if(t.kind==Kind.CRAFT&&t.item!=null)n+=Math.max(0,worn(t.item,mc)-Math.max(0,t.wore)); // put on as soon as it was made
  return n;
 }
 /** How many of it the character has on. */
 static int worn(Item it,Minecraft mc){int n=0;for(var s:net.minecraft.world.entity.EquipmentSlot.values())if(s.isArmor()&&mc.player.getItemBySlot(s).is(it))n++;return n;}
 static String hud(){
  if(active==null)return status;
  int gain=now-start;
  if(active.kind==Kind.HOME)return "Home • "+now+" blocks away";
  return queue.size()+" left | "+(active.project.plain?active.kind.toString():active.label())+(total>0?" "+now+"/"+total:"")+
   (gain>0&&total>now?" ~"+(long)Math.ceil((System.nanoTime()-since)/1e9*(total-now)/gain)+"s":"");
 }
 /** For the panel: the project and how far it is, the step, and what the others wait for. */
 static List<String> hudLines(){
  List<String> l=new ArrayList<>();
  Project p=active!=null?active.project:queue.stream().map(t->t.project).filter(x->!x.over()).findFirst().orElse(null);
  if(p!=null&&!p.plain){
   double left=p.left();
   l.add(p+": step "+Math.min(p.works.size(),p.done()+1)+" of "+p.works.size()+(left>90?", about "+Wait.span(left)+" of work":""));
  }
  l.add(hud());
  if(active!=null)for(Task t:queue)for(Work w:t.project.works)
   if(w.state==Work.State.WAITING&&w.wait!=null&&l.size()<4)l.add(w+": "+Wait.span(Math.max(0,(w.wait.until-System.currentTimeMillis())/1000.0))+" more");
  return l;
 }
 static void tick(Minecraft mc){
  Projects.tick(mc);
  Journal.tick(mc);
  Directing.tick(mc);
  count(mc);
  if(soon!=null&&(mc.gui.screen()==null||Mind.now()-soonAt>40)){Runnable r=soon;soon=null;if(mc.gui.screen()==null&&mc.player!=null&&!BlueprintMod.busy())r.run();}
  if(!running||mc.player==null)return;
  if(active!=null){
   if(printer.on()||MarketActions.busy()){
    if(printer.on()&&radius>0&&dist(home,mc.player.blockPosition())>radius){printer.stop("Travel limit reached");return;}
    if(printer.on()&&active.limit>0&&System.nanoTime()-since>active.limit){overtime=true;printer.stop("took more than "+Wait.span(active.limit/1e9));return;}
    now=count(active,mc);return;
   }
   Task t=active;active=null;
   finish(t);return;
  }
  if(queue.isEmpty()){running=false;return;}
  if(printer.on()||MarketActions.busy()||mc.gui.screen()!=null||!mc.player.isAlive()||!mc.player.onGround()&&!mc.player.isInWater())return;
  if(LostGear.before(mc))return;
  waiting=false;
  if(home==null)home=mc.player.blockPosition();
  long at=System.currentTimeMillis();
  if(at<lookAt)return;
  Restock.look(mc,at);
  var c=Chooser.choose(Projects.queue(),Projects.world(mc),night);
  if(!c.dead().isEmpty()){
   for(var d:c.dead()){
    d.project().give(d.work(),d.why(),at);
   }
   tidy();return;
  }
  if(c.work()==null){
   if(c.wake()==0){tidy();return;} // all are over: the last one by a death, and nobody took it off yet
   status=c.waits();lookAt=Math.min(c.wake(),at+2000);return;
  }
  begin(mc,c.project(),c.work());
 }
 private static void begin(Minecraft mc,Project p,Work w){
  Task entry=queue.stream().filter(x->x.project==p).findFirst().orElse(null);
  if(entry==null)return;
  Task t;
  try{
   if(w.kind.equals("BUILD")&&(!p.plain||entry.plan==null)&&Projects.ready(p.plain?entry.spot:Projects.spotOf(p,w))==null){
    status="Reading the blueprint for "+w;lookAt=System.currentTimeMillis()+250;return; // a large file takes a moment, beside the game
   }
   t=p.plain?entry:Task.of(p,w);t.work=w;
   if(p.plain&&t.kind==Kind.BUILD)t.placement();
  }catch(RuntimeException e){
   String why=e.getMessage()==null?e.toString():e.getMessage();
   p.give(w,why,System.currentTimeMillis());
   Projects.changed();return;
  }
  if(t.origin==null)t.origin=mc.player.blockPosition();
  boolean back=w.state==Work.State.WAITING;
  if(back&&w.kind.equals("SMELT")&&w.phase==1)Mind.events.fire(Events.Type.FURNACE_DONE,Mind.now(),w.what,w.place,1); // ripe crops and the start are told elsewhere
  if(t.kind==Kind.CRAFT)for(Task x:together(t))if(x.wore<0)x.wore=worn(x.item,mc);
  now=start=t.kind==Kind.BUILD?0:count(t,mc);since=System.nanoTime();
  if(radius>0&&dist(home,mc.player.blockPosition())>radius){running=false;status="Outside travel radius";return;}
  if(t.goal==0)t.goal=t.kind==Kind.MINE||!p.plain&&!w.total?start+(p.plain||t.kind==Kind.SMELT?t.amount:w.rest()):t.amount;
  total=t.kind==Kind.BUILD?t.plan.visible.size():t.counted()?t.goal:0;
  t.split=t.kind==Kind.SMELT&&Chooser.meanwhile(Projects.queue(),p,w,Projects.world(mc),night);
  t.limit=Projects.limit(t);t.wait=null;t.note="";
  p.begin(w,System.currentTimeMillis());
  active=t;result=null;status="Running";
  Projects.changed();
  boolean trade=t.kind==Kind.SELL||t.kind==Kind.SHOP;
  String no=trade?Projects.trade(mc,t):null;
  if(trade&&no!=null){active=null;result=no;finish(t);return;}
  if(!trade&&!printer.errand(t.plan,j->alone(j,t))){active=null;running=false;status=printer.status;p.stopped(w);return;}
  if(!trade)Journal.started(t.label(),null); // it is in the queue already: this only says where it was
  Mind.events.fire(Events.Type.TASK_STARTED,Mind.now(),t.label(),w.place,t.amount);
 }
 /** The job is over, or its first part is: books the result and leaves the rest to the next tick. */
 private static void finish(Task t){
  Project p=t.project;Work w=t.work;
  long at=System.currentTimeMillis();
  if(t.kind==Kind.SELL||t.kind==Kind.SHOP){if(result==null||!result.startsWith("! "))result=Projects.traded(t);}
  String r=result==null?"Interrupted":result;
  if(r.startsWith("! "))r=r.substring(2);
  double seconds=(System.nanoTime()-since)/1e9;
  int gain=Math.max(0,now-start);
  lookAt=0;status="Next task";
  if(WAITS.equals(r)&&t.wait!=null){p.waits(w,t.wait,at);Projects.changed();return;}
  if(AGAIN.equals(r)){if(w.state==Work.State.RUNNING)w.state=Work.State.TODO;Projects.changed();return;}
  boolean ok=DONE.equals(r);
  Mind.meter.add("task."+t.kind.name().toLowerCase(Locale.ROOT),Projects.about(t),ok,t.counted()?gain:ok?1:0,seconds,0,at);
  Mind.events.fire(ok?Events.Type.TASK_DONE:Events.Type.TASK_FAILED,Mind.now(),ok?t.label():t.label()+": "+r,w.place,gain);
  if(p.plain){
   if(!ok){p.give(w,r,at);w.phase=0;} // it stays on the queue with its reason, and the queue goes on without it
   else if(--t.reps==0)queue.remove(t);
   else{t.goal=t.counted()&&t.kind!=Kind.EXPLORE?t.goal+t.amount:0;t.origin=null;w.state=Work.State.TODO;w.phase=w.tries=0;}
  }else{
   if(t.kind!=Kind.SMELT)w.gained+=gain; // the furnace keeps its own count
   if(ok){p.done(w,t.note,at);if(t.more!=null&&w.from.isEmpty())Templates.tryOut(p,w,t.more);if(t.kind==Kind.BUILD)Finish.plan(p,w);}
   else if(t.certain)p.give(w,r,at);
   else if(t.kind==Kind.BUILD&&p.load(w,gain,t.plan.visible.size()))BlueprintMod.LOG.info("{}: {} blocks set, on with the next load ({})",w,gain,r);
   else if(p.failed(w,r,at)){
    if(t.kind==Kind.BUILD)p.again(w,"STAGE"); // most often something ran short
    else p.waits(w,Wait.time(at+15_000L*w.tries,"another try ("+r+")"),at); // health, daylight or a passer-by may be different then
   }
  }
  tidy();
 }
 /** Takes finished projects off the queue. One that failed stays on it with its reason, and the queue goes on without it. */
 private static void tidy(){
  for(Task t:List.copyOf(queue)){
   if(t.project.plain||!t.project.over())continue;
   boolean ok=t.project.ok();
   if(ok)queue.remove(t);
   else if(t.origin!=null)continue; // told already
   t.origin=BlockPos.ZERO;
   Restock.over(t.project);
   Mind.events.fire(ok?Events.Type.STAGE_DONE:Events.Type.TASK_FAILED,Mind.now(),t.project+(ok?"":": "+t.project.trouble()),"",t.project.works.size());
   if(ok&&!t.project.found().isEmpty()){said=t.project.found();BlueprintMod.LOG.info("{}: {}",t.project,said);}
   status=ok?t.project+" done"+(t.project.found().isEmpty()?"":". "+t.project.found()):t.project+" stopped. "+t.project.trouble();
  }
  if(running&&queue.stream().allMatch(t->t.project.over()))ended();
  Projects.saveNow();
 }
 private static void ended(){
  running=false;
  if(soon==null&&queue.stream().allMatch(t->t.project.ok()))soon(Sorting::idle);
  status=queue.stream().filter(t->t.project.over()&&!t.project.ok()).findFirst().map(t->t.project+" stopped. "+t.project.trouble()).orElse("Queue complete"+(said.isEmpty()?"":". "+said));
 }
 /** The box between the dig points is for the player's own tasks: while it is marked, nothing outside of it is gathered. Projects carry their own places, so it is out of the way as long as one of their jobs runs. */
 private static String alone(Printer.Job j,Task t){ // the player's own gathering is free of it too: it takes what is nearest, wherever that is
  Projects.holdOnce(j);
  if(t.project.plain&&!FREE.contains(t.kind))return run(j,t);
  BlockPos a=Gather.a,b=Gather.b;
  Gather.a=Gather.b=null;
  try{return run(j,t);}
  finally{if(!j.dead||j.mc.level==j.level){Gather.a=a;Gather.b=b;}}
 }
 private static final Set<Kind> FREE=Set.of(Kind.GATHER,Kind.FOOD,Kind.CRAFT,Kind.UPGRADE);
 static String run(Printer.Job j,Task t){
  boolean job=!t.project.plain;
  j.shopping=j.caring=false;
  if(!job&&radius==0&&!Set.of(Kind.BUILD,Kind.EXCAVATE,Kind.HOME,Kind.DEPOSIT).contains(t.kind))j.gather.ashore();
  j.home=j.feet();
  if(!job&&radius==0&&t.kind!=Kind.HOME&&t.kind!=Kind.DEPOSIT)j.survival.tendIfDue(); // the field may lie outside a travel limit, and a full bag is emptied first
  if(!Set.of(Kind.EXCAVATE,Kind.DEPOSIT,Kind.HOME,Kind.STAGE,Kind.STORE,Kind.CHECK,Kind.COMMISSION,Kind.PARTS,Kind.FINISH,Kind.CLEAN).contains(t.kind))Planner.seen=j.sight::knows;
  if(job){
   String no=Projects.prepare(j,t);
   if(no!=null)return no;
  }
  if(t.kind==Kind.SMELT){
   String r=Projects.smelt(j,t);
   if(DONE.equals(r)&&job)Projects.tidy(j,t);
   return r;
  }
  String why="Could not finish "+t.label();
  boolean ok=false;
  switch(t.kind){
   case HOME -> ok=j.reach(home);
   case DEPOSIT -> ok=j.supply.deposit(t.a,t.item);
   case BUILD -> {
    j.survival.active=true;
    if(job){j.repair=t.work.repair;j.extras=t.work.extras;}
    why=j.survival.run();
    ok=why.startsWith("complete")||why.startsWith("Planted "); // "complete except": what is left out on purpose never gets built, however often it tries
    if(job)Projects.built(j,t,ok,why);
   }
   case EXCAVATE -> {
    var x=new Excavate(j);why=x.box(t.a,t.b);
    ok=x.cleared()||job&&Projects.dugOut(j,x,why);
    if(job)t.note=why;
   }
   case MINE -> {
    int missing=t.goal-j.count(t.item);
    if(missing>0)why=j.miner.runFor(t.ore,missing);
    ok=j.count(t.item)>=t.goal;
   }
   case STAGE,PROJECT,STORE,EQUIP,TRAVEL,STATION,HARVEST,CHECK,SELL,SHOP,COMMISSION,PARTS,FINISH,CLEAN -> {return Projects.run(j,t);}
   default -> {
    j.survival.active=true;j.gather.busy=true;
    try{
     if(t.kind==Kind.EXPLORE)ok=explore(j,t);
     else{
      boolean free=t.project.plain&&radius==0&&FREE.contains(t.kind);int dry=0;j.gather.free=free;
      if(free&&t.kind==Kind.GATHER&&(Gather.stone.contains(t.item)||Ore.of(t.item)!=null))j.survival.tools(); // rock needs a pickaxe
      for(int i=0;i<256;i++){
       int before=count(t,j.mc);if(before>=t.goal)break;
       int n=Math.min(t.goal,before+64);
       switch(t.kind){
        case FOOD -> {if(!j.survival.huntFood(true)&&!(j.gather.toHerd()&&j.survival.huntFood(true)))j.survival.supply(Items.BREAD,j.count(Items.BREAD)+Math.min(8,t.goal-before));}
        case GATHER -> {
         if(anyWood(t)){j.survival.trees.addAll(t.trunk);j.gather.wood(n);t.trunk.addAll(j.survival.trees);break;}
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
         if(new ItemStack(t.item).is(net.minecraft.tags.ItemTags.PLANKS)&&!BlueprintAccounting.id(t.item).equals("minecraft:bamboo_planks"))j.gather.obtain(t.item,n,0);
         else{
          if(i==0)atOnce(j,t);
          if(count(t,j.mc)<n)j.survival.supply(t.item,n);
         }
        }
        case UPGRADE -> {
         if(before==0&&(t.item==Items.DIAMOND_PICKAXE||t.item==Items.DIAMOND_AXE||t.item==Items.DIAMOND_SWORD))j.survival.run();
         if(j.count(t.item)<n)j.survival.supply(t.item,n);
        }
        default -> j.survival.supply(t.item,n);
       }
       if(count(t,j.mc)>before)dry=0;
       else if(!free||++dry>3)break;
       else{j.say("not here","on to other ground ("+dry+" of 3)");j.gather.shelter();j.survival.explore(anyWood(t));j.home=j.feet();j.gather.fresh();} // and from there again
      }
      ok=count(t,j.mc)>=t.goal;
     }
    }finally{j.gather.busy=false;}
   }
  }
  if(ok&&job)Projects.tidy(j,t);
  return ok?DONE:why;
 }
 /** This task and the player's own crafting tasks right behind it in the queue. */
 private static List<Task> together(Task t){
  List<Task> l=new ArrayList<>(List.of(t));
  if(!t.project.plain||t.reps!=1)return l;
  for(int i=queue.indexOf(t)+1;i>0&&i<queue.size();i++){
   Task x=queue.get(i);
   if(x.kind!=Kind.CRAFT||!x.project.plain||x.reps!=1||x.priority!=t.priority||l.stream().anyMatch(y->y.item==x.item))break;
   l.add(x);
  }
  return l;
 }
 /** Several things in a row, and all that they take is in the bag: smelted and made in one go, not each with a wait of its own at the furnace. */
 private static void atOnce(Printer.Job j,Task t){
  Map<Item,Integer> goal=new LinkedHashMap<>();Map<String,Integer> ids=new LinkedHashMap<>();
  for(Task x:together(t)){int n=Math.min(64,x.amount)-worn(x.item,j.mc)+Math.max(0,x.wore);if(j.count(x.item)<n){goal.put(x.item,n);ids.put(BlueprintAccounting.id(x.item),n);}}
  if(goal.size()<2)return;
  var p=j.survival.plan(ids);
  if(!p.raw().isEmpty()){j.say("craft plan","one after the other: "+p.raw()+" is missing for all of them");return;}
  j.say("craft plan",goal.size()+" things in one go");
  j.survival.make(goal);
 }
 static boolean explore(Printer.Job j,Task t){
  j.gather.lookAround(null,false);
  for(int i=0;i<t.goal+8;i++){
   double d=dist(t.origin,j.feet());if(d>=t.goal)return true;
   if(j.mc.player.getFoodData().getFoodLevel()<=7&&(!j.survival.foods().isEmpty()||j.survival.huntFood(true)))j.eat();
   if(j.mc.player.getHealth()<=8)j.until(()->j.mc.player.getHealth()>8,400);
   if(j.mc.player.getHealth()<=8)return false;
   var f=Planner.flood(j.level,j.feet(),j.feet(),20,null,1,j::breathe);
   BlockPos best=null;double score=Double.MAX_VALUE;
   for(var q:f.prev.keySet()){
    double r=dist(t.origin,q),cost=Math.abs(t.goal-r)+0.01*q.distSqr(j.feet());
    if(r<=d||cost>=score||radius>0&&dist(home,q)>radius||!j.gather.ground(q))continue;
    var path=f.path(q);if(path==null||!path.stream().allMatch(j.gather::routeSafe))continue;
    best=q;score=cost;
   }
   if((best==null||!j.gather.travel(best,f,null))&&(radius>0||!j.gather.onward(t.origin)))return false;
  }
  return false;
 }
}
