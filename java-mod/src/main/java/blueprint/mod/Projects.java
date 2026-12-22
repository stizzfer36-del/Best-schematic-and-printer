package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.machine.*;
import blueprint.mod.core.market.Capital;
import blueprint.mod.core.market.Ledger;
import blueprint.mod.core.market.Listings;
import blueprint.mod.core.plan.Restore;
import blueprint.mod.core.plan.Salvage;
import blueprint.mod.core.project.*;
import blueprint.mod.shop.Shopper;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.tags.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import static blueprint.mod.BlueprintMod.printer;
import static blueprint.mod.Tasks.*;

/**
 * The game side of core.project: what the queue's projects need to know of the world, the jobs that only projects have, the ready-made projects, and the
 * file of the queue. Methods with a Printer.Job run on the job's thread, all others on the client's.
 */
final class Projects {
 private Projects(){}

 // ---- the file: one queue for each world and dimension ----
 private static Path file;
 private static Object level;
 private static boolean dirty;
 private static long wrote;
 private static int number;
 static void changed(){
  dirty=true;
  Set<String> ids=new HashSet<>();
  for(Task t:queue)ids.add(owner(t.project));
  for(String s:Mind.reserve.all().keySet())if(s.startsWith(OWNER)&&!ids.contains(s))Mind.reserve.drop(s);
 }
 /** Every client tick. */
 static void tick(Minecraft mc){
  if(mc.level==null||mc.player==null||BlueprintMod.permission.here()==null||Mind.here==null)return;
  if(level!=mc.level){level=mc.level;load(mc);}
  if(dirty&&System.currentTimeMillis()-wrote>2000)saveNow();
 }
 /** The queue at hand belongs to the world the player is in. */
 static boolean same(){return level!=null&&level==Minecraft.getInstance().level;}
 /** The world is left: what is not in the file yet goes there. */
 static void leave(){if(dirty)saveNow();file=null;level=null;dirty=false;placements.clear();loading.clear();held="";balance=Double.NaN;read=0;}
 static void saveNow(){
  dirty=false;wrote=System.currentTimeMillis();
  if(file==null)return;
  Saved s=new Saved();
  for(Task t:queue)s.queue.add(t.saved());
  s.home=text(home);s.radius=radius;s.free=free;s.depth=depth;s.gap=gap;s.tools=tools;s.speed=speed.name();s.night=night.name();s.tryOut=tryOut;s.takeStations=takeStations;s.restock=restock;s.keep.putAll(keep);
  try{s.write(file);}
  catch(java.io.IOException e){BlueprintMod.LOG.warn("task queue not saved: {}",e.getMessage());}
 }
 /** The queue comes back as it stood, but does nothing before Run is pressed. */
 private static void load(Minecraft mc){
  String dim=mc.level.dimension().identifier().toString().replaceAll("[^A-Za-z0-9._-]","_");
  file=Mind.here.resolve("queue-"+dim+".json");
  Saved s=Saved.read(file);
  int lost=s.lost;
  queue.clear();
  for(var e:s.queue)
   try{queue.add(Task.of(e));}
   catch(RuntimeException x){lost++;BlueprintMod.LOG.warn("task left out: {}",x.getMessage());}
  home=pos(s.home);radius=Math.max(0,s.radius);free=Math.clamp(s.free,0,35);depth=s.depth;gap=Math.max(0,s.gap);tools=Math.clamp(s.tools,0,4);tryOut=s.tryOut;takeStations=s.takeStations;
  restock=s.restock;keep.clear();keep.putAll(s.keep);
  try{if(!s.speed.isEmpty())speed=Feel.Profile.valueOf(s.speed);if(!s.night.isEmpty())night=Chooser.Night.valueOf(s.night);}
  catch(IllegalArgumentException e){BlueprintMod.LOG.warn("task queue: {}",e.getMessage());}
  String cut=Journal.cutOff(mc);
  if(!queue.isEmpty())status="Queue from last time. Press Run to go on"+(cut==null?"":". It was at "+cut)+(lost>0?" ("+lost+" could not be read)":"");
 }

 // ---- small conversions ----
 static String text(BlockPos p){return p==null?"":cell(p).toString();}
 static Cell cell(BlockPos p){return new Cell(p.getX(),p.getY(),p.getZ());}
 static BlockPos pos(String s){
  if(s==null||s.isBlank())return null;
  try{Cell c=Cell.of(s);return new BlockPos(c.x(),c.y(),c.z());}
  catch(RuntimeException e){return null;}
 }
 static BlockPos[] corners(String place){
  String[] s=place.split("/");BlockPos a=pos(s[0]),b=pos(s[s.length-1]);
  if(a==null||b==null)throw new IllegalArgumentException("No such place: "+place);
  return new BlockPos[]{a,b};
 }
 static String area(BlockPos a,BlockPos b){return text(BlockPos.min(a,b))+"/"+text(BlockPos.max(a,b));}
 static String id(){return "p"+Long.toString(System.currentTimeMillis(),36)+"-"+number++;}
 static String about(Task t){return t.item!=null?BlueprintAccounting.id(t.item):t.spot!=null?t.spot.name:"";}

 // ---- blueprints ----
 private static final Map<String,Placement> placements=new HashMap<>();
 static Placement copy(Placement src){
  var p=new Placement(src.bp,src.file,src.origin);
  p.rotation=src.rotation;p.mirror=src.mirror;p.layer=src.layer;p.layers=src.layers;
  p.partA=src.partA;p.partB=src.partB;p.hidden.addAll(src.hidden);p.update();
  return p;
 }
 static Spot spot(Placement p){
  Spot s=new Spot();
  Path dir=BlueprintMod.dir.toAbsolutePath().normalize(),f=p.file==null?null:p.file.toAbsolutePath().normalize();
  s.file=f==null?"":f.startsWith(dir)?dir.relativize(f).toString():f.toString();
  s.name=p.bp.name;s.origin=text(p.origin);s.rotation=p.rotation.name();s.mirror=p.mirror.name();
  s.layers=p.layers.name();s.layer=p.layer;s.partA=text(p.partA);s.partB=text(p.partB);s.hidden.addAll(p.hidden);
  return s;
 }
 static Spot spotOf(Project p,Work w){
  var l=Templates.spots(w);
  if(l.isEmpty()||l.getFirst()>=p.spots.size())throw new IllegalArgumentException("No blueprint for "+w);
  return p.spots.get(l.getFirst());
 }
 private static final Map<String,CompletableFuture<Placement>> loading=new HashMap<>();
 /** Read from its file once a session, beside the game: a large one takes a while. Null: not yet, ask again. */
 static Placement ready(Spot s){
  Placement had=placements.get(s.key());
  if(had!=null)return had;
  var f=loading.computeIfAbsent(s.key(),k->CompletableFuture.supplyAsync(()->read(s)));
  if(!f.isDone())return null;
  loading.remove(s.key()); // when it went wrong the next one to ask tries again: the file may be back
  try{placements.put(s.key(),f.join());return placements.get(s.key());}
  catch(CompletionException e){throw e.getCause() instanceof IllegalArgumentException x?x:new IllegalArgumentException("The blueprint file "+s.file+" cannot be read: "+e.getCause());}
 }
 /** The same in a job, which waits for it. */
 static Placement placement(Printer.Job j,Spot s){
  for(Placement p;;j.tick())if((p=ready(s))!=null)return p;
 }
 /** At once, for the menus. */
 static Placement placement(Spot s){
  Placement had=placements.get(s.key());
  if(had==null)placements.put(s.key(),had=read(s));
  return had;
 }
 private static Placement read(Spot s){
  Path f=BlueprintMod.dir.resolve(s.file).normalize();
  if(s.file.isEmpty()||!Files.exists(f))throw new IllegalArgumentException("The blueprint file "+s.file+" is gone");
  BlockPos o=pos(s.origin);
  if(o==null)throw new IllegalArgumentException("No place for "+s);
  try{
   var p=new Placement(Formats.read(f),f,o);
   p.rotation=Rotation.valueOf(s.rotation);p.mirror=Mirror.valueOf(s.mirror);p.layers=Placement.Layers.valueOf(s.layers);p.layer=s.layer;
   p.partA=pos(s.partA);p.partB=pos(s.partB);p.hidden.addAll(s.hidden);p.update();
   return p;
  }catch(Exception e){throw new IllegalArgumentException("The blueprint file "+s.file+" cannot be read: "+e.getMessage());}
 }

