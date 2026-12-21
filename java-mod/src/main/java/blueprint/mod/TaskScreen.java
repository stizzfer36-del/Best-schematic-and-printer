package blueprint.mod;

import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import java.util.*;
import java.util.function.Consumer;
import static blueprint.mod.Tasks.*;

final class TaskScreen extends Screen {
 private int tab,selected,page,left,wide,y,priority=1;
 private Kind kind=Kind.GATHER;
 private String id="oak_log",amount="64",runs="1",range=""+radius,reserved=""+free,
  heightY=depth==-999?"auto":""+depth,spacing=gap==0?"auto":""+gap,note="";
 private BlockPos chest;
 private final String[] priorities={"Low","Normal","High"};
 TaskScreen(){super(Component.literal("Task queue"));}
 @Override public boolean isPauseScreen(){return false;}
 private void refresh(){if(minecraft.gui.screen()==this){clearWidgets();init();}}
 private void label(String s,int color){
  var w=new Parts.Label(font,HudPanel.cut(font,s,wide-8),wide,14,color,1,false);
  w.setPosition(left,y);w.setTooltip(Tooltip.create(Component.literal(s)));addRenderableWidget(w);y+=16;
 }
 private void btn(int col,int cols,String text,boolean enabled,Runnable action){
  int w=wide/cols-2;
  var b=Button.builder(Component.literal(HudPanel.cut(font,text,w-8)),q->{action.run();refresh();})
   .size(w,18).tooltip(Tooltip.create(Component.literal(text))).build();
  b.setPosition(left+col*(w+2),y);b.active=enabled;addRenderableWidget(b);
 }
 private void field(String title,String value,Consumer<String> edit){
  var l=new Parts.Label(font,title,wide/2,18,0xffc4d3dd,0,false);
  l.setPosition(left,y);addRenderableWidget(l);
  var box=new EditBox(font,wide/2-2,16,Component.literal(title));
  box.setPosition(left+wide/2,y+1);box.setMaxLength(100);box.setValue(value);box.setResponder(edit);addRenderableWidget(box);y+=21;
 }
 @Override protected void init(){
  wide=Math.min(400,width-14);left=(width-wide)/2;y=Math.max(4,(height-222)/2);
  label("BLUEPRINT    /    TASKS     •     "+queue.size()+" queued",0xff8cdcfb);
  btn(0,3,"Queue",tab!=0,()->tab=0);
  btn(1,3,"New task",tab!=1&&!running,()->tab=1);
  btn(2,3,"Settings",tab!=2&&!running,()->tab=2);y+=21;
  label(note.isEmpty()?hud():note,note.isEmpty()?0xffb6ecab:0xffffc376);note="";
  if(tab==0)list();else if(tab==1)create();else settings();
 }
 private void list(){
  selected=Math.max(0,Math.min(queue.size()-1,selected));page=selected/4;
  for(int i=page*4;i<page*4+4;i++){
   int at=i;
   if(i<queue.size()){
    Task t=queue.get(i);
    btn(0,1,(i==selected?"> ":"")+(i+1)+"   "+priorities[t.priority]+"   /   "+t.label(),true,()->selected=at);
   }else if(i==0)btn(0,1,"+   Add your first task",true,()->tab=1);
   y+=20;
  }
  btn(0,3,"Previous",page>0,()->selected-=4);
  btn(1,3,"Remove",!running&&!queue.isEmpty(),()->queue.remove(selected));
  btn(2,3,"Next",page*4+4<queue.size(),()->selected=(page+1)*4);y+=21;
  btn(0,3,"Earlier",!running&&selected>0,()->move(-1));
  btn(1,3,"Priority +",!running&&!queue.isEmpty(),()->{var t=queue.remove(selected);t.priority=(t.priority+1)%3;add(t);selected=queue.indexOf(t);});
  btn(2,3,"Later",!running&&selected+1<queue.size(),()->move(1));y+=21;
  btn(0,3,running?"Pause":"Run queue",running||!queue.isEmpty()&&!BlueprintMod.printer.on(),()->{
   if(running)pause();else{running=true;onClose();}
  });
  btn(1,3,"Clear",!running&&(!queue.isEmpty()||home!=null),()->{queue.clear();home=null;status="Ready";});
  btn(2,3,"Done",true,this::onClose);
 }
 private void move(int by){
  var t=queue.remove(selected);selected+=by;t.priority=queue.get(selected-(by>0?1:0)).priority;queue.add(selected,t);
 }
 private void choose(int by){
  note="";
  kind=Kind.values()[Math.floorMod(kind.ordinal()+by,Kind.values().length)];
  id=switch(kind){case MINE->"diamond";case CRAFT->"piston";case SMELT->"iron_ingot";case UPGRADE->"diamond_pickaxe";default->"oak_log";};
  amount=switch(kind){case EXPLORE->"500";case UPGRADE->"1";default->"64";};
 }
 private void create(){
  btn(0,3,"<",true,()->choose(-1));btn(1,3,kind.toString(),true,()->choose(1));btn(2,3,">",true,()->choose(1));y+=21;
  switch(kind){
   case HOME -> label(home==null?"Home is set when the queue starts":"Home "+home.toShortString(),-1);
   case BUILD -> label(BlueprintMod.placement==null?"Load a blueprint first":"Build "+BlueprintMod.placement.bp.name+" @ "+BlueprintMod.placement.origin.toShortString(),-1);
   case EXCAVATE -> label("Uses the two marked corners", -1);
   case EXPLORE -> field("Radius (blocks)",amount,v->amount=v);
   case FOOD -> field("Food items in bag",amount,v->amount=v);
   default -> {
    field(kind==Kind.MINE?"Ore name":"Item ID",id,v->id=v);
    if(kind==Kind.DEPOSIT){
     btn(0,1,chest==null?"Select marked chest":"All plain stacks to "+chest.toShortString(),true,()->{
      var marks=new ArrayList<>(BlueprintMod.printer.supplies);
      if(marks.isEmpty())note="Mark a chest first";else chest=marks.get((marks.indexOf(chest)+1)%marks.size());
     });y+=21;
    }else field(kind==Kind.MINE?"Additional drops":"Target in bag",amount,v->amount=v);
   }
  }
  field("Runs (1–99)",runs,v->runs=v);
  btn(0,1,"Priority   /   "+priorities[priority],true,()->priority=(priority+1)%3);y+=21;
  btn(0,2,"Add to queue",true,()->{
   try{
    Task t=new Task(kind,id,Integer.parseInt(amount),priority,Integer.parseInt(runs),chest);
    add(t);selected=queue.indexOf(t);tab=0;
   }catch(IllegalArgumentException e){note=e.getMessage();}
  });btn(1,2,"Cancel",true,()->tab=0);
 }
 private void settings(){
  field("Max radius (0 off)",range,v->range=v);
  field("Keep free slots",reserved,v->reserved=v);
  field("Mining Y / auto",heightY,v->heightY=v);
  field("Tunnel gap / auto",spacing,v->spacing=v);
  btn(0,2,"Speed   "+(speed==Feel.Profile.OWN?"Default":speed),true,()->speed=Feel.Profile.values()[(speed.ordinal()+1)%4]);
  btn(1,2,"Retry after death   "+(recover?"On":"Off"),true,()->recover=!recover);y+=21;
  btn(0,1,"Attack tools   /   "+new String[]{"Default","No damageable tools","Protect last 10 durability","Pickaxes only","Axes only"}[tools],true,()->tools=(tools+1)%5);y+=21;
  btn(0,1,"Apply limits",true,()->{
   try{
    int r=Integer.parseInt(range),f=Integer.parseInt(reserved),d=heightY.equalsIgnoreCase("auto")?-999:Integer.parseInt(heightY),
     g=spacing.equalsIgnoreCase("auto")?0:Integer.parseInt(spacing);
    if(r<0||f<0||f>35||d!=-999&&(d< -60||d>300)||g<0||g>32){note="Radius ≥0, slots 0–35, Y -60–300, gap 0–32";return;}
    radius=r;free=f;depth=d;gap=g;tab=0;
   }catch(NumberFormatException e){note="Use whole numbers or auto for Y and gap";}
  });
 }
}
