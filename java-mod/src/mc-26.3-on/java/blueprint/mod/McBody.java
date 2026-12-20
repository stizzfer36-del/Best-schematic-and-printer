package blueprint.mod;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Input;

/** A second player body for trying steps out: how it is made and ticked, and how it learns what water the real one is in. From 26.3 on. */
abstract class McBody extends LocalPlayer {
	McBody(Minecraft mc) { super(mc, mc.level, mc.player.connection, mc.player.getStats(), mc.player.getRecipeBook(), Input.EMPTY, false, mc.player.chatAbilities(), mc.player.itemActivation()); }
	/** One tick, as the client world does it. */
	final void once() { commonTick(); tick(); }

	private static final Field FLUIDS, TRACKERS, KIND; private static final Constructor<?> TRACKER; private static final List<Field> TRACK = new ArrayList<>();
	static {
		try {
			FLUIDS = open(Entity.class, "fluidInteraction"); TRACKERS = open(EntityFluidInteraction.class, "fluidTrackers"); Class<?> t = Class.forName(EntityFluidInteraction.class.getName() + "$Tracker"); TRACKER = t.getDeclaredConstructors()[0]; TRACKER.setAccessible(true); KIND = open(t, "fluidType");
			for (Field f : t.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()) && Model.plain(f.getType())) { f.setAccessible(true); TRACK.add(f); }
		} catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}
	private static Field open(Class<?> c, String n) throws ReflectiveOperationException { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; }
	/** One record for every fluid it has touched. */
	@SuppressWarnings("unchecked") final void fluids(LocalPlayer from) throws ReflectiveOperationException {
		List<Object> ft = (List<Object>) TRACKERS.get(FLUIDS.get(from)), tt = (List<Object>) TRACKERS.get(FLUIDS.get(this)); tt.clear(); for (Object t : ft) { Object n = TRACKER.newInstance(KIND.get(t)); for (Field f : TRACK) f.set(n, f.get(t)); tt.add(n); }
	}
}
