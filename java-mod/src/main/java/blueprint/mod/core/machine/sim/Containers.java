package blueprint.mod.core.machine.sim;


/** Which blocks hold an inventory, and how many slots. Double chests are simplified to two separate 27-slot chests. */
final class Containers {
	private Containers() {}
	static int size(BlockState s) {
		String n = s.shortName();
		switch (n) {
			case "chest": case "trapped_chest": case "barrel": return 27;
			case "hopper": return 5;
			case "dropper": case "dispenser": return 9;
			default: return n.endsWith("shulker_box") ? 27 : 0;
		}
	}
}
