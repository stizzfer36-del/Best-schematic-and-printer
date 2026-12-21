package blueprint.mod;

import blueprint.mod.api.PluginValues.*;
import blueprint.mod.api.WorkflowActions.Position;
import blueprint.mod.core.run.Events;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Between the plain words and numbers of the plugin API and the game's own things, and the limits on every number that comes in. */
final class ApiKit {
	private ApiKit() { }
	static int in(int v, int lo, int hi, String what) {
		if (v < lo || v > hi) throw new IllegalArgumentException(what + " must be " + lo + " to " + hi + ", not " + v);
		return v;
	}
	static double in(double v, double lo, double hi, String what) {
		if (!(v >= lo && v <= hi)) throw new IllegalArgumentException(what + " must be " + lo + " to " + hi + ", not " + v);
		return v;
	}
	static <T extends Collection<?>> T most(T l, int most, String what) {
		if (l == null) throw new IllegalArgumentException(what + " is missing");
		in(l.size(), 0, most, "the number of " + what);
		return l;
	}

	// ---- places ----
	static BlockPos at(Position p) {
		if (p == null) throw new IllegalArgumentException("a position is missing");
		in(p.x(), -30_000_000, 30_000_000, "x");
		in(p.y(), -2048, 2048, "y");
		in(p.z(), -30_000_000, 30_000_000, "z");
		return new BlockPos(p.x(), p.y(), p.z());
	}
	static List<BlockPos> at(Collection<Position> l, int most) {
		List<BlockPos> out = new ArrayList<>();
		for (Position p : most(l, most, "positions")) out.add(at(p));
		return out;
	}
	static Position pos(BlockPos p) { return p == null ? null : new Position(p.getX(), p.getY(), p.getZ()); }
	static List<Position> pos(Collection<BlockPos> l) { return l.stream().map(ApiKit::pos).toList(); }
	static Point point(Vec3 v) { return new Point(v.x, v.y, v.z); }
	static Direction side(String name) {
		for (Direction d : Direction.values()) if (d.name().equalsIgnoreCase(name)) return d;
		throw new IllegalArgumentException("a side is up, down, north, south, west or east, not " + name);
	}
	static String side(Direction d) { return d.name().toLowerCase(Locale.ROOT); }

	// ---- names ----
	private static Identifier key(String id) {
		String s = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
		Identifier k = s.isEmpty() ? null : Identifier.tryParse(s.contains(":") ? s : "minecraft:" + s);
		if (k == null) throw new IllegalArgumentException("not an id: " + id);
		return k;
	}
	static Item item(String id) {
		Identifier k = key(id);
		Item i = BuiltInRegistries.ITEM.containsKey(k) ? BuiltInRegistries.ITEM.getValue(k) : Items.AIR;
		if (i == Items.AIR) throw new IllegalArgumentException("unknown item: " + id);
		return i;
	}
	static Block block(String id) {
		Identifier k = key(id);
		if (!BuiltInRegistries.BLOCK.containsKey(k)) throw new IllegalArgumentException("unknown block: " + id);
		return BuiltInRegistries.BLOCK.getValue(k);
	}
	static Set<Block> blocks(Set<String> ids) {
		Set<Block> out = new HashSet<>();
		if (ids != null) for (String s : most(ids, 256, "ids")) out.add(block(s));
		return out;
	}
	static String id(Item i) { return BlueprintAccounting.id(i); }
	static String id(Block b) { return BuiltInRegistries.BLOCK.getKey(b).toString(); }
	/** The game writes a state as Block{minecraft:oak_log}[axis=y]. */
	private static String settings(BlockState s) {
		String t = s.toString();
		int i = t.indexOf('[');
		return i < 0 ? "" : t.substring(i);
	}
	static String state(BlockState s) { return id(s.getBlock()) + settings(s); }
	/** Reads what state() wrote; what is left out has its usual value. */
	static BlockState state(String text) {
		if (text == null || text.isBlank()) throw new IllegalArgumentException("a block state is missing");
		String t = text.trim().toLowerCase(Locale.ROOT);
		int i = t.indexOf('[');
		if (i >= 0 && !t.endsWith("]")) throw new IllegalArgumentException("not a block state: " + text);
		String set = i < 0 ? "" : t.substring(i + 1, t.length() - 1).trim();
		Block b = block(i < 0 ? t : t.substring(0, i));
		if (set.isEmpty()) return b.defaultBlockState();
		for (String pair : set.split(",")) if (pair.split("=", -1).length != 2) throw new IllegalArgumentException("not a block state: " + text);
		return Demonstration.state("{" + id(b) + "}[" + set + "]");
	}

