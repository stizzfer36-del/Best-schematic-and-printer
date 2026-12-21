package blueprint.test;

import blueprint.mod.Speed;
import blueprint.mod.*;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Chests with material, rough ground on the way, Start pressed once. Every command goes through cmd(), so it can be shown that none came after Start. */
final class SupplyTest {
	private final ModTest t; private final ClientGameTestContext ctx; private final Printer pr = BlueprintMod.printer; int commands;
	SupplyTest(ModTest t, ClientGameTestContext ctx) { this.t = t; this.ctx = ctx; }

	void cmd(TestSingleplayerContext w, String s) { commands++; System.out.println("BPCOMMAND " + (pr.on() ? "WHILE PRINTING " : "") + s); w.getServer().runCommand(s); }
	static String xyz(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }
	static String id(Item i) { return BuiltInRegistries.ITEM.getKey(i).toString(); }

	/** A hill two high, a ditch two deep and a fence, each in the straight line between the far start and the build. x = west edge of the build. */
	BlockPos ground(TestSingleplayerContext w, int x, int y, int z) {
		cmd(w, "fill " + (x - 18) + " " + y + " " + (z - 10) + " " + (x - 18) + " " + y + " " + (z + 10) + " minecraft:oak_fence");
		cmd(w, "fill " + (x - 24) + " " + (y - 2) + " " + (z - 7) + " " + (x - 22) + " " + (y - 1) + " " + (z + 7) + " minecraft:air");
		cmd(w, "fill " + (x - 34) + " " + y + " " + (z - 14) + " " + (x - 28) + " " + y + " " + (z + 14) + " minecraft:dirt");
		cmd(w, "fill " + (x - 33) + " " + (y + 1) + " " + (z - 13) + " " + (x - 29) + " " + (y + 1) + " " + (z + 13) + " minecraft:dirt");
		return new BlockPos(x - 40, y, z);
	}
	/** kind: chest, barrel or double (the second half stands to the south). Facing east, towards the build. */
	void put(TestSingleplayerContext w, BlockPos p, String kind) {
		if (kind.equals("double")) { cmd(w, "setblock " + xyz(p) + " minecraft:chest[facing=east,type=left]"); cmd(w, "setblock " + xyz(p.south()) + " minecraft:chest[facing=east,type=right]"); }
		else cmd(w, "setblock " + xyz(p) + " minecraft:" + kind + "[facing=" + (kind.equals("barrel") ? "up" : "east") + "]");
	}
	/** Whole stacks, one after the other. Returns what did not fit. */
	Map<Item, Integer> fill(TestSingleplayerContext w, BlockPos p, String kind, Map<Item, Integer> items) {
		Map<Item, Integer> rest = new LinkedHashMap<>(items); int slots = kind.equals("double") ? 54 : 27;
		for (int s = 0; s < slots && !rest.isEmpty(); s++) {
			Item i = rest.keySet().iterator().next(); int n = Math.min(rest.get(i), new ItemStack(i).getMaxStackSize());
			cmd(w, "item replace block " + xyz(s < 27 ? p : p.south()) + " container." + s % 27 + " with " + id(i) + " " + n); if (rest.merge(i, -n, Integer::sum) <= 0) rest.remove(i);
		}
		return rest;
	}
	void tp(TestSingleplayerContext w, BlockPos p) { cmd(w, "tp @a " + (p.getX() + .5) + " " + p.getY() + " " + (p.getZ() + .5)); ctx.waitTicks(10); }
	/** Stands before the chest, looks at it and presses the button, as a player does. */
	void mark(TestSingleplayerContext w, BlockPos p) {
		tp(w, p.east(2)); ctx.runOnClient(c -> c.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(p))); ctx.waitTicks(5); int had = pr.supplies.size(); t.menu(); t.press("Mark chest"); t.closeMenu();
		if (pr.supplies.size() != had + 1) throw new AssertionError("chest not marked at " + p);
	}
	void allow(boolean fast) { ctx.runOnClient(c -> pr.pick(fast ? blueprint.mod.Feel.Profile.FAST : blueprint.mod.Feel.Profile.CALM)); t.menu(); if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) t.press("I've confirmed"); t.closeMenu(); }
	Screen screen() { return ctx.computeOnClient(c -> c.gui.screen()); }
	int count(Item i) { return ctx.computeOnClient(c -> { int n = 0; for (ItemStack s : c.player.getInventory().getNonEquipmentItems()) if (s.is(i)) n += s.getCount(); return n; }); }
	boolean cursorEmpty(TestSingleplayerContext w) { return ctx.computeOnClient(c -> c.player.containerMenu.getCarried().isEmpty()) && w.getServer().computeOnServer(s -> s.getPlayerList().getPlayers().get(0).containerMenu.getCarried().isEmpty()); }
	int held(TestSingleplayerContext w, BlockPos p) { return w.getServer().computeOnServer(s -> { int n = 0; if (w.getConnection().getServerLevel().getBlockEntity(p) instanceof net.minecraft.world.Container c) for (int i = 0; i < c.getContainerSize(); i++) n += c.getItem(i).getCount(); return n; }); }
	Map<Item, Integer> needed() { Map<Item, Integer> m = new LinkedHashMap<>(ctx.computeOnClient(c -> BlueprintMod.placement.materials(c.level))); m.remove(Items.WATER_BUCKET); return m; }
	static Map<Item, Integer> half(Map<Item, Integer> m, int which) { Map<Item, Integer> r = new LinkedHashMap<>(); int k = 0; for (var e : m.entrySet()) if (k++ % 2 == which) r.put(e.getKey(), e.getValue()); return r; }
	String told() { return pr.status + ", trips " + pr.supplyTrips + ", chests opened " + pr.chestsOpened + ", fetching " + pr.supplyTicks / 20 + " s, placed " + pr.placed + " " + pr.problems.stream().limit(6).toList(); }
	private void start() { t.menu(); t.press("Start Printer"); ctx.waitTicks(2); }
	private int wait(int ticks, java.util.function.BooleanSupplier until) { int n = 0; while (n < ticks && !until.getAsBoolean()) { ctx.waitTick(); n++; } return n; }

	// ---- one build and the awkward cases ----
	private interface Scene { void run(TestSingleplayerContext w, BlockPos o) throws Exception; }
	private void scene(String name, String file, boolean fast, Scene s) {
		String only = System.getenv("BP_ONLY"); if (only != null && !only.isBlank() && !List.of(only.split(",")).contains(name)) return; System.out.println("BPSCENE " + name);
		try (TestSingleplayerContext w = t.world()) { cmd(w, "gamerule spawn_mobs false"); t.importIt(file, false); BlockPos o = BlueprintMod.placement.origin; allow(fast); s.run(w, o); }
		catch (Throwable e) { t.check(name + "_exception", false, e); e.printStackTrace(); ctx.setScreen(() -> null); }
	}
	/** Totem, armour and food come from the marked chest. Everything is handed out before Start; only the hunger in the middle of the build is set by command. */
	void care() {
		scene("care-chest", "house.litematic", true, (w, o) -> {
			BlockPos a = o.offset(-12, 0, 1); put(w, a, "chest"); t.give(w, 0); Map<Item, Integer> m = new LinkedHashMap<>(); m.put(Items.ROTTEN_FLESH, 20); m.put(Items.BREAD, 10); m.put(Items.COOKED_BEEF, 20); m.put(Items.TOTEM_OF_UNDYING, 3); m.put(Items.LEATHER_HELMET, 1); m.put(Items.DIAMOND_HELMET, 1); fill(w, a, "chest", m);
			cmd(w, "item replace entity @a armor.head with minecraft:iron_helmet[damage=160]"); mark(w, a); tp(w, o.offset(-5, 0, 2)); t.hunger(w, 9, 0); start();
			wait(3000, () -> !pr.on() || pr.placed >= 60); t.check("chest_totem", t.player(w, p -> p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) && count(Items.TOTEM_OF_UNDYING) == 1 && pr.on(), t.player(w, p -> p.getOffhandItem().toString()) + " in hand, " + count(Items.TOTEM_OF_UNDYING) + " in the bag, " + told());
			t.check("chest_armour", t.player(w, p -> p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)) && count(Items.IRON_HELMET) == 1 && count(Items.LEATHER_HELMET) == 0, t.player(w, p -> p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).toString()) + " on, the worn one is in the bag: " + count(Items.IRON_HELMET));
			int food = t.player(w, p -> p.getFoodData().getFoodLevel()); t.check("chest_food", pr.eaten > 0 && food >= 14 && count(Items.COOKED_BEEF) > 0 && count(Items.ROTTEN_FLESH) == 0, "food 9 -> " + food + ", eaten " + pr.eaten + ", beef left in the bag " + count(Items.COOKED_BEEF));
			wait(20 * 400, () -> !pr.on()); t.check("chest_build_finished", pr.status.equals("complete"), told()); t.compare(w, "chest_care");
		});
	}
	void run() {
		scene("house", "house.litematic", true, (w, o) -> {
			BlockPos far = ground(w, o.getX(), o.getY(), o.getZ() + 3), a = o.offset(-12, 0, 1), b = o.offset(-12, 0, 5), other = o.offset(-9, 0, 8); Map<Item, Integer> all = needed(), one = half(all, 0); one.put(Items.DIRT, 32);
			put(w, a, "chest"); put(w, b, "barrel"); put(w, other, "chest"); fill(w, a, "chest", one); fill(w, b, "barrel", half(all, 1)); fill(w, other, "chest", all); int before = held(w, other);
			mark(w, a); mark(w, b); tp(w, far); int cmds = commands; double[] from = t.pose(); long t0 = Speed.now(); start(); wait(400, () -> screen() instanceof ContainerScreen); ctx.takeScreenshot("chest-open");
			t.waitPrinter(12000); t.check("house_finished", pr.status.equals("complete"), told() + ", seconds " + (Speed.now() - t0) / 1_000_000_000L + ", started " + Math.round(o.getX() - from[0]) + " blocks away");
			t.check("house_no_command_after_start", commands == cmds, commands - cmds); t.compare(w, "house"); t.check("house_other_chest_untouched", held(w, other) == before, before);
		});
		scene("calm", "tiny.nbt", false, (w, o) -> {
			BlockPos a = o.offset(-8, 0, 1); Map<Item, Integer> all = needed(); all.put(Items.DIRT, 16); put(w, a, "double"); fill(w, a, "double", all); mark(w, a); tp(w, o.offset(-30, 0, 2)); start(); t.waitPrinter(8000); t.check("calm_finished", pr.status.equals("complete"), told()); t.compare(w, "calm");
		});
		scene("roof", "house.litematic", true, (w, o) -> { // 20 of the 49 roof slabs at first; somebody puts the rest in while it builds. It runs out up on the roof
			BlockPos a = o.offset(-10, 0, 0); Map<Item, Integer> all = needed(), first = new LinkedHashMap<>(all); first.put(Items.SPRUCE_SLAB, 20); first.put(Items.DIRT, 32); put(w, a, "chest"); fill(w, a, "chest", first); mark(w, a); tp(w, o.offset(-4, 0, 0)); start();
			wait(1200, () -> count(Items.SPRUCE_SLAB) == 20 && screen() == null); int had = count(Items.SPRUCE_SLAB); fill(w, a, "chest", Map.of(Items.SPRUCE_SLAB, all.get(Items.SPRUCE_SLAB) - 20)); t.waitPrinter(16000);
			t.check("roof_fetched_from_on_top", had == 20 && pr.status.equals("complete") && pr.supplyTrips > 1, told()); t.compare(w, "roof");
		});
		scene("empty", "tiny.nbt", true, (w, o) -> {
			BlockPos a = o.offset(-7, 0, 0), b = o.offset(-12, 0, 4); Map<Item, Integer> all = needed(); all.put(Items.DIRT, 16); put(w, a, "chest"); put(w, b, "chest"); mark(w, a); mark(w, b); fill(w, b, "chest", all);
			tp(w, o.offset(-4, 0, 0)); start(); t.waitPrinter(8000); t.check("empty_chest_goes_to_the_next", pr.status.equals("complete") && pr.chestsOpened >= 2, told()); t.compare(w, "empty");
		});
		scene("nothing", "tiny.nbt", true, (w, o) -> {
			BlockPos a = o.offset(-7, 0, 0), b = o.offset(-8, 0, 4), other = o.offset(-5, 0, 6); put(w, a, "chest"); put(w, b, "barrel"); put(w, other, "chest"); fill(w, other, "chest", needed()); int before = held(w, other); mark(w, a); mark(w, b);
			tp(w, o.offset(-4, 0, 0)); start(); t.waitPrinter(4000); t.check("nothing_there_names_the_chests", pr.status.startsWith("needs more ") && pr.status.contains(": restock and press Start again") && pr.status.contains(a.toShortString()) && pr.status.contains(b.toShortString()) && !pr.status.contains(other.toShortString()), told()); t.check("unmarked_chest_untouched", held(w, other) == before, before);
		});
		scene("gone", "house.litematic", true, (w, o) -> { // little room, so it has to come back; the chest is taken away in between, then put back
			BlockPos a = o.offset(-10, 0, 0), b = o.offset(-10, 0, 5); Map<Item, Integer> all = needed(); all.put(Items.DIRT, 32); put(w, a, "chest"); fill(w, a, "chest", all); put(w, b, "chest"); mark(w, a); mark(w, b);
			for (int s = 5; s < 36; s++) cmd(w, "item replace entity @a " + (s < 9 ? "hotbar." + s : "inventory." + (s - 9)) + " with minecraft:diamond 64");
			tp(w, o.offset(-4, 0, 0)); start(); wait(4000, () -> pr.supplyTrips > 0 && pr.placed > 20); cmd(w, "setblock " + xyz(a) + " minecraft:air"); t.waitPrinter(12000);
			t.check("chest_taken_away_between_trips", pr.status.startsWith("needs more ") && pr.status.contains("The chest at " + a.toShortString() + " is gone"), told());
			cmd(w, "kill @e[type=item]"); put(w, a, "chest"); Map<Item, Integer> rest = needed(); rest.put(Items.DIRT, 32); fill(w, a, "chest", rest); start(); t.waitPrinter(16000);
			t.check("little_room_several_trips", pr.status.equals("complete") && pr.supplyTrips > 1, told()); t.check("own_things_kept", count(Items.DIAMOND) == 31 * 64, count(Items.DIAMOND)); t.compare(w, "gone");
		});
		scene("goneopen", "tiny.nbt", true, (w, o) -> {
			BlockPos a = o.offset(-7, 0, 0), b = o.offset(-12, 0, 4); Map<Item, Integer> all = needed(); all.put(Items.DIRT, 16); put(w, a, "chest"); fill(w, a, "chest", all); put(w, b, "chest"); fill(w, b, "chest", all); mark(w, a); mark(w, b);
			tp(w, o.offset(-4, 0, 0)); start(); wait(600, () -> screen() instanceof ContainerScreen); boolean was = screen() instanceof ContainerScreen; cmd(w, "setblock " + xyz(a) + " minecraft:air"); t.waitPrinter(8000);
			t.check("chest_taken_away_while_open", was && pr.status.equals("complete"), told()); t.check("goneopen_cursor_empty", cursorEmpty(w), "");
		});
		scene("full", "tiny.nbt", true, (w, o) -> {
			BlockPos a = o.offset(-7, 0, 0); Map<Item, Integer> all = needed(); put(w, a, "chest"); fill(w, a, "chest", all); int before = held(w, a); mark(w, a); for (int s = 0; s < 36; s++) cmd(w, "item replace entity @a " + (s < 9 ? "hotbar." + s : "inventory." + (s - 9)) + " with minecraft:diamond 64");
			tp(w, o.offset(-4, 0, 0)); start(); t.waitPrinter(4000); t.check("full_backpack_says_so", pr.status.startsWith("needs more ") && pr.status.contains("backpack is full"), told()); t.check("full_backpack_nothing_moved", count(Items.DIAMOND) == 36 * 64 && held(w, a) == before, count(Items.DIAMOND) + ", chest " + held(w, a));
		});
		scene("hungry", "tiny.nbt", true, (w, o) -> { // has all blocks, lacks only food; the chest has bread
			BlockPos a = o.offset(-7, 0, 0); put(w, a, "chest"); fill(w, a, "chest", Map.of(Items.BREAD, 16)); mark(w, a); tp(w, o.offset(-4, 0, 0)); needed().forEach((i, n) -> cmd(w, "give @a " + id(i) + " " + n)); cmd(w, "give @a minecraft:dirt 16");
			cmd(w, "effect give @a minecraft:hunger 60 250"); wait(1200, () -> ctx.computeOnClient(c -> c.player.getFoodData().getFoodLevel()) <= 8); cmd(w, "effect clear @a"); int before = ctx.computeOnClient(c -> c.player.getFoodData().getFoodLevel()); start(); t.waitPrinter(8000); int after = ctx.computeOnClient(c -> c.player.getFoodData().getFoodLevel());
			t.check("hungry_fetches_food", pr.status.equals("complete") && before <= 8 && after > before && pr.chestsOpened == 1, "food " + before + " to " + after + ", " + told()); t.compare(w, "hungry");
		});
		scene("noway", "tiny.nbt", true, (w, o) -> {
			BlockPos c = o.offset(-30, 0, 0); cmd(w, "fill " + xyz(c.offset(-2, 0, -2)) + " " + xyz(c.offset(2, 0, 2)) + " minecraft:oak_fence outline"); tp(w, c); start(); t.waitPrinter(1000); t.check("no_way_says_so", pr.status.startsWith("no way to walk to the build"), told());
		});
	}

	// ---- permission, with a chest open ----
	void gates() {
		try (TestSingleplayerContext w = t.world()) {
			cmd(w, "gamerule spawn_mobs false"); t.importIt("tiny.nbt", false); BlockPos o = BlueprintMod.placement.origin, a = o.offset(-7, 0, 0), other = o.offset(-7, 0, 5); Map<Item, Integer> all = needed(); all.put(Items.DIRT, 16); put(w, a, "chest"); put(w, other, "chest"); fill(w, other, "chest", all); int before = held(w, other); mark(w, a); allow(false); tp(w, o.offset(-4, 0, 0));
			Map<String, Runnable> acts = new LinkedHashMap<>(); var in = ctx.getInput();
			acts.put("stop_key", () -> in.pressKey(BlueprintMod.stopKey)); acts.put("inventory_key", () -> in.pressKey(op -> op.keyInventory)); acts.put("escape", () -> in.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE)); acts.put("menu_key", () -> in.pressKey(BlueprintMod.menuKey));
			acts.put("mouse_click", () -> in.pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT)); acts.put("focus_loss", () -> t.focus(false)); acts.put("permission_removed", () -> ctx.runOnClient(c -> BlueprintMod.permission.set(false))); acts.put("other_chest_opens", () -> openFor(w, other));
			acts.forEach((name, act) -> { try { // one that breaks off does not take the others with it
				cmd(w, "clear @a"); cmd(w, "data modify block " + xyz(a) + " Items set value []"); fill(w, a, "chest", all); ctx.waitTicks(5); start(); wait(600, () -> screen() instanceof ContainerScreen); wait(100, () -> held(w, a) < 23); int had = held(w, a); boolean was = pr.on() && screen() instanceof ContainerScreen && had < 23 && had > 0; // in the middle of taking
				act.run(); ctx.waitTicks(3);
				if (name.equals("focus_loss")) { // another window in front: it goes on, that is meant so
					boolean on = pr.on() || pr.status.equals("complete"); t.check("chest_open_focus_loss_goes_on", was && on, pr.status + ", screen " + screen() + ", chest held " + had); t.focus(true); int placed = pr.placed; wait(400, () -> pr.placed > placed || !pr.on()); t.check("chest_open_focus_loss_builds_on", pr.status.equals("complete") || pr.on() && pr.placed > placed, told());
					ctx.runOnClient(c -> { if (pr.on()) pr.stop("next check"); if (c.gui.screen() instanceof ContainerScreen) c.player.closeContainer(); }); ctx.setScreen(() -> null); var built = Set.copyOf(BlueprintMod.placement.visible.keySet()); w.getServer().runOnServer(x -> built.forEach(p -> w.getConnection().getServerLevel().setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16))); tp(w, o.offset(-4, 0, 0)); return;
				}
				Screen s = screen(); boolean shut = name.equals("other_chest_opens") ? s instanceof ContainerScreen : s == null; boolean still = name.equals("other_chest_opens") || t.idle();
				t.check("chest_open_" + name + "_stops", was && !pr.on() && shut && still && cursorEmpty(w), pr.status + ", screen " + s + ", chest held " + had); int later = held(w, a); ctx.waitTicks(20); t.check("chest_open_" + name + "_nothing_moves_after", held(w, a) == later && !pr.on(), later);
				t.focus(true); ctx.waitTicks(3); ctx.runOnClient(c -> { if (c.gui.screen() instanceof ContainerScreen) c.player.closeContainer(); }); ctx.setScreen(() -> null); ctx.waitTicks(3); if (name.equals("permission_removed")) allow(false);
			} catch (Throwable e) { t.check("chest_open_" + name + "_broke_off", false, e); e.printStackTrace(); ctx.runOnClient(c -> { if (pr.on()) pr.stop("next check"); }); t.focus(true); ctx.setScreen(() -> null); ctx.waitTicks(3); if (!ctx.computeOnClient(c -> BlueprintMod.permission.allowed())) allow(false); } });
			cmd(w, "clear @a"); tp(w, o.offset(-3, 0, 11)); start(); /* close enough to the other chest that the server keeps it open, 11 blocks from the marked one */ wait(600, () -> pr.supplyTrips > 0); ctx.waitTicks(4); boolean was = pr.on() && pr.chestsOpened == 0 && screen() == null; openFor(w, other); ctx.waitTicks(3); t.check("other_chest_on_the_way_stops", was && !pr.on() && pr.status.contains("a menu opened"), pr.status + ", was walking " + was); ctx.runOnClient(c -> { if (c.gui.screen() instanceof ContainerScreen) c.player.closeContainer(); }); ctx.waitTicks(3);
			cmd(w, "data modify block " + xyz(a) + " Items set value []"); fill(w, a, "chest", all); start(); t.waitPrinter(8000); t.check("after_all_that_it_still_builds", pr.status.equals("complete") && pr.chestsOpened > 0 && pr.problems.isEmpty(), told()); t.check("gates_unmarked_chest_untouched", held(w, other) == before, before);
		}
	}
	/** The server opens another chest for the player: any screen the Printer did not ask for. */
	private void openFor(TestSingleplayerContext w, BlockPos p) { w.getServer().runOnServer(s -> { Player q = s.getPlayerList().getPlayers().get(0); q.openMenu((net.minecraft.world.MenuProvider) w.getConnection().getServerLevel().getBlockEntity(p)); }); }

	/** The farm bay: everything in two double chests and a barrel, the character far away. Called before Start is pressed. */
	void part(TestSingleplayerContext w, BlockPos west, int z) {
		int x = west.getX(), y = west.getY(); BlockPos far = ground(w, x, y, z), a = new BlockPos(x - 13, y, z - 4), b = new BlockPos(x - 13, y, z), c = new BlockPos(x - 13, y, z + 4);
		put(w, a, "double"); put(w, b, "double"); put(w, c, "barrel"); Map<Item, Integer> rest = fill(w, b, "double", fill(w, a, "double", needed())); rest.put(Items.DIRT, 64); rest.put(Items.BUCKET, 20); rest.put(Items.BREAD, 32); rest = fill(w, c, "barrel", rest); t.check("all_material_in_chests", rest.isEmpty(), rest);
		mark(w, a); mark(w, b); mark(w, c); cmd(w, "clear @a"); String own = System.getenv("BP_OWN"); for (int s = 0; s < (own == null ? 0 : Integer.parseInt(own)); s++) cmd(w, "item replace entity @a inventory." + s + " with minecraft:diamond 64"); tp(w, far); // BP_OWN slots hold the player's own things System.out.println("BPSUPPLY start " + far.toShortString() + ", build from x " + x + ", commands so far " + commands);
	}
}
