package blueprint.test.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Test games draw as usual but never open their window. BP_SHOW=1 shows it. 26.3 opens the window while making it, so it is made hidden, as 26.4 does itself (SDL_WINDOW_HIDDEN). */
@Mixin(Window.class)
abstract class NoWindow {
	@ModifyArg(method = "createWindow", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"), index = 3)
	private long blueprinttest$stayHidden(long flags) { return "1".equals(System.getenv("BP_SHOW")) ? flags : flags | 8; }
}
