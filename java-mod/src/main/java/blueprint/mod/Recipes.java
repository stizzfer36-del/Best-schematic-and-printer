package blueprint.mod;

import java.util.*;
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
	}
	/** Consume each stock item once, including surplus output of earlier crafts. */
	static Map<Item,Integer> plan(Map<Item,Integer> bill,List<ItemStack> bag){
		Map<Item,Integer> stock=new HashMap<>(),raw=new LinkedHashMap<>();
		for(var stack:bag)if(!stack.isEmpty())stock.merge(stack.getItem(),stack.getCount(),Integer::sum);
		bill.forEach((item,n)->expand(stock,raw,item,n));
		return raw;
	}
	static void expand(Map<Item,Integer> stock,Map<Item,Integer> raw,Item item,int n){
		int use=Math.min(n,stock.getOrDefault(item,0));stock.merge(item,-use,Integer::sum);
		n-=use;if(n<=0)return;
		var pattern=book.get(item);
		if(pattern==null){
			if(item==STICK)pattern=new Pattern(4,new Item[]{OAK_PLANKS,OAK_PLANKS});
			else if(item==OAK_PLANKS||item==SPRUCE_PLANKS)pattern=new Pattern(4,new Item[]{item==OAK_PLANKS?OAK_LOG:SPRUCE_LOG});
			else{raw.merge(item,n,Integer::sum);return;}
		}
		int times=(n+pattern.yield-1)/pattern.yield;
		stock.merge(item,times*pattern.yield-n,Integer::sum);
		for(var e:pattern.ingredients().entrySet())expand(stock,raw,e.getKey(),times*e.getValue());
	}
}
