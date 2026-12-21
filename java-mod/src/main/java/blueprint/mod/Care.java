package blueprint.mod;

import blueprint.mod.core.plan.Loadout.Use;
import blueprint.mod.core.plan.Upkeep;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;

/** What the Printer may do for the character while it is ON: each with its own switch, kept in one small file. Here are only the settings and the choices; the Printer does the clicks. */
public final class Care {
	private boolean eat = true, rest = true, totem = true, armour = true, sort = true, fight; private int restAt = 8, goOnAt = 16;
	/** Only what the player put on this list is ever thrown away. Empty until then. */
	private final Set<String> junk = new TreeSet<>(); private final Path file;

	Care(Path file) {
		this.file = file; if (!Files.exists(file)) return;
		try { JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject(); eat = o.get("eat").getAsBoolean(); rest = o.get("rest").getAsBoolean(); totem = o.get("totem").getAsBoolean(); armour = o.get("armour").getAsBoolean(); sort = o.get("sort").getAsBoolean(); fight = o.has("fight") && o.get("fight").getAsBoolean(); restAt = o.get("restAt").getAsInt(); goOnAt = o.get("goOnAt").getAsInt(); for (JsonElement e : o.getAsJsonArray("junk")) junk.add(e.getAsString()); }
		catch (Exception e) { BlueprintMod.LOG.warn("Could not read {}", file, e); junk.clear(); }
	}
	private void save() {
		JsonObject o = new JsonObject(); o.addProperty("eat", eat); o.addProperty("rest", rest); o.addProperty("totem", totem); o.addProperty("armour", armour); o.addProperty("sort", sort); o.addProperty("fight", fight); o.addProperty("restAt", restAt); o.addProperty("goOnAt", goOnAt); JsonArray a = new JsonArray(); junk.forEach(a::add); o.add("junk", a);
		try { Files.createDirectories(file.getParent()); Files.writeString(file, o.toString()); } catch (java.io.IOException e) { BlueprintMod.LOG.error("Could not save {}", file, e); }
	}
	/** Eat when hungry. */
	public boolean eat() { return eat; } public void eat(boolean on) { eat = on; save(); }
	/** Pause at low health until it is back, and stop when it does not come back. */
	public boolean rest() { return rest; } public void rest(boolean on) { rest = on; save(); }
	/** Keep a totem in the other hand. */
	public boolean totem() { return totem; } public void totem(boolean on) { totem = on; save(); }
	/** Put armour on empty places and change a piece before it breaks. */
	public boolean armour() { return armour; } public void armour(boolean on) { armour = on; save(); }
	/** Lay the hotbar out for the coming work, join half stacks, throw out marked junk. */
	public boolean sort() { return sort; } public void sort(boolean on) { sort = on; save(); }
	/** Fight, hold, heal or run when a mob attacks; never against players. Off until the player switches it on. */
	public boolean fight() { return fight; } public void fight(boolean on) { fight = on; fightUntil = 0; save(); }
	private volatile long fightUntil;
	/** A monster is upon a character that works by itself: it answers for so many ticks, whatever the switch says. The switch and the file stay as the player left them. */
	void fightNow(int ticks) { fightUntil = Mind.now() + ticks; }
	/** Does it fight now: switched on, or for the moment. */
	boolean fighting() { return fight || Mind.now() < fightUntil; }
	/** Health points, 2 per heart. */
	public int restAt() { return restAt; } public void restAt(int hp) { restAt = Math.clamp(hp, 2, 18); goOnAt = Math.max(goOnAt, restAt + 1); save(); }
	public int goOnAt() { return goOnAt; } public void goOnAt(int hp) { goOnAt = Math.clamp(hp, restAt + 1, 20); save(); }
	public Set<String> junk() { return Set.copyOf(junk); } public void junk(Item i, boolean yes) { String id = BuiltInRegistries.ITEM.getKey(i).toString(); if (yes) junk.add(id); else junk.remove(id); save(); }
	boolean isJunk(ItemStack s) { return !s.isEmpty() && junk.contains(BuiltInRegistries.ITEM.getKey(s.getItem()).toString()); }

