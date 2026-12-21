package blueprint.mod;

import blueprint.mod.core.plan.Cookbook;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import static net.minecraft.world.item.Items.*;

/** The grid of a single normal click. Null slots must stay empty. */
final class Recipes {
	record Pattern(int yield,Item[] grid){
		Map<Item,Integer> ingredients(){
			Map<Item,Integer> cost=new LinkedHashMap<>();
			for(Item item:grid)if(item!=null)cost.merge(item,1,Integer::sum);
			return cost;
		}
	}
	static final Map<Item,Pattern> book=new LinkedHashMap<>();
	static void add(Item out,int count,Item... slots){book.put(out,new Pattern(count,slots));}
	static void ring(Item out,Item around,Item core){
		add(out,1,around,around,around,around,core,around,around,around,around);
	}
	static void line(Item out,int count,Item item){add(out,count,item,item,item);}
	static void square(Item out,int count,Item item){add(out,count,item,item,null,item,item);}
	static void full(Item out,Item item){ring(out,item,item);}
	static {
		Item c=COBBLESTONE,r=REDSTONE,p=OAK_PLANKS,i=IRON_INGOT,s=STICK,t=REDSTONE_TORCH;
		add(OBSERVER,1,c,c,c,r,r,QUARTZ,c,c,c);
		add(REPEATER,1,t,r,t,STONE,STONE,STONE);
		add(COMPARATOR,1,null,t,null,t,QUARTZ,t,STONE,STONE,STONE);
		add(REDSTONE_TORCH,1,r,null,null,s);
		add(HOPPER,1,i,null,i,i,CHEST,i,null,i);
		add(BUCKET,1,i,null,i,null,i);
		add(PISTON,1,p,p,p,c,i,c,c,r,c);
		add(STICKY_PISTON,1,SLIME_BALL,null,null,PISTON);
		add(LEVER,1,s,null,null,c);
		add(WOODEN_AXE,1,p,p,null,p,s,null,null,s);
		add(STONE_AXE,1,c,c,null,c,s,null,null,s);
		add(IRON_AXE,1,i,i,null,i,s,null,null,s);
		add(TARGET,1,null,r,null,r,HAY_BLOCK,r,null,r);
		add(BOW,1,null,s,STRING,s,null,STRING,null,s,STRING);
		add(DISPENSER,1,c,c,c,c,BOW,c,c,r,c);
		add(BARREL,1,p,OAK_SLAB,p,p,null,p,p,OAK_SLAB,p);
		add(SPRUCE_SIGN,3,SPRUCE_PLANKS,SPRUCE_PLANKS,SPRUCE_PLANKS,SPRUCE_PLANKS,SPRUCE_PLANKS,SPRUCE_PLANKS,null,s);
		add(SOUL_CAMPFIRE,1,null,s,null,s,SOUL_SAND,s,OAK_LOG,OAK_LOG,OAK_LOG);
		add(OAK_DOOR,3,p,p,null,p,p,null,p,p);
		for(Item w:List.of(p,SPRUCE_PLANKS))add(w==p?OAK_TRAPDOOR:SPRUCE_TRAPDOOR,2,w,w,w,w,w,w);
		ring(CHEST,p,null);ring(NOTE_BLOCK,p,r);ring(FURNACE,c,null);
		full(SLIME_BLOCK,SLIME_BALL);full(HAY_BLOCK,WHEAT);
		line(OAK_SLAB,6,p);line(SMOOTH_STONE_SLAB,6,SMOOTH_STONE);line(BREAD,1,WHEAT);
		square(STONE_BRICKS,4,STONE);square(GLOWSTONE,1,GLOWSTONE_DUST);
		add(TORCH,4,COAL,null,null,s);
		add(LADDER,3,s,null,s,s,s,s,s,null,s);
		add(WOODEN_PICKAXE,1,p,p,p,null,s,null,null,s);add(STONE_PICKAXE,1,c,c,c,null,s,null,null,s);
		add(IRON_PICKAXE,1,i,i,i,null,s,null,null,s);add(DIAMOND_PICKAXE,1,DIAMOND,DIAMOND,DIAMOND,null,s,null,null,s);
		add(WOODEN_HOE,1,p,p,null,null,s,null,null,s);
		full(DIAMOND_BLOCK,DIAMOND);
		square(QUARTZ_BLOCK,1,QUARTZ);square(SANDSTONE,1,SAND);square(CLAY,1,CLAY_BALL);square(BRICKS,1,BRICK);square(SNOW_BLOCK,1,SNOWBALL);
		square(POLISHED_ANDESITE,4,ANDESITE);square(POLISHED_DIORITE,4,DIORITE);square(POLISHED_GRANITE,4,GRANITE);
	}
	/** Furnace results and what goes in, for a server that does not tell its recipes. */
	static final Map<Item,Item> SMELT=new LinkedHashMap<>();
	static {
		SMELT.put(IRON_INGOT,RAW_IRON);SMELT.put(GOLD_INGOT,RAW_GOLD);SMELT.put(COPPER_INGOT,RAW_COPPER);
		SMELT.put(STONE,COBBLESTONE);SMELT.put(SMOOTH_STONE,STONE);SMELT.put(GLASS,SAND);SMELT.put(BAKED_POTATO,POTATO);
		SMELT.put(COOKED_BEEF,BEEF);SMELT.put(COOKED_PORKCHOP,PORKCHOP);SMELT.put(COOKED_MUTTON,MUTTON);SMELT.put(COOKED_RABBIT,RABBIT);
	}
	/** The recipes above as the planner wants them, with "any planks" where the game takes any. Only used for things the game itself names no recipe for. */
	static List<Cookbook.Recipe> builtIn(){
		List<Cookbook.Recipe> l=new ArrayList<>();
		List<String> planks=new ArrayList<>();
		for(Item it:BuiltInRegistries.ITEM){
			String id=BlueprintAccounting.id(it);
			if(!id.startsWith("minecraft:")||!id.endsWith("_planks"))continue;
			planks.add(id);
			String wood=id.substring(10,id.length()-7);
			for(String log:List.of("_log","_stem"))if(BlueprintAccounting.item("minecraft:"+wood+log)!=AIR)l.add(bag(id,4,List.of("minecraft:"+wood+log),1));
		}
		planks.sort(Comparator.comparing((String p)->!p.equals("minecraft:oak_planks"))); // oak first, the rest as the game lists them
		l.add(bag(BlueprintAccounting.id(STICK),4,planks,1,3));
		l.add(bag(BlueprintAccounting.id(CRAFTING_TABLE),1,planks,1,2,3,4));
		String oak=BlueprintAccounting.id(OAK_PLANKS);
		book.forEach((out,p)->{
			String id=BlueprintAccounting.id(out);
			List<List<String>> cells=new ArrayList<>();
			for(int k=0;k<9;k++){
				Item in=k<p.grid().length?p.grid()[k]:null;
				String i=in==null?null:BlueprintAccounting.id(in);
				cells.add(i==null?List.of():i.equals(oak)&&!id.startsWith("minecraft:oak_")?planks:List.of(i));
			}
			l.add(new Cookbook.Recipe(id,p.yield(),Cookbook.At.TABLE,cells));
		});
		SMELT.forEach((out,in)->l.add(new Cookbook.Recipe(BlueprintAccounting.id(out),1,Cookbook.At.FURNACE,List.of(List.of(BlueprintAccounting.id(in))))));
		return l;
	}
	/** slots: 1 to 4, as in the small grid of the backpack. */
	private static Cookbook.Recipe bag(String out,int yield,List<String> in,int... slots){
		List<List<String>> cells=new ArrayList<>(Collections.nCopies(4,List.of()));
		for(int s:slots)cells.set(s-1,in);
		return new Cookbook.Recipe(out,yield,Cookbook.At.BAG,cells);
	}
}
