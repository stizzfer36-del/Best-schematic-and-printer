package blueprint.mod;

import blueprint.mod.core.Cell;
import blueprint.mod.core.PerDimension;
import blueprint.mod.core.plan.*;
import blueprint.mod.core.run.Latency;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Monster;

/** Survival coordinator. Uses the Printer's input thread, normal inventory clicks and permission gates. */
final class Survival {
	private static final Set<String> FOOD_ANIMALS=Set.of("cow","pig","sheep","rabbit");
	static boolean recover = true;
	final Printer.Job j;
	final Gather g;
	final Set<BlockPos> stations=new HashSet<>();
	boolean active;
	private BlockPos table,furnace;
	private Class<?> opening;
	private long lastSurvey=-100,lastDark=-600;
	private Item wood;
	Survival(Printer.Job j){this.j=j;g=j.gather;}
	boolean owns(Screen s){
		return opening!=null&&s instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen
			&&screen.getMenu()==j.mc.player.containerMenu&&opening.isInstance(screen.getMenu());
	}
	void vitals(){
		if(j.age-lastSurvey<10)return;
		lastSurvey=j.age;
		var player=j.mc.player;
		// low health is answered in one place, Printer.Job.care(), and fire, lava, breath and falls in Perils
		if(!BlueprintMod.care.fight()){ // for the moment only: the player's own switch stays as it is
			boolean moment=BlueprintMod.care.fighting(),near=!j.level.getEntitiesOfClass(Monster.class,player.getBoundingBox().inflate(6),m->m.isAlive()&&m.hasLineOfSight(player)).isEmpty();
			if(near&&!moment)j.say("recover","hostile nearby: fighting back");
			if(near||moment&&j.fight.busy())BlueprintMod.care.fightNow(200); // a fight that has begun is brought to its end
		}
		if(j.age-lastDark>=600&&darkUnsafe()){lastDark=j.age;j.say("recover","dark outside: looking for light");}
		if(j.age-lastField>=200)field();
	}
	/** Night over the land: instead of standing in a hole until morning it digs for the iron or the diamonds it still lacks. False: nothing to do down there, or it is still up here in the dark. */
	private boolean below(){
		if(!Flow.on||j.pr().oldHands||!pick(Items.STONE_PICKAXE,Items.IRON_PICKAXE)||pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE))return false;
		j.say("survive","night: down to work under ground");boolean was=g.busy;g.busy=true;
		try{var f=new Flow(j);f.tools();f.diamonds();}finally{g.busy=was;}
		return !darkUnsafe();
	}
	private boolean darkUnsafe(){
		BlockPos feet=j.feet();
		return j.level.isDarkOutside()&&j.level.canSeeSky(feet)&&j.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,feet)<8;
	}
	/** The time of day, 0 to 23999. */
	long time(){return Math.floorMod(j.level.getDefaultClockTime(),24000L);}
	Daylight.Sky sky(){return Daylight.sky(time(),j.level.getSkyDarken());}
	/** Seconds until monsters come out where the character stands; infinite under a roof. */
	double light(){return j.level.canSeeSky(j.feet())?Daylight.light(time(),sky()):Double.POSITIVE_INFINITY;}
	/** Is it too late (or too stormy) to start something outside that takes this long? */
	boolean late(double seconds){return j.level.canSeeSky(j.feet())&&!Daylight.go(time(),sky(),seconds);}
	/** Seconds on foot from here back to where the job began. */
	double wayHome(){return j.home==null?0:j.feet().distManhattan(j.home)/4.3;}
	final Set<BlockPos> trees=new HashSet<>();
	boolean tree(BlockPos p){
		if(trees.contains(p))return true;
		if(!looksLikeTree(p))return false;
		trees.add(p.immutable());return true;
	}
	boolean looksLikeTree(BlockPos p){
		for(int y=0;y<34;y++){ // jungle and spruce giants have their leaves far up
			BlockPos q=p.above(y);
			var s=j.sight.get(q);if(s!=null&&s.is(BlockTags.LEAVES))return true;
			if(!j.level.getBlockState(q).is(BlockTags.LOGS))break;
			for(Direction d:Direction.Plane.HORIZONTAL){var n=j.sight.get(q.relative(d));if(n!=null&&n.is(BlockTags.LEAVES))return true;}
		}
		return false;
	}
	int missing(Item it){
		int n=0;
		for(var e:j.want.entrySet())if(Steps.item(e.getValue())==it&&!Placement.secondHalf(e.getValue())&&!Placement.done(j.level.getBlockState(e.getKey()),e.getValue()))n++;
		return n;
	}
	final Set<BlockPos> visited=new HashSet<>();
	static boolean safeFoodAnimal(Animal a) {
		return a != null && a.isAlive() && !a.isBaby() && !a.hasCustomName() && !a.isLeashed()
			&& (!(a instanceof TamableAnimal t) || !t.isTame())
			&& FOOD_ANIMALS.contains(BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath());
	}
	/** Blocks round an animal in which nobody may stand who must not be hurt: as far as Fight itself looks for bystanders before every blow. It was 8, and one named cow in the field meant that nothing was ever hunted. */
	private static final double ELBOW=2;
	/** Food that is nobody's: a safe kind (above), left to itself by the game (no NoAI, not kept), away from the owner's builds and the blueprint,
	 *  and with nobody right beside it who must not be hurt (a villager, a pet, somebody named, a player, a golem): a blow there could catch them. */
	boolean wild(Animal a) {
		if (!safeFoodAnimal(a) || a.isNoAi() || a.isPersistenceRequired()) return false; BlockPos at = a.blockPosition();
		for (BlockPos q : j.sight.near(at, 8, 3, MADE)) if (!stations.contains(q) && !Gather.ours.contains(q)) return false; // made blocks from the index, not 2,023 cells looked up one by one
		if (nearWant(at)) for (BlockPos p : j.want.keySet()) if (p.distSqr(at) < 24 * 24) return false;
		for (var e : j.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, a.getBoundingBox().inflate(ELBOW, ELBOW, ELBOW), e -> e != a && e != j.mc.player && e.isAlive()))
			if (!(e instanceof Animal o && safeFoodAnimal(o)) && Combat.side(j.mc.player, e, false) != Combat.Side.FOE) return false;
		return true;
	}
	/** Kinds of block somebody made. */ private static final java.util.function.Predicate<net.minecraft.world.level.block.Block> MADE = b -> Gather.madeBlock(b.defaultBlockState());
	/** The blueprint's box, worked out once per blueprint: only an animal near the box needs the block-by-block check. */ private Object boxOf; private int boxSize; private BlockPos lo, hi;
	boolean nearWant(BlockPos at) {
		if (j.want.isEmpty()) return false; if (boxOf != j.want || boxSize != j.want.size()) { boxOf = j.want; boxSize = j.want.size(); int[] m = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}; for (BlockPos p : j.want.keySet()) { m[0] = Math.min(m[0], p.getX()); m[1] = Math.min(m[1], p.getY()); m[2] = Math.min(m[2], p.getZ()); m[3] = Math.max(m[3], p.getX()); m[4] = Math.max(m[4], p.getY()); m[5] = Math.max(m[5], p.getZ()); } lo = new BlockPos(m[0], m[1], m[2]); hi = new BlockPos(m[3], m[4], m[5]); }
		long dx = Math.max(0, Math.max(lo.getX() - at.getX(), at.getX() - hi.getX())), dy = Math.max(0, Math.max(lo.getY() - at.getY(), at.getY() - hi.getY())), dz = Math.max(0, Math.max(lo.getZ() - at.getZ(), at.getZ() - hi.getZ())); return dx * dx + dy * dy + dz * dz < 24 * 24;
	}
	boolean huntFood() {return huntFood(false);}
	boolean huntFood(boolean more) {
		var player=j.mc.player;
		if(!more&&j.find(s->Care.plain(s)&&Care.worth(s,player.getFoodData().getFoodLevel(),player.getFoodData().getSaturationLevel())>0)>=0)return true;
		List<Animal> animals=j.level.getEntitiesOfClass(Animal.class,player.getBoundingBox().inflate(16,6,16),a->wild(a)&&(j.pr().oldHands||player.hasLineOfSight(a)));
		animals.sort(Comparator.comparingDouble(a->a.distanceToSqr(player)));
		for(Animal animal:animals){
			if(Math.abs(animal.getY()-player.getY())>6)continue;
			int before=j.count(Items.BEEF)+j.count(Items.PORKCHOP)+j.count(Items.MUTTON)+j.count(Items.RABBIT)
				+j.count(Items.COOKED_BEEF)+j.count(Items.COOKED_PORKCHOP)+j.count(Items.COOKED_MUTTON)+j.count(Items.COOKED_RABBIT);
			if(!j.fight.forage(animal,360))continue; // bare hands take ten blows, and it runs after the first
			g.collect(animal.blockPosition());
			for(Item food:List.of(Items.BEEF,Items.PORKCHOP,Items.MUTTON,Items.RABBIT,Items.COOKED_BEEF,Items.COOKED_PORKCHOP,Items.COOKED_MUTTON,Items.COOKED_RABBIT))g.sweep(food);
			int after=j.count(Items.BEEF)+j.count(Items.PORKCHOP)+j.count(Items.MUTTON)+j.count(Items.RABBIT)
				+j.count(Items.COOKED_BEEF)+j.count(Items.COOKED_PORKCHOP)+j.count(Items.COOKED_MUTTON)+j.count(Items.COOKED_RABBIT);
			if(after>before){j.say("food collected",(after-before)+" meat from a "+animal.getType().toShortString());return true;}
		}
		if(harvestMarkedCrop())return j.find(s->Care.plain(s)&&Care.worth(s,player.getFoodData().getFoodLevel(),player.getFoodData().getSaturationLevel())>0)>=0;
		return false;
	}
	boolean harvestMarkedCrop(){
		if(!Gather.ready())return false;
		for(var p:BlockPos.betweenClosed(BlockPos.min(Gather.a,Gather.b),BlockPos.max(Gather.a,Gather.b))){
			if(!j.level.hasChunkAt(p))continue;
			var state=j.level.getBlockState(p);
			if(state.getBlock() instanceof CropBlock crop&&crop.isMaxAge(state)&&g.insideMarked(p)&&harvestAndReplant(p.immutable()))return true;
		}
		return false;
	}
	boolean explore(boolean woodSearch){
		if(Gather.ready()||!g.free&&j.mc.player.getFoodData().getFoodLevel()<=7||darkUnsafe()||late(40+wayHome())||turnBack("explore",30,Rations.Work.GATHER))return false;
		g.lookAround(woodSearch?null:Items.WHEAT_SEEDS,woodSearch);var at=j.feet();visited.add(at);
		var f=Planner.flood(j.level,at,at,32,null,1,j::breathe);
		double best=Double.NEGATIVE_INFINITY;BlockPos goal=null;String w=Recall.world(j);long now=System.currentTimeMillis();var land=Recall.terrain();
		for(var p:f.prev.keySet()){
			if(f.cost.get(p)>38||p.distManhattan(at)<10||p.distManhattan(j.home)>60||!g.ground(p))continue;
			double score=36;
			for(var v:visited)score=Math.min(score,p.distManhattan(v));
			if(score<8)continue;
			for(Direction d:Direction.Plane.HORIZONTAL){
				var q=p.relative(d);
				var s=j.sight.get(q);if(s!=null&&(woodSearch?s.is(BlockTags.LOGS):s.is(Blocks.SHORT_GRASS)))score+=40;
			}
			score-=f.cost.get(p)*.18;
			if(score>0)score=Math.max(0,score-4*j.miner.perils.feared(p)); // rather not where it was attacked again and again
			if(woodSearch)score-=10*land.known(w,Recall.cell(p),now); // ground that was looked at, also in earlier sessions, comes last
			if(score>best&&f.path(p).stream().allMatch(g::routeSafe)){best=score;goal=p;}
		}
		if(goal==null)return false;
		j.say("explore",goal.toShortString());return g.travel(goal,f,null);
	}
	/** Going further would leave too little for the way home: said once and taken as "no". */
	private boolean turnBack(String doing,double next,Rations.Work work){
		String why=g.free?g.away(next):Ready.turnBack(j,j.home,next,work);
		if(why==null)return false;
		j.say("turn back",doing+": "+why);
		return true;
	}
	boolean exploreFor(Item need){
		if(need==null||!Set.of(Items.COBBLESTONE,Items.COAL,Items.RAW_IRON,Items.RAW_COPPER,Items.DIAMOND,Items.REDSTONE,Items.QUARTZ).contains(need))return false;
		if(!j.survival.active||Gather.ready()||!g.free&&j.mc.player.getFoodData().getFoodLevel()<=7||darkUnsafe()||turnBack("explore",30,Rations.Work.GATHER))return false;
		g.lookAround(need,false);var at=j.feet();var f=Planner.flood(j.level,at,at,48,null,2,j::breathe);BlockPos goal=null;double best=-1e9;
		for(var p:f.prev.keySet()){
			if(p.getY()>=at.getY()-3||f.cost.get(p)>55||p.distManhattan(j.home)>80||visited.contains(p)||!g.ground(p))continue;
			double score=(at.getY()-p.getY())*1.2+(j.level.canSeeSky(p)?0:20)-f.cost.get(p)*.45;
			if(score>best&&f.path(p).stream().allMatch(g::routeSafe)){best=score;goal=p;}
		}
		if(goal==null)return g.under(need);
		visited.add(goal.immutable());j.say("explore",BuiltInRegistries.ITEM.getKey(need).getPath()+" route via "+goal.toShortString());
		return g.travel(goal,f,null);
	}
	/** Planks of one kind that may be used, this many: the kind there is most use for (held stock first, then what stands nearest). Which one: "wood". */
	boolean logs(int planks){
		Share share=share("craft");
		GameBook book=GameBook.of(j);
		List<String> kinds=new ArrayList<>();
		for(Cookbook.Recipe r:book.ways(id(Items.CRAFTING_TABLE)))if(!r.cells().isEmpty())for(String o:r.cells().getFirst())if(!kinds.contains(o))kinds.add(o);
		wood=null;
		seenLogs=null;
		String best=Kitchen.pick(kinds,planks,share.free(ordinary()),book,this::effort);
		if(best==null)return false;
		Item it=BlueprintAccounting.item(best);
		if(!supply(it,share.target(best,planks)))return false;
		wood=it;
		return true;
	}
	/** Sticks in the bag, at least this many. */
	boolean sticks(int n){return supply(Items.STICK,n);}
	BlockPos station(Block block){
		var at=j.feet();
		for(var p:BlockPos.betweenClosed(at.offset(-4,-2,-4),at.offset(4,2,4)))
			if(j.level.getBlockState(p).is(block)&&!outOfReach.contains(p)&&(block==Blocks.CRAFTING_TABLE||(stations.contains(p)||Gather.ours.contains(p))&&!Projects.fetches(p)))return p.immutable();
		if(j.count(block.asItem())==0)return null;
		j.sight.touch(at);j.sight.touch(at.below());for(Direction d:Direction.Plane.HORIZONTAL){BlockPos q=at.relative(d);if(j.level.getBlockState(q).getCollisionShape(j.level,q).isEmpty()){j.sight.touch(q);j.sight.touch(q.below());}} // what it stands on, and the floor right beside it: fresh out of the rock it had not looked down yet, and nothing could be set up
		// two steps away on the same level first; standing in a dug hollow, one level up or down, or one or three steps away
		for(int dy:new int[]{0,1,-1})for(int far:new int[]{2,1,3})for(Direction dir:Direction.Plane.HORIZONTAL){
			var p=at.relative(dir,far).above(dy);if(!g.ground(p)||!j.level.getBlockState(p).isAir()||j.want.containsKey(p)||!j.level.getBlockState(p.above()).isAir()||g.onWay(p))continue;
			if(put(p,block)){stations.add(p);Gather.ours.add(p.immutable());return p;}
		}
		return niche(block);
	}
	/** Set down where it works: the way that has to stay open is the one from here, not the one back to where the day began. At the bottom of a shaft there is none of that kind. */
	private boolean put(BlockPos p,Block block){
		if(hides(p))return false;var home=j.home;j.home=j.feet();
		try{
			BlockState want=block.defaultBlockState();var front=net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
			if(!j.pr().oldHands&&want.hasProperty(front)){ // whichever way it looks is all the same: towards whoever sets it down, so that it goes in from right here
				Vec3 eye=j.mc.player.getEyePosition(),c=Vec3.atCenterOf(p);Direction to=Direction.getNearest((int)Math.signum(Math.abs(eye.x-c.x)>=Math.abs(eye.z-c.z)?eye.x-c.x:0),0,(int)Math.signum(Math.abs(eye.x-c.x)>=Math.abs(eye.z-c.z)?0:eye.z-c.z),Direction.NORTH);
				if(j.place(p,want.setValue(front,to),false))return true;
			}
			return j.place(p,want,false);
		}finally{j.home=home;}
	}
	/** Would a block here stand in front of a table or furnace that can be opened from here now? */
	private boolean hides(BlockPos p){
		var at=j.feet();
		for(var o:BlockPos.betweenClosed(at.offset(-4,-2,-4),at.offset(4,3,4))){
			if(!stations.contains(o)&&!Gather.ours.contains(o)||!j.level.getBlockState(o).is(Blocks.CRAFTING_TABLE)&&!j.level.getBlockState(o).is(Blocks.FURNACE))continue;
			var q=o.immutable();if(ovens.shows(q,q.above(300))&&!ovens.shows(q,p))return true;
		}
		return false;
	}
	/** No room, as in a tunnel one block wide: one block out of the wall, and it stands in there. */
	private BlockPos niche(Block block){
		if(j.level.canSeeSky(j.feet())||!j.mc.player.onGround())return null;
		int cut=0; // three holes in the wall and nothing would go in: the reason is another one
		for(int far=0;far<3;far++)for(Direction along:far==0?List.of(Direction.NORTH):List.copyOf(Direction.Plane.HORIZONTAL.stream().toList())){
			BlockPos from=j.feet().relative(along,far);if(far>0&&!(j.level.getBlockState(from).isAir()&&j.level.getBlockState(from.above()).isAir()&&j.level.getBlockState(j.feet().relative(along)).isAir()))continue;
			for(Direction d:Direction.Plane.HORIZONTAL)for(int up:new int[]{0,1}){
				BlockPos p=from.relative(d).above(up);
				if(j.level.getBlockState(p).isAir()||!g.niche(p))continue;
				if(++cut>3)return null;
				if(!j.miner.pick.cut(p)||!j.level.getBlockState(p).isAir())continue;
				if(j.miner.pick.leak(p)!=null){j.miner.pick.calm(p);continue;}
				j.ticks(1);if(put(p,block)){stations.add(p.immutable());Gather.ours.add(p.immutable());return p.immutable();}
			}
		}
		return null;
	}
	// ---- tables and furnaces: the ones that stand are used again, also in later jobs ----
	private static final PerDimension<Stations> stood=new PerDimension<>("stations",Stations::new);
	/** What is remembered of this dimension of this world; its own ones are known to the rest of the mod again. */
	static Stations stood(){return stood.in(Mind.here,dimension());}
	/** Null outside a world. */
	static String dimension(){var l=net.minecraft.client.Minecraft.getInstance().level;return l==null?null:l.dimension().identifier().toString();}
	static BlockPos pos(Cell c){return new BlockPos(c.x(),c.y(),c.z());}
	static Cell cell(BlockPos p){return new Cell(p.getX(),p.getY(),p.getZ());}
	private final Set<BlockPos> outOfReach=new HashSet<>();
	/** The next table or furnace to use: one that stands near, the one in the bag set down, or a new one. Null: none can be had. */
	private BlockPos workplace(String kind,Block block,BlockPos now){
		double make=another(block);int most=make>=60?96:22;
		boolean own=block!=Blocks.CRAFTING_TABLE; // a furnace that is not its own may hold somebody's things
		List<Stations.Place> l=new ArrayList<>(stood().of(kind));
		if(now!=null)l.add(new Stations.Place(kind,cell(now),true,0));
		boolean carried=j.count(block.asItem())>0;
		var c=Stations.choose(cell(j.feet()),l,p->{
			BlockPos at=pos(p.at());
			if(!j.level.hasChunkAt(at)||outOfReach.contains(at)||own&&(!p.own()||Projects.fetches(at)))return false; // one that the queue comes back for keeps what is in it
			if(j.level.getBlockState(at).is(block))return true;
			stood().gone(p.at());
			return false;
		},carried,j.pr().oldHands?own?25:12:make,j.pr().oldHands?22:most);
		BlockPos at=c==null||c.at()==null?null:pos(c.at());
		if(at!=null&&at.distManhattan(j.feet())>22){ // the one it left further back
			j.say("back to",kind+" at "+at.toShortString()+": another one would cost "+Math.round(make)+" s");
			var was=g.enough;g.enough=()->null;String no;try{no=g.journey(at,6,6);}finally{g.enough=was;}
			if(!no.isEmpty()){outOfReach.add(at);j.say("not reached",kind+" at "+at.toShortString()+": "+no);at=null;}
		}
		if(at==null)at=station(block);
		if(at==null&&!carried&&supply(block.asItem(),1))at=station(block);
		if(at==null)return null;
		Cell here=cell(at);
		boolean mine=stations.contains(at)||Gather.ours.contains(at)||stood().of(kind).stream().anyMatch(p->p.own()&&p.at().equals(here));
		if(mine){stations.add(at);Gather.ours.add(at);}
		stood().saw(kind,here,mine,System.currentTimeMillis());
		return at;
	}
	/** Seconds for one more of it, from what is in the bag and in view right here. */
	private double another(Block block){
		if(block!=Blocks.CRAFTING_TABLE)return stones()>=8?3:9; // eight stones are dug in no time, anywhere
		return wood()>=4?2:!g.candidates(null,true).isEmpty()?6:j.level.canSeeSky(j.feet())?30:90; // below there is no wood
	}
	/** Stones that tools and furnaces can be made of: the game takes any of these. */
	int stones(){int n=0;for(ItemStack x:j.bag())if(x.is(ItemTags.STONE_TOOL_MATERIALS))n+=x.getCount();return n;}
	/** Planks in the bag, logs counted as four. */
	int wood(){int n=0;for(ItemStack x:j.bag())n+=x.is(ItemTags.PLANKS)?x.getCount():x.is(ItemTags.LOGS)?4*x.getCount():0;return n;}
	/** Its own table comes along when there is an axe for it, or no wood for another one: otherwise a new one is quicker. */
	void fold(){
		BlockPos t=table;if(t==null||j.dead||!j.level.getBlockState(t).is(Blocks.CRAFTING_TABLE)||!stations.contains(t)&&!Gather.ours.contains(t)||j.count(Items.CRAFTING_TABLE)>0||t.distManhattan(j.feet())>5)return;
		if(j.find(x->x.is(ItemTags.AXES)&&!Care.worn(x))<0&&wood()>=(j.pr().oldHands?4:12)||j.bag().stream().noneMatch(ItemStack::isEmpty))return;
		if(j.mc.gui.screen()!=null)close();
		j.say("take along","Crafting Table at "+t.toShortString());if(Handover.take(j,t)){
			if(!j.pr().oldHands){j.sight.into(j.mc,t);j.sight.touch(t);if(j.miner.pick.leak(t)!=null)j.miner.pick.calm(t);} // what it held back comes in at once
			table=null;if(!j.pr().oldHands&&j.count(Items.CRAFTING_TABLE)==0&&!j.miner.fetch(t,Items.CRAFTING_TABLE))j.say("take along","the table fell where it cannot be got"); // the search round a building site does not look down here
		}
	}
	/** Nothing to eat was found round here: not looked for again for two minutes, unless an animal comes into view. */
	private BlockPos barren;private long barrenAt=-99999;
	private boolean barren(){return barren!=null&&j.age-barrenAt<2400&&barren.closerThan(j.feet(),48)&&j.level.getEntitiesOfClass(Animal.class,j.mc.player.getBoundingBox().inflate(16,6,16),this::wild).isEmpty();}
	/** A crafting table to work at. */
	boolean bench(){
		if(table!=null&&j.level.getBlockState(table).is(Blocks.CRAFTING_TABLE)&&table.distManhattan(j.feet())<=6&&!outOfReach.contains(table))return true;
		table=workplace("table",Blocks.CRAFTING_TABLE,table);
		return table!=null;
	}
	/** A furnace of its own. While one is cooking it stays that one. */
	boolean stove(){
		if(cooking!=null){furnace=cooking;return true;}
		if(furnace!=null&&j.level.getBlockState(furnace).is(Blocks.FURNACE)&&furnace.distManhattan(j.feet())<=6&&!outOfReach.contains(furnace)&&!Projects.fetches(furnace))return true;
		furnace=workplace("furnace",Blocks.FURNACE,furnace);
		return furnace!=null;
	}
	/** Several crafts in one stay: the table is left open for the next one. */ private boolean stay;private BlockPos opened;
	boolean open(BlockPos p,Class<?> type){
		if(p!=null&&p.equals(opened)&&opening==type&&owns(j.mc.gui.screen()))return true; // still open from the craft before
		if(open1(p,type))return true;
		j.until(()->j.mc.gui.screen()==null&&!j.mc.player.isCrouching()&&j.mc.player.onGround()&&j.mc.player.getDeltaMovement().horizontalDistance()<.02,10);return open1(p,type)||!j.pr().oldHands&&bare(p)&&open1(p,type); // once more after a busy moment: when nothing is open, the body stands still and upright
	}
	/** Rock between the eyes and its own table or furnace is dug away; its other tables and furnaces stay. True: it can be seen now. */
	private boolean bare(BlockPos p){
		if(p==null||p.distManhattan(j.feet())>6)return false;
		for(int n=0;n<5&&!j.dead;n++){
			Vec3 eye=j.mc.player.getEyePosition();BlockPos best=null;double least=99;
			for(Direction d:Direction.values()){
				Vec3 at=Vec3.atCenterOf(p).add(d.getStepX()*.45,d.getStepY()*.45,d.getStepZ()*.45),way=eye.subtract(at);
				if(way.x*d.getStepX()+way.y*d.getStepY()+way.z*d.getStepZ()<.15||way.length()>4.4)continue;
				var h=j.level.clip(new net.minecraft.world.level.ClipContext(eye,at,net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,j.mc.player));BlockPos b=h.getBlockPos();
				if(b.equals(p))return n>0;
				if(stations.contains(b)||Gather.ours.contains(b)||!g.niche(b)||way.length()>=least)continue;
				least=way.length();best=b.immutable();
			}
			if(best==null)return false;
			j.say("clear the view",Printer.name(j.level.getBlockState(best))+" at "+best.toShortString()+" stands before it");if(!j.miner.pick.cut(best))return false;if(j.miner.pick.leak(best)!=null)j.miner.pick.calm(best);
		}
		return false;
	}
	boolean open1(BlockPos p,Class<?> type){
		if(p==null)return false;
		// first walk close enough: the station may be far after other work
		Set<BlockPos> tried=new HashSet<>(); // where it stood and still could not see it: the next nearest place then, not the same one again
		for(int n=0;n<(j.pr().oldHands?1:5)&&!j.dead&&!g.aim(p);n++){
			var f=Planner.flood(j.level,j.feet(),p,24,null,1,j::breathe);BlockPos best=null;double near=1e9;if(n>0)tried.add(j.feet());
			for(var c:f.prev.keySet()){
				if(tried.contains(c)||!Planner.standable(j.level,c))continue;
				var eye=Planner.eye(j.level,c,0);
				if(Planner.line(j.level,j.mc.player,p,c,eye)==null)continue;
				double d=c.distSqr(p);if(d<near){near=d;best=c;}
			}
			if(best==null)return false;tried.add(best);if(!g.travel(best,f,p)&&j.pr().oldHands)return false;
		}
		if(!g.aim(p)||j.mc.player.isCrouching())return false;
		opening=type;j.releaseAll();j.click(j.mc.options.keyUse);
		if(!j.answer(Latency.Kind.SCREEN,()->owns(j.mc.gui.screen()),40,20)){opening=null;return false;}
		opened=p;j.until(()->j.mc.player.containerMenu.getStateId()!=0,6);return true; // the server has sent what lies in it
	}
	void close(){
		opened=null;
		if(!j.dead&&owns(j.mc.gui.screen())){j.later(()->j.mc.player.closeContainer());j.closed();}
		opening=null;
	}
	void click(int slot,int button,ContainerInput action){
		var m=j.mc.player.containerMenu;
		if(!owns(j.mc.gui.screen()))throw new Printer.Halt("workstation closed");
		j.input();j.later(()->{if(j.mc.player.containerMenu==m)j.mc.gameMode.handleContainerInput(m.containerId,slot,button,action,j.mc.player);});j.ticks(2);
	}
	boolean put(Item it,int slot){
		var m=j.mc.player.containerMenu;
		boolean grid=opening!=FurnaceMenu.class;
		// a busy server can undo a click (it sends the old contents back): wait for its answer and try again, as a player would
		for(int tries=0;tries<3;tries++){
			if(!m.getCarried().isEmpty()){ // a click was undone with the stack still in hand: put it back in the bag first
				var held=m.getCarried();int back=-1;
				for(int i=m.slots.size()-36;i<m.slots.size()&&back<0;i++){var q=m.getSlot(i).getItem();if(q.isEmpty()||ItemStack.isSameItemSameComponents(q,held)&&q.getCount()<q.getMaxStackSize())back=i;}
				if(back<0)return false;
				click(back,0,ContainerInput.PICKUP);if(!j.until(() -> m.getCarried().isEmpty(), 2))return false;
				if(!m.getCarried().isEmpty())return false;
			}
			if(grid&&tries>0&&m.getSlot(slot).getItem().is(it))return true;
			int from=-1;
			for(int i=m.slots.size()-36;i<m.slots.size()&&from<0;i++)if(m.getSlot(i).getItem().is(it)&&ApiKit.plain(m.getSlot(i).getItem()))from=i;
			if(from<0)return false;
			click(from,0,ContainerInput.PICKUP);click(slot,1,ContainerInput.PICKUP);
			if(!m.getCarried().isEmpty())click(from,0,ContainerInput.PICKUP);
			if(!grid)return m.getSlot(slot).getItem().is(it)||slot==1;
			for(int t=0;t<10&&!m.getSlot(slot).getItem().is(it);t++)j.tick();
			if(m.getSlot(slot).getItem().is(it))return true;
			j.say("click undone","slot "+slot+" "+it+", cursor "+m.getCarried());
			j.tick();
		}
		return false;
	}
	boolean recipe(Item result,Item... grid){return recipe(result,1,grid);}
	/** Crafts this many sets of the grid at the table, in one open where the recipe book can do it. True when more of the result is in the bag. */
	boolean recipe(Item result,int sets,Item... grid){
		int initial=j.count(result);
		for(int pass=0;pass<3;pass++){
			if(attempt(result,sets,grid))return true;
			if(j.until(()->j.count(result)>initial,Mind.patience(Latency.Kind.SLOT,12)))return true; // the server may still be answering
			if(j.mc.gui.screen()!=null&&!stay||!j.mc.player.inventoryMenu.getCarried().isEmpty())break;
		}
		return false;
	}
	boolean attempt(Item result,Item... grid){return attempt(result,1,grid);}
	boolean attempt(Item result,int sets,Item... grid){
		j.say("craft",result+(sets>1?" x"+sets:""));
		if(!bench()||!open(table,CraftingMenu.class)){
			j.say("blocked","cannot open crafting table");
			if(table!=null&&j.mc.gui.screen()==null){outOfReach.add(table);table=null;} // the next try takes another one
			return false;
		}
		int before=j.count(result);
		boolean good=false;
		try{
			var m=j.mc.player.containerMenu;
			if(inGrid(m)>0){close();if(!open(table,CraftingMenu.class))return false;m=j.mc.player.containerMenu;} // something was left in it: closing gives it back
			for(int i=1;i<=9;i++)if(!m.getSlot(i).getItem().isEmpty())return false;
			picked=grid;
			// the game's recipe book fills the grid itself, as when a player clicks the recipe; by hand only when that fails
			if(placeByBook(m,result,Math.max(1,sets),BOOK_TABLE))click(0,0,ContainerInput.QUICK_MOVE); // a shift-click on the result crafts every set in the grid
			else{
			for(int i=1;i<=9;i++)if(!m.getSlot(i).getItem().isEmpty())return false;
			for(int i=0;i<grid.length;i++)if(grid[i]!=null&&!(sets>1?loadFurnace(m,grid[i],i+1,sets):put(grid[i],i+1))){j.say("craft interrupted","slot "+(i+1)+" needs "+grid[i]+", cursor "+m.getCarried());return false;}
			var shown=m;if(!j.answer(Latency.Kind.SLOT,()->shown.getSlot(0).getItem().is(result),25,25)){j.say("no result",m.getItems().subList(0,10).toString());return false;}
			click(0,0,ContainerInput.QUICK_MOVE);
			}
			good=true;
		}finally{picked=null;if(!stay||!good)close();}
		// the server may answer late: wait for the result in the bag before saying it failed
		return j.until(()->j.count(result)>before,Mind.patience(Latency.Kind.SLOT,20));
	}
	/** One of these that is not worn out; a worn one does not count. */
	boolean fresh(Item it){return fresh(it,1);}
	/** Of this tool with so many uses in all: joins worn ones first when that is cheaper than one more. */
	boolean fresh(Item it,int uses){
		int left=0;
		for(ItemStack x:j.bag())if(x.is(it)&&!Care.worn(x))left+=x.isDamageableItem()?x.getMaxDamage()-x.getDamageValue():uses;
		if(left>=uses)return true;
		if(j.count(it)>1&&Mend.instead(j,x->x.is(it),uses,it,price(it)))return true;
		return supply(it,j.count(it)+1);
	}
	/** Seconds until one more of it is in the bag, material included; infinite when it cannot be had. */
	private double price(Item it){
		if(j.home!=null&&stored(it)>0)return 3;
		seenLogs=null;
		GameBook book=GameBook.of(j);
		Kitchen.Plan p=Kitchen.plan(Map.of(id(it),j.count(it)+1),bag(),share(who).free(ordinary()),book,this::effort,j::breathe);
		double s=0;
		for(var e:p.raw().entrySet())s+=e.getValue()*effort(e.getKey());
		for(var e:p.steps())s+=Mind.meter.seconds("craft",e.out(),e.makes(),3);
		return s;
	}
	// Pick up each source stack once. Split only the final stack when the request is smaller.
    private boolean loadFurnace(AbstractContainerMenu menu,Item item,int slot,int amount){
        if(amount<0||!menu.getCarried().isEmpty())return false;
        for(int k=menu.slots.size()-36;k<menu.slots.size()&&amount>0;k++){
            var source=menu.getSlot(k).getItem();
            if(!source.is(item)||!ApiKit.plain(source))continue;
            var dest=menu.getSlot(slot);
            if(!dest.mayPlace(source)||!dest.getItem().isEmpty()&&!ItemStack.isSameItemSameComponents(dest.getItem(),source))continue;
            int count=source.getCount(),move=Math.min(count,amount);
            click(k,0,ContainerInput.PICKUP);
            if(!menu.getCarried().is(item)||menu.getCarried().getCount()!=count)return false;
            if(move==count)click(slot,0,ContainerInput.PICKUP);
            else for(int i=0;i<move;i++){
                if(!menu.getCarried().is(item)||menu.getCarried().getCount()!=count-i)return false;
                click(slot,1,ContainerInput.PICKUP);
            }
            boolean ok=menu.getCarried().getCount()==count-move;
            if(!menu.getCarried().isEmpty())click(k,0,ContainerInput.PICKUP);
            if(!ok||!menu.getCarried().isEmpty())return false;
            amount-=move;
        }
        return amount==0;
    }
    boolean smelt(int n){return smelt(Items.RAW_IRON,Items.IRON_INGOT,n);}
	/** Until the bag holds n of the result: the furnace is loaded, then emptied again, waiting there only for what is left. */
	boolean smelt(Item raw,Item result,int n){return smelt(raw,result,n,false);}
	/** has: the raw is in the bag already and meant for this. */
	private boolean smelt(Item raw,Item result,int n,boolean has){
		if(j.count(result)>=n)return true;
		adopt();
		if(cooking!=null&&!take()&&cooking!=null)return false; // what the furnace was making first: it is the only one
		if(j.count(result)>=n)return true;
		while(j.count(result)<n){
            int before=j.count(result),target=Math.min(n,before+64);
            int many=ovens.start(raw,result,n,has); // a big one is shared out over several furnaces
            if(many<0||many==0&&!(has?load(raw,result,target):startSmelt(raw,result,target))){
                if(j.count(result)>=target)continue;
                return false;
            }
            if(!take() || j.count(result)<=before)return false;
        }
        return true;
	}
	/** The furnace that is cooking, what for (the result, and how many of it the bag should hold), and the tick it should be done. */
	private BlockPos cooking;private Item cookingResult;private int cookingFor;private long cookingDone,loadedFrom,loading;private BlockPos cookingFrom;
	/** Loads the furnace with fuel and n's worth of raw, closes it and goes on: it smelts (10 s an item) while other work is done. take() empties it.
	 *  What an earlier load left in it (made items, unsmelted ones, another fuel) is taken out first. True when the furnace now cooks for this. */
	boolean startSmelt(Item raw,Item result,int n){
		recover();
		int need=n-j.count(result);
		if(need<=0||need>64||!stove())return false; // the furnace first: it may take the cobblestone that is to be smelted
		Share share=share(who); // raw iron that somebody else holds is not smelted
		if(!supply(raw,share.target(id(raw),need))){j.say("smelt","no "+raw);return false;}
		return load(raw,result,n);
	}
	/** Only what is in the bag: a further furnace is worth no trip. */ private boolean here;
	/** Fuel that nobody has other plans for: what lies in the bag, else some coal or wood is got. Null: none. */
	private Fuel.Load fuel(int need,Item raw){
		for(int k=0;k<3;k++){
			Share share=share("fuel");
			Map<String,Integer> free=share.free(ordinary());
			if(!j.pr().oldHands&&k==0&&Tasks.active==null){boards(need,raw);share=share("fuel");free=new HashMap<>(share.free(ordinary()));int sticks=free.getOrDefault(id(Items.STICK),0)-8;if(sticks>0)free.put(id(Items.STICK),sticks);else free.remove(id(Items.STICK));} // eight sticks stay for the pickaxes: a stick burns for half a piece, and down there is no wood for new ones
			Fuel.Load f=Fuel.choose(need,free,id(raw));
			if(f!=null||here)return f;
			if(k==0&&raw!=Items.COAL)get(Items.COAL,Fuel.pieces(id(Items.COAL),need)-share.free(id(Items.COAL),j.count(Items.COAL)));
			if(k==1&&!logs(Fuel.pieces(id(Items.OAK_PLANKS),need)))return null;
		}
		return null;
	}
	/** A log burns no longer than one plank, and it makes four: so planks first. */
	private void boards(int need,Item raw){
		if(j.count(Items.COAL)+j.count(Items.CHARCOAL)>=Fuel.pieces(id(Items.COAL),need)||raw!=Items.RAW_IRON)return;
		int lack=Fuel.pieces(id(Items.OAK_PLANKS),need);Map<Item,Integer> have=new LinkedHashMap<>();
		for(ItemStack x:j.bag())if(x.is(ItemTags.PLANKS))have.merge(x.getItem(),x.getCount(),Integer::sum);
		if(have.values().stream().anyMatch(n->n>=lack))return;
		for(ItemStack x:List.copyOf(j.bag()))if(x.is(ItemTags.LOGS)){Item p=g.planks(x.getItem());if(p!=null&&p!=Items.AIR&&4*j.count(x.getItem())+have.getOrDefault(p,0)>=lack&&make(Map.of(p,Math.max(lack,have.getOrDefault(p,0)+4))))return;}
	}
	/** The raw is in the bag. */
	private boolean load(Item raw,Item result,int n){
		if(j.count(result)>=n)return false;
		if(cooking!=null){if(cookingResult==result&&cookingFor>=n)return true;if(!take()&&cooking!=null)return false;}
		if(!stove()){j.say("smelt","no furnace");return false;}
		int need=n-j.count(result);
		if(need<=0||need>64)return false;
		if(j.count(raw)<need){j.say("smelt","no "+raw);return false;}
		Fuel.Load burn;
		Mind.reserve.hold("smelt",Map.of(id(raw),need)); // logs for charcoal are not made into planks to burn
		try{burn=fuel(need,raw);}finally{Mind.reserve.drop("smelt");}
		if(burn==null){j.say("smelt","no coal, no wood, no planks to spare");return false;}
		Item fuel=BlueprintAccounting.item(burn.item());
		int pieces;
		Mind.Run run=Mind.begin("smelt",id(result),j.age);
		loadedFrom=j.age;
		if(!open(furnace,FurnaceMenu.class)){
			j.say("smelt","cannot open the furnace at "+furnace.toShortString());
			outOfReach.add(furnace);furnace=null;
			run.end(false,0,0,j.age);
			return false;
		}
		try{
			var m=j.mc.player.containerMenu;
			// leftovers of an earlier load go to the bag first, instead of giving up on a furnace that is not empty
			if(!m.getSlot(2).getItem().isEmpty())click(2,0,ContainerInput.QUICK_MOVE);
			if(!m.getSlot(0).getItem().isEmpty())click(0,0,ContainerInput.QUICK_MOVE);
			if(!m.getSlot(1).getItem().isEmpty()&&!m.getSlot(1).getItem().is(fuel))click(1,0,ContainerInput.QUICK_MOVE);
			if(!m.getSlot(0).getItem().isEmpty()||!m.getSlot(2).getItem().isEmpty()||!m.getSlot(1).getItem().isEmpty()&&!m.getSlot(1).getItem().is(fuel)){j.say("smelt","the furnace keeps what is in it (bag full?)");return false;}
			emptied(furnace,"taken out");
			need=n-j.count(result);if(need<=0)return false; // the leftovers were enough
			Journal.furnace(furnace,j.feet(),result,need);
			// fuel first (the recipe book does not put fuel in), then the recipe book puts the raw in
			pieces=Fuel.pieces(burn.item(),need);
            int extra=Math.max(0,pieces-m.getSlot(1).getItem().getCount());
            if(!loadFurnace(m,fuel,1,extra))return false;
            if(j.count(raw)==need)placeByBook(m,raw,true,BOOK_FURNACE);
            var input=m.getSlot(0).getItem();
            if(!input.isEmpty()&&!input.is(raw))return false;
            if(!loadFurnace(m,raw,0,need-input.getCount()))return false;
			cooking=furnace;adopted=false;cookingResult=result;cookingFor=n;cookingDone=j.age+need*200L;
			j.say("smelt",need+" "+result+" cooking at "+furnace.toShortString()+": back in "+need*10+" s");
			loading=j.age-loadedFrom;cookingFrom=j.feet();
			Mind.reserve.expect(oven(cooking),Tasks.active==null?"craft":Projects.owner(Tasks.active.project),id(result),need,System.currentTimeMillis()+need*10_000L+600_000);
		}finally{close();}
		return true;
	}
	/** The name under which Mind.reserve knows what is in this furnace. */
	static String oven(BlockPos p){return "furnace "+cell(p);}
	/** An earlier job loaded what is cooking. The Journal has every load from before the first piece goes in until it is taken out. */
	private boolean adopted;
	/** Furnaces of this job that did not open when it came back for them. */
	private final Set<BlockPos> shut=new HashSet<>();
	/** Whatever was loaded into this furnace is out of it. */
	private void emptied(BlockPos f,String how){
		Mind.reserve.over(oven(f));
		for(var o:Journal.open(Journal.FURNACE))if(o.note("at").equals(Projects.text(f))&&Journal.near(o,j.mc))Journal.done(o.id(),how);
	}
	/** A load that an earlier job left near here, stopped or cut off before it came back for it, is the one that is cooking now. What the queue fetches itself is left alone. */
	private boolean adopt(){
		if(cooking!=null)return false;
		for(var o:Journal.open(Journal.FURNACE)){
			BlockPos at=Projects.pos(o.note("at"));Item result=BlueprintAccounting.item(o.about());
			if(at==null||result==Items.AIR||System.currentTimeMillis()-o.at()>3*24*3_600_000L){Journal.done(o.id(),"given up");continue;}
			if(!Journal.near(o,j.mc)||!j.level.hasChunkAt(at)||at.distManhattan(j.feet())>48||outOfReach.contains(at)||Projects.fetches(at))continue;
			if(!j.level.getBlockState(at).is(Blocks.FURNACE)){Journal.done(o.id(),"the furnace is gone");continue;}
			int n=Journal.pieces(o);
			cooking=at;cookingResult=result;cookingFor=j.count(result)+n;cookingFrom=Projects.pos(o.note("feet"));loading=0;adopted=true;
			cookingDone=j.age+Math.clamp(n*200L-(System.currentTimeMillis()-o.at())/50,0,n*200L);
			j.say("smelt",n+" "+result+" from before in the furnace at "+at.toShortString());
			return true;
		}
		return false;
	}
	/** Fetches all such loads: a big one was shared out over several furnaces. True when there was one and it is out. */
	boolean recover(){
		boolean any=false;
		while(adopt()){ // each is closed in the Journal or left as out of reach
			any|=take()||cooking==null&&!adopted;
			if(cooking!=null)break;
		}
		return any;
	}
	/** Back at the loaded furnace: waits there only for what is still cooking (health and fire still stop the wait), then takes the result and any unsmelted rest. */
	boolean take(){return take(false);}
	/**
	 * Empties a furnace that an earlier job loaded, perhaps before a restart: goes there, waits until the bag can hold target of the result or as long as something still burns, and takes the unsmelted rest too.
	 * True when nothing is left to fetch there, also when the furnace is gone: what came shows in the bag. False: there is no way to it or it does not open.
	 */
	boolean resume(BlockPos f,Item result,int target){
		if(cooking!=null&&!take()&&cooking!=null)return false; // what this job loaded itself comes first
		if(j.feet().distManhattan(f)>16&&!Projects.travel(j,f,12))return false;
		cooking=f.immutable();cookingResult=result;cookingFor=target;cookingDone=Long.MAX_VALUE;cookingFrom=null;adopted=false; // known when it is open
		try{
			take(true);
			return cooking==null;
		}finally{cooking=null;} // it is no furnace of this job: the next load may go into another one
	}
	/** Seen to be gone: of a place too far away to see nobody knows. */
	private boolean gone(BlockPos p){return j.level.hasChunkAt(p)&&!j.level.getBlockState(p).is(Blocks.FURNACE);}
	/** The furnace itself says whether it is burning. */
	private boolean burns(BlockPos p){var s=j.level.getBlockState(p);return s.is(Blocks.FURNACE)&&s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT);}
	/** strange: loaded by another job, so when it will be done is read off what lies in it. */
	private boolean take(boolean strange){
		if(cooking==null)return false;
		ovens.empty();
		Item result=cookingResult;int target=cookingFor;
		long from=j.age;int had=j.count(result);
		if(cooking.distManhattan(j.feet())>16&&cookingFrom!=null&&!gone(cooking))j.reach(cookingFrom); // gathering led away from it
		if(gone(cooking)){j.say("smelt","the furnace at "+cooking.toShortString()+" is gone");emptied(cooking,"the furnace is gone");cooking=null;adopted=false;return false;}
		if(!open(cooking,FurnaceMenu.class)){
			j.say("smelt","cannot open the furnace at "+cooking.toShortString());
			// one from before, or one that stays shut, is no reason to smelt nothing: it is still in the Journal, and another job may get at it
			if(!strange&&(adopted||!shut.add(cooking))){outOfReach.add(cooking);cooking=null;}
			return false;
		}
		try{
			var m=j.mc.player.containerMenu;int need=target-j.count(result);
			if(strange)cookingDone=j.age+m.getSlot(0).getItem().getCount()*200L;
			int left=-1;long since=j.age;
			while(j.age<cookingDone+100||burns(cooking)&&j.age-since<600){ // by the clock, and longer while it still burns: it stood still when nobody was near, or the server is slow
				if(j.mc.player.getHealth()<=8||j.mc.player.isOnFire())break;
				int in=m.getSlot(0).getItem().getCount();
				if(in!=left){left=in;since=j.age;}
				if((strange||adopted)&&j.age-since>300)break; // it does not burn any more
				if(m.getSlot(2).getItem().getCount()>=need||m.getSlot(0).getItem().isEmpty())break; // all there, or nothing left to smelt
				j.tick();
			}
			if(!m.getSlot(2).getItem().isEmpty())click(2,0,ContainerInput.QUICK_MOVE);
			if(!m.getSlot(0).getItem().isEmpty())click(0,0,ContainerInput.QUICK_MOVE); // what is left unsmelted goes back to the bag
			if(!m.getSlot(2).getItem().isEmpty()||!m.getSlot(0).getItem().isEmpty()){ // not forgotten: it is fetched when there is room
				j.say("smelt","the bag is full: the rest stays in the furnace at "+cooking.toShortString());
				if(adopted){outOfReach.add(cooking);cooking=null;}
				return false;
			}
			if(!strange)Mind.events.fire(blueprint.mod.core.run.Events.Type.FURNACE_DONE,j.age,id(result),cell(cooking).toString(),j.count(result)-had);
			shut.remove(cooking);emptied(cooking,"taken out");cooking=null;adopted=false;
		}finally{close();}
		boolean ok=j.until(()->j.count(result)>=target,5);
		if(!strange)new Mind.Run("smelt",id(result),from-loading).end(ok,j.count(result)-had,0,j.age); // only the time it was busy with the furnace, not what it did meanwhile
		return ok;
	}
	// ---- several furnaces for one big load ----
	final Ovens ovens=new Ovens();
	/** A big load is shared out over furnaces that stand together (core/plan/Bank says how many). The one that is done last is `cooking`, as if it were the only one; the others wait here, and take() empties them first. */
	final class Ovens{
		private record Hot(BlockPos at,int n,long done){}
		private final List<Hot> more=new ArrayList<>();
		/** All that cook now. */
		List<BlockPos> at(){
			List<BlockPos> l=new ArrayList<>();
			for(Hot h:more)l.add(h.at());
			if(cooking!=null)l.add(cooking);
			return l;
		}
		/** Until the last one is done. */
		double seconds(){return cooking==null?0:Math.max(0,cookingDone-j.age)/20.0;}
		/** Loads several, until the bag will hold n of the result, or as many of them as go in at once. How many cook now; 0: nothing was loaded, one furnace does it as always; -1: the raw or the fuel cannot be had. has: the raw is in the bag already. */
		int start(Item raw,Item result,int n,boolean has){
			if(n-j.count(result)<=Bank.FEW||cooking!=null&&cookingResult==result)return 0;
			if(cooking!=null&&!take()&&cooking!=null)return -1;
			int need=n-j.count(result);
			if(need<=Bank.FEW||!stove())return 0; // the furnace first: it may take the cobblestone that is to be smelted
			if(!has){
				Share share=share(who);
				int free=share.free(id(raw),j.count(raw)),room=(int)j.bag().stream().filter(ItemStack::isEmpty).count();
				int want=Math.max(Math.min(need,64),Math.min(Math.min(need,free+stored(raw)),free+64*Math.max(0,room-8))); // a stack is gathered, more is only brought from the chests
				if(!supply(raw,share.target(id(raw),want))){j.say("smelt","no "+raw);return -1;}
				need=Math.min(need,share.free(id(raw),j.count(raw)));
			}
			need=Math.min(need,j.count(raw));
			if(need<=Bank.FEW)return 0;
			List<Hot> hot=new ArrayList<>();
			int before=j.count(result),done=0;
			BlockPos back=null;
			try{
				hold(raw,need);
				if(fuel(need,raw)==null&&(need<=64||fuel(64,raw)==null)){j.say("smelt","no coal, no wood, no planks to spare");return -1;}
				if(cooking!=null||!stove())return 0; // the way to the fuel may have led elsewhere
				BlockPos first=furnace;
				List<BlockPos> near=new ArrayList<>(List.of(first));
				for(Stations.Place p:stood().of("furnace")){
					BlockPos q=pos(p.at());
					if(p.own()&&!near.contains(q)&&q.distManhattan(first)<=4&&!outOfReach.contains(q)&&idle(q))near.add(q);
				}
				List<Double> ways=near.stream().map(q->q.distManhattan(first)/3.2).toList();
				boolean digs=pick(Items.WOODEN_PICKAXE,Items.STONE_PICKAXE,Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE);
				Share may=share("craft");
				int stone=may.free(id(Items.COBBLESTONE),j.count(Items.COBBLESTONE)),carried=may.free(id(Items.FURNACE),j.count(Items.FURNACE)); // those of the blueprint are left alone
				Bank.Plan p=Bank.plan(Map.of(id(raw),need),ways,carried,stone,digs&&raw!=Items.COBBLESTONE?effort(id(Items.COBBLESTONE)):Double.POSITIVE_INFINITY,share("fuel").free(ordinary()));
				if(p==null||p.ovens().size()<2)return 0;
				j.say("smelt",need+" "+result+" in "+p.ovens().size()+" furnaces: done in about "+Math.round(p.back())+" s instead of "+need*10+" s");
				int fresh=(int)p.ovens().stream().filter(o->o.standing()<0).count();
				for(Bank.Oven o:p.ovens()){
					BlockPos at=o.standing()>=0?near.get(o.standing()):another(near,back,fresh--);
					if(at==null)break; // what is left over is smelted in the next round
					if(o.standing()<0)near.add(at);
					if(at.distManhattan(j.feet())>6&&!(back!=null&&j.reach(back)&&at.distManhattan(j.feet())<=6))continue;
					int part=o.fills().getFirst().pieces();
					hold(raw,need-done-part); // load() holds its own part
					furnace=at;
					if(!load(raw,result,j.count(result)+part))continue;
					hot.add(new Hot(cooking,cookingFor-j.count(result),cookingDone));
					cooking=null;
					done+=part;
					back=j.feet();
				}
			}finally{
				Mind.reserve.drop("ovens");
				if(cooking==null&&!hot.isEmpty()){
					Hot last=Collections.max(hot,Comparator.comparingLong(Hot::done));
					hot.remove(last);
					cooking=last.at();cookingResult=result;cookingFor=before+done;cookingDone=last.done();cookingFrom=back;
				}
				more.addAll(hot);
			}
			return done;
		}
		/** One more furnace beside the one that cooks, with n more of the same in it: for a few pieces, when the stone for it is in the bag already. */
		boolean beside(Item raw,Item result,int n){
			if(cooking==null||j.count(raw)<n)return false;
			if(!j.pr().oldHands&&!j.level.canSeeSky(j.feet().above())){here=true;try{if(fuel(n,raw)==null)return false;return beside1(raw,result,n);}finally{here=false;}}
			return beside1(raw,result,n);
		}
		private boolean beside1(Item raw,Item result,int n){
			Hot first=new Hot(cooking,cookingFor-j.count(result),cookingDone);int all=cookingFor+n;
			BlockPos at=another(List.of(cooking),j.feet(),1);if(at==null)return false;
			BlockPos was=cooking,from=cookingFrom;furnace=at;cooking=null;
			if(load(raw,result,j.count(result)+n)){more.add(first);cookingFor=all;return true;}
			furnace=cooking=was;cookingResult=result;cookingFor=all-n;cookingDone=first.done();cookingFrom=from;return false;
		}
		private void hold(Item raw,int n){if(n>0)Mind.reserve.hold("ovens",Map.of(id(raw),n));else Mind.reserve.drop("ovens");}
		/** Stands and does not burn: another job may have loaded it. */
		private boolean idle(BlockPos p){
			BlockState s=j.level.getBlockState(p);
			return s.is(Blocks.FURNACE)&&s.getLightEmission()==0&&!Projects.fetches(p);
		}
		/** One more, set down on top of one that stands or beside it, so that all are filled from the same spot and no way is closed. left: how many are still to come, they are made together. Null: none can be had. */
		private BlockPos another(List<BlockPos> by,BlockPos back,int left){
			Share may=share("craft");
			String it=id(Items.FURNACE);
			if(may.free(it,j.count(Items.FURNACE))==0)supply(Items.FURNACE,may.target(it,left));
			if(may.free(it,j.count(Items.FURNACE))==0)return null;
			if(back!=null&&by.getFirst().distManhattan(j.feet())>4)j.reach(back);
			int tried=0;
			for(BlockPos b:List.copyOf(by))for(BlockPos q:List.of(b.above(),b.north(),b.east(),b.south(),b.west())){
				boolean top=q.getY()>b.getY();
				if(!j.level.getBlockState(q).isAir()||j.want.containsKey(q)||q.equals(j.feet())||q.equals(j.feet().above())||by.stream().anyMatch(o->!shows(o,q)))continue;
				if(top?by.contains(b.below()):!g.ground(q)||!j.level.getBlockState(q.above()).isAir())continue;
				if(put(q,Blocks.FURNACE)){
					stations.add(q);Gather.ours.add(q);
					stood().saw("furnace",cell(q),true,System.currentTimeMillis());
					return q;
				}
				if(++tried>=3)break;
			}
			BlockPos q=niche(Blocks.FURNACE);
			if(q!=null)stood().saw("furnace",cell(q),true,System.currentTimeMillis());
			return q;
		}
		/** Can this furnace still be opened from here when a block stands at but? The one that is set down last must not shut in what the others hold. */
		private boolean shows(BlockPos f,BlockPos but){
			Vec3 eye=j.mc.player.getEyePosition();
			for(Direction d:Direction.values()){
				BlockPos n=f.relative(d);
				if(n.equals(but)||!j.level.getBlockState(n).getCollisionShape(j.level,n).isEmpty())continue;
				Vec3 at=Vec3.atCenterOf(f).add(d.getStepX()*.5,d.getStepY()*.5,d.getStepZ()*.5),way=eye.subtract(at);
				if(way.x*d.getStepX()+way.y*d.getStepY()+way.z*d.getStepZ()<.2||new AABB(but).clip(eye,at).isPresent())continue;
				var h=j.level.clip(new net.minecraft.world.level.ClipContext(eye,at.subtract(way.normalize().scale(.05)),net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,j.mc.player));
				if(h.getBlockPos().equals(f))return true;
			}
			return false;
		}
		/** The others, the one that is done first first. One that cannot be opened is left: what is in it comes out when it is used the next time. */
		private void empty(){
			if(more.isEmpty())return;
			List<Hot> l=new ArrayList<>(more);
			more.clear();
			l.sort(Comparator.comparingLong(Hot::done));
			BlockPos main=cooking;
			int target=cookingFor;
			long done=cookingDone;
			try{
				for(Hot h:l){
					cooking=h.at();cookingFor=j.count(cookingResult)+h.n();cookingDone=h.done();
					take();
				}
			}finally{cooking=main;cookingFor=target;cookingDone=done;}
		}
	}
	// ---- who may use what ----
	/** What the blueprint being built still needs is held under this name, the food for a trip under "food". */
	static final String BUILD="build",FOOD="food";
	private static String id(Item it){return BlueprintAccounting.id(it);}
	/** Everything in the bag. */
	private Map<String,Integer> bag(){return BlueprintAccounting.bag(j.mc);}
	/** Only plain stacks: nothing named, enchanted or used is an ingredient or fuel. */
	private Map<String,Integer> ordinary(){
		Map<String,Integer> m=new HashMap<>();
		for(ItemStack s:j.bag())if(!s.isEmpty()&&ItemStack.isSameItemSameComponents(s,new ItemStack(s.getItem())))m.merge(id(s.getItem()),s.getCount(),Integer::sum);
		return m;
	}
	/** What this work may use as things are now: all that nobody else holds. */
	Share share(String who){
		Set<String> own=who.equals(BUILD)?twins():Set.of();
		if(own.isEmpty())return new Share(bag(),Mind.reserve,who);
		Reserve rest=new Reserve();
		Mind.reserve.all().forEach((o,m)->{if(!own.contains(o))rest.hold(o,m);});
		return new Share(bag(),rest,who);
	}
	private long heldAt=-9999;
	/** The blueprint's own material is put on hold, so that tools, fuel and sales leave it alone. Looked at again now and then, because it is used up while building. */
	void holdBuild(boolean now){
		if(j.pl==null){ // no blueprint left to build anywhere: what an unfinished one held is free again
			if(BlueprintMod.placement==null&&Tasks.queue.stream().noneMatch(t->t.plan!=null))Mind.reserve.drop(BUILD);
			return;
		}
		if(!now&&j.age-heldAt<600)return;
		heldAt=j.age;
		Map<String,Integer> need=new HashMap<>();
		j.supply.stillNeeded().forEach((it,n)->need.put(id(it),n));
		building=need;
		Map<String,Integer> hold=new HashMap<>(Share.there(need,bag()));
		for(String o:twins())hold.replaceAll((i,n)->n-Mind.reserve.of(o,i)); // held for this very build already: the same goods, not more
		Mind.reserve.hold(BUILD,hold);
	}
	/** Other names under which the blueprint that is being built is held: by the queue ("build:" and the project), by the workflow. */
	private Set<String> twins(){
		Set<String> l=new LinkedHashSet<>();
		if(j.pl==null)return l;
		if(Tasks.active!=null&&Tasks.active.kind==Tasks.Kind.BUILD)l.add(Projects.owner(Tasks.active.project));
		l.add("workflow"); // held only while it runs, and then the job is its own
		l.retainAll(Mind.reserve.all().keySet());
		return l;
	}
	/** Held by everybody but this one. For the build, what is held for it under another name is its own as well. */
	private int byOthers(String me,String item){
		int n=Mind.reserve.byOthers(me,item);
		if(me.equals(BUILD))for(String o:twins())n-=Mind.reserve.of(o,item);
		return Math.max(0,n);
	}
	/** What the build needed when it was last looked at. */
	private Map<String,Integer> building=Map.of();
	/** How many of it the marked chests hold beyond what the build will come and get. */
	private int stored(Item it){
		if(!j.supply.any())return 0;
		int own=who.equals(BUILD)?0:Math.max(0,building.getOrDefault(id(it),0)-j.count(it));
		return Math.max(0,j.supply.stock(it)-own);
	}

	// ---- making things ----
	private int deep;
	private String who="craft";
	/** Work for somebody who has things on hold under a name of its own: they are there for it. */
	<T> T as(String me,java.util.function.Supplier<T> work){
		String was=who;
		who=me;
		try{return work.get();}finally{who=was;}
	}
	/** Items that could not be got a moment ago: another ingredient is taken when there is one. */
	private final Set<String> dry=new HashSet<>();
	private Map<Item,Integer> seenLogs;

	/** So many of it in the bag, by crafting, smelting or gathering, whichever is quickest. */
	boolean supply(Item it,int n){
		if(j.count(it)>=n)return true;
		if(it==Items.WATER_BUCKET&&j.count(Items.BUCKET)==0&&!supply(Items.BUCKET,1))return false;
		return make(Map.of(it,n));
	}
	/** All of these in the bag, planned together: parts that several of them need are made once, at one stay at the table, with the furnace working meanwhile. */
	boolean make(Map<Item,Integer> goal){
		if(there(goal))return true;
		if(deep>=5)return false;
		boolean outer=deep==0;
		String was=who;
		deep++;
		try{
			if(outer){dry.clear();holdBuild(false);wore.clear();for(Item it:goal.keySet())wore.put(it,worn(it));}
			for(int pass=0;pass<8&&!there(goal);pass++)if(!cook(goal))break;
			if(there(goal))return true;
			// for the build itself its other material may be used after all, rather than stopping
			if(outer&&(Mind.reserve.all().containsKey(BUILD)||!twins().isEmpty())&&goal.keySet().stream().anyMatch(it->!GameBook.of(j).ways(id(it)).isEmpty()&&missing(it)>0)){
				who=BUILD;
				for(int pass=0;pass<4&&!there(goal);pass++)if(!cook(goal))break;
			}
			// the old way, one thing at a time; it knows nothing of holds, so only when there are none
			if(outer&&!there(goal)&&Mind.reserve.all().isEmpty())for(var e:goal.entrySet())if(dry.contains(id(e.getKey()))||!g.obtain(e.getKey(),e.getValue(),0))break;
			return there(goal);
		}finally{deep--;who=was;}
	}
	private boolean there(Map<Item,Integer> goal){for(var e:goal.entrySet())if(j.count(e.getKey())+Math.max(0,worn(e.getKey())-wore.getOrDefault(e.getKey(),0))<e.getValue())return false;return true;}
	/** What the body wore before the work on a goal began. A piece of armour that is put on as soon as it is made has been made all the same: it is not made a second time. */
	private final Map<Item,Integer> wore=new HashMap<>();
	int worn(Item it){return Tasks.worn(it,j.mc);}

	/** What it would take, without doing anything. goal: totals in the bag. */
	Kitchen.Plan plan(Map<String,Integer> goal){
		seenLogs=null;
		Map<String,Integer> free=share(who).free(ordinary());
		return Kitchen.plan(goal,bag(),free,GameBook.of(j),this::effort,j::breathe);
	}
	/** One plan from beginning to end. False when nothing came of it. */
	private boolean cook(Map<Item,Integer> goal){
		Map<String,Integer> want=new LinkedHashMap<>(),before=bag();
		goal.forEach((it,n)->want.put(id(it),n));
		Kitchen.Plan p=plan(want);
		// what cannot be got limits how much is made: half as many, a quarter, ... until it is enough
		while(p.raw().keySet().stream().anyMatch(dry::contains)){
			boolean left=false;
			for(var e:want.entrySet()){int have=before.getOrDefault(e.getKey(),0),half=Math.max(0,e.getValue()-have)/2;e.setValue(have+half);left|=half>0;}
			if(!left)return false;
			p=plan(want);
		}
		// the places first: setting one up takes wood or stone, and then the plan is made again
		if(p.at(Cookbook.At.TABLE)&&!bench()||p.at(Cookbook.At.FURNACE)&&!stove())return false;
		if(!before.equals(bag()))p=plan(want);
		if(outerWood(goal,p)){ // tools, sticks and tables may be of any wood: the tree that stands nearest
			int more=0;for(var e:p.raw().entrySet())if(new ItemStack(BlueprintAccounting.item(e.getKey())).is(ItemTags.LOGS))more+=e.getValue();
			if(!g.wood(g.logs()+more)){goal.keySet().forEach(it->dry.add(id(it)));return false;}
			seenLogs=null;p=plan(want);
		}
		if(!p.steps().isEmpty())j.say("craft plan",p.steps()+(p.raw().isEmpty()?"":", to get first: "+p.raw()));
		String hold="plan"+deep;
		List<Kitchen.Act> acts=Kitchen.acts(p);
		boolean again=false,wasMaking=making;making=p.raw().isEmpty();
		try{
			for(int i=0;i<acts.size();i++){
				Kitchen.Act a=acts.get(i),next=i+1<acts.size()?acts.get(i+1):null;
				keep(hold,acts.subList(i,acts.size()));
				stay=next!=null&&table(a)&&table(next);
				boolean ok=switch(a.what()){
					case GET->get(BlueprintAccounting.item(a.item()),a.n());
					case START->{
						Item raw=BlueprintAccounting.item(a.step().grid().getFirst()),out=BlueprintAccounting.item(a.item());
						int target=j.count(out)+a.n();
						int many=ovens.start(raw,out,target,true);
						yield many>=a.n()||many>=0&&(many==0&&a.n()<=64?load(raw,out,target):smelt(raw,out,target,true));
					}
					case TAKE->cooking==null||take();
					case CRAFT->craft(a.step());
				};
				if(ok)continue;
				if(a.what()==Kitchen.Do.GET)again=dry.add(a.item());
				if(a.what()==Kitchen.Do.CRAFT)again=true;
				break; // what is there now is planned again
			}
		}finally{
			stay=false;making=wasMaking;
			Mind.reserve.drop(hold);
			if(opened!=null)close();
		}
		if(cooking!=null&&p.steps().stream().anyMatch(s->s.out().equals(id(cookingResult))))take();
		return again||!before.equals(bag());
	}
	/** It is at the table with everything it needs: what is made is put on afterwards, all of it at once, and is still counted until then. */
	boolean making;
	/** Things that come out the same from any wood. */
	private static final Set<Item> ANY_WOOD=Set.of(Items.CRAFTING_TABLE,Items.STICK,Items.CHEST,Items.WOODEN_AXE,Items.WOODEN_PICKAXE,Items.WOODEN_SHOVEL,Items.WOODEN_SWORD,Items.WOODEN_HOE,
		Items.STONE_AXE,Items.STONE_PICKAXE,Items.STONE_SHOVEL,Items.STONE_SWORD,Items.STONE_HOE,Items.IRON_AXE,Items.IRON_PICKAXE,Items.IRON_SHOVEL,Items.IRON_SWORD,Items.IRON_HOE,Items.DIAMOND_AXE,Items.DIAMOND_PICKAXE,Items.DIAMOND_SWORD);
	/** The plan wants logs of a kind that is neither in view nor in a chest, for things that any wood will do for. */
	private boolean outerWood(Map<Item,Integer> goal,Kitchen.Plan p){
		if(!active||!ANY_WOOD.containsAll(goal.keySet()))return false;
		for(String i:p.raw().keySet()){
			Item it=BlueprintAccounting.item(i);
			if(new ItemStack(it).is(ItemTags.LOGS)&&stored(it)==0&&g.candidates(it,false).isEmpty())return true;
		}
		return false;
	}
	private static boolean table(Kitchen.Act a){return a.what()==Kitchen.Do.CRAFT&&a.step().recipe().at()==Cookbook.At.TABLE;}
	/** What the rest of the plan will use is not burned or crafted into a table meanwhile. */
	private void keep(String hold,List<Kitchen.Act> rest){
		Map<String,Integer> m=new HashMap<>();
		for(Kitchen.Act a:rest)if(a.step()!=null&&a.what()!=Kitchen.Do.TAKE)a.step().uses().forEach((it,n)->m.merge(it,n,Integer::sum));
		Mind.reserve.hold(hold,m);
	}
	/** This many more of something that is found, not made. */
	private boolean get(Item it,int more){
		if(more<=0)return true;
		int from=j.count(it),target=from+more;
		int chest=j.home==null?0:Math.min(more,stored(it));
		if(chest>0)j.supply.bringAll(Map.of(it,from+chest));
		if(j.count(it)>=target)return true;
		from=j.count(it);
		if(it==Items.WATER_BUCKET&&j.count(Items.BUCKET)==0&&!supply(Items.BUCKET,1))return false;
		Mind.Run run=Mind.begin("gather",id(it),j.age);
		boolean was=g.bulk;
		g.bulk=true; // the limit of 64 is for the total in the bag, and there may be more of it already
		try{
			while(j.count(it)<target){
				int had=j.count(it);
				g.obtain(it,Math.min(target,had+64),0);
				if(j.count(it)<=had)break;
			}
		}finally{g.bulk=was;}
		run.end(j.count(it)>=target,Math.max(0,j.count(it)-from),0,j.age);
		return j.count(it)>=target;
	}
	/** Seconds to get one of it without making it: measured when it was done before, else a rough guess. What nobody can gather is a last resort. */
	double effort(String id){
		if(dry.contains(id))return Double.POSITIVE_INFINITY;
		if(j.home!=null&&stored(BlueprintAccounting.item(id))>0)return 3; // from a chest; what it cannot give shows when it is fetched
		return Math.max(.2,Mind.meter.seconds("gather",id,1,guess(id)));
	}
	private double guess(String id){
		Item it=BlueprintAccounting.item(id);
		if(id.endsWith("_log")||id.endsWith("_stem")){
			if(id.contains("stripped_"))return found(id);
			if(seenLogs==null){seenLogs=new HashMap<>();for(BlockPos p:g.candidates(null,true))seenLogs.merge(Gather.drop(j.level.getBlockState(p)),1,Integer::sum);}
			double taste=id.equals("minecraft:oak_log")?0:id.equals("minecraft:spruce_log")?1:id.equals("minecraft:birch_log")?2:4; // as before: oak rather than spruce, spruce rather than birch
			return seenLogs.containsKey(it)?5+taste*.2:60+taste;
		}
		if(it==Items.COBBLESTONE||it==Items.COBBLED_DEEPSLATE)return 3;
		if(Gather.soil.contains(it))return 3;
		if(Gather.stone.contains(it)&&it!=Items.STONE&&it!=Items.DEEPSLATE&&Ore.of(it)==null&&!id.endsWith("_ore"))return 5; // stone and deepslate break into cobble
		Ore ore=Ore.of(it);
		if(ore!=null)return ore==Ore.DIAMOND||ore==Ore.EMERALD?400:60;
		if(it==Items.WHEAT||it==Items.CARROT||it==Items.POTATO)return 40;
		if(it==Items.WHEAT_SEEDS)return 6;
		return found(id);
	}
	/** What is made does not lie about: only what has no recipe is worth a long search. Asked while a plan is made, so the recipes were read just now. */
	private static double found(String id){return GameBook.known().basic(id)?3600:Double.POSITIVE_INFINITY;}
	/** One step of a plan, all its sets, in as few goes as the grid and the bag allow. */
	private boolean craft(Kitchen.Step s){
		GameBook book=GameBook.of(j);
		Item out=BlueprintAccounting.item(s.out());
		Item[] grid=new Item[9];
		int wide=s.recipe().at()==Cookbook.At.BAG?2:3;
		Item in=null;
		List<Integer> slots=new ArrayList<>();
		for(int k=0;k<s.grid().size();k++){
			if(s.grid().get(k)==null)continue;
			in=BlueprintAccounting.item(s.grid().get(k));
			grid[k/wide*3+k%wide]=in;
			slots.add(k+1);
		}
		Mind.Run run=Mind.begin("craft",s.out(),j.age);
		int before=j.count(out),left=s.sets();
		boolean full=false;
		try{
			boolean others=false;
			for(String o:others(s)){others=true;byHand|=byOthers(who,o)>0;}
			while(left>0){
				List<Integer> stacks=new ArrayList<>();
				int empty=0;
				for(ItemStack x:j.bag())if(x.isEmpty())empty++;else if(x.is(out))stacks.add(x.getCount());
				int sets=Kitchen.batch(s,left,book,Kitchen.room(s.out(),stacks,empty,book));
				if(sets<=0){full=true;j.say("craft","no room for "+out);break;}
				int had=j.count(out);
				allOfIt=!others&&sets>1&&sets==most(s,book);
				int[] at=slots.stream().mapToInt(x->x).toArray();
				boolean near=table!=null&&table.distManhattan(j.feet())<=6||j.count(Items.CRAFTING_TABLE)>0;
				if(wide==2&&!(byHand&&sets>2&&near)){picked=grid;try{g.craft(in,out,at,sets);}finally{picked=null;}} // by hand the small grid takes one set at a time, the table all of them
				if(j.count(out)<=had&&(wide==3||near&&out!=Items.CRAFTING_TABLE))recipe(out,sets,grid);
				int made=(j.count(out)-had)/s.recipe().yield();
				if(made<=0)break;
				left-=made;
			}
		}finally{byHand=allOfIt=false;}
		run.end(left<=0,Math.max(0,j.count(out)-before),0,j.age);
		if(left<=0)book.worked(s.recipe());else if(!full)book.failed(s.recipe());
		return left<=0;
	}
	/** The most sets one filling of the grid can make from the bag. */
	private int most(Kitchen.Step s,GameBook book){
		Map<String,Integer> per=new HashMap<>();
		for(String i:s.grid())if(i!=null)per.merge(i,1,Integer::sum);
		int n=64;
		for(var e:per.entrySet())n=Math.min(n,Math.min(book.stack(e.getKey()),j.count(BlueprintAccounting.item(e.getKey()))/e.getValue()));
		return n;
	}
	/** Permitted ingredients in the bag that were not chosen. The recipe book picks among all of them by itself; when somebody holds one of the others, the grid is filled by hand with the chosen one. */
	private Set<String> others(Kitchen.Step s){
		Set<String> l=new LinkedHashSet<>();
		for(List<String> cell:s.recipe().cells())for(String o:cell)if(!s.grid().contains(o)&&j.count(BlueprintAccounting.item(o))>0)l.add(o);
		return l;
	}
	/** byHand: do not ask the recipe book. allOfIt: one click fills the grid with all there is. picked: the grid the book's recipe must fit. */
	private boolean byHand,allOfIt;private Item[] picked;
	static final java.util.function.Predicate<net.minecraft.world.item.crafting.display.RecipeDisplay>
		BOOK_TABLE=d->d instanceof net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay||d instanceof net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay,
		BOOK_BAG=d->d instanceof net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay x?x.width()<=2&&x.height()<=2:d instanceof net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay y&&y.ingredients().size()<=4,
		BOOK_FURNACE=d->d instanceof net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
	/** Every recipe in the player's own recipe book (what the game shows in the green book), on any server. */
	List<net.minecraft.world.item.crafting.display.RecipeDisplayEntry> known(){
		List<net.minecraft.world.item.crafting.display.RecipeDisplayEntry> l=new ArrayList<>();
		for(var c:j.mc.player.getRecipeBook().getCollections())l.addAll(c.getRecipes());
		return l;
	}
	/** Clicks the recipe in the recipe book, the way a player does: the game itself moves the items from the bag into the grid (or the furnace).
	 *  Furnace: input is the raw item, all of it at once (max). Crafting: input is the result. True when the result shows in slot 0 (crafting) or the raw sits in slot 0 (furnace). */
	boolean placeByBook(AbstractContainerMenu m,Item want,boolean max,java.util.function.Predicate<net.minecraft.world.item.crafting.display.RecipeDisplay> fits){return placeByBook(m,want,max?0:1,fits);}
	/** The same with a number of sets: the same recipe clicked again in the same open screen adds one more of every ingredient to the grid, as for a player, so one shift-click on the result then crafts them all.
	 *  0 sets: as many as the bag allows, in one click (the game's own shift-click on a recipe). Stops adding when the grid does not grow (the bag ran out or the stacks are full). */
	boolean placeByBook(AbstractContainerMenu m,Item want,int sets,java.util.function.Predicate<net.minecraft.world.item.crafting.display.RecipeDisplay> fits){
		if(byHand&&fits!=BOOK_FURNACE)return false;
		List<String> grid=picked==null?null:Arrays.stream(picked).map(x->x==null?null:id(x)).toList();
		var context=net.minecraft.world.item.crafting.display.SlotDisplayContext.fromLevel(j.level);boolean furnace=fits==BOOK_FURNACE;
		for(var e:known()){
			var d=e.display();if(!fits.test(d))continue;
			if(furnace){
				if(!(d instanceof net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay f)||f.ingredient().resolveForStacks(context).stream().noneMatch(x->x.is(want)))continue;
				if(d.craftingStation().resolveForStacks(context).stream().noneMatch(x->x.is(Items.FURNACE)))continue; // a smoker's or blast furnace's recipe does not go in a furnace
			}else{
				if(d.result().resolveForStacks(context).stream().noneMatch(x->x.is(want)))continue;
				if(grid!=null){var r=GameBook.read(d,context,id(want),1);if(r==null||!r.takes(grid))continue;} // another way to the same thing, with other ingredients
			}
			j.say("recipe book",(furnace?"smelt ":"craft ")+want);
			boolean max=sets<=0||allOfIt&&!furnace;j.input();var id=e.id();j.later(()->{if(j.mc.player.containerMenu==m)j.mc.gameMode.handlePlaceRecipe(m.containerId,id,max);});
			if(!j.answer(Latency.Kind.SLOT,()->m.getSlot(0).getItem().is(want),25,25)){j.say("recipe book","no answer for "+want+" (missing items, or the server refused)");return false;}
			for(int k=1;k<sets&&!max;k++){ // one more set each click, each after the server's answer to the last
				int had=inGrid(m);j.input();j.later(()->{if(j.mc.player.containerMenu==m)j.mc.gameMode.handlePlaceRecipe(m.containerId,id,false);});
				if(!j.until(()->inGrid(m)>had,Mind.patience(Latency.Kind.SLOT,25)))break;
			}
			settled(m);return true;
		}
		j.say("recipe book","the book does not list "+want);
		return false;
	}
	/** The result shows before the rest of the server's answer is in (slot by slot, the result first). Taken at that moment, the new thing goes into another place of the bag here than on the server,
	 *  and later it is gone from this side though the server still has it. So: until nothing in the window has changed for 3 ticks. */
	private void settled(AbstractContainerMenu m){
		List<ItemStack> was=null;
		for(int n=0,calm=0;n<20&&calm<3;n++){
			List<ItemStack> now=m.slots.stream().map(x->x.getItem().copy()).toList();
			calm=was!=null&&ItemStack.listMatches(was,now)?calm+1:0;was=now;j.tick();
		}
	}
	/** Items in the crafting grid: 2 by 2 in the backpack, 3 by 3 at the table. */
	int inGrid(AbstractContainerMenu m){int n=0,last=m==j.mc.player.inventoryMenu?4:9;for(int i=1;i<=last&&i<m.slots.size();i++)n+=m.getSlot(i).getItem().getCount();return n;}
	boolean pick(Item... choices){for(Item i:choices)if(j.find(x->x.is(i)&&!Care.worn(x))>=0)return true;return false;}
	boolean wheatPlan(){return j.want.values().stream().anyMatch(s->s.is(Blocks.WHEAT));}
	boolean harvestAndReplant(BlockPos p){
		if(!g.insideMarked(p))return false;
		BlockState state=j.level.getBlockState(p);
		if(!(state.getBlock() instanceof CropBlock crop)||!crop.isMaxAge(state))return false;
		Item seed=state.is(Blocks.WHEAT)?Items.WHEAT_SEEDS:state.is(Blocks.CARROTS)?Items.CARROT:state.is(Blocks.POTATOES)?Items.POTATO:state.is(Blocks.BEETROOTS)?Items.BEETROOT_SEEDS:null;
		if(seed==null)return false;
		if(!g.harvest(p)||j.count(seed)==0&&!g.obtain(seed,1,0)||!j.select(seed)||!g.aim(p.below()))return false;
		j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(p).getBlock()==state.getBlock()&&!j.pending(p),Mind.patience(Latency.Kind.PLACE,10));
		BlockState replanted=j.level.getBlockState(p);
		look(p);
		return replanted.getBlock()==state.getBlock()&&replanted.getBlock() instanceof CropBlock replantedCrop&&replantedCrop.getAge(replanted)==0;
	}
	// ---- fields: what grows is remembered, other work is done meanwhile ----
	private static Crops crops=new Crops();private static Object cropsOf;private long lastField=-1000;
	/** Kept from job to job in the same world. */
	Crops fields(){if(cropsOf!=j.level){cropsOf=j.level;crops=new Crops();fieldAt=-1;}return crops;}
	/** The beds it planted in this world, for Senses, which tells when they are ripe. */
	static Set<BlockPos> planted(Object level){
		Set<BlockPos> l=new LinkedHashSet<>();
		if(cropsOf==level)for(Cell c:crops.beds())l.add(pos(c));
		return l;
	}
	private static long fieldAt=-1;private long lookedAt=-1;
	/** One bed as it is now. */
	private void look(BlockPos p){
		if(!j.level.hasChunkAt(p))return;
		BlockState b=j.level.getBlockState(p);
		if(b.getBlock() instanceof CropBlock c)fields().saw(cell(p),Printer.name(b),c.getAge(b),c.getMaxAge());
		else fields().gone(cell(p));
	}
	/** A look at all the beds that are loaded, every ten seconds at most. */
	void field(){
		lastField=j.age;
		Crops c=fields();
		if(c.size()==0)return;
		// game ticks within a job, the clock on the wall between jobs
		long now=System.currentTimeMillis();
		double gone=fieldAt<0?0:lookedAt>=0?(j.age-lookedAt)/20.0:(now-fieldAt)/1000.0;
		if(gone>0)c.pass(gone,p->j.level.hasChunkAt(pos(p)));
		fieldAt=now;lookedAt=j.age;
		for(Cell p:List.copyOf(c.beds()))look(pos(p));
	}
	/** Loaded seconds until most of the crops should be ripe; 0: now. Infinite: nothing is growing. */
	double cropsIn(){field();return Math.max(0,fields().until(.8));}
	private long triedOven=-9999;
	/** Between two pieces of other work: a furnace that is done is emptied, and when most of what was planted is ripe and worth the way, it is harvested and planted again. The character comes back here. True when something was done. Costs nothing when nothing is due. */
	boolean tendIfDue(){
		if(preparing||deep>0||j.mc.player.getAbilities().instabuild)return false; // these see to it themselves
		boolean oven=emptyOven();
		return harvestIfDue()||oven;
	}
	/** The furnace is not waited for here, and not walked to across the country. */
	private boolean emptyOven(){
		if(j.age-triedOven>=600)adopt();
		if(cooking==null||j.age<cookingDone||j.age-triedOven<600||cooking.distManhattan(j.feet())>48||j.find(x->x.is(cookingResult)&&x.getCount()<x.getMaxStackSize())<0&&j.supply.free()==0)return false; // with a full bag the way is for nothing
		triedOven=j.age;
		BlockPos at=j.feet();
		boolean ok=take();
		if(!j.feet().equals(at))j.reach(at);
		return ok;
	}
	private boolean harvestIfDue(){
		if(!Gather.ready()||fields().size()==0||late(60))return false;
		if(j.age-lastField>=200)field();
		BlockPos at=j.feet();
		Cell here=cell(at);
		double way=2*fields().beds().stream().mapToInt(here::steps).min().orElse(0)/4.3;
		if(!fields().due(.8,way,2.5))return false;
		int n=tend();
		if(!j.feet().equals(at))j.reach(at);
		return n>0;
	}
	/** Harvests every ripe bed in the marked field, the nearest first, and plants it again. */
	int tend(){
		Mind.Run run=Mind.begin("harvest","",j.age);
		boolean was=g.busy;
		g.busy=true;
		int n=0;
		try{
			Set<Cell> left=new HashSet<>(fields().beds());
			while(!left.isEmpty()){
				Cell here=cell(j.feet()),next=Collections.min(left,Comparator.comparingInt((Cell c)->c.steps(here)).thenComparing(c->c));
				left.remove(next);
				BlockPos p=pos(next);
				if(!j.level.hasChunkAt(p)||!(j.level.getBlockState(p).getBlock() instanceof CropBlock c)||!c.isMaxAge(j.level.getBlockState(p)))continue;
				if(harvestAndReplant(p))n++;
				j.breathe();
			}
		}finally{g.busy=was;}
		j.say("harvest",n+" beds");
		run.end(n>0,n,0,j.age);
		return n;
	}
	boolean wheatTools(){return j.find(i->i.is(ItemTags.HOES)&&!Care.worn(i))>=0||fresh(Items.WOODEN_HOE);}
	String wheatFarm(){
		g.busy=true;
		try{
			if(j.find(i->Care.plain(i)&&Care.worth(i,j.mc.player.getFoodData().getFoodLevel(),j.mc.player.getFoodData().getSaturationLevel())>0)<0)huntFood();
			boolean equipped=wheatTools();
			if(equipped)fresh(Items.WOODEN_AXE);
			for(int pass=0;!equipped&&pass<5;pass++){
				if(!explore(true))break;
				equipped=wheatTools();
			}
			if(!equipped)return "Farm needs accessible wood or a hoe. Last action: "+j.pr().doing;
			var beds=new ArrayList<BlockPos>();
			for(var e:j.want.entrySet())if(e.getValue().is(Blocks.WHEAT))beds.add(e.getKey());
			for(int scan=0;scan<3&&j.count(Items.WHEAT_SEEDS)<beds.size();scan++){int before=j.count(Items.WHEAT_SEEDS);g.obtain(Items.WHEAT_SEEDS,beds.size(),0);if(before==j.count(Items.WHEAT_SEEDS)&&!explore(false))break;}
			if(j.count(Items.WHEAT_SEEDS)<beds.size())return "Farm short of seeds: "+j.count(Items.WHEAT_SEEDS)+"/"+beds.size();
			if(j.feet().distManhattan(j.home)>14){var flood=Planner.flood(j.level,j.feet(),j.feet(),64,null,1,j::breathe);if(!g.walk(j.home,flood))return "No safe return to field";}
			for(var bed:beds){
				if(j.level.getBlockState(bed).is(Blocks.WHEAT))continue;
				if(!j.level.getBlockState(bed).isAir())return "Planting space blocked";
				var soil=bed.below();
				if(!j.level.getBlockState(soil).is(Blocks.FARMLAND)){
					if(!Steps.till(j.level.getBlockState(soil),Blocks.FARMLAND.defaultBlockState()))return "Unsuitable soil "+soil;
					int hoe=j.find(i->i.is(ItemTags.HOES));
					if(hoe<0||!j.select(j.bag().get(hoe).getItem())||!g.aim(soil))return "Could not reach soil "+soil;
					j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(soil).is(Blocks.FARMLAND)&&!j.pending(soil),Mind.patience(Latency.Kind.PLACE,8));
					if(!j.level.getBlockState(soil).is(Blocks.FARMLAND))return "Could not till "+soil;
				}
				if(!j.select(Items.WHEAT_SEEDS)||!g.aim(soil))return "Could not aim at "+soil;
				j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(bed).is(Blocks.WHEAT)&&!j.pending(bed),Mind.patience(Latency.Kind.PLACE,10));
				if(!j.level.getBlockState(bed).is(Blocks.WHEAT))return "Could not plant "+bed;
				look(bed);
			}
			return "Planted "+beds.size()+" wheat beds";
		}finally{g.busy=false;}
	}
	// ---- food for the way ----
	/** Plain food in the bag, as the planner sees it. What the blueprint wants planted is not food. */
	List<Rations.Food> foods(){
		Map<Item,Integer> n=new LinkedHashMap<>();
		for(ItemStack x:j.bag())if(!x.isEmpty()&&Care.plain(x)&&!j.needed(x))n.merge(x.getItem(),x.getCount(),Integer::sum);
		List<Rations.Food> l=new ArrayList<>();
		n.forEach((it,c)->l.add(food(it,c)));
		return l;
	}
	static Rations.Food food(Item it,int n){
		var f=new ItemStack(it).get(net.minecraft.core.component.DataComponents.FOOD);
		return new Rations.Food(id(it),f.nutrition(),f.saturation(),n);
	}
	/** Points of food the bag must hold for this much work, beyond what the body has. */
	double foodFor(Rations.Work work,double seconds,double travel){
		var p=j.mc.player;
		return Rations.need(work,seconds,travel,p.getMaxHealth()-p.getHealth())-Rations.body(p.getFoodData().getFoodLevel(),p.getFoodData().getSaturationLevel());
	}
	/** Packs food for a trip: what is in the bag, then what the chests hold, then what can be cooked or baked from the bag, and when hunt is set what lives or grows near. What is taken along is held as "food". True when it is enough. */
	boolean packFood(Rations.Work work,double seconds,double travel,boolean hunt){
		double need=foodFor(work,seconds,travel);if(hunt&&!j.pr().oldHands&&barren())hunt=false;
		if(hunt&&work==Rations.Work.BUILD&&foods().isEmpty())need=Math.max(need,1); // who lives by itself does not set out with nothing at all to eat, however full it is now
		Rations.Pack pack=Rations.pack(need,foods());
		if(!pack.enough()){
			Mind.Run run=Mind.begin("food","",j.age);
			double had=Rations.carried(foods());
			if(j.supply.any()){
				List<Rations.Food> stored=new ArrayList<>();
				for(Item it:j.supply.known())if(Care.plain(new ItemStack(it))&&!j.needed(new ItemStack(it)))stored.add(food(it,j.supply.stock(it)));
				Map<Item,Integer> bring=new LinkedHashMap<>();
				Rations.pack(pack.missing(),stored).take().forEach((i,n)->{Item it=BlueprintAccounting.item(i);bring.put(it,j.count(it)+n);});
				if(!bring.isEmpty())j.supply.bringAll(bring);
				else if(foods().isEmpty())j.supply.food();
			}
			if(!Rations.pack(need,foods()).enough())cookFood();
			for(int k=0;hunt&&k<4&&!Rations.pack(need,foods()).enough();k++)if(!huntFood(true))break;
			if(hunt&&foods().isEmpty()&&!get(Items.CARROT,3)&&!get(Items.POTATO,3))get(Items.WHEAT,3);
			if(!Rations.pack(need,foods()).enough())cookFood();
			if(hunt&&foods().isEmpty()){barren=j.feet();barrenAt=j.age;}
			pack=Rations.pack(need,foods());
			double gain=Rations.carried(foods())-had;
			run.end(gain>0,Math.max(0,gain),0,j.age);
		}
		packer=this;
		Mind.reserve.hold(FOOD,pack.take());
		j.say("food",pack.take()+(pack.enough()?" for ":", too little for ")+Math.round(seconds)+" s");
		return pack.enough();
	}
	/** Whose trip the food is held for. */
	private static volatile Survival packer;
	/** The job is over, however it ended: the food it packed is free again, unless a later job packed since. */
	void over(){
		if(packer!=this)return;
		packer=null;
		Mind.reserve.drop(FOOD);
	}
	/** Raw meat, potatoes and wheat in the bag become food, when nobody else holds them and there is fuel. */
	private void cookFood(){
		Map<Item,Integer> goal=new LinkedHashMap<>();
		Map<String,Integer> free=share("craft").free(ordinary());
		if(Fuel.choose(1,free,null)!=null)for(Item out:List.of(Items.COOKED_BEEF,Items.COOKED_PORKCHOP,Items.COOKED_MUTTON,Items.COOKED_RABBIT,Items.BAKED_POTATO)){
			int n=Math.min(64,free.getOrDefault(id(Recipes.SMELT.get(out)),0));
			if(n>=2)goal.put(out,j.count(out)+n);
		}
		int wheat=free.getOrDefault(id(Items.WHEAT),0)/3;
		if(wheat>0)goal.put(Items.BREAD,j.count(Items.BREAD)+Math.min(wheat,16));
		if(!goal.isEmpty())make(goal);
	}

	// ---- getting ready ----
	/** Leaves in the marked chests what this trip does not need, and brings what it does. Only when there are marked chests; what is held or special stays in the bag. True when the trip has what it must have. */
	boolean prepare(Loadout.Trip trip,Rations.Work work,double seconds,double travel){
		if(preparing)return true; // what it gathers itself does not get ready for a trip of its own
		preparing=true;
		try{
			if(j.home==null)j.home=j.feet();
			return prepare1(trip,work,seconds,travel);
		}finally{
			preparing=false;
			preparedFor=trip;
			preparedAt=j.age;
		}
	}
	private boolean preparing;private Loadout.Trip preparedFor;private long preparedAt=-9999;
	/** The same before a trip, unless it was just done for one like it: whoever sends the character off and whoever goes may both ask. */
	boolean prepareOnce(Loadout.Trip trip,Rations.Work work,double seconds,double travel){
		if(preparing||deep>0||trip==preparedFor&&j.age-preparedAt<1200||j.mc.player.getAbilities().instabuild)return true;
		return prepare(trip,work,seconds,travel);
	}
	private boolean prepare1(Loadout.Trip trip,Rations.Work work,double seconds,double travel){
		boolean fed=packFood(work,seconds,travel,false);
		List<Loadout.Thing> bag=new ArrayList<>(),stored=new ArrayList<>();
		Map<String,Integer> keep=new HashMap<>();
		Map<Item,Loadout.Use> kinds=new LinkedHashMap<>();
		int empty=0;
		for(ItemStack x:j.bag()){
			if(x.isEmpty()){empty++;continue;}
			Loadout.Use u=Care.use(x);
			if(u==Loadout.Use.SAFE||Care.worn(x)){keep.merge(id(x.getItem()),x.getCount(),Integer::sum);continue;}
			kinds.putIfAbsent(x.getItem(),u);
		}
		for(var e:kinds.entrySet()){
			String i=id(e.getKey());
			bag.add(new Loadout.Thing(i,e.getValue(),j.bag().stream().filter(x->x.is(e.getKey())&&!Care.worn(x)).mapToInt(ItemStack::getCount).sum(),new ItemStack(e.getKey()).getMaxStackSize()));
			keep.merge(i,byOthers(BUILD,i)+(trip==Loadout.Trip.BUILD?building.getOrDefault(i,0):0),Integer::sum); // the build's material may wait in a chest while something else is done
			if(j.pl!=null&&!active)keep.merge(i,j.supply.brought(e.getKey()),Integer::sum); // in an ordinary build the player's own things stay in the bag, as everywhere in Supply
		}
		if(j.supply.any())for(Item it:j.supply.known())stored.add(new Loadout.Thing(id(it),Care.use(new ItemStack(it)),j.supply.stock(it),new ItemStack(it).getMaxStackSize()));
		Loadout.Pack p=Loadout.choose(trip,bag,stored,keep,empty);
		if(j.supply.any()){
			if(!p.leave().isEmpty()){
				Map<Item,Integer> stays=new LinkedHashMap<>();
				p.leave().forEach((i,n)->{Item it=BlueprintAccounting.item(i);stays.put(it,j.count(it)-n);});
				j.supply.store(stays);
			}
			Map<Item,Integer> bring=new LinkedHashMap<>();
			p.bring().forEach((i,n)->{Item it=BlueprintAccounting.item(i);bring.put(it,j.count(it)+n);});
			if(!bring.isEmpty())j.supply.bringAll(bring);
		}
		if(!p.lacking().isEmpty())j.say("loadout","missing: "+p.lacking());
		return fed&&p.lacking().isEmpty();
	}

	/** Tools and buckets that serve a whole farm, however many modules it has. */
	static final Set<String> LASTING=Set.of("minecraft:water_bucket","minecraft:lava_bucket","minecraft:bucket","minecraft:iron_hoe","minecraft:iron_shovel");
	/** Makes everything the blueprint still needs that can be made from the bag right now, all in one go: work for the dark hours, and shared parts are made once. */
	boolean parts(Map<Item,Integer> bill){
		long empty=j.bag().stream().filter(ItemStack::isEmpty).count();
		if(empty<6)return false;
		holdBuild(true);
		seenLogs=null;
		GameBook book=GameBook.of(j);
		Map<String,Integer> have=bag(),free=share(who).free(ordinary()),want=new LinkedHashMap<>();
		int slots=0;
		for(var e:bill.entrySet()){
			String i=id(e.getKey());
			int lack=e.getValue()-have.getOrDefault(i,0),had=have.getOrDefault(i,0);
			if(lack<=0||e.getKey()==Items.WATER_BUCKET||book.ways(i).isEmpty())continue;
			for(int n=lack;n>0;n/=2){
				want.put(i,had+n);
				if(Kitchen.plan(want,have,free,book,this::effort,j::breathe).ready()){slots+=(n+book.stack(i)-1)/book.stack(i);break;}
				want.remove(i);
			}
			if(slots>=empty-3)break;
		}
		if(want.isEmpty())return false;
		Map<Item,Integer> goal=new LinkedHashMap<>();
		want.forEach((i,n)->goal.put(BlueprintAccounting.item(i),n));
		j.say("parts",want.toString());
		return make(goal);
	}
	/** One of each that is not worn out, made together. */
	private boolean together(Item... tools){
		Map<Item,Integer> goal=new LinkedHashMap<>();
		for(Item it:tools)if(!pick(it))goal.put(it,j.count(it)+1);
		return goal.isEmpty()||make(goal);
	}
	/** Axe and pickaxe, up to stone. */
	void tools(){
		if(!j.pr().oldHands&&!g.lit()&&wood()<8&&pick(Items.STONE_PICKAXE,Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE))return; // nobody climbs out of the ground for an axe: up there, at the first tree
		if(j.find(i->i.is(ItemTags.AXES)&&!Care.worn(i))<0)fresh(Items.WOODEN_AXE);
		boolean good=pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE,Items.IRON_PICKAXE,Items.STONE_PICKAXE),axe=pick(Items.STONE_AXE,Items.IRON_AXE,Items.DIAMOND_AXE,Items.NETHERITE_AXE);
		if(!good&&(pick(Items.WOODEN_PICKAXE)||fresh(Items.WOODEN_PICKAXE))){
			if(axe||!together(Items.STONE_PICKAXE,Items.STONE_AXE))fresh(Items.STONE_PICKAXE);
		}else if(good&&!axe)fresh(Items.STONE_AXE);
	}
	/** Seconds this many blocks will take: as measured when there is a measurement. Twenty minutes at most are planned for; there is a way back to the chests after that. */
	double buildSeconds(int blocks){return Math.min(1200,Mind.meter.seconds("place","",blocks,blocks*1.2));}
	/** The jobs before the building starts, outside work while it is light. */
	private void ready(Map<Item,Integer> bill,int needs){
		boolean wood=j.find(x->x.is(ItemTags.LOGS)||x.is(ItemTags.PLANKS))>=0,food=!foods().isEmpty()||j.supply.any();
		List<Daylight.Work> work=List.of(new Daylight.Work("food",!food,60),new Daylight.Work("tools",!wood,120),new Daylight.Work("parts",false,90,Set.of("tools")));
		work=Daylight.arrange(work,time(),j.level.canSeeSky(j.feet())?sky():Daylight.Sky.CLEAR);
		// what is growing is harvested when it is ripe; before that comes the work that fits in
		double ripe=cropsIn();
		List<Daylight.Work> first=Double.isFinite(ripe)?Crops.meanwhile(work,ripe):work,rest=new ArrayList<>(work);
		rest.removeAll(first);
		for(Daylight.Work w:first)ready(w.id(),bill,needs);
		if(Double.isFinite(ripe))tendIfDue();
		for(Daylight.Work w:rest)ready(w.id(),bill,needs);
	}
	private void ready(String what,Map<Item,Integer> bill,int needs){
		double seconds=buildSeconds(needs);
		switch(what){
			case "food"->{
				if(j.supply.any())prepare(Loadout.Trip.BUILD,Rations.Work.BUILD,seconds,30); // tools, buckets and food from the chests, before any are made
				if(!j.supply.any()||foods().isEmpty())packFood(Rations.Work.BUILD,seconds,30,foods().isEmpty());
			}
			case "tools"->tools();
			default->{if(!bill.isEmpty())parts(bill);}
		}
	}
	/** What the blueprint still takes. Large ones are counted in pieces, so that the game goes on meanwhile. */
	private Map<Item,Integer> bill(){
		int[] n={0};
		return j.pl.materials(j.level,p->{if((++n[0]&1023)==0)j.breathe();return j.level.getBlockState(p);});
	}
	/** The same without what comes out of the ground, when the site is dug first. */
	private Map<Item,Integer> toGet(Map<Item,Integer> bill){
		if(bill.isEmpty()||!j.pr().digFirst)return bill;
		Map<Item,Integer> gives=Plot.recoverable(j.level,j.pl,s->!s.requiresCorrectToolForDrops()||j.miner.pick.tool(s)>=0,j::breathe),rest=new LinkedHashMap<>();
		bill.forEach((it,k)->{int left=k-gives.getOrDefault(it,0);if(left>0)rest.put(it,left);});
		return rest;
	}
	/** How well off it is: the pickaxe first, then food and wood. */
	private int means(){
		int t=pick(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE)?4:pick(Items.IRON_PICKAXE)?3:pick(Items.STONE_PICKAXE)?2:pick(Items.WOODEN_PICKAXE)?1:0;
		return t*1000+(foods().isEmpty()?0:500)+Math.min(64,g.logs())+Math.min(64,j.count(Items.COBBLESTONE))+20*Math.min(24,j.count(Items.RAW_IRON)+j.count(Items.IRON_INGOT))+100*Math.min(8,j.count(Items.DIAMOND)); // one more piece of iron or a diamond counts for more than the logs burned on the way
	}
	/** Survive, wherever it stands: wood, tools, food and a safe night. What is not here is looked for further on, from each new place again. A marked box does not hold it back. */
	String survive(){
		if(j.mc.player.getAbilities().instabuild)return "Survival mode required";
		BlockPos a=Gather.a,b=Gather.b;Gather.a=Gather.b=null;
		String end="";g.free=true;
		try{
			for(int round=0,idle=0;round<16&&idle<4&&!j.dead;round++){
				j.home=j.feet();g.fresh();
				if(darkUnsafe()&&!below()&&!g.shelter())j.say("survive","no shelter to be had here, going on");
				int had=means();
				if((round==0||!j.pr().oldHands)&&Flow.on){boolean was=g.busy;g.busy=true;try{var f=new Flow(j);for(int go=0;go<6&&!j.dead&&!pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE);go++){long from=j.age;int has=means();f.tools();f.diamonds();if(!j.pr().oldHands&&!j.dead&&foods().isEmpty()&&(j.mc.player.getHealth()<=8||j.mc.player.getFoodData().getFoodLevel()<=6)){if(f.meal())continue;break;}if(j.age-from<200&&means()<=has)break;}if(!j.dead)f.armour();}finally{g.busy=was;}} // the engine of 1.0 first; whatever it leaves is done the way it was
				end=run();
				if(!end.startsWith("Local survey done"))return end;
				if(foods().isEmpty()&&!huntFood(true)&&!(g.toHerd()&&huntFood(true)))packFood(Rations.Work.GATHER,180,30,true);
				j.eat();
				if(pick(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE)&&!foods().isEmpty())break;
				idle=means()>had?0:idle+1;
				if(idle>0&&idle<4){j.say("survive","nothing new here, on to other ground ("+idle+" of 3)");if(!j.pr().oldHands&&foods().isEmpty()&&pick(Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)&&g.lit()&&new Flow(j).herd())continue;if(!explore(!pick(Items.STONE_PICKAXE,Items.IRON_PICKAXE)))explore(true);}
			}
			return end;
		}finally{g.free=false;if(!j.dead||j.mc.level==j.level){Gather.a=a;Gather.b=b;}}
	}
	String run(){
		if(j.mc.player.getAbilities().instabuild)return "Survival mode required";
		if(j.mc.player.isInWater()&&!nearWant(j.feet())){g.ashore();j.home=j.feet();}
		if((Gather.a!=null||Gather.b!=null)&&!Gather.ready())return "Check both gathering corners";
		vitals();
		int needs=0,missing=0;
		Map<Item,Integer> whole=j.pl==null?Map.of():bill(),bill=toGet(whole);
		holdBuild(true);
		if(!bill.isEmpty()){
			Map<String,Integer> all=new LinkedHashMap<>();
			bill.forEach((it,n)->{if(it!=Items.WATER_BUCKET)all.put(id(it),n);});
			seenLogs=null;
			Kit.Check c=new Kit(j.pl.bp.name,all).check(1,LASTING,bag(),share(who).free(ordinary()),GameBook.of(j),this::effort,j::breathe);
			j.say("stock plan",(c.ready()>0?"everything can be made from the bag":"to get: "+c.missing())+", to make: "+c.plan().steps());
		}
		for(var entry:whole.entrySet())needs+=Math.max(0,entry.getValue()-j.count(entry.getKey())); // all of it has to be placed, wherever it comes from
		for(var entry:bill.entrySet())missing+=Math.max(0,entry.getValue()-j.count(entry.getKey()));
		j.say("survival",j.level.getDefaultClockTime()%24000+" ticks, health "+j.mc.player.getHealth()+", food "+j.mc.player.getFoodData().getFoodLevel()+", missing "+missing+" across "+bill.size()+" materials");
		j.eat();
		if(wheatPlan()&&j.want.values().stream().allMatch(s->s.is(Blocks.WHEAT)||s.is(Blocks.FARMLAND)))return wheatFarm();
		g.busy=true;
		try{
			ready(bill,needs);
			boolean iron=j.count(Items.IRON_INGOT)+j.count(Items.RAW_IRON)>=3;
			if(!iron&&pick(Items.STONE_PICKAXE))iron=!g.candidates(Items.RAW_IRON,false).isEmpty()||g.lookAround(Items.RAW_IRON,false)&&!g.candidates(Items.RAW_IRON,false).isEmpty()||exploreFor(Items.RAW_IRON);
			if(pick(Items.STONE_PICKAXE)&&!pick(Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)&&iron){
				// the furnace smelts while the rest of the iron pickaxe is got ready (the table, the sticks, food when low); then back for the ingots
				if(j.count(Items.IRON_INGOT)<3&&startSmelt(Items.RAW_IRON,Items.IRON_INGOT,3)){
					bench();sticks(2);
					if(j.mc.player.getFoodData().getFoodLevel()<=14&&j.find(x->Care.plain(x)&&Care.worth(x,16,0)>0)<0)huntFood();
				}
				if(smelt(3))fresh(Items.IRON_PICKAXE);
			}
			boolean diamond=j.count(Items.DIAMOND)>=3;
			if(!diamond&&pick(Items.IRON_PICKAXE)&&(j.pr().oldHands||!pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)))diamond=!g.candidates(Items.DIAMOND,false).isEmpty()||g.lookAround(Items.DIAMOND,false)&&!g.candidates(Items.DIAMOND,false).isEmpty()||exploreFor(Items.DIAMOND);
			if(pick(Items.IRON_PICKAXE)&&!pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)&&diamond)fresh(Items.DIAMOND_PICKAXE);
		}finally{g.busy=false;}
		j.eat();
		j.say("stock remaining",j.bag().stream().filter(x->!x.isEmpty()).toList().toString());
		if(j.pl==null)return "Local survey done. Best pick: "+(pick(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE)?"diamond or better":pick(Items.IRON_PICKAXE)?"iron":pick(Items.STONE_PICKAXE)?"stone":pick(Items.WOODEN_PICKAXE)?"wood":"none")+"; load a blueprint or explore for exposed resources";
		j.home=j.feet();j.sortOut();
		String end=j.build();
		if(end.startsWith("complete"))Mind.reserve.drop(BUILD); // what is left over belongs to nobody
		return end;
	}
}
