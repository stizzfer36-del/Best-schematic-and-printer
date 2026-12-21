package blueprint.mod;

import blueprint.mod.core.plan.Cookbook;
import java.util.*;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/** The recipes of the world that is being played, as the planner wants them: read once from the game (all of them in single player, on a server what the player's own recipe book knows) and kept until there are more. */
final class GameBook implements Cookbook {
	private static volatile GameBook last;
	private static GameBook plain;
	private static Object level;
	private static int stamp;
	/** The job that asked last. */
	private static java.lang.ref.WeakReference<Printer.Job> asked = new java.lang.ref.WeakReference<>(null);

	/** Called on the worker thread. */
	static GameBook of(Printer.Job j) {
		var known = j.mc.getSingleplayerServer() == null ? j.survival.known() : null;
		int now = known == null ? -1 : known.size();
		if (last == null || level != j.level || stamp != now) {
			GameBook b = new GameBook();
			if (last != null && level == j.level) b.failed.putAll(last.failed); // a server's book grows with every new thing in the bag: what did not work still does not
			ContextMap c = SlotDisplayContext.fromLevel(j.level);
			int n = 0;
			if (known == null) {
				for (var holder : j.mc.getSingleplayerServer().getRecipeManager().getRecipes()) {
					if ((++n & 63) == 0) j.breathe();
					for (RecipeDisplay d : holder.value().display()) b.add(d, c);
				}
			} else {
				for (var e : known) {
					if ((++n & 63) == 0) j.breathe();
					b.add(e.display(), c);
				}
				for (Recipe r : Recipes.builtIn()) b.addIfNone(r);
			}
			last = b;
			level = j.level;
			stamp = now;
		}
		if (asked.get() != j) { // another job: what failed twice gets one more try, or a mob at the wrong moment would mean no pickaxe until the next login
			asked = new java.lang.ref.WeakReference<>(j);
			last.failed.replaceAll((r, n) -> Math.min(n, 1));
		}
		return last;
	}

	/** What is known without asking the game: the recipes read last, or before any job the mod's own list. Reads nothing, so it may be called between jobs. */
	static synchronized GameBook known() {
		if (last != null) return last;
		if (plain == null) { GameBook b = new GameBook(); for (Recipe r : Recipes.builtIn()) b.addIfNone(r); plain = b; }
		return plain;
	}
	/** The nine cells of the table, null where nothing lies. Of several that would do, the one there is most of; the first when there is none. */
	static List<String> nine(Recipe r, java.util.function.ToIntFunction<String> have) {
		String[] out = new String[9];
		int wide = r.cells().size() == 4 ? 2 : 3;
		Map<List<String>, String> chosen = new HashMap<>();
		for (int i = 0; i < r.cells().size() && i < 9; i++) {
			List<String> any = r.cells().get(i);
			if (any.isEmpty()) continue;
			out[i / wide * 3 + i % wide] = chosen.computeIfAbsent(any, l -> {
				String best = l.getFirst();
				for (String s : l) if (have.applyAsInt(s) > have.applyAsInt(best)) best = s;
				return best;
			});
		}
		return Arrays.asList(out);
	}

	private final Map<String, List<Recipe>> all = new HashMap<>();
	private final Map<String, Integer> stacks = new HashMap<>();
	/** Did not work here: the server refused it, or the grid stayed empty. */
	private final Map<Recipe, Integer> failed = new HashMap<>();

	private void add(RecipeDisplay d, ContextMap c) {
		Set<Item> done = new HashSet<>();
		for (ItemStack made : d.result().resolveForStacks(c)) {
			if (made.isEmpty() || !done.add(made.getItem()) || done.size() > 4) continue;
			Recipe r = read(d, c, BlueprintAccounting.id(made.getItem()), Math.max(1, made.getCount()));
			if (r != null && !r.parts().isEmpty()) all.computeIfAbsent(r.out(), k -> new ArrayList<>()).add(r);
		}
	}
	/** The game's recipes come first: a built-in one only when the game names none of its sort. */
	private void addIfNone(Recipe r) {
		List<Recipe> l = all.computeIfAbsent(r.out(), k -> new ArrayList<>());
		boolean oven = r.at() == At.FURNACE;
		if (l.stream().noneMatch(o -> (o.at() == At.FURNACE) == oven)) l.add(r);
	}
	/** Null: made in some other way (smithing, stone cutter, another furnace). */
	static Recipe read(RecipeDisplay d, ContextMap c, String out, int yield) {
		if (d instanceof ShapedCraftingRecipeDisplay s) {
			List<List<String>> in = new ArrayList<>();
			for (var x : s.ingredients()) in.add(options(x.resolveForStacks(c), false));
			boolean bag = s.width() <= 2 && s.height() <= 2 && one(in);
			int wide = bag ? 2 : 3;
			List<List<String>> cells = new ArrayList<>(Collections.nCopies(wide * wide, List.of()));
			for (int y = 0; y < s.height(); y++) for (int x = 0; x < s.width(); x++) cells.set(y * wide + x, in.get(y * s.width() + x));
			return new Recipe(out, yield, bag ? At.BAG : At.TABLE, cells);
		}
		if (d instanceof ShapelessCraftingRecipeDisplay s) {
			List<List<String>> in = new ArrayList<>();
			for (var x : s.ingredients()) in.add(options(x.resolveForStacks(c), false));
			if (in.size() > 9 || in.contains(List.of())) return null; // an ingredient the game names nothing for
			boolean bag = in.size() <= 4 && one(in);
			List<List<String>> cells = new ArrayList<>(Collections.nCopies(bag ? 4 : 9, List.of()));
			for (int i = 0; i < in.size(); i++) cells.set(i, in.get(i));
			return new Recipe(out, yield, bag ? At.BAG : At.TABLE, cells);
		}
		if (d instanceof FurnaceRecipeDisplay f) {
			if (f.craftingStation().resolveForStacks(c).stream().noneMatch(x -> x.is(Items.FURNACE))) return null; // a smoker's or blast furnace's
			List<String> in = options(f.ingredient().resolveForStacks(c), true);
			return in.isEmpty() ? null : new Recipe(out, yield, At.FURNACE, List.of(in));
		}
		return null;
	}
	/** One kind of ingredient only: the backpack's grid is filled with a single stack. */
	private static boolean one(List<List<String>> cells) { return cells.stream().filter(o -> !o.isEmpty()).distinct().count() == 1; }
	/** whole: leave out tools and armour, which the furnace would melt down. */
	private static List<String> options(List<ItemStack> stacks, boolean whole) {
		Set<String> l = new LinkedHashSet<>();
		for (ItemStack s : stacks) if (!s.isEmpty() && !(whole && s.isDamageableItem())) l.add(BlueprintAccounting.id(s.getItem()));
		return List.copyOf(l);
	}

	@Override public List<Recipe> ways(String item) {
		List<Recipe> l = all.getOrDefault(item, List.of());
		return failed.isEmpty() ? l : l.stream().filter(r -> failed.getOrDefault(r, 0) < 2).toList();
	}
	@Override public int stack(String item) { return stacks.computeIfAbsent(item, i -> Math.max(1, new ItemStack(BlueprintAccounting.item(i)).getMaxStackSize())); }
	/** Once may be bad luck (a mob, a busy server); after the second time this job does not try it again. */
	void failed(Recipe r) { failed.merge(r, 1, Integer::sum); }
	void worked(Recipe r) { failed.remove(r); }
}
