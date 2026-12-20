package blueprint.mod;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;

/**
 * A whole build with the Printer's own keys and mouse, without a client window or a server: a stand-in for what the game does with the keys.
 * Right-click: the item's own use code on the client level, crouched or not. Left-click: the block's own dig speed. Inventory: number-key swaps and clicks.
 * Not here: a server (every click is answered in the next tick), water and lava that flow, redstone that ticks, falling sand, mobs, hunger.
 * So it shows the order of work, the climbing and digging, and the time those take; the real client has the last word.
 * usage: logs/offline.sh Site <fixture> [dirt] [out folder] [seed]
 */
final class Site {
	static Rig r; static int tick; static Path out;
	/** The game's own pieces that need a server get a stand-in: container clicks and closing the inventory. */
	static final class Mode extends MultiPlayerGameMode {
		Mode() { super(null, null); }
		@Override public void handleContainerInput(int id, int slot, int button, ContainerInput how, net.minecraft.world.entity.player.Player p) {
			var inv = p.getInventory(); var menu = p.inventoryMenu; int i = slot >= 36 && slot <= 44 ? slot - 36 : slot >= 9 && slot <= 35 ? slot : slot >= 5 && slot <= 8 ? -1 : -2; if (i == -2) return;
			if (i == -1) { var at = new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET}[slot - 5]; ItemStack c = menu.getCarried(); menu.setCarried(p.getItemBySlot(at)); p.setItemSlot(at, c); return; }
			switch (how) {
				case SWAP -> { if (button == 40) { ItemStack o = p.getOffhandItem(); p.setItemInHand(InteractionHand.OFF_HAND, inv.getItem(i)); inv.setItem(i, o); } else { ItemStack a = inv.getItem(i); inv.setItem(i, inv.getItem(button)); inv.setItem(button, a); } }
				case PICKUP -> { ItemStack c = menu.getCarried(), s = inv.getItem(i); if (c.isEmpty()) { menu.setCarried(s); inv.setItem(i, ItemStack.EMPTY); } else if (s.isEmpty()) { inv.setItem(i, c); menu.setCarried(ItemStack.EMPTY); } else if (ItemStack.isSameItemSameComponents(c, s)) { int n = Math.min(c.getCount(), s.getMaxStackSize() - s.getCount()); s.grow(n); c.shrink(n); } else { inv.setItem(i, c); menu.setCarried(s); } }
				case THROW -> inv.setItem(i, ItemStack.EMPTY);
				default -> throw new IllegalStateException("container input " + how);
			}
		}
	}
	static final class Me extends LocalPlayer {
		Me(Minecraft mc, ClientLevel l, ClientPacketListener c) { super(mc, l, c, new net.minecraft.stats.StatsCounter(), new net.minecraft.client.ClientRecipeBook(), Input.EMPTY, false, null, null); }
		@Override public void closeContainer() { screen(null); inventoryMenu.setCarried(ItemStack.EMPTY); }
	}
	static final class Models extends net.minecraft.client.renderer.item.ItemModelResolver { Models() { super(null); } @Override public boolean shouldPlaySwapAnimation(ItemStack s) { return false; } }
	static void screen(Object s) { try { Field f = net.minecraft.client.gui.Gui.class.getDeclaredField("screen"); f.setAccessible(true); f.set(r.mc.gui, s); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); } }
	static int useDelay, digDelay; static float progress; static BlockPos digging; static final List<String> wrong = new ArrayList<>();

	/** What the game does with the keys in one tick, in its own order: number keys, inventory key, attack, use, and a held use every four ticks. */
	static void keys() {
		var mc = r.mc; var o = mc.options; var p = mc.player; pick();
		for (int i = 0; i < 9; i++) while (o.keyHotbarSlots[i].consumeClick()) p.getInventory().setSelectedSlot(i);
		while (o.keyInventory.consumeClick()) { if (mc.gui.screen() == null) screen(Rig.bare(net.minecraft.client.gui.screens.inventory.InventoryScreen.class)); else p.closeContainer(); }
		if (mc.gui.screen() != null) { o.keyAttack.consumeClick(); o.keyUse.consumeClick(); return; }
		boolean clicked = false; while (o.keyUse.consumeClick()) { use(); clicked = true; }
		if (!clicked && o.keyUse.isDown() && useDelay == 0) use();
		while (o.keyAttack.consumeClick()) { progress = 0; digging = null; }
		if (digDelay > 0) digDelay--; else if (o.keyAttack.isDown() && mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK) {
			BlockPos b = h.getBlockPos(); if (!b.equals(digging)) { digging = b; progress = 0; } BlockState s = r.level.getBlockState(b);
			progress += p.isCreative() ? 1 : s.getDestroyProgress(p, r.level, b);
			if (progress >= 1) { r.level.setBlock(b, s.getFluidState().createLegacyBlock(), 11); progress = 0; digging = null; digDelay = 5; if (!s.is(Blocks.DIRT) && !s.is(Blocks.GRASS_BLOCK)) wrong.add("dug " + s + " at " + b.toShortString()); else p.getInventory().add(new ItemStack(Items.DIRT)); }
		} else { progress = 0; digging = null; }
		if (useDelay > 0) useDelay--;
	}
	static void pick() { r.mc.hitResult = r.mc.player.raycastHitResult(1, r.mc.player); }
	static void use() {
		var p = r.mc.player; useDelay = 4; if (!(r.mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK) return; ItemStack s = p.getMainHandItem(); BlockState at = r.level.getBlockState(h.getBlockPos());
		if (!p.isSecondaryUseActive() && !(at.getBlock() instanceof SignBlock)) { // standing: the block's own answer to a click comes first, as in the game
			if (at.getBlock() instanceof NoteBlock) { r.level.setBlock(h.getBlockPos(), at.cycle(NoteBlock.NOTE), 3); return; } // its own code tunes on the server only
			if (at.getBlock() instanceof ChestBlock || at.getBlock() instanceof BarrelBlock || at.getBlock() instanceof BaseEntityBlock && at.getMenuProvider(r.level, h.getBlockPos()) != null) { wrong.add("opened " + at + " at " + h.getBlockPos().toShortString()); return; }
			if (at.useItemOn(s, r.level, p, InteractionHand.MAIN_HAND, h).consumesAction() || at.useWithoutItem(r.level, p, h).consumesAction()) return;
		}
		if (s.getItem() instanceof BucketItem b) { // the game's bucket code works on the server only: the same result by hand
			BlockPos q = at.hasProperty(BlockStateProperties.WATERLOGGED) && b == Items.WATER_BUCKET ? h.getBlockPos() : h.getBlockPos().relative(h.getDirection()); BlockState there = r.level.getBlockState(q);
			if (b == Items.WATER_BUCKET && there.hasProperty(BlockStateProperties.WATERLOGGED)) r.level.setBlock(q, there.setValue(BlockStateProperties.WATERLOGGED, true), 11); else if (there.canBeReplaced()) r.level.setBlock(q, (b == Items.LAVA_BUCKET ? Blocks.LAVA : Blocks.WATER).defaultBlockState(), 11); else return;
			if (!p.isCreative()) p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET)); return;
		}
		if (s.isEmpty()) return; s.useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, h));
	}

	public static void main(String[] a) throws Exception {
		String file = a.length > 0 ? a[0] : "regear.litematic"; int dirt = a.length > 1 ? Integer.parseInt(a[1]) : 64; out = Path.of(a.length > 2 ? a[2] : "java-mod/build/site/" + file.replaceAll("\\W.*", "")); long seed = a.length > 3 ? Long.parseLong(a[3]) : 7;
		Rig.boot(); r = new Rig(); var mc = r.mc; Field cf = LocalPlayer.class.getDeclaredField("connection"); cf.setAccessible(true); ClientPacketListener con = (ClientPacketListener) cf.get(mc.player);
		mc.player = new Me(mc, r.level, con); mc.player.input = new KeyboardInput(mc.options); mc.player.setId(1); { Field g = net.minecraft.client.renderer.GameRenderer.class.getDeclaredField("mainCamera"); g.setAccessible(true); Rig.put(g.get(mc.gameRenderer), net.minecraft.client.Camera.class, "entity", mc.player); } mc.gameMode = Rig.bare(Mode.class); Rig.put(mc, Minecraft.class, "itemModelResolver", Rig.bare(Models.class));
		Files.createDirectories(out); for (String f : List.of("placements.jsonl", "decisions.jsonl")) Files.deleteIfExists(out.resolve(f)); Path tmp = Files.createTempDirectory("site");
		BlueprintMod.dir = tmp; Permission perm = new Permission(tmp.resolve("p.json")); perm.arrive(new Permission.Place("rig", true)); perm.set(true); BlueprintMod.permission = perm; BlueprintMod.care = new Care(tmp.resolve("care.json"));
		Printer pr = new Printer(perm, out.resolve("placements.jsonl")); BlueprintMod.printer = pr; pr.seed = seed; pr.slice = Long.MAX_VALUE / 4; pr.pick(Feel.Profile.FAST); Printer.byTick = true; Printer.clock = () -> tick * 50L;
		for (String s : Courses.CLEAR) r.cmd(s); r.level.fill(-70, -61, -70, 70, -61, 70, Blocks.GRASS_BLOCK.defaultBlockState()); r.level.fill(-70, -64, -70, 70, -62, 70, Blocks.DIRT.defaultBlockState());
		r.keys(0); r.place(.5, -60, .5); mc.player.setYRot(0); mc.player.setXRot(10); for (int i = 0; i < 5; i++) r.tick();
		Placement pl = new Placement(Formats.read(Path.of("fixtures", file)), Path.of("fixtures", file), mc.player.blockPosition().relative(mc.player.getDirection(), 3)); BlueprintMod.placement = pl;
		var inv = mc.player.getInventory(); inv.add(new ItemStack(Items.DIRT, dirt)); pl.materials(r.level).forEach((i, n) -> { for (int k = n; k > 0; ) { int m = Math.min(k, new ItemStack(i).getMaxStackSize()); inv.add(new ItemStack(i, m)); k -= m; } });
		if (!pr.start(pl)) throw new IllegalStateException("did not start: " + pr.status); long wall = System.nanoTime();
		while (pr.on() && tick < 20 * 60 * 20) { Heard.answered(); pr.tick(mc, true); keys(); r.tick(); pick(); pr.tick(mc, false); Heard.sent(mc); Heard.frame(); if (tick % 20 == 0) Heard.time(); tick++; }
		if (pr.on()) pr.stop("took too long");
		int right = 0, missing = 0, extra = 0; for (var e : pl.visible.entrySet()) { BlockState b = Placement.buildable(e.getValue()); if (b == null) continue; if (Placement.done(r.level.getBlockState(e.getKey()), b)) right++; else missing++; }
		for (BlockPos p : BlockPos.betweenClosed(-20, -60, -20, 40, -40, 40)) { BlockState s = r.level.getBlockState(p); if (!s.isAir() && !pl.visible.containsKey(p) && !(s.getBlock() instanceof LiquidBlock)) extra++; }
		System.out.printf(Locale.ROOT, "SITE %s: %s, %.1f game s (%d ms wall), right %d, missing %d, extra blocks %d, temporary left %d, helpers %d, clicks %d, odd %s, problems %s%n", file, pr.status, tick / 20.0, (System.nanoTime() - wall) / 1_000_000, right, missing, extra, pr.temporary.size(), pr.helpers, pr.clicks, wrong.stream().limit(6).toList(), pr.problems.stream().limit(8).toList());
		System.exit(0);
	}
}
