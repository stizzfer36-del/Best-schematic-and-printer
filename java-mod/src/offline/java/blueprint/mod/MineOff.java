package blueprint.mod;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.*;

/**
 * The miner in the game's own level and body, without a client. Breaking takes the ticks of the game's formula, what breaks goes straight into the bag, gravel falls, lava and water spread by simple rules, light by distance.
 * For finding mistakes quickly. What a server, drops, mobs and screens do is only shown by the real client.
 */
final class MineOff {
	static class Plain extends net.minecraft.client.renderer.item.ItemModelResolver { Plain() { super(null); } @Override public boolean shouldPlaySwapAnimation(ItemStack s) { return false; } }
	static final class Cave extends Rig.World {
		Map<Long, Integer> light = new HashMap<>(); boolean stale = true; final Set<BlockPos> lamps = new HashSet<>(), wet = new HashSet<>(), low = new HashSet<>(); int top = -29;
		Cave(net.minecraft.client.multiplayer.ClientPacketListener c, Holder<net.minecraft.world.level.dimension.DimensionType> d) { super(c, d); }
		@Override public int getBrightness(LightLayer l, BlockPos p) { if (l == LightLayer.SKY) return p.getY() >= top ? 15 : 0; if (stale) spread(); return light.getOrDefault(p.asLong(), 0); }
		private void spread() { stale = false; light = new HashMap<>(); ArrayDeque<BlockPos> q = new ArrayDeque<>(); for (BlockPos p : lamps) { light.put(p.asLong(), getBlockState(p).getLightEmission()); q.add(p); } for (BlockPos p : low) { BlockPos u = p; while (u.getY() < top && getBlockState(u).isAir()) u = u.above(); if (u.getY() >= top) { light.put(p.asLong(), 15); q.add(p); } } while (!q.isEmpty()) { BlockPos p = q.poll(); int v = light.get(p.asLong()) - 1; if (v <= 0) continue; for (Direction d : Direction.values()) { BlockPos n = p.relative(d); if (light.getOrDefault(n.asLong(), 0) >= v || getBlockState(n).isSolidRender()) continue; light.put(n.asLong(), v); q.add(n); } } }
		@Override void put(BlockPos p0, BlockState s) { BlockPos p = p0.immutable(); super.put(p, s); stale = true; if (s.getLightEmission() > 0) lamps.add(p); else lamps.remove(p); if (s.isAir() && p.getY() < top) low.add(p); else low.remove(p); if (s.getBlock() instanceof LiquidBlock) wet.add(p); else wet.remove(p); }
		/** One step of lava or water: down first, then sideways on firm ground; what has lost its source dries up. */
		void flow(Block b, int less) {
			Map<BlockPos, BlockState> next = new HashMap<>(); Set<BlockPos> look = new HashSet<>(); for (BlockPos p : wet) if (getBlockState(p).is(b)) { look.add(p); for (Direction d : Direction.values()) if (d != Direction.UP) look.add(p.relative(d)); }
			for (BlockPos p : look) { BlockState s = getBlockState(p); boolean mine = s.is(b); if (!mine && !s.isAir() || mine && s.getFluidState().isSource()) continue; int v = 0; if (getBlockState(p.above()).is(b)) v = 8; else for (Direction d : Direction.Plane.HORIZONTAL) { BlockPos n = p.relative(d); BlockState t = getBlockState(n); if (t.is(b) && (t.getFluidState().isSource() || !getBlockState(n.below()).isAir() && !getBlockState(n.below()).is(b))) v = Math.max(v, t.getFluidState().getAmount() - less); } BlockState w = v <= 0 ? Blocks.AIR.defaultBlockState() : b.defaultBlockState().setValue(LiquidBlock.LEVEL, 8 - Math.min(v, 7)); if (w != s) next.put(p, w); }
			next.forEach(this::put);
		}
	}
	static Rig r; static Cave cave; static Printer pr; static float burnt; static double lowest; static String trace = "";
	static void cmd(String... l) throws Exception { for (String c : l) r.cmd(c); }
	static void give(Item it, int n) { r.mc.player.getInventory().add(new ItemStack(it, n)); }
	private static BlockPos at; private static double done; private static int wait;
	/** What the game does with the keys in one tick. */
	static void hands(long t) {
		var p = r.mc.player; var inv = p.getInventory(); for (int i = 0; i < 9; i++) while (r.mc.options.keyHotbarSlots[i].consumeClick()) inv.setSelectedSlot(i); r.mc.hitResult = p.pick(4.5, 1, false); BlockHitResult h = r.mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
		while (r.mc.options.keyUse.consumeClick()) { ItemStack hand = p.getMainHandItem(); if (h == null || !(hand.getItem() instanceof BlockItem)) continue; BlockPos c = cave.getBlockState(h.getBlockPos()).canBeReplaced() ? h.getBlockPos() : h.getBlockPos().relative(h.getDirection()); BlockState w = Planner.predict(cave, p, hand, h, p.getYRot(), p.getXRot(), c); if (w == null || !cave.getBlockState(c).canBeReplaced()) continue; cave.put(c, w); hand.shrink(1); }
		if (r.mc.options.keyAttack.isDown() && h != null) { BlockPos q = h.getBlockPos(); if (wait > 0) { wait--; return; } if (!q.equals(at)) { at = q; done = 0; } BlockState s = cave.getBlockState(q); done += s.getDestroyProgress(p, cave, q); if (done >= 1) { cave.put(q, Blocks.AIR.defaultBlockState()); at = null; wait = 5; Ore o = Ore.of(s); Item it = o != null ? o.drop : s.is(Blocks.STONE) ? Items.COBBLESTONE : s.is(Blocks.DEEPSLATE) ? Items.COBBLED_DEEPSLATE : s.getBlock().asItem(); if (p.hasCorrectToolForDrops(s) && it != Items.AIR) give(it, 1); if (p.getMainHandItem().isDamageableItem()) p.getMainHandItem().setDamageValue(p.getMainHandItem().getDamageValue() + 1); } } else { at = null; done = 0; }
	}
	static String mine(MinePlan plan, Ore ore, int amount, int most, Runnable each) {
		Miner.plan0 = plan; Miner.target = ore; Miner.amount = amount; Miner.others = Miner.back = true; burnt = 0; lowest = 999; Sight.forget(); for (int i = 0; i < 10; i++) r.tick(); if (!pr.mine()) return "did not start: " + pr.status; int n = 0; String was = "";
		for (; n < most && pr.on(); n++) {
			pr.tick(r.mc, true); hands(n); r.tick(); Vec3 v = r.mc.player.position(); lowest = Math.min(lowest, v.y); for (BlockPos p : BlockPos.betweenClosed(r.mc.player.getBoundingBox())) if (cave.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA)) burnt++;
			if (n % 5 == 0) { cave.flow(Blocks.WATER, 1); for (BlockPos p : BlockPos.betweenClosed(r.mc.player.blockPosition().offset(-6, -6, -6), r.mc.player.blockPosition().offset(6, 8, 6))) { BlockState s = cave.getBlockState(p); if (s.getBlock() instanceof FallingBlock && cave.getBlockState(p.below()).canBeReplaced()) { BlockPos q = p.immutable(); cave.put(q, Blocks.AIR.defaultBlockState()); cave.put(q.below(), s); } } } if (n % 30 == 0) cave.flow(Blocks.LAVA, 2);
			pr.tick(r.mc, false); r.mc.hitResult = r.mc.player.pick(4.5, 1, false); each.run(); String d = pr.doing; if (!d.equals(was) && trace.length() > 0) { System.out.println("  +" + n + " " + r.mc.player.blockPosition().toShortString() + " " + d); } was = d;
		}
		String end = pr.status; if (pr.on()) pr.stop("timeout"); Miner m = Miner.last; return (n >= most ? "TIMEOUT doing " + was + " " : "") + end + " | " + n + " ticks, dug " + m.pick.broken + ", torches " + m.pick.torches + ", plugs " + m.pick.plugs + ", leaks " + m.leaks + ", rows " + m.rows + ", length " + m.length + ", lowest " + String.format("%.0f", lowest) + ", ticks in lava " + (int) burnt + ", why " + m.pick.why + ", " + m.log;
	}
	static void scene(String... more) throws Exception {
		cave.lamps.clear(); cave.wet.clear(); cave.low.clear(); r.level.fill(-60, -64, -60, 60, -64, 60, Blocks.BEDROCK.defaultBlockState()); r.level.fill(-60, -63, -60, 60, -30, 60, Blocks.DEEPSLATE.defaultBlockState()); r.level.fill(-60, -29, -60, 60, -10, 60, Blocks.AIR.defaultBlockState()); cmd("fill 0 -56 0 0 -55 0 air"); cmd(more);
		r.keys(0); r.mc.player.getInventory().clearContent(); give(Items.IRON_PICKAXE, 1); give(Items.TORCH, 64); give(Items.COBBLESTONE, 32); give(Items.BREAD, 16); r.mc.player.getInventory().setSelectedSlot(0); r.place(.5, -56, .5); r.mc.player.setYRot(0); r.mc.player.setXRot(20);
	}
	static final MinePlan SMALL = new MinePlan(-56, 3, 12, true, 0, "test");
	public static void main(String[] a) throws Exception {
		Rig.boot(); Rig.made = Cave::new; r = new Rig(); cave = (Cave) r.level; for (String f : new String[]{"width", "framebufferWidth"}) Rig.put(r.mc.getWindow(), com.mojang.blaze3d.platform.Window.class, f, 854); for (String f : new String[]{"height", "framebufferHeight"}) Rig.put(r.mc.getWindow(), com.mojang.blaze3d.platform.Window.class, f, 480); Rig.put(r.mc, Minecraft.class, "itemModelResolver", Rig.bare(Plain.class)); Path dir = Files.createTempDirectory("rig"); BlueprintMod.care = new Care(dir.resolve("care.json")); BlueprintMod.permission = new Permission(dir.resolve("p.json")); BlueprintMod.permission.arrive(new Permission.Place("rig", true)); BlueprintMod.permission.set(true); pr = new Printer(BlueprintMod.permission, dir.resolve("log.jsonl")); Printer.byTick = true; Printer.boundKey = KeyMapping::getDefaultKey; long[] clock = {0}; trace = a.length > 1 ? a[1] : "";
		for (String s : (a.length > 0 ? a[0] : "vein,lava,water,gravel,down,cave").split(",")) { long t0 = System.nanoTime(); String end = "?"; switch (s) {
			case "vein" -> { scene("setblock 1 -55 5 deepslate_diamond_ore", "setblock 2 -55 5 diamond_ore", "setblock 2 -55 6 diamond_ore", "setblock 2 -54 6 diamond_ore", "setblock 3 -54 6 diamond_ore", "setblock 3 -54 7 diamond_ore", "setblock -3 -58 7 diamond_ore", "setblock 0 -59 5 diamond_ore", "setblock 0 -57 9 coal_ore", "setblock 0 -54 11 iron_ore", "setblock 0 -53 11 iron_ore"); end = mine(SMALL, Ore.DIAMOND, 6, 8000, () -> { }); }
			case "lava", "water" -> { scene("setblock 0 -56 5 " + s, "setblock 1 -55 9 " + s, "fill -1 -53 11 1 -53 13 " + s, "setblock -4 -56 8 " + s, "setblock -4 -55 4 diamond_ore", "setblock -5 -55 4 diamond_ore"); end = mine(SMALL, Ore.DIAMOND, 2, 8000, () -> { }); }
			case "gravel" -> { scene("fill 0 -56 5 0 -50 5 gravel", "fill -1 -54 8 1 -50 9 sand", "fill 0 -57 10 0 -57 11 gravel", "fill 0 -59 10 0 -58 11 air", "setblock -4 -55 4 diamond_ore"); end = mine(SMALL, Ore.DIAMOND, 1, 8000, () -> { }); }
			case "cave" -> { scene("fill -6 -59 7 6 -50 12 air", "setblock -4 -55 4 diamond_ore"); end = mine(SMALL, Ore.DIAMOND, 1, 8000, () -> { }); }
			case "iron" -> { scene("fill -6 -59 7 6 -50 12 air", "fill 4 -59 12 4 -57 30 air", "setblock 4 -55 4 iron_ore", "setblock 5 -57 28 iron_ore"); end = mine(SMALL, Ore.IRON, 2, 12000, () -> { }); }
			case "long" -> { scene(); end = mine(new MinePlan(-53, 5, 48, true, 0, "test"), Ore.DIAMOND, 64, 20000, () -> { }); }
			case "down" -> { scene("fill 0 -56 0 0 -55 0 deepslate"); for (int x = -14; x <= 14; x += 5) for (int z = -14; z <= 38; z += 5) cmd("setblock " + x + " -40 " + z + " lava", "setblock " + (x + 2) + " -46 " + (z + 2) + " water", "setblock " + (x + 1) + " -36 " + (z + 3) + " gravel"); r.place(.5, -29, .5); end = mine(SMALL, Ore.DIAMOND, 64, 9000, () -> { if (lowest <= -56) Miner.amount = 0; }); }
		} System.out.println(s + ": " + end + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)"); }
		System.exit(0);
	}
}
