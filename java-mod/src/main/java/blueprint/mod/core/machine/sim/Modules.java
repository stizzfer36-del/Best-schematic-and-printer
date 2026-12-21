package blueprint.mod.core.machine.sim;

/** Which classes serve which blocks, and what runs in every world besides the blocks. */
final class Modules {
	private Modules() {}
	private static boolean done;

	static synchronized void installAll(TickWorld w) {
		if (!done) {
			done = true;
			TntModule.registerBlocks(); CartModule.registerBlocks(); Components.register(); Triggers.register(); Vegetation.register(); Slow.register();
			for (String s : new String[]{"furnace", "smoker", "blast_furnace"}) BlockBehaviors.register(s, Furnace::new);
			BlockBehaviors.register("crafter", Crafter::new); BlockBehaviors.register("composter", Composter::new); BlockBehaviors.register("dispenser", Dispenser::new);
		}
		MobSpawner.install(w); TntModule.install(w); CartModule.install(w); MachineWorld.install(w);
	}
}
