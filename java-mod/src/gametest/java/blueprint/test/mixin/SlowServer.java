package blueprint.test.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test only: a server that hangs. While it does, it reads no messages and does not tick; afterwards it reads everything that has piled up in one go, as a real one does. */
@Mixin(MinecraftServer.class)
abstract class SlowServer {
	@Inject(method = "processPacketsAndTick", at = @At("HEAD"), cancellable = true)
	private void blueprinttest$hang(CallbackInfo ci) { if (blueprint.mod.TurnCheck.hang) ci.cancel(); }
}
