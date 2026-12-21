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
 /** From STAGE on: only made by projects, except STAGE itself. */
 enum Kind { GATHER, MINE, CRAFT, SMELT, FOOD, EXCAVATE, EXPLORE, UPGRADE, BUILD, HOME, DEPOSIT, STAGE, PROJECT, STORE, EQUIP, TRAVEL, STATION, HARVEST, CHECK, SELL, SHOP }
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
  private Task(){}
  Task(Kind k,String id,int n,int p,int r,BlockPos chest){
   kind=k;amount=n;priority=p;reps=r;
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
 /** What the queued builds still need, in order; the water is in it as buckets to carry. fills (may be null) gets the number of times a bucket is emptied. */
 static Map<String,Integer> buildNeeds(Minecraft mc,int[] fills) {
  var total=Supplies.merge(eachBuild(mc).values(),TOOLS);
  String water=BlueprintAccounting.id(Items.WATER_BUCKET);
  int wet=total.getOrDefault(water,0);
  if(wet>0){total.remove(water);total.put(water,Math.min(wet,WATER_BUCKETS));}
  if(fills!=null&&fills.length>0)fills[0]=wet;
  return total;
 }
 /** Every build does its work with the same ones. */
 static final Set<String> TOOLS=Set.of("minecraft:iron_hoe","minecraft:iron_shovel");
 /** The same for each entry of the queue on its own (by the id of its project): what is dug out or built by an entry before it counts as done. Water is in it as the number of fills. */
 static LinkedHashMap<String,Map<String,Integer>> eachBuild(Minecraft mc) {
  var out=new LinkedHashMap<String,Map<String,Integer>>();
  if(mc.level==null)return out;
  var projected=new HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
  for(Task task:List.copyOf(queue)) {
   for(Work work:task.project.works) {
    if(work.over())continue;
    if(work.kind.equals("EXCAVATE")) {
     BlockPos[] c=task.kind==Kind.EXCAVATE?new BlockPos[]{task.a,task.b}:Projects.corners(work.place);
     BlockPos lo=BlockPos.min(c[0],c[1]), hi=BlockPos.max(c[0],c[1]);
     projected.keySet().removeIf(pos -> pos.getX()>=lo.getX() && pos.getX()<=hi.getX()
         && pos.getY()>=lo.getY() && pos.getY()<=hi.getY()
         && pos.getZ()>=lo.getZ() && pos.getZ()<=hi.getZ());
     continue;
    }
    if(!work.kind.equals("BUILD"))continue;
    Placement plan;
    try{plan=task.kind==Kind.BUILD?task.placement():Projects.placement(Projects.spotOf(task.project,work));}
    catch(IllegalArgumentException e){BlueprintMod.LOG.warn("not counted: {}",e.getMessage());continue;}
    if(plan==null)continue;
    var need=out.computeIfAbsent(task.project.id,k->new LinkedHashMap<>());
    var one=new LinkedHashMap<String,Integer>();
    plan.materials(mc.level,pos->{
     var state=projected.get(pos);
     return state==null?mc.level.getBlockState(pos):state;
    }).forEach((item,count)->{if(count>0)one.put(BlueprintAccounting.id(item),count);});
    var both=Supplies.merge(List.of(need,one),TOOLS);
    need.clear();need.putAll(both);
    plan.visible.forEach((pos,state)->{
     if(mc.level.hasChunkAt(pos)&&Placement.buildable(state)!=null)projected.put(pos,state);
    });
   }
  }
  return out;
 }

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
 /** Counts the client's ticks; the time stamp of this part's events. */
 static long clock;
 /** Not worth asking for the next job before this (milliseconds). */
 private static long lookAt;
 /** Set just before a job is stopped for taking too long: that uses up a try, the queue goes on. */
 private static boolean overtime;
 static void add(Task t){int i=0;while(i<queue.size()&&queue.get(i).priority>=t.priority)i++;queue.add(i,t);Projects.changed();}
 /** The Run button. What failed before gets all its tries back. */
 static void go(){
  if(queue.isEmpty())return;
  for(Task t:queue)if(!t.project.plain&&t.project.over()&&!t.project.ok()){t.project.retry();t.origin=null;}
  running=true;lookAt=0;status="Ready";
 }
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
  radius=free=gap=tools=0;depth=-999;recover=true;speed=Feel.Profile.OWN;night=Chooser.Night.SHELTER;
  if(same)Projects.changed();
 }
 static void interrupted(String why){
  if(active==null)return;
  Task t=active;active=null;t.trunk.clear();
  if(overtime){overtime=false;result=why;finish(t);return;}
  var p=Minecraft.getInstance().player;
  boolean died=p!=null&&!p.isAlive();
  waiting=running&&recover&&died;
  if(died){
   if(!t.project.failed(t.work,"died",System.currentTimeMillis())&&t.project.plain){
    waiting=false;why="Died "+t.work.most+" times: "+t.label();
    t.work.state=Work.State.TODO;t.work.tries=0;
   }
   t.project.resume();
  }else t.project.stopped(t.work);
  running=waiting;status=waiting?"Waiting for respawn":why;
  Mind.events.fire(Events.Type.TASK_FAILED,clock,t.label(),"",0);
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
 static int count(Task t,Minecraft mc){
  if(t.kind==Kind.EXPLORE)return (int)dist(mc.player.blockPosition(),t.origin);
  if(t.kind==Kind.HOME)return (int)dist(mc.player.blockPosition(),home);
  if(t.kind==Kind.BUILD)return printer.placed;
  int n=0;
  for(var s:mc.player.getInventory().getNonEquipmentItems())
   if(!s.isEmpty()&&(t.kind==Kind.FOOD?Care.plain(s)&&Care.worth(s,16,0)>0:t.item!=null&&s.is(t.item)))n+=s.getCount();
  return n;
 }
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
  clock++;
  Projects.tick(mc);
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
  if(printer.on()||MarketActions.busy()||mc.gui.screen()!=null||!mc.player.isAlive()||!mc.player.onGround())return;
  waiting=false;
  if(home==null)home=mc.player.blockPosition();
  long at=System.currentTimeMillis();
  if(at<lookAt)return;
  var c=Chooser.choose(Projects.queue(),Projects.world(mc),night);
  if(!c.dead().isEmpty()){
   for(var d:c.dead()){
    d.project().give(d.work(),d.why(),at);
    if(d.project().plain){status=d.why();running=false;d.work().state=Work.State.TODO;d.work().tries=0;}
   }
   tidy();return;
  }
  if(c.work()==null){
   if(c.wake()==0){ended();return;}
   status=c.waits();lookAt=Math.min(c.wake(),at+2000);return;
  }
  begin(mc,c.project(),c.work());
 }
 private static void begin(Minecraft mc,Project p,Work w){
  Task entry=queue.stream().filter(x->x.project==p).findFirst().orElse(null);
  if(entry==null)return;
  Task t;
  try{
   t=p.plain?entry:Task.of(p,w);t.work=w;
   if(p.plain&&t.kind==Kind.BUILD)t.placement();
  }catch(RuntimeException e){
   String why=e.getMessage()==null?e.toString():e.getMessage();
   if(p.plain){status=why;running=false;}else p.give(w,why,System.currentTimeMillis());
   Projects.changed();return;
  }
  if(t.origin==null)t.origin=mc.player.blockPosition();
  boolean back=w.state==Work.State.WAITING;
  if(back)Mind.events.fire(w.kind.equals("SMELT")?Events.Type.FURNACE_DONE:w.kind.equals("HARVEST")?Events.Type.CROP_RIPE:Events.Type.TASK_STARTED,clock,w.what,w.place,1);
  now=start=count(t,mc);since=System.nanoTime();
  if(radius>0&&dist(home,mc.player.blockPosition())>radius){running=false;status="Outside travel radius";return;}
  if(t.goal==0)t.goal=t.kind==Kind.MINE||!p.plain&&!w.total?start+t.amount:t.amount;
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
  Mind.events.fire(Events.Type.TASK_STARTED,clock,t.label(),w.place,t.amount);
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
  Mind.events.fire(ok?Events.Type.TASK_DONE:Events.Type.TASK_FAILED,clock,ok?t.label():t.label()+": "+r,w.place,gain);
  if(p.plain){
   if(!ok){status=r;running=false;w.state=Work.State.TODO;w.phase=0;Projects.saveNow();return;}
   if(--t.reps==0)queue.remove(t);
   else{t.goal=t.counted()&&t.kind!=Kind.EXPLORE?t.goal+t.amount:0;t.origin=null;w.state=Work.State.TODO;w.phase=w.tries=0;}
  }else{
   if(t.kind!=Kind.SMELT)w.gained+=gain; // the furnace keeps its own count
   if(ok)p.done(w,t.note,at);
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
   Mind.events.fire(ok?Events.Type.STAGE_DONE:Events.Type.TASK_FAILED,clock,t.project+(ok?"":": "+t.project.trouble()),"",t.project.works.size());
   status=ok?t.project+" done":t.project+" stopped. "+t.project.trouble();
  }
  if(running&&queue.stream().allMatch(t->t.project.over()))ended();
  Projects.saveNow();
 }
 private static void ended(){
  running=false;
  status=queue.stream().filter(t->t.project.over()&&!t.project.ok()).findFirst().map(t->t.project+" stopped. "+t.project.trouble()).orElse("Queue complete");
 }
 /** The box between the dig points is for the player's own tasks: while it is marked, nothing outside of it is gathered. Projects carry their own places, so it is out of the way as long as one of their jobs runs. */
 private static String alone(Printer.Job j,Task t){
  Projects.holdOnce(j.mc);
  if(t.project.plain)return run(j,t);
  BlockPos a=Gather.a,b=Gather.b;
  Gather.a=Gather.b=null;
  try{return run(j,t);}
  finally{if(!j.dead||j.mc.level==j.level){Gather.a=a;Gather.b=b;}}
 }
 static String run(Printer.Job j,Task t){
  j.shopping=j.caring=false;j.home=j.feet();
  boolean job=!t.project.plain;
  if(!Set.of(Kind.EXCAVATE,Kind.DEPOSIT,Kind.HOME,Kind.STAGE,Kind.STORE,Kind.CHECK).contains(t.kind))Planner.seen=j.sight::knows;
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
    j.survival.active=true;why=j.survival.run();
    ok=why.equals("complete")||why.startsWith("Planted ");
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
   case STAGE,PROJECT,STORE,EQUIP,TRAVEL,STATION,HARVEST,CHECK,SELL,SHOP -> {return Projects.run(j,t);}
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
        default -> j.survival.supply(t.item,n);
       }
       if(count(t,j.mc)<=before)break;
      }
      ok=count(t,j.mc)>=t.goal;
     }
    }finally{j.gather.busy=false;}
   }
  }
  if(ok&&job)Projects.tidy(j,t);
  return ok?DONE:why;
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
