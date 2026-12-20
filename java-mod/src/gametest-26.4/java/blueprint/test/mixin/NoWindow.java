package blueprint.test.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test games draw as usual but never open their window, so that they cannot cover or interrupt what the owner is doing. BP_SHOW=1 shows it. */
@Mixin(Window.class)
abstract class NoWindow {
	@Inject(method = "show", at = @At("HEAD"), cancellable = true)
	private void blueprinttest$stayHidden(CallbackInfo ci) { if (!"1".equals(System.getenv("BP_SHOW"))) ci.cancel(); }
}