 // ---- the queue as projects ----
 static List<Project> queue(){return Tasks.queue.stream().map(t->t.project).toList();}
 /** A task of the player's own: one job, with what it uses and gives as far as that tells whether another job may go ahead of it. */
 static Project single(Task t){
  Work w=new Work("job",t.kind.name(),t.item==null?"":BlueprintAccounting.id(t.item),t.amount);
  w.exposed=Set.of(Kind.GATHER,Kind.FOOD,Kind.EXCAVATE,Kind.EXPLORE,Kind.BUILD).contains(t.kind);
  if(t.item!=null)w.gives(w.what,t.amount);
  if(t.kind==Kind.SMELT)w.needs.put(BlueprintAccounting.id(raw.get(t.item)),t.amount);
  if(t.kind==Kind.CRAFT||t.kind==Kind.UPGRADE)parts(t.item,w.needs,0);
  if(t.kind==Kind.FOOD)w.needs.put("minecraft:wheat",1);
  Project p=Project.single(id(),w);
  p.name=t.label();
  return p;
 }
 /** Everything that may go into it, down to what is dug. */
 private static void parts(Item it,Map<String,Integer> into,int deep){
  var r=Recipes.book.get(it);
  if(r==null||deep>6)return;
  for(var e:r.ingredients().entrySet())if(into.putIfAbsent(BlueprintAccounting.id(e.getKey()),e.getValue())==null){
   Item from=raw.get(e.getKey());
   if(from!=null)into.putIfAbsent(BlueprintAccounting.id(from),1);
   parts(e.getKey(),into,deep+1);
  }
 }
 /** A job that takes far longer than it should is stopped. Builds and digs may take hours, and the player's own tasks run as they always did. */
 static long limit(Task t){
  if(t.project.plain||t.kind==Kind.BUILD||t.kind==Kind.EXCAVATE)return 0;
  return (long)(t.work.longest()*1e9);
 }
 private static double balance=Double.NaN;
 static World world(Minecraft mc){
  Map<String,Integer> all=all(mc);
  return new World(){
   @Override public long at(){return System.currentTimeMillis();}
   @Override public boolean dark(){return mc.level.isDarkOutside();}
   @Override public Cell feet(){return cell(mc.player.blockPosition());}
   @Override public int stock(Project p,String item){return may(p,item,all.getOrDefault(item,0));}
   @Override public Boolean ripe(String area){return Projects.ripe(mc,area);}
   @Override public double balance(){return balance;}
  };
 }
 /** Half of the crops in the area. Null when part of it is too far away to see. */
 private static Boolean ripe(Minecraft mc,String area){
  BlockPos[] c=corners(area);int all=0,ripe=0;
  for(BlockPos p:BlockPos.betweenClosed(c[0],c[1])){
   if(!mc.level.hasChunkAt(p))return null;
   BlockState s=mc.level.getBlockState(p);
   if(!(s.getBlock() instanceof CropBlock crop))continue;
   all++;if(crop.isMaxAge(s))ripe++;
  }
  return 2*ripe>=all;
 }

 // ---- stock: the bag, what the marked chests held when they were last open (Supply.book, kept with the world), and who holds what of it ----
 private static final String OWNER="build:";
 private static long read;
 static String owner(Project p){return OWNER+p.id;}
 /** Owner of what is ordered for the build at this place, whoever builds it. */
 static String site(Spot s){return "site:"+s.key();}
 /** On its way to this project. */
 private static int coming(Project p,String item){
  Set<String> who=new HashSet<>();
  who.add(owner(p));
  p.spots.forEach(s->who.add(site(s)));
  return Mind.reserve.coming(who,item,System.currentTimeMillis());
 }
 static Map<String,Integer> stored(){
  return Supply.book().total(List.copyOf(printer.supplies).stream().map(Projects::cell).toList());
 }
 static Map<String,Integer> all(Minecraft mc){
  Map<String,Integer> m=stored();
  BlueprintAccounting.bag(mc).forEach((k,v)->m.merge(k,v,Integer::sum));
  return m;
 }
 /** What this project may use of it. */
 static Map<String,Integer> mine(Minecraft mc,Project p){
  Map<String,Integer> m=new HashMap<>();
  all(mc).forEach((k,v)->{int n=may(p,k,v);if(n>0)m.put(k,n);});
  return m;
 }
 private static Placement keyOf;
 private static int keyVersion;
 private static String key="";
 /** Spot.key() of the loaded blueprint, or "". */
 private static String loaded(){
  Placement pl=BlueprintMod.placement;
  if(pl==null||pl.file==null)return "";
  if(keyOf!=pl||keyVersion!=pl.version){key=spot(pl).key();keyOf=pl;keyVersion=pl.version;}
  return key;
 }
 /** What this project may use of so many: its own needs come before those of later ones in the queue. */
 private static int may(Project p,String item,int there){
  return Supplies.may(there,others(p,item,false),others(p,item,true),p==null?0:Mind.reserve.of(owner(p),item));
 }
 /** first: only by those before it in the queue. Held by others: not by this project, nor by a queue entry that builds the same blueprint at the same place. What the Printer holds for the blueprint it builds ("build") is this project's own when it builds one itself; for all others the same goods are not counted twice when the queue holds them too. */
 private static int others(Project p,String item,boolean first){
  Set<String> mine=new HashSet<>(),same=new HashSet<>();
  String here=loaded();
  if(!here.isEmpty())for(Task t:Tasks.queue)if(t.spot!=null&&here.equals(t.spot.key())||t.project.spots.stream().anyMatch(s->here.equals(s.key())))same.add(owner(t.project));
  if(p!=null){
   mine.add(owner(p));
   Set<String> spots=new HashSet<>();
   p.spots.forEach(s->spots.add(s.key()));
   for(Task t:Tasks.queue)if(t.spot!=null&&spots.contains(t.spot.key()))mine.add(owner(t.project));
   if(first)mine.addAll(Supplies.after(Tasks.queue.stream().map(t->owner(t.project)).toList(),owner(p))); // the queue's order counts: the first build gets its goods before the next
   if(first)for(Task t:Tasks.queue)if(t.project.over()&&!t.project.ok())mine.add(owner(t.project)); // one that failed takes nothing until Run is pressed again
   if(first&&!same.isEmpty()&&mine.containsAll(same))mine.add(Survival.BUILD); // the Printer's own hold is for one of those
   if(spots.contains(here)||p.works.stream().anyMatch(w->w.kind.equals("BUILD")))mine.add(Survival.BUILD);
  }
  return Supplies.held(Mind.reserve.all(),mine,Survival.BUILD,same,item);
 }
 /** Every queued build holds what it still needs, so that nothing else crafts it away or sells it. Counted once for each change of the queued builds. */
 static void holdOnce(Printer.Job j){
  String now=Tasks.builds();
  if(!now.equals(held))hold(j);
  held=now;
 }
 /** The unfinished builds and digs of the queue when they were counted last. */
 private static String held="";
 private static void hold(Printer.Job j){
  eachBuild(j).forEach((k,v)->{
   var m=new LinkedHashMap<>(v);
   m.computeIfPresent("minecraft:water_bucket",(i,n)->Math.min(n,WATER_BUCKETS));
   Mind.reserve.hold(OWNER+k,m);
  });
 }
 private static List<BlockPos> marks(Printer.Job j){
  List<BlockPos> l=new ArrayList<>(printer.supplies);
  l.removeIf(c->!j.level.hasChunkAt(c)||c.distSqr(j.feet())>96*96);
  l.sort(Comparator.comparingDouble(c->c.distSqr(j.feet())));
  return l;
 }
 /** Looks into the marked chests near enough, the nearest first. What was seen in others before is kept. */
 private static void survey(Printer.Job j){
  var left=j.supply.reconcile(marks(j)).unread();
  if(!left.isEmpty())j.say("supplies",left.size()+" marked chests could not be looked into");
  read=System.currentTimeMillis();
 }
 /** Brings the parts of a job from the chests, all in as few trips as possible; only what was seen in there. */
 private static void bring(Printer.Job j,Map<String,Integer> parts){
  Map<Item,Integer> want=new LinkedHashMap<>();
  var there=stored();
  for(var e:parts.entrySet()){
   Item it=BlueprintAccounting.item(e.getKey());
   int had=j.count(it),n=Math.min(e.getValue(),had+there.getOrDefault(e.getKey(),0));
   if(n>had)want.put(it,n);
  }
  if(want.isEmpty())return;
  var seen=Planner.seen;Planner.seen=null;
  try{j.supply.bringAll(want);}
  finally{if(!j.dead)Planner.seen=seen;}
 }
 /** Puts away what is not carried for tools, food or the next craft; of large heaps of anything a stack stays. */
 private static int store(Printer.Job j){
  var list=marks(j);
  if(list.isEmpty())return 0;
  var seen=Planner.seen;Planner.seen=null;
  try{
   var before=BlueprintAccounting.bag(j.mc);
   WorkflowStorage.depositAll(j,list,Set.of("minecraft:dirt","minecraft:bucket","minecraft:water_bucket"),new LinkedHashMap<>());
   Map<Item,Integer> heaps=new LinkedHashMap<>();
   BlueprintAccounting.bag(j.mc).forEach((k,n)->{Item it=BlueprintAccounting.item(k);if(n>128&&!new ItemStack(it).isDamageableItem())heaps.put(it,64);});
   if(!heaps.isEmpty())j.supply.store(heaps,list);
   int moved=0;var after=BlueprintAccounting.bag(j.mc);
   for(var e:before.entrySet())moved+=Math.max(0,e.getValue()-after.getOrDefault(e.getKey(),0));
   return moved;
  }finally{if(!j.dead)Planner.seen=seen;}
 }