	// ---- copies of what is there ----
	static BlockView view(BlockPos p, BlockState s, Level l) {
		Map<String, String> m = new LinkedHashMap<>();
		String set = settings(s);
		if (set.length() > 2) for (String pair : set.substring(1, set.length() - 1).split(",")) {
			String[] kv = pair.split("=", 2);
			if (kv.length == 2) m.put(kv[0].trim(), kv[1].trim());
		}
		return new BlockView(pos(p), id(s.getBlock()), state(s), m, s.isAir(), !s.getCollisionShape(l, p).isEmpty(), !s.getFluidState().isEmpty());
	}
	/** Null for an empty stack. */
	static ItemView view(int slot, ItemStack s) {
		if (s == null || s.isEmpty()) return null;
		Map<String, Integer> with = new TreeMap<>();
		for (var e : s.getEnchantments().entrySet()) with.put(e.getKey().getRegisteredName(), e.getIntValue());
		boolean wears = s.isDamageableItem();
		return new ItemView(slot, id(s.getItem()), s.getHoverName().getString(), s.getCount(), s.getMaxStackSize(), wears ? s.getMaxDamage() - s.getDamageValue() : -1, wears ? s.getMaxDamage() : -1,
			with, plain(s), s.has(DataComponents.FOOD), BlueprintMod.care.isJunk(s));
	}
	static boolean plain(ItemStack s) { return ItemStack.isSameItemSameComponents(s, new ItemStack(s.getItem())); }
	static EntityView view(net.minecraft.client.player.LocalPlayer me, Entity e, String kind) {
		ItemStack s = e instanceof ItemEntity i ? i.getItem() : ItemStack.EMPTY;
		return new EntityView(e.getId(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), e.getName().getString(), kind, point(e.position()), e.distanceTo(me),
			e instanceof LivingEntity a ? a.getHealth() : 0, s.isEmpty() ? "" : id(s.getItem()), s.isEmpty() ? 0 : s.getCount());
	}
	static String kind(net.minecraft.client.player.LocalPlayer me, Entity e) {
		if (e instanceof ItemEntity) return "drop";
		if (e instanceof Player) return "player";
		if (e instanceof Animal a && Survival.safeFoodAnimal(a)) return "food";
		if (!(e instanceof LivingEntity l)) return "other";
		return switch (Combat.side(me, l, false)) { case FOE -> "hostile"; case CALM -> "calm"; default -> "other"; };
	}
	static MotionView view(Model.State s) { return new MotionView(new Point(s.x(), s.y(), s.z()), new Point(s.vx(), s.vy(), s.vz()), s.ground(), s.water(), s.climb(), s.bumped()); }
	static EventView view(Events.Event e) { return new EventView(e.type().name(), e.tick(), e.what(), e.where(), e.n()); }
	static Set<Events.Type> types(Set<String> names) {
		if (names == null || names.isEmpty()) throw new IllegalArgumentException("name at least one type of event");
		EnumSet<Events.Type> out = EnumSet.noneOf(Events.Type.class);
		for (String n : names) out.add(Events.Type.valueOf(n.trim().toUpperCase(Locale.ROOT)));
		return out;
	}
	static Result ok(int n, String why) { return new Result(true, n, why == null ? "" : why); }
	static Result no(String why) { return new Result(false, 0, why == null || why.isEmpty() ? "it did not work" : why); }
}
