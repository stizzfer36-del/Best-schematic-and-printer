package blueprint.mod;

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
 Batch choose(List<BlockPos> todo,int max){
  var here=j.feet();List<Target> targets=new ArrayList<>();
  for(var p:todo){
   if(g.safe(p)&&!j.level.getBlockState(p).isAir())targets.add(target(p));
   if(targets.size()==18)break;
  }
  int limit=Math.clamp(max,1,5);
  if(targets.isEmpty())return null;
  var current=at(here,null,targets,limit);
  if(current!=null)return current;
  BlockPos center=targets.getFirst().pos;
  var f=Planner.flood(j.level,here,here,Math.min(80,here.distManhattan(center)+6),null,1,j::breathe);
  var cells=new ArrayList<BlockPos>();
  for(var p:f.prev.keySet())if(!p.equals(here)&&p.distSqr(center)<=36&&g.ground(p))cells.add(p);
  cells.sort(Comparator.comparingInt((BlockPos p)->f.cost.get(p)).thenComparingDouble(p->p.distSqr(center)));
  Batch best=null;int attempts=0;
  for(var p:cells){
   if(attempts++>=64)break;
   if((attempts&7)==0)j.breathe();
   var path=f.path(p);if(path==null||path.size()>64||!path.stream().allMatch(g::routeSafe))continue;
   var plan=at(p,f,targets,limit);
   if(plan!=null&&(best==null||plan.cost<best.cost))best=plan;
  }
  return best;
 }
}