 // ---- before and after every job of a project ----
 /** Goes to where the job is and brings its parts from the chests. Null: go on, otherwise why not. */
 static String prepare(Printer.Job j,Task t){
  Work w=t.work;
  if(w.phase==0&&!w.needs.isEmpty()&&t.kind!=Kind.SELL&&t.kind!=Kind.SHOP)bring(j,w.needs);
  if(t.kind!=Kind.BUILD&&t.kind!=Kind.EXCAVATE)return null;
  BlockPos to=pos(Chooser.centre(w.place).toString());
  int near=20;
  if(t.kind==Kind.EXCAVATE)near+=Math.max(Math.abs(t.a.getX()-t.b.getX()),Math.abs(t.a.getZ()-t.b.getZ()))/2;
  if(t.plan!=null&&j.supply.near(j.feet())||dist(j.feet(),to)<=near)return null;
  if(!travel(j,to,near))return "no way to the site at "+to.toShortString();
  j.home=j.feet(); // the work starts from here
  return null;
 }
 /** Keeps room in the bag while supplies are got together. */
 static void tidy(Printer.Job j,Task t){
  if(t.kind!=Kind.BUILD&&j.supply.any()&&j.supply.free()<8)store(j);
 }
 /** A box counts as dug when only what is left alone on purpose still stands: the build works round it. */
 static boolean dugOut(Printer.Job j,Excavate x,String end){
  if(end.startsWith("Excavate: ")&&(end.contains("too large")||end.contains("not loaded")||end.contains("not started")))return false;
  return x.todo.stream().noneMatch(p->!x.skip.contains(p)&&j.level.hasChunkAt(p)&&!j.level.getBlockState(p).isAir());
 }

 // ---- the furnace, left alone while something else is done ----
 /** A job of the queue comes back for what this furnace makes. */
 static boolean fetches(BlockPos f){
  String at=text(f);
  for(Task t:queue.toArray(Task[]::new))if(t!=null)for(Work w:t.project.works)if(w.kind.equals("SMELT")&&w.phase==1&&!w.over()&&List.of(w.place.split("/")).contains(at))return true;
  return false;
 }
 static String smelt(Printer.Job j,Task t){
  Work w=t.work;Item from=raw.get(t.item);boolean job=!t.project.plain;
  j.survival.active=true;j.gather.busy=true;
  try{
   if(w.phase==1){
    int got=0;
    for(String at=w.place;!at.isEmpty();w.place=at){ // several for a big load
     int cut=at.indexOf('/');BlockPos f=pos(cut<0?at:at.substring(0,cut));int had=j.count(t.item);
     boolean gone=f==null||j.level.hasChunkAt(f)&&!j.level.getBlockState(f).is(Blocks.FURNACE);
     boolean out=gone||j.survival.resume(f,t.item,had+64);
     j.until(()->j.count(t.item)>had,10);
     got+=j.count(t.item)-had;w.gained+=j.count(t.item)-had; // also when only a part of it found room in the bag
     if(!out)return "cannot empty the furnace at "+f.toShortString();
     if(f!=null)Mind.reserve.over(Survival.oven(f));
     at=cut<0?"":at.substring(cut+1);
    }
    w.phase=0;w.place="";w.rounds=got>0?0:w.rounds+1;
    if(w.rounds>2){w.rounds=0;return "the furnace gave nothing three times";}
   }
   int bag=j.count(t.item);
   if(j.survival.recover()&&job)w.gained+=Math.max(0,j.count(t.item)-bag); // loaded, but it was cut off before the queue knew
   int want=job?t.amount-w.gained:t.goal-j.count(t.item);
   if(want<=0)return DONE;
   if(t.split){
    int n=Math.min(64,want),many=j.survival.ovens.start(from,t.item,j.count(t.item)+want,false);
    if(many>0||many==0&&j.survival.startSmelt(from,t.item,j.count(t.item)+n)){
     w.phase=1;w.place=String.join("/",j.survival.ovens.at().stream().map(Projects::text).toList());
     t.wait=Wait.time(System.currentTimeMillis()+(long)(j.survival.ovens.seconds()*1000)+1500,"the furnace ("+(many>0?many:n)+" "+BlueprintAccounting.name(t.item)+")");
     return WAITS;
    }
   }
   int target=j.count(t.item)+want;
   if(!job)j.survival.smelt(from,t.item,target); // load by load, the furnace that stands used again
   else while(want>0){ // the same, booked after each load, so that a stop in between loses none of it
    int before=j.count(t.item),n=Math.min(192,want); // several furnaces when that is quicker
    j.survival.smelt(from,t.item,before+n);
    int got=Math.max(0,j.count(t.item)-before);
    w.gained+=got;want-=got;
    if(got<n)break;
   }
   if(job)return want<=0?DONE:"Could not finish "+t.label();
   return j.count(t.item)>=target?DONE:"Could not finish "+t.label();
  }finally{j.gather.busy=false;}
 }

 // ---- the jobs that only projects have ----
 static String run(Printer.Job j,Task t){
  return switch(t.kind){
   case STAGE -> stage(j,t);
   case STORE -> {
    if(!j.supply.any()){t.note="no marked chest";yield DONE;}
    t.note=store(j)+" items put away";yield DONE;
   }
   case EQUIP -> equip(j,t);
   case TRAVEL -> {
    BlockPos to=pos(t.work.place);
    boolean look=t.work.what.equals(Templates.LOOK),there=to!=null&&travel(j,to,look?12:6);
    if(there&&look)survey(j);
    yield there?DONE:"no way to "+t.work.place+", stopped at "+j.feet().toShortString();
   }
   case STATION -> station(j,t);
   case HARVEST -> harvest(j,t);
   case CHECK -> check(j,t);
   case COMMISSION,PARTS -> tryOut(j,t);
   case FINISH -> Handover.look(j,t);
   case CLEAN -> Handover.clean(j,t);
   default -> "Not a job: "+t.kind;
  };
 }

