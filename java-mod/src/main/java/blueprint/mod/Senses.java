package blueprint.mod;

import blueprint.mod.core.run.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.CropBlock;

/**
 * Fires Mind.events for what happens to the character: its bag, health, food, screens, messages, day and night, another world, ripe crops.
 * Blocks and tasks are told by the parts that do the work.
 */
final class Senses {
	private static final int CROPS_EVERY = 100, CROPS_AROUND = 16;
	private static final Changes changes = new Changes();
	private static final Set<BlockPos> ripe = new HashSet<>();
	private static Object level;
	/** How often Sight had looked at the last tick. */
	private static long rays = -1;
	private Senses() { }

	static void register() { Mind.events.trouble = s -> BlueprintMod.LOG.warn("events: {}", s); }
	/** A line of chat or of the server, told by WorkflowPlugins, which hears them all. */
	static void heard(String s) { Mind.events.fire(Events.Type.MESSAGE, Mind.now(), s.length() > 1000 ? s.substring(0, 1000) : s, "", 0); }
	/** Once per client tick, on the game thread, before the Printer's own turn. */
	static void tick(Minecraft mc) {
		var p = mc.player;
		if (p == null || mc.level == null) return;
		if (level != mc.level) { level = mc.level; ripe.clear(); }
		var here = BlueprintMod.permission.here();
		var screen = mc.gui.screen();
		DamageSource d = p.getLastDamageSource();
		Entity by = d == null ? null : d.getEntity();
		var now = new Changes.Now(mc.level, here == null ? "" : here.id(), p.isAlive(), p.getHealth(), p.getFoodData().getFoodLevel(), mc.level.isDarkOutside(), screen == null ? null : screen.getTitle().getString(), BlueprintAccounting.bag(mc));
		for (var e : changes.see(Mind.now(), now, by == null ? "" : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(by.getType()).toString())) Mind.events.fire(e);
		// Gathering and mining look around by themselves. A plugin should know what the character sees at other times too.
		Sight sight = Sight.of(mc);
		if (WorkflowPlugins.pluginActive() && sight.rays == rays) sight.look(mc);
		rays = sight.rays;
		if (Mind.now() % CROPS_EVERY == 0) crops(mc);
	}
	/** Every ripe crop is told once, until it is harvested. This is the only place that tells it. */
	private static void crops(Minecraft mc) {
		Set<BlockPos> own = Survival.planted(mc.level); // its own beds are told also when they are further away
		ripe.removeIf(p -> mc.level.hasChunkAt(p) ? !grown(mc, p) : !own.contains(p));
		Set<BlockPos> look = new LinkedHashSet<>(own);
		for (BlockPos p : Sight.of(mc).near(mc.player.blockPosition(), CROPS_AROUND, b -> b instanceof CropBlock)) look.add(p.immutable());
		for (BlockPos p : look) {
			if (mc.level.hasChunkAt(p) && grown(mc, p) && ripe.add(p)) Mind.events.fire(Events.Type.CROP_RIPE, Mind.now(), ApiKit.id(mc.level.getBlockState(p).getBlock()), p.getX() + " " + p.getY() + " " + p.getZ(), 1);
		}
	}
	private static boolean grown(Minecraft mc, BlockPos p) { var s = mc.level.getBlockState(p); return s.getBlock() instanceof CropBlock c && c.isMaxAge(s); }
}
