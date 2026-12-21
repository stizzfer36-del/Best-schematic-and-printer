package blueprint.mod.core.machine.sim;

import static blueprint.mod.core.machine.sim.Sims.*;

/** Crafter, furnace, composter, dispenser, hoppers between them, double chests, lamps, plates, tripwire, slow blocks. */
public final class MachinesTest {
	public static void main(String[] a) {
		run("recipes", MachinesTest::recipes); run("furnace line", MachinesTest::furnaceLine); run("crafter", MachinesTest::crafter); run("composter", MachinesTest::composter); run("double chest", MachinesTest::doubleChest);
		run("dispenser", MachinesTest::dispenser); run("lamp and plate", MachinesTest::lampAndPlate); run("tripwire", MachinesTest::tripwire); run("slow", MachinesTest::slow); run("readers", MachinesTest::readers); run("items burn and lift", MachinesTest::itemsBurnAndLift);
		blueprint.mod.core.Check.done(MachinesTest.class);
	}
	static String made(String... g) { String[] q = new String[9]; for (int i = 0; i < 9; i++) q[i] = i < g.length && !g[i].isEmpty() ? g[i] : null; MachineRecipes.Crafting c = MachineRecipes.get().craft(q); return c == null ? "" : c.count() + " " + S.shortId(c.out()); }