 /** How an item is made with what the mod can do. Null: it has to be bought or brought. */
 static Supplies.Book book(Printer.Job j){
  String wood=wood(j);
  return id->{
   Item it=BlueprintAccounting.item(id);
   if(it==null||it==Items.AIR)return null;
   Item from=raw.get(it);
   if(from!=null)return new Supplies.Recipe(Supplies.Way.SMELT,1,Map.of(BlueprintAccounting.id(from),1));
   if(Ore.of(it)!=null)return new Supplies.Recipe(Supplies.Way.MINE,1,Map.of());
   if(Supplies.felled(id)||it==Items.WHEAT_SEEDS||ground(it))return new Supplies.Recipe(Supplies.Way.GATHER,1,Map.of());
   if(id.endsWith("_planks")){
    String log=id.substring(0,id.length()-7)+"_log";
    if(BlueprintAccounting.item(log)!=Items.AIR)return new Supplies.Recipe(Supplies.Way.CRAFT,4,Map.of(log,1)); // crimson, warped and bamboo: as the recipe book says
   }
   if(it==Items.STICK)return new Supplies.Recipe(Supplies.Way.CRAFT,4,Map.of(wood,2));
   // the mod's own list first, then the game's recipe book
   var own=Recipes.book.get(it);
   var game=own!=null?null:GameBook.of(j).craft(id);
   if(own==null&&game==null)return null;
   Item[] grid=own!=null?own.grid():GameBook.nine(game,x->all(j.mc).getOrDefault(x,0)).stream().map(x->x==null?null:BlueprintAccounting.item(x)).toArray(Item[]::new);
   Map<String,Integer> per=new LinkedHashMap<>();
   for(Item in:grid)if(in!=null){
    String part=BlueprintAccounting.id(in);
    if(in==Items.OAK_PLANKS&&!id.contains("oak"))part=wood; // any planks will do
    per.merge(part,1,Integer::sum);
   }
   return per.isEmpty()?null:new Supplies.Recipe(Supplies.Way.CRAFT,own!=null?own.yield():game.yield(),per);
  };
 }
 /** Lies about and drops itself. */
 private static boolean ground(Item it){
  return it instanceof BlockItem b&&(Gather.stone.contains(it)||Gather.soil.contains(it))&&Gather.drop(b.getBlock().defaultBlockState())==it;
 }
 /** The planks there are most of: carried, stored, or growing here. */
 private static String wood(Printer.Job j){
  Map<String,Integer> m=new HashMap<>();
  all(j.mc).forEach((k,v)->{
   if(k.endsWith("_planks"))m.merge(k,v,Integer::sum);
   if(Supplies.felled(k))m.merge(k.substring(0,k.length()-4)+"_planks",4*v,Integer::sum);
  });
  var most=m.entrySet().stream().max(Map.Entry.comparingByValue());
  if(most.isPresent()&&most.get().getValue()>=8)return most.get().getKey();
  boolean was=j.survival.active;
  j.survival.active=true;
  try{
   for(BlockPos p:j.gather.candidates(null,true)){
    Item planks=j.gather.planks(Gather.drop(j.level.getBlockState(p)));
    if(planks!=null)return BlueprintAccounting.id(planks);
   }
  }finally{j.survival.active=was;} // the planner only looks: a death meanwhile must not begin a survival run
  return BlueprintAccounting.id(Items.OAK_PLANKS);
 }
 static double pace(Supplies.Way way,String item,int n){
  double guess=switch(way){
   case SMELT -> 60+n/4.0;
   case MINE -> n*20;
   case GATHER -> 20+new blueprint.mod.core.market.Times(Mind.meter).work(item,n);
   case CRAFT -> 15+n/4.0;
  };
  return Mind.meter.seconds("task."+way.name().toLowerCase(Locale.ROOT),item,n,guess);
 }

 /** The supplies of the next build, or of several on one bill: counts the bag and the chests, and splits itself into the jobs that get the rest. Comes back after them and counts again. */
 private static String stage(Printer.Job j,Task t){
  Project p=t.project;Work w=t.work;
  boolean kept=j.supply.any();
  if(kept&&(w.phase==0||System.currentTimeMillis()-read>600_000))survey(j);
  hold(j);
  List<Map<String,Integer>> bills=new ArrayList<>();
  for(int i:Templates.spots(w))if(i<p.spots.size())bills.add(toGet(j,p,p.spots.get(i)));
  if(bills.isEmpty()&&!w.gives.isEmpty())bills.add(new LinkedHashMap<>(w.gives)); // no blueprint, but so much of each in all: a restock
  if(bills.isEmpty())return "no blueprint to stage for";
  var need=Supplies.merge(bills,TOOLS);
  if(j.find(s->s.is(ItemTags.HOES)&&!Care.worn(s))>=0)need.remove("minecraft:iron_hoe"); // any will do
  if(j.find(s->s.is(ItemTags.SHOVELS)&&!Care.worn(s))>=0)need.remove("minecraft:iron_shovel");
  Map<String,Integer> stock=mine(j.mc,p);
  need=Supplies.buckets(need,stock,WATER_BUCKETS);
  int whole=need.size();
  if(!kept){ // nowhere to put it: only what the bag holds
   int room=Math.max(0,j.supply.free()-4);
   for(var e:BlueprintAccounting.bag(j.mc).entrySet())if(need.containsKey(e.getKey()))room+=(e.getValue()+63)/64;
   need=Supplies.fit(need,room,k->new ItemStack(BlueprintAccounting.item(k)).getMaxStackSize());
  }
  var plan=Supplies.plan(need,stock,book(j));
  p.shortage=new LinkedHashMap<>(plan.shortage());
  j.say("supplies","missing "+plan.missing()+", to make "+plan.makes().size()+" kinds, short of "+plan.shortage());
  if(plan.ready()){
   t.note=need.isEmpty()?"nothing is missing":kept||need.size()==whole?"all there":"the bag is full: mark a chest to get the rest together too";
   return DONE;
  }
  int missing=plan.missing();
  if(w.phase>0&&missing>=w.gained)w.rounds++;else w.rounds=0;
  w.gained=missing;
  boolean buy=!plan.shortage().isEmpty()&&p.room()>0&&BlueprintMod.shop.why()==null;
  if(w.rounds>=2||plan.makes().isEmpty()&&!buy)
   return "short of "+Supplies.list(plan.shortage().isEmpty()?lacking(plan):plan.shortage())+(plan.shortage().isEmpty()?", could not get it here":": buy it or bring it, then press Run");
  List<Work> jobs=Supplies.works(plan,Projects::pace);
  if(buy){
   Work shop=new Work("shop","SHOP","",0).label("Buy "+Supplies.list(plan.shortage())).optional().seconds(90);
   plan.shortage().forEach(shop::gives);
   jobs.add(shop);
  }
  return p.split(w,jobs)?AGAIN:"supplies were planned "+Project.SPLITS+" times and are still short of "+Supplies.list(lacking(plan));
 }
 private static Map<String,Integer> lacking(Supplies.Plan p){
  Map<String,Integer> m=new LinkedHashMap<>();
  p.need().forEach((k,v)->{int n=v-p.have().getOrDefault(k,0);if(n>0)m.put(k,n);});
  return m;
 }
 /** What has to be got for this blueprint: its bill, less what comes out of the ground when the site is dug first. */
 static Map<String,Integer> toGet(Printer.Job j,Project p,Spot s){
  Placement pl=placement(j,s);
  var bill=bill(j,p,s,pl);
  if(!printer.digFirst||bill.isEmpty()||j.mc.player.isCreative())return bill;
  Map<String,Integer> gives=new HashMap<>();
  Plot.recoverable(j.level,pl,x->digs(j,x),j::breathe).forEach((i,n)->gives.put(BlueprintAccounting.id(i),n));
  var rest=Salvage.rest(bill,gives);
  if(!rest.equals(bill))j.say("supplies","digging the site first gives "+Supplies.list(gives));
  return rest;
 }
 /** Something in the bag breaks it so that it drops. */
 static boolean digs(Printer.Job j,BlockState s){
  return !s.requiresCorrectToolForDrops()||j.bag().stream().anyMatch(x->!x.isEmpty()&&x.isCorrectToolForDrops(s)&&!Care.worn(x));
 }
 /** What this blueprint still takes, by item. Where nothing of it stands yet that is its material; a damaged or half finished one is compared block by block, with what has to be taken out and put in anew. */
 private static Map<String,Integer> bill(Printer.Job j,Project p,Spot s,Placement pl){
  boolean seen=true,begun=false;int n=0;
  for(var e:pl.visible.entrySet()){
   if((++n&1023)==0)j.breathe();
   if(!j.level.hasChunkAt(e.getKey())){seen=false;break;}
   if(!begun)begun=Plot.ours(j.level.getBlockState(e.getKey()),e.getValue());
  }
  if(!seen&&p.bills.containsKey(s.key()))return new LinkedHashMap<>(p.bills.get(s.key())); // too far away now: nothing was built there since it was counted
  Map<String,Integer> m=new LinkedHashMap<>();
  if(seen&&begun)Repair.bill(j.level,pl,false,null,j::breathe).needs().forEach((k,v)->m.merge(BlueprintAccounting.id(k),v,Integer::sum));
  else m.putAll(Tally.of(j,pl));
  if(seen)p.bills.put(s.key(),new LinkedHashMap<>(m));
  return m;
 }
 /** After a build, whichever way it ended: what it still takes is written down while it can be seen, and a farm or a machine that stands is tried out next. */
 static void built(Printer.Job j,Task t,boolean ok,String how){
  if(how.startsWith("complete except"))t.note=how;
  if(ok)Directing.built(j,t.project,t.plan);
  try{bill(j,t.project,t.spot,t.plan);}
  catch(IllegalArgumentException e){j.say("supplies",e.getMessage());}
  if(ok&&tryOut)t.more=Commission.kind(t.plan,j::breathe);
 }

