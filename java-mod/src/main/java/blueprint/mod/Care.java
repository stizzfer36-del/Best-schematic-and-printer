package blueprint.mod;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
	/** Fight, hold, heal or run when a mob attacks; never against players. Off until the player switches it on. Only in the player's own place, see OwnPlace. */
	public boolean fight() { return fight; } public void fight(boolean on) { fight = on; save(); }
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
	/** Close to breaking. */
	static boolean worn(ItemStack s) { return s.isDamageableItem() && s.getMaxDamage() - s.getDamageValue() <= Math.max(8, s.getMaxDamage() / 20); }
	/** Protection points of a piece for this place on the body, 0 for anything else. */
	static double guard(ItemStack s, EquipmentSlot at) { var e = s.get(DataComponents.EQUIPPABLE); if (e == null || e.slot() != at) return 0; double[] v = {0}; s.forEachModifier(at, (a, m) -> { if (a.equals(Attributes.ARMOR)) v[0] += m.amount(); else if (a.equals(Attributes.ARMOR_TOUGHNESS)) v[0] += m.amount() * .5; }); return v[0]; }
}
