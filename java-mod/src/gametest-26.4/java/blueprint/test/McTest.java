package blueprint.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.player.LocalPlayer;

/** What only the tests need and what is written differently in some game versions. */
final class McTest {
	static boolean visible(AbstractWidget a) { return a.isVisible(); }
	/** A player as the game makes one when a world is joined. */
	static LocalPlayer player(Minecraft c) { return new LocalPlayer(c, c.level, c.getConnection(), c.player.getStats(), c.player.getRecipeBook(), net.minecraft.world.entity.player.Input.EMPTY, false, c.player.chatAbilities(), null); }
}
