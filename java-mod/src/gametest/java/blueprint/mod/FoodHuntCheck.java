package blueprint.mod;

import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import static blueprint.mod.BlueprintMod.*;

/** Isolated capability test. The scored wild-world test never summons animals or grants food. */
public record FoodHuntCheck(ClientGameTestContext ctx, TestSingleplayerContext world, Check check) {
	@FunctionalInterface public interface Check { void is(String name, boolean ok, Object detail); }

	private void cmd(String command) { world.getServer().runCommand(command); }
	private int meat(Printer.Job job) {
		return job.count(Items.BEEF) + job.count(Items.PORKCHOP) + job.count(Items.MUTTON) + job.count(Items.RABBIT)
			+ job.count(Items.COOKED_BEEF) + job.count(Items.COOKED_PORKCHOP) + job.count(Items.COOKED_MUTTON) + job.count(Items.COOKED_RABBIT);
	}

	public void run() {
		cmd("kill @e[type=!minecraft:player]");
		cmd("clear @a");
		cmd("tp @a 0.5 -60 0.5 0 0");
		cmd("fill -6 -61 -6 6 -61 6 minecraft:grass_block");
		cmd("give @a minecraft:diamond 1");
		cmd("summon minecraft:cow 0.5 -60 3.5");
		cmd("summon minecraft:cow -3.5 -60 3.5 {CustomName:'{\"text\":\"protected\"}'}");
		world.getConnection().waitForChunksRender();
		for (int i = 0; i < 10; i++) ctx.waitTick();
		UUID target = ctx.computeOnClient(c -> c.level.getEntitiesOfClass(Animal.class, new AABB(-1, -60, 2, 2, -59, 5))
			.stream().filter(e -> !e.hasCustomName()).map(Animal::getUUID).findFirst().orElseThrow());
		UUID protectedCow = ctx.computeOnClient(c -> c.level.getEntitiesOfClass(Animal.class, new AABB(-5, -60, 2, -2, -59, 5))
			.stream().filter(Animal::hasCustomName).map(Animal::getUUID).findFirst().orElseThrow());

		// without the blueprint: it was imported close by, and nothing within 24 blocks of one is hunted
		ctx.runOnClient(c -> printer.errand(null, j -> {
			j.home = j.feet(); j.shopping = false; j.survival.active = true;
			int before = meat(j);
			boolean found = j.survival.huntFood();
			return "food=" + found + ", meat " + before + " -> " + meat(j) + ", diamond=" + j.count(Items.DIAMOND) + ", cursorEmpty=" + j.mc.player.inventoryMenu.getCarried().isEmpty();
		}));
		for (int i = 0; i < 1000 && printer.on(); i++) ctx.waitTick();
		if (printer.on()) ctx.runOnClient(c -> printer.stop("food-hunt budget"));

		boolean targetAlive = world.getServer().computeOnServer(server -> {
			var e = world.getConnection().getServerLevel().getEntity(target); return e != null && e.isAlive();
		});
		boolean protectedAlive = world.getServer().computeOnServer(server -> {
			var e = world.getConnection().getServerLevel().getEntity(protectedCow); return e != null && e.isAlive();
		});
		int[] inventory = ctx.computeOnClient(c -> new int[] {
			c.player.getInventory().countItem(Items.BEEF) + c.player.getInventory().countItem(Items.PORKCHOP)
				+ c.player.getInventory().countItem(Items.MUTTON) + c.player.getInventory().countItem(Items.RABBIT)
				+ c.player.getInventory().countItem(Items.COOKED_BEEF) + c.player.getInventory().countItem(Items.COOKED_PORKCHOP)
				+ c.player.getInventory().countItem(Items.COOKED_MUTTON) + c.player.getInventory().countItem(Items.COOKED_RABBIT),
			c.player.getInventory().countItem(Items.DIAMOND),
			c.player.inventoryMenu.getCarried().isEmpty() ? 1 : 0
		});
		check.is("passive_hunt_food", !targetAlive && inventory[0] > 0 && printer.status.startsWith("food=true"), printer.status + ", meat=" + inventory[0]);
		check.is("protected_animal", protectedAlive, "named cow alive=" + protectedAlive);
		check.is("inventory_preserved", inventory[1] == 1 && inventory[2] == 1, "diamond=" + inventory[1] + ", cursorEmpty=" + (inventory[2] == 1));

		cmd("clear @a"); cmd("tp @a 0.5 -60 0.5 0 0");
		cmd("setblock 2 -61 2 minecraft:farmland[moisture=7]"); cmd("setblock 2 -60 2 minecraft:wheat[age=7]");
		cmd("setblock 4 -61 2 minecraft:farmland[moisture=7]"); cmd("setblock 4 -60 2 minecraft:wheat[age=7]");
		world.getConnection().waitForChunksRender(); for (int i = 0; i < 5; i++) ctx.waitTick();
		BlockPos inside = new BlockPos(2, -60, 2), outside = new BlockPos(4, -60, 2);
		ctx.runOnClient(c -> printer.errand(placement, j -> {
			j.home = j.feet(); j.shopping = false; j.survival.active = true; Gather.a = inside.below(); Gather.b = inside;
			boolean refused = !j.survival.harvestAndReplant(outside);
			boolean replanted = j.survival.harvestAndReplant(inside);
			return "refusedOutside=" + refused + ", replantedInside=" + replanted;
		}));
		for (int i = 0; i < 1000 && printer.on(); i++) ctx.waitTick();
		if (printer.on()) ctx.runOnClient(c -> printer.stop("harvest test budget"));
		boolean outsideIntact = world.getServer().computeOnServer(server -> {
			var state = world.getConnection().getServerLevel().getBlockState(outside);
			return state.getBlock() instanceof CropBlock crop && crop.getAge(state) == crop.getMaxAge();
		});
		boolean insideReplanted = world.getServer().computeOnServer(server -> {
			var state = world.getConnection().getServerLevel().getBlockState(inside);
			return state.getBlock() instanceof CropBlock crop && crop.getAge(state) == 0;
		});
		check.is("harvest_bounds", outsideIntact, "outside mature crop remained=" + outsideIntact + ", " + printer.status);
		check.is("crop_harvest_replant", insideReplanted && printer.status.contains("replanted"), "inside replanted=" + insideReplanted + ", " + printer.status);
	}
}