 /** 0 none, 1 wood, 2 stone, 3 iron, 4 diamond or better. */
 static int pick(List<ItemStack> bag){
  int n=0;
  for(ItemStack s:bag){
   if(!s.is(ItemTags.PICKAXES)||Care.worn(s))continue;
   n=Math.max(n,s.is(Items.DIAMOND_PICKAXE)||s.is(Items.NETHERITE_PICKAXE)?4:s.is(Items.IRON_PICKAXE)?3:s.is(Items.STONE_PICKAXE)?2:1);
  }
  return n;
 }
 static boolean axe(List<ItemStack> bag){return bag.stream().anyMatch(s->s.is(ItemTags.AXES)&&!Care.worn(s));}
 private static String equip(Printer.Job j,Task t){
  if(pick(j.bag())>=t.work.amount&&axe(j.bag()))return DONE;
  j.survival.active=true;
  String end=j.survival.run();
  return pick(j.bag())>=t.work.amount&&axe(j.bag())?DONE:"not equipped yet: "+end;
 }

 /** Over open country in short legs, each to the known ground that lies nearest to the goal. True: within that many blocks of it. */
 static boolean travel(Printer.Job j,BlockPos to,int within){
  var seen=Planner.seen;Planner.seen=j.sight::knows;
  try{
   int bad=0;
   for(int leg=0;leg<400&&bad<4;leg++){
    BlockPos at=j.feet();double d=Math.sqrt(at.distSqr(to));
    if(dist(at,to)<=within&&Math.abs(at.getY()-to.getY())<=within+4)return true;
    if(j.mc.player.getFoodData().getFoodLevel()<=14)j.eat();
    if(j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=6)return false;
    var f=Planner.flood(j.level,at,at,24,null,1,j::breathe);
    BlockPos best=null;double top=d-1.5;
    for(var q:f.prev.keySet()){
     double v=Math.sqrt(q.distSqr(to))+.02*f.cost.get(q);
     if(v>=top||!j.gather.ground(q))continue;
     var path=f.path(q);
     if(path==null||!path.stream().allMatch(j.gather::routeSafe))continue;
     best=q;top=v;
    }
    if(best!=null&&j.gather.travel(best.immutable(),f,null)){bad=0;continue;}
    bad++;
    if(j.gather.lookAround(null,false))continue;
    BlockPos ahead=ahead(j,at,to);
    if(ahead!=null&&j.reach(ahead))bad=0; // a jump, a climb or a swim
   }
   return false;
  }finally{if(!j.dead)Planner.seen=seen;}
 }
 /** A place to stand some blocks further along the straight line. */
 private static BlockPos ahead(Printer.Job j,BlockPos at,BlockPos to){
  double d=Math.max(1,dist(at,to));
  for(int far:new int[]{8,5,12}){
   int x=(int)Math.round(at.getX()+(to.getX()-at.getX())/d*Math.min(d,far)),z=(int)Math.round(at.getZ()+(to.getZ()-at.getZ())/d*Math.min(d,far));
   for(int dy:new int[]{0,1,-1,2,-2,3,-3,4}){
    BlockPos p=new BlockPos(x,at.getY()+dy,z);
    if(j.gather.ground(p))return p;
   }
  }
  return null;
 }

 /** A marked chest at the site, with a crafting table beside it. */
 private static String station(Printer.Job j,Task t){
  BlockPos to=pos(t.work.place);
  if(to!=null&&dist(j.feet(),to)>12&&!travel(j,to,6))return "no way to the site";
  for(BlockPos c:marks(j))if(c.distSqr(j.feet())<=24*24&&Supply.chest(j.level.getBlockState(c))){j.survival.active=true;j.survival.bench();return DONE;}
  j.survival.active=true;j.gather.busy=true;
  try{
   if(j.count(Items.CHEST)==0&&!j.survival.supply(Items.CHEST,1))return "no chest and nothing to make it from";
   j.survival.bench();
  }finally{j.gather.busy=false;}
  BlockPos at=j.feet();
  for(int dy:new int[]{0,1,-1})for(int far:new int[]{2,3,1})for(Direction d:Direction.Plane.HORIZONTAL){
   BlockPos p=at.relative(d,far).above(dy).immutable();
   if(!j.gather.ground(p)||!j.level.getBlockState(p).isAir()||!j.level.getBlockState(p.above()).isAir()||reserved(j,p))continue;
   if(!j.place(p,Blocks.CHEST.defaultBlockState(),false))continue;
   j.later(()->{printer.supplies.add(p);BlueprintMod.saveWork();});j.tick();
   Supply.book().saw(cell(p),Map.of(),System.currentTimeMillis());
   return DONE;
  }
  return "no free spot for a chest near "+at.toShortString();
 }
 /** Where a queued blueprint wants a block or air. */
 private static boolean reserved(Printer.Job j,BlockPos p){
  for(Task t:Tasks.queue)for(Spot s:t.spot!=null?List.of(t.spot):t.project.spots){
   Placement pl;
   try{pl=placement(j,s);}catch(IllegalArgumentException e){continue;}
   if(pl.visible.containsKey(p)||pl.air.contains(p))return true;
  }
  return false;
 }

 /** Reaps and sows the field. What is not ripe yet is waited for, elsewhere. */
 private static String harvest(Printer.Job j,Task t){
  Work w=t.work;BlockPos[] c=corners(w.place);
  BlockPos middle=pos(Chooser.centre(w.place).toString());
  if(dist(j.feet(),middle)>24&&!travel(j,middle,12))return "no way to the field";
  List<BlockPos> ripe=new ArrayList<>();int all=0;
  for(BlockPos p:BlockPos.betweenClosed(c[0],c[1])){
   BlockState s=j.level.getBlockState(p);
   if(!(s.getBlock() instanceof CropBlock crop))continue;
   all++;if(crop.isMaxAge(s))ripe.add(p.immutable());
  }
  if(all==0)return "nothing grows in the field";
  long at=System.currentTimeMillis();
  if(w.phase==0){w.phase=1;w.planted=at;}
  if(2*ripe.size()<all){
   if(++w.rounds>24)return "the field did not ripen";
   double grow=Mind.meter.seconds("grow","minecraft:wheat",1,Math.max(300,w.alone)),left=w.rounds==1?grow:300;
   t.wait=Wait.of(Wait.Type.RIPE,w.place,0,at+(long)(left*1000),at+4*3_600_000L,"the wheat");
   return WAITS;
  }
  if(w.rounds>0)Mind.meter.add("grow","minecraft:wheat",true,1,(at-w.planted)/1000.0,0,at);
  BlockPos a=Gather.a,b=Gather.b;int n=0,bad=0;
  j.survival.active=true;j.gather.busy=true;
  try{
   while(!ripe.isEmpty()&&bad<6){
    BlockPos p=Collections.min(ripe,Comparator.comparingDouble(q->q.distSqr(j.feet())));ripe.remove(p);
    Gather.a=Gather.b=p; // the harvest only touches what is marked: this one crop
    if(j.survival.harvestAndReplant(p))n++;else bad++;
   }
   j.gather.sweep(Items.WHEAT);
  }finally{Gather.a=a;Gather.b=b;j.gather.busy=false;}
  t.note=n+" of "+all+" cut and sown again";
  return n>0?DONE:"could not cut the wheat";
 }

