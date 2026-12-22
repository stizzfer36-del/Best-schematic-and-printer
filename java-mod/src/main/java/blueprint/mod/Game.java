package blueprint.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The game's own numbers, in one place, so nothing has to guess them or find them out by trying: how long a block takes to break, where each ore is generated,
 * where lava lakes begin, when monsters can spawn. Java Edition 1.18 and later (the world generation of 26.x is the same).
 */
final class Game {
	private Game() { }
	/** Ticks the game waits after a block broke before the next one starts, unless the next one breaks at once. */
	static final int DELAY = 5;

	// ---- breaking ----
	/**
	 * Ticks to break this block with this tool, the game's formula (Player.getDestroySpeed and BlockBehaviour.getDestroyProgress):
	 * the tool's speed, plus Efficiency level squared plus one when the tool is right for the block; times 1 + 0.2 per Haste or Conduit Power level;
	 * times 0.3, 0.09, 0.0027 or 0.00081 for Mining Fatigue I to IV; times the block-break-speed attribute; divided by 5 with the eyes under water (unless the helmet has Aqua Affinity)
	 * and by 5 again off the ground. That over the hardness, over 30 (or 100 when the tool gives no drop), is the progress per tick.
	 * A block whose progress reaches 1 in one tick breaks at once and the next one can start straight away; any other block takes ceil(1 / progress) ticks plus the delay.
	 * Example: a diamond or netherite pickaxe with Efficiency V under Haste II breaks stone (hardness 1.5) at once, but not deepslate (hardness 3).
	 */
	static int ticks(Player p, ItemStack t, BlockState b, Level l, boolean onGround, boolean underWater) {
		float hard = b.getDestroySpeed(l, BlockPos.ZERO); if (hard < 0) return 1 << 20; if (hard == 0) return 1;
		double step = progress(p, t, b, hard, onGround, underWater); return step >= 1 ? 1 : (int) Math.ceil(1 / step) + DELAY;
	}
	/** Standing on the ground and dry, as a plan assumes. */
	static int ticks(Player p, ItemStack t, BlockState b, Level l) { return ticks(p, t, b, l, true, false); }
	/** As it is now: on the ground or not, eyes in water or not. For how long to keep the attack key down before calling a block stuck. */
	static int ticksNow(Player p, ItemStack t, BlockState b, Level l) { return ticks(p, t, b, l, p.onGround(), p.isEyeInFluid(FluidTags.WATER)); }
	/** Breaks in one tick: no delay before the next block. */
	static boolean instant(Player p, ItemStack t, BlockState b, Level l) { float hard = b.getDestroySpeed(l, BlockPos.ZERO); return hard == 0 || hard > 0 && progress(p, t, b, hard, true, false) >= 1; }
	private static double progress(Player p, ItemStack t, BlockState b, float hard, boolean onGround, boolean underWater) {
		float v = t.getDestroySpeed(b); int e = level(t, Enchantments.EFFICIENCY); if (v > 1 && e > 0) v += e * e + 1;
		int haste = Math.max(p.hasEffect(MobEffects.HASTE) ? p.getEffect(MobEffects.HASTE).getAmplifier() + 1 : 0, p.hasEffect(MobEffects.CONDUIT_POWER) ? p.getEffect(MobEffects.CONDUIT_POWER).getAmplifier() + 1 : 0);
		if (haste > 0) v *= 1 + .2f * haste;
		if (p.hasEffect(MobEffects.MINING_FATIGUE)) v *= switch (p.getEffect(MobEffects.MINING_FATIGUE).getAmplifier()) { case 0 -> .3f; case 1 -> .09f; case 2 -> .0027f; default -> 8.1e-4f; };
		v *= (float) p.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
		if (underWater && level(p.getItemBySlot(EquipmentSlot.HEAD), Enchantments.AQUA_AFFINITY) == 0) v /= 5; if (!onGround) v /= 5;
		return v / hard / (!b.requiresCorrectToolForDrops() || t.isCorrectToolForDrops(b) ? 30 : 100);
	}
	static int level(ItemStack t, ResourceKey<Enchantment> of) { for (var e : t.getEnchantments().entrySet()) if (e.getKey().is(of)) return e.getIntValue(); return 0; }

