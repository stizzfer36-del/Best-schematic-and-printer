package blueprint.mod;

import blueprint.mod.core.run.Stance;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Plans visible work only. The executor rechecks the world at each transition. */
final class HarvestPlan {
 record Target(BlockPos pos, Item tool, double ticks) {}
 record Batch(BlockPos stand, Planner.Flood route, List<BlockPos> order, double cost) {}
 final Gather g;
 final Printer.Job j;
 HarvestPlan(Gather g){this.g=g;j=g.j;}
 Target target(BlockPos p){
  BlockState b=j.level.getBlockState(p);
  ItemStack best=j.mc.player.getMainHandItem();
  double ticks=Double.POSITIVE_INFINITY;
  for(var t:j.bag()){
   if(!t.isEmpty()&&Care.worn(t)||b.requiresCorrectToolForDrops()&&!t.isCorrectToolForDrops(b))continue;
   double n=j.miner.pick.ticks(t,b);
   if(n<ticks){ticks=n;best=t;}
  }
  return new Target(p,best.getItem(),ticks);
 }
 static double angle(double y,double x,double a,double b){
  return Math.hypot(Mth.wrapDegrees(y-a),x-b);
 }
 // Bounded exact ordering within a visible batch. Cache edge costs before enumeration.
 static int[] order(double[][] edge,int n){
  int[] path=new int[n],winner=new int[n];
  solve(edge,path,winner,0,0,0,Double.POSITIVE_INFINITY);
  return winner;
 }
 private static double solve(double[][] edge,int[] path,int[] best,int i,int mask,double spent,double min){
  if(spent>=min)return min;
  if(i==path.length){System.arraycopy(path,0,best,0,i);return spent;}
  int from=i==0?path.length:path[i-1];
  for(int k=0;k<path.length;k++)if((mask&(1<<k))==0){
   path[i]=k;min=solve(edge,path,best,i+1,mask|(1<<k),spent+edge[from][k],min);
  }
  return min;
 }
 Batch at(BlockPos feet,Planner.Flood route,List<Target> targets,int limit){
  var eye=route==null?j.mc.player.getEyePosition():Vec3.atBottomCenterOf(feet).add(0,1.62,0);
  List<Target> group=new ArrayList<>();List<Planner.Click> views=new ArrayList<>();
  for(Target t:targets){
   if(t.pos.equals(feet.below())||t.pos.distSqr(feet)>36||!Double.isFinite(t.ticks))continue;
   var c=Planner.line(j.level,j.mc.player,t.pos,feet,eye);
   if(c!=null){group.add(t);views.add(c);if(group.size()>=limit)break;}
  }
  int n=group.size();if(n==0)return null;
  int travel=route==null?0:route.cost.get(feet)*4;
  double rate=Math.max(3,j.feel().turn()/20.0);
  double[][] edge=new double[n+1][n];
  for(int a=0;a<=n;a++){
   double yaw=a==n?j.mc.player.getYRot():views.get(a).yaw();
   double pitch=a==n?j.mc.player.getXRot():views.get(a).pitch();
   Item tool=a==n?j.mc.player.getMainHandItem().getItem():group.get(a).tool;
   for(int b=0;b<n;b++){
    var c=views.get(b);var t=group.get(b);
    double aim=angle(yaw,pitch,c.yaw(),c.pitch())/rate;
    double ready=Math.max(aim,tool==t.tool?0:2);
    edge[a][b]=Math.max(a==n?travel:5,ready)+Math.max(1,t.ticks-5)+aim*.08;
   }
  }
  int prev=n;double sum=0;List<BlockPos> order=new ArrayList<>();
  for(int i:order(edge,n)){order.add(group.get(i).pos);sum+=edge[prev][i];prev=i;}
  return new Batch(feet,route,order,sum/n);
 }
 /** The floor of the place to stand after the next one, and of the way to it: not broken while anything else is left to do. */
 private Set<BlockPos> keep=Set.of();
 /** Up to this far from the eye blocks are done from one spot; for those further off it steps closer when it can. Infinite: all in reach. */
 double reach=Double.POSITIVE_INFINITY;
 private List<Target> within(List<Target> l,Vec3 eye){return reach>9?l:l.stream().filter(t->Vec3.atCenterOf(t.pos).distanceTo(eye)<=reach).toList();}
 private static Vec3 eye(BlockPos feet){return Vec3.atBottomCenterOf(feet).add(0,1.62,0);}
 /** How many blocks of one spot are counted. */
 static final int COUNTS=24;
 /** max: blocks in the next batch. want: how many are of use at all (reaching more is worth nothing). */
 Batch choose(List<BlockPos> todo,int max,int want){
  Batch b=choose1(keep.isEmpty()?todo:todo.stream().filter(p->!keep.contains(p)).toList(),max,want);
  if(b==null&&!keep.isEmpty()){keep=Set.of();b=choose1(todo,max,want);}
  if(b!=null&&b.route()!=null)keep=want>b.order().size()?nextFloor(b.stand(),todo,g::safe,g::ground):Set.of();
  return b;
 }
 boolean kept(BlockPos p){return keep.contains(p);}
 private Batch choose1(List<BlockPos> todo,int max,int want){
  var here=j.feet();List<Target> targets=new ArrayList<>();
  for(var p:todo){
   if(g.safe(p)&&!j.level.getBlockState(p).isAir())targets.add(target(p));
   if(targets.size()==COUNTS)break;
  }
  int limit=Math.clamp(max,1,5);
  if(targets.isEmpty())return null;
  // what is in reach is finished first, whatever lies elsewhere
  var current=at(here,null,within(targets,j.mc.player.getEyePosition()),limit);
  if(current!=null)return current;
  BlockPos center=targets.getFirst().pos;
  var f=Planner.flood(j.level,here,here,Math.min(80,here.distManhattan(center)+6),null,1,j::breathe);
  var cells=new ArrayList<BlockPos>();
  for(var p:f.prev.keySet())if(!p.equals(here)&&p.distSqr(center)<=36&&g.ground(p))cells.add(p);
  cells.sort(Comparator.comparingInt((BlockPos p)->f.cost.get(p)).thenComparingDouble(p->p.distSqr(center)));
  List<BlockPos> stands=new ArrayList<>();List<Double> costs=new ArrayList<>();int attempts=0;
  for(var p:cells){
   if(attempts++>=64)break;
   if((attempts&3)==0)j.breathe();
   var path=f.path(p);if(path==null||path.size()>64||!path.stream().allMatch(g::routeSafe))continue;
   var spot=spot(p,f,targets,Math.max(1,want));
   if(spot.reaches()==0)continue;
   stands.add(p);costs.add(Stance.perBlock(spot,j.mc.player.getYRot(),j.mc.player.getXRot(),j.feel().turn()/20.0));
  }
  // the quickest per block, or by chance one that is hardly slower
  var good=Stance.good(costs.stream().mapToDouble(d->d).toArray(),j.feel().vary());
  if(good.isEmpty())return reach>9?null:at(here,null,targets,limit); // no better place: then from here all the same
  BlockPos stand=j.routes.spot(good.stream().map(stands::get).toList(),q->q,good.stream().map(costs::get).toList(),j.feel().vary(),j::chose);
  j.routes.stood(stand);
  return at(stand,f,within(targets,eye(stand)),limit);
 }
 /** What standing there would bring: the way, and for each block it reaches the view and the time to break it. */
 Stance.Spot spot(BlockPos feet,Planner.Flood f,List<Target> targets,int want){
  var eye=Vec3.atBottomCenterOf(feet).add(0,1.62,0);
  List<double[]> l=new ArrayList<>();double on=Double.POSITIVE_INFINITY;
  for(Target t:targets){
   if(!Double.isFinite(t.ticks))continue;
   boolean near=!t.pos.equals(feet.below())&&t.pos.distSqr(feet)<=36&&l.size()<want&&(reach>9||Vec3.atCenterOf(t.pos).distanceTo(eye)<=reach);
   var c=near?Planner.line(j.level,j.mc.player,t.pos,feet,eye):null;
   if(c!=null)l.add(new double[]{c.yaw(),c.pitch(),t.ticks});
   else on=Math.min(on,Math.sqrt(t.pos.distSqr(feet)));
  }
  double[] yaw=new double[l.size()],pitch=new double[l.size()],work=new double[l.size()];
  for(int i=0;i<l.size();i++){yaw[i]=l.get(i)[0];pitch[i]=l.get(i)[1];work[i]=l.get(i)[2];}
  double pace=j.feel().gait()>0?.28:.216;
  return new Stance.Spot(walk(f,feet,pace),yaw,pitch,work,l.size()>=want||Double.isInfinite(on)?0:Math.max(0,on-4)/pace);
 }
 /** Ticks to walk there, from the steps, drops and bends of the way. */
 static double walk(Planner.Flood f,BlockPos to,double pace){
  var path=f.path(to);if(path==null)return Double.POSITIVE_INFINITY;
  int up=0,down=0;BlockPos at=f.from;
  for(BlockPos p:path){int d=p.getY()-at.getY();if(d>0)up++;else down-=d;at=p;}
  var c=Ways.corners(f.from,path);
  // cells go square, the feet go straight: the length lies between the two
  double air=Math.hypot(to.getX()-f.from.getX(),to.getZ()-f.from.getZ()),way=(path.size()+air)/2;
  int bends=Math.min(4,Math.max(0,c.size()-2));
  return Stance.walk(way,up,down,bends,pace);
 }
 /** After standing here: the nearest block that is not reached from here, the nearest place to break it from, and what carries that place and the way to it. */
 Set<BlockPos> nextFloor(BlockPos stand,Collection<BlockPos> todo,java.util.function.Predicate<BlockPos> ok,java.util.function.Predicate<BlockPos> stands){
  var eye=Vec3.atBottomCenterOf(stand).add(0,1.62,0);BlockPos next=null;
  for(BlockPos p:todo)if((next==null||p.distSqr(stand)<next.distSqr(stand))&&p.distSqr(stand)<=400&&(p.distSqr(stand)>36||Planner.line(j.level,j.mc.player,p,stand,eye)==null)&&ok.test(p))next=p;
  if(next==null)return Set.of();
  final BlockPos goal=next;var f=Planner.flood(j.level,stand,stand,Math.min(24,stand.distManhattan(goal)+4),null,1,j::breathe);
  var cells=new ArrayList<BlockPos>();
  for(BlockPos p:f.prev.keySet())if(!p.equals(stand)&&p.distSqr(goal)<=30&&stands.test(p))cells.add(p);
  cells.sort(Comparator.comparingInt(f.cost::get));int tried=0;
  for(BlockPos c:cells){
   if(tried++>=16)break;
   if(c.below().equals(goal)||Planner.line(j.level,j.mc.player,goal,c,Vec3.atBottomCenterOf(c).add(0,1.62,0))==null)continue;
   Set<BlockPos> floor=new HashSet<>();for(BlockPos q:f.path(c))floor.add(q.below());
   floor.add(stand.below());return floor;
  }
  return Set.of();
 }
}