 /** Compares the world with the blueprint, block by block. amount 1: nothing may be left to do any more; what is left alone on purpose is named and does not count, or it would never be over. */
 private static String check(Printer.Job j,Task t){
  Placement pl=placement(j,spotOf(t.project,t.work));
  BlockPos to=pl.origin;
  if(dist(j.feet(),to)>48&&!travel(j,to,24))return "no way to the building";
  var d=Repair.bill(j.level,pl,t.work.extras,x->j.mc.player.isCreative()||digs(j,x),j::breathe);
  Map<String,Integer> needs=new LinkedHashMap<>();
  d.needs().forEach((k,v)->needs.merge(BlueprintAccounting.id(k),v,Integer::sum));
  t.project.shortage=lacks(j.mc,t.project,needs);
  StringBuilder left=new StringBuilder();
  d.left().forEach((why,n)->left.append(left.isEmpty()?". Left alone: ":", ").append(n).append(" x ").append(why));
  t.note=d.line()+left+(needs.isEmpty()?"":". Takes "+Supplies.list(needs));
  if(t.work.amount==0||!d.work()&&d.count(Restore.Fix.UNSEEN)==0)return DONE;
  return "still "+t.note;
 }
 /** Tries out a farm (COMMISSION: what comes out of it) or a machine (PARTS: does everything move as designed). What cannot be judged is said and is no failure; that goes for every duper: built to design, not judged. */
 private static String tryOut(Printer.Job j,Task t){
  Placement pl=placement(j,spotOf(t.project,t.work));
  BlockPos to=beside(pl);
  if(far(pl,j.feet())>32&&!travel(j,to,8))return "no way to "+pl.bp.name;
  price(""); // the prices are read beside the game: they are there when it has been watched
  j.survival.active=true; // it stands there for minutes and looks after itself meanwhile
  if(t.kind==Kind.PARTS){
   var v=Commission.parts(j,pl,120);
   t.note=v.text();
   if(v.ok()!=Boolean.FALSE)return DONE;
  }else{
   var v=Commission.check(j,pl);
   t.note=v.text();
   if(v.kind()==Farm.Kind.WORKS||v.kind()==Farm.Kind.SLOW){
    Commission.cost(j,pl,Projects::price);
    t.note+=". "+Commission.scale(pl,"",Double.NaN,Commission.AWAY).text();
   }
   if(v.kind()!=Farm.Kind.NOTHING&&v.kind()!=Farm.Kind.NOT_BUILT)return DONE;
  }
  t.certain=true; // watching it once more would say the same
  return t.note;
 }
 /** Blocks from here to the box round a blueprint, height left out. */
 static double far(Placement pl,BlockPos p){
  int x0=Integer.MAX_VALUE,x1=Integer.MIN_VALUE,z0=x0,z1=x1;
  for(BlockPos q:pl.visible.keySet()){x0=Math.min(x0,q.getX());x1=Math.max(x1,q.getX());z0=Math.min(z0,q.getZ());z1=Math.max(z1,q.getZ());}
  return Math.hypot(Math.max(0,Math.max(x0-p.getX(),p.getX()-x1)),Math.max(0,Math.max(z0-p.getZ(),p.getZ()-z1)));
 }
 private static Map<String,Integer> lacks(Minecraft mc,Project p,Map<String,Integer> bill){return new LinkedHashMap<>(Supplies.share(List.of(bill),mine(mc,p),TOOLS).getFirst());}

 // ---- money: runs on the client, through the shop's and the market's own gates ----
 /** Starts one step of a sale or a purchase. Null: it runs. "! ...": why it did not start. */
 static String trade(Minecraft mc,Task t){
  Project p=t.project;Work w=t.work;
  if(BlueprintMod.shop.why()!=null)return "! "+BlueprintMod.shop.why();
  if(t.kind==Kind.SELL&&w.phase==1){
   if(BlueprintAccounting.count(mc,BlueprintAccounting.item(w.what))==0&&stored().getOrDefault(w.what,0)>0){
    t.fetched=true;
    return printer.errand(null,j->{j.shopping=j.caring=false;j.home=j.feet();bring(j,Map.of(w.what,Math.max(1,t.amount-w.gained)));return "from the chest";})?null:"! "+printer.status;
   }
   String no=list(mc,t);
   if(no==null||w.gained==0)return no;
   w.phase=2;w.rounds=0; // nothing more to put up: see what the rest brought
  }
  if(t.kind==Kind.SHOP&&w.phase==1)return buy(mc,t);
  return BlueprintMod.shop.remoteBalance()?null:"! "+String.join(" ",BlueprintMod.shop.answer);
 }
 private static String list(Minecraft mc,Task t){
  Journal.goods(mc); // one that nobody saw end counts first
  Work w=t.work;
  int spare=Math.min(t.amount-w.gained,all(mc).getOrDefault(w.what,0)-others(null,w.what,false));
  if(!Economy.sellable(w.what))return "! "+w.what+" is never sold";
  Item it=BlueprintAccounting.item(w.what);ItemStack first=null;
  var bag=mc.player.getInventory();
  for(int i=0;i<36&&first==null;i++){ // the order in which the market's own page shows the bag: the listing takes the first plain stack
   ItemStack s=bag.getItem((i+9)%36);
   if(s.is(it)&&ItemStack.isSameItemSameComponents(s,new ItemStack(it)))first=s;
  }
  if(first==null)return "! no "+BlueprintAccounting.name(it)+" in the bag";
  if(first.getCount()>spare)return "! the rest of the "+BlueprintAccounting.name(it)+" is needed here";
  double each=ask(w.what,first.getCount());
  if(!(each>0))return "! no price seen for "+BlueprintAccounting.name(it)+" yet: look at it in the auction house once";
  t.lot=first.getCount();t.price=Math.max(1,Math.floor(each*first.getCount()));
  MarketActions.ahList(w.what,t.price,t.lot);
  return MarketActions.busy()?null:"! the market is busy";
 }
 /** The lowest price seen for one, from what the player's own looks at the market recorded. They are read beside the game: 0 also while that goes on. */
 static double price(String item){
  var here=BlueprintMod.permission.here();
  var past=here==null?null:Market.past(here.id()).get(item);
  return past==null||past.listings()==0?0:past.low();
 }
 /** The purchase was planned by the supplies job of the blueprint that is loaded, and of no other. */
 private static boolean forLoaded(Project p,Work w){
  Work stage=p.get(w.from);
  String here=loaded();
  if(stage==null||here.isEmpty())return false;
  var l=Templates.spots(stage);
  return !l.isEmpty()&&l.stream().allMatch(i->i<p.spots.size()&&here.equals(p.spots.get(i).key()));
 }
 /** What to ask for one of n: by what others were seen to buy, or else the lowest price seen. */
 private static double ask(String item,int n){
  var here=BlueprintMod.permission.here();
  var past=here==null?null:Market.past(here.id()).get(item);
  var ask=past==null||!past.recent(System.currentTimeMillis())?null:blueprint.mod.core.market.Listing.best(past,Mind.demand,blueprint.mod.core.market.Fees.ASSUMED,n,blueprint.mod.core.market.Listing.SOON,0);
  return ask==null?price(item):ask.each();
 }
 private static String buy(Minecraft mc,Task t){
  Project p=t.project;Work w=t.work;
  w.phase=0; // whatever happens now, the next step reads the balance first and settles this purchase
  Map<String,Integer> lack=lacks(mc,p,w.gives);
  if(lack.isEmpty()){t.note="it is all here already";return "! "+DONE;}
  BlueprintMod.shop.tellOrders();
  Map<String,Integer> all=new LinkedHashMap<>(lack);
  lack.replaceAll((k,n)->n-coming(p,k));lack.values().removeIf(n->n<=0);
  if(lack.isEmpty()){
   if(++w.rounds<=24){t.wait=Wait.time(System.currentTimeMillis()+300_000,"the delivery");return "! "+WAITS;} // looked at again every five minutes, two hours long
   lack=all; // nobody delivers: bought after all
  }
  boolean build=forLoaded(p,w); // then it is booked on the build's own limit too, and keeps to it
  double cap=Math.floor(Capital.room(balance,Economy.RESERVE,build?Math.min(p.room(),BlueprintMod.shop.room()):p.room()));
  if(!(cap>=1))return "! no money for "+Supplies.list(lack)+": "+Shopper.money(p.room())+" for this project, "+(build?Shopper.money(BlueprintMod.shop.room())+" for this build, ":"")+"balance "+Shopper.money(balance);
  List<Shopper.Wish> wishes=new ArrayList<>();
  List<Capital.Want> wants=new ArrayList<>(); // the shopper buys in this order until the money is gone
  lack.forEach((k,v)->{double each=price(k);wants.add(Capital.Want.must(k,each>0?each*v:Double.NaN,p.behind(k)));});
  for(String k:Capital.order(wants,cap))wishes.add(new Shopper.Wish(k,BlueprintAccounting.name(BlueprintAccounting.item(k)),lack.get(k)));
  p.paying(cap,balance);saveNow(); // written down before anything can be paid
  t.paid=true;
  boolean ordered=wants.stream().allMatch(x->Double.isFinite(x.cost())); // then the most urgent comes first; without prices all get the same share
  if(BlueprintMod.shop.remote(wishes,true,cap,build,ordered?null:Exposed.project()))return null;
  p.pending=0;
  return "! "+String.join(" ",BlueprintMod.shop.answer);
 }
 /** What came of the step. */
 static String traded(Task t){
  Project p=t.project;Work w=t.work;long at=System.currentTimeMillis();
  if(t.fetched)return BlueprintAccounting.count(Minecraft.getInstance(),BlueprintAccounting.item(w.what))>0?AGAIN:"could not bring it from the chest";
  if(t.kind==Kind.SELL&&w.phase==1){
   if(MarketActions.status().startsWith("OK ")){
    p.asked+=t.price;w.gained+=t.lot;
    if(w.gained<t.amount&&++w.rounds<5)return AGAIN;
   }else if(w.gained==0)return "not put up for sale: "+MarketActions.status();
   w.phase=2;w.rounds=0;
   t.wait=Wait.time(at+180_000,"buyers");
   return WAITS;
  }
  if(t.kind==Kind.SHOP&&t.paid){
   if(!p.paid(BlueprintMod.shop.answer))return "the purchase was not confirmed, the balance will tell";
   t.note=BlueprintMod.shop.answer.stream().filter(s->s.startsWith("Bought for")).findFirst().orElse("");
   return DONE;
  }
  balance=Project.balance(BlueprintMod.shop.answer);
  if(t.kind==Kind.SHOP){
   if(p.asked>0&&p.hadAt>0){ // sold after the selling step was over: that is this project's money too
    double late=0;
    for(String i:new HashSet<>(p.works.stream().filter(x->x.kind.equals("SELL")).map(x->x.what).toList()))late+=Listings.since(Mind.ledger.all(),i,p.hadAt);
    p.booked(late);p.hadAt=at;
   }
   p.settle(balance-Listings.lately(Mind.ledger.all())); // a listing sold meanwhile does not make the purchase cheaper
   if(Double.isNaN(balance))return "the balance cannot be read, so nothing is bought";
   w.phase=1;return AGAIN;
  }
  if(Double.isNaN(balance))return "the balance cannot be read, so a sale could not be seen";
  if(w.phase==0){
   price(w.what); // asked for early, so that it is read when the listing needs it
   p.had=balance;p.hadAt=at;p.asked=0;w.phase=1;w.rounds=0;
   return AGAIN;
  }
  double was=p.asked,had=p.earned;
  p.sold(balance);
  double listed=Listings.since(Mind.ledger.all(),w.what,p.hadAt>0?p.hadAt:w.began);
  p.booked(listed-(p.earned-had));
  if(p.earned>had){
   double open=p.earned-had-listed; // sold listings are booked when the balance is read (MarketActions): only what is left, or it stands there twice
   p.hadAt=at;
   if(open>=1){
    Mind.ledger.add(at,Ledger.Kind.SELL,w.what,-Math.max(1,(int)Math.round(w.gained*open/Math.max(1,was+had))),open,"listing-"+p.id+"/"+w.id+"/"+Math.round(p.earned),p.toString(),0,"seen in the balance");
    Mind.ledger.add(at,Ledger.Kind.BALANCE,"",0,balance,"","",0,"with this sale");
   }
  }
  t.note="sold for "+Shopper.money(p.earned)+(p.asked>1?", "+Shopper.money(p.asked)+" still up for sale":"");
  if(p.asked<=1||p.earned>0&&p.asked==was&&w.rounds>=3)return DONE;
  if(++w.rounds>15)return p.earned>0?DONE:"nobody bought it in 45 min. It is still up for sale";
  t.wait=Wait.time(at+180_000,"buyers");
  return WAITS;
 }

