package blueprint.mod;

import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import java.util.*;
import java.util.function.Consumer;
import static blueprint.mod.Tasks.*;

final class TaskScreen extends Screen {
 private Projects.Preset preset=Projects.Preset.WORKSITE;
 private String ore="iron",mined="64",budget="0";
 private int steps;
 private String stockId="iron_ingot",least="64";
 private boolean extras;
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
  var b=Button.builder(Component.literal(HudPanel.cut(font,text,w-8)),q->{action.run();Projects.changed();refresh();})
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
  btn(0,4,"Queue",tab!=0,()->tab=0);
  btn(1,4,"New task",tab!=1&&!running,()->tab=1);
  btn(2,4,"Projects",tab!=3&&!running,()->tab=3);
  btn(3,4,"Settings",tab!=2&&!running,()->tab=2);y+=21;
  label(note.isEmpty()?hud():note,note.isEmpty()?0xffb6ecab:0xffffc376);note="";
  if(tab==0)list();else if(tab==1)create();else if(tab==3)projects();else if(tab==4)steps();else if(tab==5)stock();else settings();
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
  btn(0,4,running?"Pause":"Run queue",running||!queue.isEmpty()&&!BlueprintMod.busy(),()->{
   if(running)pause();else{go();onClose();}
  });
  btn(1,4,"Steps",!queue.isEmpty()&&queue.get(selected).kind==Kind.PROJECT,()->{tab=4;steps=0;});
  btn(2,4,"Clear",!running&&(!queue.isEmpty()||home!=null),()->{queue.clear();home=null;status="Ready";});
  btn(3,4,"Done",true,this::onClose);
 }
 /** The jobs of the selected project, with their state and what each one waits for. */
 private void steps(){
  if(selected>=queue.size()||queue.get(selected).kind!=Kind.PROJECT){tab=0;list();return;}
  var p=queue.get(selected).project;var l=Projects.steps(minecraft,p);
  label(p+(p.shortage.isEmpty()?"":"   /   short of "+blueprint.mod.core.project.Supplies.list(p.shortage)),0xffc4d3dd);
  steps=Math.max(0,Math.min(steps,(l.size()-1)/8*8));
  for(int i=steps;i<steps+8;i++){
   if(i<l.size()){
    var s=l.get(i);
    label((i+1)+"   "+s.name()+"   /   "+s.state()+(s.why().isEmpty()?"":": "+s.why()),switch(s.state()){case "done"->0xff8fe08f;case "failed","skipped"->0xffffc376;case "running","waiting"->0xff8cdcfb;default->-1;});
   }else y+=16;
  }
  btn(0,3,"Previous",steps>0,()->steps-=8);btn(1,3,"Back",true,()->tab=0);btn(2,3,"Next",steps+8<l.size(),()->steps+=8);
 }
 /** Ready-made projects: pick one, see what it does or what it still needs, add it. */
 private void projects(){
  var all=Projects.Preset.values();
  for(int i=0;i<=all.length;i++){
   if(i==all.length){btn(i%3,3,BlueprintMod.t(Directing.on(minecraft)?"plan.stop":"plan.all").getString(),true,this::plan);y+=20;break;}
   var x=all[i];
   btn(i%3,3,(x==preset?"> ":"")+x.title,true,()->preset=x);
   if(i%3==2)y+=20;
  }
  String no=Projects.lacks(preset);
  label(preset.what,0xffc4d3dd);
  boolean mine=preset==Projects.Preset.FUND&&no==null; // two fields more: without the line above them all of it still fits the smallest page, 240 high
  if(!mine)label(no==null?"Ready to add. Its steps are planned for what you have now":no,no==null?0xffb6ecab:0xffffc376);
  if(mine){field("Ore to mine",ore,v->ore=v);field("How much",mined,v->mined=v);}
  if(preset==Projects.Preset.RESTORE){btn(0,1,"Blocks the blueprint does not have   /   "+(extras?"take them out too":"leave them"),true,()->extras=!extras);y+=21;}
  if(preset!=Projects.Preset.TRYOUT)field("Your money it may spend",budget,v->budget=v);
  btn(0,3,"Priority   /   "+priorities[priority],true,()->priority=(priority+1)%3);
  btn(1,3,"Add project",no==null,()->{
   try{
    double money=budget.isBlank()?0:Double.parseDouble(budget.trim().replace(",",""));
    if(!(money>=0)||Double.isInfinite(money)){note="Money: 0 or more";return;}
    String bad=Projects.add(minecraft,preset,new Projects.Ask(priority,ore,Integer.parseInt(mined.trim()),money,extras));
    if(bad!=null)note=bad;else{extras=false;selected=queue.size()-1;tab=0;}
   }catch(NumberFormatException e){note="Use plain numbers";}
  });
  btn(2,3,"Cancel",true,()->tab=0);
 }
 /** Everything that leads to the loaded blueprint, one project after the other, with the money typed here as the limit. */
 private void plan(){
  if(Directing.on(minecraft)){Directing.stop(minecraft);note="The plan is stopped";return;}
  try{
   String no=Directing.start(minecraft,budget.isBlank()?0:Double.parseDouble(budget.trim().replace(",","")));
   if(no!=null)note=no;else onClose();
  }catch(NumberFormatException e){note="Use plain numbers";}
 }
 private void move(int by){
  var t=queue.remove(selected);selected+=by;t.priority=queue.get(selected-(by>0?1:0)).priority;queue.add(selected,t);
 }
 private void choose(int by){
  note="";
  kind=OFFERED.get(Math.floorMod(OFFERED.indexOf(kind)+by,OFFERED.size()));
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
  btn(1,2,"At night   /   "+new String[]{"Indoors first","Wait for day","As by day"}[night.ordinal()],true,()->night=blueprint.mod.core.project.Chooser.Night.values()[(night.ordinal()+1)%3]);y+=21;
  btn(0,1,"Attack tools   /   "+new String[]{"Default","No damageable tools","Protect last 10 durability","Pickaxes only","Axes only"}[tools],true,()->tools=(tools+1)%5);y+=21;
  btn(0,2,"Finished farms   /   "+(tryOut?"projects try them out":"not tried out"),true,()->tryOut=!tryOut);
  btn(1,2,"Own tables, furnaces   /   "+(takeStations?"taken along":"left there"),true,()->takeStations=!takeStations);y+=21;
  btn(1,2,"Restock   /   "+(restock?"on":"off"),true,()->tab=5);
  btn(0,2,"Apply limits",true,()->{
   try{
    int r=Integer.parseInt(range),f=Integer.parseInt(reserved),d=heightY.equalsIgnoreCase("auto")?-999:Integer.parseInt(heightY),
     g=spacing.equalsIgnoreCase("auto")?0:Integer.parseInt(spacing);
    if(r<0||f<0||f>35||d!=-999&&(d< -60||d>300)||g<0||g>32){note="Radius ≥0, slots 0–35, Y -60–300, gap 0–32";return;}
    radius=r;free=f;depth=d;gap=g;tab=0;
   }catch(NumberFormatException e){note="Use whole numbers or auto for Y and gap";}
  });
 }
 /** What should never run out, and whether the queue sees to it. */
 private void stock(){
  btn(0,1,"Between tasks   /   "+(restock?"what runs low is got again":"nothing is got by itself"),true,()->restock=!restock);y+=21;
  label("With a marked chest also food, tools and coal. It buys nothing",0xffc4d3dd);
  field("Item ID",stockId,v->stockId=v);
  field("Always have",least,v->least=v);
  btn(0,2,"Keep this in stock",keep.size()<9,()->note=Restock.mark(stockId,least));
  btn(1,2,"Back",true,()->tab=2);y+=21;
  label(keep.isEmpty()?"Nothing marked yet":"Press one to take it off the list",0xffc4d3dd);
  int i=0;
  for(var e:keep.entrySet()){
   btn(i%3,3,e.getKey().replace("minecraft:","").replace('_',' ')+" "+e.getValue(),true,()->keep.remove(e.getKey()));
   if(++i%3==0)y+=20;
  }
 }
}
