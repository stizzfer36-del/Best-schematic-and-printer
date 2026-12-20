package blueprint.mod;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Input;

/** A second player body for trying steps out: how it is made and ticked, and how it learns what water the real one is in. 26.2: the client world itself does what commonTick does later. */
abstract class McBody extends LocalPlayer {
	McBody(Minecraft mc) { super(mc, mc.level, mc.player.connection, mc.player.getStats(), mc.player.getRecipeBook(), Input.EMPTY, false, mc.player.chatAbilities()); setId(-1); } // Detached prediction body: 26.2 rejects ID zero when sprinting.
	/** One tick, as the client world does it. */
	final void once() { setOldPosAndRot(); tickCount++; tick(); }

	private static final Field FLUIDS, TRACKERS; private static final List<Field> TRACK = new ArrayList<>();
	static {
		try {
			FLUIDS = open(Entity.class, "fluidInteraction"); TRACKERS = open(EntityFluidInteraction.class, "trackerByFluid");
			for (Field f : Class.forName(EntityFluidInteraction.class.getName() + "$Tracker").getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()) && Model.plain(f.getType())) { f.setAccessible(true); TRACK.add(f); }
		} catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
	}
	private static Field open(Class<?> c, String n) throws ReflectiveOperationException { Field f = c.getDeclaredField(n); f.setAccessible(true); return f; }
	/** Every player has one record for water and one for lava here, always the same two. */
	final void fluids(LocalPlayer from) throws ReflectiveOperationException {
		Map<?, ?> ft = (Map<?, ?>) TRACKERS.get(FLUIDS.get(from)), tt = (Map<?, ?>) TRACKERS.get(FLUIDS.get(this)); for (var e : tt.entrySet()) { Object t = ft.get(e.getKey()); for (Field f : TRACK) f.set(e.getValue(), f.get(t)); }
	}
}
