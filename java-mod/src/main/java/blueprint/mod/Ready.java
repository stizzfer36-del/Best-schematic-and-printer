package blueprint.mod;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Is the character ready to go and get something by itself? One place for the answer, as a list of what is missing; empty means it may go.
 * Near home in daylight for dirt, sand, gravel or wood: a tool, food and health. Underground: a pickaxe for the ore with enough use left, full armour, a totem (not for a mining trip, ore for a build included), food, health, free slots and torches.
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
		int food = 0; for (ItemStack s : j.bag()) if (s.has(net.minecraft.core.component.DataComponents.FOOD) && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.POISONOUS_POTATO) && !s.is(Items.PUFFERFISH)) food += s.getCount(); if (food < (trip == Trip.SURFACE ? 1 : 6)) l.add(trip == Trip.SURFACE ? "food" : "food (" + food + " of 6)");
		if (want != null && want instanceof BlockItem bi && bi.getBlock().defaultBlockState().is(net.minecraft.tags.BlockTags.LOGS) && j.find(s -> s.is(ItemTags.AXES) && !Care.worn(s)) < 0) l.add("an axe");
		if (trip == Trip.SURFACE) return l;
		BlockState rock = ore == null ? Blocks.DEEPSLATE.defaultBlockState() : ore.blocks.iterator().next().defaultBlockState();
		if (pick.tool(rock) < 0 || pick.tool(Blocks.DEEPSLATE.defaultBlockState()) < 0) l.add(ore == null ? "a pickaxe" : "a pickaxe that can mine " + ore.key() + (ore == Ore.DIAMOND || ore == Ore.GOLD || ore == Ore.REDSTONE || ore == Ore.EMERALD ? " (iron or better)" : ""));
		else if (pick.left() < 120) l.add("a pickaxe with more use left (" + pick.left() + " blocks, 120 wanted)");
		for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) if (p.getItemBySlot(s).isEmpty()) l.add("armour: " + s.getName());
		if (totem && j.count(Items.TOTEM_OF_UNDYING) == 0 && !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) l.add("a totem of undying");
		if (j.bag().stream().filter(ItemStack::isEmpty).count() < 4) l.add("4 free slots");
		if (j.count(Items.TORCH) < 16 && (j.count(Items.COAL) + j.count(Items.CHARCOAL) < 4 || j.count(Items.STICK) < 4)) l.add("torches (" + j.count(Items.TORCH) + " of 16)");
		if (pick.plugCount() < 16) l.add("cobblestone to shut holes (" + pick.plugCount() + " of 16)");
		return l;
	}
	/** Says it in the panel and as a line in the player's own chat. The line is shown on this screen only and never sent anywhere. */
	static void tell(Printer.Job j, String what) { j.pr().problems.add(what); j.later(() -> { if (j.mc.player != null) j.mc.player.sendSystemMessage(Component.literal("[Blueprint] " + what)); }); }
}
