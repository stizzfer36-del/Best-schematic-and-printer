package blueprint.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;

/** A second player body for trying steps out: how it is made and ticked. From 26.3 on. */
abstract class McBody extends LocalPlayer {
	McBody(Minecraft mc) { super(mc, mc.level, mc.player.connection, mc.player.getStats(), mc.player.getRecipeBook(), Input.EMPTY, false, mc.player.chatAbilities(), mc.player.itemActivation()); }
	/** One tick, as the client world does it. */
	final void once() { commonTick(); tick(); }
}