 // ---- ready-made projects ----
 enum Preset {
  DELIVER("Finished build","Tools, food and supplies, then the loaded blueprint where it stands now, a try when it is a farm, and a last look: complete, cleared up, a safe way in"),
  WORKSITE("Worksite","Tools, food, the way to the loaded blueprint, chest and table there, and its supplies"),
  SUPPLIES("Supplies","Gets everything together for the queued builds, or for the loaded blueprint"),
  FARM("Wheat, then build","Plants the box between dig points 1 and 2, builds the queued builds while it grows, and harvests"),
  REBUILD("Dig, then build","Digs out the box between dig points 1 and 2 and puts the loaded blueprint there with what came down"),
  FUND("Mine to pay","Mines, smelts, sells what no build needs, and buys what the loaded blueprint lacks"),
  RESTORE("Repair","Compares the loaded blueprint with the world, takes out wrong blocks and puts back what is missing. The work of others stays"),
  TRYOUT("Try a farm out","Goes to the finished farm of the loaded blueprint and says what it gives, or what is missing"),
  MODULE("One more farm","Builds the loaded farm once more beside itself, when its measured output and the sales say that it pays");
  final String title,what;
  Preset(String title,String what){this.title=title;this.what=what;}
 }
 /** ore and amount only matter for FUND, extras (what stands in the blueprint's own air goes too) only for RESTORE; budget is the player's own money that may be spent besides what is earned, for every project that buys. */
 record Ask(int priority,String ore,int amount,double budget,boolean extras){}
 /** Why this cannot be added now, or null. */
 static String lacks(Preset x){
  Placement pl=BlueprintMod.placement;boolean box=Gather.a!=null&&Gather.b!=null,shape=pl!=null&&!pl.visible.isEmpty();
  if(shape&&pl.file==null&&x!=Preset.FARM&&x!=Preset.WORKSITE)return "This blueprint has no file";
  return switch(x){
   case WORKSITE -> null;
   case SUPPLIES -> shape||!builds().isEmpty()?null:"Load a blueprint or queue a build first";
   case FARM -> box?null:"Mark the field with dig points 1 and 2 first";
   case REBUILD -> !box?"Mark the box with dig points 1 and 2 first":shape?null:"Load and position a blueprint first";
   case FUND -> BlueprintMod.shop.why()==null?null:"Selling needs the shop: "+BlueprintMod.shop.why();
   case RESTORE,TRYOUT,DELIVER -> shape?null:"Load and position the blueprint first";
   case MODULE -> {
    if(!shape)yield "Load the blueprint where the farm stands first";
    var a=Commission.scale(pl,"",Double.NaN,Commission.AWAY);
    yield Scale.more(a)>0?null:"Not now: "+a.text();
   }
  };
 }
 private static List<Task> builds(){return Tasks.queue.stream().filter(t->t.kind==Kind.BUILD&&t.spot!=null&&!t.spot.file.isEmpty()).toList();}
 /** Adds a ready-made project to the queue. Null: added. Otherwise why not. It starts nothing. */
 static String add(Minecraft mc,Preset x,Ask ask){
  if(mc.level==null||mc.player==null)return "No world";
  String no=lacks(x);
  if(no!=null)return no;
  Placement pl=BlueprintMod.placement;
  Spot spot=pl!=null&&pl.file!=null&&!pl.visible.isEmpty()?spot(pl):null;
  var bag=mc.player.getInventory().getNonEquipmentItems();
  int food=0;
  for(ItemStack s:bag)if(!s.isEmpty()&&Care.plain(s)&&Care.worth(s,16,0)>0)food+=s.getCount();
  BlockPos at=mc.player.blockPosition(),site=spot==null?at:beside(pl);
  var facts=new Templates.Facts(pick(bag),axe(bag),food,printer.supplies.size(),dist(at,site));
  if(x==Preset.REBUILD&&Math.max(Math.abs(Gather.a.getX()-Gather.b.getX()),Math.abs(Gather.a.getZ()-Gather.b.getZ()))>=Excavate.SIDE)return "The box may be "+Excavate.SIDE+" blocks wide at most";
  Project p;int index=-1,priority=Math.clamp(ask.priority,0,2);
  try{
   switch(x){
    case WORKSITE -> p=Templates.worksite(id(),facts,text(site),spot);
    case DELIVER -> p=Templates.deliver(id(),facts,text(site),spot,ask.budget);
    case RESTORE -> p=Templates.restore(id(),spot,ask.extras);
    case TRYOUT -> {
     String kind=Commission.kind(pl,()->{});
     if(kind==null)return "Nothing in it moves or collects anything: there is nothing to try out";
     p=Templates.look(id(),spot,kind);
    }
    case MODULE -> {
     Spot more=neighbour(mc,pl);
     if(more==null)return "No free place right beside it: somebody has built there, or it is too far away to see";
     p=Templates.module(id(),facts,more);
    }
    case SUPPLIES -> {
     List<Task> b=builds();
     p=Templates.supplies(id(),b.isEmpty()?List.of(spot):b.stream().map(t->t.spot).toList());
     if(!b.isEmpty()){index=Tasks.queue.indexOf(b.getFirst());priority=b.getFirst().priority;} // before the first of them
    }
    case FARM -> {
     List<Task> b=builds();List<Spot> then=new ArrayList<>(b.stream().map(t->t.spot).toList());
     if(then.isEmpty()&&spot!=null)then.add(spot);
     Placement field=field(mc);
     BlockPos lo=null,hi=null;int beds=0;
     for(var e:field.visible.entrySet())if(e.getValue().is(Blocks.WHEAT)){lo=lo==null?e.getKey():BlockPos.min(lo,e.getKey());hi=hi==null?e.getKey():BlockPos.max(hi,e.getKey());beds++;}
     p=Templates.farm(id(),facts,spot(field),area(lo,hi),beds,then,watered(mc,lo,hi)?1800:4200);
     Tasks.queue.removeAll(b); // they are steps of this project now
    }
    case REBUILD -> {
     List<String> slabs=Templates.slabs(cell(Gather.a),cell(Gather.b),(int)bag.stream().filter(ItemStack::isEmpty).count(),!printer.supplies.isEmpty());
     List<Map<String,Integer>> down=new ArrayList<>();List<Integer> blocks=new ArrayList<>();
     for(String s:slabs){Map<String,Integer> m=recovered(mc,s);down.add(m);blocks.add(m.values().stream().mapToInt(Integer::intValue).sum());}
     p=Templates.rebuild(id(),facts,slabs,down,blocks,spot);
    }
    default -> {
     Ore ore=null;
     for(Ore o:Ore.values())if(o.key().equals(ask.ore.trim().toLowerCase(Locale.ROOT)))ore=o;
     if(ore==null)return "Use an ore name like iron or gold";
     if(ask.amount<1||ask.amount>4096)return "Amount 1–4096";
     Item product=ore.drop;
     for(var e:raw.entrySet())if(e.getValue()==ore.drop)product=e.getKey();
     int pick=ore==Ore.COAL?1:ore==Ore.IRON||ore==Ore.COPPER||ore==Ore.LAPIS?2:3;
     p=Templates.fund(id(),facts,ore.key(),ask.amount,BlueprintAccounting.id(ore.drop),BlueprintAccounting.id(product),pick,spot,ask.budget);
    }
   }
  }catch(RuntimeException e){return e.getMessage()==null?e.toString():e.getMessage();}
  p.budget=Math.max(0,ask.budget);p.created=System.currentTimeMillis();
  Task t=Task.of(p,priority);
  if(index<0)Tasks.add(t);else{Tasks.queue.add(index,t);changed();}
  return null;
 }
 /** Four blocks beside a blueprint, on the level of its lowest layer. */
 static BlockPos beside(Placement pl){
  int x=Integer.MAX_VALUE,z0=Integer.MAX_VALUE,z1=Integer.MIN_VALUE;
  for(BlockPos p:pl.visible.keySet()){x=Math.min(x,p.getX());z0=Math.min(z0,p.getZ());z1=Math.max(z1,p.getZ());}
  return new BlockPos(x-4,pl.minY,Math.floorDiv(z0+z1,2));
 }
 /** What digging out this box brings, by item. */
 private static Map<String,Integer> recovered(Minecraft mc,String area){
  BlockPos[] c=corners(area);Map<String,Integer> m=new LinkedHashMap<>();
  Plot.recoverable(mc.level,c[0],c[1]).forEach((i,n)->m.put(BlueprintAccounting.id(i),n));
  return m;
 }
 /** The same farm right beside the one that stands, where nobody has built: the first free of the four sides, with two blocks between them. Looks at a few thousand of its places at most. */
 private static Spot neighbour(Minecraft mc,Placement pl){
  int x0=Integer.MAX_VALUE,x1=Integer.MIN_VALUE,z0=x0,z1=x1;
  for(BlockPos p:pl.world.keySet()){x0=Math.min(x0,p.getX());x1=Math.max(x1,p.getX());z0=Math.min(z0,p.getZ());z1=Math.max(z1,p.getZ());}
  int dx=x1-x0+3,dz=z1-z0+3,each=Math.max(1,pl.world.size()/3000);
  for(int[] d:new int[][]{{dx,0},{-dx,0},{0,dz},{0,-dz}}){
   int n=0;boolean free=true;
   for(BlockPos p:pl.world.keySet()){
    if(n++%each!=0)continue;
    BlockPos q=p.offset(d[0],0,d[1]);
    if(!mc.level.hasChunkAt(q)){free=false;break;}
    BlockState s=mc.level.getBlockState(q);
    if(!s.isAir()&&(Gather.madeBlock(s)||!Excavate.natural(s))){free=false;break;}
   }
   if(!free)continue;
   Spot s=spot(pl);
   s.origin=text(pl.origin.offset(d[0],0,d[1]));
   return s;
  }
  return null;
 }
 /** A blueprint of wheat beds on the open earth between the two dig points. */
 private static Placement field(Minecraft mc){
  BlockPos a=BlockPos.min(Gather.a,Gather.b),b=BlockPos.max(Gather.a,Gather.b);
  if((b.getX()-a.getX()+1)*(b.getZ()-a.getZ()+1)>256)throw new IllegalArgumentException("The field may have 256 beds at most");
  SortedMap<BlockPos,BlockState> cells=new TreeMap<>();BlockPos lo=null,hi=null;
  for(int x=a.getX();x<=b.getX();x++)for(int z=a.getZ();z<=b.getZ();z++)for(int y=b.getY()+1;y>=a.getY()-2;y--){
   BlockPos p=new BlockPos(x,y,z);BlockState s=mc.level.getBlockState(p);
   if(s.isAir())continue;
   if(mc.level.getBlockState(p.above()).isAir()&&(s.is(Blocks.FARMLAND)||Steps.till(s,Blocks.FARMLAND.defaultBlockState()))){
    cells.put(p,Blocks.FARMLAND.defaultBlockState());cells.put(p.above(),Blocks.WHEAT.defaultBlockState());
    lo=lo==null?p:BlockPos.min(lo,p);hi=hi==null?p.above():BlockPos.max(hi,p.above());
   }
   break;
  }
  if(cells.isEmpty())throw new IllegalArgumentException("No open earth between the dig points (grass and flowers have to go first)");
  SortedMap<BlockPos,BlockState> from=new TreeMap<>();
  for(var e:cells.entrySet())from.put(e.getKey().subtract(lo).immutable(),e.getValue());
  try{
   Path f=Formats.write(FabricLoader.getInstance().getConfigDir().resolve("blueprintmod").resolve("generated"),"field",".litematic",from,hi.subtract(lo).offset(1,1,1));
   return new Placement(Formats.read(f),f,lo.immutable());
  }catch(Exception e){throw new IllegalArgumentException("The field could not be saved: "+e.getMessage());}
 }
 /** Water near enough to keep the beds wet. */
 private static boolean watered(Minecraft mc,BlockPos lo,BlockPos hi){
  for(BlockPos p:BlockPos.betweenClosed(lo.offset(-4,-1,-4),hi.offset(4,0,4)))if(mc.level.hasChunkAt(p)&&mc.level.getFluidState(p).is(FluidTags.WATER))return true;
  return false;
 }

 // ---- for other parts ----
 /** One entry of the queue and its jobs, in plain words. */
 record Step(String name,String state,String why){}
 static List<Step> steps(Minecraft mc,Project p){
  List<Step> l=new ArrayList<>();
  World w=mc.level==null||mc.player==null?null:world(mc);
  for(Work x:p.works){
   String why=x.reason;
   if(!x.over()&&w!=null&&x.state!=Work.State.RUNNING){var s=Chooser.status(p,x,w,night);if(!s.why().isEmpty())why=s.why();}
   l.add(new Step(x.toString(),x.state.name().toLowerCase(Locale.ROOT),why));
  }
  return l;
 }
 /** What the queued projects cannot get by themselves, by item id: for the shopping list. */
 static Map<String,Integer> shortage(){
  Map<String,Integer> m=new LinkedHashMap<>();
  for(Task t:Tasks.queue)t.project.shortage.forEach((k,v)->m.merge(k,v,Integer::sum));
  return m;
 }
}