	// ---- the ground ----
	/** Plain rock at this height: deepslate below 0 (from -8 down there is nothing else), stone above. */
	static BlockState rock(int y) { return (y < 0 ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState(); }
	/** The surface of the deep lava lakes: open caves at and below Y -55 are filled with lava. A tunnel with its feet at -53 stays clear of them. */
	static final int LAVA_LAKES = -55;
	/** Feet height of the deepest tunnel that keeps two blocks above the lava lakes. */
	static final int DEEPEST = -53;

	// ---- ores ----
	/**
	 * Where an ore is generated: from lo to hi, most at best (the top of the triangle the game spreads it with), and the chance that a block of it that would touch air is left out
	 * (so caves are poor for diamonds and good for iron). Numbers from the game's placed features (ore_diamond, ore_iron_middle and so on).
	 */
	record Band(int lo, int best, int hi, double air) { boolean has(int y) { return y >= lo && y <= hi; } }
	private static final Map<Ore, Band> BANDS = new EnumMap<>(Ore.class);
	static {
		BANDS.put(Ore.DIAMOND, new Band(-64, DEEPEST, 16, .5));   // triangle -144..16, at its most at the bottom of the world; -53 is as good and above the lava lakes; buried veins are never by air, large ones 70 %
		BANDS.put(Ore.REDSTONE, new Band(-64, DEEPEST, 15, 0));   // uniform -64..15 plus a triangle at its most at -64
		BANDS.put(Ore.LAPIS, new Band(-64, 0, 64, .5));           // triangle -32..32 at its most at 0, plus buried lapis -64..64 that never touches air
		BANDS.put(Ore.GOLD, new Band(-64, -16, 32, .5));          // triangle -64..32 at its most at -16 (badlands: also 32..256)
		BANDS.put(Ore.IRON, new Band(-64, 16, 384, 0));           // triangle -24..56 at its most at 16, triangle 80..384 at its most at 232, a few -64..72: none from 73 to 79
		BANDS.put(Ore.COPPER, new Band(-16, 48, 112, 0));         // triangle -16..112 at its most at 48
		BANDS.put(Ore.COAL, new Band(0, 96, 320, .25));           // triangle 0..192 at its most at 96 (half left out by air), uniform 136..320 (never left out)
		BANDS.put(Ore.EMERALD, new Band(-16, 232, 320, 0));       // mountains only, triangle -16..480 at its most at 232
	}
	static Band band(Ore o) { return BANDS.get(o); }
	/** No iron is generated from Y 73 to 79: between the middle band (up to 72) and the mountain band (from 80). */
	static boolean ironGap(int y) { return y >= 73 && y <= 79; }
	/** Ore that is left in place when it touches air pays less in caves than in rock. */
	static boolean caves(Ore o) { return band(o).air() < .5; }
	/**
	 * The feet height to tunnel at for this ore when no measured plan says otherwise: where the game puts the most of it, but under the surface (its height at this place; 8 blocks down at least,
	 * from a mine as well: coal asked for at -53 is up at 62, not at 0), never into the lava lakes and never in the iron gap.
	 */
	static int level(Ore o, int surface) {
		Band b = band(o); int y = Math.min(b.best(), surface - 8); y = Math.max(y, Math.max(b.lo(), DEEPEST)); if (o == Ore.IRON && ironGap(y)) y = 72; return y;
	}

	/**
	 * Is a tunnel one block high, crawled through, quicker than one two high for finding ore? ticks: for one block of the rock there with the best pickaxe.
	 * Crawling shows 4 new blocks for each one broken and takes 15.4 ticks a block at the least; two high shows 6 for two, at 4.6 ticks a block. So it pays with an iron pickaxe, and no more from Efficiency III on a diamond one.
	 */
	static boolean crawlPays(int ticks) { return 4 / Math.max(ticks, 15.4) > 6 / Math.max(2.0 * ticks, 4.6); }

	// ---- monsters ----
	/** Java Edition: monsters spawn in the overworld only where the block light is 0 (and the sky light, darkened by night, is 7 or less). Torches are not needed for this miner, only known. */
	static boolean monstersSpawn(Level l, BlockPos p) { return l.getBrightness(LightLayer.BLOCK, p) == 0 && l.getBrightness(LightLayer.SKY, p) - l.getSkyDarken() < 8; }
}
