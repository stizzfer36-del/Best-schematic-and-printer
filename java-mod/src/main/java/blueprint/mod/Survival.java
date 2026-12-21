package blueprint.mod;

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
	static boolean recover;
	final Printer.Job j;
	final Gather g;
	final Set<BlockPos> stations=new HashSet<>();
	boolean active;
	private BlockPos table,furnace;
	private Class<?> opening;
	private long lastSurvey=-100;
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
		if(player.getHealth()<=6||player.isOnFire())throw new Printer.Halt("unsafe health or fire: take control");
		if(!j.level.getEntitiesOfClass(Monster.class,player.getBoundingBox().inflate(6),m->m.isAlive()&&m.hasLineOfSight(player)).isEmpty()&&!BlueprintMod.care.fight())
			throw new Printer.Halt("hostile nearby: move to safety");
		if(darkUnsafe())
			throw new Printer.Halt("dark outside: find shelter or light");
	}
	private boolean darkUnsafe(){
		BlockPos feet=j.feet();
		return j.level.isDarkOutside()&&j.level.canSeeSky(feet)&&j.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,feet)<8;
	}
	final Set<BlockPos> trees=new HashSet<>();
	boolean tree(BlockPos p){
		if(trees.contains(p))return true;
		if(!looksLikeTree(p))return false;
		trees.add(p.immutable());return true;
	}
	boolean looksLikeTree(BlockPos p){
		for(int y=0;y<12;y++){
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
	/** Food that is nobody's: a safe kind (above), left to itself by the game (no NoAI, not kept), away from the owner's builds and the blueprint,
	 *  and with nobody near it who must not be hurt (a villager, a pet, somebody named, a player, a golem): a blow there could catch them. */
	boolean wild(Animal a) {
		if (!safeFoodAnimal(a) || a.isNoAi() || a.isPersistenceRequired()) return false; BlockPos at = a.blockPosition();
		for (BlockPos q : j.sight.near(at, 8, 3, MADE)) if (!stations.contains(q) && !Gather.ours.contains(q)) return false; // made blocks from the index, not 2,023 cells looked up one by one
		if (nearWant(at)) for (BlockPos p : j.want.keySet()) if (p.distSqr(at) < 24 * 24) return false;
		for (var e : j.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, a.getBoundingBox().inflate(8, 4, 8), e -> e != a && e != j.mc.player && e.isAlive()))
			if (!(e instanceof Animal o && safeFoodAnimal(o)) && Combat.side(j.mc.player, e, false) != Combat.Side.FOE) return false;
		return true;
	}
	/** Kinds of block somebody made. */ private static final java.util.function.Predicate<net.minecraft.world.level.block.Block> MADE = b -> Gather.madeBlock(b.defaultBlockState());
	/** The blueprint's box, worked out once per blueprint: only an animal near the box needs the block-by-block check. */ private Object boxOf; private int boxSize; private BlockPos lo, hi;
	private boolean nearWant(BlockPos at) {
		if (j.want.isEmpty()) return false; if (boxOf != j.want || boxSize != j.want.size()) { boxOf = j.want; boxSize = j.want.size(); int[] m = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}; for (BlockPos p : j.want.keySet()) { m[0] = Math.min(m[0], p.getX()); m[1] = Math.min(m[1], p.getY()); m[2] = Math.min(m[2], p.getZ()); m[3] = Math.max(m[3], p.getX()); m[4] = Math.max(m[4], p.getY()); m[5] = Math.max(m[5], p.getZ()); } lo = new BlockPos(m[0], m[1], m[2]); hi = new BlockPos(m[3], m[4], m[5]); }
		long dx = Math.max(0, Math.max(lo.getX() - at.getX(), at.getX() - hi.getX())), dy = Math.max(0, Math.max(lo.getY() - at.getY(), at.getY() - hi.getY())), dz = Math.max(0, Math.max(lo.getZ() - at.getZ(), at.getZ() - hi.getZ())); return dx * dx + dy * dy + dz * dz < 24 * 24;
	}
	boolean huntFood() {
		var player=j.mc.player;
		if(j.find(s->Care.plain(s)&&Care.worth(s,player.getFoodData().getFoodLevel(),player.getFoodData().getSaturationLevel())>0)>=0)return true;
		List<Animal> animals=j.level.getEntitiesOfClass(Animal.class,player.getBoundingBox().inflate(16,6,16),this::wild);
		animals.sort(Comparator.comparingDouble(a->a.distanceToSqr(player)));
		for(Animal animal:animals){
			if(Math.abs(animal.getY()-player.getY())>6)continue;
			int before=j.count(Items.BEEF)+j.count(Items.PORKCHOP)+j.count(Items.MUTTON)+j.count(Items.RABBIT)
				+j.count(Items.COOKED_BEEF)+j.count(Items.COOKED_PORKCHOP)+j.count(Items.COOKED_MUTTON)+j.count(Items.COOKED_RABBIT);
			if(!j.fight.forage(animal,240))continue;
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
		if(Gather.ready()||j.mc.player.getFoodData().getFoodLevel()<=7||darkUnsafe())return false;
		g.lookAround(woodSearch?null:Items.WHEAT_SEEDS,woodSearch);var at=j.feet();visited.add(at);
		var f=Planner.flood(j.level,at,at,32,null,1,j::breathe);
		double best=-1;BlockPos goal=null;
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
			if(score>best&&f.path(p).stream().allMatch(g::routeSafe)){best=score;goal=p;}
		}
		if(goal==null)return false;
		j.say("explore",goal.toShortString());return g.travel(goal,f,null);
	}
	boolean exploreFor(Item need){
		if(need==null||!Set.of(Items.COBBLESTONE,Items.COAL,Items.RAW_IRON,Items.RAW_COPPER,Items.DIAMOND,Items.REDSTONE,Items.QUARTZ).contains(need))return false;
		if(!j.survival.active||Gather.ready()||j.mc.player.getFoodData().getFoodLevel()<=7||darkUnsafe())return false;
		g.lookAround(need,false);var at=j.feet();var f=Planner.flood(j.level,at,at,48,null,2,j::breathe);BlockPos goal=null;double best=-1e9;
		for(var p:f.prev.keySet()){
			if(p.getY()>=at.getY()-3||f.cost.get(p)>55||p.distManhattan(j.home)>80||visited.contains(p)||!g.ground(p))continue;
			double score=(at.getY()-p.getY())*1.2+(j.level.canSeeSky(p)?0:20)-f.cost.get(p)*.45;
			if(score>best&&f.path(p).stream().allMatch(g::routeSafe)){best=score;goal=p;}
		}
		if(goal==null)return false;
		visited.add(goal.immutable());j.say("explore",BuiltInRegistries.ITEM.getKey(need).getPath()+" route via "+goal.toShortString());
		return g.travel(goal,f,null);
	}
	boolean logs(int planks){
		if(wood==null){
			for(ItemStack s:j.bag())if(s.is(ItemTags.PLANKS)){wood=s.getItem();break;}
			if(wood==null)for(ItemStack s:j.bag())if(s.is(ItemTags.LOGS)){wood=g.planks(s.getItem());if(wood!=null)break;}
			if(wood==null&&g.candidates(null,true).isEmpty())g.lookAround(null,true);
			if(wood==null)for(BlockPos p:g.candidates(null,true)){wood=g.planks(Gather.drop(j.level.getBlockState(p)));if(wood!=null)break;}
		}
		return wood!=null&&g.obtain(wood,planks,0);
	}
	boolean sticks(int n){
		while(j.count(Items.STICK)<n)if(!logs(2)||!g.craft(wood,Items.STICK,new int[]{1,3}))return false;
		return true;
	}
	BlockPos station(Block block){
		var at=j.feet();
		for(var p:BlockPos.betweenClosed(at.offset(-4,-2,-4),at.offset(4,2,4)))
			if(j.level.getBlockState(p).is(block)&&(block==Blocks.CRAFTING_TABLE||stations.contains(p)))return p.immutable();
		if(j.count(block.asItem())==0)return null;
		// two steps away on the same level first; standing in a dug hollow, one level up or down, or one or three steps away
		for(int dy:new int[]{0,1,-1})for(int far:new int[]{2,1,3})for(Direction dir:Direction.Plane.HORIZONTAL){
			var p=at.relative(dir,far).above(dy);if(!g.ground(p)||!j.level.getBlockState(p).isAir()||j.want.containsKey(p)||!j.level.getBlockState(p.above()).isAir())continue;
			if(j.place(p,block.defaultBlockState(),false)){stations.add(p);Gather.ours.add(p.immutable());return p;}
		}
		return null;
	}
	boolean bench(){
		if(table!=null&&j.level.getBlockState(table).is(Blocks.CRAFTING_TABLE))return true;
		table=station(Blocks.CRAFTING_TABLE);
		if(table==null&&logs(4)&&g.craft(wood,Items.CRAFTING_TABLE,new int[]{1,2,3,4}))table=station(Blocks.CRAFTING_TABLE);
		return table!=null;
	}
	boolean open(BlockPos p,Class<?> type){
		if(open1(p,type))return true;
		j.until(()->j.mc.gui.screen()==null&&!j.mc.player.isCrouching()&&j.mc.player.onGround()&&j.mc.player.getDeltaMovement().horizontalDistance()<.02,10);return open1(p,type); // once more after a busy moment: when nothing is open, the body stands still and upright
	}
	boolean open1(BlockPos p,Class<?> type){
		if(p==null)return false;
		// first walk close enough: the station may be far after other work
		if(!g.aim(p)){
			var f=Planner.flood(j.level,j.feet(),p,24,null,1,j::breathe);BlockPos best=null;double near=1e9;
			for(var c:f.prev.keySet()){
				if(!Planner.standable(j.level,c))continue;
				var eye=Planner.eye(j.level,c,0);
				if(Planner.line(j.level,j.mc.player,p,c,eye)==null)continue;
				double d=c.distSqr(p);if(d<near){near=d;best=c;}
			}
			if(best==null||!g.travel(best,f,p))return false;
		}
		if(!g.aim(p)||j.mc.player.isCrouching())return false;
		opening=type;j.releaseAll();j.click(j.mc.options.keyUse);
		for(int t=0;t<40&&!owns(j.mc.gui.screen());t++)j.tick();
		if(!owns(j.mc.gui.screen())){opening=null;return false;}
		j.until(()->j.mc.player.containerMenu.getStateId()!=0,6);return true; // the server has sent what lies in it
	}
	void close(){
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
				click(back,0,ContainerInput.PICKUP);j.ticks(3);
				if(!m.getCarried().isEmpty())return false;
			}
			if(grid&&tries>0&&m.getSlot(slot).getItem().is(it))return true;
			int from=-1;
			for(int i=m.slots.size()-36;i<m.slots.size()&&from<0;i++)if(m.getSlot(i).getItem().is(it))from=i;
			if(from<0)return false;
			click(from,0,ContainerInput.PICKUP);click(slot,1,ContainerInput.PICKUP);
			if(!m.getCarried().isEmpty())click(from,0,ContainerInput.PICKUP);
			if(!grid)return m.getSlot(slot).getItem().is(it)||slot==1;
			for(int t=0;t<10&&!m.getSlot(slot).getItem().is(it);t++)j.tick();
			if(m.getSlot(slot).getItem().is(it))return true;
			j.say("click undone","slot "+slot+" "+it+", cursor "+m.getCarried());
			j.ticks(5);
		}
		return false;
	}
	boolean recipe(Item result,Item... grid){
		int initial=j.count(result);
		for(int pass=0;pass<3;pass++){
			if(attempt(result,grid))return true;
			j.ticks(12);
			if(j.count(result)>initial)return true;
			if(j.mc.gui.screen()!=null||!j.mc.player.inventoryMenu.getCarried().isEmpty())break;
		}
		return false;
	}
	boolean attempt(Item result,Item... grid){
		j.say("craft",result.toString());
		if(!bench()||!open(table,CraftingMenu.class)){j.say("blocked","cannot open crafting table");return false;}
		int before=j.count(result);
		try{
			var m=j.mc.player.containerMenu;
			for(int i=1;i<=9;i++)if(!m.getSlot(i).getItem().isEmpty())return false;
			// the game's recipe book fills the grid itself, as when a player clicks the recipe; by hand only when that fails
			if(placeByBook(m,result,false,BOOK_TABLE))click(0,0,ContainerInput.QUICK_MOVE);
			else{
			for(int i=1;i<=9;i++)if(!m.getSlot(i).getItem().isEmpty())return false;
			for(int i=0;i<grid.length;i++)if(grid[i]!=null&&!put(grid[i],i+1)){j.say("craft interrupted","slot "+(i+1)+" needs "+grid[i]+", cursor "+m.getCarried());return false;}
			for(int k=0;k<25&&!m.getSlot(0).getItem().is(result);k++)j.tick();
			if(!m.getSlot(0).getItem().is(result)){j.say("no result",m.getItems().subList(0,10).toString());return false;}
			click(0,0,ContainerInput.QUICK_MOVE);
			}
		}finally{close();}
		// the server may answer late: wait for the result in the bag before saying it failed
		for(int t=0;t<20&&j.count(result)<=before;t++)j.tick();
		return j.count(result)>before;
	}
	boolean tool(Item head,Item pick){
		if(j.find(i->i.is(pick)&&!Care.worn(i))>=0)return true; // a worn one does not count
		if(!bench()||!sticks(2))return false;
		if(pick==Items.WOODEN_PICKAXE){if(!logs(3))return false;head=wood;}
		else if(j.count(head)<3&&!g.obtain(head,3,0))return false;
		return recipe(pick,head,head,head,null,Items.STICK,null,null,Items.STICK);
	}
	boolean axe(Item result){
		if(j.find(i->i.is(result)&&!Care.worn(i))>=0)return true;
		if(!bench()||!sticks(2))return false;
		Item head;
		if(result==Items.WOODEN_AXE){if(!logs(3))return false;head=wood;}
		else {head=result==Items.STONE_AXE?Items.COBBLESTONE:Items.IRON_INGOT;if(!g.obtain(head,3,0))return false;}
		return recipe(result,head,head,null,head,Items.STICK,null,null,Items.STICK);
	}
	boolean smelt(int n){return smelt(Items.RAW_IRON,Items.IRON_INGOT,n);}
	boolean smelt(Item raw,Item result,int n){
		if(j.count(result)>=n)return true;
		if(furnace==null||!j.level.getBlockState(furnace).is(Blocks.FURNACE)){
			Item c=Items.COBBLESTONE;
			if(j.count(Items.FURNACE)==0&&(!g.obtain(c,8,0)||!recipe(Items.FURNACE,c,c,c,c,null,c,c,c,c)))return false;
			furnace=station(Blocks.FURNACE);
		}
		int need=n-j.count(result);
		if(furnace==null){j.say("smelt","no furnace");return false;}if(!supply(raw,need)){j.say("smelt","no "+raw);return false;}
		Item fuel=Items.COAL;int pieces=(need+7)/8;
		if(j.count(fuel)<pieces&&!g.obtain(fuel,pieces,0)){
			pieces=(need*2+2)/3;
			if(!logs(pieces)){
				// already in the bag: planks burn 1.5 each, like logs
				var stack=j.bag().stream().filter(x->x.is(ItemTags.PLANKS)).findFirst().orElse(null);
				if(stack==null){j.say("smelt","no coal, no wood, no planks");return false;}
				fuel=stack.getItem();
				if(j.count(fuel)<pieces){j.say("smelt","not enough planks");return false;}
			}else fuel=wood;
		}
		if(!open(furnace,FurnaceMenu.class)){j.say("smelt","cannot open the furnace at "+furnace.toShortString());return false;}
		try{
			var m=j.mc.player.containerMenu;
			for(int i=0;i<3;i++)if(!m.getSlot(i).getItem().isEmpty())return false;
			// fuel first (the recipe book does not put fuel in), then the recipe book puts the raw in
			for(int i=0;i<pieces;i++)if(!put(fuel,1))return false;
			if(!placeByBook(m,raw,true,BOOK_FURNACE)){j.say("smelt","recipe book did not fill the furnace: by hand");for(int i=0;i<need;i++)if(!put(raw,0))return false;}
			for(int t=0;t<need*200+100;t++){
				if(j.mc.player.getHealth()<=8||j.mc.player.isOnFire())break;
				if(m.getSlot(2).getItem().getCount()>=need)break;
				j.tick();
			}
			if(m.getSlot(2).getItem().is(result))click(2,0,ContainerInput.QUICK_MOVE);
			if(!m.getSlot(0).getItem().isEmpty())click(0,0,ContainerInput.QUICK_MOVE); // what is left unsmelted goes back to the bag
		}finally{close();}
		return j.count(result)>=n;
	}
	private final Set<Item> making=new HashSet<>();
	boolean supply(Item it,int n){
		if(j.count(it)>=n)return true;
		if(it==Items.IRON_INGOT)return smelt(n);
		if(it==Items.STONE)return smelt(Items.COBBLESTONE,it,n);
		if(it==Items.SMOOTH_STONE)return smelt(Items.STONE,it,n);
		if(it==Items.GLASS)return smelt(Items.SAND,it,n);
		if(it==Items.BAKED_POTATO)return smelt(Items.POTATO,it,n);
		if(it==Items.WATER_BUCKET&&j.count(Items.BUCKET)==0){
			if(!smelt(3)||!recipe(Items.BUCKET,Items.IRON_INGOT,null,Items.IRON_INGOT,null,Items.IRON_INGOT))return false;
		}
		if(it==Items.STICK)return sticks(n);
		Item[] book=book(it);
		// a recipe can lead back to itself (iron ingot from a block, the block from 9 ingots): one try per item, then gather instead
		if(book!=null&&making.add(it)){
			try{
			if(bench()){
				int attempts=0;
				while(j.count(it)<n&&attempts++<16){
					Map<Item,Integer> need=new LinkedHashMap<>();
					for(Item in:book)if(in!=null)need.merge(in,1,Integer::sum);
					boolean got=true;
					for(var e:need.entrySet())if(!supply(e.getKey(),e.getValue())){got=false;break;}
					if(!got||!recipe(it,book))break;
				}
				if(j.count(it)>=n)return true;
			}
			}finally{making.remove(it);}
		}
		return g.obtain(it,n,0);
	}
	/** The game's own recipe book: the 3x3 grid of a crafting recipe that makes this, or null. */
	Item[] book(Item want){
		var server=j.mc.getSingleplayerServer();
		var context=net.minecraft.world.item.crafting.display.SlotDisplayContext.fromLevel(j.level);
		List<net.minecraft.world.item.crafting.display.RecipeDisplay> all=new ArrayList<>();
		if(server!=null){for(var holder:server.getRecipeManager().getRecipes())if(holder.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe)all.addAll(holder.value().display());}
		else for(var e:known())all.add(e.display()); // on a server: the recipes the player's own recipe book knows
		{
			for(var display:all){
				if(display.result().resolveForStacks(context).stream().noneMatch(s->s.is(want)))continue;
				if(display instanceof net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay d){
					Item[] grid=new Item[9];
					for(int y=0;y<d.height();y++)for(int x=0;x<d.width();x++){
						var stack=d.ingredients().get(y*d.width()+x).resolveForFirstStack(context);
						if(!stack.isEmpty())grid[y*3+x]=stack.getItem();
					}
					return grid;
				}
				if(display instanceof net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay d){
					Item[] grid=new Item[9];int at=0;
					for(var slot:d.ingredients()){var stack=slot.resolveForFirstStack(context);if(!stack.isEmpty())grid[at++]=stack.getItem();}
					return grid;
				}
			}
		}
		j.say("book","no recipe for "+want);
		return null;
	}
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
	boolean placeByBook(AbstractContainerMenu m,Item want,boolean max,java.util.function.Predicate<net.minecraft.world.item.crafting.display.RecipeDisplay> fits){
		var context=net.minecraft.world.item.crafting.display.SlotDisplayContext.fromLevel(j.level);boolean furnace=fits==BOOK_FURNACE;
		for(var e:known()){
			var d=e.display();if(!fits.test(d))continue;
			if(furnace){
				if(!(d instanceof net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay f)||f.ingredient().resolveForStacks(context).stream().noneMatch(x->x.is(want)))continue;
				if(d.craftingStation().resolveForStacks(context).stream().noneMatch(x->x.is(Items.FURNACE)))continue; // a smoker's or blast furnace's recipe does not go in a furnace
			}else if(d.result().resolveForStacks(context).stream().noneMatch(x->x.is(want)))continue;
			j.say("recipe book",(furnace?"smelt ":"craft ")+want);
			j.input();var id=e.id();j.later(()->{if(j.mc.player.containerMenu==m)j.mc.gameMode.handlePlaceRecipe(m.containerId,id,max);});
			for(int t=0;t<25;t++){j.tick();if(m.getSlot(0).getItem().is(want))return true;}
			j.say("recipe book","no answer for "+want+" (missing items, or the server refused)");
			return false;
		}
		j.say("recipe book","the book does not list "+want);
		return false;
	}
	boolean pick(Item... choices){for(Item i:choices)if(j.find(x->x.is(i)&&!Care.worn(x))>=0)return true;return false;}
	boolean wheatPlan(){return j.want.values().stream().anyMatch(s->s.is(Blocks.WHEAT));}
	boolean harvestAndReplant(BlockPos p){
		if(!g.insideMarked(p))return false;
		BlockState state=j.level.getBlockState(p);
		if(!(state.getBlock() instanceof CropBlock crop)||!crop.isMaxAge(state))return false;
		Item seed=state.is(Blocks.WHEAT)?Items.WHEAT_SEEDS:state.is(Blocks.CARROTS)?Items.CARROT:state.is(Blocks.POTATOES)?Items.POTATO:state.is(Blocks.BEETROOTS)?Items.BEETROOT_SEEDS:null;
		if(seed==null)return false;
		if(!g.harvest(p)||j.count(seed)==0&&!g.obtain(seed,1,0)||!j.select(seed)||!g.aim(p.below()))return false;
		j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(p).getBlock()==state.getBlock()&&!j.pending(p),10);
		BlockState replanted=j.level.getBlockState(p);
		return replanted.getBlock()==state.getBlock()&&replanted.getBlock() instanceof CropBlock replantedCrop&&replantedCrop.getAge(replanted)==0;
	}
	boolean wheatTools(){
		if(j.find(i->i.is(ItemTags.HOES))>=0)return true;
		return bench()&&sticks(2)&&logs(2)&&recipe(Items.WOODEN_HOE,wood,wood,null,null,Items.STICK,null,null,Items.STICK);
	}
	String wheatFarm(){
		g.busy=true;
		try{
			if(j.find(i->Care.plain(i)&&Care.worth(i,j.mc.player.getFoodData().getFoodLevel(),j.mc.player.getFoodData().getSaturationLevel())>0)<0)huntFood();
			boolean equipped=wheatTools();
			if(equipped)axe(Items.WOODEN_AXE);
			for(int pass=0;!equipped&&pass<5;pass++){
				if(!explore(true))break;
				if(j.count(Items.STICK)==0)wood=null;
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
					j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(soil).is(Blocks.FARMLAND)&&!j.pending(soil),8);
					if(!j.level.getBlockState(soil).is(Blocks.FARMLAND))return "Could not till "+soil;
				}
				if(!j.select(Items.WHEAT_SEEDS)||!g.aim(soil))return "Could not aim at "+soil;
				j.click(j.mc.options.keyUse);j.until(()->j.level.getBlockState(bed).is(Blocks.WHEAT)&&!j.pending(bed),10);
				if(!j.level.getBlockState(bed).is(Blocks.WHEAT))return "Could not plant "+bed;
			}
			return "Planted "+beds.size()+" wheat beds";
		}finally{g.busy=false;}
	}
	String run(){
		if(j.mc.player.getAbilities().instabuild)return "Survival mode required";
		if((Gather.a!=null||Gather.b!=null)&&!Gather.ready())return "Check both gathering corners";
		vitals();
		int needs=0;
		Map<Item,Integer> bill=j.pl==null?Map.of():j.pl.materials(j.level);
		j.say("stock plan",Recipes.plan(bill,j.bag()).toString());
		for(var entry:bill.entrySet())needs+=Math.max(0,entry.getValue()-j.count(entry.getKey()));
		j.say("survival",j.level.getDefaultClockTime()%24000+" ticks, health "+j.mc.player.getHealth()+", food "+j.mc.player.getFoodData().getFoodLevel()+", missing "+needs+" across "+bill.size()+" materials");
		j.eat();
		if(wheatPlan()&&j.want.values().stream().allMatch(s->s.is(Blocks.WHEAT)||s.is(Blocks.FARMLAND)))return wheatFarm();
		g.busy=true;
		try{
			if(j.find(x->Care.plain(x)&&Care.worth(x,16,0)>0)<0){
				if(!huntFood()&&!g.obtain(Items.CARROT,3,0)&&!g.obtain(Items.POTATO,3,0)&&g.obtain(Items.WHEAT,3,0))
					recipe(Items.BREAD,Items.WHEAT,Items.WHEAT,Items.WHEAT);
			}
			if(j.find(i->i.is(ItemTags.AXES)&&!Care.worn(i))<0)axe(Items.WOODEN_AXE);
			if(!pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE,Items.IRON_PICKAXE,Items.STONE_PICKAXE)){
				boolean can=pick(Items.WOODEN_PICKAXE)||tool(null,Items.WOODEN_PICKAXE);
				if(can)tool(Items.COBBLESTONE,Items.STONE_PICKAXE);
			}
			if(pick(Items.STONE_PICKAXE,Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)
				&&j.find(i->i.is(Items.STONE_AXE)&&!Care.worn(i))<0)axe(Items.STONE_AXE);
			boolean iron=j.count(Items.IRON_INGOT)+j.count(Items.RAW_IRON)>=3;
			if(!iron&&pick(Items.STONE_PICKAXE))iron=!g.candidates(Items.RAW_IRON,false).isEmpty()||g.lookAround(Items.RAW_IRON,false)&&!g.candidates(Items.RAW_IRON,false).isEmpty()||exploreFor(Items.RAW_IRON);
			if(pick(Items.STONE_PICKAXE)&&!pick(Items.IRON_PICKAXE,Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)&&iron&&smelt(3))tool(Items.IRON_INGOT,Items.IRON_PICKAXE);
			boolean diamond=j.count(Items.DIAMOND)>=3;
			if(!diamond&&pick(Items.IRON_PICKAXE))diamond=!g.candidates(Items.DIAMOND,false).isEmpty()||g.lookAround(Items.DIAMOND,false)&&!g.candidates(Items.DIAMOND,false).isEmpty()||exploreFor(Items.DIAMOND);
			if(pick(Items.IRON_PICKAXE)&&!pick(Items.DIAMOND_PICKAXE,Items.NETHERITE_PICKAXE)&&diamond)tool(Items.DIAMOND,Items.DIAMOND_PICKAXE);
		}finally{g.busy=false;}
		j.eat();
		j.say("stock remaining",j.bag().stream().filter(x->!x.isEmpty()).toList().toString());
		if(j.pl==null)return "Local survey done. Best pick: "+(pick(Items.NETHERITE_PICKAXE,Items.DIAMOND_PICKAXE)?"diamond or better":pick(Items.IRON_PICKAXE)?"iron":pick(Items.STONE_PICKAXE)?"stone":pick(Items.WOODEN_PICKAXE)?"wood":"none")+"; load a blueprint or explore for exposed resources";
		j.home=j.feet();j.sortOut();return j.build();
	}
}