	/** How much good it does now: points that count, less those that would be lost because the bar is full. */
	static double worth(ItemStack s, int food, float sat) { var f = s.get(DataComponents.FOOD); double n = Math.min(f.nutrition(), 20 - food), full = Math.min(20, food + f.nutrition()), q = Math.max(0, Math.min(f.saturation(), full - sat)); return n + q - (f.nutrition() - n) - .5 * (f.saturation() - q); }
	/** Plain food: nothing with an effect (rotten, poisonous, golden, teleporting), nothing with a name of its own. */
	static boolean plain(ItemStack s) { var f = s.get(DataComponents.FOOD); var c = s.get(DataComponents.CONSUMABLE); return f != null && c != null && !f.canAlwaysEat() && c.onConsumeEffects().isEmpty() && !s.has(DataComponents.SUSPICIOUS_STEW_EFFECTS) && !s.has(DataComponents.CUSTOM_NAME); }
	/** The best plain food for this hunger, or null. */
	static ItemStack food(List<ItemStack> bag, int food, float sat, Predicate<ItemStack> keep) { ItemStack best = null; double top = -1e9; for (ItemStack s : bag) if (!s.isEmpty() && plain(s) && !keep.test(s)) { double v = worth(s, food, sat); if (v > top) { top = v; best = s; } } return best; }
	/** Now? Without wasting any of it, unless sprinting (over 6) or healing (18 and more) would otherwise stop. */
	static boolean hungry(ItemStack best, int food, float health, float max) { int n = best.get(DataComponents.FOOD).nutrition(); return food <= 7 || health < max && food < 18 || food <= 14 && 20 - food >= n; }

	static boolean saves(ItemStack s) { return s.has(DataComponents.DEATH_PROTECTION); }
	/** Good as the ordinary material or a tool: not one that somebody named, filled or put data on. */
	static boolean ordinary(ItemStack s) { return s.isDamageableItem() || ApiKit.plain(s); }
	/** Close to breaking. */
	static boolean worn(ItemStack s) { return s.isDamageableItem() && s.getMaxDamage() - s.getDamageValue() <= Upkeep.worn(s.getMaxDamage()); }
	/** Protection points of a piece for this place on the body, 0 for anything else. */
	static double guard(ItemStack s, EquipmentSlot at) { var e = s.get(DataComponents.EQUIPPABLE); if (e == null || e.slot() != at) return 0; double[] v = {0}; s.forEachModifier(at, (a, m) -> { if (a.equals(Attributes.ARMOR)) v[0] += m.amount(); else if (a.equals(Attributes.ARMOR_TOUGHNESS)) v[0] += m.amount() * .5; }); return v[0]; }

	/** What a stack is good for on a trip. */
	static Use use(ItemStack s) {
		if (s.is(ItemTags.PICKAXES)) return Use.PICKAXE;
		if (s.is(ItemTags.AXES)) return Use.AXE;
		if (s.is(ItemTags.SHOVELS)) return Use.SHOVEL;
		if (s.is(ItemTags.HOES)) return Use.HOE;
		if (s.is(ItemTags.SWORDS)) return Use.WEAPON;
		if (s.has(DataComponents.BLOCKS_ATTACKS)) return Use.SHIELD;
		if (saves(s)) return Use.TOTEM;
		if (s.has(DataComponents.EQUIPPABLE) && s.getMaxStackSize() == 1) return Use.ARMOUR; // not carpets, which a llama can wear
		if (s.isDamageableItem() || !ItemStack.isSameItemSameComponents(s, new ItemStack(s.getItem()))) return Use.SAFE;
		if (s.is(Items.BUCKET) || s.is(Items.WATER_BUCKET)) return Use.BUCKET;
		if (s.has(DataComponents.FOOD)) return Use.FOOD;
		if (Pick.PLUGS.contains(s.getItem())) return Use.PLUG;
		if (s.is(Items.CRAFTING_TABLE) || s.is(Items.FURNACE)) return Use.STATION;
		if (s.is(Items.WHEAT_SEEDS) || s.is(Items.BEETROOT_SEEDS)) return Use.SEED;
		return Use.OTHER;
	}
	/** Stays with the player: tools, armour, food, totems, buckets and anything that is not just a plain stack. Never sold, stored or thrown away by itself. */
	static boolean keeps(ItemStack s) { return switch (use(s)) { case PLUG, STATION, SEED, OTHER -> false; default -> true; }; }
	/** Joins the half stacks in the backpack. Returns how many slots that made free. */
	static int join(Printer.Job j) {
		int was = j.halves();
		if (was == 0 || !j.openBag("half stacks together")) return 0;
		try {
			var l = j.bag();
			for (int i = l.size() - 1; i > 0; i--) for (int k = 0; k < i; k++) {
				ItemStack s = l.get(i), t = l.get(k);
				if (s.isEmpty() || s.getCount() >= s.getMaxStackSize()) break;
				if (t.isEmpty() || t.getCount() >= t.getMaxStackSize() || !ItemStack.isSameItemSameComponents(s, t)) continue;
				j.bagClick(Printer.Job.place(i), 0, ContainerInput.PICKUP);
				j.bagClick(Printer.Job.place(k), 0, ContainerInput.PICKUP);
				if (!j.mc.player.inventoryMenu.getCarried().isEmpty()) j.bagClick(Printer.Job.place(i), 0, ContainerInput.PICKUP);
			}
		} finally { if (!j.dead) j.closeBag(); }
		return Math.max(0, was - j.halves());
	}
}
