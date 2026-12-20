package blueprint.mod.mixin;

import blueprint.mod.Heard;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only listens: the server tells its time once in 20 of its own ticks. Changes nothing and sends nothing. */
@Mixin(ClientPacketListener.class)
abstract class ServerTime {
	@Inject(method = "handleSetTime", at = @At("TAIL"))
	private void blueprintmod$heard(ClientboundSetTimePacket packet, CallbackInfo ci) { Heard.time(); }
}
