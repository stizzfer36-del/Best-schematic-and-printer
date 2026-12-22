package blueprint.mod;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;

/**
 * What the game itself knows about the hand that digs. After a block that took time the game pauses for five ticks, and it counts them only while the attack button is down on some block; during them nothing
 * is damaged, whatever is under the crosshair. So the button stays down through the pause while the head already turns to the next block, as a player does it who keeps the button pressed.
 */
final class DigHand {
	private static final Field DELAY = field("destroyDelay"), POS = field("destroyBlockPos");
	private static Field field(String n) { try { Field f = MultiPlayerGameMode.class.getDeclaredField(n); f.setAccessible(true); return f; } catch (ReflectiveOperationException e) { BlueprintMod.LOG.warn("No {} in this game version: digging pauses are waited out the old way", n); return null; } }
	/** Ticks of the pause that are left. 0: the next tick with the button down begins to break what is under the crosshair. */
	static int pause(Minecraft mc) { try { return DELAY == null || mc.gameMode == null ? 0 : DELAY.getInt(mc.gameMode); } catch (IllegalAccessException e) { return 0; } }
	/** Has the game begun with this block? */
	static boolean begun(Minecraft mc, BlockPos p) { try { return POS == null || mc.gameMode.isDestroying() && p.equals(POS.get(mc.gameMode)); } catch (IllegalAccessException e) { return true; } }
	/** Would a click right now start on this block and touch nothing alive? With room to spare: what moves could step in before the game handles the click. */
	static boolean clear(Minecraft mc) {
		if (!(mc.hitResult instanceof BlockHitResult h) || h.getType() != HitResult.Type.BLOCK || mc.level.getBlockState(h.getBlockPos()).isAir()) return false;
		Vec3 eye = mc.player.getEyePosition(), to = h.getLocation(); AABB way = new AABB(eye, to).inflate(1);
		return mc.level.getEntities(mc.player, way, e -> e.isPickable() && e.getBoundingBox().inflate(.6).clip(eye, to).isPresent() || e.getBoundingBox().inflate(.6).contains(eye)).isEmpty();
	}
	private DigHand() {}
}