	static void recipes() {
		String o = "oak_planks", b = "birch_planks", i = "iron_ingot", s = "stick";
		same("4 stick", made(b, "", "", o), "two kinds of planks on top of each other");
		same("1 oak_pressure_plate", made(o, o), "two alike side by side"); same("", made(o, b), "a mixed pair side by side is nothing");
		same("1 crafting_table", made(o, b, "", o, o), "mixed crafting table"); same("1 chest", made(o, o, b, o, "", o, o, o, "spruce_planks"), "mixed chest");
		same("4 oak_stairs", made(o, "", "", o, o, "", o, o, o), "stairs"); same("4 oak_stairs", made("", "", o, "", o, o, o, o, o), "stairs the other way round"); same("3 oak_door", made(o, o, "", o, o, "", o, o), "door"); same("2 oak_trapdoor", made(o, o, o, o, o, o), "trapdoor");
		same("1 iron_pickaxe", made(i, i, i, "", s, "", "", s), "pickaxe"); same("1 iron_axe", made(i, i, "", i, s, "", "", s), "axe"); same("16 iron_bars", made(i, i, i, i, i, i), "bars");
		same("1 iron_block", made(i, i, i, i, i, i, i, i, i), "block"); same("9 iron_ingot", made("", "", "", "", "iron_block"), "and back"); same("3 bone_meal", made("bone"), "bone meal"); same("", made("dirt", "bone"), "nothing");
		same("minecraft:quartz", MachineRecipes.get().cook("smelting", "nether_quartz_ore").id()); same("minecraft:cooked_cod", MachineRecipes.get().cook("smoking", "cod").id()); same("minecraft:iron_nugget", MachineRecipes.get().cook("blasting", "iron_sword").id());
		yes(MachineRecipes.get().cook("smoking", "raw_iron") == null, "a smoker takes no ore"); yes(MachineRecipes.get().cook("blasting", "beef") == null, "a blast furnace takes no meat");
	}
	/** Chest over hopper over furnace over hopper over chest, coal from the side. */
	static void furnaceLine() {
		TickWorld w = new TickWorld(3);
		put(w, 0, 4, 0, "chest[facing=north,type=single,waterlogged=false]"); put(w, 0, 3, 0, "hopper[enabled=true,facing=down]"); put(w, 0, 2, 0, "furnace[facing=north,lit=false]"); put(w, 0, 1, 0, "hopper[enabled=true,facing=down]"); put(w, 0, 0, 0, "chest[facing=north,type=single,waterlogged=false]");
		put(w, 1, 2, 0, "hopper[enabled=true,facing=west]"); w.insert(p(0, 4, 0), "raw_iron", 20); w.insert(p(1, 2, 0), "coal", 2);
		w.step(1700); same(8, MachineWorld.of(w).furnace(w, p(0, 2, 0)).smelted, "one coal: eight pieces"); yes(MachineWorld.of(w).furnace(w, p(0, 2, 0)).fuelUsed == 2, "then the next coal");
		w.step(2500); same(16, w.container(p(0, 0, 0)).getOrDefault("minecraft:iron_ingot", 0), "both coals burnt: sixteen in the chest"); same("false", w.get(p(0, 2, 0)).get("lit"), "and it went out");
	}
	static void crafter() {
		TickWorld w = new TickWorld(3); fill(w, -1, 0, -1, 3, 0, 1, "stone");
		put(w, 1, 1, 0, "crafter[crafting=false,orientation=east_up,triggered=false]"); put(w, 2, 1, 0, "chest[facing=north,type=single,waterlogged=false]"); put(w, 0, 1, 0, "lever[face=floor,facing=east,powered=false]");
		Crafter.State c = MachineWorld.of(w).crafter(w, p(1, 1, 0)); for (int i = 0; i < 9; i++) c.set(w, p(1, 1, 0), i, "bone_meal", 2);
		same(9, w.behavior(w.get(p(1, 1, 0))).comparatorOutput(w, p(1, 1, 0), w.get(p(1, 1, 0))), "a comparator reads the filled slots");
		w.use(p(0, 1, 0)); w.step(3); same(0, c.crafts); w.step(1); same(1, c.crafts, "4 ticks after the power came"); w.step(40); same(1, c.crafts, "once for each edge"); same(1, w.container(p(2, 1, 0)).get("minecraft:bone_block")); same(1, c.count(8), "one of each used");
		w.use(p(0, 1, 0)); w.step(2); w.use(p(0, 1, 0)); w.step(10); same(2, w.container(p(2, 1, 0)).get("minecraft:bone_block"));
	}
	static void composter() {
		TickWorld w = new TickWorld(3); put(w, 0, 2, 0, "hopper[enabled=true,facing=down]"); put(w, 0, 1, 0, "composter[level=0]"); put(w, 0, 0, 0, "hopper[enabled=true,facing=down]"); w.insert(p(0, 2, 0), "pumpkin_pie", 14);
		w.step(400); same(2, w.container(p(0, 0, 0)).get("minecraft:bone_meal"), "seven sure layers for one bone meal, twice");
		same(.85f, Composter.chance("torchflower")); same(.85f, Composter.chance("pitcher_plant")); same(.3f, Composter.chance("short_dry_grass")); same(0f, Composter.chance("rotten_flesh"));
	}
	static void doubleChest() {
		TickWorld w = new TickWorld(3); put(w, 0, 0, 0, "chest[facing=north,type=right,waterlogged=false]"); put(w, -1, 0, 0, "chest[facing=north,type=left,waterlogged=false]");
		same(p(-1, 0, 0), w.otherHalf(p(0, 0, 0))); same(p(0, 0, 0), w.otherHalf(p(-1, 0, 0)));
		put(w, -1, 1, 0, "hopper[enabled=true,facing=down]"); w.insert(p(-1, 1, 0), "stone", 64); w.step(600); same(64, w.container(p(0, 0, 0)).get("minecraft:stone"), "the right half fills first, wherever the hopper sits");
		same(1 + 14 * 64 / (54 * 64), SimContainer.signal(w.partsAt(p(0, 0, 0))), "a comparator sees one chest of 54 slots");
	}
	static void dispenser() {
		TickWorld w = new TickWorld(3); fill(w, -1, 0, -1, 4, 0, 1, "stone"); put(w, 1, 1, 0, "dispenser[facing=east,triggered=false]"); put(w, 0, 1, 0, "lever[face=floor,facing=east,powered=false]");
		w.insert(p(1, 1, 0), "water_bucket", 1); w.use(p(0, 1, 0)); w.step(5); yes(w.get(p(2, 1, 0)).isWater(), "water poured"); same(1, w.container(p(1, 1, 0)).get("minecraft:bucket"));
		w.use(p(0, 1, 0)); w.step(4); w.use(p(0, 1, 0)); w.step(5); same(1, w.container(p(1, 1, 0)).get("minecraft:water_bucket"), "and taken back"); w.step(60);
		w.containerAt(p(1, 1, 0)).clear(); w.insert(p(1, 1, 0), "tnt", 1); w.use(p(0, 1, 0)); w.step(2); w.use(p(0, 1, 0)); w.step(5); yes(w.entities().stream().anyMatch(e -> e instanceof PrimedTnt), "TNT comes out lit");
		TickWorld v = new TickWorld(4); fill(v, 0, 0, 0, 3, 0, 0, "stone"); put(v, 1, 1, 0, "dispenser[facing=east,triggered=false]"); put(v, 2, 1, 0, "powered_rail[powered=false,shape=east_west]"); v.insert(p(1, 1, 0), "hopper_minecart", 1); v.set(p(0, 1, 0), "redstone_block"); v.step(6); same(1, CartSystem.of(v).carts().size(), "a cart goes on the rail");
	}
	static void lampAndPlate() {
		TickWorld w = new TickWorld(3); fill(w, 0, 0, 0, 3, 0, 0, "stone"); put(w, 1, 1, 0, "redstone_lamp[lit=false]"); put(w, 0, 1, 0, "oak_pressure_plate[powered=false]"); put(w, 3, 1, 0, "stone_pressure_plate[powered=false]"); put(w, 2, 1, 0, "redstone_lamp[lit=false]");
		w.spawnItem("dirt", 1, .5, 1.5, .5, 0, 0, 0); w.spawnItem("dirt", 1, 3.5, 1.5, .5, 0, 0, 0); w.step(20); same("true", w.get(p(1, 1, 0)).get("lit"), "an item presses wood"); same("false", w.get(p(2, 1, 0)).get("lit"), "but not stone");
		w.items().forEach(e -> e.removed = true); long off = w.stepUntil(() -> !w.isPowered(p(0, 1, 0)), 25); yes(off >= 0, "the plate comes up"); same("true", w.get(p(1, 1, 0)).get("lit"), "the lamp needs 4 more ticks"); w.step(5); same("false", w.get(p(1, 1, 0)).get("lit"));
	}
	static void tripwire() {
		TickWorld w = new TickWorld(3); fill(w, -1, 0, 0, 5, 0, 0, "stone"); put(w, -1, 1, 0, "stone"); put(w, 5, 1, 0, "stone"); put(w, 0, 1, 0, "tripwire_hook[attached=true,facing=east,powered=false]"); put(w, 4, 1, 0, "tripwire_hook[attached=true,facing=west,powered=false]");
		for (int x = 1; x < 4; x++) put(w, x, 1, 0, "tripwire[attached=true,disarmed=false,powered=false]");
		w.step(3); no(w.isPowered(p(0, 1, 0))); w.spawnItem("dirt", 1, 2.5, 1.3, .5, 0, 0, 0); w.step(8); yes(w.isPowered(p(0, 1, 0)), "both hooks"); yes(w.isPowered(p(4, 1, 0)));
	}
	static void slow() {
		TickWorld w = new TickWorld(3); w.setRandomTickSpeed(400); put(w, 0, 0, 0, "farmland[moisture=0]"); put(w, 4, 0, 0, "water[level=0]"); put(w, 9, 0, 0, "farmland[moisture=2]"); put(w, 20, 0, 0, "soul_sand"); put(w, 20, 1, 0, "nether_wart[age=0]");
		put(w, 30, 5, 0, "lava[level=0]"); put(w, 30, 4, 0, "stone"); put(w, 30, 3, 0, "pointed_dripstone[thickness=tip,vertical_direction=down,waterlogged=false]"); put(w, 30, 0, 0, "cauldron");
		w.step(1200); same("7", w.get(p(0, 0, 0)).get("moisture")); same("dirt", name(w, 9, 0, 0)); same("3", w.get(p(20, 1, 0)).get("age")); same("lava_cauldron", name(w, 30, 0, 0));
		TickWorld v = new TickWorld(3); put(v, 0, 0, 0, "farmland[moisture=7]"); put(v, 0, 1, 0, "torchflower_crop[age=0]"); BlockState s = v.get(p(0, 1, 0)); yes(v.behavior(s).boneMeal(v, p(0, 1, 0), s)); same("1", v.get(p(0, 1, 0)).get("age"), "one step for one bone meal"); s = v.get(p(0, 1, 0)); v.behavior(s).boneMeal(v, p(0, 1, 0), s); same("torchflower", name(v, 0, 1, 0));
	}
	static void readers() {
		TickWorld w = new TickWorld(3); fill(w, 0, 0, 0, 3, 0, 0, "stone"); put(w, 0, 1, 0, "water_cauldron[level=2]"); w.set(1, 1, 0, "comparator[facing=west,mode=compare,powered=false]"); w.step(3); same(2, w.power(p(1, 1, 0)));
		w.set(0, 1, 0, "beehive[facing=north,honey_level=5]"); w.step(4); same(5, w.power(p(1, 1, 0)));
	}
	static void itemsBurnAndLift() {
		TickWorld w = new TickWorld(3); fill(w, 0, 0, 0, 2, 0, 2, "stone"); put(w, 1, 1, 1, "lava[level=0]"); w.spawnItem("dirt", 1, 1.5, 2.5, 1.5, 0, 0, 0); w.step(40); same(0, w.items().size(), "lava takes it");
		TickWorld v = new TickWorld(3); fill(v, 0, 0, 0, 2, 12, 2, "glass"); put(v, 1, 0, 1, "soul_sand"); for (int y = 1; y < 12; y++) put(v, 1, y, 1, "water[level=0]"); put(v, 1, 12, 1, "air"); v.spawnItem("dirt", 1, 1.5, 1.5, 1.5, 0, 0, 0); double top = 0; for (int i = 0; i < 80; i++) { v.step(1); top = Math.max(top, v.items().getFirst().y); } yes(top > 11, "bubbles lift it to " + top);
	}
}
