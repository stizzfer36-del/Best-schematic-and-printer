package blueprint.mod;

import blueprint.mod.core.plan.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Is the character ready to go and get something by itself? One place for the answer, as a list of what is missing; empty means it may go.
 * Near home in daylight for dirt, sand, gravel or wood: a tool, food and health. Underground: a pickaxe for the ore with enough use left, full armour, a totem (not for a mining trip, ore for a build included), food, health, free slots (no torches).
 */
final class Ready {
	enum Trip { SURFACE, UNDERGROUND }
	/** Checks without a client only: the rig has no armour slots worth testing. */ static boolean off;
	/** What comes from the surface near home. Everything else means going under ground. */
	static Trip trip(Item it, Printer.Job j) {
		boolean day = !j.level.isDarkOutside(); var b = it instanceof BlockItem bi ? bi.getBlock().defaultBlockState() : null;
		boolean top = b != null && (b.is(net.minecraft.tags.BlockTags.LOGS) || b.is(net.minecraft.tags.BlockTags.DIRT) || b.is(Blocks.SAND) || b.is(Blocks.RED_SAND) || b.is(Blocks.GRAVEL) || b.is(Blocks.CLAY)) || it.builtInRegistryHolder().is(ItemTags.PLANKS) || it == Items.STICK || it == Items.WHEAT_SEEDS || it == Items.CLAY_BALL;
		return top && day ? Trip.SURFACE : Trip.UNDERGROUND;
	}
	/** What is missing for this trip; ore may be null. */
	static List<String> missing(Printer.Job j, Trip trip, Ore ore, Item want) { return missing(j, trip, ore, want, true); }
	/** totem false for a mining trip: nobody needs a totem just to mine. */
	static List<String> missing(Printer.Job j, Trip trip, Ore ore, Item want, boolean totem) {
		List<String> l = new ArrayList<>(); var p = j.mc.player; Pick pick = j.miner.pick;
		if (p.getHealth() < (trip == Trip.SURFACE ? 12 : 16)) l.add("health (" + (int) p.getHealth() + " of 20)");
		int food = 0; for (ItemStack s : j.bag()) if (s.has(net.minecraft.core.component.DataComponents.FOOD) && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.POISONOUS_POTATO) && !s.is(Items.PUFFERFISH)) food += s.getCount();
		int meals = trip == Trip.SURFACE ? 1 : meals(j, seconds(trip, ore)); if (food < meals) l.add(trip == Trip.SURFACE ? "food" : "food (" + food + " of " + meals + ")");
		if (want != null && want instanceof BlockItem bi && bi.getBlock().defaultBlockState().is(net.minecraft.tags.BlockTags.LOGS) && j.find(s -> s.is(ItemTags.AXES) && !Care.worn(s)) < 0) l.add("an axe");
		if (trip == Trip.SURFACE) return l;
		BlockState rock = ore == null ? Blocks.DEEPSLATE.defaultBlockState() : ore.blocks.iterator().next().defaultBlockState();
		if (pick.tool(rock) < 0 || pick.tool(Blocks.DEEPSLATE.defaultBlockState()) < 0) l.add(ore == null ? "a pickaxe" : "a pickaxe that can mine " + ore.key() + (ore == Ore.DIAMOND || ore == Ore.GOLD || ore == Ore.REDSTONE || ore == Ore.EMERALD ? " (iron or better)" : ""));
		else if (pick.left() < 120) l.add("a pickaxe with more use left (" + pick.left() + " blocks, 120 wanted)");
		for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) if (p.getItemBySlot(s).isEmpty()) l.add("armour: " + s.getName());
		if (totem && j.count(Items.TOTEM_OF_UNDYING) == 0 && !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) l.add("a totem of undying");
		if (j.bag().stream().filter(ItemStack::isEmpty).count() < 4) l.add("4 free slots");
		if (pick.plugCount() < 16) l.add("cobblestone to shut holes (" + pick.plugCount() + " of 16)");
		return l;
	}
	/** Seconds a trip takes, the way there and back included: as measured when there is a measurement. */
	static double seconds(Trip trip, Ore ore) {
		if (trip == Trip.SURFACE) return 180;
		int n = ore != null && ore == Miner.target ? Math.clamp(Miner.amount, 1, 4096) : 16;
		return Math.min(3600, 240 + Mind.meter.seconds("mine", ore == null ? "" : BlueprintAccounting.id(ore.drop), n, n * 25));
	}
	/** Seconds of the trip that are spent on the way, for the food. */ static final double WAY = 120;
	/** Pieces of food the bag should hold for so long under ground: fewer than six when they are filling enough for the time, never more. */
	private static int meals(Printer.Job j, double seconds) {
		Rations.Pack p = Rations.pack(j.survival.foodFor(Rations.Work.MINE, seconds, WAY), j.survival.foods());
		return p.enough() ? Math.clamp(p.pieces(), 1, 6) : 6;
	}

	/**
	 * Time to go home? The reason, or null to go on. Asked between two pieces of work; next: seconds until it is asked again.
	 * This one is for work on the surface, where no tunnel has to be dug on the way.
	 */
	static String turnBack(Printer.Job j, BlockPos home, double next, Rations.Work work) {
		return turnBack(j, home == null ? 0 : j.feet().distManhattan(home) * 1.3 / 4.3, 0, 0, next, work);
	}
	/** homeSeconds: the way home. dig: blocks that have to be broken on it. blocks: how many it needs to bridge gaps and shut holes. */
	static String turnBack(Printer.Job j, double homeSeconds, int dig, int blocks, double next, Rations.Work work) {
		var p = j.mc.player;
		boolean mining = work == Rations.Work.MINE, open = !mining && j.level.canSeeSky(j.feet()); // a miner is safer below than on the way home, whatever the hour
		int free = (int) j.bag().stream().filter(ItemStack::isEmpty).count();
		var v = Retreat.decide(new Retreat.State(homeSeconds, p.getHealth(), p.getMaxHealth(), p.getFoodData().getFoodLevel(), p.getFoodData().getSaturationLevel(), Rations.carried(j.survival.foods()),
			mining ? j.miner.pick.left() : 1 << 20, dig, mining ? j.miner.pick.plugCount() : 1 << 20, blocks, free, j.survival.light(), open), work, next);
		return v.back() ? v.why() : j.miner.perils.tooRisky(homeSeconds);
	}
	/** Says it in the panel and as a line in the player's own chat. The line is shown on this screen only and never sent anywhere. */
	static void tell(Printer.Job j, String what) { j.pr().problems.add(what); j.later(() -> { if (j.mc.player != null) j.mc.player.sendSystemMessage(Component.literal("[Blueprint] " + what)); }); }
}
