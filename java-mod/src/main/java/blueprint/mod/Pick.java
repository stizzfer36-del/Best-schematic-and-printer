package blueprint.mod;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.minecraft.tags.ItemTags;

/** The hands of the miner: take the right tool, break one block, shut a hole, set a torch. One block at a time, with the crosshair on it, as a player does. */
final class Pick {
	/** What grows or lies in the ground by itself. Anything else may belong to somebody and is left alone. */
	static final Set<Block> NATURAL = new HashSet<>(List.of(Blocks.STONE, Blocks.DEEPSLATE, Blocks.COBBLESTONE, Blocks.COBBLED_DEEPSLATE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF, Blocks.CALCITE, Blocks.SMOOTH_BASALT, Blocks.BASALT, Blocks.DRIPSTONE_BLOCK, Blocks.POINTED_DRIPSTONE,
		Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.CLAY, Blocks.GRAVEL, Blocks.SAND, Blocks.RED_SAND, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA, Blocks.MOSS_BLOCK, Blocks.SNOW_BLOCK, Blocks.SNOW, Blocks.ICE, Blocks.PACKED_ICE,
		Blocks.NETHERRACK, Blocks.BLACKSTONE, Blocks.INFESTED_STONE, Blocks.INFESTED_DEEPSLATE, Blocks.OBSIDIAN, Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.FERN, Blocks.GLOW_LICHEN,
		Blocks.SOUL_SAND, Blocks.SOUL_SOIL, Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM, Blocks.MAGMA_BLOCK, Blocks.MOSSY_COBBLESTONE, Blocks.AMETHYST_BLOCK, Blocks.MOSS_CARPET));
	static {
		for (Ore o : Ore.values()) NATURAL.addAll(o.blocks);
		// rock of the sulfur caves, by name: a game version without them gives air here
		for (String n : List.of("sulfur", "cinnabar", "potent_sulfur")) { Block b = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("minecraft:" + n)); if (b != Blocks.AIR) NATURAL.add(b); }
	}
	/** What a hole is shut with, the cheapest first. */
	static final List<Item> PLUGS = List.of(Items.COBBLED_DEEPSLATE, Items.COBBLESTONE, Items.TUFF, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.NETHERRACK, Items.DIRT, Items.BASALT, Items.BLACKSTONE);

	final Printer.Job j; final Sight s; /** The latest blocks it broke, newest first: what a new hole can have opened. */ final ArrayDeque<BlockPos> recent = new ArrayDeque<>(); final Set<BlockPos> dug = new HashSet<>(), filled = new HashSet<>(), /** Its own torches: these may be taken down again. */ lamps = new HashSet<>(); int broken, plugs, torches; /** On the way home the last uses of a worn pickaxe may be spent. */ boolean spend; private long brokeAt = -99; String why = "";
	Pick(Printer.Job j) { this.j = j; s = j.sight; }
	// ---- attack chaining: hold Attack across batches of more than two blocks ----
	private boolean chaining, linkedAttack; private BlockPos ghostBlock;
	/** A batch of more than two blocks may keep Attack down between blocks (face aiming, look and ticks stay as they are). */
	void beginChain() { chaining = true; }
	void endChain() { chaining = false; linkedAttack = false; if (!j.dead) j.release(j.mc.options.keyAttack); }
	/** Something else is about to happen: let go, the next cut presses again when the crosshair is on its block. */
	void breakChain() { chaining = false; linkedAttack = false; if (!j.dead) j.release(j.mc.options.keyAttack); }
	/** Attack was left down by the last block of a batch: only carry it if the next block is already under the crosshair. */
	private void joinChain(BlockPos p) { if (!linkedAttack) return; linkedAttack = false; if (!hit(p)) j.release(j.mc.options.keyAttack); }
	boolean ghostAt(BlockPos p) { return p != null && p.equals(ghostBlock); }
	void clearGhost() { ghostBlock = null; }
	boolean no(String w) { why = w; com.google.gson.JsonObject o = new com.google.gson.JsonObject(); o.addProperty("not", w); o.addProperty("feet", j.feet().toShortString()); o.addProperty("looks", String.format(Locale.ROOT, "%.1f %.1f at %s", j.mc.player.getYRot(), j.mc.player.getXRot(), j.mc.hitResult instanceof BlockHitResult h ? h.getBlockPos().toShortString() : "-")); j.chose(o); return false; }

	// ---- tools ----
	static int level(ItemStack t, ResourceKey<Enchantment> of) { return Game.level(t, of); }
	/** Ticks to break this block with this tool, standing on the ground and dry, as a plan assumes: the game's own formula (Game.ticks). */
	int ticks(ItemStack t, BlockState b) { return Game.ticks(j.mc.player, t, b, j.level); }
	/** On a pillar straight up: the whole column over the head may go, Miner.lift has looked at each block of it. */ boolean rising;
	/** On the way to diamonds: so many uses of the pickaxe that can take them are kept for them. */ static int spare;
	private static final ItemStack CHEAP = new ItemStack(Items.STONE_PICKAXE);
	private boolean spared(ItemStack t, BlockState b) { return spare > 0 && t.is(ItemTags.PICKAXES) && t.isDamageableItem() && t.getMaxDamage() - t.getDamageValue() <= spare && t.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState()) && !(b.requiresCorrectToolForDrops() && !CHEAP.isCorrectToolForDrops(b)); }
	/** These uses were kept for exactly this: a plain pickaxe takes the ore that a stone one cannot take, down to its last use but two. */
	private boolean last(ItemStack t, BlockState b) { return spare > 0 && !j.pr().oldHands && Ore.of(b) == Miner.target && t.is(ItemTags.PICKAXES) && !Mend.dear(t) && !CHEAP.isCorrectToolForDrops(b); }
	/** Where in the bag the best tool for this block is. -1: none that gives the drop. For what drops more with Fortune the tool with the most of it, otherwise the fastest. */
	int tool(BlockState b) {
		var l = j.bag(); int best = -1; double top = 1e9; boolean rich = Ore.of(b) != null; 
		for (int i = 0; i < l.size(); i++) {
			ItemStack t = l.get(i); if(!Tasks.allowed(t)||spared(t,b))continue; boolean needs = b.requiresCorrectToolForDrops() && !(b.is(Blocks.SNOW) || b.is(Blocks.SNOW_BLOCK) || b.is(Blocks.POWDER_SNOW)); if (t.isDamageableItem() ? Care.worn(t) && !((spend || last(t, b)) && t.getMaxDamage() - t.getDamageValue() > 2) : needs) continue; if (needs && !t.isCorrectToolForDrops(b) && !(b.is(Blocks.SNOW) || b.is(Blocks.SNOW_BLOCK) || b.is(Blocks.POWDER_SNOW))) continue; /* snow: its drop does not matter */ if (rich && level(t, Enchantments.SILK_TOUCH) > 0) continue;
			double v = ticks(t, b) + Mend.spare(t) + (Care.worn(t) && Mend.dear(t) ? 5000 : 0) /* a worn enchanted tool only when nothing else gets it home */ - (rich ? 1000 * level(t, Enchantments.FORTUNE) : 0) + (t.isDamageableItem() ? 0 : .5) + (i == j.mc.player.getInventory().getSelectedSlot() ? -.2 : 0); if (v < top) { top = v; best = i; }
		}
		if (best < 0 && bare && !rich) { var inv = j.mc.player.getInventory(); int now = inv.getSelectedSlot(); if (!l.get(now).isDamageableItem()) return now; for (int i = 0; i < 9; i++) if (!l.get(i).isDamageableItem()) return i; }
		return best;
	}
	/** No pickaxe left and none to be made: rock goes by hand as well, 8 to 15 seconds a block. Only to get out. */ private boolean bare;
	void bare(boolean on) { if (bare != on) { bare = on; cost.clear(); } }
	/** None of the tools for this block is good any more: two worn plain ones joined, when there are two. */
	boolean mend(BlockState b) { if (!Mend.instead(j, t -> Tasks.allowed(t) && t.isCorrectToolForDrops(b), 1, null, Double.POSITIVE_INFINITY)) return false; forget(); return tool(b) >= 0; }
	/** Blocks of rock the pickaxes in the bag are still good for. Some are kept for the way home. */
	int left() { int n = 0; BlockState d = Blocks.DEEPSLATE.defaultBlockState(); for (ItemStack t : j.bag()) if (t.is(ItemTags.PICKAXES) && !Care.worn(t) && t.isCorrectToolForDrops(d)) n += t.isDamageableItem() ? t.getMaxDamage() - t.getDamageValue() : 9999; return n; }
	private final Map<Block, Integer> cost = new IdentityHashMap<>(); private long costAt = -999;
	/** The tools changed (one wore out, a new one was made): costs are worked out again. */ void forget() { cost.clear(); }
	/** Ticks for this block with the best tool in the bag; a very large number when it cannot or may not be broken. */
	int ticks(BlockState b) {
		if (j.age - costAt > 600) { cost.clear(); costAt = j.age; }
		return cost.computeIfAbsent(b.getBlock(), k -> { if (!NATURAL.contains(k)) return 1 << 20; int i = tool(b); return i < 0 ? 1 << 20 : ticks(j.bag().get(i), b); });
	}
	/** Into the hand, also from the bag. */
	boolean take(int i) {
		if (i < 0) return false; var inv = j.mc.player.getInventory(); if (i < 9) { if (inv.getSelectedSlot() != i) j.click(j.mc.options.keyHotbarSlots[i]); return true; }
		int to = -1; double least = 1e9; for (int k = 0; k < 9; k++) { ItemStack t = inv.getItem(k); double v = t.isEmpty() ? -1 : t.is(ItemTags.PICKAXES) || t.is(ItemTags.SWORDS) ? 50 : t.is(Items.TORCH) ? 40 : Care.plain(t) ? 30 : PLUGS.contains(t.getItem()) ? 20 : 5; if (v < least) { least = v; to = k; } }
		if (!j.openBag("a tool from the bag")) return false; j.bagClick(i, to, ContainerInput.SWAP); j.closeBag(); if (inv.getSelectedSlot() != to) j.click(j.mc.options.keyHotbarSlots[to]); return true;
	}
	int plug() { int best = -1, most = 0; for (Item it : PLUGS) { int n = j.count(it); if (n > most) { most = n; Item k = it; best = j.find(x -> x.is(k)); } } return best; }
	int plugCount() { int n = 0; for (Item it : PLUGS) n += j.count(it); return n; }

	// ---- aiming ----
	record Aim(float yaw, float pitch, double far, double turn) { }
	/** A point of this block in clear view and in reach, the one that needs the least turning. */
	Aim see(BlockPos p) {
		var shape = j.level.getBlockState(p).getShape(j.level, p); if (shape.isEmpty()) return null; AABB b = shape.bounds().move(p); Vec3 eye = j.mc.player.getEyePosition(); Aim best = null; float yaw = j.mc.player.getYRot(), pitch = j.mc.player.getXRot();
		for (Direction f : Direction.values()) for (double u : new double[]{.5, .2, .8}) for (double v : new double[]{.5, .2, .8}) {
			double x = b.minX + (b.maxX - b.minX) * u, y = b.minY + (b.maxY - b.minY) * v, z = b.minZ + (b.maxZ - b.minZ) * (f.getAxis() == Direction.Axis.X ? u : v);
			switch (f) { case UP -> y = b.maxY; case DOWN -> y = b.minY; case EAST -> x = b.maxX; case WEST -> x = b.minX; case SOUTH -> z = b.maxZ; case NORTH -> z = b.minZ; }
			Vec3 d = new Vec3(x, y, z).subtract(eye); if (d.x * f.getStepX() + d.y * f.getStepY() + d.z * f.getStepZ() >= -.02) continue; double far = d.length(); if (far > Planner.REACH || far < .05) continue;
			float a = (float) Printer.Job.yaw(d.x, d.z), c = (float) Printer.Job.pitch(d); double turn = Math.hypot(Mth.wrapDegrees(a - yaw), c - pitch); if (best != null && turn >= best.turn) continue;
			BlockHitResult h = j.level.clip(new ClipContext(eye, eye.add(d.scale((far + .05) / far)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, j.mc.player)); if (h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(p)) best = new Aim(a, c, far, turn);
		}
		return best;
	}
	boolean hit(BlockPos p) { return j.mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && p.equals(h.getBlockPos()); }
	private boolean gone(BlockPos p) { BlockState b = j.level.getBlockState(p); return b.getCollisionShape(j.level, p).isEmpty() && (b.isAir() || !b.getFluidState().isEmpty() || b.getShape(j.level, p).isEmpty()); }
	boolean falling(BlockPos p) { return !j.level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(p).expandTowards(0, 6, 0)).isEmpty(); }

	// ---- breaking ----
	/** This block is gone, broken by the character: from a stand or on the way. */
	void went(BlockPos p, BlockState was) { brokeAt = j.age; broken++; if (Care.worn(j.mc.player.getMainHandItem())) forget(); /* the next block is costed with the spare */ dug.add(p.immutable()); recent.addFirst(p.immutable()); if (recent.size() > 64) recent.removeLast(); j.gather.broke(p, was); }
	/** Breaks this block from where the character stands. Gravel that comes down into its place is taken out too. Never the block underfoot; overhead only the one that is in the way of a step up, and no gravel. */
	boolean cut(BlockPos p) {
		ghostBlock = null; joinChain(p); boolean keep = false; var attack = j.mc.options.keyAttack;
		try {
			BlockPos me = j.feet(); boolean torch = lamps.contains(p) && j.level.getBlockState(p).getLightEmission() > 0; boolean low = j.mc.player.getBoundingBox().getYsize() < 1; /* crawling: the block over the head is broken to stand up */ if (!torch && p.getX() == me.getX() && p.getZ() == me.getZ() && !(p.equals(me.above(low ? 1 : 2)) && !s.falls(p) && !s.falls(p.above())) && !(rising && p.getY() > me.getY() + 1)) return no("in my own column");
			afresh: for (int again = 0; again < 30; again++) {
				BlockState b = j.level.getBlockState(p); if (gone(p)) { s.touch(p); return true; }
				if (!j.pr().oldHands && p.distManhattan(me.below()) == 1 && !p.equals(me) && j.mc.player.onGround() && s.loose(me.below(), false)) return no("the gravel underfoot would go with it");
				Aim a = see(p); if (a == null) return no("no clear view of " + p.toShortString()); if (j.want.containsKey(p) || j.level.getBlockEntity(p) != null || !torch && ticks(b) >= 1 << 20) return no(Printer.name(b) + " stays");
				int t = tool(b); if (t < 0) return no("no tool for " + Printer.name(b)); if (t != j.mc.player.getInventory().getSelectedSlot()) { breakChain(); j.look(a.yaw, a.pitch); /* the head turns while the tool changes */ if (!take(t)) return no("no tool in hand"); a = see(p); if (a == null) return no("no clear view"); }
				j.say("dig", Printer.name(b)); int limit = torch ? 20 : Game.ticksNow(j.mc.player, j.mc.player.getMainHandItem(), b, j.level) * 2 + 60; // as it stands now: off the ground or under water takes 5 times as long each
				int breaks = j.gather.breaks(); Item held = j.mc.player.getMainHandItem().isEmpty() ? null : j.mc.player.getMainHandItem().getItem();
				j.digging = p; Vec3 spot = j.mc.player.getEyePosition().add(Vec3.directionFromRotation(a.pitch, a.yaw).scale(a.far)), eye0 = j.mc.player.getEyePosition();
				for (int n = 0, lost = 0; n < limit && j.level.getBlockState(p).getBlock() == b.getBlock(); n++) {
					if (!j.pr().oldHands && j.mc.player.getEyePosition().distanceToSqr(eye0) > .0025) { // the feet moved: the eyes stay on the same spot of it, or take another one when that is hidden now
						eye0 = j.mc.player.getEyePosition(); Vec3 to = spot.subtract(eye0); a = new Aim((float) Printer.Job.yaw(to.x, to.z), (float) Printer.Job.pitch(to), to.length(), 0); if (n % 3 == 0 && !hit(p)) { Aim c = see(p); if (c != null) { a = c; spot = eye0.add(Vec3.directionFromRotation(c.pitch, c.yaw).scale(c.far)); } }
					}
					j.look(a.yaw, a.pitch); boolean on = hit(p); j.set(attack, on || j.pr().oldHands && j.age - brokeAt < 4); j.tick();
					if (!j.pr().oldHands && j.mc.player.isInWall()) { breakChain(); j.miner.unbury(); continue afresh; } // gravel over the head hurts: that first
					if (breaks != j.gather.breaks()) { // a fight or a danger came in between: the block, the place and the tool are looked at again
						breaks = j.gather.breaks(); breakChain(); if (!j.gather.resume(p, b, held, me, q -> leak(q) == null, j::walk, q -> see(q) != null)) { if (gone(p)) break; return no("interrupted at " + p.toShortString()); }
						a = see(p); if (a == null) return no("no clear view after the interruption"); n = 0;
					}
					if (!on && ++lost > 25) { lost = 0; a = see(p); if (a == null) return no("no clear view any more"); eye0 = j.mc.player.getEyePosition(); spot = eye0.add(Vec3.directionFromRotation(a.pitch, a.yaw).scale(a.far)); }
				}
				if (j.level.getBlockState(p).getBlock() == b.getBlock()) {
					// Fast/chained hold did not break it: release, settle, and try controlled single-block breaks with a fresh face aim.
					breakChain(); j.aiming = false; j.ticks(2);
					Aim fresh = see(p); int controlledLost = 0; int controlledLimit = Math.max(limit, 40);
					if (fresh != null) {
						j.say("dig controlled", Printer.name(b));
						for (int c = 0; c < controlledLimit && j.level.getBlockState(p).getBlock() == b.getBlock(); c++) {
							j.look(fresh.yaw, fresh.pitch); boolean on = hit(p); j.set(attack, on); j.tick();
							if (!on && ++controlledLost > 12) { controlledLost = 0; fresh = see(p); if (fresh == null) break; }
						}
					}
					if (j.level.getBlockState(p).getBlock() == b.getBlock()) { ghostBlock = p.immutable(); return no(Printer.name(b) + " is a ghost block at " + p.toShortString() + ": did not break"); }
				}
				went(p, b); s.touch(p); s.into(j.mc, p); keep = chaining;
				for (int n = 0; n < 30 && (s.falls(p.above()) || falling(p)) && gone(p); n++) { if (n > 4 && !falling(p)) break; breakChain(); keep = false; j.tick(); s.touch(p); }
			}
			return no("it keeps falling in");
		} finally { if (!j.dead) { if (keep && chaining) linkedAttack = true; else j.release(attack); j.aiming = false; } }
	}

	// ---- shutting ----
	/** Lava or water in this cell or beside it, as far as it was seen; sources first. */
	BlockPos leak(BlockPos p) {
		BlockPos best = null; for (Direction d : Direction.values()) { BlockPos n = p.relative(d); if (s.wet(n) && (best == null || s.get(n).getFluidState().isSource())) best = n; } return best != null ? best : s.wet(p) ? p : null;
	}
	/** Keeps what was just opened dry: puts a block into every lava and water cell beside it, or into the hole itself. False: the hole is shut again. */
	boolean calm(BlockPos p) {
		breakChain();
		for (int n = 0; n < 8; n++) {
			BlockPos l = leak(p); if (l == null) return true; boolean lava = s.lava(l); j.say(lava ? "shut out lava" : "shut out water", l.toShortString()); if (lava) j.miner.hot(l);
			if (put(l)) { BlockPos at = l; j.until(() -> j.level.getFluidState(at).isEmpty(), lava ? 2 : 8); s.into(j.mc, p); s.touch(p); continue; } // until the cell it shut holds no fluid, not a fixed wait
			put(p); return no((lava ? "lava" : "water") + " at " + l.toShortString());
		}
		put(p); return no("too much lava or water");
	}
	/** One solid block into this cell, from where the character stands. */
	boolean put(BlockPos c) { int i = plug(); if (i < 0) return no("nothing to shut it with"); Item it = j.bag().get(i).getItem(); if (!set(c, i, Block.byItem(it).defaultBlockState())) return false; plugs++; filled.add(c.immutable()); dug.remove(c); return true; }
	private boolean set(BlockPos c, int slot, BlockState want) {
		if (!want.getCollisionShape(j.level, c).isEmpty() && new AABB(c).intersects(j.mc.player.getBoundingBox())) return no("the character stands there"); BlockState was = j.level.getBlockState(c); if (!was.canBeReplaced()) return no("something is there");
		for (int again = 0; again < 2; again++) {
			Planner.Click a = Planner.aimFrom(j.level, j.mc.player, j.bag().get(slot), c, want, j.feet(), j.mc.player.getEyePosition(), Planner.REACH, false); if (a == null) return no("no place to click for " + c.toShortString());
			breakChain(); Item it = j.bag().get(slot).getItem(); if (!take(slot)) return false; ItemStack hand = j.mc.player.getMainHandItem(); if (!hand.is(it)) return no("not in hand"); slot = j.mc.player.getInventory().getSelectedSlot();
			for (int n = 0; n < 30 && !j.hits(a, hand, want, c); n++) { j.look(a.yaw(), a.pitch()); j.tick(); }
			j.aiming = false; if (!j.hits(a, hand, want, c)) continue; j.pr().clicks++; j.click(j.mc.options.keyUse);
			for (int n = 0; n < 10 && j.level.getBlockState(c).getBlock() != want.getBlock(); n++) j.tick(); s.touch(c); if (j.level.getBlockState(c).getBlock() == want.getBlock()) return true;
		}
		return no("could not place at " + c.toShortString());
	}
	/** Places this block state (a trapdoor for crawling) from where the character stands. */
	boolean place(BlockPos c, int slot, BlockState want) { if (!set(c, slot, want)) return false; Gather.own(c); return true; }
	/** A wall the character is touching: in the dark it is felt, and the crosshair draws its outline. Says only that something is there, not what. */
	private boolean felt(BlockPos w) { return !j.level.getBlockState(w).getCollisionShape(j.level, w).isEmpty(); }
	/** A torch on the wall at eye level, on the left going in: on the way home all of them are on the right. Otherwise on the other wall or on the floor beside. */
	boolean torch(Direction going) {
		int i = j.find(x -> x.is(Items.TORCH)); if (i < 0) return no("no torches"); BlockPos head = j.feet().above();
		for (Direction d : new Direction[]{going.getCounterClockWise(), going.getClockWise(), going.getOpposite()}) {
			BlockPos w = head.relative(d); if (felt(w) && j.level.getBlockState(w).isFaceSturdy(j.level, w, d.getOpposite()) && set(head, i, Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d.getOpposite()))) { lamps.add(head); Gather.own(head); torches++; return true; }
		}
		for (Direction d : new Direction[]{going.getCounterClockWise(), going.getClockWise(), going.getOpposite(), going}) {
			BlockPos c = j.feet().relative(d); if (!felt(c) && s.knows(c) && s.solid(c.below()) && j.level.getBlockState(c.below()).isFaceSturdy(j.level, c.below(), Direction.UP) && set(c, i, Blocks.TORCH.defaultBlockState())) { lamps.add(c); Gather.own(c); torches++; return true; }
		}
		return no("no place for a torch");
	}
	/** A crafting table into the wall beside the feet, so that it stands in nobody's way: a niche is dug for it first. */
	boolean table(Direction going) {
		for (Direction d : new Direction[]{going.getClockWise(), going.getCounterClockWise()}) {
			BlockPos c = j.feet().relative(d); if (felt(c) && !cut(c)) continue; if (!j.level.getBlockState(c).isAir()) continue; if (leak(c) != null) { put(c); continue; }
			int i = j.find(x -> x.is(Items.CRAFTING_TABLE)); if (i < 0) return no("no crafting table"); if (set(c, i, Blocks.CRAFTING_TABLE.defaultBlockState())) { Gather.own(c); return true; }
		}
		return no("no place for a crafting table");
	}
	/** Torches from the coal and sticks in the bag: enough for about 16, not every coal and stick it carries (sticks are kept for a new pickaxe). */
	boolean craftTorches() {
		int coal = j.find(x -> x.is(Items.COAL) || x.is(Items.CHARCOAL)), stick = j.find(x -> x.is(Items.STICK)); if (coal < 0 || stick < 0 || j.bag().stream().noneMatch(ItemStack::isEmpty)) return false; int had = j.count(Items.TORCH);
		int n = Math.max(1, Math.min(Math.min(j.bag().get(coal).getCount(), j.bag().get(stick).getCount()), (16 - had + 3) / 4)); if (!j.openBag("make torches")) return false;
		try { var m = j.mc.player.inventoryMenu; if (!m.getCarried().isEmpty()) return false; int a = Printer.Job.place(coal), b = Printer.Job.place(stick);
			// one at a time with the right button, the rest back where it was: the result is then n crafts, 4n torches
			j.bagClick(a, 0, ContainerInput.PICKUP); for (int k = 0; k < n; k++) j.bagClick(1, 1, ContainerInput.PICKUP); if (!m.getCarried().isEmpty()) j.bagClick(a, 0, ContainerInput.PICKUP);
			j.bagClick(b, 0, ContainerInput.PICKUP); for (int k = 0; k < n; k++) j.bagClick(3, 1, ContainerInput.PICKUP); if (!m.getCarried().isEmpty()) j.bagClick(b, 0, ContainerInput.PICKUP);
			for (int t = 0; t < 20 && !m.getSlot(0).getItem().is(Items.TORCH); t++) j.tick(); if (m.getSlot(0).getItem().is(Items.TORCH)) j.bagClick(0, 0, ContainerInput.QUICK_MOVE); j.bagClick(1, 0, ContainerInput.QUICK_MOVE); j.bagClick(3, 0, ContainerInput.QUICK_MOVE);
		} finally { if (!j.dead) j.closeBag(); }
		j.until(() -> j.count(Items.TORCH) > had, 3); return j.count(Items.TORCH) > had;
	}
}
