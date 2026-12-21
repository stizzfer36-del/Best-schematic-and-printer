package blueprint.mod;

import blueprint.mod.api.*;
import blueprint.mod.core.plan.Kitchen;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import static blueprint.mod.BlueprintMod.*;

/**
 * One short run through each of the newer parts, on flat ground in one world.
 *   logs/client.sh newest                               all parts, about 3 minutes of play
 *   logs/client.sh newest --part repair+plugin          only these
 *   logs/round.sh gates newest                          together with other tests in one client start
 * Parts and the names of their checks:
 *   kitchen  kitchen_plan_from_the_bag, kitchen_made_in_one_go
 *   chests   chest_route_opens_only_what_it_needs, chest_things_come_to_hand
 *   repair   repair_bill, repair_done, repair_leaves_foreign_blocks
 *   farm     farm_line_is_open, farm_moves_as_designed, farm_turned_hopper_is_named
 *   plugin   plugin_is_found, plugin_errand_by_the_inbox, inbox_reads_the_state
 * A part that ends with an exception fails as <part>_broke_off, and the next one still runs.
 */
public record NewestCheck(ClientGameTestContext ctx, TestSingleplayerContext w, Check check) {
	public interface Check { void is(String name, boolean ok, Object detail); }
	private interface Part { void run() throws Exception; }
	private static final List<String> PARTS = List.of("kitchen", "chests", "repair", "farm", "plugin");

	public void run(String parts) {
		List<String> want = parts.isBlank() ? PARTS : List.of(parts.trim().split("[+, ]+"));
		for (String p : want) {
			switch (p) {
				case "kitchen" -> part(p, this::kitchen);
				case "chests" -> part(p, this::chests);
				case "repair" -> part(p, this::repair);
				case "farm" -> part(p, this::farm);
				case "plugin" -> part(p, this::plugin);
				default -> check.is(p, false, "no such part, there are " + PARTS);
			}
		}
	}
	private void part(String name, Part p) {
		try {
			p.run();
		} catch (Exception | AssertionError e) {
			check.is(name + "_broke_off", false, e.toString());
			e.printStackTrace();
		} finally {
			ctx.runOnClient(c -> {
				if (printer.on()) printer.stop("test over");
			});
		}
	}

