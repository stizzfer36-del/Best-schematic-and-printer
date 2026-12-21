package blueprint.mod;

import blueprint.mod.core.Disk;
import blueprint.mod.core.run.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import static blueprint.mod.BlueprintMod.*;

/** Converts verified Run Coach placement changes into ordinary, movable Printer jobs. */
final class Demonstration {
 record Mark(int part,int tick,BlockPos at,String state) {}
 record Pattern(String name,List<Mark> cells) {}
 static List<Pattern> patterns=List.of();
 static int index=-1,repeats=1;
 static boolean reading;
 static String id="";
 static BlockPos pos(JsonArray a){
  return new BlockPos((int)Math.round(a.get(0).getAsDouble()),(int)Math.round(a.get(1).getAsDouble()),(int)Math.round(a.get(2).getAsDouble()));
 }
 static String id(String s){return s.substring(s.indexOf('{')+1,s.indexOf('}'));}
 static BlockState state(String raw){
  CompoundTag tag=new CompoundTag(),props=new CompoundTag();
  tag.putString("Name",id(raw));
  if(raw.contains("[")){
   for(String pair:raw.substring(raw.indexOf('[')+1,raw.lastIndexOf(']')).split(",")){
    String[] kv=pair.trim().split("=",2);props.putString(kv[0],kv[1]);
   }
   tag.put("Properties",props);
  }
  return Formats.state(tag,Formats.NOW);
 }
 static List<Pattern> read(Path run)throws Exception{
  Map<BlockPos,Mark> approved=new HashMap<>(),placed=new LinkedHashMap<>();
  List<Pattern> result=new ArrayList<>();
  int part=-1;
  try(var lines=Files.newBufferedReader(run.resolve("workflow.jsonl"))){
   for(String line;(line=lines.readLine())!=null;){
    var o=JsonParser.parseString(line).getAsJsonObject();
    String action=o.get("action").getAsString();int tick=o.get("tick").getAsInt();
    if(action.equals("begin")){part=o.get("part").getAsInt();approved.clear();placed.clear();}
    if(action.equals("use")){
     var d=o.getAsJsonObject("data");var p=pos(d.getAsJsonArray("target"));
     var side=net.minecraft.core.Direction.valueOf(d.get("face").getAsString());
     String held=d.get("held").getAsString();
     approved.put(p.relative(side),new Mark(part,tick,p,held));
    }
    if(action.equals("blockChange")){
     var a=o.getAsJsonArray("data");var p=pos(a.get(0).getAsJsonArray());
     String raw=a.get(2).getAsString(),block=id(raw);
     placed.remove(p);Mark press=approved.remove(p);
     if(press!=null&&tick-press.tick<=10&&block.equals(press.state)&&!block.equals("minecraft:air"))
      placed.put(p,new Mark(part,tick,p,raw));
    }
    if(action.equals("end")){
     List<Mark> group=new ArrayList<>();Mark prev=null;
     for(var m:placed.values()){
      if(prev!=null&&(m.tick-prev.tick>160||m.at.distManhattan(prev.at)>10||group.size()>=512)){
       add(result,run,part,group);group.clear();
      }
      group.add(m);prev=m;
     }
     add(result,run,part,group);
    }
   }
  }
  result.sort(Comparator.comparingInt((Pattern p)->p.cells.size()).reversed());
  return result;
 }
 static void add(List<Pattern> out,Path run,int part,List<Mark> group){
  if(group.size()>=2)out.add(new Pattern("coach-"+run.getFileName()+"-"+part+"-"+group.getFirst().tick,List.copyOf(group)));
 }
 static Path export(Pattern pattern,int n,Path folder)throws Exception{
  if(n<1||n>8)throw new IllegalArgumentException("repeat limit");
  var cells=new TreeMap<BlockPos,BlockState>();
  BlockPos lo=pattern.cells.getFirst().at,hi=lo;
  for(var m:pattern.cells){lo=BlockPos.min(lo,m.at);hi=BlockPos.max(hi,m.at);}
  var size=hi.subtract(lo).offset(1,1,1);
  var stride=size.getX()>=size.getZ()?new BlockPos(size.getX(),0,0):new BlockPos(0,0,size.getZ());
  for(var m:pattern.cells){
   var state=state(m.state);
   if(state.isAir()||state.hasBlockEntity()||Placement.secondHalf(state))throw new IllegalArgumentException("Unsupported state "+m.state);
   for(int i=0;i<n;i++)cells.put(m.at.subtract(lo).offset(stride.multiply(i)),state);
  }
  var full=size.offset(stride.multiply(n-1));
  if((long)full.getX()*full.getY()*full.getZ()>1000000)throw new IllegalArgumentException("Select a smaller clip");
  String name=pattern.name+"-x"+n;
  Path old=folder.resolve(name+".nbt");
  if(Files.isRegularFile(old)){
   var loaded=Formats.read(old);if(loaded.cells.size()==cells.size()&&cells.entrySet().stream().allMatch(e->loaded.cells.containsKey(e.getKey())&&loaded.cells.get(e.getKey()).state().equals(e.getValue())))return old;
  }
  return Formats.write(folder,name,".nbt",cells,full);
 }
 static void preview(boolean repeat){
  try{
   if(patterns.isEmpty()){printer.status="No completed build group in the latest recording";return;}
   if(repeat&&index>=0)repeats=repeats==8?1:repeats*2;
   else{index=(index+1)%patterns.size();repeats=1;}
   load(export(patterns.get(index),repeats,dir));
   printer.status="Recording "+(index+1)+"/"+patterns.size()+" x"+repeats+" • "+placement.world.size()+" blocks. B to review";
  }catch(Exception ex){printer.status="Recording: "+ex.getMessage();LOG.warn("Recorded preview",ex);}
 }
 /** The latest finished Run Coach recording. */
 static Path latest()throws java.io.IOException{
  try(var dirs=Files.list(dir.resolveSibling("runcoach"))){
   return dirs.filter(p->p.getFileName().toString().matches("[0-9]+")&&Files.isRegularFile(p.resolve("profile-1.json")))
    .max(Comparator.comparing(Path::toString)).orElseThrow();
  }
 }
 /** What was done again and again in the latest recording, as steps relative to each other: rows, columns, zigzags, each with its pace and where the feet stood. */
 static volatile List<Patterns.Pattern> actions=List.of();
 /** The recording against the bot's own log, one line for each number. */
 static volatile List<String> compared=List.of();
 private static final int TAIL=8_000_000;
 /** The end of a log that may have grown very long, from a whole line on. */
 private static List<String> tail(Path file)throws java.io.IOException{
  if(!Files.isRegularFile(file))return List.of();
  try(var in=new java.io.RandomAccessFile(file.toFile(),"r")){
   long from=Math.max(0,in.length()-TAIL);in.seek(from);byte[] b=new byte[(int)(in.length()-from)];in.readFully(b);
   var l=new ArrayList<>(new String(b,java.nio.charset.StandardCharsets.UTF_8).lines().toList());if(from>0&&!l.isEmpty())l.removeFirst();return l;
  }
 }
 /** Reads one recording and the bot's logs, works out both, and writes them beside the logs (compare.txt, patterns.json). Not on the game thread. */
 static List<String> study(Path run)throws java.io.IOException{
  Trace you;try(var lines=Files.newBufferedReader(run.resolve("workflow.jsonl"))){you=Trace.coach("you",lines.lines()::iterator);}
  Path logs=dir.resolve("logs");Trace bot=Trace.bot("bot",tail(logs.resolve("decisions.jsonl")),tail(logs.resolve("placements.jsonl")));
  var found=Patterns.of(you);var out=new ArrayList<String>();
  out.add("Recording "+run.getFileName()+": "+Compare.side(you).breaks()+" blocks broken, "+Compare.side(you).places()+" placed; bot's log: "+Compare.side(bot).breaks()+" and "+Compare.side(bot).places());
  out.addAll(Compare.text(Compare.lines(you,bot)));
  for(var p:found.subList(0,Math.min(12,found.size())))out.add("pattern "+p.name()+": "+p.times()+" times in a row, seen "+p.seen()+" times, "+Math.round(p.ticks())+" ticks a block"+(p.stand()==null?"":p.walks()?", walking along":", from one place"));
  if(Mind.stay.learn(run.getFileName().toString(),you)>0)Mind.stay.save();
  for(var k:List.of(Trace.Kind.BREAK,Trace.Kind.PLACE)){String s=Mind.stay.told(k);if(!s.isEmpty())out.add(s);}
  if(!you.other.isEmpty())out.add("in the recording but not used here: "+you.other);
  if(you.unread+bot.unread>0)out.add(you.unread+" lines of the recording and "+bot.unread+" of the log could not be read");
  Files.createDirectories(logs);Files.write(logs.resolve("compare.txt"),out);Disk.write(logs.resolve("patterns.json"),Disk.GSON.toJson(found));
  actions=List.copyOf(found);compared=List.copyOf(out);return out;
 }
 static void request(Minecraft mc,boolean repeat){
  if(reading||mc.player==null||mc.gui.screen()!=null||printer.on())return;
  var level=mc.level;reading=true;
  CompletableFuture.runAsync(()->{
   try{
    Path run=latest();
    try{for(String line:study(run))LOG.info("recording: {}",line);}catch(Exception e){LOG.warn("Recording against the bot's log",e);}
    var groups=read(run);
    mc.execute(()->{
     reading=false;
     if(level!=mc.level||mc.player==null||printer.on()||mc.gui.screen()!=null)return;
     if(!run.toString().equals(id)){index=-1;id=run.toString();}
     patterns=groups;if(index>=groups.size())index=-1;
     preview(repeat);
    });
   }catch(Exception e){mc.execute(()->{reading=false;printer.status="Finish a Run Coach recording first";LOG.warn("Recording import",e);});}
  });
 }
}