	// ---- set-up ----
	private void cmd(String... all) {
		for (String c : all) w.getServer().runCommand(c);
	}
	/** Clean ground round this x, the player on it looking south with an empty bag. */
	private void place(int x) {
		cmd("clear @a", "tp @a " + x + ".5 -60 0.5 0 0");
		w.getConnection().waitForChunksRender();
		cmd("fill " + (x - 12) + " -60 -12 " + (x + 12) + " -52 12 air", "fill " + (x - 12) + " -61 -12 " + (x + 12) + " -61 12 grass_block", "kill @e[type=item]");
		cmd("effect give @a instant_health 1 5", "effect give @a saturation 1 5");
		ctx.waitTicks(20);
	}
	/** Runs until the Printer is done, at most this many ticks. */
	private String done(int most) {
		for (int i = 0; i < most && printer.on(); i++) ctx.waitTick();
		if (printer.on()) ctx.runOnClient(c -> printer.stop("timeout"));
		ctx.waitTicks(3);
		return printer.status;
	}
	private String errand(Placement p, int most, java.util.function.Function<Printer.Job, String> f) {
		boolean began = ctx.computeOnClient(c -> printer.errand(p, j -> {
			j.home = j.feet();
			j.shopping = false;
			j.caring = false;
			return f.apply(j);
		}));
		return began ? done(most) : "did not start: " + printer.status;
	}
	private BlockState at(BlockPos p) {
		return ctx.computeOnClient(c -> c.level.getBlockState(p));
	}
	private static String xyz(BlockPos p) {
		return p.getX() + " " + p.getY() + " " + p.getZ();
	}
	private void load(Path f) {
		ctx.runOnClient(c -> {
			try {
				BlueprintMod.load(f);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
	}

	// ---- the parts ----
	/** A chest, a furnace and a table from logs and cobblestone: one plan, nothing gathered, no more logs than it takes (four, with a table to work at). */
	private void kitchen() {
		place(0);
		cmd("give @a oak_log 8", "give @a cobblestone 24");
		ctx.waitTicks(10);
		Map<String, Integer> goal = new LinkedHashMap<>();
		goal.put("minecraft:chest", 1);
		goal.put("minecraft:furnace", 1);
		goal.put("minecraft:crafting_table", 1);
		String[] plan = {""};
		boolean[] ready = {false};
		String end = errand(null, 2400, j -> {
			j.survival.active = true;
			Kitchen.Plan p = j.survival.plan(goal);
			ready[0] = p.ready() && !p.steps().isEmpty();
			plan[0] = p.steps() + ", to get first " + p.raw();
			boolean made = j.survival.make(Map.of(Items.CHEST, 1, Items.FURNACE, 1, Items.CRAFTING_TABLE, 1));
			return "made " + made + ": chest " + j.count(Items.CHEST) + ", furnace " + j.count(Items.FURNACE) + ", table " + Math.min(1, j.count(Items.CRAFTING_TABLE))
				+ ", enough left " + (j.count(Items.OAK_LOG) >= 4 && j.count(Items.COBBLESTONE) >= 16);
		});
		check.is("kitchen_plan_from_the_bag", ready[0], plan[0]);
		check.is("kitchen_made_in_one_go", end.equals("made true: chest 1, furnace 1, table 1, enough left true"), end);
	}

	/** Three marked chests, the wanted things in two of them: one trip that opens these two. Then something from the bag comes to hand although all quick slots are taken. */
	private void chests() {
		place(40);
		BlockPos stone = new BlockPos(46, -60, 2), dirt = new BlockPos(40, -60, 7), wood = new BlockPos(34, -60, 2);
		for (BlockPos p : List.of(stone, dirt, wood)) cmd("setblock " + xyz(p) + " chest");
		cmd("item replace block " + xyz(stone) + " container.0 with cobblestone 40");
		cmd("item replace block " + xyz(dirt) + " container.0 with dirt 30");
		cmd("item replace block " + xyz(wood) + " container.0 with oak_planks 24");
		List<String> bar = List.of("stick", "bone", "string", "flint", "paper", "clay_ball", "brick", "leather", "feather");
		for (int i = 0; i < bar.size(); i++) cmd("item replace entity @a hotbar." + i + " with " + bar.get(i) + " 3");
		ctx.waitTicks(10);
		Set<BlockPos> mine = new HashSet<>(List.of(stone, dirt, wood));
		mine.removeAll(printer.supplies);
		ctx.runOnClient(c -> printer.supplies.addAll(mine));
		String[] hand = {"", ""};
		String end;
		try {
			end = errand(null, 2400, j -> {
				int seen = 0;
				for (BlockPos p : List.of(stone, dirt, wood)) if (j.supply.inspectStock(p) != null) seen++;
				if (!j.reach(j.home)) return "did not come back from looking";
				int opened = printer.chestsOpened, trips = printer.supplyTrips;
				Map<Item, Integer> want = new LinkedHashMap<>();
				want.put(Items.COBBLESTONE, 32);
				want.put(Items.OAK_PLANKS, 16);
				boolean got = j.supply.bringAll(want);
				String s = "looked into " + seen + ", brought " + got + ", opened " + (printer.chestsOpened - opened) + ", trips " + (printer.supplyTrips - trips);
				for (int i = 0; i < 2; i++) hand[i] = j.select(i == 0 ? Items.OAK_PLANKS : Items.COBBLESTONE) + " " + BlueprintAccounting.id(j.mc.player.getMainHandItem().getItem());
				return s;
			});
		} finally {
			ctx.runOnClient(c -> printer.supplies.removeAll(mine));
		}
		check.is("chest_route_opens_only_what_it_needs", end.equals("looked into 3, brought true, opened 2, trips 1"), end + " " + printer.problems);
		check.is("chest_things_come_to_hand", hand[0].equals("true minecraft:oak_planks") && hand[1].equals("true minecraft:cobblestone"), hand[0] + ", then " + hand[1]);
	}

	/** A wall that stands, but one block is gone, one is of the wrong kind and one is somebody's gold: the first two are mended, the gold stays. */
	private void repair() throws Exception {
		place(80);
		SortedMap<BlockPos, BlockState> wall = new TreeMap<>();
		for (int x = 0; x < 4; x++) {
			wall.put(new BlockPos(x, 0, 0), Blocks.COBBLESTONE.defaultBlockState());
			wall.put(new BlockPos(x, 1, 0), Blocks.OAK_LOG.defaultBlockState());
		}
		load(Formats.write(BlueprintMod.dir, "newest-wall", ".nbt", wall, new BlockPos(4, 2, 1)));
		Map<BlockPos, BlockState> want = ctx.computeOnClient(c -> new TreeMap<>(placement.visible));
		want.forEach((p, s) -> cmd("setblock " + xyz(p) + " " + BlueprintAccounting.id(Steps.item(s))));
		BlockPos low = Collections.min(want.keySet(), Comparator.comparingInt((BlockPos p) -> p.getY() * 100 + p.getX()));
		BlockPos gone = low.offset(1, 1, 0), wrong = low.offset(2, 1, 0), gold = low.offset(3, 0, 0);
		cmd("setblock " + xyz(gone) + " air", "setblock " + xyz(wrong) + " cobblestone", "setblock " + xyz(gold) + " gold_block");
		cmd("give @a iron_pickaxe", "give @a iron_axe", "give @a cobblestone 8", "give @a oak_log 8", "give @a dirt 16", "give @a bread 4");
		ctx.waitTicks(15);
		String line = ctx.computeOnClient(c -> {
			Repair.Bill b = Repair.bill(c.level, placement, false);
			return b.work() + ": " + b.count(blueprint.mod.core.plan.Restore.Fix.PLACE) + " missing, " + b.count(blueprint.mod.core.plan.Restore.Fix.REPLACE) + " wrong, left " + b.left();
		});
		check.is("repair_bill", line.startsWith("true: 1 missing, 1 wrong, left {") && line.endsWith("=1}"), line);
		boolean began = ctx.computeOnClient(c -> printer.repair(placement, false));
		String end = began ? done(1600) : "did not start: " + printer.status;
		boolean mended = at(gone).is(Blocks.OAK_LOG) && at(wrong).is(Blocks.OAK_LOG);
		long right = want.entrySet().stream().filter(e -> at(e.getKey()).equals(e.getValue())).count();
		check.is("repair_done", began && mended && right == 7, right + " of 8 as in the blueprint, " + end);
		check.is("repair_leaves_foreign_blocks", at(gold).is(Blocks.GOLD_BLOCK), printer.problems);
	}

	/** A clock drives a dropper once a second, and two hoppers carry what it gives into a barrel. The simulator plays the same line; both must count the same. */
	private void farm() throws Exception {
		place(120);
		BlockPos b = new BlockPos(120, -60, 3), low = b.offset(-4, 0, 0);
		BlockPos hopper = b.offset(-2, 0, 0), dropper = b.offset(-1, 0, 0);
		cmd("setblock " + xyz(b) + " stone", "setblock " + xyz(b.above()) + " redstone_lamp", "setblock " + xyz(b.offset(-4, 0, 0)) + " barrel[facing=up]");
		cmd("setblock " + xyz(b.offset(-3, 0, 0)) + " hopper[facing=west]", "setblock " + xyz(hopper) + " hopper[facing=west]", "setblock " + xyz(dropper) + " dropper[facing=west]");
		cmd("item replace block " + xyz(dropper) + " container.0 with cobblestone 64");
		cmd("setblock " + xyz(b.offset(0, 0, 1)) + " repeater[facing=south,delay=4]", "setblock " + xyz(b.offset(0, 0, 2)) + " redstone_wire", "setblock " + xyz(b.offset(1, 0, 2)) + " redstone_wire", "setblock " + xyz(b.offset(1, 0, 1)) + " redstone_wire");
		cmd("setblock " + xyz(b.offset(1, 0, 0)) + " redstone_wall_torch[facing=east]");
		ctx.waitTicks(40);
		// the blueprint is a copy of what stands there; the player stands three blocks before its corner, where load() puts it
		SortedMap<BlockPos, BlockState> m = ctx.computeOnClient(c -> {
			SortedMap<BlockPos, BlockState> r = new TreeMap<>();
			for (BlockPos p : BlockPos.betweenClosed(low, low.offset(5, 1, 2))) {
				BlockState s = c.level.getBlockState(p);
				if (!s.isAir()) r.put(p.subtract(low), s);
			}
			return r;
		});
		Path f = Formats.write(BlueprintMod.dir, "newest-line", ".nbt", m, new BlockPos(6, 2, 3));
		cmd("tp @a " + low.getX() + ".5 -60 0.5 0 0");
		ctx.waitTicks(10);
		load(f);
		String line = errand(placement, 1200, j -> Commission.trace(j, placement, dropper, null));
		check.is("farm_line_is_open", m.size() == 11 && line.startsWith("the way is open: 4 places"), m.size() + " blocks, " + line);
		String moves = errand(placement, 2400, j -> Commission.verify(j, placement, 20));
		check.is("farm_moves_as_designed", moves.equals("moves as designed: all 2 parts that should have moved did"), moves);
		cmd("setblock " + xyz(hopper) + " hopper[facing=down]");
		ctx.waitTicks(10);
		String turned = errand(placement, 2400, j -> Commission.verify(j, placement, 20));
		check.is("farm_turned_hopper_is_named", turned.startsWith("not built right yet: hopper at ") && turned.contains("facing down, not west"), turned);
	}

	/** What a player's own plugin does: found in the folder, chosen and started with lines in commands.txt, one errand, and its answer in replies.log. */
	private void plugin() throws Exception {
		place(160);
		cmd("setblock 162 -60 2 chest", "give @a cobblestone 7");
		ctx.waitTicks(10);
		Path home = FabricLoader.getInstance().getConfigDir().resolve("blueprintmod"), jar = home.resolve("workflows").resolve("newest-check.jar");
		String before = ctx.computeOnClient(c -> WorkflowPlugins.selectedId());
		// The class is in the test itself, so the jar only has to name it. It stays there: while the game has it open Windows does not let go of it, and unselected it does nothing.
		if (Files.notExists(jar)) {
			Files.createDirectories(jar.getParent());
			try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar))) {
				z.putNextEntry(new ZipEntry("META-INF/services/" + WorkflowPlugin.class.getName()));
				z.write(Walk.class.getName().getBytes(StandardCharsets.UTF_8));
				z.closeEntry();
			}
		}
		try {
			String found = inbox(home, "@workflow reload", "workflow plugins:", 100);
			check.is("plugin_is_found", found.contains("newest-check"), found);
			String chosen = inbox(home, "@workflow use newest-check", "selected workflow plugin newest-check", 100);
			String end = inbox(home, "@workflow start", "[newest-check] complete: ", 1200);
			check.is("plugin_errand_by_the_inbox", !chosen.isEmpty() && end.endsWith("complete: walked true, 7 cobblestone, chest kept true"), chosen + " | " + end + " | " + WorkflowPlugins.statusLine());
			String state = inbox(home, "@api state", "api state {", 100);
			check.is("inbox_reads_the_state", state.contains("\"minecraft:cobblestone\":7"), state);
		} finally {
			ctx.runOnClient(c -> {
				if (WorkflowPlugins.active()) WorkflowPlugins.stop("test over");
				if (!WorkflowPlugins.selectById(before)) WorkflowPlugins.selectById("ocean-build");
			});
		}
	}
	/** Writes one line into the inbox and waits for the first new line of the replies that holds this. "" when none comes in that many ticks. */
	private String inbox(Path home, String line, String answer, int most) throws Exception {
		Path in = home.resolve("commands.txt"), out = home.resolve("replies.log");
		int had = Files.exists(out) ? Files.readAllLines(out, StandardCharsets.UTF_8).size() : 0;
		Files.writeString(in, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		for (int i = 0; i < most; i += 2) {
			ctx.waitTicks(2);
			if (Files.notExists(out)) continue;
			List<String> now = Files.readAllLines(out, StandardCharsets.UTF_8);
			for (String s : now.subList(Math.min(had, now.size()), now.size())) if (s.contains(answer)) return s;
		}
		return "";
	}

	/** The plugin: walks four blocks, counts, asks whether the chest may be broken, and is done. */
	public static final class Walk implements WorkflowPlugin {
		@Override public String id() { return "newest-check"; }
		@Override public int priority() { return -2000; }
		@Override public String description() { return "only for the game tests"; }
		@Override public boolean start(WorkflowHost host) {
			return host.runErrand("newest check", 600, a -> {
				WorkflowActions.Position from = a.me().feet(), to = new WorkflowActions.Position(from.x(), from.y(), from.z() + 4);
				boolean walked = a.body().walkTo(to) && a.me().feet().equals(to);
				String no = a.blocks().mayBreak(new WorkflowActions.Position(from.x() + 2, from.y(), from.z() + 2));
				return "walked " + walked + ", " + a.bag().count("minecraft:cobblestone") + " cobblestone, chest kept " + (no != null);
			});
		}
		@Override public void tick(WorkflowHost host) {
			if (!host.printerOn() && !host.lastErrandResult().isEmpty()) host.complete(host.lastErrandResult());
		}
		@Override public void stop(WorkflowHost host, String why) { }
	}
}
